package com.saber.supervc;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.hardware.usb.UsbManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.AlphaAnimation;
import android.view.animation.Animation;
import android.view.animation.AnimationSet;
import android.view.animation.LinearInterpolator;
import android.view.animation.ScaleAnimation;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.common.util.concurrent.ListenableFuture;
import com.google.mediapipe.framework.image.BitmapImageBuilder;
import com.google.mediapipe.framework.image.MPImage;
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark;
import com.google.mediapipe.tasks.core.BaseOptions;
import com.google.mediapipe.tasks.vision.core.RunningMode;
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker;
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {

    private static final String TAG = "SaberVC";
    private static final int CAMERA_PERMISSION_REQUEST_CODE = 100;
    private static final String DEFAULT_SPLASH_MSG = "اختر أحد النماذج في الأسفل";
    private static final int COLOR_ACCENT = Color.parseColor("#22D3EE");

    /** نموذج رؤية في القائمة العائمة. أضف نموذجاً جديداً بإضافة سطر في MODELS. */
    private static final class Model {
        final String icon, label;
        final boolean ready;
        Model(String icon, String label, boolean ready) {
            this.icon = icon;
            this.label = label;
            this.ready = ready;
        }
    }

    private static final Model[] MODELS = {
            new Model("\uD83D\uDD90", "إيماءات اليد", true),
            new Model("\uD83C\uDFAF", "نظام التتبع", false),
            new Model("\uD83D\uDC41", "المراقبة الذكية", false),
            new Model("\uD83D\uDE42", "تمييز الوجوه", false),
            new Model("\uD83D\uDCE6", "كشف الأجسام", false),
    };

    private static final int GESTURES = 0;

    private View splash, visionContainer, pulseRing, playLogo;
    private TextView tvSplashMsg;
    private PreviewView previewView;
    private OverlayView overlayView;
    private TextView tvConsoleLogs;
    private ImageButton btnSwitchCamera;
    private final View[] modelViews = new View[MODELS.length];
    private TerminalPanel terminalPanel;

    private HandLandmarker handLandmarker;
    private boolean landmarkerRequested = false;
    private ExecutorService backgroundExecutor;
    private ProcessCameraProvider cameraProvider;
    private CameraSelector cameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA;

    private ConnectionManager cm;
    private volatile boolean isVisionMode = false;
    private int selected = -1;

    // ---- حقول التشخيص ----
    private volatile String modelStatus = "جارٍ تحميل النموذج...";
    private volatile int frameCount = 0;
    private volatile int resultCount = 0;
    private String lastFingersText = "Fingers: -";
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final Runnable statusTicker = new Runnable() {
        @Override
        public void run() {
            if (isVisionMode) {
                updateConsole(lastFingersText);
                uiHandler.postDelayed(this, 500);
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // هل انهار التطبيق في التشغيل السابق؟ اعرض السبب
        String crash = App.takeCrash(this);
        if (crash != null) {
            showText("انهيار سابق:\n\n" + (crash.isEmpty() ? "(سجل فارغ)" : crash));
            return;
        }

        try {
            init();
        } catch (Throwable t) {
            StringWriter sw = new StringWriter();
            t.printStackTrace(new PrintWriter(sw));
            showText("خطأ في onCreate:\n\n" + sw);
        }
    }

    private void init() {
        cm = ConnectionManager.get(this);
        backgroundExecutor = Executors.newSingleThreadExecutor();

        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);
        setContentView(R.layout.activity_main);

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main_root), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
            v.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, ime.bottom));
            return WindowInsetsCompat.CONSUMED;
        });

        splash = findViewById(R.id.splash);
        visionContainer = findViewById(R.id.vision_container);
        pulseRing = findViewById(R.id.pulse_ring);
        playLogo = findViewById(R.id.play_logo);
        tvSplashMsg = findViewById(R.id.tv_splash_msg);
        previewView = findViewById(R.id.previewView);
        overlayView = findViewById(R.id.overlayView);
        tvConsoleLogs = findViewById(R.id.tv_console_logs);
        btnSwitchCamera = findViewById(R.id.btn_switch_camera);
        btnSwitchCamera.setOnClickListener(v -> switchCamera());

        buildModelList();
        terminalPanel = new TerminalPanel(this, findViewById(R.id.terminal_root), cm);

        showSplash(DEFAULT_SPLASH_MSG);

        if (cm.config().isAutoReconnect() && !cm.isConnected()) {
            cm.connect();
        }

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (selected >= 0) {
                    deselectModel();
                } else {
                    finish();
                }
            }
        });
    }

    /** نص أبيض على خلفية سوداء (قابل للنسخ بالضغط المطوّل). */
    private void showText(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(11);
        tv.setTextIsSelectable(true);
        tv.setPadding(24, 48, 24, 24);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Color.BLACK);
        sv.addView(tv);
        getWindow().setContentView(sv);
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (terminalPanel != null) terminalPanel.start();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (terminalPanel != null) terminalPanel.stop();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (cm != null && UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(intent.getAction())
                && !cm.isConnected()) {
            cm.connect();
        }
    }

    // ---------------- قائمة النماذج ----------------

    private void buildModelList() {
        LinearLayout row = findViewById(R.id.models_row);
        LayoutInflater inflater = LayoutInflater.from(this);
        for (int i = 0; i < MODELS.length; i++) {
            final int idx = i;
            View item = inflater.inflate(R.layout.item_model, row, false);
            ((TextView) item.findViewById(R.id.model_icon)).setText(MODELS[i].icon);
            ((TextView) item.findViewById(R.id.model_label)).setText(MODELS[i].label);
            item.setOnClickListener(v -> onModelClicked(idx));
            row.addView(item);
            modelViews[i] = item;
        }
        refreshModelHighlight();
    }

    private void refreshModelHighlight() {
        for (int i = 0; i < modelViews.length; i++) {
            boolean on = i == selected;
            View item = modelViews[i];
            TextView icon = item.findViewById(R.id.model_icon);
            TextView label = item.findViewById(R.id.model_label);
            label.setTextColor(on ? COLOR_ACCENT : Color.WHITE);
            icon.setShadowLayer(on ? 18f : 6f, 0f, on ? 0f : 2f, on ? COLOR_ACCENT : Color.parseColor("#CC000000"));
            item.setAlpha(on || selected < 0 ? 1f : 0.65f);
            item.animate().scaleX(on ? 1.12f : 1f).scaleY(on ? 1.12f : 1f).setDuration(150).start();
        }
    }

    private void onModelClicked(int idx) {
        if (idx == selected) { // الضغط على النموذج النشط يوقفه
            deselectModel();
            return;
        }
        selected = idx;
        refreshModelHighlight();
        if (MODELS[idx].ready) {
            openVisionMode();
        } else {
            stopVision();
            showSplash("«" + MODELS[idx].label + "» قيد التطوير");
        }
    }

    private void deselectModel() {
        selected = -1;
        refreshModelHighlight();
        stopVision();
        showSplash(DEFAULT_SPLASH_MSG);
    }

    // ---------------- شاشة البداية ----------------

    private void showSplash(String msg) {
        tvSplashMsg.setText(msg);
        visionContainer.setVisibility(View.GONE);
        splash.setVisibility(View.VISIBLE);
        startSplashAnimations();
    }

    private void startSplashAnimations() {
        AnimationSet ring = new AnimationSet(true);
        ScaleAnimation grow = new ScaleAnimation(0.75f, 1.35f, 0.75f, 1.35f,
                Animation.RELATIVE_TO_SELF, 0.5f, Animation.RELATIVE_TO_SELF, 0.5f);
        AlphaAnimation fade = new AlphaAnimation(1f, 0f);
        ring.addAnimation(grow);
        ring.addAnimation(fade);
        ring.setDuration(2000);
        ring.setInterpolator(new LinearInterpolator());
        ring.setRepeatCount(Animation.INFINITE);
        pulseRing.startAnimation(ring);

        ScaleAnimation breathe = new ScaleAnimation(1f, 1.06f, 1f, 1.06f,
                Animation.RELATIVE_TO_SELF, 0.5f, Animation.RELATIVE_TO_SELF, 0.5f);
        breathe.setDuration(1100);
        breathe.setRepeatMode(Animation.REVERSE);
        breathe.setRepeatCount(Animation.INFINITE);
        breathe.setInterpolator(new AccelerateDecelerateInterpolator());
        playLogo.startAnimation(breathe);
    }

    private void stopSplashAnimations() {
        pulseRing.clearAnimation();
        playLogo.clearAnimation();
    }

    // ---------------- وضع الرؤية ----------------

    private void openVisionMode() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.CAMERA},
                    CAMERA_PERMISSION_REQUEST_CODE);
            return;
        }
        setupHandLandmarker();

        isVisionMode = true;
        frameCount = 0;
        resultCount = 0;

        stopSplashAnimations();
        splash.setVisibility(View.GONE);
        visionContainer.setVisibility(View.VISIBLE);

        overlayView.setMirrored(cameraSelector == CameraSelector.DEFAULT_FRONT_CAMERA);
        updateConsole("Fingers: -");
        startCamera();
        uiHandler.removeCallbacks(statusTicker);
        uiHandler.post(statusTicker);
    }

    private void stopVision() {
        isVisionMode = false;
        uiHandler.removeCallbacks(statusTicker);
        stopCamera();
        if (overlayView != null) overlayView.setResults(null, 1, 1);
        if (cm != null) cm.onNoHand();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == CAMERA_PERMISSION_REQUEST_CODE) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                if (selected == GESTURES) openVisionMode();
            } else {
                Toast.makeText(this, "صلاحية الكاميرا مطلوبة", Toast.LENGTH_SHORT).show();
                selected = -1;
                refreshModelHighlight();
            }
        }
    }

    private void switchCamera() {
        boolean toBack = cameraSelector == CameraSelector.DEFAULT_FRONT_CAMERA;
        cameraSelector = toBack ? CameraSelector.DEFAULT_BACK_CAMERA : CameraSelector.DEFAULT_FRONT_CAMERA;
        if (overlayView != null) overlayView.setMirrored(!toBack);
        startCamera();
    }

    private void startCamera() {
        final ListenableFuture<ProcessCameraProvider> future = ProcessCameraProvider.getInstance(this);
        future.addListener(() -> {
            try {
                cameraProvider = future.get();
                if (!isVisionMode) return; // أُوقف النموذج قبل جاهزية الكاميرا

                Preview preview = new Preview.Builder().build();
                preview.setSurfaceProvider(previewView.getSurfaceProvider());

                ImageAnalysis analysis = new ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                        .build();
                analysis.setAnalyzer(backgroundExecutor, this::processImageFrame);

                cameraProvider.unbindAll();
                cameraProvider.bindToLifecycle(this, cameraSelector, preview, analysis);
            } catch (Throwable e) {
                modelStatus = "ERROR camera: " + e;
                Log.e(TAG, "Camera Initialization Error: " + e.getMessage(), e);
            }
        }, ContextCompat.getMainExecutor(this));
    }

    private void processImageFrame(ImageProxy image) {
        frameCount++;
        if (!isVisionMode || handLandmarker == null) {
            image.close();
            return;
        }
        try {
            Bitmap bitmap = image.toBitmap();
            int rotation = image.getImageInfo().getRotationDegrees();
            if (rotation != 0) {
                Matrix matrix = new Matrix();
                matrix.postRotate(rotation);
                bitmap = Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), matrix, true);
            }
            MPImage mpImage = new BitmapImageBuilder(bitmap).build();
            handLandmarker.detectAsync(mpImage, SystemClock.uptimeMillis());
        } catch (Throwable e) {
            modelStatus = "ERROR frame: " + e;
            Log.e(TAG, "Frame Processing Error: " + e.getMessage(), e);
        } finally {
            image.close();
        }
    }

    private void stopCamera() {
        if (cameraProvider != null) cameraProvider.unbindAll();
    }

    /** يُحمَّل النموذج عند أول اختيار لإيماءات اليد فقط، لا عند فتح التطبيق. */
    private void setupHandLandmarker() {
        if (landmarkerRequested) return;
        landmarkerRequested = true;
        backgroundExecutor.execute(() -> {
            try {
                try {
                    getAssets().open("hand_landmarker.task").close();
                } catch (Exception e) {
                    modelStatus = "ERROR: الملف hand_landmarker.task غير موجود في assets";
                    landmarkerRequested = false;
                    return;
                }

                BaseOptions baseOptions = BaseOptions.builder()
                        .setModelAssetPath("hand_landmarker.task")
                        .build();

                HandLandmarker.HandLandmarkerOptions options = HandLandmarker.HandLandmarkerOptions.builder()
                        .setBaseOptions(baseOptions)
                        .setRunningMode(RunningMode.LIVE_STREAM)
                        .setNumHands(2)
                        .setResultListener((result, image) -> {
                            final int w = image.getWidth();
                            final int h = image.getHeight();
                            runOnUiThread(() -> onHandResult(result, w, h));
                        })
                        .setErrorListener(e -> modelStatus = "ERROR: " + e)
                        .build();

                handLandmarker = HandLandmarker.createFromOptions(this, options);
                modelStatus = "جاهز";
            } catch (Throwable e) {
                modelStatus = "ERROR: " + e;
                landmarkerRequested = false;
                Log.e(TAG, "MediaPipe Initialization Error: " + e.getMessage(), e);
            }
        });
    }

    private void onHandResult(HandLandmarkerResult result, int w, int h) {
        if (!isVisionMode || overlayView == null) return;
        resultCount++;
        overlayView.setResults(result, w, h);

        if (result != null && !result.landmarks().isEmpty()) {
            int total = 0; // مجموع أصابع كل الأيدي المكتشفة (0 إلى 10)
            for (List<NormalizedLandmark> hand : result.landmarks()) {
                total += countFingers(hand, w, h);
            }
            updateConsole("Fingers: " + total + "  (hands: " + result.landmarks().size() + ")");
            cm.handleFingers(total);
        } else {
            updateConsole("Fingers: 0 (No hand)");
            cm.onNoHand();
        }
    }

    private void updateConsole(String last) {
        lastFingersText = last;
        if (tvConsoleLogs == null) return;
        ConnectionConfig c = cm.config();
        tvConsoleLogs.setText("> Model: " + modelStatus + "\n"
                + "> Frames: " + frameCount + " | Results: " + resultCount + "\n"
                + "> Link: " + ConnectionConfig.LINK_NAMES[c.getLinkType()] + " - " + cm.getStatus() + "\n"
                + "> " + last);
    }

    /** العدّ بالمسافات (لا يعتمد على اتجاه اليد أو يمين/يسار). */
    private int countFingers(List<NormalizedLandmark> lm, int w, int h) {
        if (lm == null || lm.size() < 21) return 0;
        int count = 0;

        // الإبهام: الطرف أبعد عن قاعدة الخنصر من مفصل الإبهام الأول
        if (dist(lm.get(4), lm.get(17), w, h) > dist(lm.get(2), lm.get(17), w, h)) count++;

        // باقي الأصابع: الطرف أبعد عن الرسغ من المفصل الأوسط
        int[] tips = {8, 12, 16, 20};
        int[] pips = {6, 10, 14, 18};
        for (int i = 0; i < tips.length; i++) {
            if (dist(lm.get(tips[i]), lm.get(0), w, h) > dist(lm.get(pips[i]), lm.get(0), w, h)) count++;
        }
        return count;
    }

    private static double dist(NormalizedLandmark a, NormalizedLandmark b, int w, int h) {
        double dx = (a.x() - b.x()) * w;
        double dy = (a.y() - b.y()) * h;
        return Math.sqrt(dx * dx + dy * dy);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        uiHandler.removeCallbacks(statusTicker);
        stopCamera();
        if (backgroundExecutor != null) backgroundExecutor.shutdown();
        if (handLandmarker != null) handLandmarker.close();
        if (cm != null && isFinishing()) cm.disconnect();
    }
}
