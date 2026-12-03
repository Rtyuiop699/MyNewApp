package com.saber.supervc;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;
import androidx.core.app.ActivityCompat;

import java.util.ArrayList;
import java.util.List;

public class SettingsActivity extends AppCompatActivity {
    private static final int REQ_BT = 201;

    private ConnectionConfig cfg;
    private Spinner spLink, spBoard, spBaud, spData, spStop, spParity, spBt, spLine, spSendMode;
    private EditText etHost, etPort, etInterval, etTemplate;
    private SwitchCompat swAuto;
    private View groupUsb, groupBt, groupWifi, groupInterval;
    private final List<String> btAddresses = new ArrayList<>();
    private boolean loading = true;

    private abstract static class OnSelect implements AdapterView.OnItemSelectedListener {
        @Override public void onNothingSelected(AdapterView<?> parent) { }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        cfg = ConnectionManager.get(this).config();

        spLink = findViewById(R.id.sp_link);
        spBoard = findViewById(R.id.sp_board);
        spBaud = findViewById(R.id.sp_baud);
        spData = findViewById(R.id.sp_data);
        spStop = findViewById(R.id.sp_stop);
        spParity = findViewById(R.id.sp_parity);
        spBt = findViewById(R.id.sp_bt);
        spLine = findViewById(R.id.sp_line);
        spSendMode = findViewById(R.id.sp_send_mode);
        etHost = findViewById(R.id.et_host);
        etPort = findViewById(R.id.et_port);
        etInterval = findViewById(R.id.et_interval);
        etTemplate = findViewById(R.id.et_template);
        swAuto = findViewById(R.id.sw_auto);
        groupUsb = findViewById(R.id.group_usb);
        groupBt = findViewById(R.id.group_bt);
        groupWifi = findViewById(R.id.group_wifi);
        groupInterval = findViewById(R.id.group_interval);

        fill(spLink, ConnectionConfig.LINK_NAMES);
        fill(spBoard, ConnectionConfig.BOARD_NAMES);
        fill(spBaud, toStrings(ConnectionConfig.BAUD_RATES));
        fill(spData, toStrings(ConnectionConfig.DATA_BITS));
        fill(spStop, toStrings(ConnectionConfig.STOP_BITS));
        fill(spParity, ConnectionConfig.PARITY_NAMES);
        fill(spLine, ConnectionConfig.LINE_ENDING_NAMES);
        fill(spSendMode, ConnectionConfig.SEND_MODE_NAMES);

        spLink.setSelection(cfg.getLinkType());
        spBoard.setSelection(cfg.getBoard());
        spBaud.setSelection(indexOf(ConnectionConfig.BAUD_RATES, cfg.getBaud()));
        spData.setSelection(indexOf(ConnectionConfig.DATA_BITS, cfg.getDataBits()));
        spStop.setSelection(indexOf(ConnectionConfig.STOP_BITS, cfg.getStopBits()));
        spParity.setSelection(cfg.getParity());
        spLine.setSelection(cfg.getLineEnding());
        spSendMode.setSelection(cfg.getSendMode());
        etHost.setText(cfg.getWifiHost());
        etPort.setText(String.valueOf(cfg.getWifiPort()));
        etInterval.setText(String.valueOf(cfg.getIntervalMs()));
        etTemplate.setText(cfg.getTemplate());
        swAuto.setChecked(cfg.isAutoReconnect());

        loadBtDevices();
        updateGroups();

