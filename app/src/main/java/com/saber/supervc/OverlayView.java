package com.saber.supervc;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import com.google.mediapipe.tasks.components.containers.NormalizedLandmark;
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult;

import java.util.List;

public class OverlayView extends View {
    private static final int[][] CONNECTIONS = {
            {0, 1}, {1, 2}, {2, 3}, {3, 4},
            {5, 6}, {6, 7}, {7, 8},
            {9, 10}, {10, 11}, {11, 12},
            {13, 14}, {14, 15}, {15, 16},
            {17, 18}, {18, 19}, {19, 20},
            {0, 5}, {5, 9}, {9, 13}, {13, 17}, {0, 17}
    };

    private HandLandmarkerResult results;
    private int imageWidth = 1, imageHeight = 1;
    private boolean mirrored = false;
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pointPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public OverlayView(Context context, AttributeSet attrs) {
        super(context, attrs);
        linePaint.setColor(Color.CYAN);
        linePaint.setStrokeWidth(8f);
        pointPaint.setColor(Color.YELLOW);
        pointPaint.setStrokeWidth(15f);
        pointPaint.setStrokeCap(Paint.Cap.ROUND);
    }

    /** الكاميرا الأمامية: المعاينة معكوسة (مرآة) فنعكس الرسم ليطابقها. */
    public void setMirrored(boolean mirrored) {
        this.mirrored = mirrored;
        invalidate();
    }

    public void setResults(HandLandmarkerResult results, int imageWidth, int imageHeight) {
        this.results = results;
        this.imageWidth = Math.max(1, imageWidth);
        this.imageHeight = Math.max(1, imageHeight);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (results == null || results.landmarks() == null) return;

        // نفس تحويل PreviewView بوضع FILL_CENTER (تكبير مع قص الأطراف)
        float scale = Math.max((float) getWidth() / imageWidth, (float) getHeight() / imageHeight);
        float offsetX = (getWidth() - imageWidth * scale) / 2f;
        float offsetY = (getHeight() - imageHeight * scale) / 2f;

        for (List<NormalizedLandmark> lm : results.landmarks()) {
            if (lm.size() < 21) continue;
            for (int[] c : CONNECTIONS) {
                NormalizedLandmark s = lm.get(c[0]);
                NormalizedLandmark e = lm.get(c[1]);
                canvas.drawLine(mapX(s, scale, offsetX), mapY(s, scale, offsetY),
                        mapX(e, scale, offsetX), mapY(e, scale, offsetY), linePaint);
            }
            for (NormalizedLandmark p : lm) {
                canvas.drawPoint(mapX(p, scale, offsetX), mapY(p, scale, offsetY), pointPaint);
            }
        }
    }

    private float mapX(NormalizedLandmark p, float scale, float offsetX) {
        float x = mirrored ? 1f - p.x() : p.x();
        return x * imageWidth * scale + offsetX;
    }

    private float mapY(NormalizedLandmark p, float scale, float offsetY) {
        return p.y() * imageHeight * scale + offsetY;
    }
}
