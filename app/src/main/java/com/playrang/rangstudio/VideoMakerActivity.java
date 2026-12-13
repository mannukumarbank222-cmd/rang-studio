package com.playrang.rangstudio;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.MediaController;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** "वीडियो बनाओ": topic, story idea or script (typed or spoken) → Short (9:16) or Long (16:9) MP4 made on the phone. v5.1: story mode with characters. */
public class VideoMakerActivity extends Activity {
    static final String EXTRA_TOPIC = "topic", EXTRA_FORMAT = "format";
    private static final int REQ_STORAGE = 31, REQ_MIC = 32;

    private final Handler main = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private EditText topic;
    private boolean shortFmt = true, aiImages = true;
    private int minutes = 3;
    private final List<TextView> fmtChips = new ArrayList<>(), lenChips = new ArrayList<>(), imgChips = new ArrayList<>();
    private LinearLayout lenRow, progressBox, resultBox;
    private Switch music;
    private TextView makeBtn, status, mic, credits, summary, srcToggle, elapsed;
    private long startedAt;
    // v6.0: a live "⏱️ 0:42" so the user always sees that work is going on
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (worker == null || elapsed == null) return;
            elapsed.setText("⏱️ बीता समय " + VideoPlan.clock(System.currentTimeMillis() - startedAt));
            main.postDelayed(this, 1000);
        }
    };
    private ProgressBar bar;
    private VideoView player;
    private TextToSpeech tts;
    private boolean ttsReady, pendingStart;
    private VideoEngine engine;
    private Thread worker;
    private Uri lastUri;
    private String lastDescription;
    private Ear ear;

    private int dp(float v) { return Ui.dp(this, v); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.init(this);
        Ui.window(this);
        prefs = getSharedPreferences("mitra", MODE_PRIVATE);
        initTts();
        buildUi();
        Intent i = getIntent();
        String t = i.getStringExtra(EXTRA_TOPIC);
        String f = i.getStringExtra(EXTRA_FORMAT);
        if (t != null) topic.setText(t);
        if ("long".equals(f)) setFormat(false);
        if (t != null && !t.trim().isEmpty() && f != null && !f.isEmpty()) { pendingStart = true; maybeAutoStart(); }
    }

    private void initTts() {
        TextToSpeech.OnInitListener l = st -> main.post(() -> {
            ttsReady = st == TextToSpeech.SUCCESS;
            if (ttsReady) {
                int r = tts.setLanguage(new Locale("hi", "IN"));
                tts.setSpeechRate(0.95f);
                if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED)
                    Toast.makeText(this, "फ़ोन में हिंदी आवाज़ नहीं मिली — सेटिंग्स › ‘हिंदी आवाज़ डाउनलोड करें’।", Toast.LENGTH_LONG).show();
            }
            maybeAutoStart();
        });
        tts = Voice.hasGoogle(this) ? new TextToSpeech(this, l, Voice.GOOGLE_TTS) : new TextToSpeech(this, l);
    }

    private void maybeAutoStart() {
        if (pendingStart && ttsReady && worker == null) { pendingStart = false; start(); }
    }

    // ------------------------------------------------------------------ UI
    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        root.setFitsSystemWindows(true);
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(4), dp(4), dp(16), dp(4));
        header.setMinimumHeight(dp(56));
        TextView back = text("←", 24, Ui.TEXT, false);
        back.setGravity(Gravity.CENTER);
        Ui.touch(back);
        back.setBackground(Ui.ripple(null, 0x22000000));
        back.setContentDescription("वापस");
        back.setOnClickListener(v -> finish());
        header.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView title = text("🎬  वीडियो बनाओ", 20, Ui.TEXT, true);
        title.setPadding(dp(8), 0, 0, 0);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(header);

        ScrollView sv = new ScrollView(this);
        LinearLayout body = new Ui.MaxWidthColumn(this);
        body.setPadding(dp(16), dp(4), dp(16), dp(24));
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.gravity = Gravity.CENTER_HORIZONTAL;
        sv.addView(body, blp);
        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout c1 = card(body);
        c1.addView(text("किस पर वीडियो बनाऊँ?", 16, Ui.TEXT, true));
        c1.addView(text("विषय लिखिए या 🎤 दबाकर बोलिए — जैसे “पुरानी हवेली का रहस्य” (कहानी: किरदार आपस में बात करेंगे) या “सुबह जल्दी उठने के फ़ायदे”। अपनी पूरी स्क्रिप्ट भी दे सकते हैं।", 13, Ui.MUTED, false));
        LinearLayout tr = new LinearLayout(this);
        tr.setGravity(Gravity.CENTER_VERTICAL);
        topic = new EditText(this);
        topic.setHint("विषय या स्क्रिप्ट…");
        topic.setTextColor(Ui.TEXT);
        topic.setHintTextColor(Ui.MUTED);
        topic.setTextSize(16);
        topic.setMinHeight(dp(52));
        topic.setMaxLines(6);
        topic.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        topic.setBackground(Ui.round(Ui.INPUT_BG, dp(16)));
        topic.setPadding(dp(14), dp(10), dp(14), dp(10));
        tr.addView(topic, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        mic = text("🎤", 22, Color.WHITE, false);
        mic.setGravity(Gravity.CENTER);
        mic.setBackground(Ui.ripple(Ui.round(Ui.SAFFRON, dp(26)), 0x55FFFFFF));
        mic.setContentDescription("बोलकर विषय बताइए");
        mic.setOnClickListener(v -> dictate());
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(dp(52), dp(52));
        ml.leftMargin = dp(8);
        tr.addView(mic, ml);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tl.topMargin = dp(8);
        c1.addView(tr, tl);

        LinearLayout c2 = card(body);
        c2.addView(text("कैसा वीडियो?", 16, Ui.TEXT, true));
        LinearLayout fr = row();
        TextView sh = chip("📱 Short (9:16, 15-60 सेकंड)");
        TextView lo = chip("🖥️ Long (16:9, 2-10 मिनट)");
        sh.setOnClickListener(v -> setFormat(true));
        lo.setOnClickListener(v -> setFormat(false));
        fmtChips.add(sh);
        fmtChips.add(lo);
        fr.addView(sh, chipLp());
        fr.addView(lo, chipLp());
        c2.addView(wrap(fr));
        lenRow = row();
        for (final int m : new int[]{2, 3, 5, 10}) {
            TextView ch = chip(m + " मिनट");
            ch.setOnClickListener(v -> { minutes = m; refreshChips(); });
            lenChips.add(ch);
            lenRow.addView(ch, chipLp());
        }
        c2.addView(wrap(lenRow));
        c2.addView(text("चित्र", 15, Ui.TEXT, true));
        LinearLayout ir = row();
        TextView ai = chip("✨ AI चित्र + कार्टून");
        TextView ph = chip("⚡ तेज़: कार्टून / फ़ोटो");
        ai.setOnClickListener(v -> { aiImages = true; refreshChips(); });
        ph.setOnClickListener(v -> { aiImages = false; refreshChips(); });
        imgChips.add(ai);
        imgChips.add(ph);
        ir.addView(ai, chipLp());
        ir.addView(ph, chipLp());
        c2.addView(wrap(ir));
        c2.addView(text("AI चित्र मुफ़्त सेवा से बनते हैं (हर ~45 सेकंड 1 चित्र), इसलिए कुछ दृश्य AI चित्र होंगे और बाकी फ़ोन पर बने कार्टून दृश्य — दोनों में किरदार दिखेंगे। "
                + "‘तेज़’ में कहानी के सारे दृश्य कार्टून बनते हैं, जानकारी वाले वीडियो में असली फ़ोटो। तेज़ AI चित्र (एक साथ 3): सेटिंग्स › Pollinations key या चित्र बना सकने वाली Gemini key (वैकल्पिक)।", 12, Ui.MUTED, false));
        music = new Switch(this);
        music.setText("हल्का बैकग्राउंड संगीत");
        music.setTextColor(Ui.TEXT);
        music.setTextSize(15);
        music.setMinHeight(dp(48));
        music.setChecked(prefs.getBoolean("video_music", true));
        c2.addView(music);

        makeBtn = text("🎬  वीडियो बनाओ", 17, Color.WHITE, true);
        makeBtn.setGravity(Gravity.CENTER);
        makeBtn.setMinHeight(dp(54));
        makeBtn.setBackground(Ui.ripple(Ui.round(Ui.SAFFRON, dp(27)), 0x55FFFFFF));
        makeBtn.setOnClickListener(v -> { if (worker != null) cancel(); else start(); });
        LinearLayout.LayoutParams mb = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mb.topMargin = dp(4);
        mb.bottomMargin = dp(12);
        body.addView(makeBtn, mb);

        progressBox = card(body);
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        progressBox.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(12)));
        status = text("", 14, Ui.TEXT, false);
        progressBox.addView(status);
        elapsed = text("", 12.5f, Ui.SAFFRON_DARK, true);
        progressBox.addView(elapsed);
        progressBox.addView(text("बनते समय मित्र अस्त्र खुला रखें। आवाज़ें और चित्र अब साथ-साथ बनते हैं; बचा हुआ समय ऊपर दिखता है (इंटरनेट और फ़ोन पर निर्भर)।", 12, Ui.MUTED, false));
        progressBox.setVisibility(View.GONE);

        resultBox = card(body);
        player = new VideoView(this);
        resultBox.addView(player, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(320)));
        LinearLayout rr = row();
        TextView play = chip("▶️ चलाएँ");
        play.setOnClickListener(v -> { if (lastUri != null) open(new Intent(Intent.ACTION_VIEW).setDataAndType(lastUri, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)); });
        TextView share = chip("📤 शेयर करें");
        share.setOnClickListener(v -> share(null));
        TextView yt = chip("⬆️ YouTube पर डालें");
        yt.setOnClickListener(v -> share("com.google.android.youtube"));
        rr.addView(play, chipLp());
        rr.addView(share, chipLp());
        rr.addView(yt, chipLp());
        resultBox.addView(wrap(rr));
        summary = text("", 13, Ui.TEXT, false);
        resultBox.addView(summary);
        srcToggle = text("▸ स्रोत", 14, Ui.SAFFRON_DARK, true);
        srcToggle.setMinHeight(dp(44));
        srcToggle.setGravity(Gravity.CENTER_VERTICAL);
        srcToggle.setOnClickListener(v -> {
            boolean open = credits.getVisibility() != View.VISIBLE;
            credits.setVisibility(open ? View.VISIBLE : View.GONE);
            srcToggle.setText(open ? "▾ स्रोत" : "▸ स्रोत");
        });
        resultBox.addView(srcToggle);
        credits = text("", 11.5f, Ui.MUTED, false);
        credits.setTextIsSelectable(true);
        credits.setVisibility(View.GONE);
        resultBox.addView(credits);
        resultBox.setVisibility(View.GONE);

        setContentView(root);
        refreshChips();
    }

    private void setFormat(boolean s) { shortFmt = s; refreshChips(); }

    private void refreshChips() {
        style(fmtChips.get(0), shortFmt);
        style(fmtChips.get(1), !shortFmt);
        int[] ms = {2, 3, 5, 10};
        for (int i = 0; i < lenChips.size(); i++) style(lenChips.get(i), ms[i] == minutes);
        style(imgChips.get(0), aiImages);
        style(imgChips.get(1), !aiImages);
        lenRow.setVisibility(shortFmt ? View.GONE : View.VISIBLE);
    }

    private void style(TextView t, boolean on) {
        t.setTextColor(on ? Color.WHITE : Ui.SAFFRON_DARK);
        t.setBackground(Ui.ripple(on ? Ui.round(Ui.SAFFRON, dp(20)) : Ui.stroke(Ui.CHIP_BG, Ui.CHIP_STROKE, dp(1), dp(20)), 0x33F26A1B));
    }

    // ------------------------------------------------------------------ dictation
    private void dictate() {
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            return;
        }
        if (ear != null && ear.listening()) { ear.stop(); return; }
        if (ear == null) ear = new Ear(this, new Ear.Cb() {
            public void onListening() { mic.setText("■"); }
            public void onLevel(float l) { mic.setScaleX(1f + l * 0.25f); mic.setScaleY(1f + l * 0.25f); }
            public void onPartial(String t) { topic.setHint(t); }
            public void onFinal(String t) {
                mic.setText("🎤"); mic.setScaleX(1f); mic.setScaleY(1f);
                String cur = topic.getText().toString().trim();
                topic.setText(cur.isEmpty() ? t : cur + " " + t);
                topic.setSelection(topic.getText().length());
                topic.setHint("विषय या स्क्रिप्ट…");
            }
            public void onFail(int r, String m) {
                mic.setText("🎤"); mic.setScaleX(1f); mic.setScaleY(1f);
                topic.setHint("विषय या स्क्रिप्ट…");
                Toast.makeText(VideoMakerActivity.this, m, Toast.LENGTH_LONG).show();
            }
        });
        ear.start(Lang.srLocale(Lang.get(prefs.getString("lang", "auto")), prefs.getString("auto_sr", "hi-IN")), 30000, false);
    }

    // ------------------------------------------------------------------ making
    private void start() {
        final String t = topic.getText().toString().trim();
        if (t.isEmpty()) { Toast.makeText(this, "पहले विषय लिखिए या बोलिए", Toast.LENGTH_SHORT).show(); return; }
        if (!ttsReady) { pendingStart = true; status.setText("आवाज़ इंजन तैयार हो रहा है…"); progressBox.setVisibility(View.VISIBLE); return; }
        if (Build.VERSION.SDK_INT < 29 && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_STORAGE);
            return;
        }
        prefs.edit().putBoolean("video_music", music.isChecked()).apply();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        progressBox.setVisibility(View.VISIBLE);
        resultBox.setVisibility(View.GONE);
        makeBtn.setText("■  रोकें");
        bar.setProgress(0);
        final boolean sf = shortFmt, ai = aiImages, mu = music.isChecked();
        final int mins = minutes;
        engine = new VideoEngine(this, tts, prefs.getString("gemini_key", ""), prefs.getString("gemini_model", "gemini-flash-latest"),
                (pct, msg) -> main.post(() -> { if (pct >= 0) bar.setProgress(pct); status.setText(msg); }));
        final VideoEngine e = engine;
        worker = new Thread(() -> {
            try {
                final VideoEngine.Result r = e.make(t, sf, mins, mu, ai);
                main.post(() -> done(r, null));
            } catch (InterruptedException ie) {
                main.post(() -> done(null, "वीडियो बनाना रोक दिया।"));
            } catch (Throwable ex) {
                final String m = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
                main.post(() -> done(null, e.cancelled.get() ? "वीडियो बनाना रोक दिया।" : "वीडियो नहीं बन पाया: " + m));
            }
        }, "mitra-video");
        worker.start();
        startedAt = System.currentTimeMillis();
        main.removeCallbacks(tick);
        main.post(tick);
    }

    private void cancel() {
        if (engine != null) engine.cancel();
        status.setText("रोक रहा हूँ…");
    }

    private void done(VideoEngine.Result r, String err) {
        worker = null;
        main.removeCallbacks(tick);
        if (elapsed != null) elapsed.setText(r != null && r.timing != null && !r.timing.isEmpty() ? r.timing
                : "⏱️ " + VideoPlan.clock(System.currentTimeMillis() - startedAt));
        engine = null;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        makeBtn.setText("🎬  एक और वीडियो बनाओ");
        if (isFinishing() || isDestroyed()) return;
        if (r == null || r.uri == null) {
            status.setText(err == null ? "वीडियो नहीं बन पाया।" : err);
            return;
        }
        lastUri = r.uri;
        int sec = (int) Math.round(r.seconds);
        status.setText("✅ “" + r.title + "” तैयार — " + (sec / 60 > 0 ? sec / 60 + " मिनट " : "") + sec % 60 + " सेकंड। गैलरी › Movies › Mitra में सेव है।");
        resultBox.setVisibility(View.VISIBLE);
        summary.setText("🖼️ " + r.summary + (r.descUri != null ? "\n📝 विवरण (YouTube description): Download › Mitra › " + r.descName : ""));
        lastDescription = r.description;
        credits.setText(r.sources + (r.credits == null || r.credits.isEmpty() ? "" : "\n\n" + r.credits));
        credits.setVisibility(View.GONE);
        srcToggle.setText("▸ स्रोत");
        try {
            player.setVideoURI(r.uri);
            MediaController mc = new MediaController(this);
            mc.setAnchorView(player);
            player.setMediaController(mc);
            player.setOnPreparedListener(mp -> player.start());
        } catch (Exception ignored) { }
    }

    private void share(String pkg) {
        if (lastUri == null) return;
        Intent s = new Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, lastUri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        if (lastDescription != null && !lastDescription.isEmpty()) s.putExtra(Intent.EXTRA_TEXT, lastDescription);
        if (pkg != null) {
            s.setPackage(pkg);
            try { startActivity(s); return; } catch (Exception e) {
                Toast.makeText(this, "YouTube ऐप नहीं मिला — शेयर में से चुनिए", Toast.LENGTH_SHORT).show();
                s.setPackage(null);
            }
        }
        open(Intent.createChooser(s, "वीडियो शेयर करें"));
    }

    private void open(Intent i) {
        try { startActivity(i); } catch (Exception e) { Toast.makeText(this, "खोल नहीं पाया", Toast.LENGTH_SHORT).show(); }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        boolean ok = res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED;
        if (code == REQ_STORAGE) { if (ok) start(); else Toast.makeText(this, "वीडियो सेव करने के लिए स्टोरेज की अनुमति चाहिए", Toast.LENGTH_LONG).show(); }
        if (code == REQ_MIC && ok) dictate();
    }

    @Override
    protected void onDestroy() {
        if (engine != null) engine.cancel();
        if (ear != null) ear.destroy();
        if (tts != null) { tts.stop(); tts.shutdown(); }
        super.onDestroy();
    }

    // ------------------------------------------------------------------ view helpers
    private LinearLayout card(LinearLayout body) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(Ui.round(Ui.SURFACE, dp(18)));
        c.setElevation(dp(1.5f));
        c.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        body.addView(c, lp);
        return c;
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setPadding(0, dp(6), 0, dp(6));
        return r;
    }

    private View wrap(LinearLayout r) {
        android.widget.HorizontalScrollView h = new android.widget.HorizontalScrollView(this);
        h.setHorizontalScrollBarEnabled(false);
        h.addView(r);
        return h;
    }

    private LinearLayout.LayoutParams chipLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
        lp.rightMargin = dp(8);
        return lp;
    }

    private TextView chip(String s) {
        TextView t = text(s, 14, Ui.SAFFRON_DARK, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(14), 0, dp(14), 0);
        t.setClickable(true);
        return t;
    }

    private TextView text(String s, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        t.setTextColor(color);
        t.setLineSpacing(dp(2), 1f);
        t.setPadding(0, dp(3), 0, dp(3));
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }
}
