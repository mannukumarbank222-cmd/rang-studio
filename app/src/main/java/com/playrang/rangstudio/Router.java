package com.playrang.rangstudio;

/**
 * v5.0 intent routing for the new powers (pure Java, unit tested): make a video, read / reply to notifications,
 * Do Not Disturb, phone buttons (back, home, screenshot, lock …), and goals the phone agent should carry out inside
 * other apps. {@link #before} runs before {@link CommandParser} (so "आखिरी फ़ोटो पापा को भेजो" is not mistaken for a
 * plain WhatsApp text), {@link #after} only when CommandParser understood nothing.
 */
final class Router {
    private Router() {}

    static final String[] MAKE = {"बनाओ", "बना दो", "बनादो", "बनाइए", "बनाइये", "बनाना", "बना", "बनाएं", "बनाएँ", "banao", "bana do", "banado",
            "banaiye", "banana", "bana", "make", "create", "generate", "तैयार करो", "taiyar karo"};
    static final String[] VIDEO = {"वीडियो", "विडियो", "वीडियोज़", "video", "videos", "vidio", "रील", "reel", "reels", "शॉर्ट्स", "shorts"};
    static final String[] SHORT_W = {"short", "shorts", "शॉर्ट", "शॉर्ट्स", "छोटा", "छोटी", "chhota", "chota", "रील", "reel", "reels", "9:16", "9 16", "स्टेटस", "status",
            "वर्टिकल", "vertical", "इंस्टाग्राम", "instagram", "शॉर्ट्स के लिए"};
    static final String[] LONG_W = {"long", "लंबा", "लम्बा", "लंबी", "bada", "बड़ा", "बडा", "lamba", "16:9", "16 9", "मिनट", "minute", "minutes", "youtube",
            "यूट्यूब", "यूट्यूब के लिए", "wide", "चौड़ा", "horizontal", "हॉरिजॉन्टल"};
    static final String[] SLIDE = {"स्लाइडशो", "स्लाइड शो", "slideshow", "slide show"};
    static final String[] NOTIF = {"नोटिफिकेशन", "नोटिफ़िकेशन", "नोटिफिकेशंस", "notification", "notifications", "मैसेज", "मेसेज", "messages", "message", "msg",
            "संदेश", "मैसेजेस"};
    static final String[] READ = {"पढ़ो", "पढो", "पढ़कर", "पढ़ के", "पढ़ दो", "पढ़िए", "सुनाओ", "सुना दो", "बताओ", "बता दो", "दिखाओ", "padho", "padh do",
            "padhkar", "sunao", "suna do", "batao", "bata do", "read", "check", "चेक करो", "आए", "आया", "aaya", "aaye", "kiska", "किसका", "किसके"};
    static final String[] REPLY = {"जवाब दो", "जवाब दे दो", "जवाब भेजो", "रिप्लाई करो", "रिप्लाई", "reply", "reply karo", "jawab do", "jawab de do", "jawab bhejo"};
    static final String[] DND = {"dnd", "डीएनडी", "do not disturb", "डू नॉट डिस्टर्ब", "डू नोट डिस्टर्ब", "परेशान न करें", "परेशान ना करें", "disturb mat karo",
            "डिस्टर्ब मत करो", "डिस्टर्ब न करें", "focus mode", "फोकस मोड"};
    static final String[] ON = {"चालू", "on", "ऑन", "chalu", "लगाओ", "lagao", "शुरू", "enable"};
    static final String[] OFF = {"बंद", "off", "ऑफ", "band", "हटाओ", "hatao", "disable"};
    static final String[] STRONG_AGENT = {"आखिरी फोटो", "आख़िरी फ़ोटो", "आखिरी फ़ोटो", "आखरी फोटो", "last photo", "latest photo", "akhiri photo", "aakhri photo",
            "लास्ट फोटो", "पिछली फोटो", "नई फोटो", "आखिरी तस्वीर", "स्क्रीनशॉट भेजो", "लाइक करो", "like karo", "सब्सक्राइब", "subscribe", "कमेंट करो",
            "comment karo", "डार्क मोड", "dark mode", "स्टेटस लगाओ", "status lagao", "स्टेटस डालो", "status dalo", "स्टेटस देखो", "status dekho",
            "पोस्ट करो", "post karo", "फॉलो करो", "follow karo", "डाउनलोड करो", "download karo", "अपडेट करो", "update karo", "इंस्टॉल करो",
            "install karo", "ऑर्डर ट्रैक", "order track", "कार्ट में", "cart me", "रिचार्ज करो", "recharge karo", "बिल भरो", "bill bharo"};
    static final String[] CONNECT = {"जाकर", "जा कर", "जाके", "खोलकर", "खोल कर", "खोलके", "करके", "कर के", "करके फिर", "और फिर", "उसके बाद", "फिर",
            "jakar", "ja kar", "jake", "kholkar", "khol kar", "kholke", "karke", "kar ke", "and then", "then", "में जाकर", "के अंदर", "andar"};
    static final String[] IN_APP = {"में", "पर", "पे", "me", "mein", "par", "pe", "on", "in", "अंदर", "andar"};
    static final String[] ACT_V = {"भेजो", "भेज दो", "दबाओ", "दबा दो", "टाइप करो", "लिखो", "चलाओ", "चालू करो", "बंद करो", "खोलो", "सर्च करो", "ढूंढो",
            "देखो", "लाइक", "शेयर करो", "सेव करो", "हटाओ", "bhejo", "dabao", "type karo", "likho", "chalao", "chalu karo", "band karo", "kholo",
            "search karo", "dhundho", "dekho", "share karo", "save karo", "hatao", "send", "tap", "click", "press", "play", "open", "turn on", "turn off"};

