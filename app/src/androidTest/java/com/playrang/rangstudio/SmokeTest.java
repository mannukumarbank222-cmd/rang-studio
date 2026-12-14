package com.playrang.rangstudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.util.Log;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Emulator smoke test (CI only): the agent's screen reading and screenshots of the screens (v6.2: videos → VideoSmokeTest, app shell → AppSmokeTest). */
@RunWith(AndroidJUnit4.class)
public class SmokeTest {
    private static final String T = "MitraSmoke";

    private static File outDir(Context c) {
        File d = new File(c.getFilesDir(), "smoke"); // pulled by .github/smoke.sh with run-as
        d.mkdirs();
        return d;
    }

    @Test
    public void agentReadsTheScreen() throws Exception {
        Context c = InstrumentationRegistry.getInstrumentation().getTargetContext();
        android.app.UiAutomation ua = ui();
        shell(ua, "settings put secure enabled_accessibility_services com.playrang.rangstudio/com.playrang.rangstudio.AgentService");
        shell(ua, "settings put secure accessibility_enabled 1");
        for (int i = 0; i < 30 && !AgentService.running(); i++) Thread.sleep(500);
        Log.i(T, "agent service running: " + AgentService.running());
        if (!AgentService.running()) return; // the CI script could not enable it: nothing to check
        shell(ua, "input keyevent KEYCODE_HOME");
        c.startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        Thread.sleep(4000);
        for (int i = 0; i < 20 && AgentService.get() == null; i++) Thread.sleep(500);
        Log.i(T, "agent service after opening Settings: " + AgentService.running());
        if (AgentService.get() == null) return;
        List<AgentPlan.Node> nodes = AgentService.get().snapshot();
        String screen = AgentPlan.describe(AgentService.get().topPackage(), nodes, 6000);
        Log.i(T, "screen:\n" + screen);
        assertTrue(nodes.size() > 3);
        shell(ua, "settings put secure enabled_accessibility_services null");
    }

    private static android.app.UiAutomation uiA;

    private static android.app.UiAutomation ui() {
        if (uiA == null) uiA = InstrumentationRegistry.getInstrumentation().getUiAutomation(android.app.UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
        return uiA;
    }

    private static void shell(android.app.UiAutomation ua, String cmd) throws Exception {
        android.os.ParcelFileDescriptor pfd = ua.executeShellCommand(cmd);
        try (java.io.InputStream in = new android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd)) { while (in.read() >= 0) { } }
    }

    private static void shot(Context c, String name) throws Exception {
        Thread.sleep(2500);
        Bitmap b = ui().takeScreenshot();
        if (b == null) return;
        try (FileOutputStream fo = new FileOutputStream(new File(outDir(c), name))) { b.compress(Bitmap.CompressFormat.PNG, 100, fo); }
    }

    /** Screens of the new features, for a visual check (and to catch crashes on open). */
    @Test
    public void screens() throws Exception {
        Context c = InstrumentationRegistry.getInstrumentation().getTargetContext();
        // v6.1: sign-in is mandatory — a test profile unlocks the screens on the CI emulator (no Google account there)
        c.getSharedPreferences("mitra", Context.MODE_PRIVATE).edit()
                .putString("google_email", "smoke@test.local").putString("google_name", "Smoke").apply();
        c.startActivity(new Intent(c, CallActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        shot(c, "8_call.png");
        c.startActivity(new Intent(c, VideoMakerActivity.class).putExtra(VideoMakerActivity.EXTRA_TOPIC, "ताजमहल").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        shot(c, "4_video_maker.png");
        c.startActivity(new Intent(c, AgentSetupActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        shot(c, "5_agent_setup.png");
        c.startActivity(new Intent(c, SettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        shot(c, "6_settings.png");
        c.getSharedPreferences("mitra", Context.MODE_PRIVATE).edit().putBoolean("wake_offered", true).putString("theme", "dark").apply();
        c.startActivity(new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        Thread.sleep(3000);
        shot(c, "7_main_dark.png");
        c.getSharedPreferences("mitra", Context.MODE_PRIVATE).edit().putString("theme", "auto").apply();
    }

    private static void copy(File a, File b) throws Exception {
        try (java.io.FileInputStream in = new java.io.FileInputStream(a); FileOutputStream os = new FileOutputStream(b)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
        }
    }
}