        spLink.setOnItemSelectedListener(new OnSelect() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                updateGroups();
                if (pos == ConnectionConfig.LINK_BLUETOOTH) ensureBtPermission();
            }
        });
        spSendMode.setOnItemSelectedListener(new OnSelect() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) { updateGroups(); }
        });
        spBoard.setOnItemSelectedListener(new OnSelect() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (loading) return;
                // اللوحة تضبط الـ baud الافتراضي
                spBaud.setSelection(indexOf(ConnectionConfig.BAUD_RATES, ConnectionConfig.BOARD_BAUD[pos]));
            }
        });

        findViewById(R.id.btn_apply).setOnClickListener(v -> save());
        spBoard.post(() -> loading = false);
    }

    private void updateGroups() {
        int link = spLink.getSelectedItemPosition();
        groupUsb.setVisibility(link == ConnectionConfig.LINK_USB ? View.VISIBLE : View.GONE);
        groupBt.setVisibility(link == ConnectionConfig.LINK_BLUETOOTH ? View.VISIBLE : View.GONE);
        groupWifi.setVisibility(link == ConnectionConfig.LINK_WIFI ? View.VISIBLE : View.GONE);
        groupInterval.setVisibility(spSendMode.getSelectedItemPosition() == ConnectionConfig.SEND_INTERVAL
                ? View.VISIBLE : View.GONE);
    }

    private void ensureBtPermission() {
        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.BLUETOOTH_CONNECT}, REQ_BT);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, @NonNull String[] perms, @NonNull int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == REQ_BT) loadBtDevices();
    }

    @SuppressLint("MissingPermission")
    private void loadBtDevices() {
        btAddresses.clear();
        List<String> labels = new ArrayList<>();

        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED) {
            labels.add("امنح صلاحية Bluetooth أولاً");
        } else {
            BluetoothManager bm = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
            BluetoothAdapter adapter = bm == null ? null : bm.getAdapter();
            if (adapter == null) {
                labels.add("Bluetooth غير مدعوم");
            } else {
                for (BluetoothDevice d : adapter.getBondedDevices()) {
                    labels.add(d.getName() + " (" + d.getAddress() + ")");
                    btAddresses.add(d.getAddress());
                }
                if (labels.isEmpty()) labels.add("لا توجد أجهزة مقترنة، اقترن من إعدادات الهاتف");
            }
        }
        fill(spBt, labels.toArray(new String[0]));
        int idx = btAddresses.indexOf(cfg.getBtAddress());
        if (idx >= 0) spBt.setSelection(idx);
    }

    private void save() {
        cfg.setLinkType(spLink.getSelectedItemPosition());
        cfg.setBoard(spBoard.getSelectedItemPosition());
        cfg.setBaud(ConnectionConfig.BAUD_RATES[spBaud.getSelectedItemPosition()]);
        cfg.setDataBits(ConnectionConfig.DATA_BITS[spData.getSelectedItemPosition()]);
        cfg.setStopBits(ConnectionConfig.STOP_BITS[spStop.getSelectedItemPosition()]);
        cfg.setParity(spParity.getSelectedItemPosition());
        cfg.setLineEnding(spLine.getSelectedItemPosition());
        cfg.setSendMode(spSendMode.getSelectedItemPosition());
        cfg.setAutoReconnect(swAuto.isChecked());
        cfg.setWifiHost(etHost.getText().toString().trim());

        if (!btAddresses.isEmpty()) {
            cfg.setBtAddress(btAddresses.get(spBt.getSelectedItemPosition()));
        }

        int port = parseInt(etPort.getText().toString(), 8080);
        cfg.setWifiPort(port < 1 || port > 65535 ? 8080 : port);
        cfg.setIntervalMs(Math.max(20, parseInt(etInterval.getText().toString(), 100)));

        String template = etTemplate.getText().toString().trim();
        cfg.setTemplate(template.isEmpty() ? "{n}" : template);

        ConnectionManager.get(this).reconnect();
        Toast.makeText(this, "تم الحفظ وإعادة الاتصال", Toast.LENGTH_SHORT).show();
        finish();
    }

    private void fill(Spinner sp, String[] items) {
        ArrayAdapter<String> a = new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, items);
        sp.setAdapter(a);
    }

    private static String[] toStrings(int[] values) {
        String[] out = new String[values.length];
        for (int i = 0; i < values.length; i++) out[i] = String.valueOf(values[i]);
        return out;
    }

    private static int indexOf(int[] arr, int v) {
        for (int i = 0; i < arr.length; i++) if (arr[i] == v) return i;
        return 0;
    }

    private static int parseInt(String s, int def) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return def; }
    }
}
