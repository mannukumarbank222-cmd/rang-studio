package com.playrang.rangstudio;

import java.net.IDN;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * v6.3 फर्जी लिंक / SMS जांच — पूरी तरह फ़ोन पर, बिना किसी पेड API के।
 * Pattern rules only: it cannot prove a site is safe, it only flags common fraud signs.
 */
final class LinkGuard {
    private LinkGuard() {}

    static final int SAFE = 0, CAUTION = 1, DANGER = 2;

    static final class Result {
        final int level; final int score; final String url; final String host; final List<String> reasons;
        Result(int score, String url, String host, List<String> reasons) {
            this.score = score; this.url = url; this.host = host; this.reasons = reasons;
            this.level = score >= 50 ? DANGER : score >= 20 ? CAUTION : SAFE;
        }
    }

    private static final Pattern URL = Pattern.compile(
            "((?:https?://|www\\.)[^\\s<>\"']+|\\b[a-z0-9][a-z0-9-]{0,62}(?:\\.[a-z0-9-]{1,63})*\\.(?:com|in|net|org|xyz|top|tk|ml|ga|cf|gq|info|online|site|live|club|icu|buzz|link|click|app|io|co|me|ly|gl)(?:/[^\\s<>\"']*)?)",
            Pattern.CASE_INSENSITIVE);

    static final String[] SHORTENERS = {"bit.ly", "tinyurl.com", "t.ly", "cutt.ly", "is.gd", "goo.gl", "rb.gy", "shorturl.at",
            "tiny.cc", "ow.ly", "rebrand.ly", "s.id", "v.gd", "shorte.st", "adf.ly", "t.co", "lnkd.in", "bit.do"};
    static final String[] BAD_TLDS = {"xyz", "top", "tk", "ml", "ga", "cf", "gq", "icu", "buzz", "click", "link", "online", "site",
            "live", "club", "rest", "cam", "monster", "work", "loan", "win", "bid", "zip", "mov", "su"};
    /** Brands fraudsters copy most in India, with their real domains. */
    static final String[][] BRANDS = {
            {"sbi", "sbi.co.in", "onlinesbi.sbi", "sbi.bank.in", "sbicard.com", "yonosbi.com"},
            {"hdfc", "hdfcbank.com", "hdfc.com", "hdfcbank.bank.in"},
            {"icici", "icicibank.com", "icici.bank.in"},
            {"axis", "axisbank.com", "axis.bank.in"},
            {"kotak", "kotak.com", "kotak.bank.in"},
            {"pnb", "pnbindia.in", "pnb.bank.in"},
            {"paytm", "paytm.com", "paytm.in"},
            {"phonepe", "phonepe.com"},
            {"gpay", "pay.google.com", "google.com"},
            {"amazon", "amazon.in", "amazon.com", "amzn.in", "amzn.to", "amazonaws.com", "media-amazon.com"},
            {"flipkart", "flipkart.com", "fkrt.it"},
            {"irctc", "irctc.co.in"},
            {"uidai", "uidai.gov.in"}, {"aadhaar", "uidai.gov.in", "myaadhaar.uidai.gov.in"},
            {"incometax", "incometax.gov.in"}, {"epfo", "epfindia.gov.in"},
            {"whatsapp", "whatsapp.com", "wa.me"}, {"facebook", "facebook.com", "fb.com"},
            {"instagram", "instagram.com"}, {"google", "google.com", "google.co.in", "youtube.com", "youtu.be", "googleusercontent.com", "googleapis.com", "gstatic.com", "googleblog.com"},
            {"airtel", "airtel.in"}, {"jio", "jio.com"}, {"npci", "npci.org.in"}, {"rbi", "rbi.org.in"},
            {"indiapost", "indiapost.gov.in"}, {"bsnl", "bsnl.co.in"}};
    static final String[] LURE_WORDS = {"kyc", "verify", "verification", "update", "login", "signin", "secure", "account", "blocked",
            "suspend", "reward", "prize", "lottery", "gift", "free", "bonus", "cashback", "refund", "claim", "winner", "offer", "otp",
            "wallet", "pan", "aadhar", "aadhaar", "electricity", "bijli", "challan", "parcel", "delivery", "job", "loan"};
    /** Typical fraud SMS / WhatsApp phrases (Hindi, Hinglish, English). */
    static final String[] SMS_SIGNS = {"kyc", "केवाईसी", "खाता बंद", "account blocked", "account will be blocked", "account suspended",
            "बिजली कट", "bijli kat", "electricity will be disconnected", "power will be disconnected", "otp share", "otp बताएं", "otp bataye",
            "lottery", "लॉटरी", "you have won", "आपने जीता", "इनाम", "prize", "kbc", "lucky draw", "लकी ड्रॉ", "refund", "रिफंड",
            "pan card update", "पैन अपडेट", "aadhaar update", "आधार अपडेट", "click here", "यहाँ क्लिक", "turant", "तुरंत", "urgent",
            "within 24 hours", "24 घंटे", "आज रात", "tonight", "work from home", "घर बैठे कमाएं", "part time job", "investment double",
            "पैसा डबल", "customs", "parcel held", "पार्सल", "digital arrest", "डिजिटल अरेस्ट", "police case", "cbi", "screen share",
            "anydesk", "teamviewer", "apk", "download app", "ऐप डाउनलोड"};

