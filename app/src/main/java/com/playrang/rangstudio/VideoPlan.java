package com.playrang.rangstudio;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * v5.0 "वीडियो बनाओ" — the pure-Java half (unit tested): formats, the script prompt and its parsing, scene timing
 * (narration + pause, Short kept within 15-60 s, Long 2-10 min), subtitle chunks and their timing, Ken-Burns pan/zoom
 * and cross-fade. {@link VideoEngine} turns this into an MP4 on the phone.
 */
final class VideoPlan {
    private VideoPlan() {}

    static final double TRANSITION = 0.5;      // cross-fade seconds
    static final double PAUSE = 0.6;           // silence after each scene's narration
    static final double LEAD = 0.25;           // narration starts this long after the scene starts
    static final double MIN_SCENE = 2.8;

    static final class Spec {
        boolean vertical;
        boolean shortLen;   // v6.1: 15-60 s (any aspect); otherwise minutes
        int w, h, fps;
        int minSec, maxSec, targetSec, scenes, wordsPerScene;
    }

    static final class Scene {
        String text = "", visual = "";
        double narr;        // narration length (s)
        double dur;         // scene length (s)
        String img;         // image file path, null → generated title card
        String credit = ""; // image credit line (Openverse / Wikimedia)
        // v5.1 story mode
        List<StoryPlan.Line> lines = new ArrayList<>(); // who says what (narrator + characters); text = all lines joined
        List<String> chars = new ArrayList<>();          // ids of the characters in this scene
        String setting = "", time = "", action = "", prompt = "", search = "";
        String source = "";  // where the picture came from: StoryPlan.SRC_*
        float[] env;         // narration loudness, StoryPlan.ENV_HZ values per second (lip-sync)
        Scene() { }
        Scene(String text, String visual) { this.text = text == null ? "" : text.trim(); this.visual = visual == null ? "" : visual.trim(); }
    }

    /** Short: 720x1280 (9:16), 15-60 s. Long: 1280x720 (16:9), minutes 2-10. */
    static Spec spec(boolean shortFmt, int minutes) { return spec(shortFmt, shortFmt ? 0 : Math.max(2, minutes), false); }

    /**
     * v6.1: aspect and length chosen separately — 9:16 (720x1280, Shorts/Reels) or 16:9 (1280x720, YouTube); minutes <= 1 means
     * a short 15-60 s video, otherwise 2-10 minutes. quick = a tiny 3-scene ~15 s video (emulator smoke tests only).
     */
    static Spec spec(boolean vertical, int minutes, boolean quick) {
        Spec s = spec0(minutes <= 1, Math.max(2, minutes));
        s.vertical = vertical;
        s.w = vertical ? 720 : 1280;
        s.h = vertical ? 1280 : 720;
        if (quick) { s.minSec = 10; s.maxSec = 30; s.targetSec = 15; s.scenes = 3; s.wordsPerScene = 10; s.shortLen = true; }
        return s;
    }

    private static Spec spec0(boolean shortFmt, int minutes) {
        Spec s = new Spec();
        s.shortLen = shortFmt;
        s.vertical = shortFmt;
        s.fps = 24;
        if (shortFmt) {
            s.w = 720; s.h = 1280;
            s.minSec = 15; s.maxSec = 60; s.targetSec = 45;
            s.scenes = 7; s.wordsPerScene = 14;
        } else {
            int m = Math.max(2, Math.min(10, minutes));
            s.w = 1280; s.h = 720;
            s.minSec = 120; s.maxSec = 600; s.targetSec = m * 60;
            s.scenes = Math.max(10, Math.round(s.targetSec / 13f));
            s.wordsPerScene = 28;
        }
        return s;
    }

    static final String SCRIPT_SYSTEM =
            "You write narration scripts for Hindi videos made automatically on a phone. "
            + "Write simple, engaging, factual spoken Hindi (Devanagari; common English words may stay in English). "
            + "No markdown. Reply with ONE JSON object only.";

