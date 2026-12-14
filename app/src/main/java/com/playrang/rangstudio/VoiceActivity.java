package com.playrang.rangstudio;

import android.Manifest;
import android.app.Activity;
import android.app.KeyguardManager;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * v5.0 assistant sheet (Google-Assistant style): opened by the wake word, the assist gesture (long-press Home / power
 * when Mitra is the default assistant), or the chat. Coloured dots while listening, live transcript, answer card,
 * suggestion chips, keyboard → chat. Listens right away, answers by voice, then listens a few seconds for a follow-up.
 * Every listening failure is shown AND spoken (see {@link Ear}).
 */
public class VoiceActivity extends Activity implements ActionHandler.Host {
    static final String EXTRA_CMD = "cmd", EXTRA_ASSIST = "assist";
    private static final long FOLLOW_UP_MS = 7000;
    static final String[] CHIPS = {"टॉर्च जलाओ", "आज का मौसम कैसा है?", "🎬 वीडियो बनाओ", "मेरे मैसेज पढ़ो", "YouTube पर भजन चलाओ", "सुबह 6 बजे का अलार्म लगाओ"};

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService exec = Executors.newFixedThreadPool(2);
    private SharedPreferences prefs;
    private ActionHandler actions;
    private Voice voice;
    private Ear ear;
    private boolean busy, leftForAction, destroyed, followingUp;
    private boolean userSpoke;
    private String lastUserText = "";
    private int noticeShown;

    private TextView heard, answer, hint;
    private LinearLayout choiceBox;
    private HorizontalScrollView chipBar;
    private DotsView dots;

