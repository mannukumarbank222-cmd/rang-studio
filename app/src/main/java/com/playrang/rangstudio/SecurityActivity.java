package com.playrang.rangstudio;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/**
 * v6.3 🛡️ सुरक्षा — one screen: privacy health check, फर्जी लिंक/SMS जांच, Wi-Fi & data, ऐप परमिशन/जासूसी ऐप स्कैन.
 * Read-only: nothing on the phone is changed; every "ठीक करें" opens the matching Android settings page.
 * Also receives text shared from other apps (Share › Mitra Astra) or selected text (⋮ › "लिंक जांचें").
 */
public class SecurityActivity extends Activity {
    static final String EXTRA_TEXT = "sec_text";
    static final String EXTRA_SECTION = "sec_section";

    private final Handler main = new Handler(Looper.getMainLooper());
    private LinearLayout body, healthBox, appsBox, netBox;
    private EditText linkIn;
    private TextView linkOut, healthScore;
    private ScrollView scroll;
    private boolean showSystem;

    private int dp(float v) { return Ui.dp(this, v); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (SignInGate.blocked(this)) return;
        Ui.init(this);
        Ui.window(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        root.setFitsSystemWindows(true);
        root.addView(header(), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout centre = new LinearLayout(this);
        centre.setGravity(Gravity.CENTER_HORIZONTAL);
        body = new Ui.MaxWidthColumn(this);
        body.setPadding(dp(14), dp(10), dp(14), dp(28));
        centre.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        scroll.addView(centre);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        buildHealth();
        buildLink();
        buildNetwork();
        buildApps();
        buildRules();
        handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        handleIntent(i);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (healthBox != null) refreshHealth();
        if (netBox != null) refreshNetwork();
    }

    private void handleIntent(Intent i) {
        if (i == null || linkIn == null) return;
        CharSequence t = null;
        if (Intent.ACTION_SEND.equals(i.getAction())) t = i.getCharSequenceExtra(Intent.EXTRA_TEXT);
        else if (Intent.ACTION_PROCESS_TEXT.equals(i.getAction())) t = i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT);
        else if (i.hasExtra(EXTRA_TEXT)) t = i.getStringExtra(EXTRA_TEXT);
        if (t != null && t.length() > 0) {
            linkIn.setText(t);
            checkLink();
            main.post(() -> scroll.smoothScrollTo(0, ((View) linkIn.getParent()).getTop()));
        } else if ("apps".equals(i.getStringExtra(EXTRA_SECTION))) {
            main.post(() -> scroll.smoothScrollTo(0, appsBox.getTop()));
            scanApps();
        }
    }

    // ------------------------------------------------------------------ views
    private View header() {
        LinearLayout h = new LinearLayout(this);
        h.setOrientation(LinearLayout.HORIZONTAL);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setBackground(Ui.gradient(Ui.SAFFRON_LIGHT, Ui.SAFFRON_DARK));
        h.setPadding(dp(4), dp(4), dp(16), dp(4));
        h.setMinimumHeight(dp(56));
        h.setElevation(dp(4));
        TextView back = new TextView(this);
        back.setText("←");
        back.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 24);
        back.setTextColor(Color.WHITE);
        back.setGravity(Gravity.CENTER);
        back.setBackground(Ui.ripple(null, 0x40FFFFFF));
        Ui.touch(back);
        back.setContentDescription("वापस");
        back.setOnClickListener(v -> finish());
        h.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView title = new TextView(this);
        title.setText("🛡️ फ़ोन सुरक्षा");
        title.setTextSize(19);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(Color.WHITE);
        title.setPadding(dp(8), 0, 0, 0);
        Ui.oneLine(title);
        h.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return h;
    }

    private LinearLayout card(String title, String sub) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(Ui.stroke(Ui.SURFACE, Ui.CHIP_STROKE, dp(1), dp(16)));
        c.setPadding(dp(16), dp(14), dp(16), dp(14));
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(17);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(Ui.TEXT);
        c.addView(t);
        if (sub != null) {
            TextView s = text(sub, 13, Ui.MUTED);
            s.setPadding(0, dp(2), 0, dp(6));
            c.addView(s);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        body.addView(c, lp);
        return c;
    }

