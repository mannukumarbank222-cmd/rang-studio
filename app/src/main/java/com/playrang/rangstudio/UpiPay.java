package com.playrang.rangstudio;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * v5.1 UPI payment intent (NPCI "upi://pay" deep link). Mitra only fills payee, amount and note and opens the user's UPI
 * app after the user said yes; the UPI PIN is always entered by the user in the UPI app (Android / NPCI do not allow an
 * app to enter it, and Mitra never tries).
 */
final class UpiPay {
    private UpiPay() {}

    private static final Pattern VPA = Pattern.compile("([a-zA-Z0-9][a-zA-Z0-9.\\-_]{1,255})\\s*@\\s*([a-zA-Z][a-zA-Z0-9]{1,63})");

    static boolean validVpa(String v) { return v != null && v.matches("[a-zA-Z0-9][a-zA-Z0-9.\\-_]{1,255}@[a-zA-Z][a-zA-Z0-9]{1,63}"); }

    /** A UPI ID in what the user typed/said ("raju123 at the rate ybl" / "राजू@ybl" not supported: latin only). */
    static String findVpa(String s) {
        if (s == null) return null;
        String t = s.trim().replaceAll("(?i)\\s+(at the rate|at)\\s+", "@").replace("एट द रेट", "@").replace("ऐट", "@").replace(" डॉट ", ".");
        Matcher m = VPA.matcher(t);
        if (!m.find()) return null;
        String v = (m.group(1) + "@" + m.group(2)).toLowerCase(Locale.ROOT);
        return validVpa(v) ? v : null;
    }

    /** "500" → "500.00"; "1,250.5" → "1250.50"; "" when missing / zero / too large (UPI cap). */
    static String amount(String a) {
        if (a == null) return "";
        String t = a.replace(",", "").replace("₹", "").trim();
        if (t.isEmpty()) return "";
        try {
            double d = Double.parseDouble(t);
            if (d <= 0 || d > 500000) return "";
            return String.format(Locale.ROOT, "%.2f", d);
        } catch (Exception e) { return ""; }
    }

    static String prefKey(String who) { return "upi_vpa_" + CommandParser.norm(who); }

    /** upi://pay?pa=…&pn=…&am=…&cu=INR&tn=… (amount left out when unknown: the user types it in the UPI app). */
    static String uriString(String vpa, String name, String amt, String note) {
        StringBuilder sb = new StringBuilder("upi://pay?pa=").append(enc(vpa));
        if (name != null && !name.isEmpty() && !name.equalsIgnoreCase(vpa)) sb.append("&pn=").append(enc(name));
        if (amt != null && !amt.isEmpty()) sb.append("&am=").append(amt);
        sb.append("&cu=INR");
        if (note != null && !note.isEmpty()) sb.append("&tn=").append(enc(note));
        return sb.toString();
    }

    private static String enc(String s) {
        try { return java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20"); } catch (Exception e) { return s; }
    }
}
