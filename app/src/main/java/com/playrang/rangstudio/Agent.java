package com.playrang.rangstudio;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * v5.0 phone agent loop: look at the screen → ask the AI for one step → (confirm if it sends / pays / deletes) → act →
 * repeat, max {@link AgentPlan#MAX_STEPS} steps. Also small "recipes" that need no AI: tap WhatsApp/SMS Send after a
 * spoken "भेज दूँ?", flip a Wi-Fi/Bluetooth switch. Stop: the overlay ■ button, or saying "बस" to Mitra.
 */
final class Agent {
    interface Listener { void onAgentResult(String text, boolean ok); }

    private static volatile Agent cur;
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static Voice voice;

    private final Context app;
    private final String goal;
    private final Listener listener;
    private volatile boolean stopped;
    private volatile String stopWhy;
    private Thread thread;
    private List<String> resumeHistory;   // "जारी रखो": the previous run's steps

    // v5.1: the last run stopped at the step limit → "जारी रखो" continues it (for 10 minutes)
    private static String pausedGoal;
    private static List<String> pausedHistory;
    private static long pausedAt;

    static boolean canContinue() { return pausedGoal != null && System.currentTimeMillis() - pausedAt < 10 * 60000L; }

    /** Continues the task that stopped at the 15-step limit, with another 15 steps. */
    static boolean continueLast(Context c, Listener l) {
        if (!enabled() || !canContinue()) return false;
        stopAll(null);
        final Agent a = new Agent(c, pausedGoal, l);
        a.resumeHistory = pausedHistory;
        pausedGoal = null;
        cur = a;
        main.post(() -> voice(c));
        a.thread = new Thread(a::loop, "mitra-agent");
        a.thread.start();
        return true;
    }

    private Agent(Context c, String goal, Listener l) {
        this.app = c.getApplicationContext();
        this.goal = AgentPlan.cleanGoal(goal);
        this.listener = l;
    }

    static boolean enabled() { return AgentService.running(); }
    static boolean isRunning() { return cur != null; }

    static void stopAll(String why) {
        Agent a = cur;
        if (a == null) return;
        a.stopWhy = why;
        a.stopped = true;
        if (a.thread != null) a.thread.interrupt();
    }

    private static Voice voice(Context c) {
        if (voice == null) {
            final SharedPreferences p = c.getSharedPreferences("mitra", Context.MODE_PRIVATE);
            voice = new Voice(c.getApplicationContext(), () -> Lang.get(p.getString("lang", "auto")));
        }
        return voice;
    }

    /** Starts the AI-planned loop. @return false when the agent service is off. */
    static boolean start(Context c, String goal, Listener l) {
        if (!enabled()) return false;
        stopAll(null);
        final Agent a = new Agent(c, goal, l);
        cur = a;
        main.post(() -> voice(c)); // TTS must be created on the main thread
        a.thread = new Thread(a::loop, "mitra-agent");
        a.thread.start();
        return true;
    }

    /** After Mitra opened a chat with the message typed in (WhatsApp / SMS): confirm, then tap Send. */
    static boolean sendAfterOpen(Context c, final String who, final String[] pkgs, Listener l) {
        if (!enabled()) return false;
        stopAll(null);
        final Agent a = new Agent(c, "send message to " + who, l);
        cur = a;
        main.post(() -> voice(c));
        a.thread = new Thread(() -> a.sendLoop(who, pkgs), "mitra-agent-send");
        a.thread.start();
        return true;
    }

    /** After Mitra opened a settings page: flip its main switch to on/off. */
    static boolean toggleAfterOpen(Context c, final String what, final boolean on, Listener l) {
        if (!enabled()) return false;
        stopAll(null);
        final Agent a = new Agent(c, what + (on ? " on" : " off"), l);
        cur = a;
        main.post(() -> voice(c));
        a.thread = new Thread(() -> a.toggleLoop(what, on), "mitra-agent-toggle");
        a.thread.start();
        return true;
    }

    // ------------------------------------------------------------------ loops
    private void loop() {
        AgentService s = AgentService.get();
        if (s == null) { finish(false, "मित्र अस्त्र एजेंट बंद है।"); return; }
        SharedPreferences p = app.getSharedPreferences("mitra", Context.MODE_PRIVATE);
        String key = p.getString("gemini_key", "");
        String model = p.getString("gemini_model", "gemini-flash-latest");
        List<String> history = resumeHistory != null ? resumeHistory : AgentPlan.newHistory();
        if (resumeHistory != null) history.add("(the user said: continue — keep working on the same goal)");
        String lastScreen = null;
        int same = 0, aiFails = 0, bad = 0;
        boolean lastFailed = false;
        // v5.1 browser path: a website in the goal is opened in the browser first, then the normal loop works on the page
        String site = resumeHistory == null ? AgentPlan.siteUrl(goal) : null;
        if (site != null) {
            s.showStep("🌐 " + site + " खोल रहा हूँ…");
            boolean ok = openUrl(site);
            history.add("open_url \"" + site + "\"" + (ok ? " → ok" : " → FAILED"));
            sleep(2500);
        }
        for (int step = 1; step <= AgentPlan.MAX_STEPS; step++) {
            if (stopped) { finish(false, stopWhy == null ? "रोक दिया।" : stopWhy); return; }
            s.showStep("कदम " + step + ": स्क्रीन देख रहा हूँ…");
            s.settle(450, 2500);
            if (stopped) continue;
            List<AgentPlan.Node> nodes = s.snapshot();
            String pkg = s.topPackage();
            String screen = AgentPlan.describe(pkg, nodes, 5000);
            same = AgentPlan.sameScreen(screen, lastScreen) ? same + 1 : 0;
            lastScreen = screen;
            if (same >= 3) { finish(false, "स्क्रीन आगे नहीं बढ़ रही, इसलिए रुक गया। बाकी काम आप कर लीजिए या दूसरे शब्दों में बताइए।"); return; }
            if (AgentPlan.isPinScreen(pkg, nodes)) { finish(false, "यहाँ PIN आपको खुद डालना है 🔒 — मित्र अस्त्र कभी PIN या पासवर्ड नहीं डालता।"); return; }
            String img = null;
            if (key.trim().length() > 10 && AgentPlan.wantScreenshot(pkg, nodes, same, lastFailed)) img = s.screenshotB64();
            s.showStep("कदम " + step + ": सोच रहा हूँ…");
            String reply = AiClient.complete(AgentPlan.SYSTEM,
                    AgentPlan.userTurn(goal, history, screen + (img != null ? "(a screenshot of the screen is attached)\n" : ""), step),
                    key, model, img, true, 20000);
            if (stopped) continue;
            if (reply == null) {
                if (++aiFails >= 2) { finish(false, "AI से जवाब नहीं मिला (इंटरनेट/मुफ़्त सीमा)। थोड़ी देर बाद फिर कहिए, या सेटिंग्स में Gemini key डालिए।"); return; }
                step--;
                sleep(1500);
                continue;
            }
            AgentPlan.Step st = AgentPlan.parse(reply);
            if (!st.valid()) {
                history.add("(your last reply was not valid JSON — answer with one JSON object)");
                if (++bad >= 3) { finish(false, "यह काम समझ नहीं पाया। थोड़ा साफ़-साफ़ बताइए।"); return; }
                continue;
            }
            if (!st.say.isEmpty()) s.showStep(st.say);
            boolean ok;
            AgentPlan.Node n = AgentPlan.byId(nodes, st.id);
            switch (st.action) {
                case "done": finish(true, st.say.isEmpty() ? "हो गया।" : st.say); return;
                case "fail": finish(false, st.say.isEmpty() ? "यह काम पूरा नहीं हो पाया।" : st.say); return;
                case "open_app": ok = openApp(st.app.isEmpty() ? st.text : st.app); break;
                case "open_url": ok = !st.url.isEmpty() && openUrl(st.url.startsWith("http") ? st.url : "https://" + st.url); break;
                case "tap": case "long_press": {
                    if (n == null) { ok = false; break; }
                    int risk = AgentPlan.risk(n, "tap", "");
                    if (risk != AgentPlan.SAFE && !confirm(AgentPlan.question(risk, n.label()))) {
                        finish(false, "ठीक है, नहीं किया।");
                        return;
                    }
                    ok = "tap".equals(st.action) ? s.tap(st.id) : s.longPress(st.id);
                    break;
                }
                case "type": {
                    if (AgentPlan.risk(n, "type", st.text) == AgentPlan.SECRET) {
                        finish(false, "पासवर्ड, PIN या OTP मैं नहीं भरता — वह हिस्सा आप खुद भर दीजिए।");
                        return;
                    }
                    ok = s.type(st.id, st.text);
                    break;
                }
                case "enter": ok = s.enter(); if (!ok) history.add("(enter key not available here: tap the search/send button instead)"); break;
                case "scroll": ok = s.scroll(st.dir); break;
                case "back": ok = s.global("back"); break;
                case "home": ok = s.global("home"); break;
                case "wait": sleep(1500); ok = true; break;
                case "tap_xy": ok = st.x >= 0 && st.y >= 0 && s.tapXY(st.x, st.y); break;
                default: ok = false; history.add("(unknown action " + st.action + ")");
            }
            history.add(st + (n != null ? " [" + n.kind() + " \"" + trim(n.label()) + "\"]" : "") + (ok ? " → ok" : " → FAILED"));
            lastFailed = !ok;
            sleep(ok ? 350 : 150);
        }
        pausedGoal = goal;
        pausedHistory = history.size() > 30 ? new java.util.ArrayList<>(history.subList(history.size() - 30, history.size())) : history;
        pausedAt = System.currentTimeMillis();
        finish(false, AgentPlan.MAX_STEPS + " कदम हो गए, काम अभी पूरा नहीं हुआ। आगे करना हो तो बोलिए “जारी रखो”, या बाकी आप कर लीजिए।");
    }

    private void sendLoop(String who, String[] pkgs) {
        AgentService s = AgentService.get();
        if (s == null) { finish(false, null); return; }
        long end = System.currentTimeMillis() + 9000;
        int send = -1;
        while (System.currentTimeMillis() < end && !stopped) {
            s.settle(400, 1500);
            String pkg = s.topPackage();
            boolean right = pkgs == null || pkgs.length == 0;
            if (pkgs != null) for (String p : pkgs) if (pkg != null && pkg.startsWith(p)) right = true;
            if (right) {
                send = AgentPlan.findSend(s.snapshot());
                if (send >= 0) break;
            }
            sleep(500);
        }
        if (stopped) { finish(false, stopWhy); return; }
        if (send < 0) { finish(false, "मैसेज तैयार है — Send ➤ बटन आप दबा दीजिए।"); return; }
        if (!confirm((who == null || who.isEmpty() ? "" : who + " को ") + "भेज दूँ?")) { finish(false, "ठीक है, नहीं भेजा। मैसेज वहीं लिखा है।"); return; }
        AgentService s2 = AgentService.get();
        if (s2 == null) { finish(false, null); return; }
        // the screen may have changed while we asked: find the button again
        s2.settle(200, 800);
        int again = AgentPlan.findSend(s2.snapshot());
        boolean ok = again >= 0 && s2.tap(again);
        finish(ok, ok ? "भेज दिया ✅" : "Send बटन नहीं दब पाया — आप दबा दीजिए।");
    }

    private void toggleLoop(String what, boolean on) {
        AgentService s = AgentService.get();
        if (s == null) { finish(false, null); return; }
        String[] words;
        switch (what) {
            case "wifi": words = new String[]{"wi‑fi", "wi-fi", "wifi", "wlan", "वाई-फ़ाई", "वाईफाई", "वाई-फाई"}; break;
            case "bluetooth": words = new String[]{"bluetooth", "ब्लूटूथ"}; break;
            case "hotspot": words = new String[]{"hotspot", "हॉटस्पॉट", "portable"}; break;
            case "airplane": words = new String[]{"airplane", "aeroplane", "flight", "हवाई", "फ़्लाइट"}; break;
            case "location": words = new String[]{"location", "लोकेशन", "स्थान", "use location"}; break;
            case "data": words = new String[]{"mobile data", "मोबाइल डेटा", "data"}; break;
            case "dark": words = new String[]{"dark", "डार्क", "night"}; break;
            default: words = new String[]{what};
        }
        long end = System.currentTimeMillis() + 7000;
        while (System.currentTimeMillis() < end && !stopped) {
            s.settle(400, 1500);
            List<AgentPlan.Node> nodes = s.snapshot();
            int id = AgentPlan.findSwitch(nodes, words);
            if (id >= 0) {
                AgentPlan.Node n = AgentPlan.byId(nodes, id);
                if (n != null && n.checked == on) { finish(true, "पहले से " + (on ? "चालू" : "बंद") + " है ✅"); return; }
                boolean ok = s.tap(id);
                sleep(900);
                List<AgentPlan.Node> after = s.snapshot();
                AgentPlan.Node m = AgentPlan.byId(after, AgentPlan.findSwitch(after, words));
                boolean verified = m != null && m.checked == on;
                finish(ok && verified, !ok ? "स्विच नहीं दब पाया — आप दबा दीजिए।"
                        : verified ? (on ? "चालू कर दिया ✅" : "बंद कर दिया ✅") : "स्विच दबा दिया — स्क्रीन पर एक बार देख लीजिए।");
                return;
            }
            sleep(500);
        }
        finish(false, stopped ? stopWhy : "स्विच नहीं मिला — स्क्रीन पर आप चालू/बंद कर लीजिए।");
    }

    // ------------------------------------------------------------------ helpers
    /** Opens a web page in Chrome when installed (its pages are readable by the agent), else the default browser. */
    private boolean openUrl(String url) {
        Intent i = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (app.getPackageManager().getLaunchIntentForPackage("com.android.chrome") != null) {
            try { app.startActivity(new Intent(i).setPackage("com.android.chrome")); return true; } catch (Exception ignored) { }
        }
        try { app.startActivity(i); return true; } catch (Exception e) { return false; }
    }

    private boolean openApp(String name) {
        Intent i = ActionHandler.appIntent(app, name);
        if (i == null) return false;
        try { app.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return true; } catch (Exception e) { return false; }
    }

    /** Speaks the question, shows हाँ/नहीं on the overlay, and also listens for a spoken yes/no. Waits max 25 s. */
    private boolean confirm(String q) {
        final AgentService s = AgentService.get();
        if (s == null) return false;
        final CountDownLatch l = new CountDownLatch(1);
        final int[] ans = {0};
        final Ear[] ear = {null};
        main.post(() -> {
            s.showConfirm(q, () -> { ans[0] = 1; l.countDown(); }, () -> { ans[0] = -1; l.countDown(); });
            voice(app).speak(q, true, () -> {
                if (l.getCount() == 0) return;
                try {
                    ear[0] = new Ear(app, new Ear.Cb() {
                        public void onListening() { }
                        public void onLevel(float v) { }
                        public void onPartial(String t) { }
                        public void onFinal(String t) {
                            int yn = AgentPlan.yesNo(t);
                            if (yn != 0 && l.getCount() > 0) { ans[0] = yn; l.countDown(); }
                        }
                        public void onFail(int r, String m) { } // buttons still work
                    });
                    SharedPreferences p = app.getSharedPreferences("mitra", Context.MODE_PRIVATE);
                    ear[0].start(Lang.srLocale(Lang.get(p.getString("lang", "auto")), p.getString("auto_sr", "hi-IN")), 6000, false);
                } catch (Throwable ignored) { }
            });
        });
        try { l.await(25, TimeUnit.SECONDS); } catch (InterruptedException e) { return false; }
        main.post(() -> { if (ear[0] != null) ear[0].destroy(); });
        return ans[0] == 1 && !stopped;
    }

    private void say(String t) { main.post(() -> voice(app).speak(t, true, null)); }

    private void finish(final boolean ok, final String text) {
        if (cur == this) cur = null;
        final AgentService s = AgentService.get();
        if (s != null && text != null) s.showStep(text);
        main.post(() -> {
            if (text != null) voice(app).speak(text, true, null);
            if (text != null) Convo.add("assistant", text);
            if (listener != null && text != null) try { listener.onAgentResult(text, ok); } catch (Throwable ignored) { }
        });
        main.postDelayed(() -> { if (cur == null && s != null) s.hideOverlay(); }, 3500);
    }

    private static String trim(String s) { return s.length() > 40 ? s.substring(0, 40) + "…" : s; }

    private static void sleep(long ms) { try { Thread.sleep(ms); } catch (InterruptedException ignored) { } }

    /** Opens Android's accessibility settings (to turn the agent on). */
    static Intent settingsIntent() {
        return new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }
}
