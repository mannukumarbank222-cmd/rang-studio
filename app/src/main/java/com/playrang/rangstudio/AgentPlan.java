package com.playrang.rangstudio;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * v5.0 phone agent — the pure-Java half (unit tested): how a screen is described to the AI, the planner instructions,
 * parsing the AI's next step, and the safety checks (confirm before sending / paying / deleting, never type a
 * password, PIN or OTP). {@link Agent} runs the loop and {@link AgentService} touches the screen.
 */
final class AgentPlan {
    private AgentPlan() {}

    static final int MAX_STEPS = 15;
    static final int MAX_NODES = 70;

    /** One on-screen element (from the accessibility tree). */
    static final class Node {
        int id;
        String cls = "", text = "", desc = "", viewId = "", hint = "";
        boolean clickable, editable, scrollable, checkable, checked, password, selected, enabled = true;
        int l, t, r, b;

        Node() { }

        Node(int id, String cls, String text, String desc, boolean clickable) {
            this.id = id; this.cls = cls == null ? "" : cls; this.text = text == null ? "" : text; this.desc = desc == null ? "" : desc;
            this.clickable = clickable;
        }

        String label() {
            String s = !text.isEmpty() ? text : !desc.isEmpty() ? desc : !hint.isEmpty() ? hint : "";
            if (s.isEmpty() && !viewId.isEmpty()) s = viewId.substring(viewId.indexOf('/') + 1).replace('_', ' ');
            return s;
        }

        String kind() {
            String c = cls.substring(cls.lastIndexOf('.') + 1);
            if (editable) return "Input";
            if (checkable) return c.contains("Switch") ? "Switch" : "Check";
            if (c.contains("Button") || c.contains("ImageView") && clickable) return "Button";
            if (scrollable) return "List";
            return clickable ? "Item" : "Text";
        }

        int cx() { return (l + r) / 2; }
        int cy() { return (t + b) / 2; }
    }

    /** The AI's next step. */
    static final class Step {
        String action = "";   // tap, long_press, type, enter, scroll, back, home, open_app, open_url, wait, done, fail, tap_xy
        int id = -1;
        String text = "", dir = "down", app = "", say = "", url = "";
        int x = -1, y = -1;    // tap_xy: 0..1000 of the screen
        boolean valid() { return !action.isEmpty(); }
        @Override public String toString() { return action + (id >= 0 ? " #" + id : "") + (text.isEmpty() ? "" : " \"" + text + "\""); }
    }

    static final String SYSTEM =
            "You are Mitra's phone agent. You operate an Android phone for the user, one step at a time, like a careful human.\n"
            + "Each turn you get the user's GOAL, the steps done so far, and the CURRENT SCREEN as a numbered list of elements:\n"
            + "  [id] Kind \"label\" flags   (flags: click, edit, scroll, on/off, selected, password, disabled)\n"
            + "Reply with ONE JSON object only, no other text:\n"
            + "{\"action\":\"tap\",\"id\":12,\"say\":\"...\"}\n"
            + "actions: tap(id) | long_press(id) | type(id,text) - types into an Input (replaces its text) | enter - presses the keyboard's enter/search |\n"
            + "scroll(dir: down/up/left/right) | back | home | open_app(app: app name) | open_url(url: https://… opens it in the browser) | wait - screen still loading |\n"
            + "tap_xy(x,y in 0-1000 of the screen; only when there is a screenshot and no matching element) |\n"
            + "done(say: short Hindi summary of what you did) | fail(say: short Hindi reason).\n"
            + "\"say\" is a very short Hindi phrase of what you are doing (shown to the user).\n"
            + "Rules: Prefer element ids. To start, open_app the right app if it is not already open; for a website use open_url (or the browser's address bar). "
            + "Use the app's or site's search box to find things. Elements marked @top / @bottom are toolbars / bottom bars. "
            + "When a screenshot is attached, use it to understand pictures, icons and web pages; tap_xy only when no element matches. "
            + "Never tap digits on a UPI PIN / password keypad: answer fail and ask the user to enter it. "
            + "Do not repeat a step that did not change the screen more than twice; try another way (scroll, back, another element). "
            + "When the goal is fully reached, answer done. Never type passwords, PINs, OTPs or card numbers — answer fail and ask the user to do that part. "
            + "Sending a message, posting, paying, buying, deleting: just tap the button; the app asks the user to confirm before it happens. "
            + "Write message text exactly as the user asked (their language and words).";

