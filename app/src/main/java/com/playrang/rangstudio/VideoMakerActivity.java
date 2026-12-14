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

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * "वीडियो बनाओ": topic, story idea or script (typed or spoken) → MP4 made on the phone. v5.1: story mode with characters.
 * v6.1: video kinds (bhajan with lyrics, wishes, cartoon, kids moral story, shayari, news explainer, facts, motivation,
 * product ad, slideshow from gallery photos), 9:16 or 16:9 at any length, made in {@link VideoService} (keeps going in
 * the background and during a 📞 call) with live progress from {@link TaskProgress}.
 */
public class VideoMakerActivity extends Activity {
    static final String EXTRA_TOPIC = "topic", EXTRA_FORMAT = "format", EXTRA_KIND = "kind", EXTRA_SHOW = "show_result", EXTRA_PICK = "pick_photos";
    private static final int REQ_STORAGE = 31, REQ_MIC = 32, REQ_PHOTOS = 33;
    static final int[] LENGTHS = {0, 2, 3, 5, 10};
    static final int MAX_PHOTOS = 30;

    private final Handler main = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private EditText topic;
    private boolean vertical = true, aiImages = true, kindTouched;
    private int minutes = 0;
    private VideoKind kind = VideoKind.AUTO;
    private final List<String> photos = new ArrayList<>();
    private final List<TextView> fmtChips = new ArrayList<>(), lenChips = new ArrayList<>(), imgChips = new ArrayList<>(), kindChips = new ArrayList<>();
    private LinearLayout lenRow, progressBox, resultBox;
    private Switch music;
    private TextView makeBtn, status, mic, credits, summary, srcToggle, elapsed, photoBtn;
    private String myTask;          // the TaskProgress id this screen shows
    private boolean shownDone;
    private final Runnable tick = new Runnable() {
        @Override public void run() { refreshProgress(); if (myTask != null) main.postDelayed(this, 1000); }
    };
    private final Runnable onTasks = () -> main.post(this::refreshProgress);
    private ProgressBar bar;
    private VideoView player;
    private Uri lastUri;
    private String lastDescription;
    private Ear ear;

    private int dp(float v) { return Ui.dp(this, v); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.init(this);
        Ui.window(this);
        if (SignInGate.blocked(this)) return;
        prefs = getSharedPreferences("mitra", MODE_PRIVATE);
        buildUi();
        TaskProgress.addListener(onTasks);
        handle(getIntent(), b == null);
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (SignInGate.blocked(this)) return; // v6.2: signed out meanwhile → locked
        setIntent(i);
        handle(i, true);
    }