    private Lang lang() { return Lang.get(prefs.getString("lang", "auto")); }
    private int dp(float v) { return Ui.dp(this, v); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (SignInGate.blocked(this)) return; // v6.1: locked until Google sign-in
        Ui.init(this);
        prefs = getSharedPreferences("mitra", MODE_PRIVATE);
        WakeService.pause(this, "voice", 0);
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true); }
        else getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        try { ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).cancel(WakeService.NOTIF_WAKE); } catch (Exception ignored) { }
        actions = new ActionHandler(this, this, exec);
        voice = new Voice(this, this::lang);
        voice.setNotice((kind, msg) -> {
            if (noticeShown++ > 2) return;
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
            if (kind == Voice.N_NO_ENGINE || kind == Voice.N_VOLUME_ZERO) hint.setText(msg);
        });
        ear = new Ear(this, new EarCb());
        buildUi();
        final boolean gem = prefs.getString("gemini_key", "").trim().length() > 10;
        try { exec.execute(() -> AiClient.warmUp(gem)); } catch (Exception ignored) { }
        handle(getIntent());
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (actions == null || SignInGate.blocked(this)) return; // v6.2: signed out meanwhile → locked
        ear.cancel();
        handle(i);
    }

    private void handle(Intent i) {
        String cmd = i == null ? null : i.getStringExtra(EXTRA_CMD);
        boolean assist = i != null && i.getBooleanExtra(EXTRA_ASSIST, false);
        leftForAction = false;
        if (cmd != null && cmd.trim().length() > 0) { process(cmd.trim()); return; }
        answer.setText("");
        heard.setText("");
        if (assist) listen(false); // Google-style: start listening at once
        else {
            // wake word: a short spoken acknowledgement (no beep), then listen
            hint.setText("जी, बोलिए…");
            voice.speak(UserName.wakeReply(Profile.callName(this)), true, () -> listen(false));
        }
    }

    // ------------------------------------------------------------------ UI
    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.BOTTOM);
        root.setBackgroundColor(Color.parseColor("#66000000"));
        root.setFitsSystemWindows(true);
        root.setOnClickListener(v -> finish());

        LinearLayout sheet = new Ui.MaxWidthColumn(this, 600);
        GradientDrawable bg = Ui.round(Ui.SURFACE, 0);
        float r = dp(28);
        bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        sheet.setBackground(bg);
        sheet.setPadding(dp(18), dp(10), dp(18), dp(14));
        sheet.setClickable(true);
        sheet.setElevation(dp(12));

        View grip = new View(this);
        grip.setBackground(Ui.round(Ui.CHIP_STROKE, dp(3)));
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(dp(36), dp(4));
        gl.gravity = Gravity.CENTER_HORIZONTAL;
        gl.bottomMargin = dp(6);
        sheet.addView(grip, gl);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        ImageView av = new ImageView(this);
        av.setImageResource(R.mipmap.ic_launcher_round);
        av.setContentDescription(UserName.APP_HI);
        top.addView(av, new LinearLayout.LayoutParams(dp(28), dp(28)));
        hint = new TextView(this);
        hint.setTextSize(14);
        hint.setTextColor(Ui.MUTED);
        hint.setPadding(dp(10), 0, dp(4), 0);
        hint.setMaxLines(2);
        top.addView(hint, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView kb = iconBtn("⌨️", "लिखकर पूछें (चैट खोलें)");
        kb.setOnClickListener(v -> {
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            finish();
        });
        top.addView(kb, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView close = iconBtn("✕", "बंद करें");
        close.setOnClickListener(v -> finish());
        top.addView(close, new LinearLayout.LayoutParams(dp(48), dp(48)));
        sheet.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        heard = new TextView(this);
        heard.setTextSize(22);
        heard.setTextColor(Ui.TEXT);
        heard.setPadding(0, dp(6), 0, dp(2));
        heard.setMaxLines(3);
        heard.setEllipsize(android.text.TextUtils.TruncateAt.START);
        sheet.addView(heard);

        ScrollView sv = new ScrollView(this) {
            @Override
            protected void onMeasure(int w, int h) {
                int max = (int) (getResources().getDisplayMetrics().heightPixels * 0.42f);
                int size = MeasureSpec.getSize(h);
                if (MeasureSpec.getMode(h) == MeasureSpec.UNSPECIFIED || size > max) h = MeasureSpec.makeMeasureSpec(max, MeasureSpec.AT_MOST);
                super.onMeasure(w, h);
            }
        };
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        answer = new TextView(this);
        answer.setTextSize(17);
        answer.setTextColor(Ui.TEXT);
        answer.setLineSpacing(dp(3), 1f);
        answer.setPadding(0, dp(6), 0, dp(6));
        answer.setOnClickListener(v -> { if (answer.length() > 0) voice.speak(answer.getText().toString()); });
        content.addView(answer);
        choiceBox = new LinearLayout(this);
        choiceBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(choiceBox, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        sv.addView(content, new android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        sheet.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        chipBar = new HorizontalScrollView(this);
        chipBar.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = new LinearLayout(this);
        chips.setPadding(0, dp(4), 0, dp(4));
        for (final String c : CHIPS) {
            TextView chip = new TextView(this);
            chip.setText(c);
            chip.setTextSize(14);
            chip.setTextColor(Ui.TEXT);
            chip.setGravity(Gravity.CENTER);
            Ui.oneLine(chip);
            chip.setBackground(Ui.chip(this));
            chip.setPadding(dp(14), 0, dp(14), 0);
            chip.setOnClickListener(v -> { ear.cancel(); voice.stop(); process(c.replace("🎬 ", "")); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
            lp.rightMargin = dp(8);
            chips.addView(chip, lp);
        }
        chipBar.addView(chips);
        sheet.addView(chipBar);

        dots = new DotsView(this);
        dots.setClickable(true);
        dots.setContentDescription("बोलने के लिए टैप करें");
        dots.setOnClickListener(v -> {
            if (ear.listening()) ear.stop();
            else { voice.stop(); listen(false); }
        });
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(64));
        dl.topMargin = dp(4);
        sheet.addView(dots, dl);

        root.addView(sheet, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(root);
        sheet.setTranslationY(dp(200));
        sheet.animate().translationY(0).setDuration(220).start();
    }

    private TextView iconBtn(String t, String desc) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
        v.setGravity(Gravity.CENTER);
        v.setTextColor(Ui.MUTED);
        v.setBackground(Ui.ripple(null, 0x22000000));
        v.setContentDescription(desc);
        Ui.touch(v);
        return v;
    }

    // ------------------------------------------------------------------ Host
    @Override
    public void botSay(String text) {
        runOnUiThread(() -> {
            answer.setText(MainActivity.clean(text));
            chipBar.setVisibility(View.GONE);
            dots.setMode(DotsView.SPEAK);
            voice.speak(text, true, this::followUp);
        });
    }

    @Override
    public void showChoices(String question, List<String> labels, int generation) {
        runOnUiThread(() -> {
            answer.setText(question);
            choiceBox.removeAllViews();
            for (int i = 0; i < labels.size(); i++) {
                final int idx = i;
                TextView o = new TextView(this);
                o.setText((labels.size() > 2 ? (i + 1) + ".  " : "") + labels.get(i));
                o.setTextSize(15);
                o.setTextColor(Ui.SAFFRON_DARK);
                o.setTypeface(Typeface.DEFAULT_BOLD);
                o.setBackground(Ui.chip(this));
                o.setPadding(dp(14), dp(10), dp(14), dp(10));
                o.setMinHeight(dp(48));
                o.setGravity(Gravity.CENTER_VERTICAL);
                o.setOnClickListener(v -> { choiceBox.removeAllViews(); ear.cancel(); actions.choose(generation, idx); });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.topMargin = dp(6);
                choiceBox.addView(o, lp);
            }
            dots.setMode(DotsView.SPEAK);
            voice.speak(question, true, () -> listen(true));
        });
    }

    // ------------------------------------------------------------------ processing
    private void process(String text) {
        heard.setText(text);
        heard.setTextColor(Ui.TEXT);
        chipBar.setVisibility(View.GONE);
        userSpoke = true;
        lastUserText = text;
        String learned = Lang.learn(prefs.getString("auto_sr", "hi-IN"), text);
        if (learned != null) prefs.edit().putString("auto_sr", learned).apply();
        choiceBox.removeAllViews();
        if (Convo.isStop(text) && !Agent.isRunning()) { voice.speak("ठीक है।", true, this::finish); return; }
        try {
            if (actions.handlePending(text)) return;
            if (actions.tryLocal(text)) return;
        } catch (Exception ignored) { }
        if (busy) { botSay("एक पल, पिछले सवाल का जवाब आ रहा है।"); return; }
        busy = true;
        dots.setMode(DotsView.THINK);
        hint.setText("सोच रहा हूँ…");
        answer.setText("");
        Convo.add("user", text);
        final List<String[]> snap = Convo.snapshot();
        if (CommandParser.looksLikeCommand(text)) {
            snap.set(snap.size() - 1, new String[]{"user", text
                    + "\n\n(ऐप का नोट: यह फ़ोन पर कोई काम कराने का आदेश लगता है। अगर ऐसा है तो एक छोटा वाक्य लिखो और आख़िर में ठीक एक सही [[ACTION:...]] टैग लगाओ। "
                    + "कई कदमों वाला काम हो तो [[ACTION:agent|...]] लगाओ।)"});
        }
        final String key = prefs.getString("gemini_key", ""), model = prefs.getString("gemini_model", "gemini-flash-latest");
        final Runnable slow = () -> { if (busy && !destroyed) voice.speak("एक पल, सोच रहा हूँ।", true, null); };
        main.postDelayed(slow, 6000);
        final Runnable stuck = () -> { if (busy && !destroyed) { busy = false; botSay(AiClient.sorry()); } };
        main.postDelayed(stuck, 45000); // never stay silent if the network hangs
        final SentenceBuffer buf = new SentenceBuffer();
        final boolean[] spokeAny = {false};
        final String langLine = Lang.aiLine(lang(), text);
        try {
            exec.execute(() -> {
                final AiClient.Result r = AiClient.askStream(snap, key, model, langLine, 12, delta -> {
                    final List<String> ready = buf.push(delta);
                    final String vis = buf.visible();
                    main.post(() -> {
                        if (destroyed || !busy) return;
                        main.removeCallbacks(slow);
                        answer.setText(MainActivity.clean(vis));
                        dots.setMode(DotsView.SPEAK);
                        for (String s1 : ready) { spokeAny[0] = true; voice.queue(s1); }
                    });
                });
                main.post(() -> {
                    main.removeCallbacks(slow);
                    main.removeCallbacks(stuck);
                    if (destroyed || !busy) return;
                    busy = false;
                    String shown;
                    try {
                        String t = r.text == null || r.text.trim().isEmpty() ? (buf.text().isEmpty() ? AiClient.sorry() : buf.text()) : r.text;
                        shown = MainActivity.clean(actions.runTags(t));
                    } catch (Exception e) { shown = AiClient.sorry(); }
                    if (shown.isEmpty()) shown = "ठीक है! 👍";
                    Convo.add("assistant", shown);
                    answer.setText(shown);
                    hint.setText(UserName.APP_HI);
                    dots.setMode(DotsView.SPEAK);
                    if (spokeAny[0]) {
                        String rest = buf.flush();
                        voice.speak(rest, false, this::followUp);
                    } else voice.speak(shown, true, this::followUp);
                });
            });
        } catch (Exception e) {
            busy = false;
            botSay(AiClient.sorry());
        }
    }

    private void followUp() {
        if (leftForAction || destroyed) return;
        if (Agent.isRunning()) { main.postDelayed(this::finish, 600); return; } // the agent works in other apps now
        listen(true);
    }

    // ------------------------------------------------------------------ listening
    private void listen(boolean followUp) {
        if (destroyed || leftForAction) return;
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            String m = "माइक की अनुमति चाहिए — मित्र अस्त्र ऐप खोलकर 🎤 दबाइए और अनुमति दीजिए।";
            answer.setText(m);
            voice.speak(m);
            return;
        }
        followingUp = followUp;
        dots.setMode(DotsView.IDLE);
        hint.setText(followUp ? "और कुछ? बोलिए…" : "बोलिए…");
        ear.start(Lang.srLocale(lang(), prefs.getString("auto_sr", "hi-IN")), followUp ? FOLLOW_UP_MS : 12000, true);
    }

    private final class EarCb implements Ear.Cb {
        public void onListening() { dots.setMode(DotsView.LISTEN); }
        public void onLevel(float l) { dots.setLevel(l); }
        public void onPartial(String t) {
            heard.setText(t);
            heard.setTextColor(Ui.MUTED);
            chipBar.setVisibility(View.GONE);
        }
        public void onFinal(String t) {
            dots.setMode(DotsView.THINK);
            String w = WakeWord.split(t); // "मित्र, ..." said again
            if (w != null && w.isEmpty()) { voice.speak(UserName.wakeReply(Profile.callName(VoiceActivity.this)), true, () -> listen(false)); return; }
            process(w != null ? w : t);
        }
        public void onFail(int reason, String msg) {
            dots.setMode(DotsView.IDLE);
            if (reason == EarPolicy.R_SILENCE && followingUp) {
                // the user is done talking: stay visible a moment, then close
                hint.setText("बोलने के लिए नीचे रंगीन बिंदुओं पर टैप करें");
                main.postDelayed(() -> { if (!destroyed && !ear.listening() && !busy && !voice.isSpeaking()) finish(); }, 5000);
                return;
            }
            hint.setText("बोलने के लिए नीचे टैप करें");
            answer.setText(msg);
            if (heard.length() == 0) chipBar.setVisibility(View.VISIBLE);
            voice.speak(msg, true, null);
            if (reason == EarPolicy.R_NO_RECOGNIZER) offerRecognizerInstall();
        }
    }

    private void offerRecognizerInstall() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("market://details?id=com.google.android.tts")));
        } catch (Exception ignored) { }
    }

    // ------------------------------------------------------------------ starting other apps from the lock screen
    @Override
    public void startActivity(Intent intent, Bundle options) {
        // v6.2: the sign-in gate opens before this screen is built (v6.1: ear was null here → the gate never opened)
        if (actions == null) { super.startActivity(intent, options); return; }
        boolean internal = intent.getComponent() != null && getPackageName().equals(intent.getComponent().getPackageName());
        if (!internal) leftForAction = true;
        ear.cancel();
        KeyguardManager km = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        boolean locked = km != null && km.isKeyguardLocked();
        boolean call = Intent.ACTION_CALL.equals(intent.getAction());
        boolean resolvable = intent.resolveActivity(getPackageManager()) != null;
        if (locked && !call && resolvable && Build.VERSION.SDK_INT >= 26) {
            final Intent in = intent;
            final Bundle op = options;
            km.requestDismissKeyguard(this, new KeyguardManager.KeyguardDismissCallback() {
                @Override public void onDismissSucceeded() { try { VoiceActivity.super.startActivity(in, op); } catch (Exception ignored) { } }
            });
            return;
        }
        super.startActivity(intent, options);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        boolean ok = res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED;
        actions.onPermissionResult(code, ok);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (actions == null || SignInGate.blocked(this)) return; // v6.2
        actions.resumeQueue();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (leftForAction && !isChangingConfigurations()) finish();
    }

    @Override
    protected void onDestroy() {
        if (actions == null) { super.onDestroy(); return; } // closed by the sign-in gate before it was built
        destroyed = true;
        WakeGuard.GLOBAL.report(userSpoke, System.currentTimeMillis()); // false-trigger learning for the wake word
        actions.dispose();
        main.removeCallbacksAndMessages(null);
        ear.destroy();
        voice.shutdown();
        exec.shutdown();
        WakeService.resume(this, "voice");
        super.onDestroy();
    }
}