    /**
     * Screen as compact text for the AI: reading order, one line per useful element, duplicates and empty decorations
     * dropped, toolbars marked @top / @bottom, long texts cut, and a note when the page is mostly a web view / picture.
     */
    static String describe(String pkg, List<Node> nodes, int maxChars) {
        StringBuilder sb = new StringBuilder();
        sb.append("App: ").append(pkg == null ? "?" : pkg).append('\n');
        int screenH = 0;
        for (Node x : nodes) screenH = Math.max(screenH, x.b);
        int n = 0;
        java.util.Set<String> seen = new java.util.HashSet<>();
        int skippedDup = 0;
        for (Node x : nodes) {
            String lab = x.label().replace('\n', ' ').replace('"', '\'').replaceAll("\\s+", " ").trim();
            if (lab.isEmpty() && !x.clickable && !x.editable && !x.scrollable && !x.checkable) continue;
            if (lab.length() > 70) lab = lab.substring(0, 70) + "…";
            String key = x.kind() + "|" + lab + "|" + (x.t / 40);
            if (!lab.isEmpty() && !seen.add(key)) { skippedDup++; continue; }
            StringBuilder f = new StringBuilder();
            if (x.clickable) f.append(" click");
            if (x.editable) f.append(" edit");
            if (x.scrollable) f.append(" scroll");
            if (x.checkable) f.append(x.checked ? " on" : " off");
            if (x.selected) f.append(" selected");
            if (x.password) f.append(" password");
            if (!x.enabled) f.append(" disabled");
            if (screenH > 400) {
                if (x.b <= screenH * 0.12) f.append(" @top");
                else if (x.t >= screenH * 0.88) f.append(" @bottom");
            }
            String line = "[" + x.id + "] " + x.kind() + " \"" + lab + "\"" + f + "\n";
            if (sb.length() + line.length() > maxChars) { sb.append("… (more below, scroll)\n"); break; }
            sb.append(line);
            if (++n >= MAX_NODES) break;
        }
        if (n == 0) sb.append("(no readable elements — the app may still be loading, or it is a picture / game / web view)\n");
        else if (labelled(nodes) < 6 && isBrowser(pkg)) sb.append("(a web page with few readable elements: scroll, use the address bar, or tap_xy with the screenshot)\n");
        return sb.toString();
    }

    static int labelled(List<Node> nodes) {
        int k = 0;
        for (Node x : nodes) if (!x.label().trim().isEmpty()) k++;
        return k;
    }

    static boolean isBrowser(String pkg) {
        if (pkg == null) return false;
        String p = pkg.toLowerCase(Locale.ROOT);
        return p.contains("chrome") || p.contains("browser") || p.contains("firefox") || p.contains("opera") || p.contains("brave") || p.contains("edge")
                || p.contains("webview") || p.contains("duckduckgo") || p.contains("samsung.android.app.sbrowser") || p.contains("mint");
    }

    /** When a screenshot helps (only sent if the user has a Gemini key): unreadable screens, web pages, or a step that changed nothing. */
    static boolean wantScreenshot(String pkg, List<Node> nodes, int sameCount, boolean lastFailed) {
        if (nodes.size() < 4) return true;
        if (labelled(nodes) < 6) return true;
        if (isBrowser(pkg) && labelled(nodes) < 15) return true;
        return sameCount >= 1 || lastFailed;
    }

