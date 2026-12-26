package com.drivecockpit.ui;

import android.app.Dialog;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Random;

/**
 * Lightweight, matte-luxury offline Games hub designed for family road trips
 * and waiting while parked. Zero neon arcade clutter, zero external libraries.
 *
 * Safety rule: Touch games auto-lock when vehicle speed >= 3 km/h; voice/speaker
 * games remain usable for passengers during road trips.
 */
public final class CockpitGamesDialog {
    public interface Speaker {
        void speak(String text);
    }

    public interface SpeedProvider {
        float getSpeedKmh();
    }

    private static final String[][] QUIZ = {
            {"What is the highest peak in the world?", "Mount Everest", "K2", "Kanchenjunga", "Annapurna", "0"},
            {"What is the capital of Nepal?", "Pokhara", "Kathmandu", "Biratnagar", "Lalitpur", "1"},
            {"Which planet is known as the Red Planet?", "Venus", "Jupiter", "Mars", "Saturn", "2"},
            {"Which gas do engines need for combustion?", "Nitrogen", "Oxygen", "Carbon Dioxide", "Argon", "1"},
            {"How many wheels does a standard car have?", "Three", "Four", "Five", "Six", "1"},
            {"Which city is called the City of Lakes in Nepal?", "Pokhara", "Butwal", "Dharan", "Janakpur", "0"},
            {"What does ABS stand for in cars?", "Auto Brake Sensor", "Anti-lock Braking System", "Axle Balance System", "Air Booster System", "1"},
            {"Which ocean is the largest on Earth?", "Atlantic", "Indian", "Arctic", "Pacific", "3"},
            {"What is the birthplace of Lord Buddha?", "Lumbini", "Mustang", "Ilam", "Gorkha", "0"},
            {"What color means caution on traffic lights?", "Blue", "Amber", "Purple", "White", "1"},
            {"Which animal is the national animal of Nepal?", "Tiger", "Snow Leopard", "Cow", "Rhino", "2"},
            {"Which country is Ford originally from?", "Germany", "Japan", "USA", "UK", "2"},
            {"How many degrees are in a right angle?", "45", "60", "90", "180", "2"},
            {"Which highway connects Kathmandu and Pokhara?", "Prithvi Highway", "Mahendra Highway", "BP Highway", "Siddhartha Highway", "0"},
            {"What does RPM measure in a car?", "Fuel Level", "Engine Revolutions", "Tire Pressure", "Battery Voltage", "1"},
            {"Which continent is the Sahara Desert in?", "Asia", "South America", "Africa", "Australia", "2"},
            {"How many minutes are in two hours?", "90", "100", "120", "150", "2"},
            {"Which Nepali district is famous for tea?", "Ilam", "Chitwan", "Dang", "Kailali", "0"},
            {"What instrument measures vehicle speed?", "Altimeter", "Speedometer", "Barometer", "Thermometer", "1"},
            {"Which element has chemical symbol O?", "Gold", "Osmium", "Oxygen", "Ozone", "2"}
    };

    private static final String[] ANTAKSHARI_LETTERS = {
            "KA (क)", "MA (म)", "SA (स)", "PA (प)", "RA (र)", "NA (न)",
            "TA (त)", "BA (ब)", "GA (ग)", "DA (द)", "HA (ह)", "LA (ल)", "CH (च)", "JA (ज)"
    };
    private static final String[] ANTAKSHARI_THEMES = {
            "Road Trip / Journey", "Rain & Mountains", "Classic 90s Hit",
            "Love & Friendship", "Morning Energy", "Happy / Dance", "Your Parent's Favorite"
    };

    private CockpitGamesDialog() {}

