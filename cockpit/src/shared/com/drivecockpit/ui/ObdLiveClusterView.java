package com.drivecockpit.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.view.View;

import com.drivecockpit.config.VehicleProfile;
import com.drivecockpit.obd.ObdAlertEngine;
import com.drivecockpit.obd.ObdClient;

import java.util.Locale;

/**
 * Full-bleed luxury sports car 3-dial precision instrument cluster inspired by
 * Porsche 911 / Taycan & Audi Virtual Cockpit:
 *   - Left dial:   Precision Speedometer (0–180 km/h) with subtle throttle hairline arc
 *   - Center hero: Classic RPM Tachometer (0–8k) with fine Swiss ticks, luminous needle,
 *                  delicate sweep trail, redline band, and centered Gear badge
 *   - Right dial:  Split Coolant (C→H) & Fuel (E→F) arcs with center Battery voltage
 * Zero card boxes, zero thick progress bars, matte obsidian negative space,
 * and automatic idle frame-rate throttling to stay ultra-light on 2 GB Android 8 stereos.
 */
public class ObdLiveClusterView extends View {
    private static final float MAX_RPM = 8000f;
    private static final float MAX_SPD = 180f;
    private static final float DIAL_START = 135f;
    private static final float DIAL_SWEEP = 270f;

    private static final int BG_MATTE = 0xFF050505;
    private static final int INK_IVORY = 0xFFD9D1C7;
    private static final int INK_MUTED = 0xFF6B655F;
    private static final int INK_FAINT = 0xFF2D2926;
    private static final int COL_RED = 0xFFC9443F;
    private static final int COL_AMBER = 0xFFD99A3B;
    private static final int COL_SAGE = 0xFF6B9E78;
    private static final int COL_COLD = 0xFF5D87AD;

    private final Paint pStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path needlePath = new Path();
    private final RectF oval = new RectF();
    private final RectF pillRect = new RectF();

    private boolean connected;
    private int transmissionMode = VehicleProfile.TRANS_AUTO;
    private String gearText = "--";
    private int dtcCount = 0;
    private String dtcFirst = "";
    private int intakeAirC = -999;
    private ObdAlertEngine.Alert topAlert = new ObdAlertEngine.Alert(
            "IDLE", ObdAlertEngine.Severity.NOMINAL, "STANDBY", "", "");

    // Targets
    private float targetRpm = 0f;
    private float targetSpd = 0f;
    private float targetThrottle = 0f;
    private float targetBrake = 0f;
    private float targetCoolant = -999f;
    private float targetBattery = -1f;
    private float targetFuel = -1f;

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

    public ObdLiveClusterView(Context context) {
        super(context);
        pStroke.setStyle(Paint.Style.STROKE);
        pStroke.setStrokeCap(Paint.Cap.BUTT);
        pFill.setStyle(Paint.Style.FILL);
        pText.setFontFeatureSettings("tnum");
    }

