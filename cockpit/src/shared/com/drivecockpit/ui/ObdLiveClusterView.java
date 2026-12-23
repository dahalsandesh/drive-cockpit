package com.drivecockpit.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

import com.drivecockpit.config.VehicleProfile;
import com.drivecockpit.obd.ObdAlertEngine;
import com.drivecockpit.obd.ObdClient;

import java.util.Locale;

/**
 * Virtual-cockpit style animated OBD-II live gauge cluster:
 * - Smooth spring-interpolated 240° RPM tachometer (0–8000) with amber/redline sweep
 * - Centered Gear badge + manual upshift chevron
 * - Animated horizontal telemetry bars: Throttle, Brake/Decel, Coolant, Battery, Fuel
 * - Pulsing danger-level status strip & subtle border highlight on WARN / CRITICAL alerts
 */
public class ObdLiveClusterView extends View {
    private static final float MAX_RPM = 8000f;
    private static final float START_DEG = 150f;
    private static final float SWEEP_DEG = 240f;

    private static final int COL_RED = 0xFFD9534F;
    private static final int COL_AMBER = 0xFFE09F3E;
    private static final int COL_COLD = 0xFF6B93B5;

    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private final RectF barRect = new RectF();

    private boolean connected;
    private int transmissionMode = VehicleProfile.TRANS_AUTO;
    private String gearText = "--";
    private ObdAlertEngine.Alert topAlert = new ObdAlertEngine.Alert(
            "IDLE", ObdAlertEngine.Severity.NOMINAL, "OBD STANDBY", "", "");

    // Targets
    private float targetRpm = 0f;
    private float targetThrottle = 0f;
    private float targetBrake = 0f;
    private float targetCoolant = -999f;
    private float targetBattery = -1f;
    private float targetFuel = -1f;

    // Smoothly interpolated display values
    private float animRpm = 0f;
    private float animThrottle = 0f;
    private float animBrake = 0f;
    private float animCoolant = 0f;
    private float animBattery = 0f;
    private float animFuel = 0f;

    private long lastFrameNs = 0L;
    private float pulsePhase = 0f;
    private boolean attached = false;

    public ObdLiveClusterView(Context context) {
        super(context);
        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStrokeCap(Paint.Cap.ROUND);
        barPaint.setStyle(Paint.Style.FILL);
        borderPaint.setStyle(Paint.Style.STROKE);
    }