    /** Every link-looking piece of a text, in order. */
    static List<String> extractUrls(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        Matcher m = URL.matcher(text);
        while (m.find()) {
            if (m.start() > 0 && (text.charAt(m.start() - 1) == '@' || Character.isLetterOrDigit(text.charAt(m.start() - 1)))) continue;
            String u = m.group(1).replaceAll("[).,;!?।]+$", "");
            if (u.contains("@") && !u.contains("/") && !u.startsWith("http")) continue; // an e-mail address
            if (!out.contains(u)) out.add(u);
        }
        return out;
    }

    static String hostOf(String url) {
        String u = url.trim();
        String low = u.toLowerCase(Locale.ROOT);
        int s = low.indexOf("://");
        String rest = s >= 0 ? u.substring(s + 3) : u;
        int end = rest.length();
        for (char c : new char[]{'/', '?', '#'}) { int i = rest.indexOf(c); if (i >= 0 && i < end) end = i; }
        String auth = rest.substring(0, end);
        int at = auth.lastIndexOf('@');
        if (at >= 0) auth = auth.substring(at + 1);
        int colon = auth.lastIndexOf(':');
        if (colon > 0 && auth.indexOf(']') < colon) auth = auth.substring(0, colon);
        return auth.toLowerCase(Locale.ROOT).replaceAll("\\.$", "");
    }

    private static boolean endsWithDomain(String host, String domain) {
        return host.equals(domain) || host.endsWith("." + domain);
    }

    static Result checkUrl(String url) {
        List<String> r = new ArrayList<>();
        int score = 0;
        String u = url.trim();
        String low = u.toLowerCase(Locale.ROOT);
        String host = hostOf(u);
        boolean https = low.startsWith("https://");

        if (low.startsWith("http://")) { score += 15; r.add("लिंक https नहीं, http है — डेटा खुला जाता है"); }
        if (host.matches("\\d{1,3}(\\.\\d{1,3}){3}") || host.startsWith("[")) { score += 45; r.add("वेबसाइट के नाम की जगह सिर्फ़ IP नंबर है"); }
        String ascii = host;
        if (host.contains("xn--")) { score += 40; r.add("नाम में मिलते-जुलते विदेशी अक्षर (punycode) हैं"); }
        else {
            for (int i = 0; i < host.length(); i++) if (host.charAt(i) > 127) { score += 40; r.add("नाम में मिलते-जुलते विदेशी अक्षर हैं"); break; }
            try { ascii = IDN.toASCII(host); } catch (Exception ignored) { }
        }
        int sch = low.indexOf("://");
        String afterScheme = sch >= 0 ? u.substring(sch + 3) : u;
        int slash = afterScheme.indexOf('/');
        String authority = slash >= 0 ? afterScheme.substring(0, slash) : afterScheme;
        if (authority.contains("@")) { score += 50; r.add("लिंक में @ है — असली पता उसके बाद छिपा है"); }

        for (String s : SHORTENERS) if (endsWithDomain(host, s)) { score += 25; r.add("छोटा किया हुआ लिंक (" + s + ") — असली वेबसाइट छिपी है"); break; }

        String tld = host.contains(".") ? host.substring(host.lastIndexOf('.') + 1) : "";
        for (String t : BAD_TLDS) if (t.equals(tld)) { score += 25; r.add("." + tld + " डोमेन ठगी में बहुत इस्तेमाल होता है"); break; }

        String[] parts = host.split("\\.");
        if (parts.length >= 5) { score += 15; r.add("बहुत सारे सब-डोमेन हैं"); }
        int hyphens = host.length() - host.replace("-", "").length();
        if (hyphens >= 3) { score += 15; r.add("नाम में बहुत सारे - हैं"); }
        if (host.length() > 40) { score += 10; r.add("वेबसाइट का नाम असामान्य रूप से लंबा है"); }

        String hostWords = host.replace('-', '.').replace('0', 'o').replace('1', 'l');
        String path = slash >= 0 ? afterScheme.substring(slash).toLowerCase(Locale.ROOT) : "";
        String[] labels = hostWords.split("\\.");
        for (String[] b : BRANDS) {
            String brand = b[0];
            boolean hit = false;
            for (int i = 0; i < labels.length - 1 || (labels.length == 1 && i == 0); i++) {
                String l = labels[i];
                if (l.equals(brand) || l.startsWith(brand) || l.endsWith(brand) || (brand.length() >= 5 && l.contains(brand))) { hit = true; break; }
            }
            if (!hit) continue;
            boolean official = false;
            for (int i = 1; i < b.length; i++) if (endsWithDomain(host, b[i])) { official = true; break; }
            if (!official) { score += 50; r.add("नाम में \"" + brand + "\" है, पर यह " + brand + " की असली वेबसाइट नहीं"); }
            break;
        }
        int lures = 0;
        for (String w : LURE_WORDS) if (hostWords.contains(w) || path.contains(w)) lures++;
        if (lures >= 2) { score += 15; r.add("लिंक में लालच/डर वाले शब्द हैं (KYC, इनाम, ब्लॉक …)"); }
        else if (lures == 1 && !https) score += 5;
        if (path.endsWith(".apk") || path.contains(".apk?")) { score += 45; r.add("लिंक सीधे APK ऐप डाउनलोड कराता है"); }

        if (r.isEmpty()) r.add("कोई आम ठगी वाला निशान नहीं मिला");
        return new Result(Math.min(100, score), u, ascii, r);
    }

