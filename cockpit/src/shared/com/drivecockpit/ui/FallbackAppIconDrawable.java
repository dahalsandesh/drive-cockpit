package com.drivecockpit.ui;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/**
 * Minimalist dark-luxury vector fallback icon drawn when a home shortcut package
 * (e.g. vendor Radio / Phone / Music) is not installed on the current device.
 */
public class FallbackAppIconDrawable extends Drawable {
    public enum Kind { MAP, RADIO, PHONE, MUSIC, GAMES, APPS }

    private final Kind kind;
    private final int accentColor;
    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path path = new Path();

    public FallbackAppIconDrawable(String label, int accentColor) {
        this.accentColor = accentColor;
        String l = label != null ? label.toLowerCase() : "";
        if (l.contains("map") || l.contains("nav")) kind = Kind.MAP;
        else if (l.contains("radio") || l.contains("fm")) kind = Kind.RADIO;
        else if (l.contains("phone") || l.contains("call")) kind = Kind.PHONE;
        else if (l.contains("music") || l.contains("audio") || l.contains("spotify")) kind = Kind.MUSIC;
        else if (l.contains("game")) kind = Kind.GAMES;
        else kind = Kind.APPS;

        bgPaint.setStyle(Paint.Style.FILL);
        bgPaint.setColor(0xFF1A1614);

        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);

        fgPaint.setStyle(Paint.Style.FILL);
    }

    @Override
    public void draw(Canvas canvas) {
        Rect b = getBounds();
        float w = b.width();
        float h = b.height();
        if (w <= 0 || h <= 0) return;

        float cx = b.centerX();
        float cy = b.centerY();
        float size = Math.min(w, h);
        float r = size * 0.24f;

        rect.set(cx - size * 0.46f, cy - size * 0.46f, cx + size * 0.46f, cy + size * 0.46f);
        canvas.drawRoundRect(rect, r, r, bgPaint);

        strokePaint.setColor(0x28D6CBC1);
        strokePaint.setStrokeWidth(Math.max(1.2f, size * 0.025f));
        canvas.drawRoundRect(rect, r, r, strokePaint);

        strokePaint.setColor(accentColor);
        strokePaint.setStrokeWidth(Math.max(2f, size * 0.055f));
        fgPaint.setColor(accentColor);

        switch (kind) {
            case RADIO: {
                // Antenna + clean radio body + dial
                canvas.drawLine(cx - size * 0.12f, cy - size * 0.08f, cx + size * 0.18f, cy - size * 0.22f, strokePaint);
                rect.set(cx - size * 0.24f, cy - size * 0.08f, cx + size * 0.24f, cy + size * 0.20f);
                canvas.drawRoundRect(rect, size * 0.06f, size * 0.06f, strokePaint);
                canvas.drawCircle(cx + size * 0.10f, cy + size * 0.06f, size * 0.055f, fgPaint);
                canvas.drawLine(cx - size * 0.15f, cy + size * 0.06f, cx - size * 0.02f, cy + size * 0.06f, strokePaint);
                break;
            }
            case PHONE: {
                path.reset();
                path.moveTo(cx - size * 0.16f, cy - size * 0.18f);
                path.quadTo(cx - size * 0.22f, cy + size * 0.04f, cx + size * 0.02f, cy + size * 0.18f);
                path.quadTo(cx + size * 0.16f, cy + size * 0.22f, cx + size * 0.20f, cy + size * 0.12f);
                canvas.drawPath(path, strokePaint);
                canvas.drawCircle(cx - size * 0.11f, cy - size * 0.15f, size * 0.05f, fgPaint);
                canvas.drawCircle(cx + size * 0.16f, cy + size * 0.09f, size * 0.05f, fgPaint);
                break;
            }
            case MUSIC: {
                // Eighth note pair
                float lx = cx - size * 0.12f;
                float rx = cx + size * 0.14f;
                canvas.drawLine(lx + size * 0.05f, cy + size * 0.12f, lx + size * 0.05f, cy - size * 0.18f, strokePaint);
                canvas.drawLine(rx + size * 0.05f, cy + size * 0.08f, rx + size * 0.05f, cy - size * 0.22f, strokePaint);
                canvas.drawLine(lx + size * 0.05f, cy - size * 0.18f, rx + size * 0.05f, cy - size * 0.22f, strokePaint);
                canvas.drawCircle(lx, cy + size * 0.14f, size * 0.07f, fgPaint);
                canvas.drawCircle(rx, cy + size * 0.10f, size * 0.07f, fgPaint);
                break;
            }
            case MAP: {
                // Location pin
                canvas.drawCircle(cx, cy - size * 0.06f, size * 0.14f, strokePaint);
                canvas.drawCircle(cx, cy - size * 0.06f, size * 0.045f, fgPaint);
                canvas.drawLine(cx - size * 0.09f, cy + size * 0.04f, cx, cy + size * 0.22f, strokePaint);
                canvas.drawLine(cx + size * 0.09f, cy + size * 0.04f, cx, cy + size * 0.22f, strokePaint);
                break;
            }
            case GAMES: {
                // Minimalist luxury gamepad outline: D-pad cross + 2 action dots
                rect.set(cx - size * 0.25f, cy - size * 0.14f, cx + size * 0.25f, cy + size * 0.16f);
                canvas.drawRoundRect(rect, size * 0.12f, size * 0.12f, strokePaint);
                float dx = cx - size * 0.10f;
                canvas.drawLine(dx - size * 0.055f, cy + size * 0.01f, dx + size * 0.055f, cy + size * 0.01f, strokePaint);
                canvas.drawLine(dx, cy - size * 0.045f, dx, cy + size * 0.065f, strokePaint);
                canvas.drawCircle(cx + size * 0.08f, cy + size * 0.045f, size * 0.032f, fgPaint);
                canvas.drawCircle(cx + size * 0.145f, cy - size * 0.025f, size * 0.032f, fgPaint);
                break;
            }
            default: {
                float gap = size * 0.13f;
                float d = size * 0.055f;
                canvas.drawCircle(cx - gap, cy - gap, d, fgPaint);
                canvas.drawCircle(cx + gap, cy - gap, d, fgPaint);
                canvas.drawCircle(cx - gap, cy + gap, d, fgPaint);
                canvas.drawCircle(cx + gap, cy + gap, d, fgPaint);
                break;
            }
        }
    }

    @Override public void setAlpha(int alpha) { bgPaint.setAlpha(alpha); strokePaint.setAlpha(alpha); fgPaint.setAlpha(alpha); }
    @Override public void setColorFilter(ColorFilter cf) { bgPaint.setColorFilter(cf); strokePaint.setColorFilter(cf); fgPaint.setColorFilter(cf); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
