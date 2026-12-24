package com.drivecockpit.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

import com.drivecockpit.config.VehicleProfile;
import com.drivecockpit.obd.ObdAlertEngine;
import com.drivecockpit.obd.ObdClient;

import java.util.Locale;

/**
 * Full-height luxury Home-screen OBD-II instrument cockpit replacing redundant
 * shortcuts & skinny progress bars whenever live OBD-II telemetry is connected.
 *
 * Design language (Porsche 911 / Polestar / Audi Virtual Cockpit):
 *   - Upper centerpiece: Concentric Swiss-calibrated Tachometer (0–8k RPM)
 *     with luminous needle trail, subtle throttle/brake flanks, bold centered
 *     KM/H speed readout, and prominent Gear badge (N, 1–5, D).
 *   - Lower trio: Three matching 220° horological micro-dials (COOLANT, BATTERY, FUEL)
 *     — zero flat progress bars, zero card boxes, matte obsidian negative space.
 *   - Automatically throttles from 60fps during motion to 12fps when steady.
 */
public class HomeObdCockpitView extends View {
    private static final float MAX_RPM = 8000f;
    private static final float HERO_START = 135f;
    private static final float HERO_SWEEP = 270f;
    private static final float MINI_START = 160f;
    private static final float MINI_SWEEP = 220f;

    private static final int INK_IVORY = 0xFFD9D1C7;
    private static final int INK_MUTED = 0xFF6B655F;
    private static final int INK_FAINT = 0xFF3A3531;
    private static final int COL_SAGE = 0xFF6B9E78;
    private static final int COL_COLD = 0xFF5D87AD;
    private static final int COL_AMBER = 0xFFD99A3B;
    private static final int COL_RED = 0xFFC9443F;

    private final Paint pStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path pointerPath = new Path();
    private final RectF oval = new RectF();

    private boolean connected;
    private int transmissionMode = VehicleProfile.TRANS_AUTO;
    private String gearText = "N";
    private int speedLimitKmh = 0;

    // Targets
    private float targetRpm = 0f;
    private float targetSpd = 0f;
    private float targetThrottle = 0f;
    private float targetBrake = 0f;
    private float targetLoad = -1f;
    private float targetCoolant = -999f;
    private float targetBattery = -1f;
    private float targetFuel = -1f;
    private ObdAlertEngine.Severity topSeverity = ObdAlertEngine.Severity.NOMINAL;

    // Smoothly damped display state
    private float animRpm = 0f;
    private float animSpd = 0f;
    private float animThrottle = 0f;
    private float animBrake = 0f;
    private float animCoolant = 90f;
    private float animBattery = 12.6f;
    private float animFuel = 50f;

    private long lastFrameNs = 0L;
    private float pulsePhase = 0f;
    private boolean attached = false;
    private final Runnable slowTick = new Runnable() {
        @Override public void run() { if (attached && connected) invalidate(); }
    };

    public HomeObdCockpitView(Context context) {
        super(context);
        pStroke.setStyle(Paint.Style.STROKE);
        pStroke.setStrokeCap(Paint.Cap.BUTT);
        pFill.setStyle(Paint.Style.FILL);
        pText.setFontFeatureSettings("tnum");
    }

    public void updateState(ObdClient.ObdData od, float fallbackSpeedKmh, float longG,
                            int transMode, int speedLimitKmh) {
        this.transmissionMode = transMode;
        this.speedLimitKmh = speedLimitKmh;
        if (od == null || !od.connected) {
            if (connected) {
                connected = false;
                removeCallbacks(slowTick);
                invalidate();
            }
            return;
        }
        boolean wasConnected = connected;
        connected = true;
        gearText = (od.estimatedGear != null && !od.estimatedGear.isEmpty()) ? od.estimatedGear : "--";
        targetRpm = Math.max(0f, Math.min(MAX_RPM, od.rpm >= 0 ? od.rpm : 0f));
        targetSpd = Math.max(0f, od.ecuSpeedKmh >= 0 ? od.ecuSpeedKmh : fallbackSpeedKmh);
        targetThrottle = Math.max(0f, Math.min(100f, od.throttlePct >= 0 ? od.throttlePct : 0f));
        targetBrake = od.simBrakePct >= 0
                ? Math.max(0f, Math.min(100f, od.simBrakePct))
                : Math.max(0f, Math.min(100f, Math.max(0f, -longG) * 165f));
        targetLoad = od.engineLoadPct >= 0 ? od.engineLoadPct : -1f;
        targetCoolant = od.coolantC > -100 ? od.coolantC : -999f;
        targetBattery = od.batteryV > 0f ? od.batteryV : -1f;
        targetFuel = od.fuelLevelPct >= 0 ? od.fuelLevelPct : -1f;
        topSeverity = ObdAlertEngine.highest(od, transMode).severity;

        if (!wasConnected) {
            animRpm = targetRpm;
            animSpd = targetSpd;
            animThrottle = targetThrottle;
            animBrake = targetBrake;
            if (targetCoolant > -100f) animCoolant = targetCoolant;
            if (targetBattery > 0f) animBattery = targetBattery;
            if (targetFuel >= 0f) animFuel = targetFuel;
        }
        removeCallbacks(slowTick);
        if (attached) postInvalidateOnAnimation();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        lastFrameNs = System.nanoTime();
        if (connected) postInvalidateOnAnimation();
    }

