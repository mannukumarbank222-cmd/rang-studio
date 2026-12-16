package com.playrang.rangstudio;

import static com.playrang.rangstudio.SmokeUtil.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.UiAutomation;
import android.content.Intent;
import android.util.Log;
import android.view.View;
import android.widget.TextView;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.MethodSorters;

/**
 * v6.2 emulator smoke test of the app shell: the mandatory Google sign-in gate (signed out: every screen shows the gate,
 * no greeting), the 📞 call button (top-right) opening / closing the call screen, status answers from TaskProgress in the
 * call and in the chat, rotation and background without a crash, and sign-out locking the app again.
 * A process crash anywhere ends the instrumentation with "Process crashed", which fails the run.
 */
@RunWith(AndroidJUnit4.class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class AppSmokeTest {

    @After
    public void tearDown() throws Exception {
        try { ui().setRotation(UiAutomation.ROTATION_UNFREEZE); } catch (Throwable ignored) { }
        TaskProgress.clear();
        finishAll();
    }

    private static Intent launch(Class<?> c) {
        return new Intent(ctx(), c).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
    }

    @Test
    public void a1_signedOut_everyScreenShowsTheGate_noGreeting() throws Exception {
        finishAll();
        signOut();
        record();
        Class<?>[] screens = {MainActivity.class, CallActivity.class, VideoMakerActivity.class, SettingsActivity.class, VoiceActivity.class,
                LiveActivity.class, AgentSetupActivity.class, WakeSetupActivity.class, SecurityActivity.class};
        for (Class<?> s : screens) {
            STARTED.clear();
            ctx().startActivity(launch(s));
            AccountActivity g = waitFor(AccountActivity.class, 12000);
            Log.i(T, "gate for " + s.getSimpleName() + ": " + (g != null) + " started=" + STARTED);
            assertNotNull("sign-in gate did not open for " + s.getSimpleName(), g);
            assertFalse(s.getSimpleName() + " reached onStart/onResume while signed out", STARTED.contains(s.getSimpleName()));
            assertNotNull("gate has no Google sign-in button", waitText(g, "Google से साइन इन करें", 3000));
            assertNotNull("gate says features are locked", waitText(g, "सुविधाएँ बंद", 3000));
            final View[] back = {null};
            ins().runOnMainSync(() -> back[0] = findText(g.getWindow().getDecorView(), "←"));
            assertTrue("gate must have no way back into the app", back[0] == null);
            if (s == MainActivity.class) shot("a1_gate.png");
            Thread.sleep(2500); // the gate must stay up (v6.1 crashed here: MainActivity.onDestroy NPE killed the process)
            assertTrue("gate closed by itself after " + s.getSimpleName(), resumed() instanceof AccountActivity);
            finishAll();
        }
        assertFalse("a greeting screen started while signed out", STARTED.contains("MainActivity"));
    }

    @Test
    public void b4_securityScreen_healthLinkAppsWifi() throws Exception {
        signIn();
        java.util.List<SecurityScan.Check> h = SecurityScan.health(ctx());
        Log.i(T, "security score " + SecurityScan.score(h) + " checks " + h.size());
        assertTrue("health check returned too few checks", h.size() >= 6);
        java.util.List<SecurityScan.AppRisk> apps = SecurityScan.scanApps(ctx(), true);
        Log.i(T, "apps with sensitive permissions: " + apps.size());
        assertTrue("app scan saw no apps (QUERY_ALL_PACKAGES / package visibility broken)", apps.size() > 0);
        SecurityScan.wifi(ctx());
        SecurityScan.backgroundData(ctx());
        Log.i(T, "summary: " + SecurityScan.summary(ctx()));
        ctx().startActivity(launch(MainActivity.class));
        assertNotNull(waitFor(MainActivity.class, 15000));
        Intent si = new Intent(ctx(), SecurityActivity.class).setAction(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, "आपका SBI खाता बंद हो जाएगा, तुरंत KYC करें http://sbi-kyc-update.xyz/login")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        ctx().startActivity(si);
        SecurityActivity s = waitFor(SecurityActivity.class, 10000);
        assertNotNull("Share › Mitra Astra did not open the security screen", s);
        assertNotNull("shared fraud link not flagged", waitText(s, "ख़तरा", 5000));
        assertNotNull("health score missing", waitText(s, "/100", 8000));
        shot("b4_security.png");
        ins().runOnMainSync(() -> s.finish());
    }

    @Test
    public void b1_signedIn_mainGreets_callButtonTopRight_opensAndHangsUp() throws Exception {
        signIn();
        ctx().startActivity(launch(MainActivity.class));
        MainActivity m = waitFor(MainActivity.class, 15000);
        assertNotNull("MainActivity did not open after sign-in", m);
        assertNotNull("no greeting after sign-in", waitText(m, "नमस्ते", 6000));
        final View[] call = {null};
        final int[] pos = new int[2];
        final int[] size = new int[2];
        ins().runOnMainSync(() -> {
            View root = m.getWindow().getDecorView();
            call[0] = findDesc(root, "कॉल मोड");
            if (call[0] != null) call[0].getLocationOnScreen(pos);
            size[0] = root.getWidth();
            size[1] = root.getHeight();
        });
        assertNotNull("📞 call button missing", call[0]);
        assertEquals("📞", ((TextView) call[0]).getText().toString());
        Log.i(T, "call button at " + pos[0] + "," + pos[1] + " in " + size[0] + "x" + size[1]);
        assertTrue("📞 not on the right", pos[0] + call[0].getWidth() > size[0] * 0.7);
        assertTrue("📞 not at the top", pos[1] < size[1] * 0.2);
        shot("b1_main.png");
        ins().runOnMainSync(() -> call[0].performClick());
        CallActivity c = waitFor(CallActivity.class, 10000);
        assertNotNull("📞 did not open the call screen", c);
        assertNotNull("call timer missing", waitText(c, ":", 3000));
        shot("b1_call.png");
        final View[] hang = {null};
        ins().runOnMainSync(() -> hang[0] = findDesc(c.getWindow().getDecorView(), "कॉल काटें"));
        assertNotNull("hang-up button missing", hang[0]);
        ins().runOnMainSync(() -> hang[0].performClick());
        assertTrue("hang-up did not close the call", gone(c, 6000));
        MainActivity m2 = waitFor(MainActivity.class, 8000);
        assertNotNull("did not return to the chat after the call", m2);
        ins().runOnMainSync(m2::openCall); // the ⋮ menu item "📞 कॉल मोड" calls the same method
        CallActivity c2 = waitFor(CallActivity.class, 10000);
        assertNotNull("⋮ › 📞 कॉल मोड did not open the call screen", c2);
        ins().runOnMainSync(c2::onBackPressed); // back = hang up
        assertTrue("back did not end the call", gone(c2, 6000));
    }

    private static String fakeTask() {
        long now = System.currentTimeMillis();
        String id = TaskProgress.start("video", "स्मोक टेस्ट वीडियो", now - 30000, false);
        TaskProgress.begin(id, now - 30000);
        TaskProgress.stage(id, "चित्र", 3, 6);
        TaskProgress.progress(id, 42, 40, "", now);
        return id;
    }

    @Test
    public void b2_callAnswersHowMuchWorkIsDone_fromTaskProgress() throws Exception {
        signIn();
        TaskProgress.clear();
        fakeTask();
        ctx().startActivity(launch(CallActivity.class));
        CallActivity c = waitFor(CallActivity.class, 10000);
        assertNotNull(c);
        assertNotNull("call card does not show the running task", waitText(c, "स्मोक टेस्ट वीडियो", 4000));
        ins().runOnMainSync(() -> c.handle("मेरा काम कितना हुआ?"));
        TextView a = waitText(c, "42% पूरा", 4000);
        Log.i(T, "call status answer: " + (a == null ? null : a.getText()));
        assertNotNull("call did not answer the status question from TaskProgress", a);
        ins().runOnMainSync(() -> c.handle("वीडियो कहाँ तक पहुँचा"));
        assertNotNull(waitText(c, "चरण 3/6", 4000));
        shot("b2_call_status.png");
        ins().runOnMainSync(() -> c.handle("कॉल काटो"));
        assertTrue("saying 'कॉल काटो' did not hang up", gone(c, 15000));
    }

    @Test
    public void b3_chatAnswersStatus_fromTaskProgress() throws Exception {
        signIn();
        TaskProgress.clear();
        fakeTask();
        ctx().startActivity(launch(MainActivity.class));
        MainActivity m = waitFor(MainActivity.class, 15000);
        assertNotNull(m);
        ins().runOnMainSync(() -> m.submit("वीडियो कहाँ तक पहुँचा?"));
        TextView a = waitText(m, "42% पूरा", 5000);
        Log.i(T, "chat status answer: " + (a == null ? null : a.getText()));
        assertNotNull("chat did not answer the status question from TaskProgress", a);
        shot("b3_chat_status.png");
    }

    @Test
    public void c1_rotateAndBackground_noCrash() throws Exception {
        signIn();
        Class<?>[] screens = {MainActivity.class, CallActivity.class, VideoMakerActivity.class, SettingsActivity.class, AccountActivity.class};
        for (Class<?> s : screens) {
            ctx().startActivity(launch(s));
            @SuppressWarnings("unchecked") Activity a = waitFor((Class<Activity>) s, 12000);
            assertNotNull(s.getSimpleName() + " did not open", a);
            ui().setRotation(UiAutomation.ROTATION_FREEZE_90);
            Thread.sleep(2500);
            if (s == VideoMakerActivity.class) shot("c1_video_maker_landscape.png");
            ui().setRotation(UiAutomation.ROTATION_FREEZE_0);
            Thread.sleep(2000);
            Activity now = resumed();
            Log.i(T, "after rotation of " + s.getSimpleName() + ": " + (now == null ? null : now.getClass().getSimpleName()));
            assertTrue(s.getSimpleName() + " lost after rotation", now != null && s.isInstance(now));
            shell("input keyevent KEYCODE_HOME");
            Thread.sleep(2000);
            Intent back = new Intent(ctx(), s).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            ctx().startActivity(back);
            @SuppressWarnings("unchecked") Activity b = waitFor((Class<Activity>) s, 12000);
            assertNotNull(s.getSimpleName() + " did not come back from the background", b);
            finishAll();
        }
        ui().setRotation(UiAutomation.ROTATION_UNFREEZE);
    }

    @Test
    public void d1_signOutLocksTheAppAgain() throws Exception {
        signIn();
        ctx().startActivity(launch(MainActivity.class));
        MainActivity m = waitFor(MainActivity.class, 15000);
        assertNotNull(m);
        shell("input keyevent KEYCODE_HOME");
        Thread.sleep(1500);
        signOut(); // what "🚪 साइन आउट" leaves behind
        ctx().startActivity(new Intent(ctx(), MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        AccountActivity g = waitFor(AccountActivity.class, 12000);
        assertNotNull("app was not locked after sign-out", g);
        assertTrue("chat stayed open after sign-out", gone(m, 5000));
        shot("d1_locked_after_signout.png");
        signIn();
    }
}
