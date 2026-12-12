package com.playrang.rangstudio;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * v5.0: one text-to-speech helper for every screen. Fixes "it heard me but never answered" cases on the TTS side:
 * <ul>
 *   <li>uses Google's TTS engine when installed (many phones' default engine has no Hindi voice, and an English voice
 *       reads Devanagari as silence); if the engine fails to start, it retries with the default engine;</li>
 *   <li>replies asked for before the engine is ready are queued (with their "after" callbacks) instead of lost;</li>
 *   <li>unmutes anything the mic muted, takes audio focus (ducks music) and speaks as the assistant;</li>
 *   <li>a watchdog runs the "after" callback even when an engine never reports the end of speech, so conversation
 *       mode never gets stuck;</li>
 *   <li>tells the screen once (via {@link Notice}) when the Hindi voice is missing or media volume is 0.</li>
 * </ul>
 * Main thread only.
 */
final class Voice {
    interface Notice { void onNotice(int kind, String message); }
    interface LangSource { Lang get(); }

    static final int N_NO_HINDI = 1, N_VOLUME_ZERO = 2, N_NO_ENGINE = 3;
    static final String GOOGLE_TTS = "com.google.android.tts";

    private final Context ctx;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final LangSource lang;
    private Notice notice;
    private TextToSpeech tts;
    private String engine;
    private boolean ready, failed, hindiOk = true, triedDefault, noticedVolume, noticedHindi;
    private String curLocale;
    private int utter;
    private final List<Object[]> pending = new ArrayList<>(); // {text, flush, after}
    private final Map<String, Runnable> afters = new HashMap<>();
    private final java.util.Set<String> live = new java.util.HashSet<>();
    private Object focusReq;
    private float rate = 1.0f;

    Voice(Context c, LangSource lang) {
        this.ctx = c;
        this.lang = lang;
        init(hasGoogle(c) ? GOOGLE_TTS : null);
    }

    void setNotice(Notice n) { this.notice = n; }
    void setRate(float r) { rate = r; if (tts != null && ready) tts.setSpeechRate(r); }

    boolean ready() { return ready; }
    boolean failed() { return failed; }
    boolean hindiAvailable() { return hindiOk; }
    String engine() { return engine; }

    static boolean hasGoogle(Context c) {
        try { c.getPackageManager().getPackageInfo(GOOGLE_TTS, 0); return true; } catch (PackageManager.NameNotFoundException e) { return false; }
    }

    private void init(final String eng) {
        engine = eng;
        TextToSpeech.OnInitListener l = status -> h.post(() -> onInit(status));
        try {
            tts = eng == null ? new TextToSpeech(ctx, l) : new TextToSpeech(ctx, l, eng);
        } catch (Throwable e) {
            onInit(TextToSpeech.ERROR);
        }
    }

