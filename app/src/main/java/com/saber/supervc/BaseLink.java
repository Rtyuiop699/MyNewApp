package com.saber.supervc;

import android.content.Context;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

/** منطق مشترك: الكتابة على خيط مستقل، وإبلاغ الفصل مرة واحدة فقط. */
public abstract class BaseLink implements DeviceLink {
    protected final Context context;
    protected final ConnectionConfig config;
    protected final Listener listener;

    protected volatile boolean connected = false;
    private volatile boolean closed = false;
    private final AtomicBoolean ended = new AtomicBoolean(false);
    private final ExecutorService writer = Executors.newSingleThreadExecutor();

    protected BaseLink(Context context, ConnectionConfig config, Listener listener) {
        this.context = context.getApplicationContext();
        this.config = config;
        this.listener = listener;
    }

    protected abstract void write(byte[] data) throws Exception;
    protected abstract void doClose();

    protected void markConnected() {
        connected = true;
        listener.onConnected();
    }

    protected void fail(String reason) {
        if (closed || !ended.compareAndSet(false, true)) return;
        connected = false;
        listener.onDisconnected(reason);
    }

    @Override
    public void send(final byte[] data) {
        if (!connected || closed) return;
        try {
            writer.execute(() -> {
                try {
                    write(data);
                } catch (Exception e) {
                    fail("خطأ في الإرسال: " + e.getMessage());
                }
            });
        } catch (RejectedExecutionException ignored) {
        }
    }

    @Override
    public boolean isConnected() { return connected; }

    @Override
    public void close() {
        closed = true;
        connected = false;
        writer.shutdownNow();
        new Thread(this::doClose, "link-close").start();
    }
}
