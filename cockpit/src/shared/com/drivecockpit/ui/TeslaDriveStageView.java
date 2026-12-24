package com.drivecockpit.ui;

import com.drivecockpit.R;
import com.drivecockpit.config.VariantConfig;
import com.drivecockpit.config.VehicleProfile;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

import java.util.ArrayDeque;

/**
 * Tesla-inspired vehicle stage:
 * - Parked (P): Crisp front-3/4 studio portrait of the EcoSport (static, 0% CPU).
 * - Driving (D): Elevated rear chase perspective of the EcoSport centered over an
 *   aligned 3D highway corridor whose perspective lanes stream forward/past at speedKmh.
 */
public class TeslaDriveStageView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lanePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF dstRect = new RectF();

    private Bitmap parkBitmap;
    private Bitmap driveBitmap;
    private float speedKmh = 0f;
    private boolean driveActive = false;
    private boolean manualTransmission = VariantConfig.DEFAULT_TRANSMISSION != VehicleProfile.TRANS_AUTO;
    private float phase = 0f;
    private long lastFrameNs = 0L;
    private boolean attached = false;

    public TeslaDriveStageView(Context context) {
        super(context);
        parkBitmap = loadFeatheredRes(context, R.drawable.vehicle_hero);
        driveBitmap = loadFeatheredRes(context, R.drawable.vehicle_rear);
        lanePaint.setStyle(Paint.Style.STROKE);
        lanePaint.setStrokeCap(Paint.Cap.ROUND);
    }

    private static Bitmap loadFeatheredRes(Context c, int resId) {
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap src = BitmapFactory.decodeResource(c.getResources(), resId, opts);
            if (src == null) return null;
            int w = src.getWidth();
            int h = src.getHeight();
            int[] px = new int[w * h];
            src.getPixels(px, 0, w, 0, 0, w, h);
            src.recycle();

            // Outer-border flood-fill removes pitch-black studio background while keeping dark bumper/glass opaque
            boolean[] bg = new boolean[w * h];
            ArrayDeque<Integer> q = new ArrayDeque<>();
            for (int x = 0; x < w; x++) {
                seedIfDark(px, bg, q, x, 0, w);
                seedIfDark(px, bg, q, x, h - 1, w);
            }
            for (int y = 1; y < h - 1; y++) {
                seedIfDark(px, bg, q, 0, y, w);
                seedIfDark(px, bg, q, w - 1, y, w);
            }

            int[] dx = {1, -1, 0, 0};
            int[] dy = {0, 0, 1, -1};
            while (!q.isEmpty()) {
                int idx = q.poll();
                int x = idx % w;
                int y = idx / w;
                for (int k = 0; k < 4; k++) {
                    int nx = x + dx[k];
                    int ny = y + dy[k];
                    if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                    int nIdx = ny * w + nx;
                    if (!bg[nIdx] && maxChan(px[nIdx]) <= 8) {
                        bg[nIdx] = true;
                        q.add(nIdx);
                    }
                }
            }

            for (int i = 0; i < px.length; i++) {
                if (bg[i]) {
                    px[i] = 0x00000000;
                } else {
                    int x = i % w;
                    int y = i / w;
                    int alpha = 255;
                    if (x > 0 && y > 0 && x < w - 1 && y < h - 1) {
                        boolean nearBg = bg[i - 1] || bg[i + 1] || bg[i - w] || bg[i + w];
                        if (nearBg && maxChan(px[i]) <= 24) {
                            alpha = 150;
                        }
                    }
                    // Smooth perimeter vignette feather so dark studio floor gradients melt cleanly into obsidian
                    int lum = maxChan(px[i]);
                    if (lum <= 34) {
                        float fx = Math.min(x / (w * 0.14f), (w - 1 - x) / (w * 0.14f));
                        float fy = Math.min(y / (h * 0.10f), (h - 1 - y) / (h * 0.18f));
                        float edge = Math.max(0f, Math.min(1f, Math.min(fx, fy)));
                        if (edge < 1f) {
                            alpha = Math.min(alpha, Math.round(edge * edge * 255f));
                        }
                    }
                    if (alpha < 255) {
                        px[i] = (px[i] & 0x00FFFFFF) | (alpha << 24);
                    }
                }
            }
            return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void seedIfDark(int[] px, boolean[] bg, ArrayDeque<Integer> q, int x, int y, int w) {
        int idx = y * w + x;
        if (!bg[idx] && maxChan(px[idx]) <= 8) {
            bg[idx] = true;
            q.add(idx);
        }
    }

    private static int maxChan(int argb) {
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        return Math.max(r, Math.max(g, b));
    }

    public void setManualTransmission(boolean manual) {
        if (this.manualTransmission != manual) {
            this.manualTransmission = manual;
            invalidate();
        }
    }

    public void setSpeedKmh(float kmh) {
        float next = Math.max(0f, kmh);
        boolean wasActive = this.driveActive;
        if (!driveActive && next >= 3.5f) {
            driveActive = true;
        } else if (driveActive && next <= 1.0f) {
            driveActive = false;
        }
        this.speedKmh = next;
        if (driveActive && !wasActive) {
            lastFrameNs = System.nanoTime();
            postInvalidateOnAnimation();
        } else if (!driveActive && wasActive) {
            lastFrameNs = 0L;
            invalidate();
        } else if (!driveActive) {
            invalidate();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        if (driveActive) {
            lastFrameNs = System.nanoTime();
            postInvalidateOnAnimation();
        }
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
        boolean moving = driveActive;
        if (moving) {
            if (lastFrameNs > 0L) {
                float dtSec = Math.min(0.1f, (nowNs - lastFrameNs) / 1_000_000_000f);
                phase = (phase + dtSec * (0.45f + speedKmh / 38f)) % 1.0f;
            }
            lastFrameNs = nowNs;
        }

        if (moving && driveBitmap != null && !driveBitmap.isRecycled()) {
            drawTeslaDrivingScene(canvas, w, h);
        } else {
            drawStudioParkedScene(canvas, w, h);
        }

        // Minimalist status label: PARKED/MOVING for manual gearboxes, P/D for automatic
        String badge = manualTransmission ? (moving ? "MOVING" : "PARKED") : (moving ? "D" : "P");
        textPaint.setTypeface(CockpitTheme.FONT_MEDIUM);
        textPaint.setTextAlign(Paint.Align.LEFT);
        textPaint.setTextSize(CockpitTheme.dp(getContext(), 11f));
        textPaint.setLetterSpacing(0.14f);
        textPaint.setColor(moving ? CockpitTheme.ACCENT_BRONZE : CockpitTheme.INK_FAINT);
        canvas.drawText(badge, CockpitTheme.dp(getContext(), 14f), CockpitTheme.dp(getContext(), 22f), textPaint);
        textPaint.setLetterSpacing(0f);

        if (moving) {
            if (attached) postInvalidateOnAnimation();
        }
    }

    private void drawStudioParkedScene(Canvas canvas, int w, int h) {
        if (parkBitmap == null || parkBitmap.isRecycled()) return;
        float bw = parkBitmap.getWidth();
        float bh = parkBitmap.getHeight();
        float scale = Math.min((w * 0.94f) / bw, (h * 0.86f) / bh);
        float dw = bw * scale;
        float dh = bh * scale;
        float left = (w - dw) * 0.5f;
        float top = (h - dh) * 0.46f;
        dstRect.set(left, top, left + dw, top + dh);
        canvas.drawBitmap(parkBitmap, null, dstRect, paint);
    }

    private void drawTeslaDrivingScene(Canvas canvas, int w, int h) {
        // 1. Symmetric Tesla-style highway corridor leading straight ahead from the rear chase camera
        float horizonY = h * 0.25f;
        float bottomY = h * 0.96f;
        float vanishX = w * 0.50f;

        paint.setStyle(Paint.Style.FILL);
        paint.setShader(new LinearGradient(
                0, horizonY, 0, bottomY,
                new int[]{0x00070606, 0x26151210, 0x00070606},
                new float[]{0f, 0.58f, 1f},
                Shader.TileMode.CLAMP));
        canvas.drawRect(0, horizonY, w, bottomY, paint);
        paint.setShader(null);

        // Left & right main Ego-lane perspective rails (wider than car mirrors/fenders)
        float lTopX = vanishX - w * 0.055f;
        float lBotX = w * 0.06f;
        float rTopX = vanishX + w * 0.055f;
        float rBotX = w * 0.94f;

        lanePaint.setShader(new LinearGradient(
                0, horizonY, 0, bottomY,
                new int[]{0x00D6CBC1, 0x68C8BEB5, 0x00D6CBC1},
                new float[]{0f, 0.55f, 1f},
                Shader.TileMode.CLAMP));
        lanePaint.setStrokeWidth(2.2f);
        canvas.drawLine(lTopX, horizonY, lBotX, bottomY, lanePaint);
        canvas.drawLine(rTopX, horizonY, rBotX, bottomY, lanePaint);

        // Adjacent outer dashed lane dividers flowing cleanly toward the viewer at speedKmh
        int segs = 6;
        for (int i = 0; i < segs; i++) {
            float t0 = (i + phase) / segs;
            float t1 = t0 + 0.085f;
            if (t0 >= 1f) t0 -= 1f;
            if (t1 >= 1f) continue;

            float p0 = t0 * t0;
            float p1 = t1 * t1;
            float y0 = horizonY + p0 * (bottomY - horizonY);
            float y1 = horizonY + p1 * (bottomY - horizonY);

            float alpha = (float) Math.sin(t0 * Math.PI) * 0.62f;
            int aByte = Math.max(0, Math.min(255, Math.round(alpha * 255f)));
            int col = (aByte << 24) | (CockpitTheme.ACCENT_BRONZE & 0x00FFFFFF);
            lanePaint.setShader(null);
            lanePaint.setColor(col);
            lanePaint.setStrokeWidth(1.4f + 2.6f * t0);

            // Inner lane edge ticks + outer highway lane dashes
            float lx0 = lerp(lTopX + w * 0.01f, w * 0.14f, p0);
            float lx1 = lerp(lTopX + w * 0.01f, w * 0.14f, p1);
            float rx0 = lerp(rTopX - w * 0.01f, w * 0.86f, p0);
            float rx1 = lerp(rTopX - w * 0.01f, w * 0.86f, p1);
            canvas.drawLine(lx0, y0, lx1, y1, lanePaint);
            canvas.drawLine(rx0, y0, rx1, y1, lanePaint);
        }

        // 2. Centered rear-chase Ford EcoSport (full opacity, solid chassis)
        float bw = driveBitmap.getWidth();
        float bh = driveBitmap.getHeight();
        float scale = Math.min((w * 0.98f) / bw, (h * 0.92f) / bh);
        float dw = bw * scale;
        float dh = bh * scale;
        float left = (w - dw) * 0.5f;
        float top = (h - dh) * 0.48f;
        dstRect.set(left, top, left + dw, top + dh);

        paint.setAlpha(255);
        paint.setShader(null);
        canvas.drawBitmap(driveBitmap, null, dstRect, paint);
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }
}