    @Override
    protected void onDetachedFromWindow() {
        attached = false;
        removeCallbacks(slowTick);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!connected) return;
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        long nowNs = System.nanoTime();
        float dt = lastFrameNs > 0 ? Math.min(0.08f, (nowNs - lastFrameNs) / 1_000_000_000f) : 0.016f;
        lastFrameNs = nowNs;
        float k = 1f - (float) Math.exp(-dt * 10.5f);

        animRpm += (targetRpm - animRpm) * k;
        animSpd += (targetSpd - animSpd) * k;
        animThrottle += (targetThrottle - animThrottle) * k;
        animBrake += (targetBrake - animBrake) * k;
        if (targetCoolant > -100f) animCoolant += (targetCoolant - animCoolant) * k;
        if (targetBattery > 0f) animBattery += (targetBattery - animBattery) * k;
        if (targetFuel >= 0f) animFuel += (targetFuel - animFuel) * k;
        pulsePhase = (pulsePhase + dt * 5.0f) % ((float) Math.PI * 2f);

        float dp = getResources().getDisplayMetrics().density;
        float pulse = 0.5f + 0.5f * (float) Math.sin(pulsePhase);

        // Layout proportions filling the entire lower Home column gracefully with airy Swiss spacing
        float heroR = Math.min(h * 0.29f, w * 0.245f);
        float heroCx = w * 0.50f;
        float heroCy = Math.max(heroR + 8f * dp, h * 0.325f);

        drawHeroTachSpeedDial(canvas, heroCx, heroCy, heroR, dp, pulse);

        // Lower trio geometry calculated first so meta caption centers cleanly in the breathing gap
        float miniR = Math.min(h * 0.135f, w * 0.10f);
        float miniCy = Math.min(h - miniR * 0.78f - 4f * dp, h * 0.855f);
        float spread = Math.min(w * 0.31f, miniR * 3.20f);

        // Subtle live driving whisper centered strictly between hero bottom & mini-dial tops
        float metaY = ((heroCy + heroR * 0.90f) + (miniCy - miniR)) * 0.5f + 3.5f * dp;
        pText.setTypeface(CockpitTheme.FONT_LIGHT);
        pText.setTextSize(9.5f * dp);
        pText.setLetterSpacing(0.14f);
        pText.setTextAlign(Paint.Align.CENTER);
        pText.setColor(INK_MUTED);
        String metaLine;
        if (animSpd >= 2.0f || animThrottle >= 3.0f) {
            metaLine = String.format(Locale.ROOT, "RPM %d  ·  THR %d%%%s",
                    Math.round(animRpm), Math.round(animThrottle),
                    targetLoad >= 0 ? String.format(Locale.ROOT, "  ·  LOAD %d%%", Math.round(targetLoad)) : "");
        } else {
            metaLine = String.format(Locale.ROOT, "RPM %d  ·  TAP FOR SPORT", Math.round(animRpm));
        }
        canvas.drawText(metaLine, heroCx, metaY, pText);
        pText.setLetterSpacing(0f);

        // Lower trio: 3 calm architectural 220° micro-dials (zero progress bars!)

        // 1. Coolant Temp (40°C..120°C)
        float cFrac = targetCoolant > -100f ? clamp01((animCoolant - 40f) / 80f) : 0f;
        int cCol = COL_SAGE;
        if (targetCoolant >= 108f) cCol = COL_RED;
        else if (targetCoolant >= 103f) cCol = COL_AMBER;
        else if (targetCoolant > -100f && targetCoolant < 65f) cCol = COL_COLD;
        drawMiniDial(canvas, heroCx - spread, miniCy, miniR, dp, "TEMP",
                targetCoolant > -100f ? (Math.round(animCoolant) + "°") : "--",
                cFrac, cCol, (targetCoolant >= 103f ? cCol : INK_IVORY), "C", "H");