    public void updateState(ObdClient.ObdData od, float fallbackSpeedKmh, float longG, int transMode) {
        this.transmissionMode = transMode;
        if (od == null || !od.connected) {
            this.connected = false;
            this.gearText = "--";
            this.dtcCount = 0;
            this.dtcFirst = "";
            this.intakeAirC = -999;
            this.targetRpm = 0f;
            this.targetSpd = Math.max(0f, fallbackSpeedKmh);
            this.targetThrottle = 0f;
            this.targetBrake = 0f;
            this.targetCoolant = -999f;
            this.targetBattery = -1f;
            this.targetFuel = -1f;
            this.topAlert = new ObdAlertEngine.Alert(
                    "IDLE", ObdAlertEngine.Severity.NOMINAL,
                    (od != null && od.enabled) ? "WAITING FOR ADAPTER" : "OBD STANDBY", "", "");
            invalidate();
            return;
        }
        this.connected = true;
        this.gearText = (od.estimatedGear != null && !od.estimatedGear.isEmpty()) ? od.estimatedGear : "--";
        this.targetRpm = Math.max(0f, Math.min(MAX_RPM, od.rpm >= 0 ? od.rpm : 0f));
        this.targetSpd = Math.max(0f, Math.min(MAX_SPD, od.ecuSpeedKmh >= 0 ? od.ecuSpeedKmh : fallbackSpeedKmh));
        this.targetThrottle = Math.max(0f, Math.min(100f, od.throttlePct >= 0 ? od.throttlePct : 0f));
        this.targetBrake = od.simBrakePct >= 0
                ? Math.max(0f, Math.min(100f, od.simBrakePct))
                : Math.max(0f, Math.min(100f, Math.max(0f, -longG) * 165f));
        this.targetCoolant = od.coolantC > -100 ? od.coolantC : -999f;
        this.targetBattery = od.batteryV > 0f ? od.batteryV : -1f;
        this.targetFuel = od.fuelLevelPct >= 0 ? od.fuelLevelPct : -1f;
        this.intakeAirC = od.intakeAirC;
        this.dtcCount = od.dtcCodes != null ? od.dtcCodes.size() : 0;
        this.dtcFirst = (dtcCount > 0 && od.dtcCodes != null) ? od.dtcCodes.get(0) : "";
        this.topAlert = ObdAlertEngine.highest(od, transMode);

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

        // Seamless matte instrument background
        canvas.drawColor(BG_MATTE);

        // Subtle danger ambient wash along top edge on CRITICAL / WARN only
        if (topAlert.severity == ObdAlertEngine.Severity.CRITICAL) {
            int a = Math.round(52 + 44 * pulse);
            pStroke.setStrokeWidth(2.5f * dp);
            pStroke.setColor((a << 24) | (COL_RED & 0x00FFFFFF));
            canvas.drawLine(w * 0.08f, 1.5f * dp, w * 0.92f, 1.5f * dp, pStroke);
        } else if (topAlert.severity == ObdAlertEngine.Severity.WARN) {
            pStroke.setStrokeWidth(1.5f * dp);
            pStroke.setColor(0x66D99A3B);
            canvas.drawLine(w * 0.16f, 1.5f * dp, w * 0.84f, 1.5f * dp, pStroke);
        }

        // Precision 3-dial horizontal geometry (Porsche 911: smaller side dials flanking hero center tach)
        float cy = h * 0.49f;
        float rCenter = Math.min(h * 0.37f, w * 0.185f);
        float rSide = rCenter * 0.78f;
        float gap = Math.min(w * 0.295f, rCenter + rSide + 34f * dp);
        float cxCenter = w * 0.50f;
        float cxLeft = cxCenter - gap;
        float cxRight = cxCenter + gap;

        drawSpeedDial(canvas, cxLeft, cy + rCenter * 0.04f, rSide, dp);
        drawTachHeroDial(canvas, cxCenter, cy, rCenter, dp, pulse);
        drawAuxDial(canvas, cxRight, cy + rCenter * 0.04f, rSide, dp, pulse);

        // Ultra-clean top alert whisper (only shown when non-nominal)
        if (topAlert.severity != ObdAlertEngine.Severity.NOMINAL && topAlert.severity != ObdAlertEngine.Severity.INFO) {
            int acol = topAlert.severity == ObdAlertEngine.Severity.CRITICAL ? COL_RED : COL_AMBER;
            pText.setTypeface(CockpitTheme.FONT_MEDIUM);
            pText.setTextSize(10.5f * dp);
            pText.setLetterSpacing(0.18f);
            pText.setTextAlign(Paint.Align.CENTER);
            pText.setColor(acol);
            canvas.drawText(topAlert.title, cxCenter, Math.max(18f * dp, cy - rCenter - 18f * dp), pText);
            pText.setLetterSpacing(0f);
        }

        // Bottom razor-clean typographic telemetry line (no boxes)
        drawFooterStrip(canvas, cxCenter, h - 16f * dp, w, dp);

        // Smart idle throttle: 60fps during motion/alert, calm 12fps when steady
        if (connected && attached) {
            boolean animating = Math.abs(targetRpm - animRpm) > 10f
                    || Math.abs(targetSpd - animSpd) > 0.4f
                    || Math.abs(targetThrottle - animThrottle) > 0.5f
                    || Math.abs(targetBrake - animBrake) > 0.5f
                    || topAlert.severity == ObdAlertEngine.Severity.CRITICAL;
            if (animating) {
                postInvalidateOnAnimation();
            } else {
                postDelayed(slowTick, 85L);
            }
        }
    }

