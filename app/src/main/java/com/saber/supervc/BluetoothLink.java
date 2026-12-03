package com.saber.supervc;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothSocket;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.core.content.ContextCompat;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.UUID;

/** Bluetooth Classic (SPP): HC-05 / HC-06 / ESP32 BluetoothSerial. لا يدعم BLE. */
@SuppressLint("MissingPermission")
public class BluetoothLink extends BaseLink {
    private static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");

    private BluetoothSocket socket;
    private OutputStream out;

    public BluetoothLink(Context c, ConnectionConfig cfg, Listener l) { super(c, cfg, l); }

    @Override public String name() { return "Bluetooth"; }

    @Override
    public void connect() {
        new Thread(() -> {
            try {
                if (Build.VERSION.SDK_INT >= 31 && ContextCompat.checkSelfPermission(
                        context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                    fail("صلاحية Bluetooth غير ممنوحة");
                    return;
                }
                BluetoothManager bm = (BluetoothManager) context.getSystemService(Context.BLUETOOTH_SERVICE);
                BluetoothAdapter adapter = bm == null ? null : bm.getAdapter();
                if (adapter == null) { fail("Bluetooth غير مدعوم"); return; }
                if (!adapter.isEnabled()) { fail("Bluetooth متوقف"); return; }

                String addr = config.getBtAddress();
                if (addr.isEmpty() || !BluetoothAdapter.checkBluetoothAddress(addr)) {
                    fail("اختر جهاز Bluetooth من الإعدادات");
                    return;
                }
                BluetoothDevice device = adapter.getRemoteDevice(addr);
                adapter.cancelDiscovery();
                socket = device.createRfcommSocketToServiceRecord(SPP);
                socket.connect();

                InputStream in = socket.getInputStream();
                out = socket.getOutputStream();
                markConnected();

                byte[] buf = new byte[1024];
                int n;
                while ((n = in.read(buf)) != -1) {
                    if (n > 0) listener.onData(Arrays.copyOf(buf, n));
                }
                fail("انقطع اتصال Bluetooth");
            } catch (Exception e) {
                fail("فشل اتصال Bluetooth: " + e.getMessage());
            }
        }, "bt-link").start();
    }

    @Override
    protected void write(byte[] data) throws Exception {
        if (out != null) {
            out.write(data);
            out.flush();
        }
    }

    @Override
    protected void doClose() {
        try { if (socket != null) socket.close(); } catch (Exception ignored) { }
    }
}
