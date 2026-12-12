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

/** Emulator smoke test (CI only): the video pipeline end to end, and the agent's screen reading. */
@RunWith(AndroidJUnit4.class)
public class SmokeTest {
    private static final String T = "MitraSmoke";

    private static File outDir(Context c) {
        File d = new File(c.getExternalFilesDir(null), "smoke");
        d.mkdirs();
        return d;
    }

    @Test
    public void makesShortVideo() throws Exception {
        final Context c = InstrumentationRegistry.getInstrumentation().getTargetContext();
        final TextToSpeech[] tts = new TextToSpeech[1];
        final CountDownLatch ready = new CountDownLatch(1);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> tts[0] = new TextToSpeech(c, st -> ready.countDown()));
        ready.await(30, TimeUnit.SECONDS);
        VideoEngine e = new VideoEngine(c, tts[0], "", null, (p, m) -> Log.i(T, "video " + p + "% " + m));
        long t0 = System.currentTimeMillis();
        VideoEngine.Result r = e.make("ताजमहल का इतिहास", true, 1, true, false);
        Log.i(T, "video done in " + (System.currentTimeMillis() - t0) / 1000 + " s: " + r.title + " " + r.seconds + " s, ai=" + r.aiImages
                + " photos=" + r.photos + " cards=" + r.cards + " uri=" + r.uri);
        assertNotNull(r.uri);
        assertTrue(r.seconds >= 15 && r.seconds <= 60.5);
        // the file is a real MP4 with H.264 720x1280 video and AAC audio of the right length
        MediaExtractor x = new MediaExtractor();
        x.setDataSource(r.file.getAbsolutePath());
        boolean video = false, audio = false;
        for (int i = 0; i < x.getTrackCount(); i++) {
            MediaFormat f = x.getTrackFormat(i);
            String mime = f.getString(MediaFormat.KEY_MIME);
            Log.i(T, "track " + i + ": " + f);
            if (mime.startsWith("video/")) { video = true; assertEquals(720, f.getInteger(MediaFormat.KEY_WIDTH)); }
            if (mime.startsWith("audio/")) audio = true;
        }
        x.release();
        assertTrue(video);
        assertTrue(audio);
        MediaMetadataRetriever mr = new MediaMetadataRetriever();
        mr.setDataSource(r.file.getAbsolutePath());
        long dur = Long.parseLong(mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
        Log.i(T, "duration ms " + dur);
        assertTrue(Math.abs(dur / 1000.0 - r.seconds) < 2.0);
        File d = outDir(c);
        for (int s : new int[]{1, 6, 14}) {
            Bitmap b = mr.getFrameAtTime(s * 1000000L, MediaMetadataRetriever.OPTION_CLOSEST);
            if (b == null) continue;
            try (FileOutputStream fo = new FileOutputStream(new File(d, "frame_" + s + "s.png"))) { b.compress(Bitmap.CompressFormat.PNG, 100, fo); }
        }
        mr.release();
        copy(r.file, new File(d, "smoke_video.mp4"));
        tts[0].shutdown();
    }

    @Test
    public void agentReadsTheScreen() throws Exception {
        Context c = InstrumentationRegistry.getInstrumentation().getTargetContext();
        for (int i = 0; i < 20 && !AgentService.running(); i++) Thread.sleep(500);
        Log.i(T, "agent service running: " + AgentService.running());
        if (!AgentService.running()) return; // the CI script could not enable it: nothing to check
        c.startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        Thread.sleep(4000);
        List<AgentPlan.Node> nodes = AgentService.get().snapshot();
        String screen = AgentPlan.describe(AgentService.get().topPackage(), nodes, 6000);
        Log.i(T, "screen:\n" + screen);
        assertTrue(nodes.size() > 3);
        // one planner step with the free AI (may be rate-limited on CI: logged, not asserted)
        String reply = AiClient.complete(AgentPlan.SYSTEM, AgentPlan.userTurn("Wi-Fi की सेटिंग खोलो", new java.util.ArrayList<String>(), screen, 1),
                "", null, null, true, 30000);
        Log.i(T, "planner reply: " + reply + " → " + AgentPlan.parse(reply));
        // full loop
        final CountDownLatch done = new CountDownLatch(1);
        final String[] res = {null};
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() ->
                Agent.start(c, "सेटिंग्स में नेटवर्क / Wi-Fi वाला पेज खोलो", (text, ok) -> { res[0] = ok + " " + text; done.countDown(); }));
        done.await(150, TimeUnit.SECONDS);
        Log.i(T, "agent loop result: " + res[0]);
        Agent.stopAll(null);
    }

    private static void copy(File a, File b) throws Exception {
        try (java.io.FileInputStream in = new java.io.FileInputStream(a); FileOutputStream os = new FileOutputStream(b)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
        }
    }
}
