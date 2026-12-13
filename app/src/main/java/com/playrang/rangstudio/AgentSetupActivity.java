package com.playrang.rangstudio;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * v5.0: "मित्र को और ताक़त दें" — clear Hindi (and English) disclosure before each optional power is turned on:
 * the phone agent (accessibility service), reading notifications, default assistant, Do Not Disturb access.
 * Each is OFF until the user turns it on in Android's own settings screen.
 */
public class AgentSetupActivity extends Activity {
    private SharedPreferences prefs;
    private LinearLayout body;
    private TextView agentStatus, notifStatus, assistStatus, dndStatus;

    private int dp(float v) { return Ui.dp(this, v); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (SignInGate.blocked(this)) return; // v6.1: locked until Google sign-in
        Ui.init(this);
        Ui.window(this);
        prefs = getSharedPreferences("mitra", MODE_PRIVATE);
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
        Ui.touch(back);
        back.setContentDescription("वापस");
        back.setOnClickListener(v -> finish());
        header.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView title = text("मित्र अस्त्र को और ताक़त दें", 20, Ui.TEXT, true);
        title.setPadding(dp(8), 0, 0, 0);
        Ui.oneLine(title);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(header);

        ScrollView sv = new ScrollView(this);
        body = new Ui.MaxWidthColumn(this);
        body.setPadding(dp(16), dp(8), dp(16), dp(24));
        android.widget.FrameLayout.LayoutParams blp = new android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.gravity = Gravity.CENTER_HORIZONTAL;
        sv.addView(body, blp);
        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        // ---- phone agent
        LinearLayout a = card();
        a.addView(text("🤖  मित्र अस्त्र एजेंट (फ़ोन चलाना)", 17, Ui.TEXT, true));
        a.addView(text("चालू करने पर मित्र अस्त्र आपके कहने पर दूसरे ऐप्स के अंदर काम कर सकता है — जैसे WhatsApp पर मैसेज भेजना, YouTube पर खोजकर चलाना, "
                + "सेटिंग्स में Wi-Fi/ब्लूटूथ चालू करना, गैलरी से फ़ोटो भेजना।", 14, Ui.TEXT, false));
        a.addView(text("यह Android की Accessibility (सुलभता) सुविधा इस्तेमाल करता है:\n"
                + "• सिर्फ़ तभी स्क्रीन पढ़ता और टैप/टाइप/स्क्रॉल करता है जब आप कोई काम कहते हैं।\n"
                + "• काम के हर कदम पर स्क्रीन के बटनों/लिखावट की सूची AI सेवा (आपकी Gemini key या मुफ़्त AI) को भेजी जाती है ताकि अगला कदम तय हो सके; "
                + "जिन ऐप्स की सूची नहीं पढ़ी जा सकती, उनके लिए (Gemini key होने पर) स्क्रीन की छोटी तस्वीर भेजी जा सकती है। मित्र इसे कहीं सेव नहीं करता।\n"
                + "• मैसेज भेजने, पोस्ट करने, पैसे/खरीदारी और कुछ हटाने से पहले मित्र अस्त्र “भेज दूँ?” जैसा पूछता है — आपकी ‘हाँ’ के बिना नहीं करता।\n"
                + "• पासवर्ड, PIN, OTP कभी नहीं भरता।\n"
                + "• ऊपर ■ रोकें दबाकर कभी भी रोकें। सेटिंग्स से कभी भी बंद करें।", 13.5f, Ui.MUTED, false));
        a.addView(text("Mitra uses the Accessibility API only to carry out tasks you ask for (read the current screen, tap, type, scroll). "
                + "The on-screen element list of each step is sent to the AI service to plan the next step; nothing is stored. "
                + "It asks before sending, posting, paying or deleting and never types passwords, PINs or OTPs.", 12.5f, Ui.MUTED, false));
        agentStatus = text("", 14, Ui.SAFFRON_DARK, true);
        a.addView(agentStatus);
        TextView on = button("स्वीकार करें और चालू करें", true);
        on.setOnClickListener(v -> {
            prefs.edit().putBoolean("agent_consent", true).apply();
            new AlertDialog.Builder(this)
                    .setTitle("अगली स्क्रीन में")
                    .setMessage("‘Installed apps / डाउनलोड किए गए ऐप’ में ‘मित्र अस्त्र एजेंट’ चुनें → चालू करें → Allow।\n\n"
                            + "अगर ‘Restricted setting / प्रतिबंधित सेटिंग’ लिखा आए (Android 13+, ऐप Play Store के बाहर से इंस्टॉल हो तो): "
                            + "नीचे ‘ऐप इन्फ़ो खोलें’ दबाएँ → ऊपर ⋮ → ‘Allow restricted settings’ → फिर यहाँ लौटकर दोबारा चालू करें।")
                    .setPositiveButton("ठीक है", (d, w) -> open(Agent.settingsIntent()))
                    .setNeutralButton("ऐप इन्फ़ो खोलें", (d, w) -> open(appInfo()))
                    .show();
        });
        add(a, on);
        TextView info = link("‘Restricted setting’ दिख रहा है? ऐप इन्फ़ो खोलें");
        info.setOnClickListener(v -> open(appInfo()));
        a.addView(info);

        // ---- notifications
        LinearLayout n = card();
        n.addView(text("🔔  मैसेज/नोटिफ़िकेशन पढ़कर सुनाना", 17, Ui.TEXT, true));
        n.addView(text("चालू करने पर आप पूछ सकते हैं “मेरे मैसेज पढ़ो” या “पापा को जवाब दो कि मैं आ रहा हूँ”। नोटिफ़िकेशन सिर्फ़ आपके पूछने पर, फ़ोन पर ही पढ़े "
                + "और बोले जाते हैं — न सेव होते हैं, न अपलोड, न AI को भेजे जाते हैं। जवाब भेजने से पहले मित्र पूछता है।", 13.5f, Ui.MUTED, false));
        notifStatus = text("", 14, Ui.SAFFRON_DARK, true);
        n.addView(notifStatus);
        TextView non = button("नोटिफ़िकेशन ऐक्सेस खोलें", false);
        non.setOnClickListener(v -> open(NotifService.settingsIntent()));
        add(n, non);

        // ---- default assistant
        LinearLayout s = card();
        s.addView(text("🎙️  होम बटन दबाकर रखें → मित्र अस्त्र", 17, Ui.TEXT, true));
        s.addView(text("मित्र अस्त्र को फ़ोन का डिफ़ॉल्ट डिजिटल असिस्टेंट बनाइए: फिर होम बटन (या कुछ फ़ोन में पावर बटन) दबाकर रखने पर Google की तरह मित्र अस्त्र खुलेगा और सुनने लगेगा। "
                + "अगली स्क्रीन में ‘Digital assistant app / डिजिटल असिस्टेंट ऐप’ → ‘मित्र अस्त्र’ चुनें।", 13.5f, Ui.MUTED, false));
        assistStatus = text("", 14, Ui.SAFFRON_DARK, true);
        s.addView(assistStatus);
        TextView son = button("डिफ़ॉल्ट असिस्टेंट चुनें", false);
        son.setOnClickListener(v -> openAssistantSettings());
        add(s, son);

        // ---- DND
        LinearLayout d = card();
        d.addView(text("🔕  ‘परेशान न करें’ (DND) बोलकर", 17, Ui.TEXT, true));
        d.addView(text("“DND चालू करो” बोलकर फ़ोन शांत करने के लिए एक बार अनुमति दें (वैकल्पिक)।", 13.5f, Ui.MUTED, false));
        dndStatus = text("", 14, Ui.SAFFRON_DARK, true);
        d.addView(dndStatus);
        TextView don = button("अनुमति दें", false);
        don.setOnClickListener(v -> open(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)));
        add(d, don);