    public static void show(final Context ctx, final Speaker speaker, final SpeedProvider speedProvider) {
        final Dialog dlg = new Dialog(ctx);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (dlg.getWindow() != null) dlg.getWindow().setBackgroundDrawableResource(android.R.color.transparent);

        final LinearLayout root = CockpitTheme.makePanel(ctx, LinearLayout.VERTICAL);
        root.setBackground(CockpitTheme.borderlessSurface(CockpitTheme.SURFACE_SOFT, 16f, ctx));
        int p = CockpitTheme.dp(ctx, 20f);
        root.setPadding(p, p, p, p);
        root.setMinimumWidth(CockpitTheme.dp(ctx, 500f));

        final Runnable[] showMenu = new Runnable[1];
        showMenu[0] = new Runnable() {
            @Override
            public void run() {
                root.removeAllViews();
                boolean moving = speedProvider != null && speedProvider.getSpeedKmh() >= 3.0f;

                root.addView(CockpitTheme.microLabel(ctx, "FAMILY & PARKED GAMES", CockpitTheme.INK_SECONDARY));
                TextView sub = CockpitTheme.label(ctx,
                        moving ? "Moving detected — touch games locked for safety. Passenger voice games open."
                                : "Calm offline games for kids & adults. Zero internet needed.",
                        11.5f, moving ? CockpitTheme.ACCENT_AMBER : CockpitTheme.INK_SECONDARY, CockpitTheme.FONT_LIGHT);
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                slp.topMargin = CockpitTheme.dp(ctx, 6f);
                slp.bottomMargin = CockpitTheme.dp(ctx, 10f);
                root.addView(sub, slp);

                addMenuRow(ctx, root, "Family Quiz", "Voice + Touch  •  Nepal & World Trivia",
                        CockpitTheme.ACCENT_BRONZE, new View.OnClickListener() {
                            @Override public void onClick(View v) { showQuiz(ctx, root, speaker, showMenu[0]); }
                        });
                addMenuRow(ctx, root, "Antakshari & Word Chain", "Voice Prompt  •  Letters & Themes",
                        CockpitTheme.ACCENT_SAGE, new View.OnClickListener() {
                            @Override public void onClick(View v) { showAntakshari(ctx, root, speaker, showMenu[0]); }
                        });
                addMenuRow(ctx, root, "Kids Math Sprint", "Voice + Touch  •  Mental Math Streaks",
                        CockpitTheme.ACCENT_BRONZE, new View.OnClickListener() {
                            @Override public void onClick(View v) { showMath(ctx, root, speaker, showMenu[0]); }
                        });
                addMenuRow(ctx, root, "Tic-Tac-Toe", moving ? "Locked while moving" : "Touch  •  Parked Only",
                        moving ? CockpitTheme.INK_FAINT : CockpitTheme.INK_PRIMARY, new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                if (speedProvider != null && speedProvider.getSpeedKmh() >= 3.0f) return;
                                showTicTacToe(ctx, root, speedProvider, showMenu[0]);
                            }
                        });
                addMenuRow(ctx, root, "Reaction Timer", moving ? "Locked while moving" : "Touch  •  Parked Only",
                        moving ? CockpitTheme.INK_FAINT : CockpitTheme.INK_PRIMARY, new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                if (speedProvider != null && speedProvider.getSpeedKmh() >= 3.0f) return;
                                showReaction(ctx, root, speedProvider, showMenu[0]);
                            }
                        });

                TextView close = CockpitTheme.touchAction(ctx, "Close", 12f, CockpitTheme.INK_SECONDARY, true);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                clp.topMargin = CockpitTheme.dp(ctx, 12f);
                close.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { dlg.dismiss(); }
                });
                root.addView(close, clp);
            }
        };

        showMenu[0].run();
        ScrollView sv = new ScrollView(ctx);
        sv.addView(root);
        dlg.setContentView(sv);
        dlg.show();
    }

    private static void addMenuRow(Context ctx, LinearLayout parent, String title, String meta,
                                   int accent, View.OnClickListener onClick) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(CockpitTheme.borderlessSurface(CockpitTheme.SURFACE_RAISED, 10f, ctx));
        row.setPadding(CockpitTheme.dp(ctx, 14f), CockpitTheme.dp(ctx, 11f),
                CockpitTheme.dp(ctx, 14f), CockpitTheme.dp(ctx, 11f));
        row.setOnClickListener(onClick);

        TextView tvTitle = CockpitTheme.label(ctx, title, 13.5f, accent, CockpitTheme.FONT_MEDIUM);
        row.addView(tvTitle, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView tvMeta = CockpitTheme.label(ctx, meta, 11f, CockpitTheme.INK_SECONDARY, CockpitTheme.FONT_LIGHT);
        row.addView(tvMeta);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = CockpitTheme.dp(ctx, 7f);
        parent.addView(row, lp);
    }

    private static void addHeader(Context ctx, LinearLayout root, String title, final Runnable back) {
        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        TextView btnBack = CockpitTheme.touchAction(ctx, "‹ Back", 11.5f, CockpitTheme.INK_SECONDARY, false);
        btnBack.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { back.run(); }
        });
        hdr.addView(btnBack);
        TextView tv = CockpitTheme.microLabel(ctx, title, CockpitTheme.INK_PRIMARY);
        tv.setGravity(Gravity.CENTER);
        hdr.addView(tv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(hdr);
    }

    private static void showQuiz(final Context ctx, final LinearLayout root,
                                 final Speaker speaker, final Runnable back) {
        final Random rng = new Random();
        final int[] score = {0, 0}; // correct, total
        final int[] curIdx = {rng.nextInt(QUIZ.length)};

        final Runnable[] render = new Runnable[1];
        render[0] = new Runnable() {
            @Override
            public void run() {
                root.removeAllViews();
                addHeader(ctx, root, "FAMILY QUIZ   •   " + score[0] + "/" + score[1], back);
                final String[] q = QUIZ[curIdx[0]];
                final int correct = Integer.parseInt(q[5]);

                TextView tvQ = CockpitTheme.label(ctx, q[0], 15f, CockpitTheme.INK_PRIMARY, CockpitTheme.FONT_LIGHT);
                LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                qlp.topMargin = CockpitTheme.dp(ctx, 14f);
                qlp.bottomMargin = CockpitTheme.dp(ctx, 12f);
                root.addView(tvQ, qlp);

                if (speaker != null) speaker.speak(q[0]);

                final TextView tvStatus = CockpitTheme.label(ctx, "Tap an answer or shout it out",
                        11.5f, CockpitTheme.INK_SECONDARY, CockpitTheme.FONT_LIGHT);
                final boolean[] answered = {false};

                for (int i = 0; i < 4; i++) {
                    final int idx = i;
                    final TextView opt = CockpitTheme.touchAction(ctx, q[i + 1], 13f, CockpitTheme.INK_PRIMARY, true);
                    LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, CockpitTheme.dp(ctx, 44f));
                    olp.topMargin = CockpitTheme.dp(ctx, 7f);
                    opt.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            if (answered[0]) return;
                            answered[0] = true;
                            score[1]++;
                            if (idx == correct) {
                                score[0]++;
                                opt.setTextColor(CockpitTheme.ACCENT_SAGE);
                                tvStatus.setText("Correct!");
                                tvStatus.setTextColor(CockpitTheme.ACCENT_SAGE);
                                if (speaker != null) speaker.speak("Correct!");
                            } else {
                                opt.setTextColor(0xFFC9443F);
                                tvStatus.setText("Answer: " + q[correct + 1]);
                                tvStatus.setTextColor(CockpitTheme.ACCENT_AMBER);
                                if (speaker != null) speaker.speak("Not quite. It is " + q[correct + 1]);
                            }
                        }
                    });
                    root.addView(opt, olp);
                }

                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                slp.topMargin = CockpitTheme.dp(ctx, 10f);
                root.addView(tvStatus, slp);

                TextView next = CockpitTheme.touchAction(ctx, "Next Question", 12.5f, CockpitTheme.ACCENT_BRONZE, true);
                LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, CockpitTheme.dp(ctx, 42f));
                nlp.topMargin = CockpitTheme.dp(ctx, 10f);
                next.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        curIdx[0] = (curIdx[0] + 1 + rng.nextInt(QUIZ.length - 1)) % QUIZ.length;
                        render[0].run();
                    }
                });
                root.addView(next, nlp);
            }
        };
        render[0].run();
    }

    private static void showAntakshari(final Context ctx, final LinearLayout root,
                                       final Speaker speaker, final Runnable back) {
        final Random rng = new Random();
        root.removeAllViews();
        addHeader(ctx, root, "ANTAKSHARI & WORD CHAIN", back);

        final TextView tvBig = CockpitTheme.label(ctx, "—", 38f, CockpitTheme.ACCENT_BRONZE, CockpitTheme.FONT_DISPLAY_LIGHT);
        tvBig.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        blp.topMargin = CockpitTheme.dp(ctx, 20f);
        root.addView(tvBig, blp);

        final TextView tvTheme = CockpitTheme.label(ctx, "Tap below for your starting letter & theme",
                13f, CockpitTheme.INK_SECONDARY, CockpitTheme.FONT_LIGHT);
        tvTheme.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = CockpitTheme.dp(ctx, 8f);
        tlp.bottomMargin = CockpitTheme.dp(ctx, 22f);
        root.addView(tvTheme, tlp);

        TextView spin = CockpitTheme.touchAction(ctx, "Pick Letter & Speak", 13.5f, CockpitTheme.ACCENT_SAGE, true);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, CockpitTheme.dp(ctx, 48f));
        spin.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String letter = ANTAKSHARI_LETTERS[rng.nextInt(ANTAKSHARI_LETTERS.length)];
                String theme = ANTAKSHARI_THEMES[rng.nextInt(ANTAKSHARI_THEMES.length)];
                tvBig.setText(letter);
                tvTheme.setText("Theme: " + theme);
                String spokenLetter = letter.substring(0, letter.indexOf(' '));
                if (speaker != null) speaker.speak("Next letter is " + spokenLetter + ". Theme: " + theme);
            }
        });
        root.addView(spin, slp);
    }

    private static void showMath(final Context ctx, final LinearLayout root,
                                 final Speaker speaker, final Runnable back) {
        final Random rng = new Random();
        final int[] streak = {0};
        final Runnable[] render = new Runnable[1];
        render[0] = new Runnable() {
            @Override
            public void run() {
                root.removeAllViews();
                addHeader(ctx, root, "KIDS MATH SPRINT   •   STREAK " + streak[0], back);
                int a = 2 + rng.nextInt(15);
                int b = 2 + rng.nextInt(12);
                boolean mult = rng.nextInt(3) == 0;
                final int ans = mult ? (a * b) : (a + b);
                String prompt = mult ? (a + " × " + b) : (a + " + " + b);

                TextView tvP = CockpitTheme.label(ctx, prompt + " = ?", 30f, CockpitTheme.INK_PRIMARY, CockpitTheme.FONT_DISPLAY_LIGHT);
                tvP.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                plp.topMargin = CockpitTheme.dp(ctx, 18f);
                plp.bottomMargin = CockpitTheme.dp(ctx, 16f);
                root.addView(tvP, plp);

                if (speaker != null) {
                    speaker.speak(mult ? ("What is " + a + " times " + b + "?") : ("What is " + a + " plus " + b + "?"));
                }

                int correctSlot = rng.nextInt(4);
                LinearLayout grid1 = new LinearLayout(ctx);
                grid1.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout grid2 = new LinearLayout(ctx);
                grid2.setOrientation(LinearLayout.HORIZONTAL);

                for (int i = 0; i < 4; i++) {
                    final boolean right = (i == correctSlot);
                    int val = right ? ans : (ans + (rng.nextBoolean() ? 1 : -1) * (1 + rng.nextInt(6)));
                    if (!right && val == ans) val += 2;
                    TextView btn = CockpitTheme.touchAction(ctx, String.valueOf(val), 18f, CockpitTheme.INK_PRIMARY, true);
                    LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, CockpitTheme.dp(ctx, 56f), 1f);
                    blp.leftMargin = CockpitTheme.dp(ctx, 5f);
                    blp.rightMargin = CockpitTheme.dp(ctx, 5f);
                    blp.topMargin = CockpitTheme.dp(ctx, 8f);
                    btn.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            if (right) {
                                streak[0]++;
                                if (speaker != null) speaker.speak("Awesome!");
                            } else {
                                streak[0] = 0;
                                if (speaker != null) speaker.speak("It was " + ans);
                            }
                            render[0].run();
                        }
                    });
                    if (i < 2) grid1.addView(btn, blp);
                    else grid2.addView(btn, blp);
                }
                root.addView(grid1);
                root.addView(grid2);
            }
        };
        render[0].run();
    }

    private static void showTicTacToe(final Context ctx, final LinearLayout root,
                                      final SpeedProvider speedProvider, final Runnable back) {
        final char[] board = {' ', ' ', ' ', ' ', ' ', ' ', ' ', ' ', ' '};
        final TextView[] cells = new TextView[9];
        final boolean[] over = {false};
        final Random rng = new Random();

        root.removeAllViews();
        addHeader(ctx, root, "TIC-TAC-TOE   •   PARKED", back);

        final TextView status = CockpitTheme.label(ctx, "Your turn (X)", 12.5f,
                CockpitTheme.INK_SECONDARY, CockpitTheme.FONT_LIGHT);
        status.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        stLp.topMargin = CockpitTheme.dp(ctx, 10f);
        stLp.bottomMargin = CockpitTheme.dp(ctx, 10f);
        root.addView(status, stLp);

        LinearLayout grid = new LinearLayout(ctx);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setGravity(Gravity.CENTER);

        final Runnable updateCells = new Runnable() {
            @Override public void run() {
                for (int i = 0; i < 9; i++) {
                    cells[i].setText(board[i] == ' ' ? "" : String.valueOf(board[i]));
                    cells[i].setTextColor(board[i] == 'X' ? CockpitTheme.ACCENT_BRONZE : CockpitTheme.ACCENT_SAGE);
                }
            }
        };

        for (int r = 0; r < 3; r++) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER);
            for (int c = 0; c < 3; c++) {
                final int idx = r * 3 + c;
                TextView cell = CockpitTheme.touchAction(ctx, "", 24f, CockpitTheme.INK_PRIMARY, true);
                int sz = CockpitTheme.dp(ctx, 68f);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(sz, sz);
                clp.setMargins(CockpitTheme.dp(ctx, 4f), CockpitTheme.dp(ctx, 4f),
                        CockpitTheme.dp(ctx, 4f), CockpitTheme.dp(ctx, 4f));
                cell.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (over[0] || board[idx] != ' ') return;
                        if (speedProvider != null && speedProvider.getSpeedKmh() >= 3.0f) {
                            status.setText("Locked while moving");
                            return;
                        }
                        board[idx] = 'X';
                        if (hasWon(board, 'X')) {
                            over[0] = true;
                            status.setText("You win!");
                        } else if (isFull(board)) {
                            over[0] = true;
                            status.setText("Draw");
                        } else {
                            int ai = pickAiMove(board, rng);
                            if (ai >= 0) board[ai] = 'O';
                            if (hasWon(board, 'O')) {
                                over[0] = true;
                                status.setText("Car wins!");
                            } else if (isFull(board)) {
                                over[0] = true;
                                status.setText("Draw");
                            }
                        }
                        updateCells.run();
                    }
                });
                cells[idx] = cell;
                row.addView(cell, clp);
            }
            grid.addView(row);
        }
        root.addView(grid);

        TextView reset = CockpitTheme.touchAction(ctx, "New Game", 12f, CockpitTheme.ACCENT_BRONZE, true);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, CockpitTheme.dp(ctx, 42f));
        rlp.topMargin = CockpitTheme.dp(ctx, 12f);
        reset.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showTicTacToe(ctx, root, speedProvider, back); }
        });
        root.addView(reset, rlp);
    }

    private static void showReaction(final Context ctx, final LinearLayout root,
                                     final SpeedProvider speedProvider, final Runnable back) {
        final Handler h = new Handler(Looper.getMainLooper());
        final Random rng = new Random();
        final int[] state = {0}; // 0 idle, 1 waiting, 2 go
        final long[] goAt = {0L};
        final int[] bestMs = {Integer.MAX_VALUE};

        root.removeAllViews();
        addHeader(ctx, root, "REACTION TIMER   •   PARKED", back);

        final TextView pad = CockpitTheme.label(ctx, "Tap to start", 20f,
                CockpitTheme.INK_PRIMARY, CockpitTheme.FONT_DISPLAY_LIGHT);
        pad.setGravity(Gravity.CENTER);
        pad.setBackground(CockpitTheme.borderlessSurface(CockpitTheme.SURFACE_RAISED, 14f, ctx));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, CockpitTheme.dp(ctx, 180f));
        plp.topMargin = CockpitTheme.dp(ctx, 16f);
        root.addView(pad, plp);

        final TextView bestTv = CockpitTheme.label(ctx, "Best: -- ms", 12f,
                CockpitTheme.INK_SECONDARY, CockpitTheme.FONT_LIGHT);
        bestTv.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        blp.topMargin = CockpitTheme.dp(ctx, 12f);
        root.addView(bestTv, blp);

        final Runnable goRunnable = new Runnable() {
            @Override public void run() {
                state[0] = 2;
                goAt[0] = System.currentTimeMillis();
                pad.setText("TAP NOW!");
                pad.setBackground(CockpitTheme.borderlessSurface(0xFF3E6E4B, 14f, ctx));
            }
        };

        pad.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (speedProvider != null && speedProvider.getSpeedKmh() >= 3.0f) {
                    h.removeCallbacks(goRunnable);
                    state[0] = 0;
                    pad.setText("Locked while moving");
                    return;
                }
                if (state[0] == 0) {
                    state[0] = 1;
                    pad.setText("Wait for green...");
                    pad.setBackground(CockpitTheme.borderlessSurface(0xFF5A241E, 14f, ctx));
                    h.postDelayed(goRunnable, 1400L + rng.nextInt(2400));
                } else if (state[0] == 1) {
                    h.removeCallbacks(goRunnable);
                    state[0] = 0;
                    pad.setText("Too early — tap to retry");
                    pad.setBackground(CockpitTheme.borderlessSurface(CockpitTheme.SURFACE_RAISED, 14f, ctx));
                } else {
                    int ms = (int) (System.currentTimeMillis() - goAt[0]);
                    state[0] = 0;
                    if (ms < bestMs[0]) bestMs[0] = ms;
                    pad.setText(ms + " ms\nTap to play again");
                    pad.setBackground(CockpitTheme.borderlessSurface(CockpitTheme.SURFACE_RAISED, 14f, ctx));
                    bestTv.setText("Best: " + bestMs[0] + " ms");
                }
            }
        });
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
            if (b[i] == ' ') {
                b[i] = 'O';
                boolean win = hasWon(b, 'O');
                b[i] = ' ';
                if (win) return i;
            }
        }
        for (int i = 0; i < 9; i++) {
            if (b[i] == ' ') {
                b[i] = 'X';
                boolean block = hasWon(b, 'X');
                b[i] = ' ';
                if (block) return i;
            }
        }
        if (b[4] == ' ') return 4;
        int start = rng.nextInt(9);
        for (int k = 0; k < 9; k++) {
            int i = (start + k) % 9;
            if (b[i] == ' ') return i;
        }
        return -1;
    }
}