    public void updateState(ObdClient.ObdData od, float longG, int transMode) {
        this.transmissionMode = transMode;
        if (od == null || !od.connected) {
            this.connected = false;
            this.gearText = "--";
            this.targetRpm = 0f;
            this.targetThrottle = 0f;
            this.targetBrake = 0f;
            this.targetCoolant = -999f;
            this.targetBattery = -1f;
            this.targetFuel = -1f;
            this.topAlert = new ObdAlertEngine.Alert(
                    "IDLE", ObdAlertEngine.Severity.NOMINAL,
                    (od != null && od.enabled) ? "WAITING FOR ADAPTER" : "OBD DISABLED", "", "");
            invalidate();
            return;
        }
        this.connected = true;
        this.gearText = (od.estimatedGear != null && !od.estimatedGear.isEmpty()) ? od.estimatedGear : "--";
        this.targetRpm = Math.max(0f, Math.min(MAX_RPM, od.rpm >= 0 ? od.rpm : 0f));
        this.targetThrottle = Math.max(0f, Math.min(100f, od.throttlePct >= 0 ? od.throttlePct : 0f));
        // Deceleration G (or Demo simulator brake%) drives smooth brake intensity meter
        float brakePct = od.simBrakePct >= 0
                ? Math.max(0f, Math.min(100f, od.simBrakePct))
                : Math.max(0f, Math.min(100f, Math.max(0f, -longG) * 165f));
        this.targetBrake = brakePct;
        this.targetCoolant = od.coolantC > -100 ? od.coolantC : -999f;
        this.targetBattery = od.batteryV > 0f ? od.batteryV : -1f;
        this.targetFuel = od.fuelLevelPct >= 0 ? od.fuelLevelPct : -1f;
        this.topAlert = ObdAlertEngine.evaluate(od, transMode).isEmpty()
                ? new ObdAlertEngine.Alert("OK", ObdAlertEngine.Severity.NOMINAL, "ALL SYSTEMS NOMINAL", "", "")
                : ObdAlertEngine.highest(od, transMode);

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
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        long nowNs = System.nanoTime();
        float dt = lastFrameNs > 0 ? Math.min(0.08f, (nowNs - lastFrameNs) / 1_000_000_000f) : 0.016f;
        lastFrameNs = nowNs;
        float k = 1f - (float) Math.exp(-dt * 9.5f);

        animRpm += (targetRpm - animRpm) * k;
        animThrottle += (targetThrottle - animThrottle) * k;
        animBrake += (targetBrake - animBrake) * k;
        if (targetCoolant > -100f) animCoolant += (targetCoolant - animCoolant) * k;
        if (targetBattery > 0f) animBattery += (targetBattery - animBattery) * k;
        if (targetFuel >= 0f) animFuel += (targetFuel - animFuel) * k;
        pulsePhase = (pulsePhase + dt * 4.5f) % ((float) Math.PI * 2f);

        float dp = getResources().getDisplayMetrics().density;
        float pad = 10f * dp;
        float pulse = 0.55f + 0.45f * (float) Math.sin(pulsePhase);

        // Card alert edge highlight on WARN / CRITICAL
        if (topAlert.severity == ObdAlertEngine.Severity.CRITICAL) {
            int alpha = Math.round((130 + 110 * pulse));
            borderPaint.setColor((alpha << 24) | (COL_RED & 0x00FFFFFF));
            borderPaint.setStrokeWidth(2.2f * dp);
            barRect.set(1.5f * dp, 1.5f * dp, w - 1.5f * dp, h - 1.5f * dp);
            canvas.drawRoundRect(barRect, 10f * dp, 10f * dp, borderPaint);
        } else if (topAlert.severity == ObdAlertEngine.Severity.WARN) {
            borderPaint.setColor(0x88E09F3E);
            borderPaint.setStrokeWidth(1.5f * dp);
            barRect.set(1.2f * dp, 1.2f * dp, w - 1.2f * dp, h - 1.2f * dp);
            canvas.drawRoundRect(barRect, 10f * dp, 10f * dp, borderPaint);
        }

        // Top alert strip
        float stripH = 19f * dp;
        int stripCol = CockpitTheme.INK_FAINT;
        if (topAlert.severity == ObdAlertEngine.Severity.CRITICAL) stripCol = COL_RED;
        else if (topAlert.severity == ObdAlertEngine.Severity.WARN) stripCol = COL_AMBER;
        else if (topAlert.severity == ObdAlertEngine.Severity.INFO) stripCol = CockpitTheme.ACCENT_BRONZE;
        else if (connected) stripCol = CockpitTheme.ACCENT_SAGE;

        barPaint.setColor((0x24 << 24) | (stripCol & 0x00FFFFFF));
        barRect.set(pad, pad * 0.6f, w - pad, pad * 0.6f + stripH);
        canvas.drawRoundRect(barRect, 6f * dp, 6f * dp, barPaint);

        textPaint.setTypeface(CockpitTheme.FONT_MEDIUM);
        textPaint.setTextSize(9.5f * dp);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setLetterSpacing(0.12f);
        textPaint.setColor(stripCol);
        canvas.drawText(topAlert.title, w * 0.5f, pad * 0.6f + stripH * 0.70f, textPaint);
        textPaint.setLetterSpacing(0f);

        // Layout split: left RPM dial (44% width), right 5 telemetry bars (56% width)
        float bodyTop = pad * 0.9f + stripH + 4f * dp;
        float bodyH = h - bodyTop - pad * 0.6f;
        float dialAreaW = w * 0.44f;
        float radius = Math.min(dialAreaW * 0.44f, bodyH * 0.48f);
        float cx = dialAreaW * 0.52f;
        float cy = bodyTop + bodyH * 0.54f;

        drawTachometer(canvas, cx, cy, radius, dp, pulse);

        // Right bars
        float bx = dialAreaW + 8f * dp;
        float bw = w - bx - pad;
        float rowGap = bodyH / 5f;
        float barH = Math.min(7.5f * dp, rowGap * 0.30f);

        float r0 = bodyTop + rowGap * 0.08f;
        drawMetricBar(canvas, bx, r0, bw, barH, dp, "THROTTLE",
                connected ? animThrottle / 100f : 0f,
                connected ? Math.round(animThrottle) + "%" : "--",
                CockpitTheme.ACCENT_BRONZE);

        drawMetricBar(canvas, bx, r0 + rowGap, bw, barH, dp, "BRAKE / G",
                connected ? animBrake / 100f : 0f,
                connected ? Math.round(animBrake) + "%" : "--",
                animBrake > 55f ? COL_RED : (animBrake > 25f ? COL_AMBER : CockpitTheme.INK_SECONDARY));

        float ectFrac = (targetCoolant > -100f) ? clamp01((animCoolant - 40f) / 80f) : 0f;
        int ectCol = CockpitTheme.ACCENT_SAGE;
        if (targetCoolant >= 108f) ectCol = COL_RED;
        else if (targetCoolant >= 103f) ectCol = COL_AMBER;
        else if (targetCoolant > -100f && targetCoolant < 65f) ectCol = COL_COLD;
        drawMetricBar(canvas, bx, r0 + rowGap * 2f, bw, barH, dp, "COOLANT",
                ectFrac,
                targetCoolant > -100f ? Math.round(animCoolant) + "°C" : "--",
                ectCol);

        float vFrac = targetBattery > 0f ? clamp01((animBattery - 10f) / 6f) : 0f;
        int vCol = CockpitTheme.ACCENT_SAGE;
        if (targetBattery > 0f && (targetBattery < 11.2f || targetBattery > 15.4f)) vCol = COL_RED;
        else if (targetBattery > 0f && (targetBattery < 11.9f || targetBattery > 14.9f)) vCol = COL_AMBER;
        drawMetricBar(canvas, bx, r0 + rowGap * 3f, bw, barH, dp, "BATTERY",
                vFrac,
                targetBattery > 0f ? String.format(Locale.ROOT, "%.1fV", animBattery) : "--",
                vCol);

        float fFrac = targetFuel >= 0f ? clamp01(animFuel / 100f) : 0f;
        int fCol = CockpitTheme.ACCENT_BRONZE;
        if (targetFuel >= 0f && targetFuel <= 6f) fCol = COL_RED;
        else if (targetFuel >= 0f && targetFuel <= 12f) fCol = COL_AMBER;
        drawMetricBar(canvas, bx, r0 + rowGap * 4f, bw, barH, dp, "FUEL",
                fFrac,
                targetFuel >= 0f ? Math.round(animFuel) + "%" : "--",
                fCol);

        if (connected && attached) {
            boolean stillMoving = Math.abs(targetRpm - animRpm) > 8f
                    || Math.abs(targetThrottle - animThrottle) > 0.4f
                    || Math.abs(targetBrake - animBrake) > 0.4f
                    || topAlert.severity == ObdAlertEngine.Severity.CRITICAL;
            if (stillMoving || connected) {
                postInvalidateOnAnimation();
            }
        }
    }

