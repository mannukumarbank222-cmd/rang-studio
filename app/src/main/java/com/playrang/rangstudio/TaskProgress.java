package com.playrang.rangstudio;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * v6.1 live task-progress registry (pure Java, unit tested). Every long job (a video: script, voices, pictures, music,
 * encoding) reports here, so the 📞 call screen and the normal chat can answer "मेरा काम कितना हुआ?" / "वीडियो कहाँ तक
 * पहुँचा?" instantly and offline, e.g. "8 में से 5 चित्र बन गए … 62% पूरा • 1 मिनट 20 सेकंड बीते • लगभग 2 मिनट बाकी".
 */
final class TaskProgress {
    private TaskProgress() {}

    static final int RUNNING = 0, DONE = 1, FAILED = 2, CANCELLED = 3, QUEUED = 4;

    static final class Task {
        final String id, kind;
        String title = "", stage = "", note = "", result = "";
        int stageNo, stageCount, pct, state = RUNNING;
        int done, total, done2, total2;
        String unit = "", verb = "", unit2 = "", verb2 = "";
        long startMs, endMs, etaAtMs;
        double etaSec = -1;

        Task(String id, String kind) { this.id = id; this.kind = kind == null ? "" : kind; }

        Task copy() {
            Task t = new Task(id, kind);
            t.title = title; t.stage = stage; t.note = note; t.result = result;
            t.stageNo = stageNo; t.stageCount = stageCount; t.pct = pct; t.state = state;
            t.done = done; t.total = total; t.done2 = done2; t.total2 = total2;
            t.unit = unit; t.verb = verb; t.unit2 = unit2; t.verb2 = verb2;
            t.startMs = startMs; t.endMs = endMs; t.etaAtMs = etaAtMs; t.etaSec = etaSec;
            return t;
        }

        boolean active() { return state == RUNNING || state == QUEUED; }
    }

    private static final List<Task> TASKS = new ArrayList<>();
    private static final List<Runnable> LISTENERS = new CopyOnWriteArrayList<>();
    private static int counter;
    static final int KEEP = 8;

    static void addListener(Runnable r) { if (r != null && !LISTENERS.contains(r)) LISTENERS.add(r); }
    static void removeListener(Runnable r) { LISTENERS.remove(r); }

    private static void changed() { for (Runnable r : LISTENERS) { try { r.run(); } catch (Throwable ignored) { } } }

    private static Task find(String id) {
        for (Task t : TASKS) if (t.id.equals(id)) return t;
        return null;
    }

    /** A new job; queued=true while it waits for an earlier one. */
    static String start(String kind, String title, long now, boolean queued) {
        Task t;
        synchronized (TASKS) {
            t = new Task(kind + "-" + (++counter), kind);
            t.title = title == null ? "" : title.trim();
            t.startMs = now;
            t.state = queued ? QUEUED : RUNNING;
            TASKS.add(t);
            while (TASKS.size() > KEEP) {
                int drop = -1;
                for (int i = 0; i < TASKS.size(); i++) if (!TASKS.get(i).active()) { drop = i; break; }
                if (drop < 0) break;
                TASKS.remove(drop);
            }
        }
        changed();
        return t.id;
    }

    /** A queued job begins now (its clock starts here). */
    static void begin(String id, long now) {
        synchronized (TASKS) { Task t = find(id); if (t == null) return; t.state = RUNNING; t.startMs = now; }
        changed();
    }

    static void title(String id, String title) {
        synchronized (TASKS) { Task t = find(id); if (t == null || title == null || title.trim().isEmpty()) return; t.title = title.trim(); }
        changed();
    }

    static void stage(String id, String stage, int no, int count) {
        synchronized (TASKS) {
            Task t = find(id);
            if (t == null) return;
            if (!stage.equals(t.stage)) { t.done = t.total = t.done2 = t.total2 = 0; t.unit = t.unit2 = t.verb = t.verb2 = ""; }
            t.stage = stage; t.stageNo = no; t.stageCount = count;
        }
        changed();
    }