    private void drawTachHeroDial(Canvas canvas, float cx, float cy, float r, float dp, float pulse) {
        int accent = CockpitTheme.ACCENT_BRONZE;
        float frac = connected ? clamp01(animRpm / MAX_RPM) : 0f;
        int activeCol = accent;
        if (animRpm >= 6100f) activeCol = withAlpha(COL_RED, Math.round(210 + 45 * pulse));
        else if (animRpm >= 4900f) activeCol = COL_AMBER;

        // Outer hairline bezel ring
        pStroke.setStrokeWidth(1.0f * dp);
        pStroke.setColor(0x28D9D1C7);
        canvas.drawCircle(cx, cy, r * 1.04f, pStroke);

        // Subtle recessed dial face gradient ring
        oval.set(cx - r * 0.94f, cy - r * 0.94f, cx + r * 0.94f, cy + r * 0.94f);
        pStroke.setStrokeWidth(1.4f * dp);
        pStroke.setColor(0x1CD9D1C7);
        canvas.drawArc(oval, DIAL_START, DIAL_SWEEP, false, pStroke);

        // Redline arc (6.1k → 8k)
        pStroke.setStrokeWidth(2.6f * dp);
        pStroke.setColor(0xAA9E322E);
        float redStart = DIAL_START + DIAL_SWEEP * (6100f / MAX_RPM);
        canvas.drawArc(oval, redStart, DIAL_SWEEP * (1900f / MAX_RPM), false, pStroke);

        // Subtle illuminated sweep trail behind needle
        if (frac > 0.008f) {
            pStroke.setStrokeWidth(3.2f * dp);
            pStroke.setColor(withAlpha(activeCol, 155));
            canvas.drawArc(oval, DIAL_START, DIAL_SWEEP * frac, false, pStroke);
        }

        // Precision Swiss tick marks & numerals (0..8)
        int totalTicks = 32; // every 250 RPM
        for (int i = 0; i <= totalTicks; i++) {
            boolean major = (i % 4 == 0);
            boolean mid = (i % 2 == 0) && !major;
            float deg = DIAL_START + DIAL_SWEEP * (i / (float) totalTicks);
            double rad = Math.toRadians(deg);
            float outer = r * 0.92f;
            float inner = major ? r * 0.79f : (mid ? r * 0.85f : r * 0.88f);
            boolean inRed = (i >= 25);

            pStroke.setStrokeWidth((major ? 2.0f : 1.0f) * dp);
            pStroke.setColor(inRed ? (major ? COL_RED : 0x88C9443F) : (major ? INK_IVORY : 0x55D9D1C7));
            canvas.drawLine(
                    cx + (float) Math.cos(rad) * inner,
                    cy + (float) Math.sin(rad) * inner,
                    cx + (float) Math.cos(rad) * outer,
                    cy + (float) Math.sin(rad) * outer,
                    pStroke);

            if (major) {
                float tr = r * 0.68f;
                pText.setTypeface(CockpitTheme.FONT_LIGHT);
                pText.setTextSize(r * 0.135f);
                pText.setTextAlign(Paint.Align.CENTER);
                pText.setColor(inRed ? COL_RED : INK_MUTED);
                canvas.drawText(String.valueOf(i / 4),
                        cx + (float) Math.cos(rad) * tr,
                        cy + (float) Math.sin(rad) * tr + r * 0.048f, pText);
            }
        }

        // Razor-thin luminous tapered needle
        if (connected) {
            float needleDeg = DIAL_START + DIAL_SWEEP * frac;
            drawTaperedNeedle(canvas, cx, cy, needleDeg, r * 0.44f, r * 0.91f, 2.6f * dp, activeCol);
        }

        // Dark center hub ring framing Gear readout cleanly
        pFill.setColor(BG_MATTE);
        canvas.drawCircle(cx, cy, r * 0.42f, pFill);
        pStroke.setStrokeWidth(1.0f * dp);
        pStroke.setColor(0x28D9D1C7);
        canvas.drawCircle(cx, cy, r * 0.42f, pStroke);

        // Upshift micro-chevron (manual mode)
        if (connected && transmissionMode != VehicleProfile.TRANS_AUTO && animRpm >= 3300f) {
            pText.setTypeface(CockpitTheme.FONT_MEDIUM);
            pText.setTextSize(r * 0.105f);
            pText.setTextAlign(Paint.Align.CENTER);
            pText.setColor(animRpm >= 5200f ? COL_RED : COL_AMBER);
            canvas.drawText("▲", cx, cy - r * 0.23f, pText);
        }

        // Large sculpted Gear numeral
        pText.setTypeface(CockpitTheme.FONT_DISPLAY_LIGHT);
        pText.setTextSize(r * 0.42f);
        pText.setTextAlign(Paint.Align.CENTER);
        pText.setColor(connected ? INK_IVORY : INK_FAINT);
        canvas.drawText(gearText, cx, cy + r * 0.14f, pText);

        // Bottom numeric RPM + x1000 micro legend
        pText.setTypeface(CockpitTheme.FONT_MEDIUM);
        pText.setTextSize(r * 0.125f);
        pText.setLetterSpacing(0.08f);
        pText.setColor(connected ? INK_IVORY : INK_MUTED);
        String rpmStr = connected ? String.format(Locale.ROOT, "%,d", Math.round(animRpm)) : "----";
        canvas.drawText(rpmStr, cx, cy + r * 0.64f, pText);
        pText.setTypeface(CockpitTheme.FONT_MEDIUM);
        pText.setTextSize(8.5f * dp);
        pText.setLetterSpacing(0.18f);
        pText.setColor(INK_MUTED);
        canvas.drawText("RPM", cx, cy + r * 0.78f, pText);
        pText.setLetterSpacing(0f);
    }