    /** The UPI PIN / bank PIN entry screen: the agent stops here, the user types the PIN. */
    static boolean isPinScreen(String pkg, List<Node> nodes) {
        String p = pkg == null ? "" : pkg.toLowerCase(Locale.ROOT);
        if (p.contains("npci") || p.contains("pinactivity")) return true;
        for (Node n : nodes) {
            String l = (n.text + " " + n.desc + " " + n.viewId).toLowerCase(Locale.ROOT);
            if (l.contains("upi pin") || l.contains("enter pin") || l.contains("mpin") || l.contains("पिन डाल") || l.contains("यूपीआई पिन")) return true;
        }
        return false;
    }

    private static final Pattern DOMAIN = Pattern.compile("(?i)\\b((?:https?://)?(?:www\\.)?[a-z0-9][a-z0-9-]{1,62}(?:\\.[a-z0-9-]{2,63})*\\.(?:com|in|org|net|co\\.in|gov\\.in|nic\\.in|edu|io|ai|app|info|me|co)(?:/[^\\s]*)?)");

    /** A website named in the goal ("irctc.co.in पर टिकट देखो", "https://…") → the URL to open first; null when none. */
    static String siteUrl(String goal) {
        if (goal == null) return null;
        Matcher m = DOMAIN.matcher(goal);
        if (!m.find()) return null;
        String u = m.group(1);
        if (u.contains("@")) return null;
        return u.toLowerCase(Locale.ROOT).startsWith("http") ? u : "https://" + u;
    }

    private static final String[] CONTINUE_W = {"जारी रखो", "जारी रखें", "जारी", "आगे बढ़ो", "आगे करो", "continue", "jari rakho", "jaari rakho", "aage badho",
            "aage karo", "और करो", "बाकी करो", "बाकी भी करो", "keep going", "carry on"};

    /** "जारी रखो" after the agent stopped at its step limit. */
    static boolean isContinue(String said) {
        if (said == null) return false;
        String t = " " + said.toLowerCase(Locale.ROOT).replaceAll("[.,!?।]", " ").replaceAll("\\s+", " ").trim() + " ";
        if (t.trim().split(" ").length > 5) return false;
        for (String w : CONTINUE_W) if (t.contains(" " + w + " ")) return true;
        return false;
    }

    static String userTurn(String goal, List<String> history, String screen, int step) {
        StringBuilder sb = new StringBuilder();
        sb.append("GOAL: ").append(goal).append('\n');
        sb.append("STEP ").append(step).append(" of max ").append(MAX_STEPS).append('\n');
        if (history.isEmpty()) sb.append("DONE SO FAR: nothing yet\n");
        else {
            sb.append("DONE SO FAR:\n");
            int from = Math.max(0, history.size() - 8);
            for (int i = from; i < history.size(); i++) sb.append("- ").append(history.get(i)).append('\n');
        }
        sb.append("CURRENT SCREEN:\n").append(screen);
        sb.append("Next step as one JSON object:");
        return sb.toString();
    }

    private static final Pattern OBJ = Pattern.compile("\\{[^{}]*\\}");

    /** Parses the AI reply (tolerates ```json fences, extra words, single quotes, "id":"12"). */
    static Step parse(String reply) {
        Step s = new Step();
        if (reply == null) return s;
        String t = reply.replace("```json", "").replace("```", "").trim();
        Matcher m = OBJ.matcher(t);
        while (m.find()) {
            String js = m.group();
            JSONObject o = null;
            try { o = new JSONObject(js); }
            catch (Exception e) {
                try { o = new JSONObject(js.replace('\'', '"')); } catch (Exception ignored) { }
            }
            if (o == null) continue;
            String a = o.optString("action", o.optString("type", "")).trim().toLowerCase(Locale.ROOT).replace(' ', '_').replace('-', '_');
            if (a.isEmpty()) continue;
            switch (a) {
                case "click": case "press": a = "tap"; break;
                case "input": case "type_text": case "write": a = "type"; break;
                case "swipe": a = "scroll"; break;
                case "open": case "launch": case "openapp": a = "open_app"; break;
                case "finish": case "complete": case "finished": a = "done"; break;
                case "error": case "stop": case "abort": a = "fail"; break;
                case "longpress": case "long_click": a = "long_press"; break;
                case "search": case "submit": a = "enter"; break;
                case "tapxy": case "tap_at": a = "tap_xy"; break;
                case "openurl": case "open_website": case "browse": case "navigate": case "goto": case "url": a = "open_url"; break;
                default: break;
            }
            s.action = a;
            s.id = intOf(o, "id", intOf(o, "element", intOf(o, "index", -1)));
            s.text = o.optString("text", o.optString("value", "")).trim();
            s.dir = o.optString("dir", o.optString("direction", "down")).trim().toLowerCase(Locale.ROOT);
            s.app = o.optString("app", o.optString("package", a.equals("open_app") ? s.text : "")).trim();
            s.say = o.optString("say", o.optString("reason", o.optString("message", ""))).trim();
            s.url = o.optString("url", o.optString("link", a.equals("open_url") ? s.text : "")).trim();
            s.x = intOf(o, "x", -1);
            s.y = intOf(o, "y", -1);
            return s;
        }
        return s;
    }