    private static boolean has(String t, String... w) { return CommandParser.has(t, w); }

    /** Commands recognised before the normal parser. @return null when none */
    static CommandParser.Cmd before(String raw) {
        String t = CommandParser.norm(raw);
        if (t.isEmpty()) return null;
        boolean question = CommandParser.isQuestionLike(t);
        // "X पर वीडियो बनाओ" — make a video (never "play on YouTube")
        if ((has(t, VIDEO) || has(t, SLIDE)) && has(t, MAKE) && !question) {
            String fmt = has(t, SHORT_W) ? "short" : has(t, LONG_W) ? "long" : "";
            String topic = CommandParser.strip(t, VIDEO, MAKE, SHORT_W, LONG_W, new String[]{"के लिए", "ke liye", "वाला", "wala"},
                    new String[]{"एक", "ek", "a", "an", "मेरे लिए", "mere liye", "for me", "पर", "par", "pe", "on", "about", "के बारे में", "ke bare me",
                            "का", "की", "के", "ka", "ki", "ke", "मित्र", "mitra", "please", "प्लीज", "मुझे", "mujhe", "सा", "sa", "वाला", "wala", "वाली"});
            return new CommandParser.Cmd("video", CommandParser.restore(raw, topic), fmt);
        }
        if (has(t, DND)) return new CommandParser.Cmd("dnd", has(t, OFF) ? "off" : "on", "");
        if (!question) for (String s : STRONG_AGENT) if (t.contains(CommandParser.fold(s))) return new CommandParser.Cmd("agent", raw.trim(), "");
        String g = global(t);
        if (g != null) return new CommandParser.Cmd("global", g, "");
        // "पापा को जवाब दो …" (a person) — not "मेरे सवाल का जवाब दो" (answer my question)
        if (has(t, REPLY) && (has(t, "को", "ko", "reply to") || t.startsWith("reply "))) {
            // "पापा को जवाब दो कि खाना खा लिया"
            String[] parts = t.split(" (?:कि|ki|that) ", 2);
            String head = parts[0];
            String msg = parts.length > 1 ? parts[1] : "";
            String who = CommandParser.strip(head, REPLY, new String[]{"को", "ko", "to", "का", "ka", "मैसेज", "message", "उसे", "use", "उसको", "usko"});
            if (msg.isEmpty() && who.contains(" ")) { // "reply to papa im coming" — first word = name
                int sp = who.indexOf(' ');
                msg = who.substring(sp + 1);
                who = who.substring(0, sp);
            }
            return new CommandParser.Cmd("reply", CommandParser.restore(raw, who), CommandParser.restore(raw, msg));
        }
        if (has(t, NOTIF) && has(t, READ) && !has(t, "को", "ko", "कि", "ki", "करके", "karke", "kar ke") || t.contains("किसका मैसेज") || t.contains("kiska message")
                || t.contains("कोई मैसेज आया") || t.contains("koi message aaya")) {
            if (!has(t, "भेजो", "भेज दो", "bhejo", "bhej do", "send")) return new CommandParser.Cmd("notifications", "", "");
        }
        return null;
    }

