package com.playrang.rangstudio;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;

import com.google.android.gms.auth.api.signin.GoogleSignIn;
import com.google.android.gms.auth.api.signin.GoogleSignInAccount;
import com.google.android.gms.auth.api.signin.GoogleSignInClient;
import com.google.android.gms.auth.api.signin.GoogleSignInOptions;
import com.google.android.gms.common.ConnectionResult;
import com.google.android.gms.common.GoogleApiAvailability;
import com.google.android.gms.common.api.ApiException;

/**
 * v6.0 Google (Gmail) sign-in with play-services-auth: email + profile (+ an ID token for the Firebase project
 * "rang-baat", whose Android client is registered for this package and signing key). Only the display name and email
 * are kept, on the phone, so "मित्र अस्त्र" can greet the user by name. If the ID-token variant fails with a setup
 * error (status 10 / 12500), it retries once with plain email + profile.
 */
final class GoogleLogin {
    private GoogleLogin() {}

    static final String WEB_CLIENT_ID = "764330004371-r2ktbitr6ksphkoq1120i2e4ae8rq15v.apps.googleusercontent.com";
    static final int REQ_TOKEN = 9101, REQ_PLAIN = 9102;

    interface Cb {
        void ok(String display, String email);
        void fail(int code, String hindiMessage, boolean retrying);
    }

    static boolean playServices(Context c) {
        try { return GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(c) == ConnectionResult.SUCCESS; }
        catch (Throwable e) { return false; }
    }

    static GoogleSignInClient client(Context c, boolean withToken) {
        GoogleSignInOptions.Builder b = new GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN).requestEmail().requestProfile();
        if (withToken) b.requestIdToken(WEB_CLIENT_ID);
        return GoogleSignIn.getClient(c, b.build());
    }

    /** Opens Google's account picker. Result arrives in the activity's onActivityResult → {@link #onResult}. */
    static boolean start(Activity a, boolean withToken) {
        try {
            a.startActivityForResult(client(a, withToken).getSignInIntent(), withToken ? REQ_TOKEN : REQ_PLAIN);
            return true;
        } catch (Throwable e) { return false; }
    }

    static boolean isOurs(int req) { return req == REQ_TOKEN || req == REQ_PLAIN; }

    /** @return true if it handled the request code. Retries without the ID token once on a setup error. */
    static boolean onResult(Activity a, int req, Intent data, Cb cb) {
        if (!isOurs(req)) return false;
        try {
            GoogleSignInAccount acc = GoogleSignIn.getSignedInAccountFromIntent(data).getResult(ApiException.class);
            save(a, acc);
            cb.ok(acc == null ? "" : acc.getDisplayName(), acc == null ? "" : acc.getEmail());
        } catch (ApiException e) {
            int code = e.getStatusCode();
            boolean retry = req == REQ_TOKEN && UserName.retryWithoutToken(code);
            cb.fail(code, UserName.signInError(code), retry);
            if (retry && !start(a, false)) cb.fail(code, UserName.signInError(code), false);
        } catch (Throwable e) {
            cb.fail(-2, "Google साइन-इन नहीं हो पाया: " + e.getClass().getSimpleName() + " (कोड -2)", false);
        }
        return true;
    }

    private static void save(Context c, GoogleSignInAccount acc) {
        if (acc == null) return;
        Profile.setGoogle(c, acc.getDisplayName(), acc.getGivenName(), acc.getEmail());
    }

    /** App start: picks up a name change on the Google account without asking again (no network). */
    static void refresh(Context c) {
        try {
            GoogleSignInAccount acc = GoogleSignIn.getLastSignedInAccount(c);
            if (acc != null && acc.getEmail() != null && !acc.getEmail().equals(Profile.googleEmail(c))) save(c, acc);
        } catch (Throwable ignored) { }
    }

    /** "खाता बदलें": signs out of Google's picker only, so the app stays unlocked unless a new account fails. */
    static void switchAccount(Activity a, Runnable done) {
        try {
            client(a, true).signOut().addOnCompleteListener(a, t -> { if (done != null) done.run(); });
        } catch (Throwable e) { if (done != null) done.run(); }
    }

    static void signOut(Activity a, Runnable done) {
        Profile.signOut(a);
        try {
            client(a, true).signOut().addOnCompleteListener(a, t -> { if (done != null) done.run(); });
        } catch (Throwable e) { if (done != null) done.run(); }
    }
}
