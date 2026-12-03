package com.saber.supervc;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * نقطة الاتصال الوحيدة في التطبيق (Singleton). تُنشئ الرابط المناسب حسب الإعدادات،
 * وتتولى إعادة الاتصال وسجل الترمينال وأسلوب إرسال الإيماءات.
 * كل الاستدعاءات العامة تتم على الخيط الرئيسي.
 */
public class ConnectionManager {
    public static final int TX = 0, RX = 1, SYS = 2;
    private static final int MAX_HISTORY = 300;
    private static final int MAX_RETRIES = 5;

    public static class LogEntry {
        public final long time = System.currentTimeMillis();
        public final int type;
        public final String text;
        LogEntry(int type, String text) { this.type = type; this.text = text; }
    }

    public interface Listener {
        void onState(boolean connected, String message);
        void onLog(LogEntry entry);
    }

    private static ConnectionManager instance;

    public static synchronized ConnectionManager get(Context c) {
        if (instance == null) instance = new ConnectionManager(c.getApplicationContext());
        return instance;
    }

    private final Context ctx;
    private final ConnectionConfig config;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private final ArrayList<LogEntry> history = new ArrayList<>();
    private final StringBuilder rxBuf = new StringBuilder();

    private DeviceLink link;
    private boolean connected = false;
    private boolean userClosed = true;
    private int retries = 0;
    private String status = "غير متصل";

    private int lastFingers = -1;
    private long lastSendTime = 0;

    private final Runnable retryRunnable = this::startLink;

    private ConnectionManager(Context c) {
        ctx = c;
        config = new ConnectionConfig(c);
    }

    public ConnectionConfig config() { return config; }
    public boolean isConnected() { return connected; }
    public String getStatus() { return status; }
    public List<LogEntry> getHistory() { return history; }
    public void addListener(Listener l) { if (!listeners.contains(l)) listeners.add(l); }
    public void removeListener(Listener l) { listeners.remove(l); }

    // ---------------- الاتصال ----------------

    public void connect() {
        userClosed = false;
        retries = 0;
        startLink();
    }

    public void disconnect() {
        userClosed = true;
        main.removeCallbacks(retryRunnable);
        closeLink();
        setState(false, "غير متصل");
    }

    public void reconnect() {
        disconnect();
        connect();
    }

    private void startLink() {
        main.removeCallbacks(retryRunnable);
        closeLink();

        final DeviceLink[] holder = new DeviceLink[1];
        DeviceLink.Listener l = new DeviceLink.Listener() {
            @Override public void onConnected() {
                main.post(() -> {
                    if (link != holder[0]) return;
                    connected = true;
                    retries = 0;
                    setState(true, "متصل (" + holder[0].name() + ")");
                });
            }
            @Override public void onDisconnected(final String reason) {
                main.post(() -> {
                    if (link != holder[0]) return;
                    DeviceLink dead = link;
                    link = null;
                    connected = false;
                    dead.close();
                    setState(false, reason);
                    scheduleRetry();
                });
            }
            @Override public void onData(final byte[] data) {
                main.post(() -> { if (link == holder[0]) handleRx(data); });
            }
        };

        switch (config.getLinkType()) {
            case ConnectionConfig.LINK_BLUETOOTH: holder[0] = new BluetoothLink(ctx, config, l); break;
            case ConnectionConfig.LINK_WIFI:      holder[0] = new WifiLink(ctx, config, l); break;
            default:                              holder[0] = new UsbLink(ctx, config, l); break;
        }
        link = holder[0];
        setState(false, "جارٍ الاتصال عبر " + link.name() + "...");
        link.connect();
    }

    private void closeLink() {
        if (link != null) {
            DeviceLink l = link;
            link = null;
            connected = false;
            l.close();
        }
    }

    private void scheduleRetry() {
        if (userClosed || !config.isAutoReconnect() || retries >= MAX_RETRIES) return;
        retries++;
        addLog(SYS, "إعادة المحاولة " + retries + "/" + MAX_RETRIES + " بعد 3 ثوانٍ");
        main.postDelayed(retryRunnable, 3000);
    }

    private void setState(boolean isConnected, String message) {
        status = message;
        addLog(SYS, message);
        for (Listener l : listeners) l.onState(isConnected, message);
    }

    // ---------------- الإرسال ----------------

    /** يرسل نصاً مع نهاية السطر المختارة. يعيد false إن لم يكن هناك اتصال. */
    public boolean sendRaw(String text) {
        if (link == null || !link.isConnected()) return false;
        link.send((text + config.getLineEndingString()).getBytes(StandardCharsets.UTF_8));
        addLog(TX, text);
        return true;
    }

    /** يُستدعى مع كل إطار فيه يد: يطبّق أسلوب الإرسال ثم السكربت أو القالب. */
    public void handleFingers(int n) {
        long now = SystemClock.elapsedRealtime();
        if (config.getSendMode() == ConnectionConfig.SEND_ON_CHANGE) {
            if (n == lastFingers) return;
        } else if (now - lastSendTime < config.getIntervalMs()) {
            return;
        }
        lastFingers = n;
        lastSendTime = now;

        String script = config.getScript();
        if (script.trim().isEmpty()) {
            sendRaw(config.getTemplate().replace("{n}", String.valueOf(n)));
        } else {
            LogicInterpreter.evaluate(n, script, this::sendRaw);
        }
    }

    /** عند اختفاء اليد نصفّر الحالة ليُرسَل العدد نفسه عند عودتها. */
    public void onNoHand() { lastFingers = -1; }

    // ---------------- الاستقبال والسجل ----------------

    private void handleRx(byte[] data) {
        rxBuf.append(new String(data, StandardCharsets.UTF_8));
        int idx;
        while ((idx = rxBuf.indexOf("\n")) >= 0) {
            String line = rxBuf.substring(0, idx).replace("\r", "");
            rxBuf.delete(0, idx + 1);
            if (!line.isEmpty()) addLog(RX, line);
        }
        if (rxBuf.length() > 128) { // نص بلا سطر جديد
            addLog(RX, rxBuf.toString());
            rxBuf.setLength(0);
        }
    }

    private void addLog(int type, String text) {
        LogEntry e = new LogEntry(type, text);
        history.add(e);
        if (history.size() > MAX_HISTORY) history.remove(0);
        for (Listener l : listeners) l.onLog(e);
    }

    public void clearHistory() { history.clear(); }
}
