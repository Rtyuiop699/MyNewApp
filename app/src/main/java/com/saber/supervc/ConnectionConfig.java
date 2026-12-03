package com.saber.supervc;

import android.content.Context;
import android.content.SharedPreferences;

/** كل إعدادات الاتصال والإرسال، محفوظة في SharedPreferences. */
public class ConnectionConfig {
    public static final int LINK_USB = 0, LINK_BLUETOOTH = 1, LINK_WIFI = 2;
    public static final String[] LINK_NAMES = {"USB", "Bluetooth (SPP)", "Wi-Fi (TCP)"};

    public static final String[] BOARD_NAMES = {"Arduino Uno", "Arduino Nano", "Arduino Mega", "ESP32", "ESP8266"};
    public static final int[] BOARD_BAUD = {9600, 9600, 9600, 115200, 115200};
    /** Uno/Nano/Mega تعيد التشغيل عند فتح المنفذ فننتظر قبل الإرسال */
    public static final int[] BOARD_OPEN_DELAY_MS = {2000, 2000, 2000, 500, 500};

    public static final int[] BAUD_RATES = {9600, 19200, 38400, 57600, 115200};
    public static final int[] DATA_BITS = {7, 8};
    public static final int[] STOP_BITS = {1, 2};
    public static final String[] PARITY_NAMES = {"None", "Odd", "Even"};
    public static final String[] LINE_ENDING_NAMES = {"بدون", "\\n (LF)", "\\r (CR)", "\\r\\n (CRLF)"};
    public static final String[] LINE_ENDINGS = {"", "\n", "\r", "\r\n"};
    public static final int SEND_ON_CHANGE = 0, SEND_INTERVAL = 1;
    public static final String[] SEND_MODE_NAMES = {"عند تغيّر العدد فقط", "كل فترة زمنية"};

    private final SharedPreferences sp;

    public ConnectionConfig(Context c) {
        sp = c.getApplicationContext().getSharedPreferences("supervc_config", Context.MODE_PRIVATE);
    }

    private void putInt(String k, int v) { sp.edit().putInt(k, v).apply(); }
    private void putStr(String k, String v) { sp.edit().putString(k, v).apply(); }

    public int getLinkType() { return sp.getInt("link", LINK_USB); }
    public void setLinkType(int v) { putInt("link", v); }

    public int getBoard() { return sp.getInt("board", 0); }
    public void setBoard(int v) { putInt("board", v); }
    public boolean isEsp() { return getBoard() >= 3; }
    public int getOpenDelayMs() { return BOARD_OPEN_DELAY_MS[getBoard()]; }

    public int getBaud() { return sp.getInt("baud", 9600); }
    public void setBaud(int v) { putInt("baud", v); }
    public int getDataBits() { return sp.getInt("data_bits", 8); }
    public void setDataBits(int v) { putInt("data_bits", v); }
    public int getStopBits() { return sp.getInt("stop_bits", 1); }
    public void setStopBits(int v) { putInt("stop_bits", v); }
    public int getParity() { return sp.getInt("parity", 0); }
    public void setParity(int v) { putInt("parity", v); }

    public int getLineEnding() { return sp.getInt("line_ending", 1); }
    public void setLineEnding(int v) { putInt("line_ending", v); }
    public String getLineEndingString() { return LINE_ENDINGS[getLineEnding()]; }

    public String getBtAddress() { return sp.getString("bt_addr", ""); }
    public void setBtAddress(String v) { putStr("bt_addr", v); }

    public String getWifiHost() { return sp.getString("wifi_host", ""); }
    public void setWifiHost(String v) { putStr("wifi_host", v); }
    public int getWifiPort() { return sp.getInt("wifi_port", 8080); }
    public void setWifiPort(int v) { putInt("wifi_port", v); }

    public int getSendMode() { return sp.getInt("send_mode", SEND_ON_CHANGE); }
    public void setSendMode(int v) { putInt("send_mode", v); }
    public int getIntervalMs() { return sp.getInt("interval_ms", 100); }
    public void setIntervalMs(int v) { putInt("interval_ms", v); }

    /** قالب أمر الإيماءات، {n} = عدد الأصابع */
    public String getTemplate() { return sp.getString("template", "{n}"); }
    public void setTemplate(String v) { putStr("template", v); }

    public boolean isAutoReconnect() { return sp.getBoolean("auto_reconnect", true); }
    public void setAutoReconnect(boolean v) { sp.edit().putBoolean("auto_reconnect", v).apply(); }

    /** سكربت الإيماءات (يُمرَّر للمفسّر) */
    public String getScript() { return sp.getString("script", ""); }
    public void setScript(String v) { putStr("script", v); }

    public String[] getQuickCommands() {
        String[] parts = sp.getString("quick", "led on|led off|1|0").split("\\|", -1);
        String[] out = {"", "", "", ""};
        for (int i = 0; i < 4 && i < parts.length; i++) out[i] = parts[i];
        return out;
    }
    public void setQuickCommand(int idx, String cmd) {
        String[] q = getQuickCommands();
        q[idx] = cmd.replace("|", "/");
        putStr("quick", q[0] + "|" + q[1] + "|" + q[2] + "|" + q[3]);
    }
}
