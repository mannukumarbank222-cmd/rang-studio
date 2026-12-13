package com.playrang.rangstudio;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * v6.0 "मित्र अस्त्र": the name Mitra Astra calls the user by (from the Google account or typed by hand).
 * Pure Java (unit tested): first name from a Google display name, Roman → Devanagari for Hindi speech/greetings,
 * "मन्नू जी" address form, greetings, Google sign-in status codes in Hindi, and the spoken "मेरा नाम … है" commands.
 */
final class UserName {
    private UserName() {}

    /** The app's own name (launcher label, titles, spoken self-introduction). The wake word stays "मित्र". */
    static final String APP_HI = "मित्र अस्त्र", APP_EN = "Mitra Astra";

    // common Indian first names whose spelling the rules below would get slightly wrong
    private static final Map<String, String> KNOWN = new HashMap<>();
    static {
        String[][] k = {
                {"mannu", "मन्नू"}, {"sonu", "सोनू"}, {"monu", "मोनू"}, {"raju", "राजू"}, {"ravi", "रवि"}, {"rahul", "राहुल"}, {"amit", "अमित"},
                {"sumit", "सुमित"}, {"priya", "प्रिया"}, {"pooja", "पूजा"}, {"puja", "पूजा"}, {"neha", "नेहा"}, {"anjali", "अंजलि"}, {"rohit", "रोहित"},
                {"mohit", "मोहित"}, {"sunil", "सुनील"}, {"anil", "अनिल"}, {"suresh", "सुरेश"}, {"ramesh", "रमेश"}, {"mahesh", "महेश"}, {"dinesh", "दिनेश"},
                {"rakesh", "राकेश"}, {"mukesh", "मुकेश"}, {"deepak", "दीपक"}, {"vikas", "विकास"}, {"ajay", "अजय"}, {"vijay", "विजय"}, {"sanjay", "संजय"},
                {"manoj", "मनोज"}, {"pankaj", "पंकज"}, {"ankit", "अंकित"}, {"aman", "अमन"}, {"karan", "करण"}, {"arjun", "अर्जुन"}, {"kumar", "कुमार"},
                {"krishna", "कृष्णा"}, {"ram", "राम"}, {"shyam", "श्याम"}, {"gaurav", "गौरव"}, {"saurabh", "सौरभ"}, {"abhishek", "अभिषेक"},
                {"aditya", "आदित्य"}, {"akash", "आकाश"}, {"vikram", "विक्रम"}, {"rajesh", "राजेश"}, {"kajal", "काजल"}, {"sneha", "स्नेहा"},
                {"ritu", "ऋतु"}, {"sita", "सीता"}, {"gita", "गीता"}, {"geeta", "गीता"}, {"sunita", "सुनीता"}, {"anita", "अनीता"}, {"kavita", "कविता"},
                {"rekha", "रेखा"}, {"sachin", "सचिन"}, {"nitin", "नितिन"}, {"vivek", "विवेक"}, {"harsh", "हर्ष"}, {"yash", "यश"}, {"dev", "देव"},
                {"gurpreet", "गुरप्रीत"}, {"harpreet", "हरप्रीत"}, {"manpreet", "मनप्रीत"}, {"simran", "सिमरन"}, {"jaspreet", "जसप्रीत"},
                {"mohammed", "मोहम्मद"}, {"mohammad", "मोहम्मद"}, {"ali", "अली"}, {"imran", "इमरान"}, {"salman", "सलमान"}, {"john", "जॉन"},
        };
        for (String[] p : k) KNOWN.put(p[0], p[1]);
    }

    /** First word of a display name ("Mannu Kumar" → "Mannu"); null-safe; skips titles like "Mr". */
    static String firstName(String display) {
        if (display == null) return "";
        String[] w = display.trim().replaceAll("[,.()\"]", " ").split("\\s+");
        for (String x : w) {
            String l = x.toLowerCase(Locale.ROOT);
            if (x.isEmpty() || l.equals("mr") || l.equals("mrs") || l.equals("ms") || l.equals("dr") || l.equals("shri") || l.equals("smt")
                    || x.equals("श्री") || x.equals("श्रीमती")) continue;
            return x;
        }
        return "";
    }

