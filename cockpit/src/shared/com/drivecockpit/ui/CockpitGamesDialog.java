package com.drivecockpit.ui;

import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.drivecockpit.config.VariantConfig;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Full-screen matte-obsidian parked Games hub (zero cramped popup boxes, zero
 * external libraries, zero background CPU/RAM when closed).
 *
 * Ordered by fun & replayability:
 *   1. Flappy Glider  — 60fps pure-Canvas delta glider (best score saved)
 *   2. Tic-Tac-Toe    — 2-Player Pass & Play or vs Car AI (live scoreboard)
 *   3. 2048           — Swipe sliding-tile puzzle (best score saved)
 *   4. Reaction Duel  — 1-Player Best ms or 2-Player Split-Screen tap race
 *
 * Optional gentle synthesized sound effects via Android ToneGenerator (0 KB assets)
 * with a persistent 1-tap Sound On/Off toggle in the header.
 * Safety rule: Auto-locks when vehicle speed >= 3 km/h.
 */
public final class CockpitGamesDialog {
    public interface Speaker {
        void speak(String text);
    }

    public interface SpeedProvider {
        float getSpeedKmh();
    }

    private static final String PREF_GAMES = VariantConfig.PREFS_UI;
    private static final String KEY_FLAPPY_BEST = "flappy_best";
    private static final String KEY_2048_BEST = "game2048_best";
    private static final String KEY_REACT_BEST = "react_best_ms";
    private static final String KEY_SFX = "games_sfx_enabled";

    private static final class Sfx {
        private final SharedPreferences sp;
        private ToneGenerator tg;

        Sfx(Context ctx) {
            sp = ctx.getSharedPreferences(PREF_GAMES, Context.MODE_PRIVATE);
            try {
                tg = new ToneGenerator(AudioManager.STREAM_MUSIC, 42);
            } catch (Throwable ignored) {}
        }

        boolean isEnabled() { return sp.getBoolean(KEY_SFX, true); }
        void toggle() { sp.edit().putBoolean(KEY_SFX, !isEnabled()).apply(); }

        void play(int tone, int ms) {
            if (!isEnabled() || tg == null) return;
            try { tg.startTone(tone, ms); } catch (Throwable ignored) {}
        }

        void flap() { play(ToneGenerator.TONE_PROP_BEEP, 28); }
        void score() { play(ToneGenerator.TONE_PROP_ACK, 55); }
        void tap() { play(ToneGenerator.TONE_SUP_PIP, 32); }
        void merge() { play(ToneGenerator.TONE_PROP_BEEP, 40); }
        void win() { play(ToneGenerator.TONE_PROP_BEEP2, 140); }
        void fail() { play(ToneGenerator.TONE_PROP_NACK, 150); }
        void go() { play(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 90); }

        void release() {
            if (tg != null) {
                try { tg.release(); } catch (Throwable ignored) {}
                tg = null;
            }
        }
    }

    private CockpitGamesDialog() {}