    /** "8 में से 5 चित्र बन गए": done/total of a unit with its done-verb; a second count (e.g. voices) is optional. */
    static void counts(String id, int done, int total, String unit, String verb, int done2, int total2, String unit2, String verb2) {
        synchronized (TASKS) {
            Task t = find(id);
            if (t == null) return;
            t.done = done; t.total = total; t.unit = unit == null ? "" : unit; t.verb = verb == null ? "" : verb;
            t.done2 = done2; t.total2 = total2; t.unit2 = unit2 == null ? "" : unit2; t.verb2 = verb2 == null ? "" : verb2;
        }
        changed();
    }

    /** Percent (0-100), the job's own estimate of seconds left (<0 = unknown) and its latest status line. */
    static void progress(String id, int pct, double etaSec, String note, long now) {
        synchronized (TASKS) {
            Task t = find(id);
            if (t == null) return;
            if (pct >= 0) t.pct = Math.max(0, Math.min(100, pct));
            if (etaSec >= 0) { t.etaSec = etaSec; t.etaAtMs = now; }
            if (note != null) t.note = note;
        }
        changed();
    }

    static void finish(String id, int state, String result, long now) {
        synchronized (TASKS) {
            Task t = find(id);
            if (t == null) return;
            t.state = state; t.endMs = now; t.result = result == null ? "" : result;
            if (state == DONE) t.pct = 100;
        }
        changed();
    }

    static Task get(String id) { synchronized (TASKS) { Task t = find(id); return t == null ? null : t.copy(); } }

    static List<Task> snapshot() {
        List<Task> out = new ArrayList<>();
        synchronized (TASKS) { for (Task t : TASKS) out.add(t.copy()); }
        return out;
    }

    static List<Task> active() {
        List<Task> out = new ArrayList<>();
        for (Task t : snapshot()) if (t.active()) out.add(t);
        return out;
    }

    static boolean anyActive() { return !active().isEmpty(); }

    static void clear() { synchronized (TASKS) { TASKS.clear(); } changed(); }

    // ------------------------------------------------------------------ phrasing
    static String kindName(String kind) {
        if ("video".equals(kind)) return "वीडियो";
        if ("slideshow".equals(kind)) return "स्लाइडशो";
        return "काम";
    }

    /** 20 s → "20 सेकंड", 80 s → "1 मिनट 20 सेकंड", 120 s → "2 मिनट". */
    static String duration(long ms) {
        long s = Math.max(0, Math.round(ms / 1000.0));
        if (s < 60) return s + " सेकंड";
        long m = s / 60, r = s % 60;
        if (m >= 60) return (m / 60) + " घंटा " + (m % 60) + " मिनट";
        return m + " मिनट" + (r > 0 ? " " + r + " सेकंड" : "");
    }

    /** "लगभग 30 सेकंड" / "लगभग 2 मिनट" */
    static String etaText(double sec) {
        if (sec < 0) return "";
        if (sec < 55) return "लगभग " + Math.max(5, (int) (Math.ceil(sec / 5) * 5)) + " सेकंड";
        return "लगभग " + (int) Math.ceil(sec / 60.0) + " मिनट";
    }

    /** Seconds left now: the job's estimate minus the time since it gave it, else from percent and elapsed time. */
    static double etaLeft(Task t, long now) {
        if (t.state != RUNNING) return -1;
        if (t.etaSec >= 0) return Math.max(5, t.etaSec - (now - t.etaAtMs) / 1000.0);
        if (t.pct >= 5 && t.pct < 100) {
            double el = (now - t.startMs) / 1000.0;
            return Math.max(5, el * (100 - t.pct) / t.pct);
        }
        return -1;
    }

    /** "8 में से 5 चित्र बन गए", "सभी 14 आवाज़ें तैयार", "8 चित्र अभी बनने हैं". */
    static String countLine(int done, int total, String unit, String verb) {
        if (total <= 0 || unit == null || unit.isEmpty()) return "";
        String v = verb == null || verb.isEmpty() ? "हो गए" : verb;
        if (done >= total) return (total == 1 ? "" : "सभी ") + total + " " + unit + " " + v;
        if (done <= 0) return total + " " + unit + " अभी बाकी हैं";
        return total + " में से " + done + " " + unit + " " + v;
    }

