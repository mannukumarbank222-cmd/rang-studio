package com.playrang.rangstudio;

import android.Manifest;
import android.app.Application;
import android.content.pm.PackageManager;
import android.os.Build;

/**
 * v6.0 speed: one process-wide warm-up off the main thread, so the first command / question is answered sooner —
 * the user's name goes into the AI prompt, the launcher-app list (for "X खोलो") and the contacts (for "X को कॉल करो")
 * are read once ahead of time, and the TLS connections to the AI services are opened.
 */
public class MitraApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        Profile.apply(this);
        try { if (WifiAlert.enabled(this)) WifiAlert.register(this); } catch (Throwable ignored) { } // v6.3 open Wi-Fi alert
        final boolean gem = getSharedPreferences("mitra", MODE_PRIVATE).getString("gemini_key", "").trim().length() > 10;
        Thread t = new Thread(() -> {
            try { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND); } catch (Throwable ignored) { }
            try { AiClient.warmUp(gem); } catch (Throwable ignored) { }
            try { ActionHandler.launcherApps(this); } catch (Throwable ignored) { }
            try {
                if (Build.VERSION.SDK_INT < 23 || checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED)
                    ContactsHelper.prewarm(this);
            } catch (Throwable ignored) { }
            try { GoogleLogin.refresh(this); } catch (Throwable ignored) { }
        }, "mitra-warmup");
        t.setDaemon(true);
        t.start();
    }
}
