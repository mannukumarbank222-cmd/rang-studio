package com.playrang.rangstudio;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.ArrayList;
import java.util.List;

/**
 * v5.0 optional notification reader (OFF by default; the user grants "Notification access" after the disclosure in
 * {@link AgentSetupActivity}). Used only when the user asks: "मेरे मैसेज पढ़ो" reads the newest notifications aloud on
 * the phone, "पापा को जवाब दो कि …" replies through the notification's own reply button after a "भेज दूँ?" check.
 * Nothing is stored or uploaded; notification text is not sent to the AI.
 */
public class NotifService extends NotificationListenerService {
    private static volatile NotifService inst;

    static final class Item {
        String app = "", pkg = "", title = "", text = "", key = "";
        long when;
        Notification.Action reply;
        RemoteInput input;
    }

    @Override public void onListenerConnected() { inst = this; }
    @Override public void onListenerDisconnected() { inst = null; }
    @Override public void onDestroy() { inst = null; super.onDestroy(); }

    static boolean allowed(Context c) {
        String flat = Settings.Secure.getString(c.getContentResolver(), "enabled_notification_listeners");
        return flat != null && flat.contains(new ComponentName(c, NotifService.class).flattenToString());
    }

    static List<Item> recent(int max) {
        List<Item> out = new ArrayList<>();
        NotifService s = inst;
        if (s == null) return out;
        StatusBarNotification[] all;
        try { all = s.getActiveNotifications(); } catch (Exception e) { return out; }
        if (all == null) return out;
        PackageManager pm = s.getPackageManager();
        List<StatusBarNotification> l = new ArrayList<>();
        for (StatusBarNotification n : all) {
            if (n == null || n.isOngoing() || s.getPackageName().equals(n.getPackageName())) continue;
            Notification no = n.getNotification();
            if (no == null || (no.flags & Notification.FLAG_GROUP_SUMMARY) != 0) continue;
            l.add(n);
        }
        java.util.Collections.sort(l, (a, b) -> Long.compare(b.getPostTime(), a.getPostTime()));
        for (StatusBarNotification n : l) {
            Notification no = n.getNotification();
            Bundle ex = no.extras;
            Item it = new Item();
            it.pkg = n.getPackageName();
            it.key = n.getKey();
            it.when = n.getPostTime();
            try { it.app = String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(it.pkg, 0))); } catch (Exception e) { it.app = it.pkg; }
            CharSequence t = ex == null ? null : ex.getCharSequence(Notification.EXTRA_TITLE);
            CharSequence x = ex == null ? null : ex.getCharSequence(Notification.EXTRA_BIG_TEXT);
            if (x == null && ex != null) x = ex.getCharSequence(Notification.EXTRA_TEXT);
            it.title = t == null ? "" : t.toString();
            it.text = x == null ? "" : x.toString();
            if (it.title.isEmpty() && it.text.isEmpty()) continue;
            if (no.actions != null) for (Notification.Action a : no.actions) {
                RemoteInput[] ri = a.getRemoteInputs();
                if (ri != null && ri.length > 0 && a.actionIntent != null) { it.reply = a; it.input = ri[0]; break; }
            }
            out.add(it);
            if (out.size() >= max) break;
        }
        return out;
    }

    static String summary(List<Item> items) {
        if (inst == null) return "नोटिफ़िकेशन सेवा अभी जुड़ी नहीं है — एक बार फ़ोन की सेटिंग में मित्र अस्त्र की ‘नोटिफ़िकेशन ऐक्सेस’ बंद करके फिर चालू कीजिए।";
        if (items.isEmpty()) return "अभी कोई नया नोटिफ़िकेशन या मैसेज नहीं है। 👍";
        StringBuilder sb = new StringBuilder(items.size() == 1 ? "एक नया नोटिफ़िकेशन है: " : items.size() + " नए नोटिफ़िकेशन हैं। ");
        int i = 0;
        for (Item it : items) {
            String text = it.text.length() > 140 ? it.text.substring(0, 140) + "…" : it.text;
            sb.append(it.app).append(" पर ").append(it.title.isEmpty() ? "" : it.title + ": ").append(text).append("। ");
            if (++i >= 5) break;
        }
        boolean canReply = false;
        for (Item it : items) if (it.reply != null) canReply = true;
        if (canReply) sb.append("जवाब देना हो तो बोलिए, जैसे “").append(firstReplyName(items)).append(" को जवाब दो कि …”।");
        return sb.toString().trim();
    }

    private static String firstReplyName(List<Item> items) {
        for (Item it : items) if (it.reply != null && !it.title.isEmpty()) return it.title;
        return "पापा";
    }

    /** Newest notification from this person that has a reply button. */
    static Item findReplyable(String who) {
        Item best = null;
        double bestScore = 0;
        for (Item it : recent(25)) {
            if (it.reply == null) continue;
            double sc = Math.max(NameMatcher.bestScore(who, it.title), it.title.toLowerCase().contains(who.toLowerCase()) ? 0.95 : 0);
            if (sc > bestScore) { bestScore = sc; best = it; }
        }
        return bestScore >= 0.72 ? best : null;
    }

    static boolean reply(Context c, Item it, String text) {
        if (it == null || it.reply == null || it.input == null) return false;
        try {
            Intent fill = new Intent();
            Bundle b = new Bundle();
            b.putCharSequence(it.input.getResultKey(), text);
            RemoteInput.addResultsToIntent(new RemoteInput[]{it.input}, fill, b);
            it.reply.actionIntent.send(c, 0, fill);
            return true;
        } catch (PendingIntent.CanceledException e) {
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    static Intent settingsIntent() {
        return new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }
}
