package com.drivecockpit.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import java.util.Locale;

/**
 * Borderless night-comfort pitch/roll inclinometer and 2D G-force plot for Drive Analytics.
 */
public class GForceTiltView extends View {
    private final Paint pFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pText = new Paint(Paint.ANTI_ALIAS_FLAG);

    private float pitchDeg;
    private float rollDeg;
    private float gradePct;
    private float latG;
    private float longG;
    private int smoothScore = 100;

    public GForceTiltView(Context c) { super(c); }
    public GForceTiltView(Context c, AttributeSet a) { super(c, a); }

    public void updateState(float pitchDeg, float rollDeg, float gradePct,
                            float latG, float longG, int smoothScore) {
        this.pitchDeg = pitchDeg;
        this.rollDeg = rollDeg;
        this.gradePct = gradePct;
        this.latG = latG;
        this.longG = longG;
        this.smoothScore = smoothScore;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        pFill.setStyle(Paint.Style.FILL);
        pFill.setColor(CockpitTheme.SURFACE_SOFT);
        canvas.drawRoundRect(new RectF(0, 0, w, h), 18f, 18f, pFill);

        float r = Math.min(w * 0.18f, h * 0.33f);
        float cy = h * 0.50f;

        drawInclineDial(canvas, w * 0.20f, cy, r, pitchDeg, "PITCH",
                String.format(Locale.ROOT, "%+.1f° (%+.0f%%)", pitchDeg, gradePct));
        drawInclineDial(canvas, w * 0.50f, cy, r, rollDeg, "ROLL",
                String.format(Locale.ROOT, "%+.1f°", rollDeg));
        drawGPlot(canvas, w * 0.80f, cy, r);
    }

    private void drawInclineDial(Canvas canvas, float cx, float cy, float r, float deg,
                                 String title, String readout) {
        pFill.setStyle(Paint.Style.FILL);
        pFill.setColor(0xFF0A0908);
        canvas.drawCircle(cx, cy, r, pFill);

        pStroke.setStyle(Paint.Style.STROKE);
        pStroke.setStrokeWidth(1.2f);
        pStroke.setColor(0x28D6CBC1);
        canvas.drawCircle(cx, cy, r, pStroke);

        pStroke.setColor(0x1CD6CBC1);
        canvas.drawLine(cx - r * 0.85f, cy, cx + r * 0.85f, cy, pStroke);

        canvas.save();
        canvas.translate(cx, cy);
        canvas.rotate(-Math.max(-35f, Math.min(35f, deg)));

        pFill.setColor(Math.abs(deg) > 12f ? CockpitTheme.ACCENT_AMBER : 0xFF7D543B);
        canvas.drawRoundRect(new RectF(-r * 0.56f, -r * 0.20f, r * 0.56f, r * 0.11f), 7f, 7f, pFill);
        canvas.drawRoundRect(new RectF(-r * 0.32f, -r * 0.37f, r * 0.26f, -r * 0.12f), 5f, 5f, pFill);
        pFill.setColor(CockpitTheme.INK_PRIMARY);
        canvas.drawCircle(-r * 0.34f, r * 0.17f, r * 0.08f, pFill);
        canvas.drawCircle(r * 0.34f, r * 0.17f, r * 0.08f, pFill);
        canvas.restore();

        pText.setTypeface(CockpitTheme.FONT_MEDIUM);
        pText.setTextAlign(Paint.Align.CENTER);
        pText.setColor(CockpitTheme.INK_SECONDARY);
        pText.setTextSize(10f);
        pText.setLetterSpacing(0.16f);
        canvas.drawText(title, cx, cy - r - 12f, pText);
        pText.setLetterSpacing(0f);

        pText.setTypeface(CockpitTheme.FONT_LIGHT);
        pText.setColor(CockpitTheme.INK_PRIMARY);
        pText.setTextSize(12.5f);
        canvas.drawText(readout, cx, cy + r + 20f, pText);
    }

    private void drawGPlot(Canvas canvas, float cx, float cy, float r) {
        pFill.setStyle(Paint.Style.FILL);
        pFill.setColor(0xFF0A0908);
        canvas.drawCircle(cx, cy, r, pFill);

        pStroke.setStyle(Paint.Style.STROKE);
        pStroke.setStrokeWidth(1.2f);
        pStroke.setColor(0x28D6CBC1);
        canvas.drawCircle(cx, cy, r, pStroke);
        pStroke.setColor(0x18D6CBC1);
        canvas.drawCircle(cx, cy, r * 0.5f, pStroke);
        canvas.drawLine(cx - r, cy, cx + r, cy, pStroke);
        canvas.drawLine(cx, cy - r, cx, cy + r, pStroke);

        float gx = cx + Math.max(-1f, Math.min(1f, latG / 0.8f)) * (r * 0.85f);
        float gy = cy + Math.max(-1f, Math.min(1f, longG / 0.8f)) * (r * 0.85f);
        pFill.setColor(0x389E7456);
        canvas.drawCircle(gx, gy, r * 0.18f, pFill);
        pFill.setColor(CockpitTheme.INK_PRIMARY);
        canvas.drawCircle(gx, gy, r * 0.08f, pFill);

        pText.setTypeface(CockpitTheme.FONT_MEDIUM);
        pText.setTextAlign(Paint.Align.CENTER);
        pText.setColor(CockpitTheme.INK_SECONDARY);
        pText.setTextSize(10f);
        pText.setLetterSpacing(0.16f);
        canvas.drawText("DYNAMICS", cx, cy - r - 12f, pText);
        pText.setLetterSpacing(0f);

        pText.setTypeface(CockpitTheme.FONT_LIGHT);
        pText.setColor(CockpitTheme.INK_PRIMARY);
        pText.setTextSize(12.5f);
        canvas.drawText(String.format(Locale.ROOT, "%.2fG   •   %d%%",
                Math.sqrt(latG * latG + longG * longG), smoothScore), cx, cy + r + 20f, pText);
    }
}