    /** Prompt for one batch of scenes (long videos are written in batches of up to 12 scenes). */
    static String scriptPrompt(String topic, Spec s, int from, int count, String title, String soFar) {
        StringBuilder p = new StringBuilder();
        p.append("Topic / idea from the user: ").append(topic).append('\n');
        p.append(s.vertical ? "Format: SHORT vertical video (9:16), about " : "Format: LONG horizontal video (16:9), about ")
                .append(s.targetSec).append(" seconds in total, ").append(s.scenes).append(" scenes.\n");
        if (from > 0) {
            p.append("Title: ").append(title).append('\n');
            p.append("Scenes ").append(1).append('-').append(from).append(" are already written; the story so far: ").append(soFar).append('\n');
            p.append("Now write the NEXT ").append(count).append(" scenes (scene ").append(from + 1).append(" onward) — continue, do not repeat")
                    .append(from + count >= s.scenes ? ", and end the video with a short closing line." : ".").append('\n');
        } else {
            p.append("Write the first ").append(count).append(" scenes").append(count >= s.scenes ? " (the whole video), start with a hook and end with a short closing line." : ".").append('\n');
        }
        p.append("Each scene: \"text\" = Hindi narration of about ").append(s.wordsPerScene).append(" words; \"visual\" = a short ENGLISH description of one photo/illustration that fits it (no text or letters in the image).\n");
        p.append("JSON: {\"title\":\"short Hindi title\",\"scenes\":[{\"text\":\"...\",\"visual\":\"...\"}]}");
        return p.toString();
    }

    static String parseTitle(String reply) {
        JSONObject o = obj(reply);
        return o == null ? "" : o.optString("title", "").trim();
    }

