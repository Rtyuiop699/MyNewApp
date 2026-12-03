package com.saber.supervc;

import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.text.SpannableString;
import android.text.SpannableStringBuilder;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class TerminalActivity extends AppCompatActivity implements ConnectionManager.Listener {
    private static final SimpleDateFormat TIME = new SimpleDateFormat("HH:mm:ss", Locale.US);

    private ConnectionManager cm;
    private ConnectionConfig cfg;

    private TextView tvStatus, tvLog, tvScriptStatus;
    private ScrollView scrollLog;
    private EditText etCommand, etScript;
    private CheckBox cbHex;
    private Button btnConnect;
    private View paneTerminal, paneScript;
    private final Button[] quick = new Button[4];

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_terminal);
        cm = ConnectionManager.get(this);
        cfg = cm.config();

        tvStatus = findViewById(R.id.tv_status);
        tvLog = findViewById(R.id.tv_log);
        tvScriptStatus = findViewById(R.id.tv_script_status);
        scrollLog = findViewById(R.id.scroll_log);
        etCommand = findViewById(R.id.et_command);
        etScript = findViewById(R.id.et_script);
        cbHex = findViewById(R.id.cb_hex);
        btnConnect = findViewById(R.id.btn_connect);
        paneTerminal = findViewById(R.id.pane_terminal);
        paneScript = findViewById(R.id.pane_script);

        btnConnect.setOnClickListener(v -> {
            if (cm.isConnected()) cm.disconnect(); else cm.connect();
        });
        findViewById(R.id.btn_settings).setOnClickListener(v ->
                startActivity(new Intent(this, SettingsActivity.class)));

        findViewById(R.id.tab_terminal).setOnClickListener(v -> showPane(true));
        findViewById(R.id.tab_script).setOnClickListener(v -> showPane(false));

        findViewById(R.id.btn_send).setOnClickListener(v -> sendFromInput());
        etCommand.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND) { sendFromInput(); return true; }
            return false;
        });

        findViewById(R.id.btn_clear).setOnClickListener(v -> { cm.clearHistory(); renderAll(); });
        cbHex.setOnCheckedChangeListener((b, checked) -> renderAll());
        setupQuick();

        etScript.setText(cfg.getScript());
        findViewById(R.id.btn_save_script).setOnClickListener(v -> saveScript(false));
        findViewById(R.id.btn_clear_script).setOnClickListener(v -> { etScript.setText(""); saveScript(true); });
    }

    @Override
    protected void onStart() {
        super.onStart();
        cm.addListener(this);
        renderAll();
        updateStatus();
    }

    @Override
    protected void onStop() {
        super.onStop();
        cm.removeListener(this);
    }

    // ---------------- Listener ----------------

    @Override public void onState(boolean connected, String message) { updateStatus(); }

    @Override
    public void onLog(ConnectionManager.LogEntry e) {
        tvLog.append(format(e));
        if (tvLog.length() > 40000) renderAll(); else scrollToBottom();
    }

    // ---------------- واجهة ----------------

    private void updateStatus() {
        boolean c = cm.isConnected();
        tvStatus.setText((c ? "● " : "○ ") + cm.getStatus());
        tvStatus.setTextColor(c ? Color.parseColor("#4ADE80") : Color.parseColor("#94A3B8"));
        btnConnect.setText(c ? "قطع" : "اتصال");
    }

    private void showPane(boolean terminal) {
        paneTerminal.setVisibility(terminal ? View.VISIBLE : View.GONE);
        paneScript.setVisibility(terminal ? View.GONE : View.VISIBLE);
    }

    private void sendFromInput() {
        String text = etCommand.getText().toString();
        if (text.isEmpty()) return;
        if (cm.sendRaw(text)) etCommand.setText("");
        else Toast.makeText(this, "غير متصل", Toast.LENGTH_SHORT).show();
    }

    private void renderAll() {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        for (ConnectionManager.LogEntry e : cm.getHistory()) sb.append(format(e));
        tvLog.setText(sb);
        scrollToBottom();
    }

    private CharSequence format(ConnectionManager.LogEntry e) {
        String body = (cbHex.isChecked() && e.type != ConnectionManager.SYS) ? toHex(e.text) : e.text;
        String prefix;
        int color;
        switch (e.type) {
            case ConnectionManager.TX: prefix = "> "; color = Color.parseColor("#38BDF8"); break;
            case ConnectionManager.RX: prefix = "< "; color = Color.parseColor("#4ADE80"); break;
            default:                   prefix = "# "; color = Color.parseColor("#94A3B8"); break;
        }
        String line = "[" + TIME.format(new Date(e.time)) + "] " + prefix + body + "\n";
        SpannableString s = new SpannableString(line);
        s.setSpan(new ForegroundColorSpan(color), 0, line.length(), 0);
        return s;
    }

    private static String toHex(String text) {
        StringBuilder sb = new StringBuilder();
        for (byte b : text.getBytes(StandardCharsets.UTF_8)) sb.append(String.format("%02X ", b));
        return sb.toString().trim();
    }

    private void scrollToBottom() {
        scrollLog.post(() -> scrollLog.fullScroll(View.FOCUS_DOWN));
    }

    // ---------------- الأوامر السريعة ----------------

    private void setupQuick() {
        int[] ids = {R.id.q1, R.id.q2, R.id.q3, R.id.q4};
        String[] cmds = cfg.getQuickCommands();
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            quick[i] = findViewById(ids[i]);
            quick[i].setText(cmds[i].isEmpty() ? "+" : cmds[i]);
            quick[i].setOnClickListener(v -> {
                String c = cfg.getQuickCommands()[idx];
                if (c.isEmpty()) { editQuick(idx); return; }
                if (!cm.sendRaw(c)) Toast.makeText(this, "غير متصل", Toast.LENGTH_SHORT).show();
            });
            quick[i].setOnLongClickListener(v -> { editQuick(idx); return true; });
        }
    }

    private void editQuick(final int idx) {
        final EditText input = new EditText(this);
        input.setText(cfg.getQuickCommands()[idx]);
        new AlertDialog.Builder(this)
                .setTitle("أمر سريع")
                .setView(input)
                .setPositiveButton("حفظ", (d, w) -> {
                    cfg.setQuickCommand(idx, input.getText().toString().trim());
                    String c = cfg.getQuickCommands()[idx];
                    quick[idx].setText(c.isEmpty() ? "+" : c);
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    // ---------------- السكربت ----------------

    private void saveScript(boolean cleared) {
        String script = etScript.getText().toString();
        String error = LogicInterpreter.validate(script);
        if (error != null) {
            tvScriptStatus.setText("خطأ: " + error);
            tvScriptStatus.setTextColor(Color.parseColor("#F87171"));
            return;
        }
        cfg.setScript(script);
        tvScriptStatus.setText(script.trim().isEmpty()
                ? "لا يوجد سكربت: يُرسل القالب العادي"
                : "تم الحفظ، السكربت فعّال");
        tvScriptStatus.setTextColor(Color.parseColor("#4ADE80"));
    }
}