    private void drawSpeedDial(Canvas canvas, float cx, float cy, float r, float dp) {
        float frac = clamp01(animSpd / MAX_SPD);
        int accent = CockpitTheme.ACCENT_BRONZE;

        pStroke.setStrokeWidth(1.0f * dp);
        pStroke.setColor(0x20D9D1C7);
        canvas.drawCircle(cx, cy, r * 1.04f, pStroke);

        oval.set(cx - r * 0.94f, cy - r * 0.94f, cx + r * 0.94f, cy + r * 0.94f);
        pStroke.setStrokeWidth(1.2f * dp);
        pStroke.setColor(0x18D9D1C7);
        canvas.drawArc(oval, DIAL_START, DIAL_SWEEP, false, pStroke);

        if (frac > 0.008f) {
            pStroke.setStrokeWidth(2.4f * dp);
            pStroke.setColor(withAlpha(accent, 190));
            canvas.drawArc(oval, DIAL_START, DIAL_SWEEP * frac, false, pStroke);
        }

        // Subtle outer bottom arc for Throttle (right half) & Brake (left half)
        if (connected) {
            oval.set(cx - r * 1.13f, cy - r * 1.13f, cx + r * 1.13f, cy + r * 1.13f);
            pStroke.setStrokeWidth(2.0f * dp);
            if (animThrottle > 1f) {
                pStroke.setColor(withAlpha(accent, 170));
                canvas.drawArc(oval, 90f, -clamp01(animThrottle / 100f) * 48f, false, pStroke);
            }
            if (animBrake > 1f) {
                int bCol = animBrake > 55f ? COL_RED : COL_AMBER;
                pStroke.setColor(withAlpha(bCol, 200));
                canvas.drawArc(oval, 90f, clamp01(animBrake / 100f) * 48f, false, pStroke);
            }
        }

        // Ticks every 10 km/h
        for (int i = 0; i <= 18; i++) {
            boolean major = (i % 3 == 0);
            float deg = DIAL_START + DIAL_SWEEP * (i / 18f);
            double rad = Math.toRadians(deg);
            float outer = r * 0.92f;
            float inner = major ? r * 0.80f : r * 0.87f;
            pStroke.setStrokeWidth((major ? 1.6f : 0.9f) * dp);
            pStroke.setColor(major ? 0xAAD9D1C7 : 0x3AD9D1C7);
            canvas.drawLine(
                    cx + (float) Math.cos(rad) * inner,
                    cy + (float) Math.sin(rad) * inner,
                    cx + (float) Math.cos(rad) * outer,
                    cy + (float) Math.sin(rad) * outer,
                    pStroke);
        }

        if (connected || animSpd > 0.5f) {
            drawTaperedNeedle(canvas, cx, cy, DIAL_START + DIAL_SWEEP * frac, r * 0.44f, r * 0.90f, 2.0f * dp, INK_IVORY);
        }

        pFill.setColor(BG_MATTE);
        canvas.drawCircle(cx, cy, r * 0.44f, pFill);

        pText.setTypeface(CockpitTheme.FONT_DISPLAY_LIGHT);
        pText.setTextSize(r * 0.48f);
        pText.setTextAlign(Paint.Align.CENTER);
        pText.setColor(INK_IVORY);
        canvas.drawText(String.valueOf(Math.round(animSpd)), cx, cy + r * 0.16f, pText);

        pText.setTypeface(CockpitTheme.FONT_MEDIUM);
        pText.setTextSize(8.5f * dp);
        pText.setLetterSpacing(0.18f);
        pText.setColor(INK_MUTED);
        canvas.drawText("KM/H", cx, cy + r * 0.62f, pText);
        if (connected && animBrake > 12f) {
            pText.setColor(animBrake > 55f ? COL_RED : COL_AMBER);
            canvas.drawText("BRK", cx, cy + r * 0.80f, pText);
        } else if (connected) {
            pText.setColor(INK_MUTED);
            canvas.drawText("THR " + Math.round(animThrottle) + "%", cx, cy + r * 0.80f, pText);
        }
        pText.setLetterSpacing(0f);
    }