    static boolean isLatin(String s) {
        if (s == null || s.isEmpty()) return false;
        for (char c : s.toCharArray()) if (Character.isLetter(c) && c > 0x24F) return false;
        return true;
    }

    // ---------------------------------------------------------------- Roman → Devanagari (simple, for Indian names)
    private static final String[][] CONS = {
            {"chh", "छ"}, {"ksh", "क्ष"}, {"shr", "श्र"}, {"kh", "ख"}, {"gh", "घ"}, {"ch", "च"}, {"jh", "झ"}, {"th", "थ"}, {"dh", "ध"},
            {"ph", "फ"}, {"bh", "भ"}, {"sh", "श"}, {"gy", "ज्ञ"}, {"k", "क"}, {"g", "ग"}, {"c", "क"}, {"j", "ज"}, {"t", "त"}, {"d", "द"},
            {"n", "न"}, {"p", "प"}, {"f", "फ़"}, {"b", "ब"}, {"m", "म"}, {"y", "य"}, {"r", "र"}, {"l", "ल"}, {"v", "व"}, {"w", "व"},
            {"s", "स"}, {"h", "ह"}, {"z", "ज़"}, {"q", "क"}, {"x", "क्स"}};
    // vowel: {roman, independent, sign}
    private static final String[][] VOW = {
            {"aa", "आ", "ा"}, {"ai", "ऐ", "ै"}, {"au", "औ", "ौ"}, {"ee", "ई", "ी"}, {"ii", "ई", "ी"}, {"oo", "ऊ", "ू"}, {"uu", "ऊ", "ू"},
            {"ou", "औ", "ौ"}, {"a", "अ", ""}, {"i", "इ", "ि"}, {"u", "उ", "ु"}, {"e", "ए", "े"}, {"o", "ओ", "ो"}};

    /** "Mannu" → "मन्नू". Known names from a small list, otherwise simple phonetic rules. Non-Latin input is returned as is. */
    static String toDevanagari(String name) {
        if (name == null) return "";
        String n = name.trim();
        if (n.isEmpty() || !isLatin(n)) return n;
        String low = n.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
        if (low.isEmpty()) return n;
        String k = KNOWN.get(low);
        if (k != null) return k;
        StringBuilder out = new StringBuilder();
        int i = 0;
        boolean afterCons = false;
        while (i < low.length()) {
            String[] v = match(VOW, low, i);
            if (v != null) {
                boolean end = i + v[0].length() >= low.length();
                String sign = v[2], ind = v[1];
                // name endings as Indians spell them: -u → ू (Sonu), -i → ी (Ravi is in the list), -a → ा (Priya)
                if (end && afterCons) {
                    if (v[0].equals("u")) sign = "ू";
                    else if (v[0].equals("i")) sign = "ी";
                    else if (v[0].equals("a") && low.length() > 3) sign = "ा";
                }
                out.append(afterCons ? sign : ind);
                afterCons = false;
                i += v[0].length();
                continue;
            }
            String[] c = match(CONS, low, i);
            if (c == null) { i++; continue; }
            // doubled consonant ("nn", "tt") → half + full
            if (afterCons) out.append('्');
            out.append(c[1]);
            afterCons = true;
            i += c[0].length();
            // "n"/"m" before another consonant inside the word → anusvara reads fine too, but keep the half-letter form
        }
        return out.toString();
    }

    private static String[] match(String[][] table, String s, int at) {
        for (String[] t : table) if (s.startsWith(t[0], at)) return t;
        return null;
    }

    /** What Mitra Astra calls the user: "मन्नू जी" (adds जी unless the name already has an honorific). */
    static String address(String callName) {
        String n = callName == null ? "" : callName.trim();
        if (n.isEmpty()) return "";
        if (n.endsWith(" जी") || n.endsWith("जी") || n.toLowerCase(Locale.ROOT).endsWith(" ji")) return n;
        return n + " जी";
    }

