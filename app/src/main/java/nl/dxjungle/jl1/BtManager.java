package nl.dxjungle.jl1;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.content.Context;
import android.os.Build;

import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Bluetooth LE transport to the Monkey Talkie (RT-950 Pro BLE module:
 * GATT ff31 control / ff32 + ffe1 data, MTU 512). The module is a
 * transparent UART bridge to the Ferrite link protocol
 * (docs/BT-COMPANION.md): bytes written to the data characteristic
 * arrive at the radio, and radio bytes come back as notifications.
 * Writes go through {@link GattWriteQueue}: frame-atomic, one GATT
 * write at a time, chunk/pace profile by frame length (long frames
 * 16 B / 110 ms, slow retry 10 B / 170 ms), write-with-response
 * preferred, bounded retries and a callback watchdog. The module
 * forwards in 20-byte pieces and drops bytes when flooded (firmware
 * LINK-36: 30 ms gaps lost bytes on the bench, 40 ms lost none).
 * The v0.2.11 path preferred write-without-response with 30 ms
 * pacing that a fresh write could bypass, ignored write status and
 * never retried a refused write — HELLO/CMD frames arrived garbled
 * and the radio answered bad-frame (0x80 seq 0), field bug
 * 2026-12-24. Connect-time GATT operations are also serialised:
 * MTU negotiation completes before service discovery, and
 * descriptor (CCCD) writes complete before onReady, so the Ferrite
 * HELLO never races them. By DX Jungle — dxjungle.nl.
 *
 * Callbacks from a previous BluetoothGatt object are ignored
 * (v0.2.10): Android can deliver a stale disconnect/services
 * callback after a reconnect already succeeded, and acting on it
 * tore down the healthy Ferrite session (timers cancelled,
 * subscription lapsed) while the radio kept logging JL1 messages
 * the app then never showed.
 *
 * Background/load robustness (2026-12-25): every connect phase has
 * a watchdog (connect, discovery, descriptor write) and a wedged
 * write queue forces a clean disconnect, so the session layer's
 * auto-reconnect with backoff always gets a truthful
 * onDisconnected instead of the link sitting silently half-open
 * while the notification says "connected". {@link #isReady()} is
 * only true once notifications are actually on (it used to turn
 * true as soon as a writable characteristic was seen, before the
 * CCCD writes finished), writes to a dead link are refused with a
 * log line instead of vanishing, and connection priority is
 * raised so background connection events do not batch chunk
 * writes into bursts at the module. All delays run on one daemon
 * scheduler thread instead of a fresh Thread per pace/retry.
 */
@SuppressLint("MissingPermission")
public class BtManager {
    public interface Listener {
        void onDeviceFound(String name, String address, int rssi);
        void onLog(String line);
        void onConnected(String name);
        /** Services discovered and a writable data characteristic found. */
        void onReady(String writeCharacteristic);
        /** Raw bytes from the radio (link-protocol stream). */
        void onBytes(byte[] data);
        void onDisconnected();
    }

    private static final UUID CCCD =
            UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    private static final long CONNECT_TIMEOUT_MS = 20000;
    private static final long DISCOVER_TIMEOUT_MS = 8000;
    private static final long DESCRIPTOR_TIMEOUT_MS = 4000;

    private final Context context;
    private final Listener listener;
    private final Object lock = new Object();
    private final ScheduledExecutorService scheduler =
            Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "jl1-bt-sched");
                t.setDaemon(true);
                return t;
            });
    private BluetoothAdapter adapter;
    private BluetoothLeScanner scanner;
    private volatile BluetoothGatt gatt;
    private volatile BluetoothGattCharacteristic writeChar;
    private final List<BluetoothDevice> found = new ArrayList<>();
    private volatile boolean scanning;
    private volatile String connectedName = "";
    private volatile boolean linkUp; // STATE_CONNECTED seen
    private volatile boolean readyFired; // CCCD done, HELLO may go

    // GATT operations are strictly one-at-a-time on Android:
    // descriptor writes first (data queue paused), then data writes
    // through the paced queue. onReady fires only once the CCCD
    // writes are done, so HELLO cannot race them.
    private final Deque<BluetoothGattDescriptor> descriptorQueue =
            new ArrayDeque<>();
    private int descriptorAttempts;
    private volatile boolean discoverStarted;
    private volatile boolean servicesDiscovered;
    private final GattWriteQueue writeQueue;

    public BtManager(Context context, Listener listener) {
        this.context = context;
        this.listener = listener;
        this.writeQueue = new GattWriteQueue(
                this::sendChunk,
                (ms, r) -> scheduler.schedule(r, ms,
                        TimeUnit.MILLISECONDS),
                line -> listener.onLog(line));
        // A wedged GATT stack (write callbacks stopped) only
        // clears by reconnecting: surface it as a disconnect so
        // auto-reconnect/backoff takes over, never sit silent.
        this.writeQueue.setOnStuck(() -> scheduler.execute(() -> {
            BluetoothGatt g = gatt;
            if (g != null) {
                failConnection(g, "Bluetooth write wedged "
                        + "(no write callbacks); reconnecting");
            }
        }));
        BluetoothManager bm = (BluetoothManager)
                context.getSystemService(Context.BLUETOOTH_SERVICE);
        if (bm != null) adapter = bm.getAdapter();
    }

    public boolean isAvailable() {
        return adapter != null && adapter.isEnabled();
    }

    public boolean isScanning() { return scanning; }

    /** GATT object exists (connecting or connected). */
    public boolean isConnected() { return gatt != null; }

    /** STATE_CONNECTED seen for the current GATT. */
    public boolean isLinkUp() { return gatt != null && linkUp; }

    /**
     * Truly ready for Ferrite frames: link up, writable data
     * characteristic found and notification descriptors written.
     */
    public boolean isReady() {
        return gatt != null && linkUp && readyFired
                && writeChar != null;
    }

    public String connectedName() { return connectedName; }

    /** Negotiated BLE MTU (23 until/unless a larger one lands). */
    public int mtu() { return writeQueue.mtu(); }

    private volatile long lastPriorityRequestAt;

    /**
     * Re-ask for a short connection interval before a large
     * frame (field 2026-12-26: MTU 23, ~86 B BBS frame
     * garbled on every attempt). Priority was requested once
     * at connect; Android/the module may have relaxed it
     * since, and a long interval batches queued chunk writes
     * into bursts at the module. Throttled; best effort.
     */
    private void requestHighPriorityForLargeFrame(int len) {
        // Only truly large frames (BBS fragments): XL_THRESHOLD
        // dropped to 20 in v0.2.29 for pacing, which also made
        // every HELLO/chat frame re-request connection priority
        // — a parameter update right at connect time, the same
        // build that then struggled to connect (field
        // 2026-12-26). Pacing keeps XL from 20 B; the priority
        // re-request keeps its v0.2.28 threshold.
        if (len <= 64) return;
        long now = System.currentTimeMillis();
        if (now - lastPriorityRequestAt < 10000) return;
        lastPriorityRequestAt = now;
        BluetoothGatt g = gatt;
        if (g == null) return;
        try {
            g.requestConnectionPriority(
                    BluetoothGatt.CONNECTION_PRIORITY_HIGH);
        } catch (RuntimeException ignored) { }
    }

    private final ScanCallback scanCallback = new ScanCallback() {
        @Override public void onScanResult(int type, ScanResult result) {
            BluetoothDevice device = result.getDevice();
            synchronized (lock) {
                for (BluetoothDevice d : found) {
                    if (d.getAddress().equals(device.getAddress())) {
                        return;
                    }
                }
                found.add(device);
            }
            String name = device.getName();
            listener.onDeviceFound(name == null ? "(no name)" : name,
                    device.getAddress(), result.getRssi());
        }
        @Override public void onScanFailed(int errorCode) {
            scanning = false;
            listener.onLog("BLE scan failed (" + errorCode
                    + ") — check Bluetooth is on and try again");
        }
    };

    public void startScan() {
        if (!isAvailable()) {
            listener.onLog("Bluetooth is off or unavailable.");
            return;
        }
        synchronized (lock) { found.clear(); }
        scanner = adapter.getBluetoothLeScanner();
        if (scanner == null) {
            listener.onLog("No BLE scanner.");
            return;
        }
        try {
            scanning = true;
            scanner.startScan(scanCallback);
            listener.onLog("Scanning for BLE devices (look for your Monkey Talkie)...");
        } catch (RuntimeException e) {
            scanning = false;
            listener.onLog("BLE scan could not start: "
                    + e.getMessage());
        }
    }

    public void stopScan() {
        try {
            if (scanner != null && scanning) {
                scanner.stopScan(scanCallback);
            }
        } catch (RuntimeException ignored) { }
        scanning = false;
    }

    public void connect(String address) {
        stopScan();
        disconnect();
        if (!isAvailable()) {
            // Truthful state for the UI/reconnect logic instead
            // of a silent "Connecting…" forever.
            listener.onLog("Bluetooth is off — cannot connect to "
                    + "the Monkey Talkie");
            listener.onDisconnected();
            return;
        }
        BluetoothDevice device;
        try {
            device = adapter.getRemoteDevice(address);
        } catch (IllegalArgumentException e) {
            listener.onLog("Bad Bluetooth address: " + address);
            listener.onDisconnected();
            return;
        }
        listener.onLog("Connecting to " + address + " ...");
        BluetoothGatt g = device.connectGatt(context, false,
                gattCallback);
        gatt = g;
        if (g == null) {
            listener.onLog("Android refused the Bluetooth "
                    + "connection; try again");
            listener.onDisconnected();
            return;
        }
        // Watchdog: a connect that never answers must surface as
        // a disconnect (auto-reconnect/backoff), not hang.
        scheduler.schedule(() -> {
            if (g == gatt && !linkUp) {
                failConnection(g, "Bluetooth connect timed out; "
                        + "reconnecting");
            }
        }, CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS);
    }

    /**
     * Manual/internal disconnect. Does not fire onDisconnected:
     * the caller (user tap, or connect() replacing the link)
     * owns the state change; unexpected drops fire it via the
     * GATT callback / watchdogs.
     */
    public void disconnect() {
        BluetoothGatt g;
        synchronized (lock) {
            g = gatt;
            gatt = null;
            writeChar = null;
            linkUp = false;
            readyFired = false;
            discoverStarted = false;
            servicesDiscovered = false;
            descriptorQueue.clear();
            descriptorAttempts = 0;
        }
        writeQueue.clear();
        if (g != null) {
            try { g.disconnect(); } catch (RuntimeException ignored) { }
            try { g.close(); } catch (RuntimeException ignored) { }
        }
    }

    /**
     * Unexpected link failure: clean GATT hygiene (disconnect +
     * close, cache refresh attempt), truthful onDisconnected so
     * auto-reconnect with backoff runs. Stale GATT objects are
     * ignored.
     */
    private void failConnection(BluetoothGatt g, String reason) {
        synchronized (lock) {
            if (g != gatt) return;
            gatt = null;
            writeChar = null;
            linkUp = false;
            readyFired = false;
            discoverStarted = false;
            servicesDiscovered = false;
            descriptorQueue.clear();
            descriptorAttempts = 0;
        }
        connectedName = "";
        writeQueue.clear();
        listener.onLog(reason);
        refreshCache(g);
        try { g.disconnect(); } catch (RuntimeException ignored) { }
        try { g.close(); } catch (RuntimeException ignored) { }
        listener.onDisconnected();
    }

    /**
     * Best-effort GATT cache refresh (hidden API) after a failed
     * discovery/session: stale cached services are a classic
     * cause of "connects but nothing works" until Bluetooth is
     * toggled. Guarded; failure is fine.
     */
    private void refreshCache(BluetoothGatt g) {
        try {
            Method refresh = g.getClass().getMethod("refresh");
            refresh.invoke(g);
        } catch (Exception ignored) { }
    }

    /**
     * Queue one whole frame to the radio, chunked and paced
     * (GattWriteQueue). False = refused (link down / queue full),
     * logged — never a silent drop the session layer waits on.
     */
    public boolean write(byte[] data) {
        if (!isReady()) {
            listener.onLog("BLE write refused: Monkey Talkie link "
                    + "not ready (" + data.length + " B frame)");
            return false;
        }
        requestHighPriorityForLargeFrame(data.length);
        return writeQueue.enqueue(data);
    }

    /** Slow-profile frame: the bad-frame retry path. */
    public boolean writeSlow(byte[] data) {
        if (!isReady()) {
            listener.onLog("BLE write refused: Monkey Talkie link "
                    + "not ready (" + data.length + " B frame)");
            return false;
        }
        requestHighPriorityForLargeFrame(data.length);
        return writeQueue.enqueueSlow(data);
    }

    /** One chunk out; false when Android refuses to start the write. */
    private boolean sendChunk(byte[] chunk) {
        BluetoothGatt g = gatt;
        BluetoothGattCharacteristic ch = writeChar;
        if (g == null || ch == null) return false;
        int writeType = GattWriteQueue.useWriteWithResponse(
                ch.getProperties())
                ? BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                : BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE;
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                // Value passed by copy: no shared-characteristic
                // mutation race with the next chunk.
                return g.writeCharacteristic(ch, chunk, writeType)
                        == BluetoothGatt.GATT_SUCCESS;
            }
            ch.setValue(chunk);
            ch.setWriteType(writeType);
            return g.writeCharacteristic(ch);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private void pumpDescriptors(BluetoothGatt g) {
        BluetoothGattDescriptor d;
        synchronized (lock) {
            if (g != gatt) return;
            d = descriptorQueue.peek();
        }
        if (d == null) {
            // Notifications are on: data writes may go, and only now
            // is the transport ready for the Ferrite HELLO.
            writeQueue.setPaused(false);
            boolean fire;
            synchronized (lock) {
                fire = !readyFired && writeChar != null && g == gatt;
                if (fire) readyFired = true;
            }
            if (fire) {
                listener.onReady(shortUuid(writeChar.getUuid()));
            }
            return;
        }
        boolean started;
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                started = g.writeDescriptor(d,
                        BluetoothGattDescriptor
                                .ENABLE_NOTIFICATION_VALUE)
                        == BluetoothGatt.GATT_SUCCESS;
            } else {
                d.setValue(BluetoothGattDescriptor
                        .ENABLE_NOTIFICATION_VALUE);
                started = g.writeDescriptor(d);
            }
        } catch (RuntimeException e) {
            started = false;
        }
        if (!started) {
            boolean giveUp;
            synchronized (lock) {
                descriptorAttempts++;
                giveUp = descriptorAttempts
                        >= GattWriteQueue.MAX_ATTEMPTS;
                if (giveUp) {
                    descriptorQueue.poll();
                    descriptorAttempts = 0;
                }
            }
            if (giveUp) {
                listener.onLog("Notification descriptor write refused "
                        + GattWriteQueue.MAX_ATTEMPTS
                        + " times; continuing without it (radio "
                        + "pushes may not arrive)");
                pumpDescriptors(g);
            } else {
                listener.onLog("Notification descriptor write "
                        + "refused; retrying shortly");
                scheduler.schedule(() -> pumpDescriptors(g),
                        200, TimeUnit.MILLISECONDS);
            }
            return;
        }
        // Watchdog: a descriptor callback that never arrives
        // used to leave the link paused and unready forever.
        final BluetoothGattDescriptor expected = d;
        scheduler.schedule(() -> {
            boolean stuck;
            synchronized (lock) {
                stuck = g == gatt && !readyFired
                        && descriptorQueue.peek() == expected;
                if (stuck) {
                    descriptorQueue.poll();
                    descriptorAttempts = 0;
                }
            }
            if (stuck) {
                listener.onLog("Notification descriptor write "
                        + "timed out; continuing (radio pushes "
                        + "may not arrive)");
                pumpDescriptors(g);
            }
        }, DESCRIPTOR_TIMEOUT_MS, TimeUnit.MILLISECONDS);
    }

    private void startDiscover(BluetoothGatt g) {
        synchronized (lock) {
            if (g != gatt || discoverStarted) return;
            discoverStarted = true;
        }
        boolean started;
        try {
            started = g.discoverServices();
        } catch (RuntimeException e) {
            started = false;
        }
        if (!started) {
            listener.onLog("Service discovery refused by Android; "
                    + "retrying shortly");
            synchronized (lock) { discoverStarted = false; }
            scheduler.schedule(() -> startDiscover(g),
                    300, TimeUnit.MILLISECONDS);
            return;
        }
        scheduler.schedule(() -> {
            if (g == gatt && !servicesDiscovered) {
                failConnection(g, "Bluetooth service discovery "
                        + "timed out; reconnecting");
            }
        }, DISCOVER_TIMEOUT_MS, TimeUnit.MILLISECONDS);
    }

    private final BluetoothGattCallback gattCallback =
            new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(
                BluetoothGatt g, int status, int newState) {
            if (g != gatt) {
                // Stale callback from a previous connection attempt:
                // never let it kill the current session.
                if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    try { g.close(); } catch (RuntimeException ignored) { }
                }
                return;
            }
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                String name = g.getDevice().getName();
                connectedName = name == null
                        ? g.getDevice().getAddress() : name;
                synchronized (lock) {
                    linkUp = true;
                    writeChar = null;
                    descriptorQueue.clear();
                    descriptorAttempts = 0;
                    discoverStarted = false;
                    servicesDiscovered = false;
                    readyFired = false;
                }
                writeQueue.clear();
                writeQueue.setPaused(true);
                // Short connection interval: in the background a
                // long interval + slave latency batches queued
                // chunk writes into bursts at the module, which
                // is exactly how long frames garble.
                try {
                    g.requestConnectionPriority(
                            BluetoothGatt.CONNECTION_PRIORITY_HIGH);
                } catch (RuntimeException ignored) { }
                listener.onLog("Connected to " + connectedName
                        + ". Requesting MTU 512...");
                listener.onConnected(connectedName);
                // One GATT operation at a time: discover only after
                // the MTU answer (or a fallback delay if it never
                // comes), never back-to-back with requestMtu.
                boolean mtuStarted;
                try {
                    mtuStarted = g.requestMtu(512);
                } catch (RuntimeException e) {
                    mtuStarted = false;
                }
                if (!mtuStarted) {
                    listener.onLog("MTU request refused; discovering "
                            + "services at the default MTU");
                    startDiscover(g);
                } else {
                    scheduler.schedule(() -> {
                        if (!discoverStarted && g == gatt) {
                            listener.onLog("No MTU answer; "
                                    + "discovering services anyway");
                            startDiscover(g);
                        }
                    }, 2000, TimeUnit.MILLISECONDS);
                }
            } else if (newState
                    == BluetoothProfile.STATE_DISCONNECTED) {
                boolean wasCurrent;
                synchronized (lock) {
                    wasCurrent = gatt == g;
                    if (wasCurrent) {
                        gatt = null;
                        writeChar = null;
                        linkUp = false;
                        readyFired = false;
                        descriptorQueue.clear();
                        descriptorAttempts = 0;
                        discoverStarted = false;
                        servicesDiscovered = false;
                    }
                }
                try { g.close(); } catch (RuntimeException ignored) { }
                if (!wasCurrent) {
                    // Stale GATT (replaced by a reconnect, or the
                    // manual disconnect() already cleared it):
                    // firing onDisconnected here would tear down
                    // the new link / schedule a bogus reconnect —
                    // one of the reconnect-storm ingredients in
                    // the 2026-12-25 key-set reset loop.
                    return;
                }
                listener.onLog("Disconnected"
                        + (status != BluetoothGatt.GATT_SUCCESS
                                ? " (status " + status + ")" : "")
                        + ".");
                connectedName = "";
                writeQueue.clear();
                listener.onDisconnected();
            }
        }

        @Override public void onServicesDiscovered(
                BluetoothGatt g, int status) {
            if (g != gatt) return; // stale, see class comment
            servicesDiscovered = true;
            if (status != BluetoothGatt.GATT_SUCCESS) {
                failConnection(g, "Bluetooth service discovery "
                        + "failed (status " + status
                        + "); reconnecting");
                return;
            }
            BluetoothGattCharacteristic fallbackWrite = null;
            BluetoothGattCharacteristic chosen = null;
            List<BluetoothGattDescriptor> descriptors =
                    new ArrayList<>();
            for (BluetoothGattService service : g.getServices()) {
                for (BluetoothGattCharacteristic ch
                        : service.getCharacteristics()) {
                    String u = shortUuid(ch.getUuid());
                    int props = ch.getProperties();
                    boolean notify = (props
                            & BluetoothGattCharacteristic
                                    .PROPERTY_NOTIFY) != 0;
                    boolean writable = (props
                            & (BluetoothGattCharacteristic.PROPERTY_WRITE
                            | BluetoothGattCharacteristic
                                    .PROPERTY_WRITE_NO_RESPONSE)) != 0;
                    if ((u.equals("ffe1") || u.equals("ff32"))
                            && notify) {
                        g.setCharacteristicNotification(ch, true);
                        BluetoothGattDescriptor d =
                                ch.getDescriptor(CCCD);
                        if (d != null) descriptors.add(d);
                        listener.onLog("  notifications on " + u);
                    }
                    if (writable && !u.equals("ff31")) {
                        // Prefer the known data characteristics.
                        if (u.equals("ffe1") || u.equals("ff32")) {
                            if (chosen == null
                                    || shortUuid(chosen.getUuid())
                                            .equals("ff32")
                                            && u.equals("ffe1")) {
                                chosen = ch;
                            }
                        } else if (fallbackWrite == null) {
                            fallbackWrite = ch;
                        }
                    }
                }
            }
            if (chosen == null) chosen = fallbackWrite;
            if (chosen == null) {
                failConnection(g, "No writable data characteristic "
                        + "found — is this the Monkey Talkie? "
                        + "Disconnecting");
                return;
            }
            synchronized (lock) {
                if (g != gatt) return;
                writeChar = chosen;
                descriptorQueue.clear();
                descriptorQueue.addAll(descriptors);
                descriptorAttempts = 0;
            }
            listener.onLog("Data characteristic: "
                    + shortUuid(chosen.getUuid()) + " (write"
                    + (GattWriteQueue.useWriteWithResponse(
                            chosen.getProperties())
                            ? " with response" : " without response")
                    + ", MTU " + writeQueue.mtu() + ", chunk "
                    + writeQueue.chunkSize() + " B), notifications "
                    + "queued: " + descriptors.size());
            // onReady (and with it the Ferrite HELLO) fires from
            // pumpDescriptors once the CCCD writes have completed.
            pumpDescriptors(g);
        }

        @Override public void onDescriptorWrite(BluetoothGatt g,
                BluetoothGattDescriptor descriptor, int status) {
            if (g != gatt) return; // stale, see class comment
            if (status != BluetoothGatt.GATT_SUCCESS) {
                listener.onLog("Notification descriptor write status "
                        + status + " (continuing)");
            }
            synchronized (lock) {
                // Poll only if this is still the head (the
                // watchdog may already have moved past it).
                if (descriptorQueue.peek() == descriptor) {
                    descriptorQueue.poll();
                }
                descriptorAttempts = 0;
            }
            pumpDescriptors(g);
        }

        @Override public void onCharacteristicWrite(BluetoothGatt g,
                BluetoothGattCharacteristic ch, int status) {
            if (g != gatt) return; // stale, see class comment
            // Status matters: a failed chunk is retried by the
            // queue instead of silently garbling the frame.
            writeQueue.onWriteComplete(
                    status == BluetoothGatt.GATT_SUCCESS);
        }

        @Override public void onMtuChanged(BluetoothGatt g, int mtu,
                int status) {
            if (g != gatt) return; // stale, see class comment
            if (status == BluetoothGatt.GATT_SUCCESS) {
                writeQueue.setMtu(mtu);
                listener.onLog("MTU " + mtu + " negotiated; "
                        + "discovering services...");
            } else {
                listener.onLog("MTU negotiation status " + status
                        + "; discovering services at MTU "
                        + writeQueue.mtu());
            }
            startDiscover(g);
        }

        @Override public void onCharacteristicChanged(
                BluetoothGatt g, BluetoothGattCharacteristic ch) {
            if (g != gatt) return; // stale, see class comment
            byte[] value = ch.getValue();
            if (value != null && value.length > 0) {
                listener.onBytes(value.clone());
            }
        }

        // API 33+ delivers the value directly; overriding this
        // replaces the deprecated callback there, so both exist.
        @Override public void onCharacteristicChanged(
                BluetoothGatt g, BluetoothGattCharacteristic ch,
                byte[] value) {
            if (g != gatt) return;
            if (value != null && value.length > 0) {
                listener.onBytes(value.clone());
            }
        }
    };

    private static String shortUuid(UUID uuid) {
        String s = uuid.toString();
        if (s.startsWith("0000")
                && s.endsWith("-0000-1000-8000-00805f9b34fb")) {
            return s.substring(4, 8);
        }
        return s;
    }
}