    private void drawAuxDial(Canvas canvas, float cx, float cy, float r, float dp, float pulse) {
        pStroke.setStrokeWidth(1.0f * dp);
        pStroke.setColor(0x20D9D1C7);
        canvas.drawCircle(cx, cy, r * 1.04f, pStroke);

        oval.set(cx - r * 0.92f, cy - r * 0.92f, cx + r * 0.92f, cy + r * 0.92f);

        // Left half: Coolant Temperature (C bottom-left 115° → H top-left 245°)
        pStroke.setStrokeWidth(2.4f * dp);
        pStroke.setColor(0x1CD9D1C7);
        canvas.drawArc(oval, 118f, 124f, false, pStroke);
        if (targetCoolant > -100f) {
            float cFrac = clamp01((animCoolant - 40f) / 80f);
            int cCol = COL_SAGE;
            if (targetCoolant >= 108f) cCol = withAlpha(COL_RED, Math.round(190 + 65 * pulse));
            else if (targetCoolant >= 103f) cCol = COL_AMBER;
            else if (targetCoolant < 65f) cCol = COL_COLD;
            pStroke.setStrokeWidth(3.4f * dp);
            pStroke.setColor(cCol);
            canvas.drawArc(oval, 118f, 124f * cFrac, false, pStroke);
        }

        // Right half: Fuel Level (E bottom-right 62° → F top-right -62°)
        pStroke.setStrokeWidth(2.4f * dp);
        pStroke.setColor(0x1CD9D1C7);
        canvas.drawArc(oval, 62f, -124f, false, pStroke);
        if (targetFuel >= 0f) {
            float fFrac = clamp01(animFuel / 100f);
            int fCol = CockpitTheme.ACCENT_BRONZE;
            if (targetFuel <= 6f) fCol = withAlpha(COL_RED, Math.round(190 + 65 * pulse));
            else if (targetFuel <= 12f) fCol = COL_AMBER;
            pStroke.setStrokeWidth(3.4f * dp);
            pStroke.setColor(fCol);
            canvas.drawArc(oval, 62f, -124f * fFrac, false, pStroke);
        }

        // Tiny side scale legends (H/C, F/E)
        pText.setTypeface(CockpitTheme.FONT_MEDIUM);
        pText.setTextSize(8.5f * dp);
        pText.setTextAlign(Paint.Align.CENTER);
        pText.setColor(INK_MUTED);
        canvas.drawText("H", cx - r * 0.44f, cy - r * 0.62f, pText);
        canvas.drawText("C", cx - r * 0.44f, cy + r * 0.72f, pText);
        canvas.drawText("F", cx + r * 0.44f, cy - r * 0.62f, pText);
        canvas.drawText("E", cx + r * 0.44f, cy + r * 0.72f, pText);

        // Center stacked precision readouts: Coolant + Battery + Fuel
        int cTxtCol = targetCoolant >= 108f ? COL_RED : (targetCoolant >= 103f ? COL_AMBER : INK_IVORY);
        pText.setTypeface(CockpitTheme.FONT_LIGHT);
        pText.setTextSize(r * 0.25f);
        pText.setColor(targetCoolant > -100f ? cTxtCol : INK_FAINT);
        canvas.drawText(targetCoolant > -100f ? (Math.round(animCoolant) + "°C") : "--°C",
                cx, cy - r * 0.16f, pText);

        int vTxtCol = (targetBattery > 0f && (targetBattery < 11.2f || targetBattery > 15.4f)) ? COL_RED
                : ((targetBattery > 0f && (targetBattery < 11.9f || targetBattery > 14.9f)) ? COL_AMBER : COL_SAGE);
        pText.setTypeface(CockpitTheme.FONT_MEDIUM);
        pText.setTextSize(r * 0.19f);
        pText.setColor(targetBattery > 0f ? vTxtCol : INK_FAINT);
        canvas.drawText(targetBattery > 0f ? String.format(Locale.ROOT, "%.1fV", animBattery) : "--V",
                cx, cy + r * 0.14f, pText);

        int fTxtCol = (targetFuel >= 0f && targetFuel <= 6f) ? COL_RED
                : ((targetFuel >= 0f && targetFuel <= 12f) ? COL_AMBER : INK_MUTED);
        pText.setTypeface(CockpitTheme.FONT_MEDIUM);
        pText.setTextSize(r * 0.14f);
        pText.setColor(targetFuel >= 0f ? fTxtCol : INK_FAINT);
        canvas.drawText(targetFuel >= 0f ? ("FUEL " + Math.round(animFuel) + "%") : "FUEL --",
                cx, cy + r * 0.39f, pText);
    }