    /** The call-name suggested for a Google display name (first name, in Devanagari when it is in Roman letters). */
    static String suggest(String googleDisplayName, String givenName) {
        String f = givenName != null && !givenName.trim().isEmpty() ? firstName(givenName) : firstName(googleDisplayName);
        return toDevanagari(f);
    }

    /** Home-screen greeting. Short once the user has been greeted before (faster start: less to speak). */
    static String greeting(String callName, boolean firstTime) {
        String a = address(callName);
        if (a.isEmpty()) {
            return firstTime ? "नमस्ते, मैं " + APP_HI + " हूँ, आपका AI मित्र। आप मुझसे कोई भी सवाल पूछ सकते हैं और कुछ भी काम करा सकते हैं।"
                    : "नमस्ते! मैं " + APP_HI + " — बोलिए, क्या करूँ?";
        }
        return firstTime ? "नमस्ते " + a + "! मैं " + APP_HI + " हूँ, आपका AI मित्र। आप मुझसे कोई भी सवाल पूछ सकते हैं और कुछ भी काम करा सकते हैं।"
                : "नमस्ते " + a + "! बोलिए, क्या करूँ?";
    }

    /** Short reply when the wake word is heard: "जी मन्नू जी, बोलिए". */
    static String wakeReply(String callName) {
        String a = address(callName);
        return a.isEmpty() ? "जी, बोलिए" : "जी " + a + ", बोलिए";
    }

    /** One line for the AI system prompt so the model addresses the user by name. */
    static String aiLine(String callName) {
        String n = callName == null ? "" : callName.trim();
        if (n.isEmpty()) return "";
        return "यूज़र का नाम: " + n + "। उन्हें आदर से '" + address(n) + "' कहकर बुलाओ (हर जवाब में नहीं, बस जहाँ स्वाभाविक लगे)।";
    }

    // ---------------------------------------------------------------- Google sign-in status codes → Hindi
    /** Hindi message for a GoogleSignIn / ApiException status code. */
    static String signInError(int code) {
        String why;
        switch (code) {
            case 12501: why = "आपने साइन-इन बीच में रद्द कर दिया।"; break;
            case 12502: why = "साइन-इन पहले से चल रहा है — एक पल रुककर फिर कोशिश करें।"; break;
            case 12500: why = "Google साइन-इन पूरा नहीं हो पाया (Google Play सेवाएँ अपडेट करके फिर कोशिश करें)।"; break;
            case 10: why = "ऐप का Google सेटअप (पैकेज/SHA-1) अभी Google से मेल नहीं खा रहा।"; break;
            case 7: why = "इंटरनेट नहीं मिला — कनेक्शन जाँचकर फिर कोशिश करें।"; break;
            case 8: why = "Google की तरफ़ से अंदरूनी गड़बड़ी हुई — थोड़ी देर बाद फिर कोशिश करें।"; break;
            case 4: why = "इस फ़ोन में कोई Google खाता नहीं मिला / साइन-इन ज़रूरी है।"; break;
            case 5: why = "चुना गया खाता सही नहीं है।"; break;
            case 13: why = "Google साइन-इन में गड़बड़ी हुई।"; break;
            case 16: why = "साइन-इन रद्द हो गया।"; break;
            case 17: why = "इस फ़ोन पर Google साइन-इन सेवा उपलब्ध नहीं है।"; break;
            case -1: why = "इस फ़ोन में Google Play सेवाएँ नहीं मिलीं।"; break;
            default: why = "Google साइन-इन नहीं हो पाया।";
        }
        return why + " (कोड " + code + ")";
    }

    /** v6.1: the app is unlocked only by a real Google account e-mail (sign-in is mandatory; a typed name never unlocks it). */
    static boolean unlocks(String googleEmail) {
        return googleEmail != null && googleEmail.trim().matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");
    }