    private void drawTachometer(Canvas canvas, float cx, float cy, float r, float dp, float pulse) {
        oval.set(cx - r, cy - r, cx + r, cy + r);
        float stroke = Math.max(5f * dp, r * 0.13f);

        // Background track
        arcPaint.setStrokeWidth(stroke);
        arcPaint.setColor(0x22D6CBC1);
        canvas.drawArc(oval, START_DEG, SWEEP_DEG, false, arcPaint);

        // Redline zone hint
        arcPaint.setStrokeWidth(stroke * 0.45f);
        arcPaint.setColor(0x55D9534F);
        float redStart = START_DEG + SWEEP_DEG * (6100f / MAX_RPM);
        canvas.drawArc(oval, redStart, SWEEP_DEG * (1900f / MAX_RPM), false, arcPaint);

        // Active animated RPM sweep
        float frac = connected ? clamp01(animRpm / MAX_RPM) : 0f;
        int activeCol = CockpitTheme.ACCENT_BRONZE;
        if (animRpm >= 6100f) activeCol = blendAlpha(COL_RED, Math.round(205 + 50 * pulse));
        else if (animRpm >= 4800f) activeCol = COL_AMBER;
        arcPaint.setStrokeWidth(stroke);
        arcPaint.setColor(activeCol);
        if (frac > 0.005f) {
            canvas.drawArc(oval, START_DEG, SWEEP_DEG * frac, false, arcPaint);
        }

        // Crisp centered Gear
        textPaint.setTypeface(CockpitTheme.FONT_DISPLAY_LIGHT);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTextSize(r * 0.72f);
        textPaint.setColor(connected ? CockpitTheme.INK_PRIMARY : CockpitTheme.INK_FAINT);
        canvas.drawText(gearText, cx, cy + r * 0.18f, textPaint);

        // Upshift chevron for manual gearbox
        if (connected && transmissionMode != VehicleProfile.TRANS_AUTO && animRpm >= 3300f) {
            textPaint.setTypeface(CockpitTheme.FONT_MEDIUM);
            textPaint.setTextSize(r * 0.24f);
            textPaint.setColor(animRpm >= 5200f ? COL_RED : COL_AMBER);
            canvas.drawText("▲", cx, cy - r * 0.42f, textPaint);
        }

        // RPM readout underneath
        textPaint.setTypeface(CockpitTheme.FONT_MEDIUM);
        textPaint.setTextSize(Math.max(10f * dp, r * 0.21f));
        textPaint.setColor(connected ? CockpitTheme.INK_SECONDARY : CockpitTheme.INK_FAINT);
        String rpmStr = connected ? String.format(Locale.ROOT, "%,d RPM", Math.round(animRpm)) : "RPM";
        canvas.drawText(rpmStr, cx, cy + r * 0.70f, textPaint);
    }

