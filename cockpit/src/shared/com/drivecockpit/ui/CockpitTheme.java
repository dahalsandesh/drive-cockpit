package com.drivecockpit.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Low-glare automotive dark aesthetic (Porsche/Range-Rover inspired) with bundled
 * Inter geometric typography for comfortable eye-level night driving.
 */
public final class CockpitTheme {
    public static final int BG_OBSIDIAN = 0xFF070606;
    public static final int SURFACE_SOFT = 0xFF0F0D0C;
    public static final int SURFACE_RAISED = 0xFF171311;
    public static final int HAIRLINE = 0x1AD6CBC1;

    public static final int INK_PRIMARY = 0xFFC8BEB5;
    public static final int INK_SECONDARY = 0xFF726A63;
    public static final int INK_FAINT = 0xFF4B4540;

    public static int ACCENT_BRONZE = 0xFF9E7456;
    public static final int ACCENT_SAGE = 0xFF789E82;
    public static final int ACCENT_AMBER = 0xFFB08452;

    public static void applyAccentColor(int color) {
        ACCENT_BRONZE = color;
    }

    public static Typeface FONT_DISPLAY_LIGHT = Typeface.create("sans-serif-thin", Typeface.NORMAL);
    public static Typeface FONT_LIGHT = Typeface.create("sans-serif-light", Typeface.NORMAL);
    public static Typeface FONT_REGULAR = Typeface.create("sans-serif", Typeface.NORMAL);
    public static Typeface FONT_MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    private CockpitTheme() {}

    public static void initFonts(Context context) {
        try {
            FONT_DISPLAY_LIGHT = Typeface.createFromAsset(context.getAssets(), "fonts/InterDisplay-Light.ttf");
            FONT_LIGHT = Typeface.createFromAsset(context.getAssets(), "fonts/Inter-Light.ttf");
            FONT_REGULAR = Typeface.createFromAsset(context.getAssets(), "fonts/Inter-Regular.ttf");
            FONT_MEDIUM = Typeface.createFromAsset(context.getAssets(), "fonts/Inter-Medium.ttf");
        } catch (Throwable ignored) {}
    }

    public static int dp(Context c, float dp) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, dp, c.getResources().getDisplayMetrics()));
    }

    public static GradientDrawable borderlessSurface(int color, float radiusDp, Context c) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, radiusDp));
        return d;
    }

    public static LinearLayout makePanel(Context c, int orientation) {
        LinearLayout ll = new LinearLayout(c);
        ll.setOrientation(orientation);
        ll.setBackground(borderlessSurface(SURFACE_SOFT, 12f, c));
        int p = dp(c, 12f);
        ll.setPadding(p, dp(c, 10f), p, dp(c, 10f));
        return ll;
    }

    public static TextView label(Context c, String text, float sp, int color, Typeface tf) {
        TextView tv = new TextView(c);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        tv.setTypeface(tf != null ? tf : FONT_REGULAR);
        tv.setIncludeFontPadding(false);
        return tv;
    }

    public static TextView microLabel(Context c, String text, int color) {
        TextView tv = label(c, text, 10f, color, FONT_MEDIUM);
        tv.setLetterSpacing(0.16f);
        return tv;
    }

    public static TextView touchAction(Context c, String text, float sp, int color, boolean softBg) {
        TextView tv = label(c, text, sp, color, FONT_MEDIUM);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        if (softBg) {
            tv.setBackground(borderlessSurface(SURFACE_RAISED, 8f, c));
        }
        int px = dp(c, 10f), py = dp(c, 7f);
        tv.setPadding(px, py, px, py);
        return tv;
    }

    public static View hDivider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(HAIRLINE);
        return v;
    }

    public static View vDivider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(HAIRLINE);
        return v;
    }
}
