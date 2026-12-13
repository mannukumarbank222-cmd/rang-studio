package com.playrang.rangstudio;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * v6.0: the user's name for "मित्र अस्त्र" — from the Google account (display name + email) or typed by hand.
 * Stored only in this phone's app storage. The AI only ever gets the short call-name (see {@link UserName#aiLine}).
 */
final class Profile {
    private Profile() {}

    static final String K_CALL = "user_name", K_MANUAL = "user_name_manual", K_GNAME = "google_name", K_GEMAIL = "google_email",
            K_GREETED = "greeted_v6";

    private static SharedPreferences p(Context c) { return c.getApplicationContext().getSharedPreferences("mitra", Context.MODE_PRIVATE); }

    static String callName(Context c) { return p(c).getString(K_CALL, "").trim(); }
    static String googleName(Context c) { return p(c).getString(K_GNAME, ""); }
    static String googleEmail(Context c) { return p(c).getString(K_GEMAIL, ""); }
    /** v6.1: true only with a signed-in Google account — the whole app is locked otherwise (see SignInGate). */
    static boolean signedIn(Context c) { return UserName.unlocks(googleEmail(c)); }

    /** Typed by the user (Settings › आपका खाता, or "मुझे मन्नू कहकर बुलाओ"): wins over the Google name. */
    static void setManual(Context c, String name) {
        String n = name == null ? "" : name.trim();
        if (n.endsWith(" जी")) n = n.substring(0, n.length() - 3).trim();
        p(c).edit().putString(K_CALL, n).putBoolean(K_MANUAL, !n.isEmpty()).apply();
        apply(c);
    }

    /** After a Google sign-in: keeps display name + email; sets the call-name unless the user typed their own. */
    static void setGoogle(Context c, String display, String given, String email) {
        SharedPreferences.Editor e = p(c).edit().putString(K_GNAME, display == null ? "" : display).putString(K_GEMAIL, email == null ? "" : email);
        if (!p(c).getBoolean(K_MANUAL, false) || callName(c).isEmpty()) {
            String s = UserName.suggest(display, given);
            if (s.isEmpty() && email != null && email.contains("@")) s = UserName.toDevanagari(email.substring(0, email.indexOf('@')).replaceAll("[^A-Za-z]", ""));
            e.putString(K_CALL, s).putBoolean(K_MANUAL, false);
        }
        e.apply();
        apply(c);
    }

    static void signOut(Context c) {
        SharedPreferences.Editor e = p(c).edit().remove(K_GNAME).remove(K_GEMAIL);
        if (!p(c).getBoolean(K_MANUAL, false)) e.remove(K_CALL);
        e.apply();
        apply(c);
    }

    /** First greeting after install/update is the full introduction; later ones are short (faster start). */
    static boolean firstGreeting(Context c) {
        boolean first = !p(c).getBoolean(K_GREETED, false);
        if (first) p(c).edit().putBoolean(K_GREETED, true).apply();
        return first;
    }

    /** Pushes the name into the AI system prompt. */
    static void apply(Context c) { AiClient.userLine = UserName.aiLine(callName(c)); }
}
