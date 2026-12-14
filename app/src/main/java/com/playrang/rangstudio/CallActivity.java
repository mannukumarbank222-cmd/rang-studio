package com.playrang.rangstudio;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * v6.1 📞 कॉल मोड (like ChatGPT voice): a full-screen hands-free call with मित्र अस्त्र — big animated orb, call timer,
 * mute and a red hang-up button. It listens turn by turn and speaks every reply (streamed sentence by sentence); a tap on
 * the orb interrupts. Status questions ("मेरा काम कितना हुआ?", "वीडियो कहाँ तक पहुँचा?") are answered instantly and offline
 * from {@link TaskProgress}; "भजन वीडियो बनाओ" starts a video in {@link VideoService} while the call goes on; phone
 * commands go through {@link ActionHandler}; everything else to the AI. On hang-up a one-line summary goes to the chat.
 */
public class CallActivity extends Activity implements ActionHandler.Host {
    /** "📞 कॉल · 0:20 — आपने पूछा …" — picked up by MainActivity when it comes back. */
    static volatile String pendingSummary;
    private static final int REQ_MIC = 41;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService exec = Executors.newFixedThreadPool(3);
    private final List<String[]> turns = new ArrayList<>();
    private final ListenBackoff backoff = new ListenBackoff();
    private SharedPreferences prefs;
    private Voice voice;
    private Ear ear;
    private ActionHandler actions;
    private OrbView orb;
    private TextView timer, status, heard, said, task, muteBtn;
    private LinearLayout choices;
    private long startMs;
    private boolean muted, ended, listening, thinking, speaking, visible, openSlideshowAfter;
    private int gen;                 // bumps on every interrupt / new question: stale AI replies are dropped
    private String pendingUser;      // the question an ActionHandler reply belongs to
    private VideoKind awaitTopicKind; // "मोटिवेशनल वीडियो बनाओ" without a topic: the next answer is the topic
    private String awaitFmt = "", awaitRaw = "";

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (ended) return;
            timer.setText(CallLogic.clock(System.currentTimeMillis() - startMs));
            refreshTask();
            main.postDelayed(this, 1000);
        }
    };
    private final Runnable onTasks = () -> main.post(this::refreshTask);

    private int dp(float v) { return Ui.dp(this, v); }
    private Lang lang() { return Lang.get(prefs.getString("lang", "auto")); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (SignInGate.blocked(this)) return;
        Ui.init(this);
        prefs = getSharedPreferences("mitra", MODE_PRIVATE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 21) { getWindow().setStatusBarColor(Color.parseColor("#120C08")); getWindow().setNavigationBarColor(Color.parseColor("#120C08")); }
        buildUi();
        voice = new Voice(this, this::lang);
        ear = new Ear(this, new EarCb());
        actions = new ActionHandler(this, this, exec);
        startMs = System.currentTimeMillis();
        WakeService.pause(this, "call", 0);
        TaskProgress.addListener(onTasks);
        main.post(tick);
        String a = UserName.address(Profile.callName(this));
        String hello = TaskProgress.anyActive()
                ? "हाँ" + (a.isEmpty() ? "" : " " + a) + ", बोलिए। आपका एक काम चल रहा है — पूछिए तो बता दूँ कहाँ तक पहुँचा।"
                : "हाँ" + (a.isEmpty() ? "" : " " + a) + ", बोलिए — मैं सुन रहा हूँ।";
        say(hello, null);
    }

    // ------------------------------------------------------------------ UI
    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.parseColor("#120C08"));
        root.setFitsSystemWindows(true);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(dp(20), dp(16), dp(20), dp(20));
        root.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        TextView name = label(UserName.APP_HI, 18, Color.WHITE, true);
        col.addView(name);
        timer = label("0:00", 15, Color.parseColor("#FFB74D"), false);
        timer.setContentDescription("कॉल का समय");
        col.addView(timer);
        status = label("जुड़ रहा है…", 14, Color.parseColor("#C9B8A8"), false);
        status.setPadding(0, dp(4), 0, 0);
        col.addView(status);

        orb = new OrbView(this);
        orb.setContentDescription("बोलने या जवाब रोकने के लिए छुएँ");
        orb.setClickable(true);
        orb.setOnClickListener(v -> tapOrb());
        col.addView(orb, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        heard = label("", 14, Color.parseColor("#BFAE9F"), false);
        heard.setMaxLines(2);
        col.addView(heard, wide());
        said = label("", 16.5f, Color.WHITE, false);
        said.setMaxLines(4);
        said.setPadding(0, dp(4), 0, dp(6));
        col.addView(said, wide());

        task = label("", 13.5f, Color.parseColor("#FFE0B2"), false);
        task.setBackground(Ui.round(Color.parseColor("#2A1C12"), dp(14)));
        task.setPadding(dp(12), dp(8), dp(12), dp(8));
        task.setVisibility(View.GONE);
        task.setMaxLines(4);
        LinearLayout.LayoutParams tl = wide();
        tl.bottomMargin = dp(8);
        col.addView(task, tl);

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        choices = new LinearLayout(this);
        hs.addView(choices);
        col.addView(hs, wide());

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER);
        bar.setPadding(0, dp(10), 0, 0);
        muteBtn = circle("🎤", Color.parseColor("#3A2E26"), 64);
        muteBtn.setContentDescription("माइक बंद करें");
        muteBtn.setOnClickListener(v -> toggleMute());
        TextView hang = circle("📞", Color.parseColor("#E53935"), 76);
        hang.setRotation(135f);
        hang.setContentDescription("कॉल काटें");
        hang.setOnClickListener(v -> hangUp());
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(dp(64), dp(64));
        ml.rightMargin = dp(36);
        bar.addView(muteBtn, ml);
        bar.addView(hang, new LinearLayout.LayoutParams(dp(76), dp(76)));
        col.addView(bar, wide());
        setContentView(root);
    }

    private LinearLayout.LayoutParams wide() { return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT); }

    private TextView label(String s, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        t.setLineSpacing(dp(2), 1f);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private TextView circle(String glyph, int color, int size) {
        TextView v = new TextView(this);
        v.setText(glyph);
        v.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size * 0.38f);
        v.setGravity(Gravity.CENTER);
        v.setTextColor(Color.WHITE);
        v.setIncludeFontPadding(false);
        v.setBackground(Ui.ripple(Ui.round(color, dp(size / 2f)), 0x55FFFFFF));
        v.setClickable(true);
        return v;
    }

    private void refreshTask() {
        if (task == null) return;
        List<TaskProgress.Task> act = TaskProgress.active();
        if (act.isEmpty()) { task.setVisibility(View.GONE); return; }
        task.setText(TaskProgress.describe(act.get(0), System.currentTimeMillis()));
        task.setVisibility(View.VISIBLE);
    }

    // ------------------------------------------------------------------ talking
    private void say(String text, Runnable after) {
        if (ended) return;
        speaking = true;
        orb.setMode(OrbView.SPEAK);
        status.setText("बोल रहा हूँ… (रोकने के लिए गोला छुएँ)");
        said.setText(text);
        final int g = gen;
        voice.speak(text, true, () -> main.post(() -> {
            if (g != gen || ended) return;
            speaking = false;
            if (after != null) after.run(); else listenSoon();
        }));
    }

    private void listenSoon() { main.postDelayed(this::listen, 250); }

    private void listen() {
        if (ended || muted || listening || speaking || thinking || !visible) return;
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            return;
        }
        listening = true;
        orb.setMode(OrbView.LISTEN);
        status.setText("सुन रहा हूँ…");
        ear.start(Lang.srLocale(lang(), prefs.getString("auto_sr", "hi-IN")), 15000, true);
    }

    private void idle(String why) {
        listening = false;
        orb.setMode(muted ? OrbView.MUTED : OrbView.IDLE);
        status.setText(why);
    }

    private void tapOrb() {
        backoff.reset();
        if (speaking || thinking) { // interrupt, like barge-in
            gen++;
            voice.stop();
            speaking = false;
            thinking = false;
            listen();
            return;
        }
        if (listening) { ear.stop(); return; }
        if (muted) toggleMute(); else listen();
    }

    private void toggleMute() {
        muted = !muted;
        muteBtn.setText(muted ? "🔇" : "🎤");
        muteBtn.setContentDescription(muted ? "माइक चालू करें" : "माइक बंद करें");
        muteBtn.setBackground(Ui.ripple(Ui.round(muted ? Color.WHITE : Color.parseColor("#3A2E26"), dp(32)), 0x55FFFFFF));
        muteBtn.setTextColor(muted ? Color.BLACK : Color.WHITE);
        if (muted) {
            if (listening) ear.cancel();
            idle("माइक बंद है — बोलने के लिए 🎤 दबाएँ");
        } else {
            backoff.reset();
            listen();
        }
    }

    private final class EarCb implements Ear.Cb {
        public void onListening() { orb.setMode(OrbView.LISTEN); }
        public void onLevel(float v) { orb.setLevel(v); }
        public void onPartial(String t) { heard.setText("आप: " + t); }
        public void onFinal(String t) {
            listening = false;
            backoff.reset();
            handle(t);
        }
        public void onFail(int reason, String msg) {
            listening = false;
            if (ended || muted) return;
            if (reason == EarPolicy.R_SILENCE) {
                long d = backoff.onEmpty();
                if (d == ListenBackoff.STOP) idle("कुछ सुनाई नहीं दिया — बोलने के लिए गोला छुएँ");
                else main.postDelayed(CallActivity.this::listen, d);
                return;
            }
            idle("🎤 " + msg);
            said.setText(msg);
            voice.speak(msg, true, null);
        }
    }

    private void record(String user, String reply) {
        turns.add(new String[]{user, reply});
        Convo.add("user", user);
        Convo.add("assistant", reply);
    }

    private void reply(String user, String text) {
        record(user, text);
        say(text, null);
    }

    void handle(String raw) { // package-private: emulator smoke test asks through it
        String text = raw == null ? "" : raw.trim();
        if (text.isEmpty()) { listenSoon(); return; }
        heard.setText("आप: " + text);
        clearChoices();
        if (CallLogic.isHangup(text)) {
            turns.add(new String[]{text, "अलविदा"});
            say("ठीक है, बात करके अच्छा लगा। नमस्ते!", this::hangUp);
            return;
        }
        if (awaitTopicKind != null) { // the topic for the video asked a moment ago
            VideoKind k = awaitTopicKind;
            awaitTopicKind = null;
            startVideo(awaitRaw + " " + text, k, text, awaitFmt);
            return;
        }
        if (TaskProgress.isStatusQuestion(text)) { reply(text, TaskProgress.answer(text, System.currentTimeMillis())); return; }
        CommandParser.Cmd pre = Router.before(text);
        if (pre != null && "video".equals(pre.type)) { startVideo(text, VideoKind.detect(text), pre.a, pre.b); return; }
        try {
            pendingUser = text;
            if (actions.handlePending(text) || actions.tryLocal(text)) return; // the reply arrives through botSay
        } catch (Exception ignored) { }
        pendingUser = null;
        askAi(text);
    }

    /** "भजन वीडियो बनाओ" during the call: the video is made in the background service; the call goes on. */
    private void startVideo(String raw, VideoKind kind, String topic, String fmt) {
        if (kind == VideoKind.SLIDESHOW) {
            openSlideshowAfter = true;
            reply(raw, "स्लाइडशो के लिए गैलरी से फ़ोटो चुननी होंगी — कॉल काटते ही फ़ोटो चुनने की स्क्रीन खोल दूँगा।");
            return;
        }
        String t = topic == null ? "" : topic.trim();
        String bare = CommandParser.strip(CommandParser.norm(t), kind.words);
        if (t.isEmpty() || (kind != VideoKind.AUTO && bare.isEmpty() && kind != VideoKind.MOTIVATION && kind != VideoKind.BHAJAN)) {
            awaitTopicKind = kind;
            awaitFmt = fmt == null ? "" : fmt;
            awaitRaw = raw;
            reply(raw, kind == VideoKind.WISH ? "किसके लिए और किस मौक़े की शुभकामना? जैसे “सोनू का जन्मदिन”।" : "किस विषय पर वीडियो बनाऊँ?");
            return;
        }
        VideoEngine.Job j = new VideoEngine.Job();
        j.topic = t;
        j.kind = kind;
        j.vertical = VideoKind.verticalFor(fmt, kind);
        j.minutes = VideoKind.minutesFor(raw);
        j.music = prefs.getBoolean("video_music", true);
        j.ai = true;
        boolean queued = VideoService.busy();
        VideoService.start(this, j);
        String what = (kind == VideoKind.AUTO ? "" : kind.label.replaceAll("^\\S+\\s+", "") + " ") + "वीडियो";
        reply(raw, (queued ? "ठीक है! पिछला वीडियो पूरा होते ही " : "ठीक है! ") + "“" + kind.topicFor(t) + "” पर " + what + " बनाना शुरू कर दिया — "
                + (j.vertical ? "9:16" : "16:9") + "। कॉल चलती रहेगी; बीच में पूछिए “वीडियो कहाँ तक पहुँचा?”");
    }

    private void askAi(final String text) {
        thinking = true;
        orb.setMode(OrbView.CONNECT);
        status.setText("सोच रहा हूँ…");
        Convo.add("user", text);
        final int g = ++gen;
        final List<String[]> snap = Convo.snapshot();
        final String key = prefs.getString("gemini_key", ""), model = prefs.getString("gemini_model", "gemini-flash-latest");
        final String line = Lang.aiLine(lang(), text) + "\n(यह फ़ोन कॉल जैसी आवाज़ में बातचीत है: जवाब 1-3 छोटे, बोलचाल वाले वाक्यों में दो, बिना सूची या मार्कडाउन।)";
        final SentenceBuffer buf = new SentenceBuffer();
        final boolean[] spoke = {false};
        exec.execute(() -> {
            final AiClient.Result r = AiClient.askStream(snap, key, model, line, 20, delta -> {
                final List<String> ready = buf.push(delta);
                if (ready.isEmpty()) return;
                main.post(() -> {
                    if (g != gen || ended) return;
                    for (String sn : ready) {
                        if (!spoke[0]) { spoke[0] = true; speaking = true; orb.setMode(OrbView.SPEAK); status.setText("बोल रहा हूँ… (रोकने के लिए गोला छुएँ)"); }
                        voice.speak(sn, false, null);
                    }
                    said.setText(MainActivity.clean(buf.visible()));
                });
            });
            main.post(() -> {
                if (g != gen || ended) return; // interrupted or hung up
                thinking = false;
                String txt = r.text == null || r.text.trim().isEmpty() ? (buf.text().trim().isEmpty() ? AiClient.sorry() : buf.text()) : r.text;
                String shown;
                try { shown = MainActivity.clean(actions.runTags(txt)); } catch (Exception e) { shown = MainActivity.clean(txt); }
                if (shown.isEmpty()) shown = "ठीक है!";
                turns.add(new String[]{text, shown});
                Convo.add("assistant", shown);
                said.setText(shown);
                if (spoke[0]) {
                    speaking = true;
                    voice.speak(buf.flush(), false, () -> main.post(() -> { if (g == gen && !ended) { speaking = false; listenSoon(); } }));
                } else say(shown, null);
            });
        });
    }

    // ------------------------------------------------------------------ ActionHandler.Host
    @Override
    public void botSay(String text) {
        main.post(() -> {
            if (ended) return;
            String user = pendingUser;
            pendingUser = null;
            if (user != null) record(user, text); else turns.add(new String[]{"", text});
            say(MainActivity.clean(text), null);
        });
    }

    @Override
    public void showChoices(String question, List<String> labels, int generation) {
        main.post(() -> {
            if (ended) return;
            clearChoices();
            StringBuilder spoken = new StringBuilder(question);
            for (int i = 0; i < labels.size(); i++) {
                final int idx = i;
                spoken.append(' ').append(i + 1).append(". ").append(labels.get(i)).append('।');
                TextView c = label((labels.size() > 1 ? (i + 1) + ". " : "") + labels.get(i), 14, Color.parseColor("#FFE0B2"), false);
                c.setBackground(Ui.round(Color.parseColor("#3A2E26"), dp(18)));
                c.setPadding(dp(14), dp(8), dp(14), dp(8));
                c.setOnClickListener(v -> { clearChoices(); actions.choose(generation, idx); });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
                lp.rightMargin = dp(8);
                choices.addView(c, lp);
            }
            say(spoken.toString(), null);
        });
    }

    private void clearChoices() { if (choices != null) choices.removeAllViews(); }

    // ------------------------------------------------------------------ ending
    private void hangUp() {
        if (ended) return;
        ended = true;
        gen++;
        try { voice.stop(); } catch (Exception ignored) { }
        try { ear.cancel(); } catch (Exception ignored) { }
        pendingSummary = CallLogic.summary(System.currentTimeMillis() - startMs, turns);
        WakeService.resume(this, "call");
        if (openSlideshowAfter) {
            startActivity(new Intent(this, VideoMakerActivity.class).putExtra(VideoMakerActivity.EXTRA_KIND, VideoKind.SLIDESHOW.id)
                    .putExtra(VideoMakerActivity.EXTRA_PICK, true));
        }
        finish();
    }

    @Override
    public void onBackPressed() { hangUp(); }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        boolean ok = res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED;
        if (actions != null && actions.onPermissionResult(code, ok)) return;
        if (code == REQ_MIC) {
            if (ok) listen();
            else { idle("माइक की अनुमति के बिना कॉल पर बात नहीं हो सकती"); say("माइक की अनुमति के बिना मैं आपकी बात नहीं सुन पाऊँगा।", () -> idle("माइक की अनुमति नहीं मिली")); }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (actions == null || SignInGate.blocked(this)) return; // v6.2: signed out meanwhile → locked
        visible = true;
        actions.resumeQueue();
        if (!ended && !speaking && !thinking && !listening && !muted && !backoff.stopped()) listenSoon();
    }

    @Override
    protected void onPause() {
        super.onPause();
        visible = false;
        if (listening && ear != null) { ear.cancel(); listening = false; }
    }

    @Override
    protected void onDestroy() {
        if (actions == null) { super.onDestroy(); return; } // closed by the sign-in gate
        if (!ended) { ended = true; pendingSummary = CallLogic.summary(System.currentTimeMillis() - startMs, turns); WakeService.resume(this, "call"); }
        TaskProgress.removeListener(onTasks);
        main.removeCallbacksAndMessages(null);
        actions.dispose();
        ear.destroy();
        voice.shutdown();
        exec.shutdownNow();
        super.onDestroy();
    }
}