    /** Whether a failed sign-in is worth retrying without the ID-token request (config mismatch). */
    static boolean retryWithoutToken(int code) { return code == 10 || code == 12500; }

    // ---------------------------------------------------------------- spoken commands about the name
    private static final Pattern SET1 = Pattern.compile("^(?:मेरा नाम|mera naam|mera nam|my name is)\\s+(.{1,30}?)\\s*(?:है|hai|हैं|hain)?\\s*[।.!]?$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SET2 = Pattern.compile("^(?:मुझे|mujhe|call me)\\s+(.{1,30}?)\\s*(?:कहकर|कह कर|बोलकर|बोल कर|कहो|बोलो|kehkar|keh kar|bolkar|bol kar|kaho|bolo)\\s*(?:बुलाओ|बुलाया करो|बुलाइए|बुलाना|bulao|bulaya karo|bulana)?\\s*[।.!]?$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SET3 = Pattern.compile("^call me\\s+(.{1,30}?)\\s*[.!]?$", Pattern.CASE_INSENSITIVE);

    /** "मेरा नाम मन्नू है" / "मुझे मन्नू कहकर बुलाओ" / "call me Mannu" → "मन्नू"; otherwise null. */
    static String parseSetName(String raw) {
        if (raw == null) return null;
        String t = raw.trim().replaceAll("\\s+", " ");
        if (t.isEmpty() || t.contains("?") || t.contains("क्या")) return null;
        for (Pattern p : new Pattern[]{SET1, SET2, SET3}) {
            Matcher m = p.matcher(t);
            if (!m.matches()) continue;
            String n = m.group(1).trim().replaceAll("[,।.!]+$", "").trim();
            if (n.endsWith(" जी")) n = n.substring(0, n.length() - 3).trim();
            if (n.isEmpty() || n.split(" ").length > 3) return null;
            String l = n.toLowerCase(Locale.ROOT);
            if (l.equals("क्या") || l.equals("kya") || l.equals("what")) return null;
            return n;
        }
        return null;
    }

    /** "मेरा नाम क्या है" / "मैं कौन हूँ" / "what is my name". */
    static boolean isAskName(String raw) {
        if (raw == null) return false;
        String t = raw.trim().toLowerCase(Locale.ROOT).replaceAll("[?।.!,]", "").replaceAll("\\s+", " ");
        return t.equals("मेरा नाम क्या है") || t.equals("mera naam kya hai") || t.equals("mera nam kya hai") || t.equals("what is my name")
                || t.equals("what's my name") || t.equals("मैं कौन हूँ") || t.equals("मैं कौन हूं") || t.equals("main kaun hoon")
                || t.equals("main kaun hu") || t.equals("तुम्हें मेरा नाम पता है") || t.equals("आपको मेरा नाम पता है") || t.equals("क्या तुम मेरा नाम जानते हो");
    }

    /** "तुम्हारा नाम क्या है" / "तुम कौन हो" / "what is your name". */
    static boolean isAskOwnName(String raw) {
        if (raw == null) return false;
        String t = raw.trim().toLowerCase(Locale.ROOT).replaceAll("[?।.!,]", "").replaceAll("\\s+", " ");
        return t.equals("तुम्हारा नाम क्या है") || t.equals("आपका नाम क्या है") || t.equals("तुम कौन हो") || t.equals("आप कौन हो")
                || t.equals("आप कौन हैं") || t.equals("tumhara naam kya hai") || t.equals("aapka naam kya hai") || t.equals("tum kaun ho")
                || t.equals("aap kaun ho") || t.equals("what is your name") || t.equals("what's your name") || t.equals("who are you");
    }

    static String ownNameReply(String callName) {
        String a = address(callName);
        return "मैं " + APP_HI + " हूँ" + (a.isEmpty() ? "" : ", " + a) + " — आपका AI मित्र। कुछ भी पूछिए या कोई भी काम कहिए। (जगाने के लिए बस “मित्र” बोलिए।)";
    }
}