    /** Signs of a fraud message in the text itself (not the links). */
    static List<String> smsSigns(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        String t = text.toLowerCase(Locale.ROOT);
        for (String s : SMS_SIGNS) if (t.contains(s.toLowerCase(Locale.ROOT))) out.add(s);
        return out;
    }

    /** Whole text (a link or a forwarded SMS): the worst link decides, fraud phrases add to it. */
    static Result checkText(String text) {
        List<String> urls = extractUrls(text);
        List<String> signs = smsSigns(text);
        Result worst = null;
        for (String u : urls) { Result x = checkUrl(u); if (worst == null || x.score > worst.score) worst = x; }
        int score = worst == null ? 0 : worst.score;
        List<String> reasons = new ArrayList<>();
        if (worst != null && worst.score > 0) reasons.addAll(worst.reasons);
        if (!signs.isEmpty()) {
            score += Math.min(60, signs.size() * 20) + (urls.isEmpty() ? 0 : 10);
            StringBuilder sb = new StringBuilder("संदेश में ठगी वाले शब्द: ");
            for (int i = 0; i < Math.min(4, signs.size()); i++) sb.append(i == 0 ? "" : ", ").append(signs.get(i));
            reasons.add(sb.toString());
        }
        if (reasons.isEmpty()) reasons.add(urls.isEmpty() ? "कोई लिंक या ठगी वाले शब्द नहीं मिले" : "कोई आम ठगी वाला निशान नहीं मिला");
        return new Result(Math.min(100, score), worst == null ? "" : worst.url, worst == null ? "" : worst.host, reasons);
    }

    static String verdict(Result r) {
        String head = r.level == DANGER ? "⛔ ख़तरा! यह फर्जी/ठगी वाला लगता है — इसे न खोलें, OTP या पिन कभी न बताएं।"
                : r.level == CAUTION ? "⚠️ सावधान — इसमें शक वाले निशान हैं। खोलने से पहले भेजने वाले की पुष्टि करें।"
                : "✅ कोई बड़ा ख़तरा नहीं दिखा। फिर भी OTP, पिन या पासवर्ड किसी को न दें।";
        StringBuilder sb = new StringBuilder(head);
        if (!r.host.isEmpty()) sb.append("\nवेबसाइट: ").append(r.host);
        for (String s : r.reasons) sb.append("\n• ").append(s);
        if (r.level != SAFE) sb.append("\nठगी हो गई हो तो तुरंत 1930 पर कॉल करें या cybercrime.gov.in पर शिकायत करें।");
        return sb.toString();
    }
}