    private void handle(Intent i, boolean fresh) {
        String t = i.getStringExtra(EXTRA_TOPIC);
        String f = i.getStringExtra(EXTRA_FORMAT);
        String k = i.getStringExtra(EXTRA_KIND);
        if (t != null) topic.setText(t);
        VideoKind vk = k != null ? VideoKind.byId(k) : t != null ? VideoKind.detect(t) : null;
        if (vk != null) setKind(vk, false);
        if (f != null && !f.isEmpty()) setFormat(VideoKind.verticalFor(f, kind));
        // a job already running (started from chat / a call / earlier): show its live progress
        String cur = VideoService.currentTask();
        if (myTask == null && cur != null) attach(cur);
        if (i.getBooleanExtra(EXTRA_SHOW, false) && VideoService.lastResult != null && myTask == null) showResult(VideoService.lastResult);
        if (!fresh) return;
        if (kind == VideoKind.SLIDESHOW && photos.isEmpty() && (i.getBooleanExtra(EXTRA_PICK, false) || (t != null && f != null))) { main.postDelayed(this::pickPhotos, 400); return; }
        if (t != null && !t.trim().isEmpty() && f != null && !f.isEmpty() && kind != VideoKind.SLIDESHOW) main.post(this::start);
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
        // v6.1: what kind of video (bhajan, wishes, cartoon, kids story, shayari, news, facts, motivation, ad, photo slideshow)
        c2.addView(text("कैसा वीडियो?", 16, Ui.TEXT, true));
        LinearLayout kr1 = row(), kr2 = row();
        for (int k = 0; k < VideoKind.ALL.length; k++) {
            final VideoKind vk = VideoKind.ALL[k];
            TextView ch = chip(vk.label);
            ch.setOnClickListener(v -> setKind(vk, true));
            kindChips.add(ch);
            (k < 6 ? kr1 : kr2).addView(ch, chipLp());
        }
        c2.addView(wrap(kr1));
        c2.addView(wrap(kr2));
        photoBtn = chip("🖼️ गैलरी से फ़ोटो चुनें");
        photoBtn.setOnClickListener(v -> pickPhotos());
        c2.addView(photoBtn, chipLp());
        c2.addView(text("आकार", 15, Ui.TEXT, true));
        LinearLayout fr = row();
        TextView sh = chip("📱 9:16 (Shorts / Reels)");
        TextView lo = chip("🖥️ 16:9 (YouTube)");
        sh.setOnClickListener(v -> setFormat(true));
        lo.setOnClickListener(v -> setFormat(false));
        fmtChips.add(sh);
        fmtChips.add(lo);
        fr.addView(sh, chipLp());
        fr.addView(lo, chipLp());
        c2.addView(wrap(fr));
        c2.addView(text("लंबाई", 15, Ui.TEXT, true));
        lenRow = row();
        for (final int m : LENGTHS) {
            TextView ch = chip(m == 0 ? "⚡ छोटा (15-60 सेकंड)" : m + " मिनट");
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
        c2.addView(text("AI चित्र मुफ़्त सेवा से बनते हैं (हर ~45 सेकंड 1 चित्र), इसलिए कुछ दृश्य AI चित्र होंगे और बाकी फ़ोन पर बने दृश्य। किरदार हर दृश्य में एक जैसे दिखें, इसके लिए हर किरदार का "
                + "एक तय रूप और बीज (seed) इस्तेमाल होता है; हर चित्र पर धीमा कैमरा मूवमेंट (Ken Burns) और कैप्शन। तेज़ AI चित्र (एक साथ 3): सेटिंग्स › Pollinations key या चित्र बना सकने वाली Gemini key (वैकल्पिक)।", 12, Ui.MUTED, false));
        music = new Switch(this);
        music.setText("बैकग्राउंड संगीत (वीडियो के मूड के हिसाब से)");
        music.setTextColor(Ui.TEXT);
        music.setTextSize(15);
        music.setMinHeight(dp(48));
        music.setChecked(prefs.getBoolean("video_music", true));
        c2.addView(music);

        makeBtn = text("🎬  वीडियो बनाओ", 17, Color.WHITE, true);
        makeBtn.setGravity(Gravity.CENTER);
        makeBtn.setMinHeight(dp(54));
        makeBtn.setBackground(Ui.ripple(Ui.round(Ui.SAFFRON, dp(27)), 0x55FFFFFF));
        makeBtn.setOnClickListener(v -> { if (myTask != null) cancel(); else start(); });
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
        progressBox.addView(text("वीडियो बैकग्राउंड में बनता रहेगा — चाहें तो यह स्क्रीन बंद करें, दूसरा ऐप खोलें या 📞 कॉल पर मित्र अस्त्र से पूछें “वीडियो कहाँ तक पहुँचा?”। "
                + "तैयार होते ही नोटिफ़िकेशन आएगा।", 12, Ui.MUTED, false));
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

    private void setFormat(boolean v) { vertical = v; refreshChips(); }

    /** v6.1: a kind brings its usual aspect (news → 16:9, the rest 9:16) unless the user already picked one. */
    private void setKind(VideoKind k, boolean byTap) {
        kind = k;
        if (byTap) kindTouched = true;
        vertical = k.vertical;
        if (k == VideoKind.SLIDESHOW) aiImages = false;
        if (topic != null) topic.setHint(hintFor(k));
        refreshChips();
        if (byTap && k == VideoKind.SLIDESHOW && photos.isEmpty()) pickPhotos();
    }

    private static String hintFor(VideoKind k) {
        switch (k.id) {
            case "bhajan": return "जैसे: शिव भजन, हनुमान आरती…";
            case "wish": return "जैसे: सोनू का जन्मदिन, दिवाली की शुभकामना…";
            case "shayari": return "जैसे: दोस्ती पर शायरी…";
            case "kids": return "जैसे: ईमानदार लकड़हारा…";
            case "cartoon": return "जैसे: शेर और चूहा…";
            case "news": return "जैसे: बजट 2026 में क्या है…";
            case "facts": return "जैसे: अंतरिक्ष के रोचक तथ्य…";
            case "motivation": return "जैसे: हार मत मानो…";
            case "ad": return "जैसे: मेरी मिठाई की दुकान — ताज़ी मिठाइयाँ…";
            case "slideshow": return "शीर्षक (वैकल्पिक): जैसे गोवा ट्रिप…";
            default: return "विषय या स्क्रिप्ट…";
        }
    }

    private void refreshChips() {
        if (fmtChips.isEmpty()) return;
        style(fmtChips.get(0), vertical);
        style(fmtChips.get(1), !vertical);
        for (int i = 0; i < lenChips.size(); i++) style(lenChips.get(i), LENGTHS[i] == minutes);
        style(imgChips.get(0), aiImages);
        style(imgChips.get(1), !aiImages);
        for (int i = 0; i < kindChips.size(); i++) style(kindChips.get(i), VideoKind.ALL[i] == kind);
        boolean slide = kind == VideoKind.SLIDESHOW;
        photoBtn.setVisibility(slide ? View.VISIBLE : View.GONE);
        photoBtn.setText(photos.isEmpty() ? "🖼️ गैलरी से फ़ोटो चुनें" : "🖼️ " + photos.size() + " फ़ोटो चुनी गईं — बदलें");
        style(photoBtn, !photos.isEmpty());
        for (TextView t : imgChips) t.setVisibility(slide ? View.GONE : View.VISIBLE);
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

    // ------------------------------------------------------------------ gallery photos (slideshow)
    private void pickPhotos() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try { startActivityForResult(Intent.createChooser(i, "स्लाइडशो के लिए फ़ोटो चुनें"), REQ_PHOTOS); }
        catch (Exception e) { Toast.makeText(this, "फ़ोटो चुनने वाला ऐप नहीं मिला", Toast.LENGTH_LONG).show(); }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_PHOTOS || res != RESULT_OK || data == null) return;
        final List<Uri> uris = new ArrayList<>();
        if (data.getClipData() != null) for (int k = 0; k < data.getClipData().getItemCount() && uris.size() < MAX_PHOTOS; k++) uris.add(data.getClipData().getItemAt(k).getUri());
        else if (data.getData() != null) uris.add(data.getData());
        if (uris.isEmpty()) return;
        photoBtn.setText("⏳ फ़ोटो तैयार कर रहा हूँ…");
        new Thread(() -> {
            // copied into the app's own cache (smaller, upright), so the background service can read them later
            File dir = new File(getCacheDir(), "slides");
            VideoEngine.deleteAll(dir);
            dir.mkdirs();
            final List<String> got = new ArrayList<>();
            for (int k = 0; k < uris.size(); k++) {
                File f = new File(dir, "s" + k + ".jpg");
                if (copyPhoto(uris.get(k), f)) got.add(f.getAbsolutePath());
            }
            main.post(() -> {
                photos.clear();
                photos.addAll(got);
                refreshChips();
                Toast.makeText(this, got.isEmpty() ? "फ़ोटो नहीं खुल पाईं" : got.size() + " फ़ोटो चुनी गईं ✅ — अब “वीडियो बनाओ” दबाइए", Toast.LENGTH_LONG).show();
            });
        }, "mitra-photos").start();
    }

    private boolean copyPhoto(Uri u, File out) {
        try {
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            try (java.io.InputStream in = getContentResolver().openInputStream(u)) { android.graphics.BitmapFactory.decodeStream(in, null, o); }
            if (o.outWidth <= 0) return false;
            int sample = 1;
            while (Math.max(o.outWidth, o.outHeight) / (sample * 2) >= 1600) sample *= 2;
            android.graphics.BitmapFactory.Options o2 = new android.graphics.BitmapFactory.Options();
            o2.inSampleSize = sample;
            android.graphics.Bitmap bm;
            try (java.io.InputStream in = getContentResolver().openInputStream(u)) { bm = android.graphics.BitmapFactory.decodeStream(in, null, o2); }
            if (bm == null) return false;
            int rot = 0;
            try (java.io.InputStream in = getContentResolver().openInputStream(u)) {
                int or = new android.media.ExifInterface(in).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1);
                rot = or == 6 ? 90 : or == 3 ? 180 : or == 8 ? 270 : 0;
            } catch (Exception ignored) { }
            if (rot != 0) {
                android.graphics.Matrix m = new android.graphics.Matrix();
                m.postRotate(rot);
                android.graphics.Bitmap r = android.graphics.Bitmap.createBitmap(bm, 0, 0, bm.getWidth(), bm.getHeight(), m, true);
                if (r != bm) bm.recycle();
                bm = r;
            }
            try (java.io.FileOutputStream fo = new java.io.FileOutputStream(out)) { bm.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, fo); }
            bm.recycle();
            return out.length() > 0;
        } catch (Throwable e) { return false; }
    }

    // ------------------------------------------------------------------ making (v6.1: in VideoService)
    private void start() {
        String t = topic.getText().toString().trim();
        if (kind == VideoKind.SLIDESHOW) {
            if (photos.isEmpty()) { pickPhotos(); return; }
        } else if (t.isEmpty()) { Toast.makeText(this, "पहले विषय लिखिए या बोलिए", Toast.LENGTH_SHORT).show(); return; }
        if (Build.VERSION.SDK_INT < 29 && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_STORAGE);
            return;
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                && !prefs.getBoolean("video_notif_asked", false)) {
            prefs.edit().putBoolean("video_notif_asked", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 34); // optional: "वीडियो तैयार" notification
        }
        prefs.edit().putBoolean("video_music", music.isChecked()).apply();
        VideoEngine.Job j = new VideoEngine.Job();
        j.topic = t;
        j.kind = kind == VideoKind.AUTO ? VideoKind.detect(t) : kind;
        j.vertical = vertical;
        j.minutes = minutes;
        j.music = music.isChecked();
        j.ai = aiImages;
        j.photos = new ArrayList<>(photos);
        attach(VideoService.start(this, j));
    }

    /** Shows the live progress of a TaskProgress job (this screen or one started from chat / a call). */
    private void attach(String id) {
        myTask = id;
        shownDone = false;
        progressBox.setVisibility(View.VISIBLE);
        resultBox.setVisibility(View.GONE);
        makeBtn.setText("■  रोकें");
        bar.setProgress(0);
        main.removeCallbacks(tick);
        main.post(tick);
    }

    private void cancel() {
        VideoService.cancel(this, myTask);
        status.setText("रोक रहा हूँ…");
    }

    private void refreshProgress() {
        if (myTask == null || isFinishing()) return;
        TaskProgress.Task t = TaskProgress.get(myTask);
        if (t == null) return;
        long now = System.currentTimeMillis();
        if (t.state == TaskProgress.QUEUED) { status.setText(TaskProgress.describe(t, now)); return; }
        if (t.state == TaskProgress.RUNNING) {
            bar.setProgress(t.pct);
            status.setText(t.note.isEmpty() ? "शुरू हो रहा है…" : t.note);
            String c1 = TaskProgress.countLine(t.done, t.total, t.unit, t.verb), c2 = TaskProgress.countLine(t.done2, t.total2, t.unit2, t.verb2);
            double left = TaskProgress.etaLeft(t, now);
            elapsed.setText("⏱️ बीता समय " + VideoPlan.clock(now - t.startMs) + (left >= 0 ? " • " + TaskProgress.etaText(left) + " बाकी" : "")
                    + (t.stage.isEmpty() ? "" : "\nचरण " + t.stageNo + "/" + t.stageCount + ": " + t.stage) + (c1.isEmpty() ? "" : " • " + c1) + (c2.isEmpty() ? "" : " • " + c2));
            return;
        }
        if (shownDone) return;
        shownDone = true;
        main.removeCallbacks(tick);
        makeBtn.setText("🎬  एक और वीडियो बनाओ");
        String id = myTask;
        myTask = null;
        if (t.state == TaskProgress.DONE && id.equals(VideoService.lastResultTask) && VideoService.lastResult != null) {
            VideoEngine.Result r = VideoService.lastResult;
            elapsed.setText(r.timing != null && !r.timing.isEmpty() ? r.timing : "⏱️ " + VideoPlan.clock(t.endMs - t.startMs));
            showResult(r);
        } else {
            elapsed.setText("⏱️ " + VideoPlan.clock(Math.max(0, t.endMs - t.startMs)));
            status.setText(TaskProgress.describe(t, now));
        }
    }

    private void showResult(VideoEngine.Result r) {
        if (r == null || r.uri == null || isFinishing() || isDestroyed()) return;
        progressBox.setVisibility(View.VISIBLE);
        bar.setProgress(100);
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
        // v6.1: the video keeps going in VideoService; this screen only stops watching it
        TaskProgress.removeListener(onTasks);
        main.removeCallbacksAndMessages(null);
        if (ear != null) ear.destroy();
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
