package com.playrang.rangstudio;

import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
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
import android.text.StaticLayout;
import android.text.TextPaint;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * v5.0 on-device video maker: script (AI) → Hindi narration (phone TTS, synthesizeToFile) → one picture per scene
 * (Gemini image with the user's key, Pollinations AI images, Openverse / Wikimedia Commons photos — no keys needed —
 * or a generated title card) → MP4 rendered with OpenGL (Ken-Burns pan/zoom, cross-fades, burned-in Hindi subtitles)
 * and encoded with MediaCodec + MediaMuxer (H.264 + AAC, 720p), saved to Movies/Mitra. No ffmpeg. Runs on a worker
 * thread; {@link #cancel} stops it.
 */
final class VideoEngine {
    interface Progress { void on(int pct, String msg); }

    static final class Result { Uri uri; File file; String title; double seconds; String credits; int aiImages, photos, cards; }

    private final Context ctx;
    private final TextToSpeech tts;
    private final String key, model;
    private final Progress prog;
    final AtomicBoolean cancelled = new AtomicBoolean();
    private File dir;
    private boolean geminiImagesOff;

    VideoEngine(Context c, TextToSpeech tts, String geminiKey, String model, Progress p) {
        this.ctx = c.getApplicationContext();
        this.tts = tts;
        this.key = geminiKey == null ? "" : geminiKey.trim();
        this.model = model;
        this.prog = p;
    }

    void cancel() { cancelled.set(true); }

    private void check() throws InterruptedException { if (cancelled.get()) throw new InterruptedException("cancelled"); }

    private void p(int pct, String m) { if (prog != null) prog.on(pct, m); }

    Result make(String topic, boolean shortFmt, int minutes, boolean music, boolean aiImages) throws Exception {
        VideoPlan.Spec spec = VideoPlan.spec(shortFmt, minutes);
        dir = new File(ctx.getCacheDir(), "video");
        deleteAll(dir);
        dir.mkdirs();

        // 1) script
        p(2, "✍️ स्क्रिप्ट लिख रहा हूँ…");
        String title = topic;
        List<VideoPlan.Scene> scenes;
        if (VideoPlan.looksLikeScript(topic)) {
            scenes = VideoPlan.scenesFromText(topic, spec.vertical ? 110 : 220, "");
            title = scenes.isEmpty() ? "वीडियो" : firstWords(scenes.get(0).text, 6);
            addVisuals(scenes, topic);
        } else {
            scenes = new ArrayList<>();
            int batch = 12;
            StringBuilder soFar = new StringBuilder();
            for (int from = 0; from < spec.scenes; from += batch) {
                check();
                int count = Math.min(batch, spec.scenes - from);
                String reply = AiClient.complete(VideoPlan.SCRIPT_SYSTEM, VideoPlan.scriptPrompt(topic, spec, from, count, title, soFar.toString()),
                        key, model, null, true, 60000);
                List<VideoPlan.Scene> got = VideoPlan.parseScenes(reply);
                if (from == 0) { String t = VideoPlan.parseTitle(reply); if (!t.isEmpty()) title = t; }
                if (got.isEmpty()) break;
                scenes.addAll(got);
                for (VideoPlan.Scene s : got) { if (soFar.length() < 1500) soFar.append(firstWords(s.text, 12)).append(" … "); }
                p(2 + Math.min(6, (from + count) * 6 / spec.scenes), "✍️ स्क्रिप्ट लिख रहा हूँ… (" + scenes.size() + "/" + spec.scenes + " दृश्य)");
            }
            if (scenes.isEmpty()) {
                p(8, "AI से स्क्रिप्ट नहीं मिली — सरल वीडियो बना रहा हूँ।");
                scenes = VideoPlan.offlineScenes(topic);
            }
        }
        check();

        // 2) narration
        int n = scenes.size();
        int rate = 0;
        List<short[]> voice = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            check();
            p(8 + i * 22 / n, "🎙️ आवाज़ रिकॉर्ड कर रहा हूँ… (" + (i + 1) + "/" + n + ")");
            File wav = new File(dir, "s" + i + ".wav");
            short[] pcm = null;
            int[] sr = {0};
            if (synth(scenes.get(i).text, wav)) pcm = readWav(wav, sr);
            if (pcm == null) pcm = new short[0];
            if (rate == 0 && sr[0] > 0) rate = sr[0];
            if (rate > 0 && sr[0] > 0 && sr[0] != rate) pcm = resample(pcm, sr[0], rate);
            voice.add(pcm);
            wav.delete();
        }
        if (rate == 0) rate = 24000;
        for (int i = 0; i < n; i++) scenes.get(i).narr = voice.get(i).length / (double) rate;
        VideoPlan.fit(scenes, spec);
        while (voice.size() > scenes.size()) voice.remove(voice.size() - 1);
        n = scenes.size();
        check();

        // 3) pictures
        Result res = new Result();
        StringBuilder credits = new StringBuilder();
        for (int i = 0; i < n; i++) {
            check();
            p(30 + i * 28 / n, "🖼️ चित्र ला रहा हूँ… (" + (i + 1) + "/" + n + ")");
            VideoPlan.Scene s = scenes.get(i);
            File img = new File(dir, "i" + i + ".jpg");
            String[] credit = {""};
            int kind = fetchImage(VideoPlan.visualFor(s, topic), spec, i, aiImages, img, credit);
            if (kind > 0) {
                s.img = img.getAbsolutePath();
                if (!credit[0].isEmpty() && credits.indexOf(credit[0]) < 0) credits.append(credit[0]).append('\n');
                if (kind == 1) res.aiImages++; else res.photos++;
            } else res.cards++;
        }
        check();

        // 4) sound track
        p(59, "🎵 आवाज़ और संगीत मिला रहा हूँ…");
        double totalSec = VideoPlan.total(scenes);
        File pcmFile = new File(dir, "mix.pcm");
        mix(scenes, voice, rate, totalSec, music, pcmFile);
        voice.clear();
        check();

        // 5) encode
        File out = new File(dir, "out.mp4");
        encode(scenes, spec, title, rate, pcmFile, out, totalSec);
        check();

        // 6) save to Movies/Mitra
        p(99, "💾 गैलरी में सेव कर रहा हूँ…");
        res.title = title;
        res.seconds = totalSec;
        res.credits = credits.toString().trim();
        res.uri = save(out, VideoPlan.fileName(title));
        res.file = out;
        p(100, "✅ वीडियो तैयार!");
        return res;
    }

    // ------------------------------------------------------------------ narration
    private boolean synth(String text, File wav) throws InterruptedException {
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
            Locale loc = Locale.forLanguageTag(Lang.ttsForText(text, Lang.get("auto")));
            int r = tts.setLanguage(loc);
            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) tts.setLanguage(new Locale("hi", "IN"));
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
    /** @return 1 AI image, 2 photo, 0 none (title card) */
    private int fetchImage(String visual, VideoPlan.Spec s, int i, boolean ai, File out, String[] credit) {
        int w = s.w, h = s.h;
        if (ai) {
            if (!geminiImagesOff && key.length() > 10 && geminiImage(visual + (s.vertical ? ", vertical 9:16 composition" : ", wide 16:9 composition"), out)) return 1;
            if (pollinations(visual, w, h, i, out)) return 1;
            if (openverse(visual, out, credit)) return 2;
            if (wikimedia(visual, out, credit)) return 2;
        } else {
            if (openverse(visual, out, credit)) return 2;
            if (wikimedia(visual, out, credit)) return 2;
            if (pollinations(visual, w, h, i, out)) return 1;
        }
        return 0;
    }

    private boolean pollinations(String visual, int w, int h, int i, File out) {
        try {
            String url = "https://image.pollinations.ai/prompt/" + URLEncoder.encode(visual + ", high quality, detailed", "UTF-8").replace("+", "%20")
                    + "?width=" + w + "&height=" + h + "&nologo=true&private=true&seed=" + (1000 + i * 37);
            for (int attempt = 0; attempt < 2; attempt++) {
                if (download(url, out, 45000, 8 << 20) && validImage(out)) return true;
                Thread.sleep(2500);
            }
        } catch (Exception ignored) { }
        return false;
    }

    private boolean openverse(String visual, File out, String[] credit) {
        try {
            String q = keywords(visual);
            String js = get("https://api.openverse.org/v1/images/?q=" + URLEncoder.encode(q, "UTF-8") + "&page_size=8&mature=false&license_type=commercial");
            JSONArray r = new JSONObject(js).optJSONArray("results");
            if (r == null) return false;
            for (int k = 0; k < r.length() && k < 6; k++) {
                JSONObject o = r.getJSONObject(k);
                String url = o.optString("url", "");
                if (url.isEmpty()) continue;
                if (download(url, out, 20000, 12 << 20) && validImage(out)) {
                    credit[0] = "चित्र: “" + o.optString("title", "photo") + "” — " + o.optString("creator", "unknown") + " (" + o.optString("license", "cc").toUpperCase(Locale.ROOT)
                            + " " + o.optString("license_version", "") + ", via Openverse) " + o.optString("foreign_landing_url", "");
                    return true;
                }
            }
        } catch (Exception ignored) { }
        return false;
    }

    private boolean wikimedia(String visual, File out, String[] credit) {
        try {
            String q = keywords(visual);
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
                if (download(url, out, 20000, 12 << 20) && validImage(out)) {
                    JSONObject md = info.optJSONObject("extmetadata");
                    String artist = md == null ? "" : stripHtml(md.optJSONObject("Artist") == null ? "" : md.optJSONObject("Artist").optString("value", ""));
                    String lic = md == null || md.optJSONObject("LicenseShortName") == null ? "" : md.optJSONObject("LicenseShortName").optString("value", "");
                    credit[0] = "चित्र: " + pg.optString("title", "Wikimedia Commons").replace("File:", "") + (artist.isEmpty() ? "" : " — " + artist)
                            + (lic.isEmpty() ? "" : " (" + lic + ")") + ", Wikimedia Commons";
                    return true;
                }
            }
        } catch (Exception ignored) { }
        return false;
    }

    private boolean geminiImage(String visual, File out) {
        try {
            JSONObject body = new JSONObject()
                    .put("contents", new JSONArray().put(new JSONObject().put("parts", new JSONArray().put(new JSONObject().put("text",
                            "Create one photo-realistic or illustrated image (no text, no letters): " + visual)))))
                    .put("generationConfig", new JSONObject().put("responseModalities", new JSONArray().put("TEXT").put("IMAGE")));
            String[] r = AiClient.request("POST", "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash-image:generateContent?key="
                    + URLEncoder.encode(key, "UTF-8"), body.toString(), 8000, 60000);
            int code = Integer.parseInt(r[0]);
            if (code == 429 || code == 403 || code == 404 || code == 400) { geminiImagesOff = true; return false; }
            if (code < 200 || code >= 300) return false;
            JSONArray c = new JSONObject(r[1]).optJSONArray("candidates");
            JSONArray parts = c == null || c.length() == 0 ? null : c.getJSONObject(0).optJSONObject("content").optJSONArray("parts");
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

    private static String keywords(String v) {
        String t = v.replaceAll("(?i),?\\s*no text", "").replaceAll("[^\\p{L}\\p{N} ]", " ").trim();
        String[] w = t.split("\\s+");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < w.length && i < 5; i++) { if (sb.length() > 0) sb.append(' '); sb.append(w[i]); }
        return sb.toString();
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
        c.setReadTimeout(15000);
        c.setRequestProperty("User-Agent", "Mitra-Android/5.0 (video maker; contact mannukumarbank22@gmail.com)");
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
            c.setRequestProperty("User-Agent", "Mitra-Android/5.0 (video maker; contact mannukumarbank22@gmail.com)");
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

    /** For a user-written script: one AI call for English picture ideas; falls back to the topic words. */
    private void addVisuals(List<VideoPlan.Scene> scenes, String script) {
        StringBuilder p = new StringBuilder("For each numbered Hindi narration line give a short ENGLISH description of one fitting photo (no text in image). "
                + "Reply JSON: {\"visuals\":[\"...\",...]} in the same order.\n");
        for (int i = 0; i < scenes.size(); i++) p.append(i + 1).append(". ").append(scenes.get(i).text).append('\n');
        String r = AiClient.complete(VideoPlan.SCRIPT_SYSTEM, p.toString(), key, model, null, true, 40000);
        try {
            String t = r == null ? "" : r.replace("```json", "").replace("```", "");
            JSONArray a = new JSONObject(t.substring(t.indexOf('{'), t.lastIndexOf('}') + 1)).optJSONArray("visuals");
            for (int i = 0; a != null && i < scenes.size() && i < a.length(); i++) scenes.get(i).visual = a.optString(i, "");
        } catch (Exception ignored) { }
    }

    private static String firstWords(String s, int n) {
        String[] w = s.trim().split("\\s+");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < w.length && i < n; i++) { if (sb.length() > 0) sb.append(' '); sb.append(w[i]); }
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
        List<String> chunks = new ArrayList<>();
        double[] start = new double[1];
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
                        chunks = VideoPlan.chunks(s.text, spec.vertical ? 26 : 44);
                        curChunk = -2;
                    }
                    boolean hasNext = si + 1 < sc.size();
                    float fade = VideoPlan.fadeIn(ts, s.dur, hasNext);
                    if (fade > 0 && nextLoaded != si + 1) { gl.upload(texB, picture(sc.get(si + 1), si + 1, w, h, title), true); nextLoaded = si + 1; }
                    int ch = VideoPlan.chunkAt(chunks, ts, s.narr);
                    boolean showTitle = si == 0 && t < 2.6 && title != null && !title.isEmpty();
                    if (ch != curChunk || showTitle != titleShown) {
                        drawOverlay(overlay, ch >= 0 && ch < chunks.size() ? chunks.get(ch) : "", showTitle ? title : null, spec.vertical);
                        gl.upload(texO, overlay);
                        curChunk = ch;
                        titleShown = showTitle;
                    }
                    GLES20.glClearColor(0, 0, 0, 1);
                    GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
                    float[] kb = VideoPlan.kenBurns(si, ts / s.dur);
                    gl.draw(texA, kb[0], kb[1], kb[2], 1f);
                    if (fade > 0) {
                        float[] kb2 = VideoPlan.kenBurns(si + 1, 0);
                        gl.draw(texB, kb2[0], kb2[1], kb2[2], fade);
                    }
                    gl.draw(texO, 1f, 0f, 0f, 1f);
                    gl.swap(f * 1000000000L / spec.fps);
                    if (f % 12 == 0) p(62 + (int) (36L * f / Math.max(1, totalFrames)), "🎬 वीडियो बना रहा हूँ… " + (int) t + "/" + (int) totalSec + " सेकंड");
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

    /** Scene picture scaled to cover the frame, or a gradient title card. */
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
            int[][] pal = {{0xFFFF9933, 0xFFB23A48}, {0xFF1A73E8, 0xFF0B1F3A}, {0xFF138808, 0xFF0D3B2E}, {0xFF8E24AA, 0xFF311B92}, {0xFFF4511E, 0xFF3E2723}};
            int[] g = pal[i % pal.length];
            p.setShader(new LinearGradient(0, 0, w, h, g[0], g[1], Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p);
            p.setShader(null);
            TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            tp.setColor(Color.WHITE);
            tp.setTypeface(Typeface.DEFAULT_BOLD);
            tp.setTextSize(Math.min(w, h) * 0.075f);
            String txt = i == 0 && title != null ? title : firstWords(s.text, 10);
            StaticLayout sl = new StaticLayout(txt, tp, (int) (w * 0.8f), Layout.Alignment.ALIGN_CENTER, 1.1f, 0, false);
            c.save();
            c.translate(w * 0.1f, (h - sl.getHeight()) / 2f - h * 0.08f);
            sl.draw(c);
            c.restore();
        }
        return out;
    }

    /** Transparent frame with the subtitle box at the bottom and (scene 1) the title at the top. */
    private static void drawOverlay(Bitmap b, String sub, String title, boolean vertical) {
        b.eraseColor(Color.TRANSPARENT);
        Canvas c = new Canvas(b);
        int w = b.getWidth(), h = b.getHeight();
        TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        tp.setColor(Color.WHITE);
        tp.setTypeface(Typeface.DEFAULT_BOLD);
        Paint box = new Paint(Paint.ANTI_ALIAS_FLAG);
        box.setColor(0xA6000000);
        if (sub != null && !sub.isEmpty()) {
            tp.setTextSize(vertical ? w * 0.056f : h * 0.055f);
            tp.setShadowLayer(4, 0, 2, 0xFF000000);
            int lw = (int) (w * (vertical ? 0.84f : 0.74f));
            StaticLayout sl = new StaticLayout(sub, tp, lw, Layout.Alignment.ALIGN_CENTER, 1.1f, 0, false);
            float bottom = h * (vertical ? 0.80f : 0.90f);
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
            float top = h * (vertical ? 0.10f : 0.08f);
            float pad = tp.getTextSize() * 0.4f;
            c.drawRoundRect(new RectF((w - lw) / 2f - pad, top - pad, (w + lw) / 2f + pad, top + sl.getHeight() + pad), pad * 1.4f, pad * 1.4f, box);
            c.save();
            c.translate((w - lw) / 2f, top);
            sl.draw(c);
            c.restore();
        }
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
