package com.playrang.rangstudio;

import android.app.Activity;
import android.app.Application;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry;
import androidx.test.runner.lifecycle.Stage;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/** v6.2 emulator smoke-test helpers (CI only; not part of the release APK). */
final class SmokeUtil {
    private SmokeUtil() {}

    static final String T = "MitraSmoke";

    static Instrumentation ins() { return InstrumentationRegistry.getInstrumentation(); }

    static Context ctx() { return ins().getTargetContext(); }

    static File outDir() {
        File d = new File(ctx().getFilesDir(), "smoke"); // pulled by .github/smoke.sh with run-as
        d.mkdirs();
        return d;
    }

    /** The emulator has no Google account: a saved test profile stands in for a real Google sign-in. */
    static void signIn() {
        ctx().getSharedPreferences("mitra", Context.MODE_PRIVATE).edit()
                .putString("google_email", "smoke.test@gmail.com").putString("google_name", "Smoke Test")
                .putBoolean("wake_offered", true).commit();
        Profile.apply(ctx());
    }

    static void signOut() {
        ctx().getSharedPreferences("mitra", Context.MODE_PRIVATE).edit().remove("google_email").remove("google_name").remove("user_name")
                .remove("user_name_manual").commit();
        Profile.apply(ctx());
    }

    /** Every activity class that reached onStart / onResume since {@link #record()}. */
    static final List<String> STARTED = Collections.synchronizedList(new ArrayList<String>());
    private static boolean recording;

    static void record() {
        STARTED.clear();
        if (recording) return;
        recording = true;
        ((Application) ctx().getApplicationContext()).registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityCreated(Activity a, Bundle b) { }
            @Override public void onActivityStarted(Activity a) { STARTED.add(a.getClass().getSimpleName()); }
            @Override public void onActivityResumed(Activity a) { STARTED.add(a.getClass().getSimpleName()); }
            @Override public void onActivityPaused(Activity a) { }
            @Override public void onActivityStopped(Activity a) { }
            @Override public void onActivitySaveInstanceState(Activity a, Bundle b) { }
            @Override public void onActivityDestroyed(Activity a) { }
        });
    }

    static Activity resumed() {
        final Activity[] r = {null};
        ins().runOnMainSync(() -> {
            Collection<Activity> c = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED);
            if (!c.isEmpty()) r[0] = c.iterator().next();
        });
        return r[0];
    }

    @SuppressWarnings("unchecked")
    static <A extends Activity> A waitFor(Class<A> cls, long ms) throws InterruptedException {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            Activity a = resumed();
            if (a != null && cls.isInstance(a)) return (A) a;
            Thread.sleep(200);
        }
        return null;
    }

    static boolean gone(Activity a, long ms) throws InterruptedException {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            if (a.isFinishing() || a.isDestroyed()) return true;
            Thread.sleep(200);
        }
        return false;
    }

    static void finishAll() throws InterruptedException {
        ins().runOnMainSync(() -> {
            for (Stage s : new Stage[]{Stage.RESUMED, Stage.PAUSED, Stage.STARTED, Stage.STOPPED, Stage.CREATED, Stage.PRE_ON_CREATE})
                for (Activity a : ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(s)) a.finish();
        });
        Thread.sleep(1200);
    }

    static TextView findText(View v, String part) {
        if (v instanceof TextView && v.isShown() && ((TextView) v).getText() != null && ((TextView) v).getText().toString().contains(part))
            return (TextView) v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) { TextView t = findText(g.getChildAt(i), part); if (t != null) return t; }
        }
        return null;
    }

    static View findDesc(View v, String desc) {
        if (v.getContentDescription() != null && desc.contentEquals(v.getContentDescription()) && v.isShown()) return v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) { View t = findDesc(g.getChildAt(i), desc); if (t != null) return t; }
        }
        return null;
    }

    /** Polls the activity's views (on the main thread) until a TextView contains the text. */
    static TextView waitText(Activity a, String part, long ms) throws InterruptedException {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            final TextView[] r = {null};
            ins().runOnMainSync(() -> r[0] = findText(a.getWindow().getDecorView(), part));
            if (r[0] != null) return r[0];
            Thread.sleep(250);
        }
        return null;
    }

    private static UiAutomation ua;

    static UiAutomation ui() {
        if (ua == null) ua = ins().getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
        return ua;
    }

    static void shell(String cmd) throws Exception {
        ParcelFileDescriptor pfd = ui().executeShellCommand(cmd);
        try (InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(pfd)) { while (in.read() >= 0) { } }
    }

    static void shot(String name) {
        try {
            Thread.sleep(1500);
            Bitmap b = ui().takeScreenshot();
            if (b == null) return;
            try (FileOutputStream fo = new FileOutputStream(new File(outDir(), name))) { b.compress(Bitmap.CompressFormat.PNG, 100, fo); }
        } catch (Throwable ignored) { }
    }
}
