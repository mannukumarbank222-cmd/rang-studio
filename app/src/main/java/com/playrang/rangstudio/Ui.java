package com.playrang.rangstudio;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Small helpers for building native views in code. */
final class Ui {
    static final int SAFFRON = Color.parseColor("#F26A1B");
    static final int SAFFRON_LIGHT = Color.parseColor("#FF9933");
    static int SAFFRON_DARK = Color.parseColor("#E2551A");
    // v5.0: clean assistant-style palette with a dark theme (Settings › थीम: अपने-आप / हल्की / गहरी)
    static int BG = Color.parseColor("#F7F8FA");
    static int SURFACE = Color.WHITE;
    static int TEXT = Color.parseColor("#1F1F1F");
    static int MUTED = Color.parseColor("#5F6368");
    static int BOT_BUBBLE = Color.parseColor("#EEF1F5");
    static int CHIP_BG = Color.WHITE;
    static int CHIP_STROKE = Color.parseColor("#DADCE0");
    static int INPUT_BG = Color.parseColor("#EEF1F5");
    static boolean dark;

    /** Picks the light or dark palette (call first thing in every Activity.onCreate). */
    static void init(Context c) {
        String pref = c.getSharedPreferences("mitra", Context.MODE_PRIVATE).getString("theme", "auto");
        boolean sysDark = (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        dark = "dark".equals(pref) || ("auto".equals(pref) && sysDark);
        if (dark) {
            BG = Color.parseColor("#131314"); SURFACE = Color.parseColor("#1E1F20"); TEXT = Color.parseColor("#E8EAED");
            MUTED = Color.parseColor("#9AA0A6"); BOT_BUBBLE = Color.parseColor("#2A2B2E"); CHIP_BG = Color.parseColor("#1E1F20");
            CHIP_STROKE = Color.parseColor("#3C4043"); INPUT_BG = Color.parseColor("#2A2B2E"); SAFFRON_DARK = Color.parseColor("#FF9F5A");
        } else {
            BG = Color.parseColor("#F7F8FA"); SURFACE = Color.WHITE; TEXT = Color.parseColor("#1F1F1F");
            MUTED = Color.parseColor("#5F6368"); BOT_BUBBLE = Color.parseColor("#EEF1F5"); CHIP_BG = Color.WHITE;
            CHIP_STROKE = Color.parseColor("#DADCE0"); INPUT_BG = Color.parseColor("#EEF1F5"); SAFFRON_DARK = Color.parseColor("#E2551A");
        }
    }

    /** Window/status/navigation bar colours for the current palette. */
    static void window(android.app.Activity a) {
        try {
            android.view.Window w = a.getWindow();
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(BG));
            w.setStatusBarColor(BG);
            w.setNavigationBarColor(BG);
            int f = w.getDecorView().getSystemUiVisibility();
            if (!dark) f |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR; else f &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                if (!dark) f |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR; else f &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
            w.getDecorView().setSystemUiVisibility(f);
        } catch (Exception ignored) { }
    }

    /** Outlined suggestion chip background. */
    static Drawable chip(Context c) {
        return ripple(stroke(CHIP_BG, CHIP_STROKE, dp(c, 1), dp(c, 20)), 0x33F26A1B);
    }

    private Ui() {}

    static int dp(Context c, float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }

    static GradientDrawable round(int color, float radiusPx) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusPx);
        return g;
    }

    static GradientDrawable bubble(int color, float r, boolean mine) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        // top-left, top-right, bottom-right, bottom-left
        float small = r / 4f;
        if (mine) g.setCornerRadii(new float[]{r, r, r, r, small, small, r, r});
        else g.setCornerRadii(new float[]{r, r, r, r, r, r, small, small});
        return g;
    }

    static GradientDrawable gradient(int a, int b) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{a, b});
        return g;
    }

    static GradientDrawable stroke(int fill, int strokeColor, int strokePx, float r) {
        GradientDrawable g = round(fill, r);
        g.setStroke(strokePx, strokeColor);
        return g;
    }

    /** Minimum touch target (Material / Android accessibility guideline). */
    static final int TOUCH_DP = 48;

    /** Content never stretches wider than this on tablets / landscape, so lines stay readable. */
    static final int MAX_CONTENT_DP = 640;

    /** Gives a view at least a 48dp x 48dp touch area. */
    static <T extends View> T touch(T v) {
        int m = dp(v.getContext(), TOUCH_DP);
        v.setMinimumHeight(m);
        v.setMinimumWidth(m);
        if (v instanceof TextView) {
            ((TextView) v).setMinHeight(m);
            ((TextView) v).setMinWidth(m);
        }
        v.setClickable(true);
        v.setFocusable(true);
        return v;
    }

    /** Wraps a background in a ripple so taps give visual feedback. */
    static Drawable ripple(Drawable content, int rippleColor) {
        Drawable mask = content != null ? content : new GradientDrawable();
        if (content == null) ((GradientDrawable) mask).setColor(Color.WHITE);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
    }

    /** Single line with "…" so a long title never pushes buttons off a small screen. */
    static void oneLine(TextView t) {
        t.setSingleLine(true);
        t.setMaxLines(1);
        t.setEllipsize(TextUtils.TruncateAt.END);
    }

    /** Max width for a chat bubble: ~80% of the window, capped on tablets / landscape. */
    static int bubbleMaxWidth(Context c) {
        int w = c.getResources().getDisplayMetrics().widthPixels;
        return Math.min((int) (w * 0.80f), dp(c, 520));
    }

    /** Short screen: landscape phone, split-screen, or a small phone with a big font. */
    static boolean shortScreen(Context c) {
        Configuration cf = c.getResources().getConfiguration();
        return cf.screenHeightDp > 0 && cf.screenHeightDp / Math.max(1f, cf.fontScale) < 480;
    }

    /** A vertical LinearLayout that never grows wider than {@link #MAX_CONTENT_DP} (centred by its parent). */
    static class MaxWidthColumn extends LinearLayout {
        private final int maxW;

        MaxWidthColumn(Context c) { this(c, MAX_CONTENT_DP); }

        MaxWidthColumn(Context c, int maxDp) {
            super(c);
            setOrientation(VERTICAL);
            maxW = dp(c, maxDp);
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int w = MeasureSpec.getSize(widthSpec);
            if (MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED && w > maxW) {
                widthSpec = MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.getMode(widthSpec));
            }
            super.onMeasure(widthSpec, heightSpec);
        }
    }
}
