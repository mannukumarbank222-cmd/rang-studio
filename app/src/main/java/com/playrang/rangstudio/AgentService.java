package com.playrang.rangstudio;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * v5.0 "मित्र अस्त्र एजेंट" — optional accessibility service (OFF by default; the user turns it on after the disclosure in
 * {@link AgentSetupActivity}). Only acts while the user asked Mitra to do something: reads the current screen's
 * elements, taps / types / scrolls / goes back for the {@link Agent} loop, and shows a small overlay with the current
 * step and a stop button. It does not log or upload screen content except the element list of the current step sent
 * to the AI that plans the next step.
 */
public class AgentService extends AccessibilityService {
    private static volatile AgentService inst;
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile long lastEventAt;
    private volatile String topPkg = "";
    private final List<AccessibilityNodeInfo> refs = new ArrayList<>();

    static boolean running() { return inst != null; }
    static AgentService get() { return inst; }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        inst = this;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        lastEventAt = System.currentTimeMillis();
        if (e != null && e.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && e.getPackageName() != null) {
            topPkg = e.getPackageName().toString();
        }
    }

    @Override public void onInterrupt() { }

    @Override
    public void onDestroy() {
        if (inst == this) inst = null;
        hideOverlay();
        Agent.stopAll(null);
        super.onDestroy();
    }

    @Override
    public boolean onUnbind(android.content.Intent intent) {
        if (inst == this) inst = null; // a late unbind of an old instance must not hide the new one
        return super.onUnbind(intent);
    }

    String topPackage() {
        try {
            AccessibilityNodeInfo r = getRootInActiveWindow();
            if (r != null && r.getPackageName() != null) return r.getPackageName().toString();
        } catch (Exception ignored) { }
        return topPkg;
    }

    /** Waits until the screen stopped changing (no events for quietMs), max maxMs. */
    void settle(long quietMs, long maxMs) {
        long end = System.currentTimeMillis() + maxMs;
        try { Thread.sleep(250); } catch (InterruptedException e) { return; }
        while (System.currentTimeMillis() < end) {
            if (System.currentTimeMillis() - lastEventAt >= quietMs) return;
            try { Thread.sleep(100); } catch (InterruptedException e) { return; }
        }
    }

    // ------------------------------------------------------------------ reading the screen
    /** Current screen as numbered elements; ids index into the node refs kept for the next action. */
    synchronized List<AgentPlan.Node> snapshot() {
        refs.clear();
        List<AgentPlan.Node> out = new ArrayList<>();
        AccessibilityNodeInfo root;
        try { root = getRootInActiveWindow(); } catch (Exception e) { root = null; }
        if (root == null) return out;
        ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
        q.add(root);
        Rect rc = new Rect();
        int guard = 0;
        while (!q.isEmpty() && guard++ < 900 && out.size() < 120) {
            AccessibilityNodeInfo n = q.poll();
            if (n == null) continue;
            for (int i = 0; i < n.getChildCount(); i++) {
                try { AccessibilityNodeInfo c = n.getChild(i); if (c != null) q.add(c); } catch (Exception ignored) { }
            }
            if (!n.isVisibleToUser()) continue;
            String text = n.getText() == null ? "" : n.getText().toString();
            String desc = n.getContentDescription() == null ? "" : n.getContentDescription().toString();
            String vid = n.getViewIdResourceName() == null ? "" : n.getViewIdResourceName();
            String hint = Build.VERSION.SDK_INT >= 26 && n.getHintText() != null ? n.getHintText().toString() : "";
            boolean useful = n.isClickable() || n.isEditable() || n.isScrollable() || n.isCheckable() || !text.trim().isEmpty() || !desc.trim().isEmpty();
            if (!useful) continue;
            AgentPlan.Node x = new AgentPlan.Node();
            x.id = out.size();
            x.cls = n.getClassName() == null ? "" : n.getClassName().toString();
            x.text = text.trim();
            x.desc = desc.trim();
            x.viewId = vid;
            x.hint = hint;
            x.clickable = n.isClickable() || n.isLongClickable();
            x.editable = n.isEditable();
            x.scrollable = n.isScrollable();
            x.checkable = n.isCheckable();
            x.checked = n.isChecked();
            x.password = n.isPassword();
            x.selected = n.isSelected();
            x.enabled = n.isEnabled();
            n.getBoundsInScreen(rc);
            if (rc.width() <= 1 || rc.height() <= 1) continue;
            x.l = rc.left; x.t = rc.top; x.r = rc.right; x.b = rc.bottom;
            // a plain text label inside a clickable row: let the row carry the click
            if (!x.clickable && !x.editable && !x.scrollable && !x.checkable && clickableAncestor(n) != null) x.clickable = true;
            out.add(x);
            refs.add(n);
        }
        // reading order: top to bottom, left to right
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < out.size(); i++) order.add(i);
        final List<AgentPlan.Node> o2 = out;
        java.util.Collections.sort(order, (a, b) -> {
            AgentPlan.Node x = o2.get(a), y = o2.get(b);
            int dy = Math.abs(x.t - y.t) < 12 ? 0 : Integer.compare(x.t, y.t);
            return dy != 0 ? dy : Integer.compare(x.l, y.l);
        });
        List<AgentPlan.Node> sorted = new ArrayList<>();
        List<AccessibilityNodeInfo> sortedRefs = new ArrayList<>();
        for (int idx : order) {
            AgentPlan.Node x = out.get(idx);
            x.id = sorted.size();
            sorted.add(x);
            sortedRefs.add(refs.get(idx));
        }
        refs.clear();
        refs.addAll(sortedRefs);
        return sorted;
    }

    private static AccessibilityNodeInfo clickableAncestor(AccessibilityNodeInfo n) {
        AccessibilityNodeInfo p = n;
        for (int i = 0; i < 6 && p != null; i++) {
            try { p = p.getParent(); } catch (Exception e) { return null; }
            if (p != null && p.isClickable()) return p;
        }
        return null;
    }

    private synchronized AccessibilityNodeInfo ref(int id) {
        return id >= 0 && id < refs.size() ? refs.get(id) : null;
    }

    // ------------------------------------------------------------------ acting
    boolean tap(int id) {
        AccessibilityNodeInfo n = ref(id);
        if (n == null) return false;
        try {
            if (n.isClickable() && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
            AccessibilityNodeInfo p = clickableAncestor(n);
            if (p != null && p.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
            Rect r = new Rect();
            n.getBoundsInScreen(r);
            return gesture(r.centerX(), r.centerY(), r.centerX(), r.centerY(), 60);
        } catch (Exception e) { return false; }
    }

    boolean longPress(int id) {
        AccessibilityNodeInfo n = ref(id);
        if (n == null) return false;
        try {
            if (n.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)) return true;
            Rect r = new Rect();
            n.getBoundsInScreen(r);
            return gesture(r.centerX(), r.centerY(), r.centerX(), r.centerY(), 800);
        } catch (Exception e) { return false; }
    }

    /** Taps at a point given as 0..1000 of the screen. */
    boolean tapXY(int x1000, int y1000) {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int x = Math.max(1, Math.min(dm.widthPixels - 1, dm.widthPixels * x1000 / 1000));
        int y = Math.max(1, Math.min(dm.heightPixels - 1, dm.heightPixels * y1000 / 1000));
        return gesture(x, y, x, y, 60);
    }

    boolean type(int id, String text) {
        AccessibilityNodeInfo n = ref(id);
        try {
            if (n == null || !n.isEditable()) {
                AccessibilityNodeInfo r = getRootInActiveWindow();
                AccessibilityNodeInfo f = r == null ? null : r.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
                if (f != null && f.isEditable()) n = f;
            }
            if (n == null) return false;
            if (n.isPassword()) return false; // never type secrets
            n.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
            if (!n.isFocused()) n.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            Bundle b = new Bundle();
            b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
            return n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
        } catch (Exception e) { return false; }
    }

    /** Presses the keyboard's enter / search key on the focused input (Android 11+). */
    boolean enter() {
        if (Build.VERSION.SDK_INT < 30) return false;
        try {
            AccessibilityNodeInfo r = getRootInActiveWindow();
            AccessibilityNodeInfo f = r == null ? null : r.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
            if (f == null) return false;
            return f.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.getId());
        } catch (Exception e) { return false; }
    }

    boolean scroll(String dir) {
        boolean back = "up".equals(dir) || "left".equals(dir);
        AccessibilityNodeInfo best = null;
        int bestArea = 0;
        synchronized (this) {
            Rect r = new Rect();
            for (AccessibilityNodeInfo n : refs) {
                try {
                    if (!n.isScrollable()) continue;
                    n.getBoundsInScreen(r);
                    int a = r.width() * r.height();
                    if (a > bestArea) { bestArea = a; best = n; }
                } catch (Exception ignored) { }
            }
        }
        try {
            if (best != null && best.performAction(back ? AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD : AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) return true;
        } catch (Exception ignored) { }
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int w = dm.widthPixels, h = dm.heightPixels;
        switch (dir == null ? "down" : dir) {
            case "up": return gesture(w / 2, h * 3 / 10, w / 2, h * 7 / 10, 350);
            case "left": return gesture(w * 2 / 10, h / 2, w * 8 / 10, h / 2, 300);
            case "right": return gesture(w * 8 / 10, h / 2, w * 2 / 10, h / 2, 300);
            default: return gesture(w / 2, h * 7 / 10, w / 2, h * 3 / 10, 350);
        }
    }

    boolean global(String what) {
        int a;
        switch (what == null ? "" : what) {
            case "back": a = GLOBAL_ACTION_BACK; break;
            case "home": a = GLOBAL_ACTION_HOME; break;
            case "recents": a = GLOBAL_ACTION_RECENTS; break;
            case "notifications": a = GLOBAL_ACTION_NOTIFICATIONS; break;
            case "quick_settings": a = GLOBAL_ACTION_QUICK_SETTINGS; break;
            case "power": a = GLOBAL_ACTION_POWER_DIALOG; break;
            case "lock": if (Build.VERSION.SDK_INT < 28) return false; a = GLOBAL_ACTION_LOCK_SCREEN; break;
            case "screenshot": if (Build.VERSION.SDK_INT < 28) return false; a = GLOBAL_ACTION_TAKE_SCREENSHOT; break;
            default: return false;
        }
        return performGlobalAction(a);
    }

    private boolean gesture(int x1, int y1, int x2, int y2, long ms) {
        try {
            Path p = new Path();
            p.moveTo(x1, y1);
            if (x1 != x2 || y1 != y2) p.lineTo(x2, y2);
            GestureDescription g = new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(p, 0, ms)).build();
            final CountDownLatch l = new CountDownLatch(1);
            final boolean[] ok = {false};
            boolean sent = dispatchGesture(g, new GestureResultCallback() {
                @Override public void onCompleted(GestureDescription d) { ok[0] = true; l.countDown(); }
                @Override public void onCancelled(GestureDescription d) { l.countDown(); }
            }, main);
            if (!sent) return false;
            if (Looper.myLooper() == Looper.getMainLooper()) return true;
            l.await(ms + 1500, TimeUnit.MILLISECONDS);
            return ok[0];
        } catch (Exception e) { return false; }
    }

    /** Android 11+: a small JPEG of the screen (base64) for apps whose elements cannot be read; null otherwise. */
    String screenshotB64() {
        if (Build.VERSION.SDK_INT < 30) return null;
        final String[] out = {null};
        final CountDownLatch l = new CountDownLatch(1);
        try {
            takeScreenshot(android.view.Display.DEFAULT_DISPLAY, getMainExecutor(), new TakeScreenshotCallback() {
                @Override public void onSuccess(ScreenshotResult r) {
                    try {
                        Bitmap hw = Bitmap.wrapHardwareBuffer(r.getHardwareBuffer(), r.getColorSpace());
                        if (hw != null) {
                            Bitmap sw = hw.copy(Bitmap.Config.ARGB_8888, false);
                            int w = 540, h = (int) (sw.getHeight() * (540f / sw.getWidth()));
                            Bitmap sm = Bitmap.createScaledBitmap(sw, w, h, true);
                            ByteArrayOutputStream bo = new ByteArrayOutputStream();
                            sm.compress(Bitmap.CompressFormat.JPEG, 55, bo);
                            out[0] = B64.encode(bo.toByteArray());
                            sw.recycle();
                            sm.recycle();
                        }
                        r.getHardwareBuffer().close();
                    } catch (Throwable ignored) { }
                    l.countDown();
                }
                @Override public void onFailure(int code) { l.countDown(); }
            });
            l.await(3, TimeUnit.SECONDS);
        } catch (Throwable ignored) { }
        return out[0];
    }

    // ------------------------------------------------------------------ overlay (current step + stop / confirm)
    private LinearLayout overlay;
    private TextView ovText, ovYes, ovNo;
    private DotsView ovDots;
    private Runnable yesCb, noCb;

    void showStep(final String text) {
        main.post(() -> {
            try {
                ensureOverlay();
                ovText.setText(text);
                ovYes.setVisibility(View.GONE);
                ovNo.setText("■ रोकें");
                ovNo.setVisibility(View.VISIBLE);
                yesCb = null;
                noCb = () -> Agent.stopAll("आपने रोक दिया।");
                ovDots.setMode(DotsView.THINK);
            } catch (Throwable ignored) { }
        });
    }

    void showConfirm(final String q, final Runnable yes, final Runnable no) {
        main.post(() -> {
            try {
                ensureOverlay();
                ovText.setText(q);
                ovYes.setVisibility(View.VISIBLE);
                ovNo.setText("नहीं");
                ovNo.setVisibility(View.VISIBLE);
                yesCb = yes;
                noCb = no;
                ovDots.setMode(DotsView.SPEAK);
            } catch (Throwable ignored) { }
        });
    }

    void hideOverlay() {
        main.post(() -> {
            if (overlay != null) {
                try { ((WindowManager) getSystemService(WINDOW_SERVICE)).removeView(overlay); } catch (Throwable ignored) { }
                overlay = null;
            }
        });
    }

    private void ensureOverlay() {
        if (overlay != null) return;
        Context c = this;
        Ui.init(c);
        overlay = new LinearLayout(c);
        overlay.setOrientation(LinearLayout.HORIZONTAL);
        overlay.setGravity(Gravity.CENTER_VERTICAL);
        overlay.setBackground(Ui.round(Ui.dark ? 0xF0202124 : 0xF5FFFFFF, Ui.dp(c, 28)));
        overlay.setElevation(Ui.dp(c, 8));
        overlay.setPadding(Ui.dp(c, 10), Ui.dp(c, 6), Ui.dp(c, 6), Ui.dp(c, 6));
        ovDots = new DotsView(c);
        overlay.addView(ovDots, new LinearLayout.LayoutParams(Ui.dp(c, 40), Ui.dp(c, 28)));
        ovText = new TextView(c);
        ovText.setTextColor(Ui.TEXT);
        ovText.setTextSize(14);
        ovText.setMaxLines(2);
        ovText.setPadding(Ui.dp(c, 8), 0, Ui.dp(c, 8), 0);
        overlay.addView(ovText, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        ovYes = pill(c, "हाँ", true);
        ovYes.setOnClickListener(v -> { Runnable r = yesCb; yesCb = null; noCb = null; if (r != null) r.run(); });
        overlay.addView(ovYes, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(c, 40)));
        ovNo = pill(c, "■ रोकें", false);
        ovNo.setOnClickListener(v -> { Runnable r = noCb; yesCb = null; noCb = null; if (r != null) r.run(); });
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(c, 40));
        nl.leftMargin = Ui.dp(c, 6);
        overlay.addView(ovNo, nl);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP;
        lp.x = 0;
        lp.y = Ui.dp(c, 36);
        lp.horizontalMargin = 0.03f;
        ((WindowManager) getSystemService(WINDOW_SERVICE)).addView(overlay, lp);
    }

    private static TextView pill(Context c, String t, boolean primary) {
        TextView v = new TextView(c);
        v.setText(t);
        v.setTextSize(14);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setGravity(Gravity.CENTER);
        v.setTextColor(primary ? Color.WHITE : Ui.SAFFRON_DARK);
        v.setBackground(primary ? Ui.round(Ui.SAFFRON, Ui.dp(c, 20)) : Ui.stroke(Ui.SURFACE, Ui.SAFFRON, Ui.dp(c, 1), Ui.dp(c, 20)));
        v.setPadding(Ui.dp(c, 14), 0, Ui.dp(c, 14), 0);
        v.setMinWidth(Ui.dp(c, 48));
        return v;
    }
}
