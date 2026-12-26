package com.drivecockpit.ui;

import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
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

import java.util.Random;

/**
 * Full-screen matte-obsidian parked Games hub (zero cramped popup boxes, zero
 * voice/TTS dependency, zero background CPU/RAM when closed).
 *
 * Includes:
 *   1. Tic-Tac-Toe (2-Player Pass & Play or vs Car AI, with live scoreboard)
 *   2. Reaction Duel (1-Player Best ms or 2-Player Split-Screen tap race)
 *   3. Flappy Glider (ultra-light 60fps pure-Canvas Flappy Bird rewrite, best score saved)
 *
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
    private static final String KEY_REACT_BEST = "react_best_ms";

    private CockpitGamesDialog() {}

    public static void show(final Context ctx, final Speaker ignoredSpeaker, final SpeedProvider speedProvider) {
        final Dialog dlg = new Dialog(ctx, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setLayout(WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT);
            dlg.getWindow().setBackgroundDrawableResource(android.R.color.black);
        }

        final FrameLayout shell = new FrameLayout(ctx);
        shell.setBackgroundColor(CockpitTheme.BG_OBSIDIAN);

        final LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        int padH = CockpitTheme.dp(ctx, 28f);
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
                int reactBest = sp.getInt(KEY_REACT_BEST, 0);

                // Clean top header bar
                LinearLayout hdr = new LinearLayout(ctx);
                hdr.setOrientation(LinearLayout.HORIZONTAL);
                hdr.setGravity(Gravity.CENTER_VERTICAL);
                TextView title = CockpitTheme.microLabel(ctx, "PARKED GAMES", CockpitTheme.INK_PRIMARY);
                title.setTextSize(13f);
                title.setLetterSpacing(0.22f);
                hdr.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

                TextView btnClose = CockpitTheme.touchAction(ctx, "Close", 12.5f, CockpitTheme.INK_SECONDARY, true);
                btnClose.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { dlg.dismiss(); }
                });
                hdr.addView(btnClose);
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

                // Wide horizontal 3-card cockpit launcher (fits 1280x720 effortlessly, zero scroll!)
                LinearLayout cards = new LinearLayout(ctx);
                cards.setOrientation(LinearLayout.HORIZONTAL);
                cards.setGravity(Gravity.CENTER);

                addGameTile(ctx, cards, "TIC-TAC-TOE", "2-Player & vs Car AI", "X  O",
                        CockpitTheme.ACCENT_BRONZE, new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                showTicTacToe(ctx, root, speedProvider, showHub[0], activeCleanup);
                            }
                        });
                addGameTile(ctx, cards, "REACTION DUEL",
                        reactBest > 0 ? ("1P Best " + reactBest + " ms  •  2P Race") : "1P Reflex  •  2P Split Race",
                        "MS", CockpitTheme.ACCENT_SAGE, new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                showReaction(ctx, root, speedProvider, showHub[0], activeCleanup);
                            }
                        });
                addGameTile(ctx, cards, "FLAPPY GLIDER",
                        flappyBest > 0 ? ("Best Score " + flappyBest) : "Tap to Fly  •  60fps",
                        "▸", CockpitTheme.INK_PRIMARY, new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                showFlappy(ctx, root, speedProvider, showHub[0], activeCleanup);
                            }
                        });

                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
                clp.topMargin = CockpitTheme.dp(ctx, 24f);
                clp.bottomMargin = CockpitTheme.dp(ctx, 18f);
                root.addView(cards, clp);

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
        // Crisp hairline-edged dark surface so cards & pads read cleanly at night without glowing
        android.graphics.drawable.GradientDrawable cardBg =
                CockpitTheme.borderlessSurface(CockpitTheme.SURFACE_SOFT, 18f, ctx);
        cardBg.setStroke(CockpitTheme.dp(ctx, 1f), 0x20D9D1C7);
        tile.setBackground(cardBg);
        int p = CockpitTheme.dp(ctx, 20f);
        tile.setPadding(p, p, p, p);
        tile.setOnClickListener(onClick);

        TextView tvGlyph = CockpitTheme.label(ctx, glyph, 44f, accent, CockpitTheme.FONT_DISPLAY_LIGHT);
        tvGlyph.setGravity(Gravity.CENTER);
        tile.addView(tvGlyph);

        TextView tvTitle = CockpitTheme.microLabel(ctx, title, CockpitTheme.INK_PRIMARY);
        tvTitle.setTextSize(13f);
        tvTitle.setLetterSpacing(0.18f);
        tvTitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = CockpitTheme.dp(ctx, 22f);
        tile.addView(tvTitle, tlp);

        TextView tvMeta = CockpitTheme.label(ctx, meta, 11.5f, CockpitTheme.INK_SECONDARY, CockpitTheme.FONT_LIGHT);
        tvMeta.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = CockpitTheme.dp(ctx, 6f);
        tile.addView(tvMeta, mlp);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        lp.leftMargin = CockpitTheme.dp(ctx, 10f);
        lp.rightMargin = CockpitTheme.dp(ctx, 10f);
        parent.addView(tile, lp);
    }

    private static void addSubHeader(Context ctx, LinearLayout root, String title,
                                     String rightLabel, View.OnClickListener rightClick,
                                     final Runnable back) {
        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);

        TextView btnBack = CockpitTheme.touchAction(ctx, "‹ Games", 12.5f, CockpitTheme.INK_SECONDARY, true);
        btnBack.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { back.run(); }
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

    // ─── 1. TIC-TAC-TOE (2-PLAYER & VS CAR AI) ───────────────────────────────
    private static void showTicTacToe(final Context ctx, final LinearLayout root,
                                      final SpeedProvider speedProvider, final Runnable back,
                                      final Runnable[] cleanup) {
        final boolean[] twoPlayer = {true};
        final int[] score = {0, 0, 0}; // X, O, draw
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
                                twoPlayer[0] = !twoPlayer[0];
                                score[0] = 0; score[1] = 0; score[2] = 0;
                                render[0].run();
                            }
                        }, back);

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
                        android.graphics.drawable.GradientDrawable cellBg =
                                CockpitTheme.borderlessSurface(CockpitTheme.SURFACE_SOFT, 14f, ctx);
                        cellBg.setStroke(CockpitTheme.dp(ctx, 1f), 0x22D9D1C7);
                        cell.setBackground(cellBg);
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
                                    status.setText(turn[0] == 'X'
                                            ? (twoPlayer[0] ? "Player 1 (X) wins!" : "You win!")
                                            : (twoPlayer[0] ? "Player 2 (O) wins!" : "Car wins!"));
                                    status.setTextColor(turn[0] == 'X' ? CockpitTheme.ACCENT_BRONZE : CockpitTheme.ACCENT_SAGE);
                                } else if (isFull(board)) {
                                    over[0] = true;
                                    score[2]++;
                                    status.setText("Draw");
                                } else if (!twoPlayer[0]) {
                                    int ai = pickAiMove(board, rng);
                                    if (ai >= 0) board[ai] = 'O';
                                    if (hasWon(board, 'O')) {
                                        over[0] = true;
                                        score[1]++;
                                        status.setText("Car wins!");
                                        status.setTextColor(CockpitTheme.ACCENT_SAGE);
                                    } else if (isFull(board)) {
                                        over[0] = true;
                                        score[2]++;
                                        status.setText("Draw");
                                    } else {
                                        status.setText("Your turn (X)");
                                    }
                                } else {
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
                    @Override public void onClick(View v) { render[0].run(); }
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

    // ─── 2. REACTION DUEL (1P BEST MS & 2P SPLIT-SCREEN RACE) ───────────────
    private static void showReaction(final Context ctx, final LinearLayout root,
                                     final SpeedProvider speedProvider, final Runnable back,
                                     final Runnable[] cleanup) {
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
                final int[] state = {0}; // 0 idle, 1 waiting, 2 go
                final long[] goAt = {0L};
                final int[] bestMs = {sp.getInt(KEY_REACT_BEST, Integer.MAX_VALUE)};

                addSubHeader(ctx, root,
                        twoPlayer[0]
                                ? ("REACTION DUEL   •   P1 " + pScore[0] + "  :  " + pScore[1] + " P2")
                                : ("REACTION TIMER   •   BEST " + (bestMs[0] < Integer.MAX_VALUE ? (bestMs[0] + " MS") : "--")),
                        twoPlayer[0] ? "Switch: 1-Player" : "Switch: 2-Player",
                        new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                twoPlayer[0] = !twoPlayer[0];
                                pScore[0] = 0; pScore[1] = 0;
                                render[0].run();
                            }
                        }, back);

                LinearLayout area = new LinearLayout(ctx);
                area.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
                alp.topMargin = CockpitTheme.dp(ctx, 20f);

                final TextView padL = CockpitTheme.label(ctx,
                        twoPlayer[0] ? "PLAYER 1\nTap to start" : "Tap anywhere to start",
                        24f, CockpitTheme.INK_PRIMARY, CockpitTheme.FONT_DISPLAY_LIGHT);
                padL.setGravity(Gravity.CENTER);
                padL.setBackground(outlinedCard(ctx, CockpitTheme.SURFACE_SOFT));

                final TextView padR = CockpitTheme.label(ctx, "PLAYER 2\nTap to start",
                        24f, CockpitTheme.INK_PRIMARY, CockpitTheme.FONT_DISPLAY_LIGHT);
                padR.setGravity(Gravity.CENTER);
                padR.setBackground(outlinedCard(ctx, CockpitTheme.SURFACE_SOFT));

                final Runnable goTask = new Runnable() {
                    @Override public void run() {
                        state[0] = 2;
                        goAt[0] = System.currentTimeMillis();
                        padL.setText(twoPlayer[0] ? "TAP!" : "TAP NOW!");
                        padL.setBackground(CockpitTheme.borderlessSurface(0xFF3E6E4B, 18f, ctx));
                        if (twoPlayer[0]) {
                            padR.setText("TAP!");
                            padR.setBackground(CockpitTheme.borderlessSurface(0xFF3E6E4B, 18f, ctx));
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
                            padL.setText(twoPlayer[0] ? "PLAYER 1\nWait for green..." : "Wait for green...");
                            padL.setBackground(CockpitTheme.borderlessSurface(0xFF5A241E, 18f, ctx));
                            if (twoPlayer[0]) {
                                padR.setText("PLAYER 2\nWait for green...");
                                padR.setBackground(CockpitTheme.borderlessSurface(0xFF5A241E, 18f, ctx));
                            }
                            h.postDelayed(goTask, 1300L + rng.nextInt(2600));
                        } else if (state[0] == 1) {
                            h.removeCallbacksAndMessages(null);
                            state[0] = 0;
                            if (twoPlayer[0]) {
                                if (isP1) pScore[1]++; else pScore[0]++;
                                padL.setText(isP1 ? "Too early!\nP2 gets point" : "P1 wins point!\nTap to race");
                                padR.setText(!isP1 ? "Too early!\nP1 gets point" : "P2 wins point!\nTap to race");
                            } else {
                                padL.setText("Too early — tap to retry");
                            }
                            padL.setBackground(CockpitTheme.borderlessSurface(CockpitTheme.SURFACE_SOFT, 18f, ctx));
                            padR.setBackground(CockpitTheme.borderlessSurface(CockpitTheme.SURFACE_SOFT, 18f, ctx));
                        } else {
                            int ms = (int) (System.currentTimeMillis() - goAt[0]);
                            state[0] = 0;
                            if (twoPlayer[0]) {
                                if (isP1) pScore[0]++; else pScore[1]++;
                                padL.setText(isP1 ? ("P1 WINS!\n" + ms + " ms") : "Tap to race");
                                padR.setText(!isP1 ? ("P2 WINS!\n" + ms + " ms") : "Tap to race");
                                padL.setBackground(CockpitTheme.borderlessSurface(
                                        isP1 ? 0xFF3E6E4B : CockpitTheme.SURFACE_SOFT, 18f, ctx));
                                padR.setBackground(CockpitTheme.borderlessSurface(
                                        !isP1 ? 0xFF3E6E4B : CockpitTheme.SURFACE_SOFT, 18f, ctx));
                            } else {
                                if (ms < bestMs[0]) {
                                    bestMs[0] = ms;
                                    sp.edit().putInt(KEY_REACT_BEST, ms).apply();
                                }
                                padL.setText(ms + " ms\nBest: " + bestMs[0] + " ms\nTap to retry");
                                padL.setBackground(CockpitTheme.borderlessSurface(CockpitTheme.SURFACE_SOFT, 18f, ctx));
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

    // ─── 3. FLAPPY GLIDER (PURE-CANVAS 60FPS, MATTE LUXURY) ──────────────────
    private static void showFlappy(final Context ctx, final LinearLayout root,
                                   final SpeedProvider speedProvider, final Runnable back,
                                   final Runnable[] cleanup) {
        root.removeAllViews();
        final FlappyCanvasView game = new FlappyCanvasView(ctx, speedProvider);
        addSubHeader(ctx, root, "FLAPPY GLIDER   •   TAP TO FLY", "Reset Best",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { game.resetBest(); }
                }, back);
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
        private final SharedPreferences sp;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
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

        FlappyCanvasView(Context c, SpeedProvider spdr) {
            super(c);
            this.speedProvider = spdr;
            this.sp = c.getSharedPreferences(PREF_GAMES, Context.MODE_PRIVATE);
            this.best = sp.getInt(KEY_FLAPPY_BEST, 0);
            t.setFontFeatureSettings("tnum");
            setBackground(CockpitTheme.borderlessSurface(0xFF0A0908, 16f, c));
        }

        void resetBest() {
            best = 0;
            sp.edit().putInt(KEY_FLAPPY_BEST, 0).apply();
            invalidate();
        }

        void stop() {
            alive = false;
            playing = false;
        }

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
                postInvalidateOnAnimation();
            } else {
                velY = -0.62f;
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
                            if (score > best) {
                                best = score;
                                sp.edit().putInt(KEY_FLAPPY_BEST, best).apply();
                            }
                        }
                        // Collision check
                        if (birdX * w + birdR * 0.85f > pipeX[i] * w
                                && birdX * w - birdR * 0.85f < (pipeX[i] + pipeW) * w) {
                            float topEnd = (pipeGapY[i] - gapH * 0.5f) * h;
                            float botStart = (pipeGapY[i] + gapH * 0.5f) * h;
                            if (birdY * h - birdR * 0.85f < topEnd || birdY * h + birdR * 0.85f > botStart) {
                                playing = false;
                                gameOver = true;
                            }
                        }
                    }
                    if (birdY < 0.03f || birdY > 0.97f) {
                        playing = false;
                        gameOver = true;
                    }
                }
            }

            // Subtle matte horizon & hairline floor/ceiling
            p.setColor(0x18D9D1C7);
            c.drawRect(0, h * 0.5f, w, h * 0.5f + 1f, p);

            // Minimalist matte pillars with architectural hairline caps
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

            // Sleek tilted bronze delta glider + soft velocity trail
            float gx = birdX * w;
            float gy = birdY * h;
            float angleDeg = Math.max(-28f, Math.min(48f, velY * 52f));
            p.setColor(0x339E7456);
            c.drawCircle(gx - birdR * 1.45f, gy - velY * 14f, birdR * 0.36f, p);
            c.drawCircle(gx - birdR * 2.55f, gy - velY * 26f, birdR * 0.22f, p);

            c.save();
            c.rotate(angleDeg, gx, gy);
            android.graphics.Path wing = new android.graphics.Path();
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

            // Clean numeric score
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
                c.drawText(gameOver ? "Tap to fly again" : "Tap to start", w * 0.5f, h * 0.56f, t);
            } else if (alive) {
                postInvalidateOnAnimation();
            }
        }
    }

    private static android.graphics.drawable.GradientDrawable outlinedCard(Context ctx, int fill) {
        android.graphics.drawable.GradientDrawable d = CockpitTheme.borderlessSurface(fill, 18f, ctx);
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