    private static int intOf(JSONObject o, String k, int def) {
        if (!o.has(k)) return def;
        Object v = o.opt(k);
        if (v instanceof Number) return ((Number) v).intValue();
        try { return Integer.parseInt(String.valueOf(v).replaceAll("[^0-9-]", "")); } catch (Exception e) { return def; }
    }

    // ------------------------------------------------------------------ safety
    static final int SAFE = 0, SEND = 1, PAY = 2, DELETE = 3, SECRET = 4, POST = 5;

    private static final String[] SEND_W = {"send", "भेजें", "भेजो", "भेज", "sent", "reply", "जवाब भेजें", "ভেজুন", "পাঠান", "അയയ്ക്കുക", "அனுப்பு", "పంపు"};
    private static final String[] PAY_W = {"pay", "payment", "भुगतान", "पे करें", "₹", "rs.", "upi", "buy", "खरीद", "place order", "order now", "checkout",
            "proceed to pay", "confirm payment", "add money", "recharge now", "transfer", "पैसे भेजें", "book now", "subscribe"};
    private static final String[] DEL_W = {"delete", "हटाएँ", "हटाएं", "डिलीट", "remove", "uninstall", "clear data", "clear storage", "erase", "factory reset",
            "reset", "format", "मिटाएँ", "block", "report", "log out", "logout", "sign out"};
    private static final String[] POST_W = {"post", "publish", "upload", "tweet", "पोस्ट", "अपलोड"};
    private static final String[] SECRET_W = {"password", "पासवर्ड", "pin", "पिन", "otp", "ओटीपी", "cvv", "card number", "upi pin", "mpin", "passcode"};

    /** What tapping this element (or typing text into it) would do, for the confirmation step. */
    static int risk(Node n, String action, String typed) {
        if (n == null) return SAFE;
        String lab = (n.text + " " + n.desc + " " + n.viewId + " " + n.hint).toLowerCase(Locale.ROOT);
        if ("type".equals(action)) {
            if (n.password || hasWord(lab, SECRET_W)) return SECRET;
            return SAFE;
        }
        if (!"tap".equals(action) && !"long_press".equals(action)) return SAFE;
        String vid = n.viewId.toLowerCase(Locale.ROOT);
        if (hasWord(lab, PAY_W)) return PAY;
        if (hasWord(lab, DEL_W)) return DELETE;
        if (vid.endsWith("/send") || vid.contains("send_button") || vid.contains("send_btn") || hasWord(lab, SEND_W)) return SEND;
        if (hasWord(lab, POST_W)) return POST;
        return SAFE;
    }

    /** Spoken confirmation question for a risky step. */
    static String question(int risk, String label) {
        String l = label == null || label.trim().isEmpty() ? "" : " (“" + label.trim() + "”)";
        switch (risk) {
            case SEND: return "भेज दूँ?";
            case POST: return "पोस्ट/शेयर कर दूँ?" + l;
            case PAY: return "यह पैसे/खरीदारी वाला कदम है" + l + "। आगे बढ़ूँ? PIN आपको खुद डालना होगा।";
            case DELETE: return "यह कुछ हटाने/बदलने वाला कदम है" + l + "। कर दूँ?";
            default: return "आगे बढ़ूँ?";
        }
    }

