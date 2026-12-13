package com.playrang.rangstudio;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * v6.0 "👤 आपका खाता": Google (Gmail) sign-in so मित्र अस्त्र knows the user's name and greets them by it
 * ("नमस्ते मन्नू जी"), switch account / sign out, and a typed name as the fallback when sign-in fails.
 */
public class AccountActivity extends Activity {
    static final String EXTRA_SIGN_IN = "sign_in";

    private TextView status, error, preview;
    private LinearLayout buttons;
    private EditText name;
    private boolean busy;

    private int dp(float v) { return Ui.dp(this, v); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.init(this);
        Ui.window(this);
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
        back.setBackground(Ui.ripple(null, 0x22000000));
        back.setContentDescription("वापस");
        back.setOnClickListener(v -> finish());
        header.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView title = text("👤  आपका खाता", 20, Ui.TEXT, true);
        title.setPadding(dp(8), 0, 0, 0);
        header.addView(title);
        root.addView(header);

        ScrollView sv = new ScrollView(this);
        LinearLayout body = new Ui.MaxWidthColumn(this);
        body.setPadding(dp(16), dp(4), dp(16), dp(24));
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.gravity = Gravity.CENTER_HORIZONTAL;
        sv.addView(body, blp);
        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout g = card(body);
        g.addView(text("Google खाते से जुड़ें", 17, Ui.TEXT, true));
        g.addView(text("अपने Google (Gmail) खाते से साइन इन करें — " + UserName.APP_HI + " आपका नाम जानकर आपको नाम से बुलाएगा, जैसे “नमस्ते मन्नू जी”।", 13.5f, Ui.MUTED, false));
        status = text("", 15, Ui.TEXT, false);
        status.setPadding(0, dp(8), 0, dp(4));
        g.addView(status);
        error = text("", 13.5f, Color.parseColor("#C62828"), false);
        error.setVisibility(android.view.View.GONE);
        g.addView(error);
        buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.VERTICAL);
        g.addView(buttons);

        LinearLayout n = card(body);
        n.addView(text("मैं आपको किस नाम से बुलाऊँ?", 17, Ui.TEXT, true));
        n.addView(text("Google से नाम अपने-आप भर जाता है। चाहें तो बदल दीजिए — साइन-इन न हो पाए तब भी बस यहाँ नाम लिख दीजिए।", 13, Ui.MUTED, false));
        name = new EditText(this);
        name.setHint("जैसे: मन्नू");
        name.setTextColor(Ui.TEXT);
        name.setHintTextColor(Ui.MUTED);
        name.setTextSize(17);
        name.setSingleLine(true);
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PERSON_NAME | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        name.setImeOptions(EditorInfo.IME_ACTION_DONE);
        name.setBackground(Ui.round(Ui.INPUT_BG, dp(14)));
        name.setPadding(dp(14), dp(10), dp(14), dp(10));
        name.setMinHeight(dp(52));
        name.setOnEditorActionListener((v, id, ev) -> { saveName(); return true; });
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nl.topMargin = dp(8);
        n.addView(name, nl);
        preview = text("", 14, Ui.SAFFRON_DARK, false);
        preview.setPadding(0, dp(6), 0, 0);
        n.addView(preview);
        TextView save = button("✅  नाम सेव करें", true);
        save.setOnClickListener(v -> saveName());
        n.addView(save, topLp(10));

        LinearLayout pv = card(body);
        pv.addView(text("🔒 निजता", 15, Ui.TEXT, true));
        pv.addView(text("आपका नाम और ईमेल सिर्फ़ इसी फ़ोन में सेव रहते हैं, किसी सर्वर पर अपलोड नहीं होते। जवाब में नाम लेने के लिए AI सेवा को सिर्फ़ आपका "
                + "बुलाने वाला नाम (जैसे “मन्नू”) बताया जाता है — ईमेल कभी नहीं। साइन आउट करते ही Google नाम और ईमेल हट जाते हैं।", 12.5f, Ui.MUTED, false));

