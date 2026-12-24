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
 * Writes are chunked to 20 bytes and paced through the GATT write
 * callback, because the module forwards in 20-byte notifications and
 * drops bytes when flooded (firmware LINK-36). By DX Jungle.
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
    private static final int CHUNK = 20;

    private final Context context;
    private final Listener listener;
    private BluetoothAdapter adapter;
    private BluetoothLeScanner scanner;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic writeChar;
    private final List<BluetoothDevice> found = new ArrayList<>();
    private boolean scanning;
    private String connectedName = "";

    // GATT operations are strictly one-at-a-time on Android: queue
    // descriptor writes first, then data writes.
    private final Deque<BluetoothGattDescriptor> descriptorQueue = new ArrayDeque<>();
    private final Deque<byte[]> writeQueue = new ArrayDeque<>();
    private boolean writeBusy;

    public BtManager(Context context, Listener listener) {
        this.context = context;
        this.listener = listener;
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
            writeBusy = false;
            g.disconnect();
            g.close();
        }
    }

    /** Queue bytes to the radio, chunked and paced. */
    public synchronized void write(byte[] data) {
        if (gatt == null || writeChar == null) return;
        for (int i = 0; i < data.length; i += CHUNK) {
            int n = Math.min(CHUNK, data.length - i);
            byte[] chunk = new byte[n];
            System.arraycopy(data, i, chunk, 0, n);
            writeQueue.add(chunk);
        }
        pumpWrites();
    }

    private synchronized void pumpWrites() {
        if (writeBusy || gatt == null || writeChar == null
                || writeQueue.isEmpty() || !descriptorQueue.isEmpty()) {
            return;
        }
        byte[] chunk = writeQueue.poll();
        writeChar.setValue(chunk);
        int props = writeChar.getProperties();
        writeChar.setWriteType(
                (props & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
                        ? BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                        : BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
        writeBusy = gatt.writeCharacteristic(writeChar);
        if (!writeBusy) {
            listener.onLog("BLE write refused by Android; retrying shortly");
            writeQueue.addFirst(chunk);
        }
    }

    private void pumpDescriptors(BluetoothGatt g) {
        BluetoothGattDescriptor d = descriptorQueue.peek();
        if (d == null) {
            synchronized (this) { pumpWrites(); }
            return;
        }
        d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
        if (!g.writeDescriptor(d)) {
            descriptorQueue.poll();
            pumpDescriptors(g);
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
                listener.onLog("Connected to " + connectedName
                        + ". Requesting MTU 512, discovering services...");
                g.requestMtu(512);
                g.discoverServices();
                listener.onConnected(connectedName);
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                listener.onLog("Disconnected.");
                if (gatt == g) {
                    gatt = null;
                    writeChar = null;
                }
                connectedName = "";
                synchronized (BtManager.this) {
                    writeQueue.clear();
                    descriptorQueue.clear();
                    writeBusy = false;
                }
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
                    + shortUuid(writeChar.getUuid()) + " (write), "
                    + "notifications queued: " + descriptorQueue.size());
            pumpDescriptors(g);
            listener.onReady(shortUuid(writeChar.getUuid()));
        }

        @Override public void onDescriptorWrite(BluetoothGatt g,
                BluetoothGattDescriptor descriptor, int status) {
            if (g != gatt) return; // stale, see class comment
            descriptorQueue.poll();
            pumpDescriptors(g);
        }

        @Override public void onCharacteristicWrite(BluetoothGatt g,
                BluetoothGattCharacteristic ch, int status) {
            if (g != gatt) return; // stale, see class comment
            synchronized (BtManager.this) {
                writeBusy = false;
                // Small pacing gap: the module drops bytes when flooded.
                new Thread(() -> {
                    try { Thread.sleep(30); } catch (InterruptedException ignored) { }
                    synchronized (BtManager.this) { pumpWrites(); }
                }, "jl1-bt-pace").start();
            }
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