    private static boolean hasWord(String hay, String[] words) {
        for (String w : words) {
            String x = w.toLowerCase(Locale.ROOT);
            if (x.length() <= 4 && x.matches("[a-z.]+")) {
                if (Pattern.compile("(^|[^a-z])" + Pattern.quote(x) + "([^a-z]|$)").matcher(hay).find()) return true;
            } else if (hay.contains(x)) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ fast recipes (no AI needed)
    /** The chat "Send" button in WhatsApp / Messages / most chat apps, or -1. */
    static int findSend(List<Node> nodes) {
        int best = -1, bestScore = 0;
        for (Node n : nodes) {
            if (!n.clickable && !n.viewId.contains("send")) continue;
            String vid = n.viewId.toLowerCase(Locale.ROOT);
            String lab = (n.desc + " " + n.text).toLowerCase(Locale.ROOT).trim();
            int s = 0;
            if (vid.endsWith(":id/send") || vid.endsWith("/send_button") || vid.endsWith("/send_message_button_icon")) s = 5;
            else if (vid.contains("send")) s = 3;
            if (lab.equals("send") || lab.equals("भेजें") || lab.equals("send message") || lab.startsWith("send ") || lab.equals("भेजें बटन")) s = Math.max(s, 4);
            if (n.editable) s = 0;
            if (s > bestScore) { bestScore = s; best = n.id; }
        }
        return best;
    }

    /** The on/off switch for a setting ("Wi-Fi", "Bluetooth" …) or -1. */
    static int findSwitch(List<Node> nodes, String... words) {
        Node firstSwitch = null;
        for (Node n : nodes) {
            if (!n.checkable) continue;
            if (firstSwitch == null) firstSwitch = n;
            String lab = (n.text + " " + n.desc + " " + n.viewId).toLowerCase(Locale.ROOT);
            for (String w : words) if (lab.contains(w.toLowerCase(Locale.ROOT))) return n.id;
        }
        // a settings page with exactly one main switch at the top
        return firstSwitch == null ? -1 : firstSwitch.id;
    }

    static Node byId(List<Node> nodes, int id) {
        for (Node n : nodes) if (n.id == id) return n;
        return null;
    }

    /** True when two screens look the same (the last step changed nothing). */
    static boolean sameScreen(String a, String b) {
        return a != null && a.equals(b);
    }

    /** Keeps goal text short and single-line for the prompt. */
    static String cleanGoal(String g) {
        if (g == null) return "";
        String s = g.replace('\n', ' ').trim();
        return s.length() > 400 ? s.substring(0, 400) : s;
    }

    private static final String[] YES = {"हाँ", "हां", "हा", "haan", "han", "haa", "ha", "yes", "yeah", "ok", "okay", "ओके", "जी", "ji",
            "भेज दो", "भेजो", "भेज", "bhej do", "bhejo", "send", "कर दो", "करो", "kar do", "karo", "ठीक है", "theek hai", "thik hai", "बिल्कुल", "bilkul", "sure", "हाँ जी", "जी हाँ"};
    private static final String[] NO = {"नहीं", "नही", "nahi", "nahin", "no", "nope", "mat", "मत", "रुको", "ruko", "रहने दो", "rehne do",
            "rahne do", "cancel", "कैंसल", "बस", "bas", "stop", "स्टॉप", "छोड़ो", "chhodo"};

    /** Spoken answer to "भेज दूँ?": 1 yes, -1 no, 0 unclear. A "no" word wins ("नहीं, मत भेजो"). */
    static int yesNo(String said) {
        if (said == null) return 0;
        String t = " " + said.toLowerCase(Locale.ROOT).replaceAll("[.,!?।]", " ").replaceAll("\\s+", " ").trim() + " ";
        for (String n : NO) if (t.contains(" " + n + " ")) return -1;
        for (String y : YES) if (t.contains(" " + y + " ")) return 1;
        return 0;
    }

    static List<String> newHistory() { return new ArrayList<>(); }
}