        // 2. Battery / Alternator Voltage (10V..16V)
        float vFrac = targetBattery > 0f ? clamp01((animBattery - 10f) / 6f) : 0f;
        int vCol = COL_SAGE;
        if (targetBattery > 0f && (targetBattery < 11.2f || targetBattery > 15.4f)) vCol = COL_RED;
        else if (targetBattery > 0f && (targetBattery < 11.9f || targetBattery > 14.9f)) vCol = COL_AMBER;
        drawMiniDial(canvas, heroCx, miniCy, miniR, dp, "VOLT",
                targetBattery > 0f ? String.format(Locale.ROOT, "%.1fV", animBattery) : "--",
                vFrac, vCol, (vCol == COL_SAGE ? INK_IVORY : vCol), "10", "16");

        // 3. Fuel Level (0..100%)
        float fFrac = targetFuel >= 0f ? clamp01(animFuel / 100f) : 0f;
        int fCol = CockpitTheme.ACCENT_BRONZE;
        if (targetFuel >= 0f && targetFuel <= 6f) fCol = COL_RED;
        else if (targetFuel >= 0f && targetFuel <= 12f) fCol = COL_AMBER;
        drawMiniDial(canvas, heroCx + spread, miniCy, miniR, dp, "FUEL",
                targetFuel >= 0f ? (Math.round(animFuel) + "%") : "--",
                fFrac, fCol, (targetFuel >= 0f && targetFuel <= 12f ? fCol : INK_IVORY), "E", "F");

