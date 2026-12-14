package com.playrang.rangstudio;

import static com.playrang.rangstudio.SmokeUtil.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.speech.tts.TextToSpeech;
import android.util.Log;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.MethodSorters;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * v6.2 emulator smoke test of the video maker: every one of the 10 kinds renders in 9:16 and in 16:9 (quick offline mode:
 * on-device plan + pictures, ~15 s) into a real MP4 (H.264 video of the right size + AAC audio, sensible length), and one
 * video goes through the foreground VideoService with live TaskProgress.
 */
@RunWith(AndroidJUnit4.class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class VideoSmokeTest {

    private static final String[][] TOPICS = {
            {"cartoon", "चालाक लोमड़ी और कौआ"}, {"kids", "सच्चाई की जीत"}, {"bhajan", "हनुमान जी"}, {"shayari", "दोस्ती"},
            {"news", "चंद्रयान मिशन"}, {"facts", "ताजमहल"}, {"motivation", "मेहनत"}, {"wish", "सोनू का जन्मदिन"},
            {"ad", "मन्नू की चाय की दुकान"}, {"slideshow", "परिवार की यादें"}};

    private static TextToSpeech tts(Context c) throws InterruptedException {
        final TextToSpeech[] t = new TextToSpeech[1];
        final CountDownLatch ready = new CountDownLatch(1);
        ins().runOnMainSync(() -> t[0] = new TextToSpeech(c, st -> ready.countDown()));
        ready.await(30, TimeUnit.SECONDS);
        return t[0];
    }

    private static List<String> photos(Context c) throws Exception {
        File d = new File(c.getFilesDir(), "smoke_photos");
        d.mkdirs();
        List<String> out = new ArrayList<>();
        int[] colors = {Color.rgb(230, 120, 40), Color.rgb(40, 120, 200), Color.rgb(60, 170, 90)};
        for (int i = 0; i < 3; i++) {
            Bitmap b = Bitmap.createBitmap(i == 1 ? 1200 : 900, i == 1 ? 800 : 1200, Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(b);
            cv.drawColor(colors[i]);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(Color.WHITE);
            p.setTextSize(120);
            cv.drawText("फ़ोटो " + (i + 1), 120, 400, p);
            File f = new File(d, "p" + i + ".jpg");
            try (FileOutputStream fo = new FileOutputStream(f)) { b.compress(Bitmap.CompressFormat.JPEG, 85, fo); }
            out.add(f.getAbsolutePath());
        }
        return out;
    }

    /** @return "" when the file is a valid video of the right shape, otherwise what is wrong. */
    private static String check(VideoEngine.Result r, boolean vertical, String tag) {
        if (r == null || r.file == null || !r.file.exists() || r.file.length() < 10000) return "no mp4 file";
        int w = 0, h = 0;
        boolean video = false, audio = false;
        MediaExtractor x = new MediaExtractor();
        try {
            x.setDataSource(r.file.getAbsolutePath());
            for (int i = 0; i < x.getTrackCount(); i++) {
                MediaFormat f = x.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime.startsWith("video/")) { video = "video/avc".equals(mime); w = f.getInteger(MediaFormat.KEY_WIDTH); h = f.getInteger(MediaFormat.KEY_HEIGHT); }
                if (mime.startsWith("audio/")) audio = true;
            }
        } catch (Exception e) { return "unreadable mp4: " + e; } finally { x.release(); }
        if (!video) return "no H.264 track";
        if (!audio) return "no audio track";
        if (w != (vertical ? 720 : 1280) || h != (vertical ? 1280 : 720)) return "size " + w + "x" + h;
        MediaMetadataRetriever mr = new MediaMetadataRetriever();
        try {
            mr.setDataSource(r.file.getAbsolutePath());
            long dur = Long.parseLong(mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
            if (dur < 5000 || dur > 40000) return "duration " + dur + " ms";
            Bitmap b = mr.getFrameAtTime(dur * 500L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            if (b == null) return "no frame decodable";
            Bitmap s = Bitmap.createScaledBitmap(b, b.getWidth() / 3, b.getHeight() / 3, true);
            try (FileOutputStream fo = new FileOutputStream(new File(outDir(), "kind_" + tag + ".jpg"))) { s.compress(Bitmap.CompressFormat.JPEG, 70, fo); }
        } catch (Exception e) { return "metadata: " + e; } finally { try { mr.release(); } catch (Exception ignored) { } }
        return "";
    }

    @Test
    public void a_allTenKinds_bothAspects_makeValidMp4() throws Exception {
        Context c = ctx();
        signIn();
        TextToSpeech tts = tts(c);
        List<String> ph = photos(c);
        List<String> fails = new ArrayList<>();
        StringBuilder table = new StringBuilder();
        int done = 0;
        for (String[] kt : TOPICS) {
            VideoKind k = VideoKind.byId(kt[0]);
            assertEquals("unknown kind " + kt[0], kt[0], k.id);
            for (boolean vertical : new boolean[]{true, false}) {
                String tag = k.id + (vertical ? "_9x16" : "_16x9");
                VideoEngine.Job j = new VideoEngine.Job();
                j.topic = kt[1];
                j.kind = k;
                j.vertical = vertical;
                j.quick = true;
                j.offline = true;
                j.ai = false;
                j.music = true;
                if (k == VideoKind.SLIDESHOW) j.photos = new ArrayList<>(ph);
                long t0 = System.currentTimeMillis();
                String err;
                VideoEngine.Result r = null;
                try {
                    r = new VideoEngine(c, tts, "", null, (p, m) -> { }).make(j);
                    err = check(r, vertical, tag);
                } catch (Throwable e) {
                    err = "exception " + e;
                    Log.e(T, "video " + tag, e);
                }
                long sec = (System.currentTimeMillis() - t0) / 1000;
                String line = tag + ": " + (err.isEmpty() ? "OK" : "FAIL " + err) + " in " + sec + " s"
                        + (r == null ? "" : " | " + r.title + " " + String.format(java.util.Locale.US, "%.1f", r.seconds) + " s cartoon=" + r.cards + " photos=" + r.photos);
                Log.i(T, "kind " + line);
                table.append(line).append('\n');
                if (!err.isEmpty()) fails.add(tag + ": " + err);
                else done++;
                if (r != null && r.file != null) r.file.delete();
            }
        }
        try (FileOutputStream fo = new FileOutputStream(new File(outDir(), "video_kinds.txt"))) { fo.write(table.toString().getBytes("UTF-8")); }
        tts.shutdown();
        Log.i(T, "video kinds: " + done + "/20 ok; failures: " + fails);
        assertTrue("video kinds failed: " + fails, fails.isEmpty());
    }

    @Test
    public void b_videoService_runsInForeground_withTaskProgress() throws Exception {
        Context c = ctx();
        signIn();
        TaskProgress.clear();
        VideoEngine.Job j = new VideoEngine.Job();
        j.topic = "ताजमहल";
        j.kind = VideoKind.FACTS;
        j.vertical = true;
        j.quick = true;
        j.offline = true;
        j.ai = false;
        final String[] id = {null};
        // Android only lets a visible app start a foreground service: start it from the (signed-in) chat screen
        c.startActivity(new android.content.Intent(c, MainActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
        MainActivity m = waitFor(MainActivity.class, 15000);
        assertNotNull(m);
        ins().runOnMainSync(() -> id[0] = VideoService.start(m, j));
        assertNotNull(id[0]);
        boolean sawProgress = false;
        TaskProgress.Task t = null;
        long end = System.currentTimeMillis() + 180000;
        while (System.currentTimeMillis() < end) {
            t = TaskProgress.get(id[0]);
            if (t != null && t.active() && t.pct > 0) sawProgress = true;
            if (t != null && !t.active()) break;
            Thread.sleep(500);
        }
        Log.i(T, "service task: " + (t == null ? null : TaskProgress.describe(t, System.currentTimeMillis())) + " progress seen=" + sawProgress);
        assertNotNull(t);
        assertEquals("VideoService did not finish the video: " + t.result, TaskProgress.DONE, t.state);
        assertTrue(sawProgress);
        VideoEngine.Result r = VideoService.lastResult;
        assertNotNull(r);
        assertEquals("", check(r, true, "service"));
        String said = TaskProgress.answer("वीडियो बन गया क्या?", System.currentTimeMillis());
        Log.i(T, "status after done: " + said);
        assertTrue(said.contains("बन गया"));
    }
}