    private TextView text(String s, float size, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setLineSpacing(0, 1.15f);
        return t;
    }

    private TextView button(String label, boolean primary, View.OnClickListener l) {
        TextView bt = new TextView(this);
        bt.setText(label);
        bt.setTextSize(15);
        bt.setGravity(Gravity.CENTER);
        bt.setTypeface(Typeface.DEFAULT_BOLD);
        bt.setPadding(dp(16), dp(10), dp(16), dp(10));
        if (primary) { bt.setTextColor(Color.WHITE); bt.setBackground(Ui.ripple(Ui.round(Ui.SAFFRON, dp(24)), 0x40FFFFFF)); }
        else { bt.setTextColor(Ui.SAFFRON_DARK); bt.setBackground(Ui.chip(this)); }
        Ui.touch(bt);
        bt.setOnClickListener(l);
        return bt;
    }

    private void addButton(LinearLayout parent, TextView bt) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        parent.addView(bt, lp);
    }

    private void open(String action, String pkg) {
        try {
            Intent i = new Intent(action);
            if (pkg != null) i.setData(Uri.parse("package:" + pkg));
            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) {
            try { startActivity(new Intent(Settings.ACTION_SETTINGS)); } catch (Exception ignored) { }
        }
    }

    // ------------------------------------------------------------------ 5. health check
    private void buildHealth() {
        LinearLayout c = card("✅ वन-टैप सुरक्षा जांच", "स्क्रीन लॉक, USB डीबगिंग, अनजान सोर्स, Accessibility, सिक्योरिटी अपडेट");
        healthScore = text("", 30, Ui.SAFFRON_DARK);
        healthScore.setTypeface(Typeface.DEFAULT_BOLD);
        c.addView(healthScore);
        healthBox = new LinearLayout(this);
        healthBox.setOrientation(LinearLayout.VERTICAL);
        c.addView(healthBox);
        addButton(c, button("🔄 फिर से जांचें", false, v -> refreshHealth()));
    }

    private void refreshHealth() {
        new Thread(() -> {
            List<SecurityScan.Check> cs = SecurityScan.health(this);
            main.post(() -> {
                if (isFinishing()) return;
                int sc = SecurityScan.score(cs);
                healthScore.setText(sc + "/100  " + (sc >= 90 ? "बहुत बढ़िया" : sc >= 70 ? "ठीक है" : "सुधार ज़रूरी"));
                healthBox.removeAllViews();
                for (SecurityScan.Check k : cs) {
                    LinearLayout row = new LinearLayout(this);
                    row.setOrientation(LinearLayout.VERTICAL);
                    row.setPadding(0, dp(6), 0, dp(6));
                    row.addView(text((k.ok ? "✅ " : "⚠️ ") + k.title, 15, Ui.TEXT));
                    if (!k.ok) {
                        row.addView(text(k.fix, 13, Ui.MUTED));
                        final String act = k.action;
                        addButton(row, button("ठीक करें →", false, v -> open(act, null)));
                    }
                    healthBox.addView(row);
                }
            });
        }, "sec-health").start();
    }

    // ------------------------------------------------------------------ 2. phishing / fraud link guard
    private void buildLink() {
        LinearLayout c = card("🔗 फर्जी लिंक / SMS जांच", "शक वाला लिंक या पूरा मैसेज यहाँ डालें। दूसरे ऐप से Share › Mitra Astra भी कर सकते हैं।");
        linkIn = new EditText(this);
        linkIn.setHint("लिंक या मैसेज पेस्ट करें");
        linkIn.setHintTextColor(Ui.MUTED);
        linkIn.setTextColor(Ui.TEXT);
        linkIn.setTextSize(15);
        linkIn.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_VARIATION_URI);
        linkIn.setMinLines(2);
        linkIn.setMaxLines(6);
        linkIn.setBackground(Ui.round(Ui.INPUT_BG, dp(12)));
        linkIn.setPadding(dp(12), dp(10), dp(12), dp(10));
        c.addView(linkIn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        TextView chk = button("🔍 जांचें", true, v -> checkLink());
        btns.addView(chk);
        TextView paste = button("📋 पेस्ट", false, v -> {
            try {
                android.content.ClipboardManager cb = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (cb != null && cb.hasPrimaryClip() && cb.getPrimaryClip().getItemCount() > 0) {
                    linkIn.setText(cb.getPrimaryClip().getItemAt(0).coerceToText(this));
                    checkLink();
                }
            } catch (Exception ignored) { }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(8);
        btns.addView(paste, lp);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(8);
        c.addView(btns, blp);
        linkOut = text("", 15, Ui.TEXT);
        linkOut.setPadding(0, dp(10), 0, 0);
        linkOut.setTextIsSelectable(true);
        c.addView(linkOut);
    }

    private void checkLink() {
        String t = linkIn.getText().toString().trim();
        if (t.isEmpty()) { Toast.makeText(this, "पहले लिंक या मैसेज डालें", Toast.LENGTH_SHORT).show(); return; }
        LinkGuard.Result r = LinkGuard.checkText(t);
        linkOut.setText(LinkGuard.verdict(r));
        linkOut.setTextColor(r.level == LinkGuard.DANGER ? Color.parseColor("#D93025") : r.level == LinkGuard.CAUTION ? Color.parseColor("#E37400") : Ui.TEXT);
    }

    // ------------------------------------------------------------------ 3. Wi-Fi & data
    private void buildNetwork() {
        LinearLayout c = card("📶 Wi-Fi और डेटा सुरक्षा", "खुले Wi-Fi की चेतावनी, और कौन-सा ऐप पीछे से ज़्यादा डेटा भेज रहा है");
        netBox = new LinearLayout(this);
        netBox.setOrientation(LinearLayout.VERTICAL);
        c.addView(netBox);
        Switch sw = new Switch(this);
        sw.setText("खुले Wi-Fi से जुड़ने पर अलर्ट दें");
        sw.setTextColor(Ui.TEXT);
        sw.setTextSize(15);
        sw.setChecked(WifiAlert.enabled(this));
        Ui.touch(sw);
        sw.setOnCheckedChangeListener((v, on) -> {
            WifiAlert.setEnabled(this, on);
            if (on && android.os.Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 71);
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        c.addView(sw, lp);
    }

    private void refreshNetwork() {
        new Thread(() -> {
            SecurityScan.Wifi w = SecurityScan.wifi(this);
            boolean usage = SecurityScan.hasUsageAccess(this);
            List<SecurityScan.DataUse> data = usage ? SecurityScan.backgroundData(this) : null;
            main.post(() -> {
                if (isFinishing()) return;
                netBox.removeAllViews();
                String net;
                if (!w.onWifi) net = "📱 अभी मोबाइल डेटा / कोई Wi-Fi नहीं।";
                else if (!w.known) net = "📶 Wi-Fi से जुड़े हैं (सुरक्षा का प्रकार यह फ़ोन नहीं बताता)।";
                else if (w.open) net = "⚠️ Wi-Fi: " + w.security + "\nइस पर बैंक, UPI या पासवर्ड वाले ऐप न चलाएं।";
                else net = "✅ Wi-Fi सुरक्षित: " + w.security;
                if (w.vpn) net += "\n🔒 VPN चालू है।";
                if (w.privateDns) net += "\n🔒 प्राइवेट DNS चालू है।";
                netBox.addView(text(net, 15, w.open ? Color.parseColor("#D93025") : Ui.TEXT));
                if (!usage) {
                    netBox.addView(text("\nपीछे से डेटा भेजने वाले ऐप देखने के लिए \"Usage access\" में Mitra Astra को अनुमति दें (सिर्फ़ गिनती पढ़ी जाती है, कुछ भेजा नहीं जाता)।", 13, Ui.MUTED));
                    addButton(netBox, button("Usage access दें →", false, v -> open(Settings.ACTION_USAGE_ACCESS_SETTINGS, null)));
                } else if (data == null || data.isEmpty()) {
                    netBox.addView(text("\nपिछले 24 घंटे में कोई ऐप पीछे से डेटा भेजता नहीं दिखा।", 14, Ui.MUTED));
                } else {
                    netBox.addView(text("\nपिछले 24 घंटे — पीछे से सबसे ज़्यादा डेटा भेजने वाले ऐप:", 14, Ui.MUTED));
                    for (SecurityScan.DataUse d : data)
                        netBox.addView(text("• " + d.label + " — भेजा " + SecurityScan.size(d.bgSent) + " (कुल " + SecurityScan.size(d.total) + ")", 14, Ui.TEXT));
                }
            });
        }, "sec-net").start();
    }

    // ------------------------------------------------------------------ 1. app permission / spyware scanner
    private void buildApps() {
        LinearLayout c = card("🕵️ ऐप परमिशन और जासूसी ऐप स्कैन", "किस ऐप के पास कैमरा, माइक, लोकेशन, SMS जैसी अनुमति है — और कौन-सा ऐप छिपा या संदिग्ध है");
        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.addView(button("🔍 ऐप्स स्कैन करें", true, v -> scanApps()));
        c.addView(btns);
        Switch sys = new Switch(this);
        sys.setText("सिस्टम ऐप्स भी दिखाएं");
        sys.setTextColor(Ui.TEXT);
        sys.setTextSize(14);
        Ui.touch(sys);
        sys.setOnCheckedChangeListener((v, on) -> { showSystem = on; scanApps(); });
        c.addView(sys);
        appsBox = new LinearLayout(this);
        appsBox.setOrientation(LinearLayout.VERTICAL);
        c.addView(appsBox);
    }

    private void scanApps() {
        appsBox.removeAllViews();
        ProgressBar pb = new ProgressBar(this);
        appsBox.addView(pb);
        final boolean sys = showSystem;
        new Thread(() -> {
            List<SecurityScan.AppRisk> list = SecurityScan.scanApps(this, sys);
            main.post(() -> {
                if (isFinishing()) return;
                appsBox.removeAllViews();
                int sus = 0, watch = 0;
                for (SecurityScan.AppRisk a : list) { if (a.score >= 60) sus++; else if (a.score >= 30) watch++; }
                appsBox.addView(text(list.size() + " ऐप्स के पास संवेदनशील अनुमति — 🔴 " + sus + " संदिग्ध, 🟠 " + watch + " ध्यान दें। किसी ऐप पर टैप करके अनुमति हटाएं या ऐप हटाएं।", 14, Ui.MUTED));
                int shown = 0;
                for (SecurityScan.AppRisk a : list) {
                    if (++shown > 80) break;
                    appsBox.addView(appRow(a));
                }
            });
        }, "sec-apps").start();
    }

    private View appRow(SecurityScan.AppRisk a) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setPadding(dp(10), dp(10), dp(10), dp(10));
        r.setBackground(Ui.ripple(Ui.round(a.score >= 60 ? (Ui.dark ? 0x33D93025 : 0x14D93025) : Color.TRANSPARENT, dp(12)), 0x22F26A1B));
        TextView t = text(a.label + "   " + SecurityScan.riskWord(a), 15, Ui.TEXT);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        r.addView(t);
        StringBuilder sb = new StringBuilder();
        if (!a.perms.isEmpty()) sb.append(android.text.TextUtils.join("  ", a.perms));
        for (String f : a.flags) sb.append(sb.length() > 0 ? "\n" : "").append("• ").append(f);
        if (sb.length() > 0) r.addView(text(sb.toString(), 13, Ui.MUTED));
        r.setClickable(true);
        r.setFocusable(true);
        r.setMinimumHeight(dp(48));
        final String pkg = a.pkg;
        r.setOnClickListener(v -> open(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(4);
        r.setLayoutParams(lp);
        return r;
    }

    // ------------------------------------------------------------------ tips
    private void buildRules() {
        LinearLayout c = card("💡 याद रखें", null);
        c.addView(text("• OTP, UPI पिन, पासवर्ड कभी किसी को न बताएं — बैंक कभी नहीं मांगता।\n"
                + "• पैसे लेने के लिए UPI पिन डालने की ज़रूरत नहीं होती।\n"
                + "• ऐप सिर्फ़ Play Store / Indus Appstore से इंस्टॉल करें।\n"
                + "• ठगी होने पर तुरंत 1930 पर कॉल करें या cybercrime.gov.in पर शिकायत करें।\n"
                + "• यह जांच फ़ोन पर ही होती है; आपकी ऐप्स या मैसेज की जानकारी कहीं भेजी नहीं जाती।", 14, Ui.TEXT));
    }
}