    /** One status sentence for a task (shown and spoken). */
    static String describe(Task t, long now) {
        String what = kindName(t.kind) + (t.title.isEmpty() ? "" : " “" + t.title + "”");
        if (t.state == QUEUED) return "⏳ " + what + " कतार में है — पिछला काम पूरा होते ही शुरू होगा।";
        if (t.state == DONE) {
            long took = Math.max(0, t.endMs - t.startMs);
            return "✅ " + what + " बन गया — " + duration(took) + " लगे।" + (t.result.isEmpty() ? "" : " " + t.result);
        }
        if (t.state == FAILED) return "⚠️ " + what + " नहीं बन पाया" + (t.result.isEmpty() ? "।" : ": " + t.result);
        if (t.state == CANCELLED) return "⏹️ " + what + " बनाना रोक दिया गया।";
        StringBuilder sb = new StringBuilder("🎬 ").append(what).append(" बन रहा है");
        if (!t.stage.isEmpty()) {
            sb.append(" — अभी");
            if (t.stageNo > 0 && t.stageCount > 0) sb.append(" चरण ").append(t.stageNo).append('/').append(t.stageCount).append(':');
            sb.append(' ').append(t.stage);
        }
        sb.append('।');
        String c1 = countLine(t.done, t.total, t.unit, t.verb), c2 = countLine(t.done2, t.total2, t.unit2, t.verb2);
        if (!c1.isEmpty() || !c2.isEmpty()) {
            sb.append(' ').append(c1);
            if (!c1.isEmpty() && !c2.isEmpty()) sb.append(", ");
            sb.append(c2).append('।');
        }
        sb.append(' ').append(t.pct).append("% पूरा • ").append(duration(now - t.startMs)).append(" बीते");
        double left = etaLeft(t, now);
        if (left >= 0) sb.append(" • ").append(etaText(left)).append(" बाकी");
        sb.append('।');
        return sb.toString().replaceAll("\\s+", " ").trim();
    }

    // ------------------------------------------------------------------ status questions
    static final String[] TASK_W = {"काम", "kaam", "kam", "वीडियो", "विडियो", "video", "टास्क", "task", "जॉब", "job", "रील", "reel", "स्लाइडशो",
            "slideshow", "प्रोसेस", "process"};
    static final String[] STATUS_W = {"कितना", "कितनी", "कितने प्रतिशत", "kitna", "kitni", "कहाँ तक", "kahan tak", "kaha tak", "हुआ", "hua", "बना",
            "bana", "बनी", "बन गया", "ban gaya", "बन गई", "बन गयी", "बना क्या", "पूरा", "pura", "poora", "बाकी", "बाक़ी", "baki", "baaki", "बचा", "bacha",
            "कब तक", "kab tak", "कब", "kab", "स्टेटस", "status", "प्रोग्रेस", "progress", "अपडेट", "update", "चल रहा", "chal raha", "पहुँचा", "pahuncha",
            "pahucha", "हो गया", "ho gaya", "तैयार हुआ", "तैयार हो गया", "ready", "हाल", "बनेगा", "banega", "होगा", "लगेगा", "lagega"};
    static final String[] PHRASES = {"कितना बाकी", "कितना हुआ", "कहाँ तक पहुँचा", "कहाँ तक हुआ", "कितना समय और", "कितनी देर और", "कितना टाइम और",
            "कितना टाइम लगेगा", "कितनी देर लगेगी", "कितना समय लगेगा", "कब तक बनेगा", "कब तक होगा", "कब तक बन जाएगा", "स्टेटस बताओ", "प्रोग्रेस बताओ",
            "status batao", "progress batao", "kitna hua", "kitna baki", "kitna time lagega", "kab tak banega", "what is the status", "how much is done"};
    static final String[] IMPERATIVE = {"बनाओ", "बना दो", "बनादो", "बनाइए", "बनाइये", "बना दीजिए", "बनाना है", "banao", "bana do", "banaiye", "make", "create",
            "करो", "कर दो", "karo", "kar do", "शुरू करो", "चलाओ", "chalao", "भेजो", "bhejo", "रोको", "roko"};