        // Smart idle throttle: silky 60fps during acceleration/alerts, calm 12fps steady idle
        if (attached) {
            boolean animating = Math.abs(targetRpm - animRpm) > 10f
                    || Math.abs(targetSpd - animSpd) > 0.4f
                    || Math.abs(targetThrottle - animThrottle) > 0.5f
                    || Math.abs(targetBrake - animBrake) > 0.5f
                    || topSeverity == ObdAlertEngine.Severity.CRITICAL;
            if (animating) {
                postInvalidateOnAnimation();
            } else {
                postDelayed(slowTick, 85L);
            }
        }
    }

    private void drawHeroTachSpeedDial(Canvas canvas, float cx, float cy, float r, float dp, float pulse) {
        float frac = clamp01(animRpm / MAX_RPM);
        int activeCol = CockpitTheme.ACCENT_BRONZE;
        if (animRpm >= 6100f) activeCol = withAlpha(COL_RED, Math.round(215 + 40 * pulse));
        else if (animRpm >= 4900f) activeCol = COL_AMBER;

        // Outer subtle bezel hairline
        pStroke.setStrokeWidth(1.0f * dp);
        pStroke.setColor(0x22D9D1C7);
        canvas.drawCircle(cx, cy, r * 1.03f, pStroke);

        // Inner recessed dial face
        pFill.setColor(0xFF0A0908);
        canvas.drawCircle(cx, cy, r * 0.99f, pFill);

        // 270° RPM track
        float trackR = r * 0.93f;
        oval.set(cx - trackR, cy - trackR, cx + trackR, cy + trackR);
        pStroke.setStrokeCap(Paint.Cap.BUTT);
        pStroke.setStrokeWidth(1.6f * dp);
        pStroke.setColor(0x20D9D1C7);
        canvas.drawArc(oval, HERO_START, HERO_SWEEP, false, pStroke);

        // Redline zone (6.1k → 8k)
        pStroke.setStrokeWidth(2.8f * dp);
        pStroke.setColor(0xAA9E322E);
        float redStart = HERO_START + HERO_SWEEP * (6100f / MAX_RPM);
        canvas.drawArc(oval, redStart, HERO_SWEEP * (1900f / MAX_RPM), false, pStroke);

        // Illuminated RPM sweep arc
        if (frac > 0.008f) {
            pStroke.setStrokeCap(Paint.Cap.ROUND);
            pStroke.setStrokeWidth(3.8f * dp);
            pStroke.setColor(withAlpha(activeCol, 225));
            canvas.drawArc(oval, HERO_START, HERO_SWEEP * frac, false, pStroke);
            pStroke.setStrokeCap(Paint.Cap.BUTT);
        }

        // Subtle outer brake / throttle flank arcs (only glow when pressed > 2%)
        float flankR = r * 1.09f;
        oval.set(cx - flankR, cy - flankR, cx + flankR, cy + flankR);
        if (animBrake > 2f) {
            pStroke.setStrokeCap(Paint.Cap.ROUND);
            pStroke.setStrokeWidth(2.6f * dp);
            pStroke.setColor(withAlpha(COL_RED, Math.round(90 + 165 * clamp01(animBrake / 100f))));
            canvas.drawArc(oval, 175f, -38f * clamp01(animBrake / 100f), false, pStroke);
        }
        if (animThrottle > 2f) {
            pStroke.setStrokeCap(Paint.Cap.ROUND);
            pStroke.setStrokeWidth(2.6f * dp);
            pStroke.setColor(withAlpha(CockpitTheme.ACCENT_BRONZE, Math.round(90 + 165 * clamp01(animThrottle / 100f))));
            canvas.drawArc(oval, 5f, 38f * clamp01(animThrottle / 100f), false, pStroke);
        }
        pStroke.setStrokeCap(Paint.Cap.BUTT);

        // Swiss watch tick marks & numerals (0..8)
        int totalTicks = 32;
        for (int i = 0; i <= totalTicks; i++) {
            boolean major = (i % 4 == 0);
            boolean mid = (i % 2 == 0) && !major;
            float deg = HERO_START + HERO_SWEEP * (i / (float) totalTicks);
            double rad = Math.toRadians(deg);
            float outer = r * 0.90f;
            float inner = major ? r * 0.78f : (mid ? r * 0.84f : r * 0.865f);
            boolean inRed = (i >= 25);

            pStroke.setStrokeWidth((major ? 1.8f : 0.9f) * dp);
            pStroke.setColor(inRed ? (major ? COL_RED : 0x77C9443F) : (major ? INK_IVORY : 0x44D9D1C7));
            canvas.drawLine(
                    cx + (float) Math.cos(rad) * inner,
                    cy + (float) Math.sin(rad) * inner,
                    cx + (float) Math.cos(rad) * outer,
                    cy + (float) Math.sin(rad) * outer,
                    pStroke);

            if (major) {
                float tr = r * 0.67f;
                pText.setTypeface(CockpitTheme.FONT_LIGHT);
                pText.setTextSize(r * 0.125f);
                pText.setTextAlign(Paint.Align.CENTER);
                pText.setColor(inRed ? COL_RED : INK_MUTED);
                canvas.drawText(String.valueOf(i / 4),
                        cx + (float) Math.cos(rad) * tr,
                        cy + (float) Math.sin(rad) * tr + r * 0.044f, pText);
            }
        }

        // Outer tapered luminous indicator pointer (stays cleanly outside the center speed/gear hub!)
        float needleDeg = HERO_START + HERO_SWEEP * frac;
        drawOuterPointer(canvas, cx, cy, needleDeg, r * 0.73f, r * 0.93f, 2.8f * dp, activeCol);

        // Upshift micro-chevron for manual transmission above 3300 RPM
        if (transmissionMode != VehicleProfile.TRANS_AUTO && animRpm >= 3300f) {
            pText.setTypeface(CockpitTheme.FONT_MEDIUM);
            pText.setTextSize(r * 0.105f);
            pText.setTextAlign(Paint.Align.CENTER);
            pText.setColor(animRpm >= 5200f ? COL_RED : COL_AMBER);
            canvas.drawText("▲", cx, cy - r * 0.34f, pText);
        }

        // Center Hero Speedometer (big, crisp, readable in peripheral vision!)
        boolean overLimit = speedLimitKmh > 0 && animSpd >= speedLimitKmh;
        pText.setTypeface(CockpitTheme.FONT_DISPLAY_LIGHT);
        pText.setTextAlign(Paint.Align.CENTER);
        pText.setTextSize(r * 0.56f);
        pText.setColor(overLimit ? COL_AMBER : INK_IVORY);
        canvas.drawText(String.valueOf(Math.round(animSpd)), cx, cy + r * 0.10f, pText);

        pText.setTypeface(CockpitTheme.FONT_MEDIUM);
        pText.setTextSize(Math.max(9.5f * dp, r * 0.105f));
        pText.setLetterSpacing(0.18f);
        pText.setColor(INK_MUTED);
        canvas.drawText("KM/H", cx, cy + r * 0.28f, pText);

        // Prominent Gear indicator centered inside the bottom notch of the hero dial
        pText.setTypeface(CockpitTheme.FONT_MEDIUM);
        pText.setTextSize(Math.max(13f * dp, r * 0.20f));
        pText.setLetterSpacing(0.06f);
        pText.setColor(animRpm >= 6100f ? COL_RED : CockpitTheme.ACCENT_BRONZE);
        canvas.drawText(gearText, cx, cy + r * 0.58f, pText);
        pText.setLetterSpacing(0f);
    }

    private void drawMiniDial(Canvas canvas, float cx, float cy, float r, float dp,
                              String label, String value, float frac, int arcCol, int valCol,
                              String leftEnd, String rightEnd) {
        oval.set(cx - r, cy - r, cx + r, cy + r);

        // Recessed hairline track
        pStroke.setStrokeCap(Paint.Cap.ROUND);
        pStroke.setStrokeWidth(2.4f * dp);
        pStroke.setColor(0x22D9D1C7);
        canvas.drawArc(oval, MINI_START, MINI_SWEEP, false, pStroke);

        // Subtle calibrated tick marks (5 ticks across the 220° arc)
        pStroke.setStrokeCap(Paint.Cap.BUTT);
        for (int i = 0; i <= 4; i++) {
            float deg = MINI_START + MINI_SWEEP * (i / 4f);
            double rad = Math.toRadians(deg);
            pStroke.setStrokeWidth(1.0f * dp);
            pStroke.setColor(0x38D9D1C7);
            canvas.drawLine(
                    cx + (float) Math.cos(rad) * (r * 0.80f),
                    cy + (float) Math.sin(rad) * (r * 0.80f),
                    cx + (float) Math.cos(rad) * (r * 0.90f),
                    cy + (float) Math.sin(rad) * (r * 0.90f),
                    pStroke);
        }

        // Active sweep arc
        if (frac > 0.01f) {
            pStroke.setStrokeCap(Paint.Cap.ROUND);
            pStroke.setStrokeWidth(3.2f * dp);
            pStroke.setColor(arcCol);
            canvas.drawArc(oval, MINI_START, MINI_SWEEP * frac, false, pStroke);

            // Luminous dot tip at current reading
            double tipRad = Math.toRadians(MINI_START + MINI_SWEEP * frac);
            pFill.setColor(valCol == INK_IVORY ? arcCol : valCol);
            canvas.drawCircle(
                    cx + (float) Math.cos(tipRad) * r,
                    cy + (float) Math.sin(tipRad) * r,
                    2.6f * dp, pFill);
        }
        pStroke.setStrokeCap(Paint.Cap.BUTT);

        // Center crisp value
        pText.setTypeface(CockpitTheme.FONT_MEDIUM);
        pText.setTextAlign(Paint.Align.CENTER);
        pText.setTextSize(Math.max(12.5f * dp, r * 0.36f));
        pText.setColor(valCol);
        canvas.drawText(value, cx, cy + r * 0.14f, pText);

        // Label beneath value
        pText.setTypeface(CockpitTheme.FONT_MEDIUM);
        pText.setTextSize(Math.max(8.2f * dp, r * 0.20f));
        pText.setLetterSpacing(0.16f);
        pText.setColor(INK_MUTED);
        canvas.drawText(label, cx, cy + r * 0.62f, pText);
        pText.setLetterSpacing(0f);

        // Tiny scale endpoints (C/H, 10/16, E/F)
        pText.setTypeface(CockpitTheme.FONT_LIGHT);
        pText.setTextSize(Math.max(7.5f * dp, r * 0.18f));
        pText.setColor(INK_FAINT);
        pText.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(leftEnd, cx - r * 0.72f, cy + r * 0.62f, pText);
        canvas.drawText(rightEnd, cx + r * 0.72f, cy + r * 0.62f, pText);
    }

    private void drawOuterPointer(Canvas canvas, float cx, float cy, float deg,
                                  float innerR, float outerR, float halfBase, int color) {
        double rad = Math.toRadians(deg);
        float cos = (float) Math.cos(rad);
        float sin = (float) Math.sin(rad);
        float px = -sin;
        float py = cos;

        pointerPath.reset();
        pointerPath.moveTo(cx + cos * outerR, cy + sin * outerR);
        pointerPath.lineTo(cx + cos * innerR + px * halfBase, cy + sin * innerR + py * halfBase);
        pointerPath.lineTo(cx + cos * innerR - px * halfBase, cy + sin * innerR - py * halfBase);
        pointerPath.close();

        pFill.setColor(color);
        canvas.drawPath(pointerPath, pFill);
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    private static int withAlpha(int argb, int a) {
        return ((Math.max(0, Math.min(255, a))) << 24) | (argb & 0x00FFFFFF);
    }
}