    /** Scenes from the AI reply; tolerant of ```json fences, a bare array, or "narration"/"image" key names. */
    static List<Scene> parseScenes(String reply) {
        List<Scene> out = new ArrayList<>();
        if (reply == null) return out;
        JSONArray arr = null;
        JSONObject o = obj(reply);
        if (o != null) arr = o.optJSONArray("scenes");
        if (arr == null) {
            int a = reply.indexOf('['), b = reply.lastIndexOf(']');
            if (a >= 0 && b > a) try { arr = new JSONArray(reply.substring(a, b + 1)); } catch (Exception ignored) { }
        }
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject sc = arr.optJSONObject(i);
            if (sc == null) {
                String t = arr.optString(i, "");
                if (!t.trim().isEmpty()) out.add(new Scene(t, ""));
                continue;
            }
            String text = first(sc, "text", "narration", "voiceover", "line", "hindi");
            String vis = first(sc, "visual", "image", "prompt", "image_prompt", "scene");
            if (!text.trim().isEmpty()) out.add(new Scene(clean(text), vis));
        }
        return out;
    }

    private static String first(JSONObject o, String... keys) {
        for (String k : keys) if (o.has(k)) return o.optString(k, "");
        return "";
    }

    private static JSONObject obj(String reply) {
        if (reply == null) return null;
        String t = reply.replace("```json", "").replace("```", "").trim();
        int a = t.indexOf('{'), b = t.lastIndexOf('}');
        if (a < 0 || b <= a) return null;
        try { return new JSONObject(t.substring(a, b + 1)); } catch (Exception e) { return null; }
    }

    static String clean(String s) {
        return s.replace("**", "").replace("*", "").replaceAll("\\s+", " ").trim();
    }

    /** The user typed/spoke a whole script (several sentences): use it as is. */
    static boolean looksLikeScript(String s) {
        if (s == null) return false;
        String t = s.trim();
        int sentences = t.split("[।.!?]+\\s*").length;
        return t.length() > 220 && sentences >= 3;
    }

    /** Splits a script (or any text) into scenes of about maxChars each, at sentence ends. */
    static List<Scene> scenesFromText(String text, int maxChars, String visual) {
        List<Scene> out = new ArrayList<>();
        if (text == null) return out;
        String[] sent = text.trim().split("(?<=[।.!?])\\s+");
        StringBuilder cur = new StringBuilder();
        for (String s : sent) {
            if (s.trim().isEmpty()) continue;
            if (cur.length() > 0 && cur.length() + s.length() > maxChars) { out.add(new Scene(cur.toString(), visual)); cur.setLength(0); }
            if (cur.length() > 0) cur.append(' ');
            cur.append(s.trim());
        }
        if (cur.length() > 0) out.add(new Scene(cur.toString(), visual));
        return out;
    }

    /** Very simple offline script when no AI answered: a title card plus the topic. */
    static List<Scene> offlineScenes(String topic) {
        List<Scene> out = new ArrayList<>();
        out.add(new Scene(topic, topic));
        out.add(new Scene("यह वीडियो मित्र अस्त्र ने आपके लिए बनाया है। इंटरनेट मिलने पर और भी जानकारी वाला वीडियो बनाइए।", topic));
        return out;
    }

    // ------------------------------------------------------------------ timing
    static double sceneDur(double narrSec) { return Math.max(MIN_SCENE, LEAD + narrSec + PAUSE); }

    static double total(List<Scene> sc) {
        double t = 0;
        for (Scene s : sc) t += s.dur;
        return t;
    }

    /** Sets scene lengths from narration, trims to the format's maximum and stretches a too-short Short to its minimum. */
    static void fit(List<Scene> sc, Spec s) {
        for (Scene x : sc) x.dur = sceneDur(x.narr);
        while (sc.size() > 1 && total(sc) > s.maxSec + 0.01) sc.remove(sc.size() - 1);
        if (!sc.isEmpty() && total(sc) > s.maxSec) sc.get(0).dur = s.maxSec; // one very long scene: cut
        double t = total(sc);
        if (s.shortLen && t < s.minSec && t > 0) {
            double k = s.minSec / t;
            for (Scene x : sc) x.dur *= k;
        }
    }

    /** Index of the scene playing at time t (seconds), and its start in start[0]. */
    static int sceneAt(List<Scene> sc, double t, double[] start) {
        double acc = 0;
        for (int i = 0; i < sc.size(); i++) {
            if (t < acc + sc.get(i).dur || i == sc.size() - 1) { if (start != null) start[0] = acc; return i; }
            acc += sc.get(i).dur;
        }
        if (start != null) start[0] = 0;
        return 0;
    }

    static int frames(double sec, int fps) { return (int) Math.ceil(sec * fps); }

    // ------------------------------------------------------------------ subtitles
    /** Word-wraps narration into subtitle chunks of at most maxChars (never splits a word). */
    static List<String> chunks(String text, int maxChars) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        StringBuilder cur = new StringBuilder();
        for (String w : text.trim().split("\\s+")) {
            if (w.isEmpty()) continue;
            if (cur.length() > 0 && cur.length() + 1 + w.length() > maxChars) { out.add(cur.toString()); cur.setLength(0); }
            if (cur.length() > 0) cur.append(' ');
            cur.append(w);
            if (w.endsWith("।") || w.endsWith(".") || w.endsWith("?") || w.endsWith("!")) {
                if (cur.length() > maxChars / 2) { out.add(cur.toString()); cur.setLength(0); }
            }
        }
        if (cur.length() > 0) out.add(cur.toString());
        return out;
    }

    /** Which chunk is being spoken at tInScene: proportional to characters across the narration time. -1 = none. */
    static int chunkAt(List<String> chunks, double tInScene, double narrSec) {
        if (chunks.isEmpty()) return -1;
        double t = tInScene - LEAD;
        if (t < 0) return 0;
        if (narrSec <= 0 || t >= narrSec) return chunks.size() - 1;
        int total = 0;
        for (String c : chunks) total += c.length() + 1;
        double pos = t / narrSec * total;
        int acc = 0;
        for (int i = 0; i < chunks.size(); i++) {
            acc += chunks.get(i).length() + 1;
            if (pos < acc) return i;
        }
        return chunks.size() - 1;
    }

    // ------------------------------------------------------------------ motion
    /**
     * Ken-Burns for scene idx at progress p (0..1): {scale, tx, ty} in normalized device units. Alternates zoom-in /
     * zoom-out and pan direction so consecutive scenes feel different; the image always covers the frame.
     */
    static float[] kenBurns(int idx, double p) {
        p = Math.max(0, Math.min(1, p));
        double e = p * p * (3 - 2 * p); // smoothstep
        boolean in = idx % 2 == 0;
        double s = in ? 1.0 + 0.14 * e : 1.14 - 0.14 * e;
        double room = s - 1.0;               // how far the quad may move and still cover
        double dir = (idx / 2) % 2 == 0 ? 1 : -1;
        double tx = dir * room * 0.6 * (e - 0.5);
        double ty = (idx % 3 == 0 ? 1 : -1) * room * 0.3 * (e - 0.5);
        return new float[]{(float) s, (float) tx, (float) ty};
    }

    /** Opacity of the NEXT scene while cross-fading at the end of this one (0 when not fading). */
    static float fadeIn(double tInScene, double dur, boolean hasNext) {
        if (!hasNext) return 0f;
        double start = dur - TRANSITION;
        if (tInScene <= start) return 0f;
        return (float) Math.min(1.0, (tInScene - start) / TRANSITION);
    }

    static String fileName(String title) {
        String t = title == null ? "" : title.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "").trim();
        if (t.length() > 40) t = t.substring(0, 40).trim();
        if (t.isEmpty()) t = "video";
        return "Mitra_" + t.replace(' ', '_') + "_" + Long.toString(System.currentTimeMillis() / 1000, 36) + ".mp4";
    }

    static String visualFor(Scene s, String topic) {
        String v = s.visual == null || s.visual.trim().isEmpty() ? topic : s.visual;
        return v.toLowerCase(Locale.ROOT).contains("no text") ? v : v + ", no text";
    }
    // ------------------------------------------------------------------ v6.0 speed helpers (pure, unit tested)
    /** Planner batches {from, count}: the first batch fixes title + characters, the rest can be written in parallel. */
    static List<int[]> batches(int scenes, int size) {
        List<int[]> out = new ArrayList<>();
        if (scenes <= 0 || size <= 0) return out;
        for (int from = 0; from < scenes; from += size) out.add(new int[]{from, Math.min(size, scenes - from)});
        return out;
    }

    /** 125000 ms → "2:05". */
    static String clock(long ms) {
        long s = Math.max(0, Math.round(ms / 1000.0));
        return (s / 60) + ":" + (s % 60 < 10 ? "0" : "") + (s % 60);
    }

    /** "⏱️ कुल 2:31 — कहानी 0:12 • आवाज़ 0:25 • …" (stages with 0 ms are left out). */
    static String timing(String[] names, long[] ms, long totalMs) {
        StringBuilder sb = new StringBuilder("⏱️ कुल ").append(clock(totalMs));
        boolean first = true;
        for (int i = 0; i < names.length && i < ms.length; i++) {
            if (ms[i] <= 0) continue;
            sb.append(first ? " — " : " • ").append(names[i]).append(' ').append(clock(ms[i]));
            first = false;
        }
        return sb.toString();
    }

    /** One progress value while voices and pictures are made at the same time (8 % … 58 %). */
    static int combinedPct(int voiceDone, int voiceTotal, int picDone, int picTotal) {
        double v = voiceTotal <= 0 ? 1 : Math.min(1, voiceDone / (double) voiceTotal);
        double p = picTotal <= 0 ? 1 : Math.min(1, picDone / (double) picTotal);
        return 8 + (int) Math.round(50 * (0.35 * v + 0.65 * p));
    }

    /** Silence used when the phone voice could not speak a line, so its subtitle still stays on screen long enough (s). */
    static double silenceFor(String text) {
        int n = text == null ? 0 : text.trim().length();
        return Math.max(1.2, Math.min(12, n * 0.065));
    }
}
