package com.playrang.rangstudio;

import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.net.Uri;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLExt;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import android.opengl.Matrix;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.style.ForegroundColorSpan;
import android.view.Surface;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * On-device video maker. v5.1: an AI scene planner writes a story (narrator + character lines) with English image
 * prompts, a fixed character sheet and a style ({@link StoryPlan}) → every line spoken with its own voice/pitch (phone
 * TTS) → one picture per scene: Gemini image (only if the user's key can), Pollinations (sequential, Retry-After aware,
 * 45 s timeout, seed per character, cached), Wikimedia / Openverse photos for facts, and otherwise an illustrated cartoon
 * scene drawn on the phone with animated characters ({@link CartoonRenderer}: blinking, lip-sync to the narration,
 * gestures, walk) → MP4 via OpenGL + MediaCodec (Ken-Burns, cross-fades, subtitles with speaker names), saved to
 * Movies/Mitra with a description file in Download/Mitra. No ffmpeg. Runs on a worker thread; {@link #cancel} stops it.
 */
final class VideoEngine {
    interface Progress { void on(int pct, String msg); }

    static final class Result {
        Uri uri; File file; String title; double seconds; String credits; int aiImages, photos, cards;
        String summary = "", sources = "", description = ""; Uri descUri; String descName = "";
    }

    private final Context ctx;
    private final TextToSpeech tts;
    private final String key, model;
    private final Progress prog;
    final AtomicBoolean cancelled = new AtomicBoolean();
    private File dir;
    private boolean geminiImagesOff;
    private String geminiImageModel;      // detected once: a Gemini model that can return images with this key
    private String polliKey;              // optional Pollinations key (Settings): no 45 s wait
    private long polliNext;               // earliest time the next free Pollinations request may go out
    private StoryPlan.Story story;
    private long started;
    private List<android.speech.tts.Voice> hiVoices;

    VideoEngine(Context c, TextToSpeech tts, String geminiKey, String model, Progress p) {
        this.ctx = c.getApplicationContext();
        this.tts = tts;
        this.key = geminiKey == null ? "" : geminiKey.trim();
        this.model = model;
        this.prog = p;
        String pk = c.getSharedPreferences("mitra", Context.MODE_PRIVATE).getString("pollinations_key", "");
        this.polliKey = pk == null || pk.trim().length() < 8 ? null : pk.trim();
    }

    void cancel() { cancelled.set(true); }

    private void check() throws InterruptedException { if (cancelled.get()) throw new InterruptedException("cancelled"); }

    private void p(int pct, String m) { if (prog != null) prog.on(pct, m); }

    /** "• लगभग 3 मिनट बाकी" */
    static String eta(double sec) {
        if (sec <= 0) return "";
        if (sec < 50) return " • लगभग " + Math.max(5, (int) (Math.ceil(sec / 5) * 5)) + " सेकंड बाकी";
        return " • लगभग " + (int) Math.ceil(sec / 60.0) + " मिनट बाकी";
    }

    private double encodeFactor = 0.9;    // seconds of work per second of video (refined while encoding)

    Result make(String topic, boolean shortFmt, int minutes, boolean music, boolean aiImages) throws Exception {
        started = System.currentTimeMillis();
        VideoPlan.Spec spec = VideoPlan.spec(shortFmt, minutes);
        dir = new File(ctx.getCacheDir(), "video");
        deleteAll(dir);
        dir.mkdirs();

        // 1) plan: title, kind, style, characters, scenes with speaker lines and English image prompts
        p(2, "✍️ कहानी और दृश्य लिख रहा हूँ…" + eta(spec.targetSec * encodeFactor + 60));
        StoryPlan.Story st = plan(topic, spec);
        story = st;
        List<VideoPlan.Scene> scenes = st.scenes;
        String title = st.title;
        check();

        // 2) narration: every line with its speaker's voice
        int n = scenes.size();
        int rate = 0;
        List<short[]> voice = new ArrayList<>();
        int lines = 0;
        for (VideoPlan.Scene s : scenes) lines += Math.max(1, s.lines.size());
        int doneLines = 0;
        prepareVoices();
        for (int i = 0; i < n; i++) {
            check();
            VideoPlan.Scene s = scenes.get(i);
            List<short[]> parts = new ArrayList<>();
            double[] sec = new double[s.lines.size()];
            for (int k = 0; k < s.lines.size(); k++) {
                StoryPlan.Line l = s.lines.get(k);
                p(8 + doneLines * 22 / Math.max(1, lines), "🎙️ आवाज़ें रिकॉर्ड कर रहा हूँ… (" + (doneLines + 1) + "/" + lines + ")"
                        + eta((lines - doneLines) * 1.5 + n * 3 + spec.targetSec * encodeFactor));
                File wav = new File(dir, "s" + i + "_" + k + ".wav");
                short[] pcm = null;
                int[] sr = {0};
                if (synth(l.text, wav, st.find(l.who), st)) pcm = readWav(wav, sr);
                if (pcm == null) pcm = new short[0];
                if (rate == 0 && sr[0] > 0) rate = sr[0];
                if (rate > 0 && sr[0] > 0 && sr[0] != rate) pcm = resample(pcm, sr[0], rate);
                parts.add(pcm);
                wav.delete();
                doneLines++;
            }
            int r = rate == 0 ? 24000 : rate;
            int gap = (int) (StoryPlan.LINE_GAP * r);
            int total = 0;
            for (int k = 0; k < parts.size(); k++) { total += parts.get(k).length; if (k + 1 < parts.size()) total += gap; }
            short[] all = new short[total];
            int at = 0;
            for (int k = 0; k < parts.size(); k++) {
                short[] pp = parts.get(k);
                System.arraycopy(pp, 0, all, at, pp.length);
                sec[k] = pp.length / (double) r;
                at += pp.length + (k + 1 < parts.size() ? gap : 0);
            }
            StoryPlan.layoutLines(s.lines, sec);
            voice.add(all);
        }
        resetVoice();
        if (rate == 0) rate = 24000;
        for (int i = 0; i < n; i++) {
            scenes.get(i).narr = voice.get(i).length / (double) rate;
            scenes.get(i).env = StoryPlan.envelope(voice.get(i), rate);
        }
        VideoPlan.fit(scenes, spec);
        while (voice.size() > scenes.size()) voice.remove(voice.size() - 1);
        n = scenes.size();
        check();

        // 3) pictures
        Result res = new Result();
        StringBuilder credits = new StringBuilder();
        pictures(st, spec, aiImages, credits, res);
        check();

        // 4) sound track
        p(59, "🎵 आवाज़ और संगीत मिला रहा हूँ…" + eta(VideoPlan.total(scenes) * encodeFactor));
        double totalSec = VideoPlan.total(scenes);
        File pcmFile = new File(dir, "mix.pcm");
        mix(scenes, voice, rate, totalSec, music, pcmFile);
        voice.clear();
        check();

        // 5) encode
        File out = new File(dir, "out.mp4");
        encode(scenes, spec, title, rate, pcmFile, out, totalSec);
        check();

        // 6) save to Movies/Mitra + description file
        p(99, "💾 गैलरी में सेव कर रहा हूँ…");
        res.title = title;
        res.seconds = totalSec;
        res.credits = credits.toString().trim();
        res.summary = StoryPlan.sourceSummary(scenes);
        res.sources = StoryPlan.sourcesText(scenes);
        String name = VideoPlan.fileName(title);
        res.uri = save(out, name);
        res.file = out;
        res.description = description(topic, st, res);
        res.descName = name.replace(".mp4", ".txt");
        try { res.descUri = saveText(res.descName, res.description); } catch (Exception ignored) { }
        p(100, "✅ वीडियो तैयार!");
        return res;
    }

    // ------------------------------------------------------------------ planning
    private StoryPlan.Story plan(String topic, VideoPlan.Spec spec) throws InterruptedException {
        boolean storyHint = StoryPlan.looksLikeStory(topic);
        StoryPlan.Story st = new StoryPlan.Story();
        if (VideoPlan.looksLikeScript(topic)) {
            for (VideoPlan.Scene s : VideoPlan.scenesFromText(topic, spec.vertical ? 110 : 220, "")) {
                s.lines.add(new StoryPlan.Line("narrator", s.text));
                st.scenes.add(s);
            }
            st.kind = storyHint ? "story" : "facts";
            st.title = st.scenes.isEmpty() ? "वीडियो" : firstWords(st.scenes.get(0).text, 6);
            addVisuals(st, topic);
            StoryPlan.normalize(st, topic);
            return st;
        }
        int batch = 12;
        StringBuilder summary = new StringBuilder();
        for (int from = 0; from < spec.scenes; from += batch) {
            check();
            int count = Math.min(batch, spec.scenes - from);
            String reply = null;
            for (int attempt = 0; attempt < 2 && reply == null; attempt++) {
                reply = AiClient.complete(StoryPlan.SYSTEM, StoryPlan.prompt(topic, spec, storyHint, from, count, st, summary.toString()),
                        key, model, null, true, 75000);
                if (reply != null && StoryPlan.obj(reply) == null && VideoPlan.parseScenes(reply).isEmpty()) reply = null;
                if (reply == null) Thread.sleep(6000); // free engines are often briefly rate-limited
            }
            int before = st.scenes.size();
            int got = reply == null ? 0 : StoryPlan.parseInto(reply, st);
            if (got == 0) break;
            for (int i = before; i < st.scenes.size(); i++) if (summary.length() < 1500) summary.append(firstWords(st.scenes.get(i).text, 12)).append(" … ");
            p(2 + Math.min(6, st.scenes.size() * 6 / spec.scenes), "✍️ कहानी और दृश्य लिख रहा हूँ… (" + st.scenes.size() + "/" + spec.scenes + " दृश्य)");
        }
        if (st.scenes.isEmpty()) {
            p(8, "AI से स्क्रिप्ट नहीं मिली — फ़ोन पर ही किरदारों वाली छोटी कहानी बना रहा हूँ।");
            return StoryPlan.offline(topic, storyHint);
        }
        if (storyHint) st.kind = "story";
        StoryPlan.normalize(st, topic);
        return st;
    }

    /** For a user-written script: one AI call for characters, style and an English picture per scene. */
    private void addVisuals(StoryPlan.Story st, String script) {
        StringBuilder p = new StringBuilder("For this Hindi video script, plan the pictures. For each numbered narration line give: setting (haveli, house, room, village, "
                + "forest, city, river, school, temple, park, road, palace, market), time (day/night), chars (ids), image (ENGLISH, one concrete picture, no text), "
                + "search (2-3 English keywords). Also give kind (story/facts), style (English art style) and characters (id, name in Hindi, en, gender, age, "
                + "look and clothes in English; for facts one presenter).\nReply JSON: {\"kind\":\"...\",\"style\":\"...\",\"characters\":[...],\"visuals\":[{...}]} in the same order.\n");
        for (int i = 0; i < st.scenes.size(); i++) p.append(i + 1).append(". ").append(st.scenes.get(i).text).append('\n');
        String r = AiClient.complete(StoryPlan.SYSTEM, p.toString(), key, model, null, true, 50000);
        StoryPlan.applyVisuals(r, st);
    }

    // ------------------------------------------------------------------ narration
    /** Hindi voices installed on the phone (offline ones), so characters can sound different. */
    private void prepareVoices() {
        hiVoices = new ArrayList<>();
        try {
            java.util.Set<android.speech.tts.Voice> vs = tts == null ? null : tts.getVoices();
            if (vs != null) for (android.speech.tts.Voice v : vs) {
                if (v.getLocale() == null || !"hi".equals(v.getLocale().getLanguage())) continue;
                if (v.isNetworkConnectionRequired()) continue;
                if (v.getFeatures() != null && v.getFeatures().contains("notInstalled")) continue;
                hiVoices.add(v);
            }
            Collections.sort(hiVoices, (a, b) -> a.getName().compareTo(b.getName()));
        } catch (Exception ignored) { }
    }

    private void resetVoice() {
        try { if (tts != null) { tts.setPitch(1f); tts.setSpeechRate(0.95f); tts.setLanguage(new Locale("hi", "IN")); } } catch (Exception ignored) { }
    }

    private boolean synth(String text, File wav, StoryPlan.Character who, StoryPlan.Story st) throws InterruptedException {
        if (tts == null || text == null || text.trim().isEmpty()) return false;
        final CountDownLatch l = new CountDownLatch(1);
        final boolean[] ok = {false};
        final String id = "vid" + System.nanoTime();
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String u) { }
            @Override public void onDone(String u) { if (id.equals(u)) { ok[0] = true; l.countDown(); } }
            @Override public void onError(String u) { if (id.equals(u)) l.countDown(); }
        });
        try {
            String tag = Lang.ttsForText(text, Lang.get("auto"));
            Locale loc = Locale.forLanguageTag(tag);
            int r = tts.setLanguage(loc);
            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) { tts.setLanguage(new Locale("hi", "IN")); tag = "hi"; }
            // a different installed Hindi voice per character (narrator keeps the default), plus pitch / speed
            if (who != null && hiVoices != null && hiVoices.size() > 1 && tag.startsWith("hi")) {
                int idx = st == null ? 0 : st.chars.indexOf(who);
                tts.setVoice(hiVoices.get((idx + 1) % hiVoices.size()));
            }
            float[] pr = StoryPlan.voiceFor(who);
            tts.setPitch(pr[0]);
            tts.setSpeechRate(pr[1]);
        } catch (Exception ignored) { }
        int r = tts.synthesizeToFile(Voice.speakable(text), new android.os.Bundle(), wav, id);
        if (r != TextToSpeech.SUCCESS) return false;
        l.await(60, TimeUnit.SECONDS);
        return ok[0] && wav.length() > 100;
    }

    /** 16-bit PCM WAV → mono samples; sr[0] = sample rate. Handles engines that leave the data size at 0. */
    static short[] readWav(File f, int[] sr) {
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            byte[] all = new byte[(int) r.length()];
            r.readFully(all);
            ByteBuffer b = ByteBuffer.wrap(all).order(ByteOrder.LITTLE_ENDIAN);
            if (all.length < 44 || all[0] != 'R' || all[1] != 'I' || all[2] != 'F' || all[3] != 'F') return null;
            int pos = 12, channels = 1, bits = 16, dataOff = -1, dataLen = 0;
            while (pos + 8 <= all.length) {
                String id = new String(all, pos, 4, "US-ASCII");
                int len = b.getInt(pos + 4);
                if (id.equals("fmt ")) {
                    channels = b.getShort(pos + 10);
                    sr[0] = b.getInt(pos + 12);
                    bits = b.getShort(pos + 22);
                } else if (id.equals("data")) {
                    dataOff = pos + 8;
                    dataLen = len <= 0 || dataOff + len > all.length ? all.length - dataOff : len;
                    break;
                }
                if (len < 0) break;
                pos += 8 + len + (len & 1);
            }
            if (dataOff < 0 || bits != 16 || channels < 1) return null;
            int frames = dataLen / (2 * channels);
            short[] out = new short[frames];
            for (int i = 0; i < frames; i++) {
                int sum = 0;
                for (int c = 0; c < channels; c++) sum += b.getShort(dataOff + (i * channels + c) * 2);
                out[i] = (short) (sum / channels);
            }
            return out;
        } catch (Exception e) { return null; }
    }

    static short[] resample(short[] in, int from, int to) {
        if (from == to || in.length == 0) return in;
        int n = (int) ((long) in.length * to / from);
        short[] out = new short[n];
        for (int i = 0; i < n; i++) {
            double x = i * (double) from / to;
            int a = (int) x;
            double f = x - a;
            int s0 = in[Math.min(a, in.length - 1)], s1 = in[Math.min(a + 1, in.length - 1)];
            out[i] = (short) (s0 + (s1 - s0) * f);
        }
        return out;
    }

    /** Narration placed at each scene + optional soft background pad (ducked under the voice) → raw PCM file. */
    private void mix(List<VideoPlan.Scene> sc, List<short[]> voice, int rate, double totalSec, boolean music, File out) throws Exception {
        int total = (int) Math.ceil(totalSec * rate) + rate / 2;
        // chord pads: C, Am, F, G (Hz)
        double[][] chords = {{261.63, 329.63, 392.00}, {220.00, 261.63, 329.63}, {174.61, 220.00, 261.63}, {196.00, 246.94, 293.66}};
        int[] starts = new int[sc.size()];
        double acc = 0;
        for (int i = 0; i < sc.size(); i++) { starts[i] = (int) ((acc + VideoPlan.LEAD) * rate); acc += sc.get(i).dur; }
        try (OutputStream os = new BufferedOutputStream(new FileOutputStream(out), 1 << 16)) {
            byte[] buf = new byte[4096 * 2];
            int sceneIdx = 0;
            for (int i0 = 0; i0 < total; i0 += 4096) {
                check();
                int m = Math.min(4096, total - i0);
                for (int k = 0; k < m; k++) {
                    int i = i0 + k;
                    double v = 0;
                    while (sceneIdx + 1 < sc.size() && i >= starts[sceneIdx + 1]) sceneIdx++;
                    boolean speaking = false;
                    for (int s = Math.max(0, sceneIdx - 1); s <= sceneIdx; s++) {
                        short[] pv = voice.get(s);
                        int j = i - starts[s];
                        if (j >= 0 && j < pv.length) { v += pv[j]; speaking = true; }
                    }
                    if (music) {
                        double t = i / (double) rate;
                        double[] ch = chords[(int) (t / 4.0) % chords.length];
                        double inChord = (t % 4.0) / 4.0;
                        double env = Math.min(1, inChord * 6) * (0.75 + 0.25 * Math.cos(inChord * Math.PI));
                        double fadeAll = Math.min(1, t / 2.0) * Math.min(1, Math.max(0, (totalSec - t) / 2.0));
                        double pad = 0;
                        for (double f : ch) pad += Math.sin(2 * Math.PI * f * t) + 0.3 * Math.sin(2 * Math.PI * f * 2 * t);
                        v += pad * env * fadeAll * (speaking ? 380 : 900);
                    }
                    int s16 = (int) Math.max(-32767, Math.min(32767, v));
                    buf[k * 2] = (byte) (s16 & 0xff);
                    buf[k * 2 + 1] = (byte) ((s16 >> 8) & 0xff);
                }
                os.write(buf, 0, m * 2);
            }
        }
    }


    // ------------------------------------------------------------------ pictures
    /**
     * One picture per scene. AI pictures go scene by scene in {@link StoryPlan#spreadOrder} (first, last, middles) until
     * the time budget ends — the free Pollinations service allows ~1 picture per 45 s per phone. Facts may use real
     * photos (Wikimedia, Openverse). Every scene without a picture becomes an illustrated cartoon scene with the
     * story's characters (drawn while encoding), so nothing is ever a bare text card.
     */
    private void pictures(StoryPlan.Story st, VideoPlan.Spec spec, boolean ai, StringBuilder credits, Result res) throws InterruptedException {
        List<VideoPlan.Scene> sc = st.scenes;
        int n = sc.size();
        boolean storyMode = st.story();
        long now = System.currentTimeMillis();
        long budget = !ai ? 0 : polliKey != null ? 9 * 60000L : spec.vertical ? 200000L : 420000L;
        long end = now + budget;
        List<Integer> order = StoryPlan.spreadOrder(n);
        int done = 0;
        int[] rs = StoryPlan.requestSize(spec.vertical);
        String topicEn = "";
        for (int idx : order) {
            check();
            VideoPlan.Scene s = sc.get(idx);
            File img = new File(dir, "i" + idx + ".jpg");
            String prompt = StoryPlan.imagePrompt(st, s, spec.vertical);
            int seed = StoryPlan.seedFor(st, s);
            double left = Math.max(0, (end - System.currentTimeMillis()) / 1000.0);
            p(30 + done * 28 / Math.max(1, n), "🖼️ दृश्य " + (done + 1) + "/" + n + " का चित्र…" + eta((ai ? left : 0) + VideoPlan.total(sc) * encodeFactor));
            String src = null;
            String[] credit = {""};
            if (ai) {
                String cached = fromCache(prompt, rs[0], rs[1], seed, img);
                if (cached != null) src = cached + StoryPlan.SRC_CACHE;
                if (src == null && !geminiImagesOff && key.length() > 10 && geminiImage(prompt, img)) { src = StoryPlan.SRC_GEMINI; toCache(prompt, rs[0], rs[1], seed, img, src); }
                if (src == null && System.currentTimeMillis() < end && pollinations(prompt, rs[0], rs[1], seed, img, end, done + 1, n)) {
                    src = StoryPlan.SRC_POLLI;
                    toCache(prompt, rs[0], rs[1], seed, img, src);
                }
            }
            if (src == null && !storyMode) {
                String q = StoryPlan.keywords(s, topicEn);
                if (!q.isEmpty() && wikimedia(q, img, credit)) src = StoryPlan.SRC_WIKI;
                else if (!q.isEmpty() && openverse(q, img, credit)) src = StoryPlan.SRC_OPENVERSE;
            }
            if (src != null) {
                s.img = img.getAbsolutePath();
                s.source = src;
                if (!credit[0].isEmpty() && credits.indexOf(credit[0]) < 0) credits.append(credit[0]).append('\n');
                if (src.startsWith("AI")) res.aiImages++; else res.photos++;
            } else {
                s.img = null;
                s.source = StoryPlan.SRC_CARTOON;
                res.cards++;
            }
            done++;
        }
        if (res.aiImages > 0) credits.append("AI चित्र: ").append(res.aiImages).append(" (Pollinations.ai / Gemini)\n");
    }

    /** Pollinations, one request at a time: waits for the free slot (Retry-After), 45 s per picture, retries with backoff. */
    private boolean pollinations(String prompt, int w, int h, int seed, File out, long deadline, int num, int total) throws InterruptedException {
        for (int attempt = 0; attempt < 4; attempt++) {
            long wait = polliNext - System.currentTimeMillis();
            if (wait > 0) {
                if (System.currentTimeMillis() + wait > deadline) return false;
                while (wait > 0) {
                    check();
                    p(-1, "⏳ मुफ़्त AI चित्र " + num + "/" + total + ": " + (wait + 999) / 1000 + " सेकंड में (मुफ़्त सेवा हर ~45 सेकंड 1 चित्र देती है)");
                    Thread.sleep(Math.min(1000, wait));
                    wait = polliNext - System.currentTimeMillis();
                }
            }
            if (System.currentTimeMillis() > deadline) return false;
            check();
            p(-1, "✨ AI चित्र " + num + "/" + total + " बन रहा है…");
            HttpURLConnection c = null;
            int code = 0;
            String ra = null, body = "";
            try {
                c = (HttpURLConnection) new URL(StoryPlan.pollinationsUrl(prompt, w, h, seed, polliKey != null)).openConnection();
                c.setConnectTimeout(10000);
                c.setReadTimeout(45000);
                c.setRequestProperty("User-Agent", "Mitra-Android/5.1");
                c.setRequestProperty("Referer", "https://github.com/mannukumarbank222-cmd/rang-studio");
                if (polliKey != null) c.setRequestProperty("Authorization", "Bearer " + polliKey);
                code = c.getResponseCode();
                ra = c.getHeaderField("Retry-After");
                String ct = c.getContentType();
                if (code == 200 && ct != null && ct.startsWith("image")) {
                    try (InputStream is = c.getInputStream(); FileOutputStream fo = new FileOutputStream(out)) {
                        byte[] b = new byte[16384];
                        int k, tot = 0;
                        while ((k = is.read(b)) > 0) { if (cancelled.get()) return false; tot += k; if (tot > (12 << 20)) break; fo.write(b, 0, k); }
                    }
                    polliNext = System.currentTimeMillis() + (polliKey != null ? 800 : 46000);
                    if (validImage(out)) return true;
                } else {
                    InputStream es = c.getErrorStream();
                    body = es == null ? "" : AiClient.readAll(es);
                }
            } catch (InterruptedException e) {
                throw e;
            } catch (Exception e) {
                code = -1; // timeout / network
            } finally {
                if (c != null) c.disconnect();
            }
            if ((code == 401 || code == 403) && polliKey != null) { polliKey = null; continue; } // bad key: free tier
            if (code == 402 || code == 429) {
                int sec = StoryPlan.retryAfter(ra, body);
                polliNext = System.currentTimeMillis() + (sec > 0 ? sec + 1 : 46) * 1000L;
                continue;
            }
            if (code == 400 || code == 404) return false;
            polliNext = Math.max(polliNext, System.currentTimeMillis() + 4000L * (attempt + 1)); // 5xx / timeout: back off
        }
        return false;
    }

    // ---- small on-disk cache (same prompt + size + seed → same picture, no second wait)
    private File cacheDir() { File d = new File(ctx.getFilesDir(), "imgcache"); d.mkdirs(); return d; }

    private static String sha1(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-1").digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format(Locale.ROOT, "%02x", b));
            return sb.toString();
        } catch (Exception e) { return Integer.toHexString(s.hashCode()); }
    }

    private String fromCache(String prompt, int w, int h, int seed, File out) {
        try {
            String k = sha1(prompt + "|" + w + "x" + h + "|" + seed);
            File f = new File(cacheDir(), k + ".jpg"), src = new File(cacheDir(), k + ".src");
            if (!f.exists() || !validImage(f)) return null;
            try (FileInputStream in = new FileInputStream(f); FileOutputStream os = new FileOutputStream(out)) { copy(in, os); }
            f.setLastModified(System.currentTimeMillis());
            String s = src.exists() ? new String(readAllBytes(src), "UTF-8").trim() : StoryPlan.SRC_POLLI;
            return s.isEmpty() ? StoryPlan.SRC_POLLI : s;
        } catch (Exception e) { return null; }
    }

    private void toCache(String prompt, int w, int h, int seed, File img, String source) {
        try {
            String k = sha1(prompt + "|" + w + "x" + h + "|" + seed);
            try (FileInputStream in = new FileInputStream(img); FileOutputStream os = new FileOutputStream(new File(cacheDir(), k + ".jpg"))) { copy(in, os); }
            try (FileOutputStream os = new FileOutputStream(new File(cacheDir(), k + ".src"))) { os.write(source.getBytes("UTF-8")); }
            File[] all = cacheDir().listFiles((d, n) -> n.endsWith(".jpg"));
            if (all != null && all.length > 80) {
                Arrays.sort(all, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
                for (int i = 0; i < all.length - 80; i++) { all[i].delete(); new File(all[i].getPath().replace(".jpg", ".src")).delete(); }
            }
        } catch (Exception ignored) { }
    }

    private static byte[] readAllBytes(File f) throws Exception {
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) { byte[] b = new byte[(int) r.length()]; r.readFully(b); return b; }
    }

    private boolean openverse(String q, File out, String[] credit) {
        try {
            String js = get("https://api.openverse.org/v1/images/?q=" + URLEncoder.encode(q, "UTF-8") + "&page_size=8&mature=false&license_type=commercial");
            JSONArray r = new JSONObject(js).optJSONArray("results");
            if (r == null) return false;
            for (int k = 0; k < r.length() && k < 5; k++) {
                JSONObject o = r.getJSONObject(k);
                String url = o.optString("url", "");
                if (url.isEmpty()) continue;
                if (download(url, out, 25000, 12 << 20) && validImage(out)) {
                    credit[0] = "“" + o.optString("title", "photo") + "” — " + o.optString("creator", "unknown") + " (" + o.optString("license", "cc").toUpperCase(Locale.ROOT)
                            + " " + o.optString("license_version", "") + ", Openverse) " + o.optString("foreign_landing_url", "");
                    return true;
                }
            }
        } catch (Exception ignored) { }
        return false;
    }

    private boolean wikimedia(String q, File out, String[] credit) {
        try {
            String js = get("https://commons.wikimedia.org/w/api.php?action=query&format=json&generator=search&gsrnamespace=6&gsrlimit=6&gsrsearch="
                    + URLEncoder.encode(q + " filetype:bitmap", "UTF-8") + "&prop=imageinfo&iiprop=url|extmetadata&iiurlwidth=1280");
            JSONObject pages = new JSONObject(js).optJSONObject("query");
            pages = pages == null ? null : pages.optJSONObject("pages");
            if (pages == null) return false;
            JSONArray names = pages.names();
            for (int k = 0; names != null && k < names.length(); k++) {
                JSONObject pg = pages.getJSONObject(names.getString(k));
                JSONArray ii = pg.optJSONArray("imageinfo");
                if (ii == null || ii.length() == 0) continue;
                JSONObject info = ii.getJSONObject(0);
                String url = info.optString("thumburl", info.optString("url", ""));
                if (url.isEmpty()) continue;
                if (download(url, out, 25000, 12 << 20) && validImage(out)) {
                    JSONObject md = info.optJSONObject("extmetadata");
                    String artist = md == null ? "" : stripHtml(md.optJSONObject("Artist") == null ? "" : md.optJSONObject("Artist").optString("value", ""));
                    String lic = md == null || md.optJSONObject("LicenseShortName") == null ? "" : md.optJSONObject("LicenseShortName").optString("value", "");
                    credit[0] = pg.optString("title", "Wikimedia Commons").replace("File:", "") + (artist.isEmpty() ? "" : " — " + artist)
                            + (lic.isEmpty() ? "" : " (" + lic + ")") + ", Wikimedia Commons";
                    return true;
                }
            }
        } catch (Exception ignored) { }
        return false;
    }

    /** Finds once whether this key has a Gemini model that returns images (free keys usually don't): silent fallback. */
    private String geminiModelForImages() {
        if (geminiImageModel != null) return geminiImageModel.isEmpty() ? null : geminiImageModel;
        geminiImageModel = "";
        try {
            String[] r = AiClient.request("GET", "https://generativelanguage.googleapis.com/v1beta/models?pageSize=200&key=" + URLEncoder.encode(key, "UTF-8"), null, 6000, 15000);
            if (Integer.parseInt(r[0]) != 200) return null;
            JSONArray ms = new JSONObject(r[1]).optJSONArray("models");
            String best = "";
            for (int i = 0; ms != null && i < ms.length(); i++) {
                JSONObject m = ms.getJSONObject(i);
                String name = m.optString("name", "").replace("models/", "");
                JSONArray how = m.optJSONArray("supportedGenerationMethods");
                if (!name.contains("gemini") || !name.contains("image") || how == null || !how.toString().contains("generateContent")) continue;
                if (best.isEmpty() || name.equals("gemini-2.5-flash-image") || (name.contains("flash") && !best.contains("flash"))) best = name;
            }
            geminiImageModel = best;
        } catch (Exception ignored) { }
        return geminiImageModel.isEmpty() ? null : geminiImageModel;
    }

    private boolean geminiImage(String prompt, File out) {
        String m = geminiModelForImages();
        if (m == null) { geminiImagesOff = true; return false; }
        try {
            JSONObject body = new JSONObject()
                    .put("contents", new JSONArray().put(new JSONObject().put("parts", new JSONArray().put(new JSONObject().put("text",
                            "Create one image (no text, no letters): " + prompt)))))
                    .put("generationConfig", new JSONObject().put("responseModalities", new JSONArray().put("TEXT").put("IMAGE")));
            String[] r = AiClient.request("POST", "https://generativelanguage.googleapis.com/v1beta/models/" + m + ":generateContent?key="
                    + URLEncoder.encode(key, "UTF-8"), body.toString(), 8000, 60000);
            int code = Integer.parseInt(r[0]);
            if (code == 429 || code == 403 || code == 404 || code == 400) { geminiImagesOff = true; return false; }
            if (code < 200 || code >= 300) return false;
            JSONArray c = new JSONObject(r[1]).optJSONArray("candidates");
            JSONObject content = c == null || c.length() == 0 ? null : c.getJSONObject(0).optJSONObject("content");
            JSONArray parts = content == null ? null : content.optJSONArray("parts");
            if (parts == null) return false;
            for (int i = 0; i < parts.length(); i++) {
                JSONObject p = parts.getJSONObject(i);
                JSONObject d = p.optJSONObject("inlineData");
                if (d == null) d = p.optJSONObject("inline_data");
                if (d == null) continue;
                byte[] bytes = B64.decode(d.optString("data", ""));
                try (FileOutputStream fo = new FileOutputStream(out)) { fo.write(bytes); }
                if (validImage(out)) return true;
            }
        } catch (Exception ignored) { }
        return false;
    }

    private static String stripHtml(String s) { return s.replaceAll("<[^>]*>", "").replaceAll("\\s+", " ").trim(); }

    private static boolean validImage(File f) {
        if (!f.exists() || f.length() < 2000) return false;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        return o.outWidth >= 200 && o.outHeight >= 200;
    }

    private static String get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(20000);
        c.setRequestProperty("User-Agent", "Mitra-Android/5.1 (video maker; contact mannukumarbank22@gmail.com)");
        InputStream is = c.getResponseCode() >= 400 ? c.getErrorStream() : c.getInputStream();
        return is == null ? "" : AiClient.readAll(is);
    }

    private boolean download(String url, File out, int timeoutMs, int maxBytes) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(10000);
            c.setReadTimeout(timeoutMs);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("User-Agent", "Mitra-Android/5.1 (video maker; contact mannukumarbank22@gmail.com)");
            if (c.getResponseCode() != 200) return false;
            String ct = c.getContentType();
            if (ct != null && !ct.startsWith("image")) return false;
            try (InputStream is = c.getInputStream(); FileOutputStream fo = new FileOutputStream(out)) {
                byte[] b = new byte[16384];
                int n, tot = 0;
                while ((n = is.read(b)) > 0) {
                    if (cancelled.get()) return false;
                    tot += n;
                    if (tot > maxBytes) return false;
                    fo.write(b, 0, n);
                }
            }
            return true;
        } catch (Exception e) {
            return false;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String firstWords(String s, int n) {
        String[] w = s.trim().split("\\s+");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < w.length && i < n; i++) { if (sb.length() > 0) sb.append(' '); sb.append(w[i]); }
        return sb.toString();
    }

    /** Text saved next to the video (Download/Mitra) for a YouTube description: title, characters, sources, credits. */
    private static String description(String topic, StoryPlan.Story st, Result r) {
        StringBuilder sb = new StringBuilder();
        sb.append(r.title).append("\n\n");
        if (st.story() && !st.chars.isEmpty()) {
            sb.append("किरदार: ");
            for (int i = 0; i < st.chars.size(); i++) { if (i > 0) sb.append(", "); sb.append(st.chars.get(i).name); }
            sb.append("\n");
        }
        sb.append("विषय: ").append(topic.length() > 200 ? topic.substring(0, 200) + "…" : topic).append("\n");
        int sec = (int) Math.round(r.seconds);
        sb.append("लंबाई: ").append(sec / 60).append(':').append(String.format(Locale.ROOT, "%02d", sec % 60)).append("\n\n");
        sb.append("चित्र: ").append(r.summary).append("\n").append(r.sources).append("\n");
        if (r.credits != null && !r.credits.isEmpty()) sb.append("\nस्रोत / क्रेडिट:\n").append(r.credits).append("\n");
        sb.append("\nमित्र ऐप से फ़ोन पर बनाया गया। आवाज़: फ़ोन का Text-to-Speech।\n");
        return sb.toString();
    }

    // ------------------------------------------------------------------ encoding
    private static final String VS = "attribute vec4 aPos; attribute vec2 aTex; uniform mat4 uM; varying vec2 v;"
            + "void main(){ gl_Position = uM * aPos; v = aTex; }";
    private static final String FS = "precision mediump float; varying vec2 v; uniform sampler2D s; uniform float uA;"
            + "void main(){ gl_FragColor = texture2D(s, v) * uA; }";

    private void encode(List<VideoPlan.Scene> sc, VideoPlan.Spec spec, String title, int rate, File pcm, File out, double totalSec) throws Exception {
        // --- audio first (fast): AAC samples kept in memory (~0.5 MB per minute)
        p(60, "🎵 आवाज़ एन्कोड कर रहा हूँ…");
        List<byte[]> aData = new ArrayList<>();
        List<MediaCodec.BufferInfo> aInfo = new ArrayList<>();
        MediaFormat aFmt = encodeAudio(pcm, rate, aData, aInfo);
        pcm.delete();

        int w = spec.w, h = spec.h;
        MediaCodec enc = null;
        MediaFormat vf = null;
        int[][] sizes = spec.vertical ? new int[][]{{w, h}, {544, 960}} : new int[][]{{w, h}, {960, 544}};
        for (int[] sz : sizes) {
            try {
                vf = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, sz[0], sz[1]);
                vf.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
                vf.setInteger(MediaFormat.KEY_BIT_RATE, sz[0] * sz[1] * 3);
                vf.setInteger(MediaFormat.KEY_FRAME_RATE, spec.fps);
                vf.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2);
                enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
                enc.configure(vf, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
                w = sz[0]; h = sz[1];
                break;
            } catch (Exception e) {
                if (enc != null) { try { enc.release(); } catch (Exception ignored) { } enc = null; }
            }
        }
        if (enc == null) throw new IllegalStateException("इस फ़ोन का वीडियो एन्कोडर शुरू नहीं हुआ।");
        Surface input = enc.createInputSurface();
        enc.start();

        MediaMuxer mux = new MediaMuxer(out.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        Gl gl = new Gl(input, w, h);
        int vTrack = -1, aTrack = -1;
        boolean muxing = false;
        int aNext = 0;
        MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
        int totalFrames = VideoPlan.frames(totalSec, spec.fps);
        int curScene = -1, nextLoaded = -1, curChunk = -2;
        int texA = gl.newTex(), texB = gl.newTex(), texO = gl.newTex();
        boolean titleShown = false;
        Bitmap overlay = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        List<StoryPlan.Sub> subs = new ArrayList<>();
        double[] start = new double[1];
        long encT0 = System.currentTimeMillis();
        int maxChars = spec.vertical ? 30 : 48;
        try {
            for (int f = 0; f <= totalFrames; f++) {
                check();
                boolean last = f == totalFrames;
                if (!last) {
                    double t = f / (double) spec.fps;
                    int si = VideoPlan.sceneAt(sc, t, start);
                    VideoPlan.Scene s = sc.get(si);
                    double ts = t - start[0];
                    if (si != curScene) {
                        if (si == nextLoaded) { int tmp = texA; texA = texB; texB = tmp; }
                        else gl.upload(texA, picture(s, si, w, h, title), true);
                        curScene = si;
                        nextLoaded = -1;
                        subs = StoryPlan.subs(s, story, maxChars);
                        curChunk = -2;
                    }
                    boolean hasNext = si + 1 < sc.size();
                    float fade = VideoPlan.fadeIn(ts, s.dur, hasNext);
                    if (fade > 0 && nextLoaded != si + 1) { gl.upload(texB, picture(sc.get(si + 1), si + 1, w, h, title), true); nextLoaded = si + 1; }
                    double tNarr = ts - VideoPlan.LEAD;
                    int ch = StoryPlan.subAt(subs, tNarr);
                    boolean showTitle = si == 0 && t < 2.6 && title != null && !title.isEmpty();
                    boolean animated = s.img == null || (fade > 0 && sc.get(si + 1).img == null);
                    // cartoon scenes: characters move, so the overlay is redrawn every 2nd frame (12 fps animation)
                    if (ch != curChunk || showTitle != titleShown || (animated && f % 2 == 0)) {
                        StoryPlan.Sub sub = ch >= 0 && ch < subs.size() ? subs.get(ch) : null;
                        overlay.eraseColor(Color.TRANSPARENT);
                        Canvas oc = new Canvas(overlay);
                        if (s.img == null) drawCast(oc, s, ts, w, h, spec.vertical, fade > 0 ? 1f - fade : 1f);
                        if (fade > 0 && sc.get(si + 1).img == null) drawCast(oc, sc.get(si + 1), 0, w, h, spec.vertical, fade);
                        drawOverlay(overlay, oc, sub, showTitle ? title : null, spec.vertical);
                        gl.upload(texO, overlay);
                        curChunk = ch;
                        titleShown = showTitle;
                    }
                    GLES20.glClearColor(0, 0, 0, 1);
                    GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
                    float[] kb = motion(si, ts / s.dur, s.img == null);
                    gl.draw(texA, kb[0], kb[1], kb[2], 1f);
                    if (fade > 0) {
                        float[] kb2 = motion(si + 1, 0, sc.get(si + 1).img == null);
                        gl.draw(texB, kb2[0], kb2[1], kb2[2], fade);
                    }
                    gl.draw(texO, 1f, 0f, 0f, 1f);
                    gl.swap(f * 1000000000L / spec.fps);
                    if (f % 12 == 0) {
                        double el = (System.currentTimeMillis() - encT0) / 1000.0;
                        if (t > 3) encodeFactor = el / t;
                        p(62 + (int) (36L * f / Math.max(1, totalFrames)), "🎬 वीडियो बना रहा हूँ… " + (int) t + "/" + (int) totalSec + " सेकंड"
                                + (t > 3 ? eta((totalSec - t) * encodeFactor) : ""));
                    }
                } else {
                    enc.signalEndOfInputStream();
                }
                // drain
                long drainUntil = System.currentTimeMillis() + 15000;
                while (true) {
                    int idx = enc.dequeueOutputBuffer(bi, last ? 10000 : 0);
                    if (idx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                        if (!last || System.currentTimeMillis() > drainUntil) break;
                        continue;
                    }
                    if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        vTrack = mux.addTrack(enc.getOutputFormat());
                        if (aFmt != null) aTrack = mux.addTrack(aFmt);
                        mux.start();
                        muxing = true;
                        continue;
                    }
                    if (idx < 0) continue;
                    ByteBuffer ob = enc.getOutputBuffer(idx);
                    if ((bi.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) bi.size = 0;
                    if (bi.size > 0 && muxing && ob != null) {
                        ob.position(bi.offset);
                        ob.limit(bi.offset + bi.size);
                        mux.writeSampleData(vTrack, ob, bi);
                        // interleave the audio up to this video time
                        while (aTrack >= 0 && aNext < aData.size() && aInfo.get(aNext).presentationTimeUs <= bi.presentationTimeUs) {
                            writeAudio(mux, aTrack, aData.get(aNext), aInfo.get(aNext));
                            aNext++;
                        }
                    }
                    boolean eos = (bi.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    enc.releaseOutputBuffer(idx, false);
                    if (eos) { last = false; break; }
                }
            }
            while (muxing && aTrack >= 0 && aNext < aData.size()) { writeAudio(mux, aTrack, aData.get(aNext), aInfo.get(aNext)); aNext++; }
        } finally {
            try { enc.stop(); } catch (Exception ignored) { }
            enc.release();
            gl.release();
            input.release();
            overlay.recycle();
            if (muxing) { try { mux.stop(); } catch (Exception ignored) { } }
            mux.release();
        }
        if (!muxing) throw new IllegalStateException("वीडियो एन्कोड नहीं हो पाया।");
    }


    private static void writeAudio(MediaMuxer mux, int track, byte[] d, MediaCodec.BufferInfo i) {
        ByteBuffer b = ByteBuffer.wrap(d);
        MediaCodec.BufferInfo x = new MediaCodec.BufferInfo();
        x.set(0, d.length, i.presentationTimeUs, i.flags);
        mux.writeSampleData(track, b, x);
    }

    private MediaFormat encodeAudio(File pcm, int rate, List<byte[]> data, List<MediaCodec.BufferInfo> info) throws Exception {
        MediaFormat f = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, 1);
        f.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
        f.setInteger(MediaFormat.KEY_BIT_RATE, 64000);
        f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384);
        MediaCodec c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
        c.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        c.start();
        MediaFormat outFmt = null;
        MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
        long samples = 0;
        boolean inputDone = false, outputDone = false;
        try (FileInputStream in = new FileInputStream(pcm)) {
            byte[] chunk = new byte[8192];
            while (!outputDone) {
                check();
                if (!inputDone) {
                    int ii = c.dequeueInputBuffer(10000);
                    if (ii >= 0) {
                        ByteBuffer ib = c.getInputBuffer(ii);
                        ib.clear();
                        int want = Math.min(chunk.length, ib.remaining());
                        int n = in.read(chunk, 0, want);
                        long pts = samples * 1000000L / rate;
                        if (n <= 0) {
                            c.queueInputBuffer(ii, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            ib.put(chunk, 0, n);
                            c.queueInputBuffer(ii, 0, n, pts, 0);
                            samples += n / 2;
                        }
                    }
                }
                int oi = c.dequeueOutputBuffer(bi, 10000);
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { outFmt = c.getOutputFormat(); continue; }
                if (oi < 0) continue;
                ByteBuffer ob = c.getOutputBuffer(oi);
                if ((bi.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && bi.size > 0 && ob != null) {
                    byte[] d = new byte[bi.size];
                    ob.position(bi.offset);
                    ob.get(d);
                    MediaCodec.BufferInfo copy = new MediaCodec.BufferInfo();
                    copy.set(0, bi.size, bi.presentationTimeUs, bi.flags & ~MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                    data.add(d);
                    info.add(copy);
                }
                if ((bi.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true;
                c.releaseOutputBuffer(oi, false);
            }
        } finally {
            try { c.stop(); } catch (Exception ignored) { }
            c.release();
        }
        return outFmt;
    }


    /** Ken-Burns on photos / AI pictures; a gentler camera drift on cartoon backgrounds so the characters stay grounded. */
    private static float[] motion(int idx, double p, boolean cartoon) {
        float[] kb = VideoPlan.kenBurns(idx, p);
        if (!cartoon) return kb;
        return new float[]{1f + (kb[0] - 1f) * 0.35f, kb[1] * 0.35f, kb[2] * 0.2f};
    }

    /** Scene picture scaled to cover the frame, or the scene's illustrated background (characters are drawn per frame). */
    private Bitmap picture(VideoPlan.Scene s, int i, int w, int h, String title) {
        Bitmap src = null;
        if (s.img != null) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(s.img, o);
            int sample = 1;
            while (o.outWidth / (sample * 2) >= w && o.outHeight / (sample * 2) >= h) sample *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            src = BitmapFactory.decodeFile(s.img, o);
            if (src == null) { s.img = null; s.source = StoryPlan.SRC_CARTOON; }
        }
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        if (src != null) {
            float k = Math.max(w / (float) src.getWidth(), h / (float) src.getHeight());
            float dw = src.getWidth() * k, dh = src.getHeight() * k;
            c.drawBitmap(src, null, new RectF((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2), p);
            src.recycle();
        } else {
            String kind = CartoonLayout.bgKind(s.setting.isEmpty() ? s.prompt + " " + s.text : s.setting);
            boolean night = "night".equals(s.time) || (s.time.isEmpty() && CartoonLayout.isNight(s.prompt + " " + s.text));
            CartoonRenderer.background(c, w, h, kind, night, i + 7);
        }
        return out;
    }

    /** The scene's characters at time ts: who speaks gets lip-sync from the narration loudness; everyone blinks and breathes. */
    private void drawCast(Canvas c, VideoPlan.Scene s, double ts, int w, int h, boolean vertical, float alpha) {
        StoryPlan.Story st = story;
        if (st == null) return;
        List<StoryPlan.Character> cast = StoryPlan.sceneChars(st, s);
        if (cast.isEmpty()) return;
        float[][] pl = CartoonLayout.place(cast.size(), w, h, vertical);
        double tNarr = ts - VideoPlan.LEAD;
        int li = StoryPlan.lineAt(s.lines, tNarr);
        String speaker = li >= 0 ? s.lines.get(li).who : null;
        if ("narrator".equals(speaker) && !st.story()) speaker = cast.get(0).id; // facts: the presenter speaks the narration
        int speakerIdx = -1;
        for (int k = 0; k < cast.size(); k++) if (cast.get(k).id.equals(speaker)) speakerIdx = k;
        boolean walking = s.action.contains("walk") || s.action.contains("run");
        if (alpha < 0.999f) c.saveLayerAlpha(new RectF(0, 0, w, h), (int) (alpha * 255));
        for (int k = 0; k < cast.size(); k++) {
            StoryPlan.Character ch = cast.get(k);
            CartoonRenderer.Pose p = new CartoonRenderer.Pose();
            p.t = (float) ts;
            p.speaking = k == speakerIdx;
            p.mouth = p.speaking ? CartoonLayout.mouth(s.env, tNarr) : 0f;
            p.eye = CartoonLayout.eyeOpen(ts, ch.seed() + k);
            p.bob = CartoonLayout.bob(ts, p.speaking, k);
            float[] wk = CartoonLayout.walk(ts, walking, k);
            p.legPhase = wk[1];
            p.mood = s.action;
            float x = pl[k][0] + wk[0] * w;
            if (cast.size() == 1) p.dir = 1;
            else if (speakerIdx >= 0 && speakerIdx != k) p.dir = pl[speakerIdx][0] > x ? 1 : -1;
            else p.dir = CartoonLayout.faceDir(x, w);
            CartoonRenderer.character(c, ch, x, pl[k][1], pl[k][2], p);
        }
        if (alpha < 0.999f) c.restore();
    }

    /** Subtitle box at the bottom (speaker's name in colour) and, in scene 1, the title at the top — drawn over what is already in the overlay. */
    private static void drawOverlay(Bitmap b, Canvas c, StoryPlan.Sub sub, String title, boolean vertical) {
        int w = b.getWidth(), h = b.getHeight();
        TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        tp.setColor(Color.WHITE);
        tp.setTypeface(Typeface.DEFAULT_BOLD);
        Paint box = new Paint(Paint.ANTI_ALIAS_FLAG);
        box.setColor(0xA6000000);
        if (sub != null && !sub.text.isEmpty()) {
            tp.setTextSize(vertical ? w * 0.056f : h * 0.055f);
            tp.setShadowLayer(4, 0, 2, 0xFF000000);
            int lw = (int) (w * (vertical ? 0.84f : 0.74f));
            CharSequence txt = sub.text;
            if (sub.who != null && !sub.who.isEmpty()) {
                SpannableStringBuilder sb = new SpannableStringBuilder(sub.who + ": " + sub.text);
                sb.setSpan(new ForegroundColorSpan(0xFFFFD54F), 0, sub.who.length() + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                txt = sb;
            }
            StaticLayout sl = new StaticLayout(txt, tp, lw, Layout.Alignment.ALIGN_CENTER, 1.1f, 0, false);
            float bottom = h * (vertical ? 0.84f : 0.93f);
            float top = bottom - sl.getHeight();
            float pad = tp.getTextSize() * 0.45f;
            c.drawRoundRect(new RectF((w - lw) / 2f - pad, top - pad, (w + lw) / 2f + pad, bottom + pad), pad * 1.4f, pad * 1.4f, box);
            c.save();
            c.translate((w - lw) / 2f, top);
            sl.draw(c);
            c.restore();
        }
        if (title != null) {
            tp.setTextSize(vertical ? w * 0.075f : h * 0.085f);
            tp.setColor(0xFFFFE0B2);
            int lw = (int) (w * 0.86f);
            StaticLayout sl = new StaticLayout(title, tp, lw, Layout.Alignment.ALIGN_CENTER, 1.05f, 0, false);
            float top = h * (vertical ? 0.10f : 0.06f);
            float pad = tp.getTextSize() * 0.4f;
            c.drawRoundRect(new RectF((w - lw) / 2f - pad, top - pad, (w + lw) / 2f + pad, top + sl.getHeight() + pad), pad * 1.4f, pad * 1.4f, box);
            c.save();
            c.translate((w - lw) / 2f, top);
            sl.draw(c);
            c.restore();
        }
    }

    /** Description text file → Download/Mitra (for the YouTube description). */
    private Uri saveText(String name, String text) throws Exception {
        byte[] data = text.getBytes("UTF-8");
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues v = new ContentValues();
            v.put(MediaStore.Downloads.DISPLAY_NAME, name);
            v.put(MediaStore.Downloads.MIME_TYPE, "text/plain");
            v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Mitra");
            Uri u = ctx.getContentResolver().insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v);
            if (u == null) return null;
            try (OutputStream os = ctx.getContentResolver().openOutputStream(u)) { os.write(data); }
            return u;
        }
        File d = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Mitra");
        d.mkdirs();
        File f = new File(d, name);
        try (FileOutputStream os = new FileOutputStream(f)) { os.write(data); }
        return Uri.fromFile(f);
    }

    // ------------------------------------------------------------------ saving
    private Uri save(File f, String name) throws Exception {
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues v = new ContentValues();
            v.put(MediaStore.Video.Media.DISPLAY_NAME, name);
            v.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
            v.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Mitra");
            v.put(MediaStore.Video.Media.IS_PENDING, 1);
            Uri u = ctx.getContentResolver().insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v);
            if (u == null) throw new IllegalStateException("गैलरी में सेव नहीं हो पाया।");
            try (OutputStream os = ctx.getContentResolver().openOutputStream(u); FileInputStream in = new FileInputStream(f)) {
                copy(in, os);
            }
            v.clear();
            v.put(MediaStore.Video.Media.IS_PENDING, 0);
            ctx.getContentResolver().update(u, v, null, null);
            return u;
        }
        File d = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "Mitra");
        d.mkdirs();
        File dst = new File(d, name);
        try (FileInputStream in = new FileInputStream(f); FileOutputStream os = new FileOutputStream(dst)) { copy(in, os); }
        ContentValues v = new ContentValues();
        v.put(MediaStore.Video.Media.DISPLAY_NAME, name);
        v.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
        v.put(MediaStore.Video.Media.DATA, dst.getAbsolutePath());
        return ctx.getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v);
    }

    private static void copy(InputStream in, OutputStream os) throws Exception {
        byte[] b = new byte[1 << 16];
        int n;
        while ((n = in.read(b)) > 0) os.write(b, 0, n);
    }

    static void deleteAll(File d) {
        File[] l = d.listFiles();
        if (l != null) for (File f : l) { if (f.isDirectory()) deleteAll(f); f.delete(); }
    }

    // ------------------------------------------------------------------ tiny GL helper
    private static final class Gl {
        private final EGLDisplay dpy;
        private final EGLContext ctx;
        private final EGLSurface surf;
        private final int prog, aPos, aTex, uM, uA;
        private final FloatBuffer quad;
        private final float[] m = new float[16];

        Gl(Surface s, int w, int h) {
            dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            int[] v = new int[2];
            EGL14.eglInitialize(dpy, v, 0, v, 1);
            int[] attr = {EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                    EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, 0x3142 /* EGL_RECORDABLE_ANDROID */, 1, EGL14.EGL_NONE};
            EGLConfig[] cfg = new EGLConfig[1];
            int[] num = new int[1];
            EGL14.eglChooseConfig(dpy, attr, 0, cfg, 0, 1, num, 0);
            if (num[0] == 0) throw new IllegalStateException("EGL config");
            ctx = EGL14.eglCreateContext(dpy, cfg[0], EGL14.EGL_NO_CONTEXT, new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
            surf = EGL14.eglCreateWindowSurface(dpy, cfg[0], s, new int[]{EGL14.EGL_NONE}, 0);
            EGL14.eglMakeCurrent(dpy, surf, surf, ctx);
            prog = program();
            aPos = GLES20.glGetAttribLocation(prog, "aPos");
            aTex = GLES20.glGetAttribLocation(prog, "aTex");
            uM = GLES20.glGetUniformLocation(prog, "uM");
            uA = GLES20.glGetUniformLocation(prog, "uA");
            float[] q = {-1, -1, 0, 1, 1, -1, 1, 1, -1, 1, 0, 0, 1, 1, 1, 0};
            quad = ByteBuffer.allocateDirect(q.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
            quad.put(q).position(0);
            GLES20.glViewport(0, 0, w, h);
            GLES20.glEnable(GLES20.GL_BLEND);
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        }

        private static int shader(int type, String src) {
            int s = GLES20.glCreateShader(type);
            GLES20.glShaderSource(s, src);
            GLES20.glCompileShader(s);
            return s;
        }

        private static int program() {
            int p = GLES20.glCreateProgram();
            GLES20.glAttachShader(p, shader(GLES20.GL_VERTEX_SHADER, VS));
            GLES20.glAttachShader(p, shader(GLES20.GL_FRAGMENT_SHADER, FS));
            GLES20.glLinkProgram(p);
            return p;
        }

        int newTex() {
            int[] t = new int[1];
            GLES20.glGenTextures(1, t, 0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0]);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            return t[0];
        }

        void upload(int tex, Bitmap b) { upload(tex, b, false); }

        void upload(int tex, Bitmap b, boolean recycle) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex);
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0);
            if (recycle) b.recycle();
        }

        void draw(int tex, float scale, float tx, float ty, float alpha) {
            GLES20.glUseProgram(prog);
            Matrix.setIdentityM(m, 0);
            Matrix.translateM(m, 0, tx, ty, 0);
            Matrix.scaleM(m, 0, scale, scale, 1);
            GLES20.glUniformMatrix4fv(uM, 1, false, m, 0);
            GLES20.glUniform1f(uA, alpha);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex);
            quad.position(0);
            GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 16, quad);
            GLES20.glEnableVertexAttribArray(aPos);
            quad.position(2);
            GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 16, quad);
            GLES20.glEnableVertexAttribArray(aTex);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        }

        void swap(long ptsNs) {
            EGLExt.eglPresentationTimeANDROID(dpy, surf, ptsNs);
            EGL14.eglSwapBuffers(dpy, surf);
        }

        void release() {
            EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            EGL14.eglDestroySurface(dpy, surf);
            EGL14.eglDestroyContext(dpy, ctx);
            EGL14.eglReleaseThread();
            EGL14.eglTerminate(dpy);
        }
    }
}
