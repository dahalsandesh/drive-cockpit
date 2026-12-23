package com.drivecockpit.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

/**
 * Transparent parking trajectory guideline overlay drawn cleanly over the live rear camera feed.
 */
public class CameraOverlayView extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean showGuides = true;

    public CameraOverlayView(Context c) { super(c); }
    public CameraOverlayView(Context c, AttributeSet a) { super(c, a); }

    public void setShowGuides(boolean show) {
        this.showGuides = show;
        invalidate();
    }

    public boolean isShowingGuides() {
        return showGuides;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!showGuides) return;
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(4f);

        float lxBot = w * 0.16f, rxBot = w * 0.84f, yBot = h * 0.94f;
        float lxMid = w * 0.25f, rxMid = w * 0.75f, yMid = h * 0.72f;
        float lxTop = w * 0.32f, rxTop = w * 0.68f, yTop = h * 0.54f;

        // Red danger zone (0.5m)
        p.setColor(0xCCE8483C);
        canvas.drawLine(lxBot, yBot, lerp(lxBot, lxMid, 0.45f), lerp(yBot, yMid, 0.45f), p);
        canvas.drawLine(rxBot, yBot, lerp(rxBot, rxMid, 0.45f), lerp(yBot, yMid, 0.45f), p);
        canvas.drawLine(lerp(lxBot, lxMid, 0.45f), lerp(yBot, yMid, 0.45f),
                lerp(rxBot, rxMid, 0.45f), lerp(yBot, yMid, 0.45f), p);

        // Amber caution zone (1.2m)
        p.setColor(0xCCE6A24C);
        canvas.drawLine(lerp(lxBot, lxMid, 0.45f), lerp(yBot, yMid, 0.45f), lxMid, yMid, p);
        canvas.drawLine(lerp(rxBot, rxMid, 0.45f), lerp(yBot, yMid, 0.45f), rxMid, yMid, p);
        canvas.drawLine(lxMid, yMid, rxMid, yMid, p);

        // Emerald/bronze clear zone (2.5m)
        p.setColor(0xCC68D389);
        canvas.drawLine(lxMid, yMid, lxTop, yTop, p);
        canvas.drawLine(rxMid, yMid, rxTop, yTop, p);
        canvas.drawLine(lxTop, yTop, rxTop, yTop, p);
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }
}