        setContentView(root);
        refresh();
        if (getIntent() != null && getIntent().getBooleanExtra(EXTRA_SIGN_IN, false) && b == null && !Profile.signedIn(this)) signIn();
    }

    private void refresh() {
        String email = Profile.googleEmail(this), gname = Profile.googleName(this), call = Profile.callName(this);
        status.setText(email.isEmpty() ? "⭕ अभी कोई Google खाता नहीं जुड़ा है।" : "✅ जुड़ा हुआ: " + (gname.isEmpty() ? "" : gname + "\n") + email);
        buttons.removeAllViews();
        if (email.isEmpty()) {
            TextView si = button("G  Google से साइन इन करें", true);
            si.setOnClickListener(v -> signIn());
            buttons.addView(si, topLp(10));
        } else {
            TextView sw = button("🔄  खाता बदलें", false);
            sw.setOnClickListener(v -> { if (!busy) { busy = true; GoogleLogin.signOut(this, () -> { busy = false; refresh(); signIn(); }); } });
            buttons.addView(sw, topLp(10));
            TextView so = button("🚪  साइन आउट करें", false);
            so.setOnClickListener(v -> { if (!busy) { busy = true; GoogleLogin.signOut(this, () -> { busy = false; refresh();
                Toast.makeText(this, "साइन आउट हो गया", Toast.LENGTH_SHORT).show(); }); } });
            buttons.addView(so, topLp(8));
        }
        if (!name.hasFocus()) name.setText(call);
        preview.setText(call.isEmpty() ? "अभी मैं बिना नाम के बात करूँगा।" : "ऐसे बुलाऊँगा: “" + UserName.greeting(call, false) + "”");
    }

    private void signIn() {
        error.setVisibility(android.view.View.GONE);
        if (!GoogleLogin.playServices(this)) { failed(-1, UserName.signInError(-1)); return; }
        if (!GoogleLogin.start(this, true)) failed(-3, "Google साइन-इन स्क्रीन नहीं खुल पाई। (कोड -3)");
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        GoogleLogin.onResult(this, req, data, new GoogleLogin.Cb() {
            @Override public void ok(String display, String email) {
                error.setVisibility(android.view.View.GONE);
                refresh();
                String call = Profile.callName(AccountActivity.this);
                Toast.makeText(AccountActivity.this, call.isEmpty() ? "साइन इन हो गया ✅" : "नमस्ते " + UserName.address(call) + "! साइन इन हो गया ✅",
                        Toast.LENGTH_LONG).show();
                setResult(RESULT_OK);
            }
            @Override public void fail(int code, String msg, boolean retrying) {
                if (retrying) { error.setText(msg + " — दूसरे तरीके से फिर कोशिश कर रहा हूँ…"); error.setVisibility(android.view.View.VISIBLE); return; }
                failed(code, msg);
            }
        });
    }

    private void failed(int code, String msg) {
        error.setText("⚠️ " + msg);
        error.setVisibility(android.view.View.VISIBLE);
        refresh();
        if (code == 12501 || isFinishing()) return; // the user cancelled: no dialog
        new AlertDialog.Builder(this)
                .setTitle("Google साइन-इन नहीं हुआ")
                .setMessage(msg + "\n\nकोई बात नहीं — अपना नाम खुद लिख दीजिए, मैं उसी नाम से आपसे बात करूँगा।")
                .setPositiveButton("✍️ नाम खुद लिखें", (d, w) -> typeName())
                .setNeutralButton("फिर कोशिश करें", (d, w) -> signIn())
                .setNegativeButton("रहने दें", null)
                .show();
    }

    private void typeName() {
        name.requestFocus();
        name.setSelection(name.getText().length());
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.showSoftInput(name, InputMethodManager.SHOW_IMPLICIT);
    }

    private void saveName() {
        String n = name.getText().toString().trim();
        Profile.setManual(this, n);
        name.clearFocus();
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(name.getWindowToken(), 0);
        refresh();
        Toast.makeText(this, n.isEmpty() ? "नाम हटा दिया" : "ठीक है, अब आपको “" + UserName.address(Profile.callName(this)) + "” कहूँगा ✅", Toast.LENGTH_LONG).show();
        setResult(RESULT_OK);
    }

    // ---------------------------------------------------------------- view helpers
    private LinearLayout.LayoutParams topLp(int top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(top);
        return lp;
    }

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

    private TextView text(String s, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setLineSpacing(dp(2), 1f);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private TextView button(String s, boolean primary) {
        TextView t = text(s, 15, primary ? Color.WHITE : Ui.SAFFRON_DARK, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(Ui.ripple(primary ? Ui.round(Ui.SAFFRON, dp(24)) : Ui.stroke(Ui.SURFACE, Ui.SAFFRON, dp(1), dp(24)),
                primary ? 0x55FFFFFF : 0x33F26A1B));
        t.setPadding(dp(18), dp(8), dp(18), dp(8));
        t.setMinHeight(dp(48));
        t.setClickable(true);
        return t;
    }
}
