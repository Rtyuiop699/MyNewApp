package com.saber.supervc;

import android.content.Context;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.Arrays;

/** اتصال TCP مباشر مع ESP32/ESP8266 (يعمل الجهاز كـ TCP server). */
public class WifiLink extends BaseLink {
    private Socket socket;
    private OutputStream out;

    public WifiLink(Context c, ConnectionConfig cfg, Listener l) { super(c, cfg, l); }

    @Override public String name() { return "Wi-Fi"; }

    @Override
    public void connect() {
        new Thread(() -> {
            try {
                String host = config.getWifiHost();
                if (host.isEmpty()) { fail("أدخل عنوان IP في الإعدادات"); return; }

                socket = new Socket();
                socket.connect(new InetSocketAddress(host, config.getWifiPort()), 4000);
                socket.setTcpNoDelay(true);
                socket.setKeepAlive(true);

                InputStream in = socket.getInputStream();
                out = socket.getOutputStream();
                markConnected();

                byte[] buf = new byte[1024];
                int n;
                while ((n = in.read(buf)) != -1) {
                    if (n > 0) listener.onData(Arrays.copyOf(buf, n));
                }
                fail("أغلق الجهاز الاتصال");
            } catch (Exception e) {
                fail("فشل اتصال Wi-Fi: " + e.getMessage());
            }
        }, "wifi-link").start();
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