    private void drawFooterStrip(Canvas canvas, float cx, float y, float w, float dp) {
        pText.setTypeface(CockpitTheme.FONT_MEDIUM);
        pText.setTextSize(9.5f * dp);
        pText.setLetterSpacing(0.14f);
        pText.setTextAlign(Paint.Align.CENTER);

        String iat = intakeAirC > -100 ? ("IAT " + intakeAirC + "°C") : "IAT --";
        String dtc = !connected ? "OBD STANDBY"
                : (dtcCount > 0 ? ("DTC " + dtcFirst + (dtcCount > 1 ? " (+" + (dtcCount - 1) + ")" : "")) : "NO FAULTS");
        String line = connected
                ? String.format(Locale.ROOT, "THROTTLE %d%%   ·   BRAKE %d%%   ·   %s   ·   %s",
                        Math.round(animThrottle), Math.round(animBrake), iat, dtc)
                : "CONNECT ELM327 V1.5 OR TAP DEMO";

        pText.setColor(dtcCount > 0 ? (topAlert.severity == ObdAlertEngine.Severity.CRITICAL ? COL_RED : COL_AMBER) : INK_MUTED);
        canvas.drawText(line, cx, y, pText);
        pText.setLetterSpacing(0f);
    }

    private void drawTaperedNeedle(Canvas canvas, float cx, float cy, float deg,
                                   float rStart, float rEnd, float halfWidth, int color) {
        double rad = Math.toRadians(deg);
        float cos = (float) Math.cos(rad);
        float sin = (float) Math.sin(rad);
        float px = -sin * halfWidth;
        float py = cos * halfWidth;

        needlePath.reset();
        needlePath.moveTo(cx + cos * rStart + px, cy + sin * rStart + py);
        needlePath.lineTo(cx + cos * rEnd, cy + sin * rEnd);
        needlePath.lineTo(cx + cos * rStart - px, cy + sin * rStart - py);
        needlePath.close();

        pFill.setColor(color);
        canvas.drawPath(needlePath, pFill);
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    private static int withAlpha(int color, int alpha) {
        return ((Math.max(0, Math.min(255, alpha))) << 24) | (color & 0x00FFFFFF);
    }
}