    private void onInit(int status) {
        if (status != TextToSpeech.SUCCESS || tts == null) {
            if (!triedDefault && engine != null) {
                triedDefault = true;
                try { if (tts != null) tts.shutdown(); } catch (Throwable ignored) { }
                tts = null;
                init(null);
                return;
            }
            failed = true;
            ready = false;
            notice(N_NO_ENGINE, "फ़ोन में बोलने वाला (Text-to-speech) इंजन नहीं चल रहा, इसलिए जवाब सिर्फ़ लिखकर दिखाऊँगा। "
                    + "Play Store से ‘Speech Services by Google’ इंस्टॉल/अपडेट कीजिए।");
            List<Object[]> p = new ArrayList<>(pending);
            pending.clear();
            for (Object[] o : p) if (o[2] != null) h.post((Runnable) o[2]);
            return;
        }
        try {
            tts.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
        } catch (Throwable ignored) { }
        try {
            int r = tts.isLanguageAvailable(new Locale("hi", "IN"));
            hindiOk = r >= TextToSpeech.LANG_AVAILABLE;
        } catch (Throwable ignored) { }
        tts.setSpeechRate(rate);
        tts.setPitch(1.0f);
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String id) { }
            @Override public void onDone(String id) { h.post(() -> finished(id)); }
            @Override public void onError(String id) { h.post(() -> finished(id)); }
            @Override public void onStop(String id, boolean interrupted) { h.post(() -> finished(id)); }
        });
        ready = true;
        if (!hindiOk) notice(N_NO_HINDI, "फ़ोन में हिंदी आवाज़ (voice) नहीं मिली — जवाब ठीक से सुनाई न दें तो सेटिंग्स › आवाज़ › ‘हिंदी आवाज़ डाउनलोड करें’ दबाइए।");
        List<Object[]> p = new ArrayList<>(pending);
        pending.clear();
        for (Object[] o : p) speak((String) o[0], (Boolean) o[1], (Runnable) o[2]);
    }

    private void notice(int kind, String msg) {
        if (notice == null) return;
        if (kind == N_NO_HINDI) { // don't nag: at most once every 3 days
            android.content.SharedPreferences p = ctx.getSharedPreferences("mitra", Context.MODE_PRIVATE);
            if (System.currentTimeMillis() - p.getLong("no_hindi_notice_at", 0) < 3L * 24 * 3600 * 1000) return;
            p.edit().putLong("no_hindi_notice_at", System.currentTimeMillis()).apply();
        }
        try { notice.onNotice(kind, msg); } catch (Throwable ignored) { }
    }

    /** Intent that opens the engine's "install voice data" screen (for the missing Hindi voice). */
    Intent installVoiceIntent() {
        Intent i = new Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (engine != null) i.setPackage(engine);
        return i;
    }

    /** Text without links, emojis and markdown, ready to be spoken. */
    static String speakable(String text) {
        if (text == null) return "";
        return text.replaceAll("https?://\\S+", "")
                .replaceAll("[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{FE0F}\\x{200D}\\x{2B00}-\\x{2BFF}]", "")
                .replaceAll("\\(स्रोत: [^)]*\\)", "")
                .replace("*", "").replace("#", "").replace("•", "").replace("➤", "").trim();
    }

    /** Speaks text. flush: replace what is being said; after: runs when done (also when TTS is unavailable). */
    void speak(String text, boolean flush, Runnable after) {
        String s = speakable(text);
        if (s.isEmpty()) {
            if (after == null) return;
            if (!flush && isSpeaking()) afterAll(after); else h.post(after);
            return;
        }
        if (failed) { if (after != null) h.post(after); return; }
        if (!ready || tts == null) {
            if (flush) pending.clear();
            pending.add(new Object[]{s, flush, after});
            return;
        }
        SilentMic.unmuteAll();
        checkVolume();
        useVoiceFor(s);
        focus(true);
        final String id = "m" + (utter++);
        if (flush) {
            // the replaced utterances will never finish normally: run nothing for them
            afters.clear();
            live.clear();
        }
        if (after != null) afters.put(id, after);
        live.add(id);
        Bundle p = new Bundle();
        p.putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC);
        int r;
        try { r = tts.speak(s, flush ? TextToSpeech.QUEUE_FLUSH : TextToSpeech.QUEUE_ADD, p, id); }
        catch (Throwable e) { r = TextToSpeech.ERROR; }
        if (r != TextToSpeech.SUCCESS) { finished(id); return; }
        // watchdog: some engines never call onDone — never leave the conversation hanging
        long est = 2500 + s.length() * 110L;
        final long hardStop = System.currentTimeMillis() + est + 20000;
        h.postDelayed(new Runnable() {
            @Override public void run() {
                if (!live.contains(id)) return;
                boolean talking = false;
                try { talking = tts != null && tts.isSpeaking(); } catch (Throwable ignored) { }
                if (talking && System.currentTimeMillis() < hardStop) { h.postDelayed(this, 1000); return; }
                finished(id);
            }
        }, est);
    }

    void speak(String text) { speak(text, true, null); }

    /** Runs r once everything queued has been spoken (max ~60 s). */
    void afterAll(final Runnable r) {
        final long until = System.currentTimeMillis() + 60000;
        h.postDelayed(new Runnable() {
            @Override public void run() {
                if (isSpeaking() && System.currentTimeMillis() < until) { h.postDelayed(this, 200); return; }
                r.run();
            }
        }, 200);
    }

    void queue(String text) { speak(text, false, null); }

    private final java.util.Set<String> done = new java.util.HashSet<>();

    private void finished(String id) {
        if (id == null || !done.add(id)) return;
        if (done.size() > 200) done.clear();
        live.remove(id);
        Runnable a = afters.remove(id);
        if (live.isEmpty()) focus(false);
        if (a != null) a.run();
    }

    boolean isSpeaking() {
        if (!pending.isEmpty()) return true;
        try { return tts != null && ready && (tts.isSpeaking() || !live.isEmpty()); } catch (Throwable e) { return false; }
    }

    void stop() {
        pending.clear();
        afters.clear();
        live.clear();
        try { if (tts != null && ready) tts.stop(); } catch (Throwable ignored) { }
        focus(false);
    }

    void shutdown() {
        stop();
        h.removeCallbacksAndMessages(null);
        try { if (tts != null) tts.shutdown(); } catch (Throwable ignored) { }
        tts = null;
        ready = false;
    }

    /** Re-pick the voice on the next sentence (e.g. the language setting changed). */
    void resetLanguage() { curLocale = null; }

    private void useVoiceFor(String s) {
        String want = Lang.ttsForText(s, lang.get());
        if (want.equals(curLocale)) return;
        curLocale = want;
        try {
            int r = tts.setLanguage(Locale.forLanguageTag(want));
            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                r = tts.setLanguage(new Locale("hi", "IN"));
                if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                    if (!noticedHindi) {
                        noticedHindi = true;
                        hindiOk = false;
                        notice(N_NO_HINDI, "फ़ोन में हिंदी आवाज़ (voice) नहीं मिली, इसलिए जवाब शायद सुनाई न दें। सेटिंग्स › ‘हिंदी आवाज़ डाउनलोड करें’ दबाइए।");
                    }
                    tts.setLanguage(new Locale("en", "IN"));
                }
            }
        } catch (Throwable ignored) { }
    }

    private void checkVolume() {
        if (noticedVolume) return;
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am != null && am.getStreamVolume(AudioManager.STREAM_MUSIC) == 0) {
                noticedVolume = true;
                notice(N_VOLUME_ZERO, "फ़ोन की मीडिया आवाज़ शून्य (0) है, इसलिए जवाब सुनाई नहीं देगा — आवाज़ वाला बटन (Volume +) दबाइए।");
            }
        } catch (Throwable ignored) { }
    }

    private void focus(boolean on) {
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return;
            if (Build.VERSION.SDK_INT >= 26) {
                if (focusReq == null) {
                    focusReq = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                            .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
                                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).build();
                }
                if (on) am.requestAudioFocus((AudioFocusRequest) focusReq); else am.abandonAudioFocusRequest((AudioFocusRequest) focusReq);
            } else {
                if (on) am.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK);
                else am.abandonAudioFocus(null);
            }
        } catch (Throwable ignored) { }
    }

    /** Writes speech to a WAV file (video narration). Blocking callers must wait for the done callback. */
    boolean synthesizeToFile(String text, java.io.File out, final Runnable whenDone) {
        if (!ready || tts == null) return false;
        String s = speakable(text);
        useVoiceFor(s);
        final String id = "f" + (utter++);
        afters.put(id, whenDone);
        live.add(id);
        Bundle p = new Bundle();
        int r;
        try { r = tts.synthesizeToFile(s, p, out, id); } catch (Throwable e) { r = TextToSpeech.ERROR; }
        if (r != TextToSpeech.SUCCESS) { afters.remove(id); live.remove(id); return false; }
        h.postDelayed(() -> finished(id), 30000 + s.length() * 60L);
        return true;
    }
}
