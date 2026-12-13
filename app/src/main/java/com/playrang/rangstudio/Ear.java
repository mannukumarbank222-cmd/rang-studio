package com.playrang.rangstudio;

import android.Manifest;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognitionService;
import android.speech.SpeechRecognizer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * v5.0: one robust listening helper used by every screen (chat mic, assistant sheet, conversation mode, Live fallback,
 * agent confirmations). Fixes the "beeps but does not answer" reports:
 * <ul>
 *   <li>the always-listen (Vosk) wake service is paused AND we wait until it really released the mic before starting;
 *       before, both read the mic at once and the recognizer often got silence;</li>
 *   <li>prefers the on-device recognizer on Android 12+ (no network, no earcon on most phones), falling back to the
 *       normal one; beeps are muted around the session (see {@link SilentMic});</li>
 *   <li>what was already heard (live text) is never thrown away: NO_MATCH / CLIENT / network errors after partial text
 *       deliver that text;</li>
 *   <li>busy / client / audio errors recreate the recognizer and retry; a watchdog finishes a session whose results never
 *       arrive; every real failure ends in {@link Cb#onFail} with a Hindi line the screen shows AND speaks.</li>
 * </ul>
 * Main thread only.
 */
final class Ear {
    interface Cb {
        void onListening();
        void onLevel(float level01);
        void onPartial(String text);
        void onFinal(String text);
        void onFail(int reason, String message);
    }

    private static final long READY_TIMEOUT_MS = 3500, RESULT_TIMEOUT_MS = 3000;

    private final Context ctx;
    private final Cb cb;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final SharedPreferences prefs;
    private final SilentMic quiet;
    private final SilentMic.EarlyStop early = new SilentMic.EarlyStop();

    private SpeechRecognizer sr;
    private boolean srOnDevice;
    private int session;
    private boolean active, gotReady, ending;
    private String partial = "";
    private int retries;
    private String lang = "hi-IN";
    private long maxMs = 12000;
    private boolean earlyStop = true;
    private Boolean force; // null: auto choice, TRUE: on-device this turn, FALSE: online this turn

    Ear(Context c, Cb cb) {
        this.ctx = c;
        this.cb = cb;
        this.prefs = c.getSharedPreferences("mitra", Context.MODE_PRIVATE);
        this.quiet = new SilentMic(c);
        probeOnDevice(c, "hi-IN");
        // v6.0 speed: bind the recognizer service now (100-300 ms), not when the user taps 🎤
        h.post(() -> {
            if (sr != null || active) return;
            try {
                if (Build.VERSION.SDK_INT < 23 || ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
                    sr = create(wantOnDevice());
            } catch (Throwable ignored) { sr = null; }
        });
    }

    /** v6.0: after the end of speech, wait less when we already have the live text (results normally follow in < 1 s). */
    private long resultWait() { return EarPolicy.meaningful(partial) ? 1500 : RESULT_TIMEOUT_MS; }

    boolean listening() { return active; }

    String partialText() { return partial; }

    /** Starts one listening turn. maxMs: hard cap for the whole turn. */
    void start(String language, long maxMs, boolean earlyStop) {
        cancelQuietly();
        this.lang = language == null || language.isEmpty() ? "hi-IN" : language;
        this.maxMs = Math.max(4000, maxMs);
        this.earlyStop = earlyStop;
        retries = 0;
        force = null;
        partial = "";
        if (Build.VERSION.SDK_INT >= 23 && ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            fail(EarPolicy.R_PERMISSION);
            return;
        }
        if (!available(ctx)) { fail(EarPolicy.R_NO_RECOGNIZER); return; }
        active = true;
        final int my = ++session;
        // the wake-word service reads the mic too: pause it and wait (max 600 ms) until it really let go
        WakeService.pause(ctx, "ear", 0);
        final long until = System.currentTimeMillis() + 600;
        final boolean chime = prefs.getBoolean("listen_chime", false);
        h.post(new Runnable() {
            @Override public void run() {
                if (my != session || !active) return;
                if (WakeService.micInUse() && System.currentTimeMillis() < until) { h.postDelayed(this, 40); return; }
                if (chime) { Chime.play(); h.postDelayed(() -> { if (my == session && active) begin(my); }, 220); }
                else begin(my);
            }
        });
    }

    /** Stops listening and delivers what was said (results still arrive). */
    void stop() {
        if (!active) return;
        early.reset();
        ending = true;
        try { if (sr != null) sr.stopListening(); } catch (Exception ignored) { }
        final int my = session;
        h.postDelayed(() -> { if (my == session && active) timeoutResult(); }, resultWait());
    }

    /** Cancels without a result or a message. */
    void cancel() {
        boolean was = active;
        cancelQuietly();
        if (was) WakeService.resume(ctx, "ear");
    }

    private void cancelQuietly() {
        h.removeCallbacksAndMessages(null);
        early.reset();
        session++;
        boolean was = active;
        active = false;
        ending = false;
        try { if (sr != null) sr.cancel(); } catch (Exception ignored) { }
        if (was) quiet.unmuteSoon();
    }

    void destroy() {
        cancel();
        destroyRecognizer();
        quiet.unmuteNow();
    }

    // ------------------------------------------------------------------ internals
    private void begin(int my) {
        if (my != session || !active) return;
        gotReady = false;
        ending = false;
        early.reset();
        boolean onDev = force != null ? (force && onDeviceAvailable()) : wantOnDevice();
        try {
            if (sr == null || srOnDevice != onDev) {
                destroyRecognizer();
                sr = create(onDev); // sets srOnDevice to what was really created
            }
            if (sr == null) { fail(EarPolicy.R_NO_RECOGNIZER); return; }
            sr.setRecognitionListener(new L(my));
            quiet.mute(false);
            sr.startListening(SilentMic.intent(lang, 1));
        } catch (Throwable e) {
            destroyRecognizer();
            onError(my, EarPolicy.CLIENT);
            return;
        }
        h.postDelayed(() -> { if (my == session && active && !gotReady) onError(my, srOnDevice ? EarPolicy.CLIENT : EarPolicy.BUSY); }, READY_TIMEOUT_MS);
        h.postDelayed(() -> { if (my == session && active && !ending) stop(); }, maxMs);
    }

    private SpeechRecognizer create(boolean onDevice) {
        if (onDevice && Build.VERSION.SDK_INT >= 31) {
            try { SpeechRecognizer r = SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx); srOnDevice = true; return r; } catch (Throwable ignored) { }
        }
        srOnDevice = false;
        ComponentName cn = cloudComponent(ctx);
        try {
            if (cn != null) return SpeechRecognizer.createSpeechRecognizer(ctx, cn);
        } catch (Throwable ignored) { }
        try { return SpeechRecognizer.createSpeechRecognizer(ctx); } catch (Throwable e) { return null; }
    }

    private void destroyRecognizer() {
        if (sr != null) { try { sr.destroy(); } catch (Exception ignored) { } sr = null; }
    }

    private void timeoutResult() {
        if (EarPolicy.meaningful(partial)) finishFinal(partial); else fail(EarPolicy.R_SILENCE);
    }

    private void onError(int my, int error) {
        if (my != session) return;
        boolean hasPartial = EarPolicy.meaningful(partial);
        if (!srOnDevice) SilentMic.retryOnline(error); // offline language pack missing: stop asking the online one for offline
        int d = EarPolicy.decide(error, active, hasPartial, srOnDevice, Build.VERSION.SDK_INT >= 31 && onDeviceAvailable(), retries);
        switch (d) {
            case EarPolicy.IGNORE: return;
            case EarPolicy.USE_PARTIAL: finishFinal(partial); return;
            case EarPolicy.RETRY_CLOUD:
                if (srOnDevice) markOnDevice(lang, false);
                force = Boolean.FALSE;
                retry(my, 150);
                return;
            case EarPolicy.RETRY_ON_DEVICE:
                force = Boolean.TRUE;
                retry(my, 150);
                return;
            case EarPolicy.RETRY:
                destroyRecognizer();
                retry(my, error == EarPolicy.AUDIO ? 700 : 400);
                return;
            default:
                fail(EarPolicy.reason(error));
        }
    }

    private void retry(int my, long delay) {
        retries++;
        h.removeCallbacksAndMessages(null);
        try { if (sr != null) sr.cancel(); } catch (Exception ignored) { }
        final int next = ++session;
        h.postDelayed(() -> { if (next == session && active) begin(next); }, delay);
    }

    private void finishFinal(String text) {
        end();
        cb.onFinal(text.trim());
    }

    private void fail(int reason) {
        end();
        cb.onFail(reason, EarPolicy.message(reason));
    }

    private void end() {
        h.removeCallbacksAndMessages(null);
        early.reset();
        session++;
        boolean was = active;
        active = false;
        ending = false;
        quiet.unmuteSoon();
        if (was) WakeService.resume(ctx, "ear");
    }

    private final class L implements RecognitionListener {
        final int my;
        L(int my) { this.my = my; }

        public void onReadyForSpeech(Bundle p) {
            if (my != session) return;
            gotReady = true;
            cb.onListening();
        }
        public void onBeginningOfSpeech() { if (my == session) gotReady = true; }
        public void onRmsChanged(float v) { if (my == session) cb.onLevel(Math.max(0f, Math.min(1f, (v + 2f) / 12f))); }
        public void onBufferReceived(byte[] b) { }
        public void onEndOfSpeech() {
            if (my != session) return;
            ending = true;
            h.postDelayed(() -> { if (my == session && active) timeoutResult(); }, resultWait());
        }
        public void onError(int error) { Ear.this.onError(my, error); }
        public void onResults(Bundle b) {
            if (my != session || !active) return;
            ArrayList<String> r = b == null ? null : b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            String t = r == null || r.isEmpty() || r.get(0) == null ? "" : r.get(0).trim();
            if (!EarPolicy.meaningful(t)) t = partial;
            if (EarPolicy.meaningful(t)) finishFinal(t); else fail(EarPolicy.R_SILENCE);
        }
        public void onPartialResults(Bundle b) {
            if (my != session || !active) return;
            ArrayList<String> r = b == null ? null : b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            if (r == null || r.isEmpty() || r.get(0) == null || r.get(0).trim().isEmpty()) return;
            partial = r.get(0).trim();
            cb.onPartial(partial);
            if (earlyStop) early.onPartial(partial, () -> { if (my == session && active) stop(); });
        }
        public void onEvent(int t, Bundle p) { }
    }

    // ------------------------------------------------------------------ recognizer choice
    static boolean available(Context c) {
        try {
            if (SpeechRecognizer.isRecognitionAvailable(c)) return true;
            return Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(c);
        } catch (Throwable e) { return false; }
    }

    private boolean onDeviceAvailable() {
        if (Build.VERSION.SDK_INT < 31) return false;
        try { return SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx); } catch (Throwable e) { return false; }
    }

    private boolean wantOnDevice() {
        if (Build.VERSION.SDK_INT < 31 || !prefs.getBoolean("prefer_on_device", true)) return false;
        int st = prefs.getInt(key(lang), 0); // 1 ok, -1 refused (re-checked after 3 days), 0 unknown
        long at = prefs.getLong(key(lang) + "_at", 0);
        if (st < 0 && System.currentTimeMillis() - at < 3L * 24 * 3600 * 1000) return false;
        return onDeviceAvailable();
    }

    private static String key(String lang) { return "ondev_" + lang.toLowerCase(Locale.ROOT); }

    private void markOnDevice(String lang, boolean ok) {
        prefs.edit().putInt(key(lang), ok ? 1 : -1).putLong(key(lang) + "_at", System.currentTimeMillis()).apply();
    }

    private static boolean probed;

    /** Android 13+: asks the on-device recognizer whether Hindi is installed; if only downloadable, starts the download once. */
    private void probeOnDevice(final Context c, final String language) {
        if (probed || Build.VERSION.SDK_INT < 33) return;
        probed = true;
        try {
            if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(c)) return;
            final SpeechRecognizer p = SpeechRecognizer.createOnDeviceSpeechRecognizer(c);
            final Intent i = SilentMic.intent(language, 1);
            p.checkRecognitionSupport(i, c.getMainExecutor(), new android.speech.RecognitionSupportCallback() {
                @Override public void onSupportResult(android.speech.RecognitionSupport s) {
                    boolean installed = contains(s.getInstalledOnDeviceLanguages(), language);
                    boolean pending = contains(s.getPendingOnDeviceLanguages(), language);
                    boolean supported = contains(s.getSupportedOnDeviceLanguages(), language);
                    markOnDevice(language, installed);
                    if (!installed && !pending && supported && !prefs.getBoolean("ondev_dl_" + language, false)) {
                        prefs.edit().putBoolean("ondev_dl_" + language, true).apply();
                        try { p.triggerModelDownload(i); } catch (Throwable ignored) { }
                    }
                    h.postDelayed(() -> { try { p.destroy(); } catch (Throwable ignored) { } }, 1500);
                }
                @Override public void onError(int error) {
                    markOnDevice(language, false);
                    try { p.destroy(); } catch (Throwable ignored) { }
                }
            });
        } catch (Throwable ignored) { }
    }

    private static boolean contains(List<String> l, String lang) {
        if (l == null) return false;
        String want = lang.toLowerCase(Locale.ROOT);
        String base = want.split("-")[0];
        for (String s : l) {
            if (s == null) continue;
            String x = s.toLowerCase(Locale.ROOT).replace('_', '-');
            if (x.equals(want) || x.equals(base)) return true;
        }
        return false;
    }

    /**
     * The real (online) recognition service to use. Prefers Google's. Never Mitra's own proxy service (used only when
     * Mitra is the phone's default assistant), so we never call ourselves.
     */
    static ComponentName cloudComponent(Context c) {
        try {
            List<ResolveInfo> l = c.getPackageManager().queryIntentServices(new Intent(RecognitionService.SERVICE_INTERFACE), 0);
            ComponentName best = null;
            int bestScore = -1;
            for (ResolveInfo ri : l) {
                if (ri.serviceInfo == null || c.getPackageName().equals(ri.serviceInfo.packageName)) continue;
                String pkg = ri.serviceInfo.packageName;
                int score = pkg.equals("com.google.android.googlequicksearchbox") ? 3 : pkg.equals("com.google.android.tts") ? 2
                        : pkg.startsWith("com.google") ? 1 : 0;
                if (score > bestScore) { bestScore = score; best = new ComponentName(pkg, ri.serviceInfo.name); }
            }
            return best;
        } catch (Exception e) { return null; }
    }

    /** Optional soft "listening" chime (Settings › सुनते समय हल्की ध्वनि), played before the beeps are muted. */
    static final class Chime {
        static void play() {
            new Thread(() -> {
                try {
                    int rate = 22050, n = rate * 16 / 100;
                    short[] pcm = new short[n];
                    for (int i = 0; i < n; i++) {
                        double t = i / (double) rate;
                        double f = i < n / 2 ? 880 : 1175;
                        double env = Math.sin(Math.PI * i / n);
                        pcm[i] = (short) (Math.sin(2 * Math.PI * f * t) * env * 2600);
                    }
                    AudioTrack at = new AudioTrack.Builder()
                            .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                            .setAudioFormat(new AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                            .setBufferSizeInBytes(n * 2).setTransferMode(AudioTrack.MODE_STATIC).build();
                    at.write(pcm, 0, n);
                    at.play();
                    Thread.sleep(260);
                    at.release();
                } catch (Throwable ignored) { }
            }, "mitra-chime").start();
        }
    }
}
