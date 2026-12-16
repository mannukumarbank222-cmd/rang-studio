package com.playrang.rangstudio;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Build;

/**
 * v6.3 smart alert: while Mitra Astra's process is alive (app open or "हमेशा सुनें" running), a cheap system network
 * callback warns once per connection when the phone joins an open (no-password) or captive-portal Wi-Fi.
 * No polling, no scanning, no location.
 */
final class WifiAlert {
    private WifiAlert() {}
    static final String CH = "security";
    private static boolean registered;
    private static String lastWarned = "";

    static boolean enabled(Context c) { return c.getSharedPreferences("mitra", Context.MODE_PRIVATE).getBoolean("wifi_alert", true); }

    static void setEnabled(Context c, boolean on) {
        c.getSharedPreferences("mitra", Context.MODE_PRIVATE).edit().putBoolean("wifi_alert", on).apply();
        if (on) register(c);
    }

    static synchronized void register(Context ctx) {
        if (registered) return;
        final Context c = ctx.getApplicationContext();
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkRequest req = new NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build();
            ConnectivityManager.NetworkCallback cb = new ConnectivityManager.NetworkCallback() {
                @Override public void onCapabilitiesChanged(Network n, NetworkCapabilities nc) { check(c, n); }
                @Override public void onLost(Network n) { if (String.valueOf(n).equals(lastWarned)) lastWarned = ""; }
            };
            cm.registerNetworkCallback(req, cb);
            registered = true;
        } catch (Throwable ignored) { }
    }

    private static void check(Context c, Network n) {
        if (!enabled(c)) return;
        String id = String.valueOf(n);
        if (id.equals(lastWarned)) return;
        SecurityScan.Wifi w = SecurityScan.wifi(c);
        if (!w.onWifi || !w.open) return;
        lastWarned = id;
        notifyOpen(c, w.security);
    }

    private static void notifyOpen(Context c, String what) {
        try {
            if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return;
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(new NotificationChannel(CH, "सुरक्षा अलर्ट", NotificationManager.IMPORTANCE_DEFAULT));
            PendingIntent pi = PendingIntent.getActivity(c, 7301, new Intent(c, SecurityActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CH) : new Notification.Builder(c);
            b.setSmallIcon(android.R.drawable.stat_sys_warning)
                    .setContentTitle("⚠️ असुरक्षित Wi-Fi")
                    .setContentText("यह Wi-Fi " + what + " है — बैंक/UPI न चलाएं।")
                    .setStyle(new Notification.BigTextStyle().bigText("यह Wi-Fi " + what + " है। इस पर बैंक, UPI या पासवर्ड वाले ऐप न चलाएं — मोबाइल डेटा इस्तेमाल करें।"))
                    .setContentIntent(pi).setAutoCancel(true);
            nm.notify(7301, b.build());
        } catch (Throwable ignored) { }
    }
}
