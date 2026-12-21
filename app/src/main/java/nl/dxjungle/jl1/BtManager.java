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

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * EXPERIMENTAL Bluetooth LE link to the Monkey Talkie (RT-950 Pro BLE
 * module: GATT ff31 control / ff32 + ffe1 data, MTU 512, from public
 * reverse engineering). The Monkey/Ferrite firmware does not expose a
 * JL1 companion protocol over BLE yet, so v0.1 only scans, connects,
 * lists services/characteristics and logs received bytes. The planned
 * companion protocol is designed in docs/BT-COMPANION.md. This class
 * deliberately does not implement the stock programming protocol.
 */
@SuppressLint("MissingPermission")
public class BtManager {
    public interface Listener {
        void onDeviceFound(String name, String address, int rssi);
        void onLog(String line);
        void onConnected(String name);
        void onDisconnected();
    }

    private static final UUID CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

    private final Context context;
    private final Listener listener;
    private BluetoothAdapter adapter;
    private BluetoothLeScanner scanner;
    private BluetoothGatt gatt;
    private final List<BluetoothDevice> found = new ArrayList<>();
    private boolean scanning;

    public BtManager(Context context, Listener listener) {
        this.context = context;
        this.listener = listener;
        BluetoothManager bm = (BluetoothManager) context.getSystemService(Context.BLUETOOTH_SERVICE);
        if (bm != null) adapter = bm.getAdapter();
    }

    public boolean isAvailable() { return adapter != null && adapter.isEnabled(); }
    public boolean isScanning() { return scanning; }
    public boolean isConnected() { return gatt != null; }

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
        if (!isAvailable()) { listener.onLog("Bluetooth is off or unavailable."); return; }
        found.clear();
        scanner = adapter.getBluetoothLeScanner();
        if (scanner == null) { listener.onLog("No BLE scanner."); return; }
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
        BluetoothDevice device = adapter.getRemoteDevice(address);
        listener.onLog("Connecting to " + address + " ...");
        gatt = device.connectGatt(context, false, gattCallback);
    }

    public void disconnect() {
        if (gatt != null) { gatt.disconnect(); gatt.close(); gatt = null; }
    }

    private final BluetoothGattCallback gattCallback = new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                listener.onLog("Connected. Requesting MTU 512, discovering services...");
                g.requestMtu(512);
                g.discoverServices();
                String name = g.getDevice().getName();
                listener.onConnected(name == null ? g.getDevice().getAddress() : name);
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                listener.onLog("Disconnected.");
                listener.onDisconnected();
                g.close();
                if (gatt == g) gatt = null;
            }
        }

        @Override public void onServicesDiscovered(BluetoothGatt g, int status) {
            for (BluetoothGattService service : g.getServices()) {
                listener.onLog("Service " + shortUuid(service.getUuid()));
                for (BluetoothGattCharacteristic ch : service.getCharacteristics()) {
                    listener.onLog("  Char " + shortUuid(ch.getUuid())
                            + " props=0x" + Integer.toHexString(ch.getProperties()));
                    // Subscribe to the known data characteristics so any
                    // companion traffic shows up in the log.
                    String u = shortUuid(ch.getUuid());
                    if (u.equals("ffe1") || u.equals("ff32")) {
                        g.setCharacteristicNotification(ch, true);
                        BluetoothGattDescriptor d = ch.getDescriptor(CCCD);
                        if (d != null) {
                            d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                            g.writeDescriptor(d);
                        }
                        listener.onLog("  -> notifications on " + u);
                    }
                }
            }
            listener.onLog("Note: JL1 companion protocol is not in the firmware yet; "
                    + "this is a raw BLE explorer for now.");
        }

        @Override public void onCharacteristicChanged(BluetoothGatt g,
                BluetoothGattCharacteristic ch) {
            byte[] value = ch.getValue();
            StringBuilder hex = new StringBuilder();
            if (value != null) {
                for (byte b : value) hex.append(String.format("%02X ", b));
            }
            listener.onLog("RX " + shortUuid(ch.getUuid()) + ": " + hex.toString().trim());
        }
    };

    private static String shortUuid(UUID uuid) {
        String s = uuid.toString();
        // 0000xxxx-0000-1000-8000-00805f9b34fb -> xxxx
        if (s.startsWith("0000") && s.endsWith("-0000-1000-8000-00805f9b34fb")) {
            return s.substring(4, 8);
        }
        return s;
    }
}
