package com.playrang.rangstudio;

import java.util.List;

/** v6.1 📞 call mode helpers (pure Java, unit tested): call clock, hang-up phrases, the summary line left in chat. */
final class CallLogic {
    private CallLogic() {}

    /** 20 s → "0:20", 725 s → "12:05", 3723 s → "1:02:03". */
    static String clock(long ms) {
        long s = Math.max(0, ms / 1000);
        long h = s / 3600, m = (s % 3600) / 60, r = s % 60;
        if (h > 0) return h + ":" + (m < 10 ? "0" : "") + m + ":" + (r < 10 ? "0" : "") + r;
        return m + ":" + (r < 10 ? "0" : "") + r;
    }

    static final String[] HANGUP = {"कॉल काटो", "कॉल काट दो", "कॉल कट करो", "कॉल बंद करो", "कॉल खत्म करो", "कॉल ख़त्म करो", "फ़ोन रखो", "फोन रखो",
            "फ़ोन रख दो", "फोन रख दो", "फ़ोन काटो", "फोन काटो", "call kato", "call kaat do", "call cut karo", "call band karo", "phone rakho", "hang up",
            "end call", "end the call", "cut the call"};

    /** "बस", "बाय", "कॉल काटो", "फ़ोन रखो" … ends the call. */
    static boolean isHangup(String raw) {
        if (raw == null) return false;
        if (Convo.isStop(raw)) return true;
        String t = CommandParser.norm(raw);
        String p = " " + t + " ";
        for (String h : HANGUP) if (p.contains(" " + CommandParser.fold(h) + " ")) return true;
        return false;
    }

    static String shorten(String s, int max) {
        if (s == null) return "";
        String t = TaskProgress.speakable(s).replace("\n", " ").replaceAll("\\s+", " ").trim();
        if (t.length() <= max) return t;
        int cut = t.lastIndexOf(' ', max - 1);
        if (cut < max / 2) cut = max - 1;
        return t.substring(0, cut).trim() + "…";
    }

    /**
     * "📞 कॉल · 0:20 — आपने पूछा “मेरा काम कितना हुआ?”, मैंने बताया “8 में से 5 चित्र बन गए…”" (+ how many more exchanges).
     * turns: {userText, replyText} in order.
     */
    static String summary(long durationMs, List<String[]> turns) {
        StringBuilder sb = new StringBuilder("📞 कॉल · ").append(clock(durationMs)).append(" — ");
        if (turns == null || turns.isEmpty()) return sb.append("कोई बात नहीं हुई।").toString();
        String[] first = turns.get(0);
        sb.append("आपने पूछा “").append(shorten(first[0], 50)).append("”");
        if (first.length > 1 && first[1] != null && !first[1].trim().isEmpty()) sb.append(", मैंने बताया “").append(shorten(first[1], 70)).append("”");
        if (turns.size() > 1) sb.append(" (+").append(turns.size() - 1).append(" और बातें)");
        return sb.append('।').toString();
    }
}
