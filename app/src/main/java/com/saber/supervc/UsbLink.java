package com.saber.supervc;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbManager;
import android.os.Build;

import com.hoho.android.usbserial.driver.UsbSerialDriver;
import com.hoho.android.usbserial.driver.UsbSerialPort;
import com.hoho.android.usbserial.driver.UsbSerialProber;
import com.hoho.android.usbserial.util.SerialInputOutputManager;

import java.util.List;

public class UsbLink extends BaseLink {
    private static final String ACTION_PERMISSION = "com.saber.supervc.USB_PERMISSION";

    private UsbSerialPort port;
    private UsbDeviceConnection usbConnection;
    private SerialInputOutputManager io;
    private BroadcastReceiver receiver;

    public UsbLink(Context c, ConnectionConfig cfg, Listener l) { super(c, cfg, l); }

    @Override public String name() { return "USB"; }

    @Override
    public void connect() {
        final UsbManager manager = (UsbManager) context.getSystemService(Context.USB_SERVICE);
        List<UsbSerialDriver> drivers = UsbSerialProber.getDefaultProber().findAllDrivers(manager);
        if (drivers.isEmpty()) {
            fail("لم يُعثر على جهاز USB متصل");
            return;
        }
        final UsbSerialDriver driver = drivers.get(0);
        final UsbDevice device = driver.getDevice();

        if (manager.hasPermission(device)) {
            openAsync(manager, driver);
            return;
        }

        receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context ctx, Intent intent) {
                unregisterQuietly();
                if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) {
                    openAsync(manager, driver);
                } else {
                    fail("تم رفض إذن USB");
                }
            }
        };
        IntentFilter filter = new IntentFilter(ACTION_PERMISSION);
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            context.registerReceiver(receiver, filter);
        }
        // يجب أن يكون mutable ليضيف النظام EXTRA_PERMISSION_GRANTED، والـ Intent صريح (setPackage)
        Intent intent = new Intent(ACTION_PERMISSION).setPackage(context.getPackageName());
        int flags = Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0;
        manager.requestPermission(device, PendingIntent.getBroadcast(context, 0, intent, flags));
    }

    private void openAsync(final UsbManager manager, final UsbSerialDriver driver) {
        new Thread(() -> {
            try {
                UsbDeviceConnection c = manager.openDevice(driver.getDevice());
                if (c == null) {
                    fail("تعذّر فتح جهاز USB");
                    return;
                }
                usbConnection = c;
                port = driver.getPorts().get(0);
                port.open(c);
                port.setParameters(config.getBaud(), config.getDataBits(), stopBitsConst(), parityConst());
                if (!config.isEsp()) {
                    try { port.setDTR(true); port.setRTS(true); } catch (Exception ignored) { }
                }
                io = new SerialInputOutputManager(port, new SerialInputOutputManager.Listener() {
                    @Override public void onNewData(byte[] data) { listener.onData(data); }
                    @Override public void onRunError(Exception e) { fail("انقطع اتصال USB"); }
                });
                new Thread(io, "usb-io").start();

                int delay = config.getOpenDelayMs();
                if (delay > 0) Thread.sleep(delay); // إعادة تشغيل Arduino بعد فتح المنفذ
                markConnected();
            } catch (Exception e) {
                fail("خطأ USB: " + e.getMessage());
            }
        }, "usb-open").start();
    }

    private int stopBitsConst() {
        return config.getStopBits() == 2 ? UsbSerialPort.STOPBITS_2 : UsbSerialPort.STOPBITS_1;
    }

    private int parityConst() {
        switch (config.getParity()) {
            case 1: return UsbSerialPort.PARITY_ODD;
            case 2: return UsbSerialPort.PARITY_EVEN;
            default: return UsbSerialPort.PARITY_NONE;
        }
    }

    @Override
    protected void write(byte[] data) throws Exception {
        if (port != null) port.write(data, 1000);
    }

    private void unregisterQuietly() {
        try {
            if (receiver != null) context.unregisterReceiver(receiver);
        } catch (Exception ignored) {
        }
        receiver = null;
    }

    @Override
    protected void doClose() {
        unregisterQuietly();
        try { if (io != null) io.stop(); } catch (Exception ignored) { }
        try { if (port != null) port.close(); } catch (Exception ignored) { }
        try { if (usbConnection != null) usbConnection.close(); } catch (Exception ignored) { }
    }
}