        if ("notif".equals(getIntent().getStringExtra("section"))) sv.post(() -> sv.smoothScrollTo(0, n.getTop()));
    }

    @Override
    protected void onResume() {
        super.onResume();
        agentStatus.setText(AgentService.running() ? "✅ चालू है" : "⭕ बंद है");
        notifStatus.setText(NotifService.allowed(this) ? "✅ चालू है" : "⭕ बंद है");
        assistStatus.setText(isAssistant() ? "✅ मित्र अस्त्र डिफ़ॉल्ट असिस्टेंट है" : "⭕ अभी कोई और असिस्टेंट चुना है");
        boolean dnd = false;
        try { dnd = ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).isNotificationPolicyAccessGranted(); } catch (Exception ignored) { }
        dndStatus.setText(dnd ? "✅ अनुमति है" : "⭕ अनुमति नहीं");
    }

    boolean isAssistant() {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                android.app.role.RoleManager rm = (android.app.role.RoleManager) getSystemService(ROLE_SERVICE);
                if (rm != null && rm.isRoleHeld(android.app.role.RoleManager.ROLE_ASSISTANT)) return true;
            }
            String v = Settings.Secure.getString(getContentResolver(), "voice_interaction_service");
            if (v != null && v.startsWith(getPackageName() + "/")) return true;
            String a = Settings.Secure.getString(getContentResolver(), "assistant");
            return a != null && a.startsWith(getPackageName() + "/");
        } catch (Exception e) { return false; }
    }

    private void openAssistantSettings() {
        Intent[] tries = {
                new Intent(Settings.ACTION_VOICE_INPUT_SETTINGS),
                new Intent("android.settings.MANAGE_DEFAULT_APPS_SETTINGS"),
                new Intent(Settings.ACTION_SETTINGS)};
        for (Intent i : tries) {
            try { startActivity(i); return; } catch (Exception ignored) { }
        }
        Toast.makeText(this, "सेटिंग नहीं खुल पाई", Toast.LENGTH_SHORT).show();
    }

    private Intent appInfo() {
        return new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()));
    }

    private void open(Intent i) {
        try { startActivity(i); } catch (Exception e) {
            try { startActivity(new Intent(Settings.ACTION_SETTINGS)); } catch (Exception ignored) { }
        }
    }

    // ---------------------------------------------------------------- small view helpers
    private LinearLayout card() {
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

    private void add(LinearLayout card, TextView btn) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        card.addView(btn, lp);
    }

    private TextView text(String s, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        t.setTextColor(color);
        t.setLineSpacing(dp(2), 1f);
        t.setPadding(0, dp(4), 0, dp(2));
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private TextView link(String s) {
        TextView t = text(s, 14, Ui.SAFFRON_DARK, false);
        t.setMinHeight(dp(48));
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPaintFlags(t.getPaintFlags() | android.graphics.Paint.UNDERLINE_TEXT_FLAG);
        t.setClickable(true);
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