    /** "मेरा काम कितना हुआ?", "वीडियो कहाँ तक पहुँचा?", "वीडियो बन गया क्या", "कितनी देर और लगेगी" — not "भजन वीडियो बनाओ". */
    static boolean isStatusQuestion(String raw) {
        String t = CommandParser.norm(raw);
        if (t.isEmpty()) return false;
        if (CommandParser.has(t, IMPERATIVE)) return false;
        String p = " " + t + " ";
        for (String ph : PHRASES) if (p.contains(" " + CommandParser.fold(ph) + " ")) return true;
        return CommandParser.has(t, TASK_W) && CommandParser.has(t, STATUS_W);
    }

    private static boolean asksTime(String raw) {
        String t = CommandParser.norm(raw);
        return CommandParser.has(t, "कब तक", "kab tak", "कितना समय", "कितनी देर", "कितना टाइम", "बाकी", "baki", "लगेगा", "लगेगी", "lagega", "देर");
    }

    /** The reply to a status question (works offline, instantly). */
    static String answer(String question, long now) {
        List<Task> all = snapshot();
        boolean video = CommandParser.has(CommandParser.norm(question), "वीडियो", "विडियो", "video", "रील", "reel", "स्लाइडशो", "slideshow");
        List<Task> act = new ArrayList<>();
        Task recent = null;
        for (Task t : all) {
            if (video && !("video".equals(t.kind) || "slideshow".equals(t.kind))) continue;
            if (t.active()) act.add(t);
            else if (recent == null || t.endMs > recent.endMs) recent = t;
        }
        if (act.isEmpty()) {
            if (recent != null && now - recent.endMs < 60 * 60000L) return describe(recent, now);
            return video ? "अभी कोई वीडियो नहीं बन रहा। कहिए, जैसे “ताजमहल पर वीडियो बनाओ” — मैं तुरंत शुरू कर दूँगा।"
                    : "अभी कोई लंबा काम नहीं चल रहा। कोई वीडियो बनवाना हो तो बस कहिए।";
        }
        StringBuilder sb = new StringBuilder();
        if (asksTime(question)) {
            Task first = null;
            for (Task t : act) if (t.state == RUNNING) { first = t; break; }
            double left = first == null ? -1 : etaLeft(first, now);
            if (left >= 0) sb.append(etaText(left)).append(" और लगेंगे। ");
        }
        for (int i = 0; i < act.size(); i++) { if (i > 0) sb.append('\n'); sb.append(describe(act.get(i), now)); }
        if (recent != null && now - recent.endMs < 10 * 60000L) sb.append('\n').append(describe(recent, now));
        return sb.toString().trim();
    }

    /** For the AI system prompt, so a free-form question about the work is answered with the real numbers. */
    static String aiLine(long now) {
        List<Task> act = active();
        if (act.isEmpty()) return "";
        StringBuilder sb = new StringBuilder("ऐप में अभी चल रहे काम (यूज़र पूछे तो यही असली स्थिति बताओ): ");
        for (Task t : act) sb.append(speakable(describe(t, now))).append(' ');
        return sb.toString().trim();
    }

    /** Text for speech: emoji and symbols removed, "•" read as a pause. */
    static String speakable(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            boolean emoji = cp >= 0x1F000 || (cp >= 0x2190 && cp <= 0x2BFF && cp != 0x2022) || cp == 0xFE0F || cp == 0x200D;
            if (cp == 0x2022) { b.append(", "); continue; }
            if (!emoji) b.appendCodePoint(cp);
        }
        return b.toString().replace("“", "").replace("”", "").replaceAll("\\s+,", ",").replaceAll("\\s+", " ").trim();
    }
}
