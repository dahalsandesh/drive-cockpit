package com.drivecockpit.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import com.drivecockpit.data.NepaliDate;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;

/**
 * Digital-primary luxury automotive timepiece & speed readout with subtle
 * analog-chronometer accent ring (night-safe low glare InterDisplay typography).
 */
public class DigitalLuxuryClockView extends View {
    private final Paint pFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pText = new Paint(Paint.ANTI_ALIAS_FLAG);

    private float speedKmh = 0f;
    private boolean showSpeed = true;
    private boolean gpsLocked = false;
    private double altitudeM = 0.0;
    private String compass = "";
    private int speedLimitKmh = 0;
    private boolean obdLive = false;
    private float obdRpm = 0f;
    private String obdGear = "";
    private int dateFormatMode = NepaliDate.MODE_GREGORIAN;

    private final SimpleDateFormat timeFmt = new SimpleDateFormat("HH:mm", Locale.getDefault());
    private final SimpleDateFormat dateFmt = new SimpleDateFormat("EEEE  •  dd MMM", Locale.getDefault());

    public DigitalLuxuryClockView(Context c) { super(c); }
    public DigitalLuxuryClockView(Context c, AttributeSet a) { super(c, a); }

    public void updateState(float speedKmh, boolean showSpeed) {
        updateState(speedKmh, showSpeed, gpsLocked);
    }

    public void updateState(float speedKmh, boolean showSpeed, boolean gpsLocked) {
        updateState(speedKmh, showSpeed, gpsLocked, this.altitudeM, this.compass, this.speedLimitKmh);
    }

    public void updateState(float speedKmh, boolean showSpeed, boolean gpsLocked,
                            double altitudeM, String compass, int speedLimitKmh) {
        this.speedKmh = Math.max(0f, speedKmh);
        this.showSpeed = showSpeed;
        this.gpsLocked = gpsLocked;
        this.altitudeM = altitudeM;
        this.compass = compass != null ? compass : "";
        this.speedLimitKmh = speedLimitKmh;
        invalidate();
    }

    public void setDateFormatMode(int mode) {
        this.dateFormatMode = mode;
        invalidate();
    }