    private void drawMetricBar(Canvas canvas, float x, float y, float w, float barH, float dp,
                               String label, float frac, String valText, int color) {
        textPaint.setTypeface(CockpitTheme.FONT_MEDIUM);
        textPaint.setTextSize(9f * dp);
        textPaint.setTextAlign(Paint.Align.LEFT);
        textPaint.setLetterSpacing(0.10f);
        textPaint.setColor(CockpitTheme.INK_SECONDARY);
        canvas.drawText(label, x, y + 9f * dp, textPaint);
        textPaint.setLetterSpacing(0f);

        textPaint.setTextAlign(Paint.Align.RIGHT);
        textPaint.setTextSize(10f * dp);
        textPaint.setColor(connected ? color : CockpitTheme.INK_FAINT);
        canvas.drawText(valText, x + w, y + 9.5f * dp, textPaint);

        float by = y + 13f * dp;
        barPaint.setColor(0x1FD6CBC1);
        barRect.set(x, by, x + w, by + barH);
        canvas.drawRoundRect(barRect, barH * 0.5f, barH * 0.5f, barPaint);

        float fillW = Math.max(0f, Math.min(w, w * frac));
        if (fillW > 1f) {
            barPaint.setColor(color);
            barRect.set(x, by, x + fillW, by + barH);
            canvas.drawRoundRect(barRect, barH * 0.5f, barH * 0.5f, barPaint);
        }
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    private static int blendAlpha(int color, int alpha) {
        return ((Math.max(0, Math.min(255, alpha))) << 24) | (color & 0x00FFFFFF);
    }
}