    /** Phone buttons / screens. */
    static String global(String t) {
        if (has(t, "वापस जाओ", "वापस जाइए", "पीछे जाओ", "back जाओ", "go back", "back karo", "wapas jao", "vapas jao", "peeche jao", "बैक करो")) return "back";
        if (has(t, "होम पर जाओ", "होम स्क्रीन पर जाओ", "होम स्क्रीन पे जाओ", "go home", "go to home screen", "home par jao", "home pe jao", "होम जाओ")) return "home";
        if (has(t, "स्क्रीनशॉट", "स्क्रीन शॉट", "screenshot", "screen shot") && !has(t, "भेजो", "bhejo", "send", "भेज")) return "screenshot";
        if (has(t, "फोन लॉक करो", "फ़ोन लॉक करो", "स्क्रीन लॉक करो", "लॉक कर दो", "phone lock karo", "lock karo", "lock the phone", "lock screen", "स्क्रीन बंद करो", "screen band karo")) return "lock";
        if (has(t, "रीसेंट ऐप", "हाल के ऐप", "recent apps", "recents", "recent app")) return "recents";
        if (has(t, "नोटिफिकेशन खोलो", "नोटिफिकेशन पैनल", "notification panel", "notifications kholo", "notification kholo")) return "notifications";
        if (has(t, "क्विक सेटिंग", "quick settings", "quick setting")) return "quick_settings";
        return null;
    }

    /** "खोलकर मोदी का भाषण सर्च करके" → "मोदी का भाषण" (YouTube query without the step words). */
    static String cleanQuery(String q) {
        if (q == null) return "";
        String t = " " + q.trim() + " ";
        String[] junk = {"खोलकर", "खोल कर", "खोलके", "kholkar", "kholke", "में जाकर", "जाकर", "jakar", "सर्च करके", "सर्च कर के", "सर्च करो", "सर्च",
                "search karke", "search kar ke", "search karo", "search", "करके", "karke", "और फिर", "फिर", "phir", "then", "ढूंढकर", "ढूंढ कर", "dhundh kar"};
        for (String j : junk) t = t.replace(" " + j + " ", " ");
        t = t.replaceAll("\\s+", " ").trim();
        return t.isEmpty() ? q.trim() : t;
    }

    /** After the normal parser understood nothing: is this a job inside another app for the agent? */
    static boolean agentGoal(String raw) {
        String t = CommandParser.norm(raw);
        if (t.split(" ").length < 3) return false;
        if (CommandParser.isQuestionLike(t)) return false;
        boolean connect = false;
        for (String c : CONNECT) if ((" " + t + " ").contains(" " + CommandParser.fold(c) + " ")) connect = true;
        if (connect && has(t, ACT_V)) return true;
        // v5.1: a task on a named website ("irctc.co.in पर कल की ट्रेन देखो") → the agent opens it in the browser
        return AgentPlan.siteUrl(raw) != null && t.split(" ").length >= 4 && has(t, ACT_V);
    }
}