    public static void show(final Context ctx, final Speaker ignoredSpeaker, final SpeedProvider speedProvider) {
        final Dialog dlg = new Dialog(ctx, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setLayout(WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT);
            dlg.getWindow().setBackgroundDrawableResource(android.R.color.black);
        }

        final Sfx sfx = new Sfx(ctx);
        final FrameLayout shell = new FrameLayout(ctx);
        shell.setBackgroundColor(CockpitTheme.BG_OBSIDIAN);

        final LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        int padH = CockpitTheme.dp(ctx, 26f);
        int padV = CockpitTheme.dp(ctx, 18f);
        root.setPadding(padH, padV, padH, padV);
        shell.addView(root, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        final Runnable[] activeCleanup = {null};
        final Runnable[] showHub = new Runnable[1];

        showHub[0] = new Runnable() {
            @Override
            public void run() {
                if (activeCleanup[0] != null) {
                    activeCleanup[0].run();
                    activeCleanup[0] = null;
                }
                root.removeAllViews();
                boolean moving = speedProvider != null && speedProvider.getSpeedKmh() >= 3.0f;
                SharedPreferences sp = ctx.getSharedPreferences(PREF_GAMES, Context.MODE_PRIVATE);
                int flappyBest = sp.getInt(KEY_FLAPPY_BEST, 0);
                int g2048Best = sp.getInt(KEY_2048_BEST, 0);
                int reactBest = sp.getInt(KEY_REACT_BEST, 0);

                // Clean top header bar with Sound toggle + Close
                LinearLayout hdr = new LinearLayout(ctx);
                hdr.setOrientation(LinearLayout.HORIZONTAL);
                hdr.setGravity(Gravity.CENTER_VERTICAL);
                TextView title = CockpitTheme.microLabel(ctx, "PARKED GAMES", CockpitTheme.INK_PRIMARY);
                title.setTextSize(13f);
                title.setLetterSpacing(0.22f);
                hdr.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

                final TextView btnSfx = CockpitTheme.touchAction(ctx,
                        sfx.isEnabled() ? "Sound: On" : "Sound: Off",
                        12f, sfx.isEnabled() ? CockpitTheme.ACCENT_SAGE : CockpitTheme.INK_FAINT, true);
                btnSfx.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        sfx.toggle();
                        btnSfx.setText(sfx.isEnabled() ? "Sound: On" : "Sound: Off");
                        btnSfx.setTextColor(sfx.isEnabled() ? CockpitTheme.ACCENT_SAGE : CockpitTheme.INK_FAINT);
                        if (sfx.isEnabled()) sfx.score();
                    }
                });
                hdr.addView(btnSfx);

                TextView btnClose = CockpitTheme.touchAction(ctx, "Close", 12.5f, CockpitTheme.INK_SECONDARY, true);
                LinearLayout.LayoutParams clsLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                clsLp.leftMargin = CockpitTheme.dp(ctx, 10f);
                btnClose.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { dlg.dismiss(); }
                });
                hdr.addView(btnClose, clsLp);
                root.addView(hdr);

                root.addView(CockpitTheme.hDivider(ctx), topMarginLp(ctx, 12f, 1));

                if (moving) {
                    TextView lockMsg = CockpitTheme.label(ctx,
                            "Vehicle is moving  •  Games are available only while parked",
                            16f, CockpitTheme.ACCENT_AMBER, CockpitTheme.FONT_LIGHT);
                    lockMsg.setGravity(Gravity.CENTER);
                    root.addView(lockMsg, new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
                    return;
                }

                // 2x2 luxury wide card grid ordered strongest/most fun first!
                LinearLayout row1 = new LinearLayout(ctx);
                row1.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout row2 = new LinearLayout(ctx);
                row2.setOrientation(LinearLayout.HORIZONTAL);

                addGameTile(ctx, row1, "FLAPPY GLIDER",
                        flappyBest > 0 ? ("Best " + flappyBest + "  •  60fps Arcade") : "Tap to Fly  •  60fps",
                        "▸", CockpitTheme.ACCENT_BRONZE, new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                sfx.tap();
                                showFlappy(ctx, root, speedProvider, sfx, showHub[0], activeCleanup);
                            }
                        });
                addGameTile(ctx, row1, "TIC-TAC-TOE",
                        "2-Player Pass & Play  •  vs AI",
                        "X  O", CockpitTheme.ACCENT_SAGE, new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                sfx.tap();
                                showTicTacToe(ctx, root, speedProvider, sfx, showHub[0], activeCleanup);
                            }
                        });

                addGameTile(ctx, row2, "2048",
                        g2048Best > 0 ? ("Best " + g2048Best + "  •  Swipe Puzzle") : "Swipe Sliding Puzzle",
                        "2048", CockpitTheme.INK_PRIMARY, new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                sfx.tap();
                                show2048(ctx, root, speedProvider, sfx, showHub[0], activeCleanup);
                            }
                        });
                addGameTile(ctx, row2, "REACTION DUEL",
                        reactBest > 0 ? ("1P Best " + reactBest + " ms  •  2P Race") : "1P Reflex  •  2P Split Race",
                        "MS", CockpitTheme.ACCENT_AMBER, new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                sfx.tap();
                                showReaction(ctx, root, speedProvider, sfx, showHub[0], activeCleanup);
                            }
                        });

                LinearLayout.LayoutParams r1Lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
                r1Lp.topMargin = CockpitTheme.dp(ctx, 18f);
                r1Lp.bottomMargin = CockpitTheme.dp(ctx, 8f);
                root.addView(row1, r1Lp);

                LinearLayout.LayoutParams r2Lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
                r2Lp.topMargin = CockpitTheme.dp(ctx, 8f);
                r2Lp.bottomMargin = CockpitTheme.dp(ctx, 14f);
                root.addView(row2, r2Lp);

                TextView foot = CockpitTheme.label(ctx, "100% offline  •  Auto-locks above 3 km/h",
                        11.5f, CockpitTheme.INK_FAINT, CockpitTheme.FONT_LIGHT);
                foot.setGravity(Gravity.CENTER);
                root.addView(foot);
            }
        };

        dlg.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override public void onDismiss(android.content.DialogInterface dialog) {
                if (activeCleanup[0] != null) {
                    activeCleanup[0].run();
                    activeCleanup[0] = null;
                }
                sfx.release();
            }
        });

        showHub[0].run();
        dlg.setContentView(shell);
        dlg.show();
    }

    private static void addGameTile(Context ctx, LinearLayout parent, String title, String meta,
                                    String glyph, int accent, View.OnClickListener onClick) {
        LinearLayout tile = new LinearLayout(ctx);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setBackground(outlinedCard(ctx, CockpitTheme.SURFACE_SOFT, 18f));
        int p = CockpitTheme.dp(ctx, 16f);
        tile.setPadding(p, p, p, p);
        tile.setOnClickListener(onClick);

        TextView tvGlyph = CockpitTheme.label(ctx, glyph, 42f, accent, CockpitTheme.FONT_DISPLAY_LIGHT);
        tvGlyph.setGravity(Gravity.CENTER);
        tile.addView(tvGlyph);

        TextView tvTitle = CockpitTheme.microLabel(ctx, title, CockpitTheme.INK_PRIMARY);
        tvTitle.setTextSize(13f);
        tvTitle.setLetterSpacing(0.18f);
        tvTitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = CockpitTheme.dp(ctx, 14f);
        tile.addView(tvTitle, tlp);

        TextView tvMeta = CockpitTheme.label(ctx, meta, 11.5f, CockpitTheme.INK_SECONDARY, CockpitTheme.FONT_LIGHT);
        tvMeta.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = CockpitTheme.dp(ctx, 5f);
        tile.addView(tvMeta, mlp);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        lp.leftMargin = CockpitTheme.dp(ctx, 9f);
        lp.rightMargin = CockpitTheme.dp(ctx, 9f);
        parent.addView(tile, lp);
    }

    private static void addSubHeader(Context ctx, LinearLayout root, String title,
                                     String rightLabel, View.OnClickListener rightClick,
                                     final Sfx sfx, final Runnable back) {
        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);

        TextView btnBack = CockpitTheme.touchAction(ctx, "‹ Games", 12.5f, CockpitTheme.INK_SECONDARY, true);
        btnBack.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { sfx.tap(); back.run(); }
        });
        hdr.addView(btnBack);

        TextView tv = CockpitTheme.microLabel(ctx, title, CockpitTheme.INK_PRIMARY);
        tv.setTextSize(12.5f);
        tv.setLetterSpacing(0.20f);
        tv.setGravity(Gravity.CENTER);
        hdr.addView(tv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        if (rightLabel != null && rightClick != null) {
            TextView rBtn = CockpitTheme.touchAction(ctx, rightLabel, 12f, CockpitTheme.ACCENT_BRONZE, true);
            rBtn.setOnClickListener(rightClick);
            hdr.addView(rBtn);
        }
        root.addView(hdr);
        root.addView(CockpitTheme.hDivider(ctx), topMarginLp(ctx, 10f, 1));
    }

    // ─── 1. FLAPPY GLIDER (60FPS CANVAS + SOUND) ─────────────────────────────
    private static void showFlappy(final Context ctx, final LinearLayout root,
                                   final SpeedProvider speedProvider, final Sfx sfx,
                                   final Runnable back, final Runnable[] cleanup) {
        root.removeAllViews();
        final FlappyCanvasView game = new FlappyCanvasView(ctx, speedProvider, sfx);
        addSubHeader(ctx, root, "FLAPPY GLIDER   •   TAP TO FLY", "Reset Best",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { game.resetBest(); }
                }, sfx, back);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        glp.topMargin = CockpitTheme.dp(ctx, 14f);
        root.addView(game, glp);
        cleanup[0] = new Runnable() {
            @Override public void run() { game.stop(); }
        };
    }

    private static final class FlappyCanvasView extends View {
        private final SpeedProvider speedProvider;
        private final Sfx sfx;
        private final SharedPreferences sp;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path wing = new Path();
        private final RectF r = new RectF();
        private final Random rng = new Random();

        private float birdY = 0.45f;
        private float velY = 0f;
        private int score = 0;
        private int best = 0;
        private boolean playing = false;
        private boolean gameOver = false;
        private boolean alive = true;
        private long lastNs = 0L;

        private final float[] pipeX = {1.15f, 1.65f, 2.15f};
        private final float[] pipeGapY = {0.42f, 0.56f, 0.36f};
        private final boolean[] pipeScored = {false, false, false};

        FlappyCanvasView(Context c, SpeedProvider spdr, Sfx sfx) {
            super(c);
            this.speedProvider = spdr;
            this.sfx = sfx;
            this.sp = c.getSharedPreferences(PREF_GAMES, Context.MODE_PRIVATE);
            this.best = sp.getInt(KEY_FLAPPY_BEST, 0);
            t.setFontFeatureSettings("tnum");
            setBackground(outlinedCard(c, 0xFF0A0908, 16f));
        }

        void resetBest() {
            best = 0;
            sp.edit().putInt(KEY_FLAPPY_BEST, 0).apply();
            invalidate();
        }

        void stop() { alive = false; playing = false; }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (event.getAction() != MotionEvent.ACTION_DOWN) return true;
            if (speedProvider != null && speedProvider.getSpeedKmh() >= 3.0f) {
                playing = false;
                invalidate();
                return true;
            }
            if (!playing) {
                birdY = 0.45f;
                velY = -0.58f;
                score = 0;
                gameOver = false;
                playing = true;
                for (int i = 0; i < 3; i++) {
                    pipeX[i] = 1.05f + i * 0.48f;
                    pipeGapY[i] = 0.25f + rng.nextFloat() * 0.45f;
                    pipeScored[i] = false;
                }
                lastNs = System.nanoTime();
                sfx.flap();
                postInvalidateOnAnimation();
            } else {
                velY = -0.62f;
                sfx.flap();
                try { performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK); } catch (Throwable ignored) {}
            }
            return true;
        }

        @Override
        protected void onDraw(Canvas c) {
            super.onDraw(c);
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;

            long now = System.nanoTime();
            float dt = lastNs > 0L ? Math.min(0.05f, (now - lastNs) / 1_000_000_000f) : 0.016f;
            lastNs = now;

            float birdX = 0.24f;
            float birdR = Math.min(w, h) * 0.032f;
            float gapH = 0.30f;
            float pipeW = 0.075f;

            if (playing && alive) {
                if (speedProvider != null && speedProvider.getSpeedKmh() >= 3.0f) {
                    playing = false;
                } else {
                    velY += 1.65f * dt;
                    birdY += velY * dt;
                    for (int i = 0; i < 3; i++) {
                        pipeX[i] -= 0.34f * dt;
                        if (pipeX[i] < -pipeW) {
                            pipeX[i] = Math.max(pipeX[(i + 1) % 3], pipeX[(i + 2) % 3]) + 0.48f;
                            pipeGapY[i] = 0.24f + rng.nextFloat() * 0.46f;
                            pipeScored[i] = false;
                        }
                        if (!pipeScored[i] && pipeX[i] + pipeW < birdX) {
                            pipeScored[i] = true;
                            score++;
                            sfx.score();
                            if (score > best) {
                                best = score;
                                sp.edit().putInt(KEY_FLAPPY_BEST, best).apply();
                            }
                        }
                        if (birdX * w + birdR * 0.85f > pipeX[i] * w
                                && birdX * w - birdR * 0.85f < (pipeX[i] + pipeW) * w) {
                            float topEnd = (pipeGapY[i] - gapH * 0.5f) * h;
                            float botStart = (pipeGapY[i] + gapH * 0.5f) * h;
                            if (birdY * h - birdR * 0.85f < topEnd || birdY * h + birdR * 0.85f > botStart) {
                                playing = false;
                                gameOver = true;
                                sfx.fail();
                            }
                        }
                    }
                    if (birdY < 0.03f || birdY > 0.97f) {
                        playing = false;
                        gameOver = true;
                        sfx.fail();
                    }
                }
            }

            p.setColor(0x18D9D1C7);
            c.drawRect(0, h * 0.5f, w, h * 0.5f + 1f, p);
            p.setColor(0x369E7456);
            c.drawRect(0, h * 0.03f, w, h * 0.03f + 1.5f, p);
            c.drawRect(0, h * 0.97f - 1.5f, w, h * 0.97f, p);

            for (int i = 0; i < 3; i++) {
                float px = pipeX[i] * w;
                float pw = pipeW * w;
                float topEnd = (pipeGapY[i] - gapH * 0.5f) * h;
                float botStart = (pipeGapY[i] + gapH * 0.5f) * h;
                p.setColor(0xFF1F1B18);
                r.set(px, 0, px + pw, Math.max(0, topEnd));
                c.drawRoundRect(r, 10f, 10f, p);
                r.set(px, Math.min(h, botStart), px + pw, h);
                c.drawRoundRect(r, 10f, 10f, p);
                p.setColor(0x44D9D1C7);
                if (topEnd > 6f) c.drawRect(px + 2f, topEnd - 3f, px + pw - 2f, topEnd - 1f, p);
                if (botStart < h - 6f) c.drawRect(px + 2f, botStart + 1f, px + pw - 2f, botStart + 3f, p);
            }

            float gx = birdX * w;
            float gy = birdY * h;
            float angleDeg = Math.max(-28f, Math.min(48f, velY * 52f));
            p.setColor(0x339E7456);
            c.drawCircle(gx - birdR * 1.45f, gy - velY * 14f, birdR * 0.36f, p);
            c.drawCircle(gx - birdR * 2.55f, gy - velY * 26f, birdR * 0.22f, p);

            c.save();
            c.rotate(angleDeg, gx, gy);
            wing.reset();
            wing.moveTo(gx + birdR * 1.35f, gy);
            wing.lineTo(gx - birdR * 1.0f, gy - birdR * 0.85f);
            wing.lineTo(gx - birdR * 0.45f, gy);
            wing.lineTo(gx - birdR * 1.0f, gy + birdR * 0.85f);
            wing.close();
            p.setColor(CockpitTheme.ACCENT_BRONZE);
            c.drawPath(wing, p);
            p.setColor(0xFFD9D1C7);
            c.drawCircle(gx + birdR * 0.4f, gy, birdR * 0.20f, p);
            c.restore();

            t.setTypeface(CockpitTheme.FONT_DISPLAY_LIGHT);
            t.setTextAlign(Paint.Align.CENTER);
            t.setTextSize(h * 0.11f);
            t.setColor(CockpitTheme.INK_PRIMARY);
            c.drawText(String.valueOf(score), w * 0.5f, h * 0.14f, t);

            t.setTypeface(CockpitTheme.FONT_MEDIUM);
            t.setTextSize(h * 0.036f);
            t.setColor(CockpitTheme.INK_SECONDARY);
            c.drawText("BEST " + best, w * 0.5f, h * 0.20f, t);

            if (!playing) {
                t.setTypeface(CockpitTheme.FONT_LIGHT);
                t.setTextSize(h * 0.055f);
                t.setColor(CockpitTheme.INK_PRIMARY);
                boolean movingNow = speedProvider != null && speedProvider.getSpeedKmh() >= 3.0f;
                c.drawText(movingNow ? "Paused — vehicle moving"
                        : (gameOver ? "Tap to fly again" : "Tap to start"), w * 0.5f, h * 0.56f, t);
            } else if (alive) {
                postInvalidateOnAnimation();
            }
        }
    }

    // ─── 2. TIC-TAC-TOE (2-PLAYER & VS CAR AI + SOUND) ───────────────────────
    private static void showTicTacToe(final Context ctx, final LinearLayout root,
                                      final SpeedProvider speedProvider, final Sfx sfx,
                                      final Runnable back, final Runnable[] cleanup) {
        final boolean[] twoPlayer = {true};
        final int[] score = {0, 0, 0};
        final Runnable[] render = new Runnable[1];
        render[0] = new Runnable() {
            @Override public void run() {
                root.removeAllViews();
                final char[] board = {' ', ' ', ' ', ' ', ' ', ' ', ' ', ' ', ' '};
                final TextView[] cells = new TextView[9];
                final char[] turn = {'X'};
                final boolean[] over = {false};
                final Random rng = new Random();

                addSubHeader(ctx, root,
                        "TIC-TAC-TOE   •   " + (twoPlayer[0] ? "P1 (X) " : "YOU (X) ") + score[0]
                                + "  :  " + score[1] + (twoPlayer[0] ? " P2 (O)" : " CAR (O)"),
                        twoPlayer[0] ? "Switch: vs AI" : "Switch: 2-Player",
                        new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                sfx.tap();
                                twoPlayer[0] = !twoPlayer[0];
                                score[0] = 0; score[1] = 0; score[2] = 0;
                                render[0].run();
                            }
                        }, sfx, back);

                LinearLayout body = new LinearLayout(ctx);
                body.setOrientation(LinearLayout.VERTICAL);
                body.setGravity(Gravity.CENTER);

                final TextView status = CockpitTheme.label(ctx,
                        twoPlayer[0] ? "Player 1 (X) turn" : "Your turn (X)",
                        15f, CockpitTheme.INK_SECONDARY, CockpitTheme.FONT_LIGHT);
                status.setGravity(Gravity.CENTER);
                body.addView(status, bottomMarginLp(ctx, 18f));

                final Runnable sync = new Runnable() {
                    @Override public void run() {
                        for (int i = 0; i < 9; i++) {
                            cells[i].setText(board[i] == ' ' ? "" : String.valueOf(board[i]));
                            cells[i].setTextColor(board[i] == 'X' ? CockpitTheme.ACCENT_BRONZE : CockpitTheme.ACCENT_SAGE);
                        }
                    }
                };

                LinearLayout grid = new LinearLayout(ctx);
                grid.setOrientation(LinearLayout.VERTICAL);
                grid.setGravity(Gravity.CENTER);
                int cellSz = CockpitTheme.dp(ctx, 118f);
                for (int r = 0; r < 3; r++) {
                    LinearLayout row = new LinearLayout(ctx);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER);
                    for (int c = 0; c < 3; c++) {
                        final int idx = r * 3 + c;
                        TextView cell = CockpitTheme.label(ctx, "", 48f, CockpitTheme.INK_PRIMARY, CockpitTheme.FONT_DISPLAY_LIGHT);
                        cell.setGravity(Gravity.CENTER);
                        cell.setBackground(outlinedCard(ctx, CockpitTheme.SURFACE_SOFT, 14f));
                        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(cellSz, cellSz);
                        int m = CockpitTheme.dp(ctx, 6f);
                        clp.setMargins(m, m, m, m);
                        cell.setOnClickListener(new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                if (over[0] || board[idx] != ' ') return;
                                if (speedProvider != null && speedProvider.getSpeedKmh() >= 3.0f) {
                                    status.setText("Locked while moving");
                                    return;
                                }
                                board[idx] = turn[0];
                                if (hasWon(board, turn[0])) {
                                    over[0] = true;
                                    if (turn[0] == 'X') score[0]++; else score[1]++;
                                    sfx.win();
                                    highlightWinLine(ctx, cells, board, turn[0]);
                                    status.setText(turn[0] == 'X'
                                            ? (twoPlayer[0] ? "Player 1 (X) wins!" : "You win!")
                                            : (twoPlayer[0] ? "Player 2 (O) wins!" : "Car wins!"));
                                    status.setTextColor(turn[0] == 'X' ? CockpitTheme.ACCENT_BRONZE : CockpitTheme.ACCENT_SAGE);
                                } else if (isFull(board)) {
                                    over[0] = true;
                                    score[2]++;
                                    sfx.fail();
                                    status.setText("Draw");
                                } else if (!twoPlayer[0]) {
                                    sfx.tap();
                                    int ai = pickAiMove(board, rng);
                                    if (ai >= 0) board[ai] = 'O';
                                    if (hasWon(board, 'O')) {
                                        over[0] = true;
                                        score[1]++;
                                        sfx.fail();
                                        highlightWinLine(ctx, cells, board, 'O');
                                        status.setText("Car wins!");
                                        status.setTextColor(CockpitTheme.ACCENT_SAGE);
                                    } else if (isFull(board)) {
                                        over[0] = true;
                                        score[2]++;
                                        sfx.fail();
                                        status.setText("Draw");
                                    } else {
                                        status.setText("Your turn (X)");
                                    }
                                } else {
                                    sfx.tap();
                                    turn[0] = (turn[0] == 'X') ? 'O' : 'X';
                                    status.setText(turn[0] == 'X' ? "Player 1 (X) turn" : "Player 2 (O) turn");
                                }
                                sync.run();
                            }
                        });
                        cells[idx] = cell;
                        row.addView(cell, clp);
                    }
                    grid.addView(row);
                }
                body.addView(grid);

                TextView reset = CockpitTheme.touchAction(ctx, "Next Round", 13f, CockpitTheme.ACCENT_BRONZE, true);
                reset.setPadding(CockpitTheme.dp(ctx, 32f), CockpitTheme.dp(ctx, 12f),
                        CockpitTheme.dp(ctx, 32f), CockpitTheme.dp(ctx, 12f));
                reset.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { sfx.tap(); render[0].run(); }
                });
                LinearLayout.LayoutParams rstLp = new LinearLayout.LayoutParams(
                        CockpitTheme.dp(ctx, 210f), LinearLayout.LayoutParams.WRAP_CONTENT);
                rstLp.topMargin = CockpitTheme.dp(ctx, 22f);
                body.addView(reset, rstLp);
                root.addView(body, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
            }
        };
        cleanup[0] = null;
        render[0].run();
    }

    // ─── 3. 2048 (CLASSIC SLIDING PUZZLE, MATTE OBSIDIAN + BRONZE) ───────────
    private static void show2048(final Context ctx, final LinearLayout root,
                                 final SpeedProvider speedProvider, final Sfx sfx,
                                 final Runnable back, final Runnable[] cleanup) {
        root.removeAllViews();
        final Game2048View view = new Game2048View(ctx, speedProvider, sfx);
        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);

        TextView btnBack = CockpitTheme.touchAction(ctx, "‹ Games", 12.5f, CockpitTheme.INK_SECONDARY, true);
        btnBack.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { sfx.tap(); back.run(); }
        });
        hdr.addView(btnBack);

        TextView tv = CockpitTheme.microLabel(ctx, "2048   •   SWIPE TO MERGE", CockpitTheme.INK_PRIMARY);
        tv.setTextSize(12.5f);
        tv.setLetterSpacing(0.20f);
        tv.setGravity(Gravity.CENTER);
        hdr.addView(tv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView btnUndo = CockpitTheme.touchAction(ctx, "Undo", 12f, CockpitTheme.INK_SECONDARY, true);
        btnUndo.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (view.undo()) sfx.tap();
            }
        });
        hdr.addView(btnUndo);

        TextView btnNew = CockpitTheme.touchAction(ctx, "New Game", 12f, CockpitTheme.ACCENT_BRONZE, true);
        LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        nLp.leftMargin = CockpitTheme.dp(ctx, 8f);
        btnNew.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { sfx.tap(); view.reset(); }
        });
        hdr.addView(btnNew, nLp);

        root.addView(hdr);
        root.addView(CockpitTheme.hDivider(ctx), topMarginLp(ctx, 10f, 1));
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        glp.topMargin = CockpitTheme.dp(ctx, 14f);
        root.addView(view, glp);
        cleanup[0] = null;
    }

    private static final class Game2048View extends View {
        private final SpeedProvider speedProvider;
        private final Sfx sfx;
        private final SharedPreferences sp;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rf = new RectF();
        private final Random rng = new Random();
        private final int[][] g = new int[4][4];
        private final int[][] prevG = new int[4][4];
        private int prevScore = 0;
        private boolean hasUndo = false;
        private int score = 0;
        private int best = 0;
        private boolean over = false;
        private float downX, downY;

        Game2048View(Context c, SpeedProvider spdr, Sfx sfx) {
            super(c);
            this.speedProvider = spdr;
            this.sfx = sfx;
            this.sp = c.getSharedPreferences(PREF_GAMES, Context.MODE_PRIVATE);
            this.best = sp.getInt(KEY_2048_BEST, 0);
            t.setFontFeatureSettings("tnum");
            reset();
        }

        void reset() {
            for (int r = 0; r < 4; r++) for (int c = 0; c < 4; c++) g[r][c] = 0;
            score = 0;
            prevScore = 0;
            hasUndo = false;
            over = false;
            spawn();
            spawn();
            invalidate();
        }

        private void spawn() {
            List<int[]> empty = new ArrayList<>();
            for (int r = 0; r < 4; r++) for (int c = 0; c < 4; c++) if (g[r][c] == 0) empty.add(new int[]{r, c});
            if (empty.isEmpty()) return;
            int[] pos = empty.get(rng.nextInt(empty.size()));
            g[pos[0]][pos[1]] = rng.nextInt(10) == 0 ? 4 : 2;
        }

        private boolean canMove() {
            for (int r = 0; r < 4; r++) {
                for (int c = 0; c < 4; c++) {
                    if (g[r][c] == 0) return true;
                    if (c < 3 && g[r][c] == g[r][c + 1]) return true;
                    if (r < 3 && g[r][c] == g[r + 1][c]) return true;
                }
            }
            return false;
        }

        private boolean slideLine(int[] line) {
            int[] compact = new int[4];
            int idx = 0;
            for (int v : line) if (v != 0) compact[idx++] = v;
            boolean merged = false;
            for (int i = 0; i < 3; i++) {
                if (compact[i] != 0 && compact[i] == compact[i + 1]) {
                    compact[i] *= 2;
                    score += compact[i];
                    compact[i + 1] = 0;
                    merged = true;
                }
            }
            int[] out = new int[4];
            idx = 0;
            for (int v : compact) if (v != 0) out[idx++] = v;
            boolean changed = merged;
            for (int i = 0; i < 4; i++) {
                if (line[i] != out[i]) changed = true;
                line[i] = out[i];
            }
            if (merged) sfx.merge();
            return changed;
        }

        boolean undo() {
            if (!hasUndo) return false;
            for (int r = 0; r < 4; r++) System.arraycopy(prevG[r], 0, g[r], 0, 4);
            score = prevScore;
            over = false;
            hasUndo = false;
            invalidate();
            return true;
        }

        private void move(int dir) { // 0 left, 1 right, 2 up, 3 down
            if (over || (speedProvider != null && speedProvider.getSpeedKmh() >= 3.0f)) return;
            int[][] snap = new int[4][4];
            for (int r = 0; r < 4; r++) System.arraycopy(g[r], 0, snap[r], 0, 4);
            int snapScore = score;
            boolean moved = false;
            int[] line = new int[4];
            for (int i = 0; i < 4; i++) {
                for (int j = 0; j < 4; j++) {
                    if (dir == 0) line[j] = g[i][j];
                    else if (dir == 1) line[j] = g[i][3 - j];
                    else if (dir == 2) line[j] = g[j][i];
                    else line[j] = g[3 - j][i];
                }
                if (slideLine(line)) moved = true;
                for (int j = 0; j < 4; j++) {
                    if (dir == 0) g[i][j] = line[j];
                    else if (dir == 1) g[i][3 - j] = line[j];
                    else if (dir == 2) g[j][i] = line[j];
                    else g[3 - j][i] = line[j];
                }
            }
            if (moved) {
                for (int r = 0; r < 4; r++) System.arraycopy(snap[r], 0, prevG[r], 0, 4);
                prevScore = snapScore;
                hasUndo = true;
                spawn();
                try { performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK); } catch (Throwable ignored) {}
                if (score > best) {
                    best = score;
                    sp.edit().putInt(KEY_2048_BEST, best).apply();
                }
                if (!canMove()) {
                    over = true;
                    sfx.fail();
                } else {
                    sfx.tap();
                }
                invalidate();
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (e.getAction() == MotionEvent.ACTION_DOWN) {
                downX = e.getX();
                downY = e.getY();
                return true;
            } else if (e.getAction() == MotionEvent.ACTION_UP) {
                float dx = e.getX() - downX;
                float dy = e.getY() - downY;
                if (Math.abs(dx) > 40f || Math.abs(dy) > 40f) {
                    if (Math.abs(dx) > Math.abs(dy)) move(dx < 0 ? 0 : 1);
                    else move(dy < 0 ? 2 : 3);
                }
                return true;
            }
            return true;
        }

        private int tileColor(int v) {
            switch (v) {
                case 0: return 0xFF141110;
                case 2: return 0xFF211C19;
                case 4: return 0xFF2D241E;
                case 8: return 0xFF5D4231;
                case 16: return 0xFF7B533B;
                case 32: return 0xFF9E7456;
                case 64: return 0xFFB08452;
                case 128: return 0xFF5B8064;
                case 256: return 0xFF6B9E78;
                case 512: return 0xFF4F7496;
                default: return 0xFF8C3B36;
            }
        }

        @Override
        protected void onDraw(Canvas c) {
            super.onDraw(c);
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;

            float boardSz = Math.min(w * 0.56f, h * 0.90f);
            float bx = (w - boardSz) * 0.5f;
            float by = (h - boardSz) * 0.5f;
            float gap = boardSz * 0.028f;
            float cellSz = (boardSz - gap * 5f) / 4f;

            // Board frame
            p.setColor(0xFF0E0C0B);
            rf.set(bx, by, bx + boardSz, by + boardSz);
            c.drawRoundRect(rf, 18f, 18f, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.4f);
            p.setColor(0x22D9D1C7);
            c.drawRoundRect(rf, 18f, 18f, p);
            p.setStyle(Paint.Style.FILL);

            // Side score & best readout (clean negative space!)
            t.setTextAlign(Paint.Align.LEFT);
            t.setTypeface(CockpitTheme.FONT_MEDIUM);
            t.setTextSize(13f);
            t.setColor(CockpitTheme.INK_SECONDARY);
            c.drawText("SCORE", Math.max(24f, bx - 150f), by + 44f, t);
            t.setTypeface(CockpitTheme.FONT_DISPLAY_LIGHT);
            t.setTextSize(42f);
            t.setColor(CockpitTheme.INK_PRIMARY);
            c.drawText(String.valueOf(score), Math.max(24f, bx - 150f), by + 92f, t);

            t.setTypeface(CockpitTheme.FONT_MEDIUM);
            t.setTextSize(13f);
            t.setColor(CockpitTheme.INK_SECONDARY);
            c.drawText("BEST", Math.max(24f, bx - 150f), by + 150f, t);
            t.setTypeface(CockpitTheme.FONT_DISPLAY_LIGHT);
            t.setTextSize(34f);
            t.setColor(CockpitTheme.ACCENT_BRONZE);
            c.drawText(String.valueOf(best), Math.max(24f, bx - 150f), by + 190f, t);

            t.setTextAlign(Paint.Align.CENTER);
            for (int r = 0; r < 4; r++) {
                for (int col = 0; col < 4; col++) {
                    int v = g[r][col];
                    float x = bx + gap + col * (cellSz + gap);
                    float y = by + gap + r * (cellSz + gap);
                    p.setColor(tileColor(v));
                    rf.set(x, y, x + cellSz, y + cellSz);
                    c.drawRoundRect(rf, 12f, 12f, p);
                    if (v > 0) {
                        t.setTypeface(CockpitTheme.FONT_MEDIUM);
                        t.setTextSize(v >= 1000 ? cellSz * 0.28f : (v >= 100 ? cellSz * 0.34f : cellSz * 0.42f));
                        t.setColor(v <= 4 ? CockpitTheme.INK_PRIMARY : 0xFFF4EDE6);
                        c.drawText(String.valueOf(v), x + cellSz * 0.5f, y + cellSz * 0.62f, t);
                    }
                }
            }

            if (over) {
                t.setTypeface(CockpitTheme.FONT_MEDIUM);
                t.setTextSize(26f);
                t.setColor(CockpitTheme.ACCENT_AMBER);
                c.drawText("NO MOVES — TAP NEW GAME", w * 0.5f, by + boardSz - 16f, t);
            }
        }
    }

    // ─── 4. REACTION DUEL (1P BEST MS & 2P SPLIT-SCREEN + SOUND) ─────────────
    private static void showReaction(final Context ctx, final LinearLayout root,
                                     final SpeedProvider speedProvider, final Sfx sfx,
                                     final Runnable back, final Runnable[] cleanup) {
        final SharedPreferences sp = ctx.getSharedPreferences(PREF_GAMES, Context.MODE_PRIVATE);
        final boolean[] twoPlayer = {true};
        final int[] pScore = {0, 0};
        final Handler h = new Handler(Looper.getMainLooper());
        final Runnable[] render = new Runnable[1];
        render[0] = new Runnable() {
            @Override public void run() {
                h.removeCallbacksAndMessages(null);
                root.removeAllViews();
                final Random rng = new Random();
                final int[] state = {0};
                final long[] goAt = {0L};
                final int[] bestMs = {sp.getInt(KEY_REACT_BEST, Integer.MAX_VALUE)};

                addSubHeader(ctx, root,
                        twoPlayer[0]
                                ? ("REACTION DUEL   •   P1 " + pScore[0] + "  :  " + pScore[1] + " P2")
                                : ("REACTION TIMER   •   BEST " + (bestMs[0] < Integer.MAX_VALUE ? (bestMs[0] + " MS") : "--")),
                        twoPlayer[0] ? "Switch: 1-Player" : "Switch: 2-Player",
                        new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                sfx.tap();
                                twoPlayer[0] = !twoPlayer[0];
                                pScore[0] = 0; pScore[1] = 0;
                                render[0].run();
                            }
                        }, sfx, back);

                LinearLayout area = new LinearLayout(ctx);
                area.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
                alp.topMargin = CockpitTheme.dp(ctx, 20f);

                final TextView padL = CockpitTheme.label(ctx,
                        twoPlayer[0] ? "PLAYER 1\nTap to start" : "Tap anywhere to start",
                        24f, CockpitTheme.INK_PRIMARY, CockpitTheme.FONT_DISPLAY_LIGHT);
                padL.setGravity(Gravity.CENTER);
                padL.setBackground(outlinedCard(ctx, CockpitTheme.SURFACE_SOFT, 18f));

                final TextView padR = CockpitTheme.label(ctx, "PLAYER 2\nTap to start",
                        24f, CockpitTheme.INK_PRIMARY, CockpitTheme.FONT_DISPLAY_LIGHT);
                padR.setGravity(Gravity.CENTER);
                padR.setBackground(outlinedCard(ctx, CockpitTheme.SURFACE_SOFT, 18f));

                final Runnable goTask = new Runnable() {
                    @Override public void run() {
                        state[0] = 2;
                        goAt[0] = System.currentTimeMillis();
                        sfx.go();
                        padL.setText(twoPlayer[0] ? "TAP!" : "TAP NOW!");
                        padL.setBackground(outlinedCard(ctx, 0xFF3E6E4B, 18f));
                        if (twoPlayer[0]) {
                            padR.setText("TAP!");
                            padR.setBackground(outlinedCard(ctx, 0xFF3E6E4B, 18f));
                        }
                    }
                };

                final View.OnClickListener handleTap = new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (speedProvider != null && speedProvider.getSpeedKmh() >= 3.0f) {
                            h.removeCallbacksAndMessages(null);
                            state[0] = 0;
                            padL.setText("Locked while moving");
                            return;
                        }
                        boolean isP1 = (v == padL);
                        if (state[0] == 0) {
                            state[0] = 1;
                            sfx.tap();
                            padL.setText(twoPlayer[0] ? "PLAYER 1\nWait for green..." : "Wait for green...");
                            padL.setBackground(outlinedCard(ctx, 0xFF5A241E, 18f));
                            if (twoPlayer[0]) {
                                padR.setText("PLAYER 2\nWait for green...");
                                padR.setBackground(outlinedCard(ctx, 0xFF5A241E, 18f));
                            }
                            h.postDelayed(goTask, 1300L + rng.nextInt(2600));
                        } else if (state[0] == 1) {
                            h.removeCallbacksAndMessages(null);
                            state[0] = 0;
                            sfx.fail();
                            if (twoPlayer[0]) {
                                if (isP1) pScore[1]++; else pScore[0]++;
                                padL.setText(isP1 ? "Too early!\nP2 gets point" : "P1 wins point!\nTap to race");
                                padR.setText(!isP1 ? "Too early!\nP1 gets point" : "P2 wins point!\nTap to race");
                            } else {
                                padL.setText("Too early — tap to retry");
                            }
                            padL.setBackground(outlinedCard(ctx, CockpitTheme.SURFACE_SOFT, 18f));
                            padR.setBackground(outlinedCard(ctx, CockpitTheme.SURFACE_SOFT, 18f));
                        } else {
                            int ms = (int) (System.currentTimeMillis() - goAt[0]);
                            state[0] = 0;
                            sfx.win();
                            if (twoPlayer[0]) {
                                if (isP1) pScore[0]++; else pScore[1]++;
                                padL.setText(isP1 ? ("P1 WINS!\n" + ms + " ms") : "Tap to race");
                                padR.setText(!isP1 ? ("P2 WINS!\n" + ms + " ms") : "Tap to race");
                                padL.setBackground(outlinedCard(ctx,
                                        isP1 ? 0xFF3E6E4B : CockpitTheme.SURFACE_SOFT, 18f));
                                padR.setBackground(outlinedCard(ctx,
                                        !isP1 ? 0xFF3E6E4B : CockpitTheme.SURFACE_SOFT, 18f));
                            } else {
                                if (ms < bestMs[0]) {
                                    bestMs[0] = ms;
                                    sp.edit().putInt(KEY_REACT_BEST, ms).apply();
                                }
                                padL.setText(ms + " ms\nBest: " + bestMs[0] + " ms\nTap to retry");
                                padL.setBackground(outlinedCard(ctx, CockpitTheme.SURFACE_SOFT, 18f));
                            }
                        }
                    }
                };

                padL.setOnClickListener(handleTap);
                padR.setOnClickListener(handleTap);

                LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
                if (twoPlayer[0]) lp1.rightMargin = CockpitTheme.dp(ctx, 12f);
                area.addView(padL, lp1);
                if (twoPlayer[0]) {
                    LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
                    lp2.leftMargin = CockpitTheme.dp(ctx, 12f);
                    area.addView(padR, lp2);
                }
                root.addView(area, alp);
            }
        };
        cleanup[0] = new Runnable() {
            @Override public void run() { h.removeCallbacksAndMessages(null); }
        };
        render[0].run();
    }

    private static GradientDrawable outlinedCard(Context ctx, int fill, float radiusDp) {
        GradientDrawable d = CockpitTheme.borderlessSurface(fill, radiusDp, ctx);
        d.setStroke(CockpitTheme.dp(ctx, 1f), 0x20D9D1C7);
        return d;
    }

    private static LinearLayout.LayoutParams topMarginLp(Context ctx, float dpTop, int h) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, h);
        lp.topMargin = CockpitTheme.dp(ctx, dpTop);
        return lp;
    }

    private static LinearLayout.LayoutParams bottomMarginLp(Context ctx, float dpBot) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = CockpitTheme.dp(ctx, dpBot);
        return lp;
    }

    private static void highlightWinLine(Context ctx, TextView[] cells, char[] b, char p) {
        int[][] w = {{0,1,2},{3,4,5},{6,7,8},{0,3,6},{1,4,7},{2,5,8},{0,4,8},{2,4,6}};
        int fill = (p == 'X') ? 0x339E7456 : 0x336B9E78;
        int stroke = (p == 'X') ? CockpitTheme.ACCENT_BRONZE : CockpitTheme.ACCENT_SAGE;
        for (int[] l : w) {
            if (b[l[0]] == p && b[l[1]] == p && b[l[2]] == p) {
                for (int idx : l) {
                    GradientDrawable d = CockpitTheme.borderlessSurface(fill, 14f, ctx);
                    d.setStroke(CockpitTheme.dp(ctx, 1.8f), stroke);
                    cells[idx].setBackground(d);
                }
                return;
            }
        }
    }

    private static boolean hasWon(char[] b, char p) {
        int[][] w = {{0,1,2},{3,4,5},{6,7,8},{0,3,6},{1,4,7},{2,5,8},{0,4,8},{2,4,6}};
        for (int[] l : w) if (b[l[0]] == p && b[l[1]] == p && b[l[2]] == p) return true;
        return false;
    }

    private static boolean isFull(char[] b) {
        for (char c : b) if (c == ' ') return false;
        return true;
    }

    private static int pickAiMove(char[] b, Random rng) {
        for (int i = 0; i < 9; i++) {
            if (b[i] == ' ') { b[i] = 'O'; boolean w = hasWon(b, 'O'); b[i] = ' '; if (w) return i; }
        }
        for (int i = 0; i < 9; i++) {
            if (b[i] == ' ') { b[i] = 'X'; boolean bl = hasWon(b, 'X'); b[i] = ' '; if (bl) return i; }
        }
        if (b[4] == ' ') return 4;
        int start = rng.nextInt(9);
        for (int k = 0; k < 9; k++) { int i = (start + k) % 9; if (b[i] == ' ') return i; }
        return -1;
    }
}
