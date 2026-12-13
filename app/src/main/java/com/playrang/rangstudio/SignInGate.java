package com.playrang.rangstudio;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;

/**
 * v6.1: Google (Gmail) sign-in is mandatory. Every screen calls {@link #blocked} first: without a signed-in Google account
 * it opens the sign-in gate ({@link AccountActivity} in gate mode) in a fresh task and closes itself, so no feature can be
 * used. Signing out locks the app again ({@link #lock}).
 */
final class SignInGate {
    private SignInGate() {}

    static boolean open(Context c) { return Profile.signedIn(c); }

    static Intent gateIntent(Context c) {
        return new Intent(c, AccountActivity.class).putExtra(AccountActivity.EXTRA_GATE, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
    }

    /** @return true when the screen must not be used (the gate was opened and the screen is finishing). */
    static boolean blocked(Activity a) {
        if (open(a)) return false;
        try { a.startActivity(gateIntent(a)); } catch (Exception ignored) { }
        a.finish();
        return true;
    }

    /** After sign-out: stop background listening and show the gate. */
    static void lock(Activity a) {
        try { WakeService.stop(a); } catch (Throwable ignored) { }
        try { a.startActivity(gateIntent(a)); } catch (Exception ignored) { }
        a.finish();
    }
}
