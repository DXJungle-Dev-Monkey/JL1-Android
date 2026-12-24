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

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.UUID;

/**
 * Bluetooth LE transport to the Monkey Talkie (RT-950 Pro BLE module:
 * GATT ff31 control / ff32 + ffe1 data, MTU 512). The module is a
 * transparent UART bridge to the Ferrite link protocol
 * (docs/BT-COMPANION.md): bytes written to the data characteristic
 * arrive at the radio, and radio bytes come back as notifications.
 * Writes go through {@link GattWriteQueue}: one GATT write at a
 * time, chunks of at most 20 bytes (and at most MTU-3), a 60 ms
 * quiet gap after every chunk, write-with-response preferred, and
 * bounded retries when Android refuses or a write fails. The module
 * forwards in 20-byte pieces and drops bytes when flooded (firmware
 * LINK-36: 30 ms gaps lost bytes on the bench, 40 ms lost none).
 * The v0.2.11 path preferred write-without-response with 30 ms
 * pacing that a fresh write could bypass, ignored write status and
 * never retried a refused write — HELLO/CMD frames arrived garbled
 * and the radio answered bad-frame (0x80 seq 0), field bug
 * 2026-12-24. Connect-time GATT operations are also serialised now:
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

    private final Context context;
    private final Listener listener;
    private BluetoothAdapter adapter;
    private BluetoothLeScanner scanner;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic writeChar;
    private final List<BluetoothDevice> found = new ArrayList<>();
    private boolean scanning;
    private String connectedName = "";

    // GATT operations are strictly one-at-a-time on Android:
    // descriptor writes first (data queue paused), then data writes
    // through the paced queue. onReady fires only once the CCCD
    // writes are done, so HELLO cannot race them.
    private final Deque<BluetoothGattDescriptor> descriptorQueue = new ArrayDeque<>();
    private int descriptorAttempts;
    private boolean discoverStarted;
    private boolean readyFired;
    private final GattWriteQueue writeQueue;

    public BtManager(Context context, Listener listener) {
        this.context = context;
        this.listener = listener;
        this.writeQueue = new GattWriteQueue(
                this::sendChunk,
                (ms, r) -> new Thread(() -> {
                    try { Thread.sleep(ms); }
                    catch (InterruptedException ignored) { }
                    r.run();
                }, "jl1-bt-pace").start(),
                line -> listener.onLog(line));
        BluetoothManager bm = (BluetoothManager)
                context.getSystemService(Context.BLUETOOTH_SERVICE);
        if (bm != null) adapter = bm.getAdapter();
    }

    public boolean isAvailable() { return adapter != null && adapter.isEnabled(); }
    public boolean isScanning() { return scanning; }
    public boolean isConnected() { return gatt != null; }
    public boolean isReady() { return gatt != null && writeChar != null; }
    public String connectedName() { return connectedName; }

    private final ScanCallback scanCallback = new ScanCallback() {
        @Override public void onScanResult(int type, ScanResult result) {
            BluetoothDevice device = result.getDevice();
            for (BluetoothDevice d : found) {
                if (d.getAddress().equals(device.getAddress())) return;
            }
            found.add(device);
            String name = device.getName();
            listener.onDeviceFound(name == null ? "(no name)" : name,
                    device.getAddress(), result.getRssi());
        }
        @Override public void onScanFailed(int errorCode) {
            scanning = false;
            listener.onLog("BLE scan failed: " + errorCode);
        }
    };

    public void startScan() {
        if (!isAvailable()) {
            listener.onLog("Bluetooth is off or unavailable.");
            return;
        }
        found.clear();
        scanner = adapter.getBluetoothLeScanner();
        if (scanner == null) {
            listener.onLog("No BLE scanner.");
            return;
        }
        scanning = true;
        scanner.startScan(scanCallback);
        listener.onLog("Scanning for BLE devices (look for your Monkey Talkie)...");
    }

    public void stopScan() {
        if (scanner != null && scanning) scanner.stopScan(scanCallback);
        scanning = false;
    }

    public void connect(String address) {
        if (!isAvailable()) return;
        stopScan();
        disconnect();
        BluetoothDevice device = adapter.getRemoteDevice(address);
        listener.onLog("Connecting to " + address + " ...");
        gatt = device.connectGatt(context, false, gattCallback);
    }

    public void disconnect() {
        if (gatt != null) {
            BluetoothGatt g = gatt;
            gatt = null;
            writeChar = null;
            writeQueue.clear();
            descriptorQueue.clear();
            descriptorAttempts = 0;
            discoverStarted = false;
            readyFired = false;
            g.disconnect();
            g.close();
        }
    }

    /** Queue bytes to the radio, chunked and paced (GattWriteQueue). */
    public void write(byte[] data) {
        if (gatt == null || writeChar == null) return;
        writeQueue.enqueue(data);
    }

    /** One chunk out; false when Android refuses to start the write. */
    private boolean sendChunk(byte[] chunk) {
        BluetoothGatt g = gatt;
        BluetoothGattCharacteristic ch = writeChar;
        if (g == null || ch == null) return false;
        ch.setValue(chunk);
        ch.setWriteType(GattWriteQueue.useWriteWithResponse(
                ch.getProperties())
                ? BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                : BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
        return g.writeCharacteristic(ch);
    }

    private void pumpDescriptors(BluetoothGatt g) {
        BluetoothGattDescriptor d = descriptorQueue.peek();
        if (d == null) {
            // Notifications are on: data writes may go, and only now
            // is the transport ready for the Ferrite HELLO.
            writeQueue.setPaused(false);
            if (!readyFired && writeChar != null) {
                readyFired = true;
                listener.onReady(shortUuid(writeChar.getUuid()));
            }
            return;
        }
        d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
        if (!g.writeDescriptor(d)) {
            descriptorAttempts++;
            if (descriptorAttempts >= GattWriteQueue.MAX_ATTEMPTS) {
                listener.onLog("Notification descriptor write refused "
                        + descriptorAttempts + " times; continuing "
                        + "without it (radio pushes may not arrive)");
                descriptorQueue.poll();
                descriptorAttempts = 0;
                pumpDescriptors(g);
            } else {
                listener.onLog("Notification descriptor write refused; "
                        + "retrying shortly");
                new Thread(() -> {
                    try { Thread.sleep(200); }
                    catch (InterruptedException ignored) { }
                    if (g == gatt) pumpDescriptors(g);
                }, "jl1-bt-desc").start();
            }
        }
    }

    private void startDiscover(BluetoothGatt g) {
        if (g != gatt || discoverStarted) return;
        discoverStarted = true;
        if (!g.discoverServices()) {
            listener.onLog("Service discovery refused by Android; "
                    + "retrying shortly");
            discoverStarted = false;
            new Thread(() -> {
                try { Thread.sleep(300); }
                catch (InterruptedException ignored) { }
                startDiscover(g);
            }, "jl1-bt-discover").start();
        }
    }

    private final BluetoothGattCallback gattCallback = new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(
                BluetoothGatt g, int status, int newState) {
            if (g != gatt) {
                // Stale callback from a previous connection attempt:
                // never let it kill the current session.
                if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    g.close();
                }
                return;
            }
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                String name = g.getDevice().getName();
                connectedName = name == null ? g.getDevice().getAddress() : name;
                writeChar = null;
                descriptorQueue.clear();
                descriptorAttempts = 0;
                discoverStarted = false;
                readyFired = false;
                writeQueue.clear();
                writeQueue.setPaused(true);
                listener.onLog("Connected to " + connectedName
                        + ". Requesting MTU 512...");
                listener.onConnected(connectedName);
                // One GATT operation at a time: discover only after
                // the MTU answer (or a fallback delay if it never
                // comes), never back-to-back with requestMtu.
                if (!g.requestMtu(512)) {
                    listener.onLog("MTU request refused; discovering "
                            + "services at the default MTU");
                    startDiscover(g);
                } else {
                    new Thread(() -> {
                        try { Thread.sleep(2000); }
                        catch (InterruptedException ignored) { }
                        if (!discoverStarted && g == gatt) {
                            listener.onLog("No MTU answer; discovering "
                                    + "services anyway");
                            startDiscover(g);
                        }
                    }, "jl1-bt-mtu").start();
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                listener.onLog("Disconnected.");
                if (gatt == g) {
                    gatt = null;
                    writeChar = null;
                }
                connectedName = "";
                writeQueue.clear();
                descriptorQueue.clear();
                descriptorAttempts = 0;
                discoverStarted = false;
                readyFired = false;
                g.close();
                listener.onDisconnected();
            }
        }

        @Override public void onServicesDiscovered(BluetoothGatt g, int status) {
            if (g != gatt) return; // stale, see class comment
            BluetoothGattCharacteristic fallbackWrite = null;
            for (BluetoothGattService service : g.getServices()) {
                for (BluetoothGattCharacteristic ch : service.getCharacteristics()) {
                    String u = shortUuid(ch.getUuid());
                    int props = ch.getProperties();
                    boolean notify = (props
                            & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0;
                    boolean writable = (props
                            & (BluetoothGattCharacteristic.PROPERTY_WRITE
                            | BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE)) != 0;
                    if ((u.equals("ffe1") || u.equals("ff32")) && notify) {
                        g.setCharacteristicNotification(ch, true);
                        BluetoothGattDescriptor d = ch.getDescriptor(CCCD);
                        if (d != null) descriptorQueue.add(d);
                        listener.onLog("  notifications on " + u);
                    }
                    if (writable && !u.equals("ff31")) {
                        // Prefer the known data characteristics.
                        if (u.equals("ffe1") || u.equals("ff32")) {
                            if (writeChar == null
                                    || shortUuid(writeChar.getUuid()).equals("ff32")
                                            && u.equals("ffe1")) {
                                writeChar = ch;
                            }
                        } else if (fallbackWrite == null) {
                            fallbackWrite = ch;
                        }
                    }
                }
            }
            if (writeChar == null) writeChar = fallbackWrite;
            if (writeChar == null) {
                listener.onLog("No writable data characteristic found — "
                        + "is this the Monkey Talkie?");
                return;
            }
            listener.onLog("Data characteristic: "
                    + shortUuid(writeChar.getUuid()) + " (write"
                    + (GattWriteQueue.useWriteWithResponse(
                            writeChar.getProperties())
                            ? " with response" : " without response")
                    + ", MTU " + writeQueue.mtu() + ", chunk "
                    + writeQueue.chunkSize() + " B), notifications "
                    + "queued: " + descriptorQueue.size());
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
            descriptorQueue.poll();
            descriptorAttempts = 0;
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

        @Override public void onCharacteristicChanged(BluetoothGatt g,
                BluetoothGattCharacteristic ch) {
            if (g != gatt) return; // stale, see class comment
            byte[] value = ch.getValue();
            if (value != null && value.length > 0) {
                listener.onBytes(value.clone());
            }
        }
    };

    private static String shortUuid(UUID uuid) {
        String s = uuid.toString();
        if (s.startsWith("0000") && s.endsWith("-0000-1000-8000-00805f9b34fb")) {
            return s.substring(4, 8);
        }
        return s;
    }
}
