package com.saber.supervc;

/** واجهة موحّدة لكل أنواع الاتصال. الاستدعاءات تأتي من خيوط خلفية. */
public interface DeviceLink {
    interface Listener {
        void onConnected();
        void onDisconnected(String reason);
        void onData(byte[] data);
    }

    String name();
    void connect();
    void send(byte[] data);
    boolean isConnected();
    void close();
}