    public void updateObdAmbient(boolean connected, int rpm, String gear) {
        this.obdLive = connected;
        this.obdRpm = (connected && rpm >= 0) ? rpm : 0f;
        this.obdGear = (connected && gear != null) ? gear : "";
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        Calendar cal = Calendar.getInstance();
        int sec = cal.get(Calendar.SECOND);

        // Left side: Architectural Digital Time & Date
        pText.setFontFeatureSettings("tnum");
        pText.setTypeface(CockpitTheme.FONT_DISPLAY_LIGHT);
        pText.setTextAlign(Paint.Align.LEFT);
        pText.setColor(CockpitTheme.INK_PRIMARY);
        float timeSize = Math.min(h * 0.56f, w * 0.22f);
        pText.setTextSize(timeSize);
        float baseTimeY = h * 0.56f;
        canvas.drawText(timeFmt.format(cal.getTime()), 8f, baseTimeY, pText);

        // Line 1: primary date (stays well clear of right-side speedometer dial)
        pText.setTypeface(CockpitTheme.FONT_MEDIUM);
        pText.setColor(CockpitTheme.INK_SECONDARY);
        pText.setTextSize(Math.max(10.5f, h * 0.084f));
        pText.setLetterSpacing(0.12f);
        String adLine = dateFmt.format(cal.getTime()).toUpperCase(Locale.ROOT);
        NepaliDate.BsDate bs = (dateFormatMode == NepaliDate.MODE_BS || dateFormatMode == NepaliDate.MODE_BOTH)
                ? NepaliDate.fromCalendar(cal) : null;
        if (dateFormatMode == NepaliDate.MODE_BS && bs != null) {
            SimpleDateFormat dowFmt = new SimpleDateFormat("EEEE", Locale.getDefault());
            canvas.drawText(dowFmt.format(cal.getTime()).toUpperCase(Locale.ROOT) + "  •  " + bs.formatUpper(),
                    10f, baseTimeY + h * 0.20f, pText);
        } else {
            canvas.drawText(adLine, 10f, baseTimeY + h * 0.20f, pText);
            if (bs != null) {
                pText.setTypeface(CockpitTheme.FONT_LIGHT);
                pText.setColor(CockpitTheme.ACCENT_BRONZE);
                pText.setTextSize(Math.max(9.5f, h * 0.074f));
                pText.setLetterSpacing(0.14f);
                canvas.drawText(bs.formatUpper() + " BS", 10f, baseTimeY + h * 0.34f, pText);
            }
        }

        if (gpsLocked && altitudeM > 50.0 && bs == null) {
            pText.setTypeface(CockpitTheme.FONT_LIGHT);
            pText.setColor(CockpitTheme.INK_FAINT);
            pText.setTextSize(Math.max(9.5f, h * 0.072f));
            pText.setLetterSpacing(0.10f);
            String geoLine = Math.round(altitudeM) + " M" + (compass.isEmpty() ? "" : "  •  " + compass);
            canvas.drawText(geoLine, 10f, baseTimeY + h * 0.35f, pText);
        }
        pText.setLetterSpacing(0f);

        // When live OBD hero cockpit owns the right column, hide duplicate mini dial so top stays calm & architectural
        if (obdLive) {
            pText.setTypeface(CockpitTheme.FONT_MEDIUM);
            pText.setTextAlign(Paint.Align.RIGHT);
            pText.setLetterSpacing(0.16f);
            pText.setTextSize(Math.max(9.5f, h * 0.088f));
            pText.setColor(CockpitTheme.ACCENT_SAGE);
            canvas.drawText("OBD LIVE", w - 10f, baseTimeY - h * 0.14f, pText);

            if (gpsLocked && !compass.isEmpty()) {
                pText.setTypeface(CockpitTheme.FONT_LIGHT);
                pText.setTextSize(Math.max(9f, h * 0.078f));
                pText.setColor(CockpitTheme.INK_SECONDARY);
                canvas.drawText("HDG " + compass + (altitudeM > 50.0 ? ("  •  " + Math.round(altitudeM) + " M") : ""),
                        w - 10f, baseTimeY + h * 0.18f, pText);
            }
            pText.setLetterSpacing(0f);
            return;
        }

        // Right side: Minimalist Luxury Automotive Speedometer / Analog Timepiece
        float dialR = Math.min(h * 0.37f, w * 0.14f);
        float dialCx = w - dialR - 14f;
        float dialCy = h * 0.50f;
        RectF ring = new RectF(dialCx - dialR, dialCy - dialR, dialCx + dialR, dialCy + dialR);

        // Soft matte dial backdrop
        pFill.setStyle(Paint.Style.FILL);
        pFill.setColor(0xFF0C0A09);
        canvas.drawCircle(dialCx, dialCy, dialR, pFill);

        pStroke.setStyle(Paint.Style.STROKE);
        pStroke.setStrokeCap(Paint.Cap.ROUND);

        if (showSpeed) {
            // Automotive 260-degree open gauge track (140 deg to 400 deg) — driven by real speed, never clock seconds
            float startDeg = 140f;
            float maxSweep = 260f;
            pStroke.setStrokeWidth(2.6f);
            pStroke.setColor(0x22D6CBC1);
            canvas.drawArc(ring, startDeg, maxSweep, false, pStroke);

            boolean overLimit = speedLimitKmh > 0 && speedKmh >= speedLimitKmh;
            float clampedRatio = Math.min(1f, Math.max(0f, speedKmh) / 140f);
            float speedSweep = clampedRatio * maxSweep;
            if (speedSweep > 1.5f) {
                pStroke.setStrokeWidth(3.4f);
                pStroke.setColor((overLimit || speedKmh >= 80f) ? CockpitTheme.ACCENT_AMBER : CockpitTheme.ACCENT_BRONZE);
                canvas.drawArc(ring, startDeg, speedSweep, false, pStroke);
            }

            pText.setTypeface(CockpitTheme.FONT_DISPLAY_LIGHT);
            pText.setTextAlign(Paint.Align.CENTER);
            pText.setColor(overLimit ? CockpitTheme.ACCENT_AMBER : CockpitTheme.INK_PRIMARY);
            pText.setTextSize(dialR * 0.72f);
            canvas.drawText(String.format(Locale.ROOT, "%.0f", speedKmh), dialCx, dialCy + dialR * 0.14f, pText);

            pText.setTypeface(CockpitTheme.FONT_MEDIUM);
            pText.setColor(CockpitTheme.INK_SECONDARY);
            pText.setTextSize(Math.max(9.5f, dialR * 0.18f));
            pText.setLetterSpacing(0.14f);
            canvas.drawText("KM/H", dialCx, dialCy + dialR * 0.44f, pText);

            if (obdLive && !obdGear.isEmpty()) {
                pText.setTextSize(Math.max(9.5f, dialR * 0.20f));
                pText.setColor(obdRpm >= 6100f ? 0xFFC9443F : CockpitTheme.ACCENT_BRONZE);
                canvas.drawText(obdGear, dialCx, dialCy + dialR * 0.84f, pText);
            } else {
                pText.setTextSize(Math.max(8f, dialR * 0.14f));
                pText.setColor(gpsLocked ? CockpitTheme.ACCENT_SAGE : CockpitTheme.INK_FAINT);
                canvas.drawText(gpsLocked ? "GPS" : "WAIT", dialCx, dialCy + dialR * 0.84f, pText);
            }
            pText.setLetterSpacing(0f);
        } else {
            // Minimal analog clock dial (when user taps dial to show analog timepiece)
            pStroke.setStrokeWidth(2.0f);
            pStroke.setColor(0x22D6CBC1);
            canvas.drawCircle(dialCx, dialCy, dialR, pStroke);

            pStroke.setStrokeWidth(2.4f);
            pStroke.setColor(CockpitTheme.ACCENT_BRONZE);
            float secSweep = (sec / 60f) * 360f;
            if (secSweep > 2f) {
                canvas.drawArc(ring, -90f, secSweep, false, pStroke);
            }

            int hr = cal.get(Calendar.HOUR);
            int min = cal.get(Calendar.MINUTE);
            double hrRad = Math.toRadians(((hr % 12) + min / 60.0) * 30.0 - 90.0);
            double minRad = Math.toRadians(min * 6.0 - 90.0);
            pStroke.setColor(CockpitTheme.INK_PRIMARY);
            pStroke.setStrokeWidth(2.2f);
            canvas.drawLine(dialCx, dialCy,
                    dialCx + (float) Math.cos(hrRad) * (dialR * 0.48f),
                    dialCy + (float) Math.sin(hrRad) * (dialR * 0.48f), pStroke);
            pStroke.setStrokeWidth(1.5f);
            pStroke.setColor(CockpitTheme.INK_SECONDARY);
            canvas.drawLine(dialCx, dialCy,
                    dialCx + (float) Math.cos(minRad) * (dialR * 0.70f),
                    dialCy + (float) Math.sin(minRad) * (dialR * 0.70f), pStroke);
        }
    }
}
