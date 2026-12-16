package com.playrang.rangstudio;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity implements ActionHandler.Host {

    static final String GREETING = "नमस्ते, मैं मित्र अस्त्र हूँ, आपका AI मित्र। आप मुझसे कोई भी सवाल पूछ सकते हैं और कुछ भी काम करा सकते हैं।";
    // v4.1: fewer, shorter suggestions so the home screen stays clean on small phones
    // v5.0: Google-Assistant-style suggestion chips, including the new powers
    static final String[] CHIPS = {"🎬 वीडियो बनाओ", "YouTube पर भजन चलाओ", "मेरे मैसेज पढ़ो", "टॉर्च जलाओ", "सुबह 6 बजे का अलार्म लगाओ", "मुझे एक चुटकुला सुनाओ"};
    private static final int MENU_LIVE = 1, MENU_CONV = 2, MENU_MUTE = 3, MENU_WAKE = 4, MENU_SETTINGS = 5, MENU_VIDEO = 6, MENU_POWER = 7, MENU_SHEET = 8, MENU_ACCOUNT = 9, MENU_CALL = 10, MENU_SECURITY = 11;
    private static final String BUBBLE_TAG = "bubble";
    private static final int REQ_MIC = 7;
    static final String EXTRA_START_WAKE = "start_wake";

    private final Handler main = new Handler(Looper.getMainLooper());
    // v6.0 speed: 4 workers (was 2) so a warm-up or a slow lookup never makes the next question wait in the queue
    private final ExecutorService exec = Executors.newFixedThreadPool(4);

    private LinearLayout chat;
    private ScrollView scroll;
    private EditText input;
    private TextView micBtn, sendBtn, muteBtn, statusText, convBtn;
    private HorizontalScrollView chipBar;
    private boolean chipsUsed;

    private Voice tts;
    private Ear ear;
    private DotsView dots;
    private boolean listening;
    private boolean busy;
    private boolean convMode, resumed;
    private final ListenBackoff convBackoff = new ListenBackoff();
    private String lastUserText = "";
    private int notices;

    private SharedPreferences prefs;
    private ActionHandler actions;

    Lang lang() { return Lang.get(prefs.getString("lang", "auto")); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (SignInGate.blocked(this)) return; // v6.1: locked until Google sign-in
        Ui.init(this);
        Ui.window(this);
        prefs = getSharedPreferences("mitra", MODE_PRIVATE);
        actions = new ActionHandler(this, this, exec);
        buildUi();
        initTts();
        ear = new Ear(this, new EarCb());
        Profile.apply(this);
        String hello = greeting();
        addBot(hello);
        speak(hello);
        // v4.0 speed: warm the AI connection and the recognizer while the greeting plays
        final boolean gem = geminiKey().trim().length() > 10;
        try { exec.execute(() -> AiClient.warmUp(gem)); } catch (Exception ignored) { }
        // v6.0 speed: the wake-word service starts after the first frame is drawn, not before it
        final boolean startWake = getIntent() != null && getIntent().getBooleanExtra(EXTRA_START_WAKE, false);
        main.post(() -> { if (startWake) WakeService.start(this); else WakeService.startIfEnabled(this); });
        main.postDelayed(this::offerWake, 2500);
        main.postDelayed(this::checkWakeModel, 3000);
    }

    /** "हमेशा सुनें" is on but the offline model is missing: say so once per launch instead of silently doing nothing. */
    private void checkWakeModel() {
        if (isFinishing() || !WakeService.enabled(this) || ModelManager.ready(this)) return;
        long last = prefs.getLong("model_dialog_at", 0);
        if (System.currentTimeMillis() - last < 24L * 3600 * 1000) return; // at most once a day
        prefs.edit().putLong("model_dialog_at", System.currentTimeMillis()).apply();
        new android.app.AlertDialog.Builder(this)
                .setTitle("‘मित्र’ सुनने के लिए मॉडल चाहिए")
                .setMessage("‘हमेशा सुनें’ चालू है, पर ‘मित्र’ शब्द पहचानने वाला ऑफ़लाइन मॉडल (~44 MB) अभी डाउनलोड नहीं हुआ — इसलिए अभी मित्र अस्त्र ‘मित्र’ बोलने पर नहीं जागेगा। "
                        + "एक बार डाउनलोड कर लीजिए (Wi-Fi बेहतर)।")
                .setPositiveButton("अभी डाउनलोड करें", (d, w) -> startActivity(new Intent(this, WakeSetupActivity.class)))
                .setNegativeButton("बाद में", null)
                .show();
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (i != null && i.getBooleanExtra(EXTRA_START_WAKE, false)) WakeService.start(this);
    }

    private String autoSr() { return prefs.getString("auto_sr", "hi-IN"); }

    /** v6.2: 📞 call mode (header button and ⋮ menu). */
    void openCall() {
        if (convMode) endConversation(true);
        if (listening) stopListening();
        startActivity(new Intent(this, CallActivity.class));
    }

    private void openLive() {
        if (tts != null) tts.stop();
        if (convMode) endConversation(true);
        if (listening) stopListening();
        ear.cancel();
        startActivity(new Intent(this, LiveActivity.class));
    }

    /** v6.0: "नमस्ते मन्नू जी! …" — personal, and short after the first time (less to speak = mic ready sooner). */
    private String greeting() {
        Lang l = lang();
        boolean hindiUi = "auto".equals(l.id) || "hi".equals(l.id);
        boolean first = Profile.firstGreeting(this);
        if (!hindiUi) return l.greeting;
        return UserName.greeting(Profile.callName(this), first);
    }

    /** v6.0: once, offer Google sign-in so मित्र अस्त्र can call the user by name (typed name works too). */
    private boolean offerSignIn() {
        if (isFinishing() || prefs.getBoolean("signin_offered", false) || !Profile.callName(this).isEmpty()) return false;
        prefs.edit().putBoolean("signin_offered", true).apply();
        new android.app.AlertDialog.Builder(this)
                .setTitle("👤 आपको नाम से बुलाऊँ?")
                .setMessage("अपने Google (Gmail) खाते से साइन इन कीजिए — फिर " + UserName.APP_HI + " आपको नाम से बुलाएगा, जैसे “नमस्ते मन्नू जी”। "
                        + "नाम और ईमेल सिर्फ़ इसी फ़ोन में रहते हैं।\n\nसाइन-इन नहीं करना? अपना नाम खुद भी लिख सकते हैं।")
                .setPositiveButton("Google से साइन इन", (d, w) -> startActivity(new Intent(this, AccountActivity.class).putExtra(AccountActivity.EXTRA_SIGN_IN, true)))
                .setNeutralButton("नाम लिखें", (d, w) -> startActivity(new Intent(this, AccountActivity.class)))
                .setNegativeButton("अभी नहीं", null)
                .show();
        return true;
    }

    /** After first launch: offer to turn on "हमेशा सुनें" once. */
    private void offerWake() {
        if (offerSignIn()) return; // one dialog per launch
        if (isFinishing() || prefs.getBoolean("wake_offered", false) || WakeService.enabled(this)) return;
        prefs.edit().putBoolean("wake_offered", true).apply();
        new android.app.AlertDialog.Builder(this)
                .setTitle("हमेशा सुनें चालू करें?")
                .setMessage("फ़ोन लॉक हो या स्क्रीन बंद, बस “मित्र” बोलिए और सवाल पूछिए या काम कहिए — जैसे “मित्र, सोनू को कॉल करो”।\n\n"
                        + "‘मित्र’ शब्द फ़ोन पर ही पहचाना जाता है, आवाज़ रिकॉर्ड या अपलोड नहीं होती। इसमें बैटरी थोड़ी ज़्यादा लगेगी और एक नोटिफ़िकेशन दिखेगा। "
                        + "बाद में ऊपर ⋮ मेनू › सेटिंग्स से कभी भी बदल सकते हैं।")
                .setPositiveButton("हाँ, चालू करें", (d, w) -> startActivity(new Intent(this, WakeSetupActivity.class).putExtra("enable", true)))
                .setNegativeButton("अभी नहीं", null)
                .show();
    }

    // ------------------------------------------------------------------ UI
    private int dp(float v) { return Ui.dp(this, v); }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        root.setFitsSystemWindows(true); // keeps header / input bar clear of the status bar, nav bar and keyboard (adjustResize)

        // Header: avatar, name + status, and ONE overflow menu (⋮) for everything secondary.
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(Ui.BG); // v5.0: clean assistant-style header
        header.setPadding(dp(12), dp(4), dp(4), dp(4));
        header.setMinimumHeight(dp(56));

        ImageView avatar = new ImageView(this);
        avatar.setImageResource(R.mipmap.ic_launcher_round);
        avatar.setContentDescription(UserName.APP_HI);
        FrameLayout avWrap = new FrameLayout(this);
        avWrap.setBackground(Ui.round(Ui.SURFACE, dp(20)));
        avWrap.setPadding(dp(2), dp(2), dp(2), dp(2));
        avWrap.addView(avatar, new FrameLayout.LayoutParams(dp(36), dp(36)));
        header.addView(avWrap, new LinearLayout.LayoutParams(dp(40), dp(40)));

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(dp(10), 0, dp(4), 0);
        TextView title = new TextView(this);
        title.setText(UserName.APP_HI);
        title.setTextColor(Ui.TEXT);
        title.setTextSize(19);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        Ui.oneLine(title);
        statusText = new TextView(this);
        statusText.setText(lang().online);
        statusText.setTextColor(Ui.MUTED);
        statusText.setTextSize(12);
        Ui.oneLine(statusText);
        titles.addView(title);
        titles.addView(statusText);
        header.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // Shown only while it matters: stop conversation mode / unmute. Otherwise the header stays clean.
        convBtn = headerIcon("⏹️");
        convBtn.setContentDescription("बातचीत मोड बंद करें");
        convBtn.setOnClickListener(v -> { if (convMode) endConversation(true); else startConversation(); });
        convBtn.setVisibility(View.GONE);
        header.addView(convBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));
        muteBtn = headerIcon("🔇");
        muteBtn.setContentDescription("आवाज़ चालू करें");
        muteBtn.setOnClickListener(v -> toggleMute());
        header.addView(muteBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));
        // v6.1: 📞 call mode — a full-screen hands-free call with मित्र अस्त्र (status answers, videos keep going)
        TextView callBtn = headerIcon("📞");
        callBtn.setContentDescription("कॉल मोड");
        callBtn.setOnClickListener(v -> openCall());
        header.addView(callBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView more = headerIcon("⋮");
        more.setTextColor(Ui.TEXT);
        more.setTypeface(Typeface.DEFAULT_BOLD);
        more.setContentDescription("और विकल्प: Live बात, बातचीत मोड, आवाज़, हमेशा सुनें, सेटिंग्स");
        more.setOnClickListener(this::showMenu);
        header.addView(more, new LinearLayout.LayoutParams(dp(48), dp(48)));
        root.addView(header, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        updateHeader();

        // Chat list (the main area). Centred and width-capped on tablets / landscape.
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        chat = new Ui.MaxWidthColumn(this, 720);
        chat.setPadding(dp(12), dp(10), dp(12), dp(10));
        TextView day = new TextView(this);
        day.setText("आज • " + LocalInfo.todayText());
        day.setTextSize(12);
        day.setTextColor(Ui.MUTED);
        day.setGravity(Gravity.CENTER);
        day.setBackground(Ui.round(Ui.BOT_BUBBLE, dp(10)));
        day.setPadding(dp(10), dp(3), dp(10), dp(3));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.gravity = Gravity.CENTER_HORIZONTAL;
        dlp.bottomMargin = dp(8);
        chat.addView(day, dlp);
        FrameLayout.LayoutParams chatLp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chatLp.gravity = Gravity.CENTER_HORIZONTAL;
        scroll.addView(chat, chatLp);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // A few short suggestions in one scrollable row (hidden after the first message and on short screens)
        chipBar = new HorizontalScrollView(this);
        chipBar.setHorizontalScrollBarEnabled(false);
        chipBar.setClipToPadding(false);
        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.setGravity(Gravity.CENTER_VERTICAL);
        chips.setPadding(dp(12), dp(2), dp(12), dp(4));
        for (final String c : CHIPS) {
            TextView chip = new TextView(this);
            chip.setText(c);
            chip.setTextSize(14);
            chip.setTextColor(Ui.TEXT);
            chip.setGravity(Gravity.CENTER);
            Ui.oneLine(chip);
            chip.setBackground(Ui.chip(this));
            chip.setPadding(dp(14), 0, dp(14), 0);
            chip.setMinHeight(dp(40));
            chip.setOnClickListener(v -> submit(c.replace("🎬 ", "")));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48));
            lp.rightMargin = dp(8);
            chips.addView(chip, lp);
        }
        chipBar.addView(chips);
        root.addView(chipBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // v5.0: coloured listening dots (shown only while listening / thinking)
        dots = new DotsView(this);
        dots.setVisibility(View.GONE);
        dots.setClickable(true);
        dots.setOnClickListener(v -> { if (listening) stopListening(); });
        root.addView(dots, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));

        // Compact input bar: text field + one big primary button (🎤 talk to Mitra, turns into ➤ send while typing)
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Ui.SURFACE);
        bar.setElevation(dp(8));
        bar.setPadding(dp(10), dp(8), dp(10), dp(8));

        input = new EditText(this);
        input.setHint(lang().hint);
        input.setHintTextColor(Ui.MUTED);
        input.setTextColor(Ui.TEXT);
        input.setTextSize(16);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setHorizontallyScrolling(false);
        input.setMaxLines(Ui.shortScreen(this) ? 2 : 4);
        input.setMinHeight(dp(48));
        input.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        input.setImeOptions(EditorInfo.IME_ACTION_SEND | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        input.setBackground(Ui.round(Ui.INPUT_BG, dp(24)));
        input.setPadding(dp(16), dp(8), dp(16), dp(8));
        input.setOnEditorActionListener((v, id, ev) -> {
            if (id == EditorInfo.IME_ACTION_SEND || (ev != null && ev.getKeyCode() == KeyEvent.KEYCODE_ENTER)) { sendTyped(); return true; }
            return false;
        });
        input.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b2, int c) { }
            public void onTextChanged(CharSequence s, int a, int b2, int c) { }
            public void afterTextChanged(Editable s) { updateButtons(); }
        });
        bar.addView(input, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        sendBtn = roundButton("➤");
        sendBtn.setContentDescription("भेजें");
        sendBtn.setOnClickListener(v -> sendTyped());
        micBtn = roundButton("🎤");
        micBtn.setContentDescription("बोलकर पूछें");
        micBtn.setOnClickListener(v -> { if (listening) stopListening(); else startListening(); });
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(52), dp(52));
        blp.leftMargin = dp(8);
        bar.addView(sendBtn, blp);
        bar.addView(micBtn, new LinearLayout.LayoutParams(blp));
        root.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(root);
        applyScreenSize();
        updateButtons();
    }

    /** The single overflow menu: every secondary feature lives here instead of crowding the home screen. */
    private void showMenu(View anchor) {
        PopupMenu pm = new PopupMenu(this, anchor);
        Menu m = pm.getMenu();
        m.add(0, MENU_SHEET, 0, "✨  असिस्टेंट (बोलकर पूछें)");
        m.add(0, MENU_CALL, 0, "📞  कॉल मोड (हाथ-मुक्त बात, काम का हाल)"); // v6.2: same as the 📞 header button
        m.add(0, MENU_LIVE, 0, "🎙️  Live बात (आवाज़ में बात)");
        m.add(0, MENU_VIDEO, 1, "🎬  वीडियो बनाओ");
        m.add(0, MENU_SECURITY, 1, "🛡️  फ़ोन सुरक्षा (ऐप स्कैन, फर्जी लिंक जांच)");
        m.add(0, MENU_CONV, 1, convMode ? "⏹️  बातचीत मोड बंद करें" : "💬  बातचीत मोड (चैट में लगातार बात)");
        m.add(0, MENU_MUTE, 2, isMuted() ? "🔊  जवाब बोलकर सुनाएँ" : "🔇  आवाज़ बंद करें");
        m.add(0, MENU_WAKE, 3, "👂  हमेशा सुनें (‘मित्र’ बोलकर जगाएँ)");
        m.add(0, MENU_POWER, 4, "🤖  मित्र अस्त्र को और ताक़त दें (एजेंट, असिस्टेंट)");
        m.add(0, MENU_ACCOUNT, 5, Profile.callName(this).isEmpty() ? "👤  आपका खाता (Google से साइन इन)" : "👤  आपका खाता (" + Profile.callName(this) + ")");
        m.add(0, MENU_SETTINGS, 5, "⚙️  सेटिंग्स और जानकारी");
        pm.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case MENU_CALL: openCall(); return true;
                case MENU_LIVE: openLive(); return true;
                case MENU_CONV: if (convMode) endConversation(true); else startConversation(); return true;
                case MENU_MUTE: toggleMute(); return true;
                case MENU_WAKE: startActivity(new Intent(this, WakeSetupActivity.class)); return true;
                case MENU_SETTINGS: startActivity(new Intent(this, SettingsActivity.class)); return true;
                case MENU_ACCOUNT: startActivity(new Intent(this, AccountActivity.class)); return true;
                case MENU_VIDEO: startActivity(new Intent(this, VideoMakerActivity.class)); return true;
                case MENU_SECURITY: startActivity(new Intent(this, SecurityActivity.class)); return true;
                case MENU_POWER: startActivity(new Intent(this, AgentSetupActivity.class)); return true;
                case MENU_SHEET: if (listening) stopListening(); startActivity(new Intent(this, VoiceActivity.class).putExtra(VoiceActivity.EXTRA_ASSIST, true)); return true;
                default: return false;
            }
        });
        pm.show();
    }

    /** Header shows the stop-conversation / unmute shortcuts only while they are relevant. */
    private void updateHeader() {
        if (convBtn != null) convBtn.setVisibility(convMode ? View.VISIBLE : View.GONE);
        if (muteBtn != null) muteBtn.setVisibility(isMuted() ? View.VISIBLE : View.GONE);
    }

    /** Re-fits the layout when the window size changes (rotation, split-screen, font size) without recreating it. */
    private void applyScreenSize() {
        if (chipBar != null) chipBar.setVisibility(chipsUsed || Ui.shortScreen(this) ? View.GONE : View.VISIBLE);
        if (input != null) input.setMaxLines(Ui.shortScreen(this) ? 2 : 4);
        if (chat == null) return;
        int maxW = Ui.bubbleMaxWidth(this);
        for (int i = 0; i < chat.getChildCount(); i++) {
            View row = chat.getChildAt(i);
            if (!(row instanceof ViewGroup)) continue;
            View box = ((ViewGroup) row).getChildCount() > 0 ? ((ViewGroup) row).getChildAt(0) : null;
            if (box instanceof ViewGroup && ((ViewGroup) box).getChildCount() > 0 && ((ViewGroup) box).getChildAt(0) instanceof TextView
                    && BUBBLE_TAG.equals(((ViewGroup) box).getChildAt(0).getTag())) {
                ((TextView) ((ViewGroup) box).getChildAt(0)).setMaxWidth(maxW);
            }
        }
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        applyScreenSize();
        scrollDown();
    }

    private TextView headerIcon(String t) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 22); // icon glyph: fixed size so it always fits its 48dp button
        v.setGravity(Gravity.CENTER);
        v.setIncludeFontPadding(false);
        v.setBackground(Ui.ripple(null, 0x40FFFFFF));
        Ui.touch(v);
        return v;
    }

    private TextView roundButton(String t) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 22); // icon glyph: fixed size so it never overflows the circle
        v.setTextColor(Color.WHITE);
        v.setGravity(Gravity.CENTER);
        v.setIncludeFontPadding(false);
        v.setBackground(Ui.ripple(Ui.round(Ui.SAFFRON, dp(26)), 0x55FFFFFF));
        v.setElevation(dp(2));
        Ui.touch(v);
        return v;
    }

    private void updateButtons() {
        boolean hasText = input.getText().toString().trim().length() > 0;
        sendBtn.setVisibility(hasText && !listening ? View.VISIBLE : View.GONE);
        micBtn.setVisibility(hasText && !listening ? View.GONE : View.VISIBLE);
        micBtn.setBackground(Ui.ripple(Ui.round(listening ? Color.parseColor("#E53935") : Ui.SAFFRON, dp(26)), 0x55FFFFFF));
        micBtn.setText(listening ? "■" : "🎤");
        micBtn.setContentDescription(listening ? "सुनना बंद करें" : "बोलकर पूछें");
    }

    private String now() { return new SimpleDateFormat("h:mm a", Locale.ENGLISH).format(new Date()); }

    private TextView addBubble(String text, boolean mine) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setGravity(mine ? Gravity.END : Gravity.START);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(Ui.bubble(mine ? Ui.SAFFRON : Ui.BOT_BUBBLE, dp(18), mine));
        box.setElevation(dp(1));
        box.setPadding(dp(14), dp(9), dp(14), dp(6));

        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(16);
        tv.setLineSpacing(dp(2), 1f);
        tv.setTextColor(mine ? Color.WHITE : Ui.TEXT);
        tv.setLinkTextColor(mine ? Color.WHITE : Ui.SAFFRON_DARK);
        tv.setMaxWidth(Ui.bubbleMaxWidth(this));
        tv.setTag(BUBBLE_TAG);
        // v5.0 fix: explicit WRAP_CONTENT — a vertical LinearLayout's default MATCH_PARENT child made every bubble as narrow as its timestamp
        box.addView(tv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView ts = new TextView(this);
        ts.setText(now());
        ts.setTextSize(10.5f);
        ts.setTextColor(mine ? Color.parseColor("#FFE3CF") : Ui.MUTED);
        LinearLayout.LayoutParams tsl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tsl.gravity = Gravity.END;
        box.addView(ts, tsl);

        box.setOnLongClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Mitra Astra", tv.getText()));
            Toast.makeText(this, "कॉपी हो गया", Toast.LENGTH_SHORT).show();
            return true;
        });
        if (!mine) box.setOnClickListener(v -> speakForce(tv.getText().toString()));

        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (mine) bl.leftMargin = dp(32); else bl.rightMargin = dp(32);
        row.addView(box, bl);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rl.topMargin = dp(4);
        rl.bottomMargin = dp(4);
        chat.addView(row, rl);
        row.setAlpha(0f);
        row.setTranslationY(dp(10));
        row.animate().alpha(1f).translationY(0).setDuration(220).start();
        scrollDown();
        return tv;
    }

    private void addBot(String text) { addBubble(text, false); }

    private void scrollDown() { scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN)); }

    static String clean(String s) {
        return s.replace("**", "").replace("__", "")
                .replaceAll("(?m)^#{1,6}\\s*", "")
                .replaceAll("(?m)^\\s*[*-]\\s+", "• ")
                .replaceAll("\n{3,}", "\n\n").trim();
    }

    // ------------------------------------------------------------------ Host
    @Override
    public void botSay(String text) {
        runOnUiThread(() -> { addBot(text); speak(text); });
    }

    @Override
    public void showChoices(String question, List<String> labels, int generation) {
        runOnUiThread(() -> {
            addBot(question);
            speak(question);
            final LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(dp(4), 0, dp(32), dp(4));
            final boolean[] done = {false};
            for (int i = 0; i < labels.size(); i++) {
                final int idx = i;
                TextView opt = new TextView(this);
                opt.setText((labels.size() > 1 ? (i + 1) + ".  " : "") + labels.get(i));
                opt.setTextSize(15);
                opt.setTextColor(Ui.SAFFRON_DARK);
                opt.setBackground(Ui.chip(this));
                opt.setPadding(dp(14), dp(10), dp(14), dp(10));
                opt.setGravity(Gravity.CENTER_VERTICAL);
                opt.setMinHeight(dp(48));
                opt.setOnClickListener(v -> {
                    if (done[0]) return;
                    addBubble(labels.get(idx), true);
                    if (actions.choose(generation, idx)) { done[0] = true; box.setAlpha(0.5f); }
                    else Toast.makeText(this, "यह सवाल पुराना हो गया है", Toast.LENGTH_SHORT).show();
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.topMargin = dp(6);
                box.addView(opt, lp);
            }
            chat.addView(box, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            scrollDown();
        });
    }

    // ------------------------------------------------------------------ sending
    private void sendTyped() {
        String t = input.getText().toString().trim();
        if (t.isEmpty()) return;
        input.setText("");
        hideKeyboard();
        submit(t);
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(input.getWindowToken(), 0);
    }

    void submit(String text) { // package-private: emulator smoke test types through it
        if (tts != null) tts.stop();
        SilentMic.unmuteAll(); // an instant local answer must not be swallowed by the mic's beep-mute
        addBubble(text, true);
        lastUserText = text;
        String learned = Lang.learn(autoSr(), text);
        if (learned != null && !learned.equals(autoSr())) prefs.edit().putString("auto_sr", learned).apply();
        chipsUsed = true;
        chipBar.setVisibility(View.GONE);
        if (convMode && Convo.isStop(text)) { endConversation(false); return; }
        try {
            if (actions.handlePending(text)) return;
            if (actions.tryLocal(text)) return;
        } catch (Exception e) {
            // fall through to AI
        }
        if (busy) {
            botSay("एक पल रुकिए, पिछले सवाल का जवाब आ रहा है… 🙏");
            return;
        }
        Convo.add("user", text);
        askAi(true);
    }

    private String geminiKey() { return prefs.getString("gemini_key", ""); }

    private void askAi(final boolean allowRetry) {
        busy = true;
        final TextView typing = addBubble("लिख रहा हूँ", false);
        final Runnable[] anim = new Runnable[1];
        final int[] dots = {0};
        anim[0] = () -> {
            dots[0] = (dots[0] + 1) % 4;
            StringBuilder s = new StringBuilder("लिख रहा हूँ");
            for (int i = 0; i < dots[0]; i++) s.append('.');
            typing.setText(s.toString());
            main.postDelayed(anim[0], 400);
        };
        main.post(anim[0]);
        statusText.setText(lang().typing);
        final List<String[]> snapshot = Convo.snapshot();
        if (!snapshot.isEmpty()) {
            String[] lastMsg = snapshot.get(snapshot.size() - 1);
            if ("user".equals(lastMsg[0]) && CommandParser.looksLikeCommand(lastMsg[1])) {
                // The phone parser was unsure: nudge the AI to answer with one exact action tag.
                snapshot.set(snapshot.size() - 1, new String[]{"user", lastMsg[1]
                        + "\n\n(ऐप का नोट: यह फ़ोन पर कोई काम कराने का आदेश लगता है। अगर ऐसा है तो एक छोटा वाक्य लिखो और आख़िर में ठीक एक सही [[ACTION:...]] टैग लगाओ। "
                        + "नंबर न पता हो तो भी call_contact / whatsapp_contact / sms_contact टैग में नाम लिखो — फ़ोन खुद कॉन्टैक्ट्स में ढूँढ लेगा।)"});
            }
        }
        final String key = geminiKey();
        final String model = prefs.getString("gemini_model", "gemini-flash-latest");
        final SentenceBuffer buf = new SentenceBuffer();
        final boolean[] spoke = {false};
        final TextView[] live = {null};
        final Runnable[] stuckGuard = new Runnable[1];
        stuckGuard[0] = () -> { // never stay "busy" (and silent) forever if the network hangs
            if (!busy) return;
            busy = false;
            main.removeCallbacks(anim[0]);
            statusText.setText(lang().online);
            botSay(AiClient.sorry());
        };
        main.postDelayed(stuckGuard[0], 45000);
        exec.execute(() -> {
            final AiClient.Result r = AiClient.askStream(snapshot, key, model, Lang.aiLine(lang(), lastUserText), 20, delta -> {
                final List<String> ready = buf.push(delta);
                final String vis = clean(buf.visible());
                main.post(() -> {
                    if (live[0] == null) {
                        if (vis.isEmpty()) return;
                        main.removeCallbacks(anim[0]);
                        View row = (View) typing.getParent().getParent();
                        chat.removeView(row);
                        live[0] = addBubble(vis, false);
                    } else {
                        live[0].setText(vis);
                        scrollDown();
                    }
                    for (String sn : ready) { spoke[0] = true; speakQueued(sn); }
                });
            });
            runOnUiThread(() -> {
                main.removeCallbacks(anim[0]);
                if (live[0] == null) {
                    View row = (View) typing.getParent().getParent();
                    chat.removeView(row);
                }
                statusText.setText(lang().online);
                if (!busy) return; // the 45 s guard already answered
                main.removeCallbacks(stuckGuard[0]);
                String txt = r.text == null || r.text.trim().isEmpty() ? (buf.text().trim().isEmpty() ? AiClient.sorry() : buf.text()) : r.text;
                String shown;
                try { shown = clean(actions.runTags(txt)); } catch (Exception e) { shown = clean(txt); }
                if (shown.isEmpty()) shown = "ठीक है! 👍";
                Convo.add("assistant", shown);
                if (live[0] != null) { live[0].setText(shown); scrollDown(); }
                else addBot(shown);
                busy = false;
                if (spoke[0]) {
                    String rest = buf.flush();
                    if (isMuted() && !convMode) afterSpeech();
                    else tts.speak(rest, false, MainActivity.this::afterSpeech);
                } else {
                    speak(shown);
                    if (isMuted() && !convMode) afterSpeech();
                }
            });
        });
    }

    /** Shows "थोड़ा रुकिए, X सेकंड में..." with a live countdown, then runs next. */
    private void waitThen(final int seconds, final Runnable next, boolean sayIt) {
        final TextView tv = addBubble("⏳ थोड़ा रुकिए, " + seconds + " सेकंड में फिर पूछिए — मैं अपने-आप दोबारा पूछ लूँगा।", false);
        if (sayIt) speak("थोड़ा रुकिए, " + seconds + " सेकंड में जवाब देता हूँ।");
        statusText.setText("इंतज़ार… " + seconds + "s");
        final int[] left = {seconds};
        final Runnable[] tick = new Runnable[1];
        tick[0] = () -> {
            left[0]--;
            if (left[0] <= 0) {
                chat.removeView((View) tv.getParent().getParent());
                statusText.setText(lang().online);
                next.run();
                return;
            }
            tv.setText("⏳ थोड़ा रुकिए, " + left[0] + " सेकंड में फिर पूछिए — मैं अपने-आप दोबारा पूछ लूँगा।");
            statusText.setText("इंतज़ार… " + left[0] + "s");
            main.postDelayed(tick[0], 1000);
        };
        main.postDelayed(tick[0], 1000);
    }

    // ------------------------------------------------------------------ TTS (v5.0: Voice helper — Google TTS engine, queued until ready, never stuck)
    private boolean isMuted() { return prefs.getBoolean("muted", false); }

    private void toggleMute() {
        boolean m = !isMuted();
        prefs.edit().putBoolean("muted", m).apply();
        updateHeader();
        if (m && tts != null) tts.stop();
        Toast.makeText(this, m ? "आवाज़ बंद" : "आवाज़ चालू", Toast.LENGTH_SHORT).show();
    }

    private void initTts() {
        tts = new Voice(this, this::lang);
        tts.setNotice((kind, msg) -> {
            if (notices++ > 3) return;
            addBot("ℹ️ " + msg);
            if (kind == Voice.N_NO_HINDI) {
                // a one-off choice that opens the voice-data installer
                final LinearLayout box = new LinearLayout(this);
                TextView opt = new TextView(this);
                opt.setText("⬇️  हिंदी आवाज़ डाउनलोड करें");
                opt.setTextSize(15);
                opt.setTextColor(Ui.SAFFRON_DARK);
                opt.setBackground(Ui.chip(this));
                opt.setPadding(dp(14), dp(10), dp(14), dp(10));
                opt.setOnClickListener(v -> { try { startActivity(tts.installVoiceIntent()); } catch (Exception e) {
                    try { startActivity(new Intent("com.android.settings.TTS_SETTINGS")); } catch (Exception ignored) { } } });
                box.addView(opt);
                chat.addView(box);
                scrollDown();
            }
        });
    }

    private void speak(String text) {
        if (isMuted() && !convMode) return; // conversation mode always speaks
        tts.speak(text, true, this::afterSpeech);
    }

    /** Adds a sentence to the speech queue (streamed replies start speaking before they are complete). */
    private void speakQueued(String text) {
        if (isMuted() && !convMode) return;
        tts.speak(text, false, null);
    }

    private void speakForce(String text) { tts.speak(text, true, this::afterSpeech); }

    /** Everything said: in conversation mode, listen again. */
    private void afterSpeech() {
        if (convMode && resumed && !busy && !listening && !tts.isSpeaking() && !Agent.isRunning()) convListen();
    }

    // ------------------------------------------------------------------ conversation mode ("बातचीत मोड")
    private void startConversation() {
        convMode = true;
        convBackoff.reset();
        WakeService.pause(this, "ui", 0);
        updateHeader();
        Toast.makeText(this, "बातचीत मोड चालू — बोलते रहिए। रोकने के लिए “बस” बोलें या ऊपर ⏹️ दबाएँ।", Toast.LENGTH_LONG).show();
        addBot("💬 बातचीत मोड चालू — फ़ोन कॉल की तरह बात कीजिए। बंद करने के लिए “बस” या “बंद करो” बोलिए।");
        speakForce("बातचीत मोड चालू। बोलिए।");
    }

    private void endConversation(boolean silent) {
        convMode = false;
        updateHeader();
        if (listening) stopListening();
        WakeService.resume(this, "ui");
        if (!silent) { addBot("ठीक है, बातचीत बंद। जब चाहें फिर बुलाइए 🙏"); speakForce("ठीक है, बातचीत बंद।"); }
        else if (tts != null) tts.stop();
    }

    private void convListen() {
        if (!convMode || !resumed || busy || listening) return;
        startListening();
    }

    // ------------------------------------------------------------------ speech input (v5.0: Ear — no silent failures)
    private void startListening() {
        if (tts != null) tts.stop();
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            askMic();
            return;
        }
        listening = true;
        WakeService.pause(this, "ui", convMode ? 0 : 60000);
        input.setHint(lang().listening);
        statusText.setText("सुन रहा है…");
        dots.setVisibility(View.VISIBLE);
        dots.setMode(DotsView.IDLE);
        updateButtons();
        ear.start(Lang.srLocale(lang(), autoSr()), convMode ? 15000 : 12000, true);
    }

    /** Explains in Hindi why the mic is needed, then shows Android's permission prompt. */
    private void askMic() {
        if (prefs.getBoolean("mic_explained", false)) { requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC); return; }
        new android.app.AlertDialog.Builder(this)
                .setTitle("🎤 माइक की अनुमति")
                .setMessage("बोलकर सवाल पूछने और काम कराने के लिए मित्र अस्त्र को माइक चाहिए। आपकी आवाज़ सिर्फ़ उसी समय टेक्स्ट में बदली जाती है जब आप 🎤 दबाते हैं — "
                        + "मित्र अस्त्र आवाज़ रिकॉर्ड या सेव नहीं करता।")
                .setPositiveButton("ठीक है", (d, w) -> {
                    prefs.edit().putBoolean("mic_explained", true).apply();
                    requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
                })
                .setNegativeButton("अभी नहीं", null)
                .show();
    }

    /** Stops listening; what was said is still delivered. */
    private void stopListening() {
        if (ear != null && ear.listening()) ear.stop();
        endListeningUi();
    }

    private void endListeningUi() {
        listening = false;
        if (!convMode) WakeService.resume(this, "ui");
        input.setHint(lang().hint);
        statusText.setText(lang().online);
        if (dots != null) dots.setVisibility(View.GONE);
        micBtn.setScaleX(1f);
        micBtn.setScaleY(1f);
        updateButtons();
    }

    private final class EarCb implements Ear.Cb {
        public void onListening() { dots.setMode(DotsView.LISTEN); }
        public void onLevel(float v) {
            dots.setLevel(v);
            if (listening) { micBtn.setScaleX(1f + v / 4f); micBtn.setScaleY(1f + v / 4f); }
        }
        public void onPartial(String t) {
            input.setText(t);
            input.setSelection(input.getText().length());
        }
        public void onFinal(String t) {
            endListeningUi();
            input.setText("");
            convBackoff.reset();
            submit(t);
        }
        public void onFail(int reason, String msg) {
            endListeningUi();
            input.setText("");
            if (convMode && reason == EarPolicy.R_SILENCE) {
                long d = convBackoff.onEmpty();
                if (d == ListenBackoff.STOP) {
                    endConversation(true);
                    botSay("कोई आवाज़ नहीं आई, इसलिए बातचीत मोड बंद कर दिया। ⋮ मेनू › 💬 बातचीत मोड से फिर शुरू करें।");
                } else main.postDelayed(MainActivity.this::convListen, d);
                return;
            }
            if (convMode && reason != EarPolicy.R_SILENCE) endConversation(true);
            // v5.0: never silent — show AND speak why nothing happened
            addBot("🎤 " + msg);
            tts.speak(msg, true, null);
            if (reason == EarPolicy.R_NO_RECOGNIZER) {
                try { startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("market://details?id=com.google.android.tts"))); } catch (Exception ignored) { }
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        boolean ok = res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED;
        if (actions.onPermissionResult(code, ok)) return;
        if (code == REQ_MIC) {
            if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) startListening();
            else Toast.makeText(this, "माइक की अनुमति के बिना बोलकर नहीं पूछ सकते — लिखकर पूछिए।", Toast.LENGTH_LONG).show();
        }
    }

    // ------------------------------------------------------------------ lifecycle
    @Override
    protected void onResume() {
        super.onResume();
        if (actions == null || SignInGate.blocked(this)) return; // v6.2: signed out while in the background → locked
        resumed = true;
        if (convMode) WakeService.pause(this, "ui", 0);
        if (convMode && !busy && !listening && (tts == null || !tts.isSpeaking())) main.postDelayed(this::convListen, 600);
        if (tts != null) tts.resetLanguage();
        updateHeader();
        actions.resumeQueue(); // multi-step: continue after a call / another app
        if (input != null && !listening) { input.setHint(lang().hint); statusText.setText(lang().online); }
        if (prefs.getBoolean("clear_chat", false)) {
            prefs.edit().putBoolean("clear_chat", false).apply();
            Convo.clear();
            actions.reset();
            ActionHandler.clearQueue();
            while (chat.getChildCount() > 1) chat.removeViewAt(1);
            chipsUsed = false;
            applyScreenSize();
            addBot(greeting());
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        if (actions == null) return;
        if (listening) { ear.cancel(); endListeningUi(); }
        SilentMic.unmuteAll();
        WakeService.resume(this, "ui");
    }

    @Override
    protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        if (actions == null) { exec.shutdownNow(); super.onDestroy(); return; } // v6.2: closed by the sign-in gate before it was built (was a crash)
        actions.dispose();
        if (ear != null) ear.destroy();
        if (tts != null) tts.shutdown();
        exec.shutdownNow();
        super.onDestroy();
    }
}
