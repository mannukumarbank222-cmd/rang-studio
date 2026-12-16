package com.playrang.rangstudio;

import android.app.AppOpsManager;
import android.app.KeyguardManager;
import android.app.admin.DevicePolicyManager;
import android.app.usage.NetworkStats;
import android.app.usage.NetworkStatsManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Process;
import android.provider.Settings;
import android.text.TextUtils;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * v6.3 सुरक्षा जांच — read-only checks with public Android APIs, no root, nothing changed on the phone.
 * Every check runs only when the user opens the सुरक्षा screen or asks for it (no 24-hour background scanning).
 */
final class SecurityScan {
    private SecurityScan() {}

    // ------------------------------------------------------------------ 1. app permission / spyware scan
    static final class AppRisk {
        String pkg, label, installer;
        final List<String> perms = new ArrayList<>();
        final List<String> flags = new ArrayList<>();
        boolean hidden, sideloaded, accessibility, admin, notifListener, isSystem;
        int score;
    }

    private static final String[][] SENSITIVE = {
            {"android.permission.CAMERA", "📷 कैमरा"},
            {"android.permission.RECORD_AUDIO", "🎤 माइक"},
            {"android.permission.ACCESS_FINE_LOCATION", "📍 लोकेशन"},
            {"android.permission.ACCESS_COARSE_LOCATION", "📍 लोकेशन"},
            {"android.permission.ACCESS_BACKGROUND_LOCATION", "📍 हमेशा लोकेशन"},
            {"android.permission.READ_SMS", "✉️ SMS पढ़ना"},
            {"android.permission.RECEIVE_SMS", "✉️ SMS पढ़ना"},
            {"android.permission.SEND_SMS", "✉️ SMS भेजना"},
            {"android.permission.READ_CALL_LOG", "📞 कॉल लॉग"},
            {"android.permission.READ_CONTACTS", "👥 कॉन्टैक्ट"},
            {"android.permission.READ_PHONE_STATE", "📱 फ़ोन जानकारी"},
            {"android.permission.READ_EXTERNAL_STORAGE", "🗂️ फ़ाइलें"},
            {"android.permission.READ_MEDIA_IMAGES", "🖼️ फ़ोटो"},
            {"android.permission.BODY_SENSORS", "❤️ सेंसर"},
    };
    static final Set<String> TRUSTED_INSTALLERS = new HashSet<>(java.util.Arrays.asList(
            "com.android.vending", "com.google.android.feedback", "com.indus.appstore", "com.phonepe.appstore", "com.sec.android.app.samsungapps",
            "com.xiaomi.market", "com.xiaomi.mipicks", "com.heytap.market", "com.oppo.market", "com.bbk.appstore", "com.vivo.appstore",
            "com.huawei.appmarket", "com.amazon.venezia", "com.oneplus.market", "com.transsion.phoenix", "com.miui.packageinstaller.market"));

    static Set<String> enabledAccessibilityPkgs(Context c) {
        Set<String> out = new HashSet<>();
        try {
            String s = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (s != null) for (String part : s.split(":")) { ComponentName cn = ComponentName.unflattenFromString(part); if (cn != null) out.add(cn.getPackageName()); }
        } catch (Exception ignored) { }
        return out;
    }

    static Set<String> notificationListenerPkgs(Context c) {
        Set<String> out = new HashSet<>();
        try {
            String s = Settings.Secure.getString(c.getContentResolver(), "enabled_notification_listeners");
            if (s != null) for (String part : s.split(":")) { ComponentName cn = ComponentName.unflattenFromString(part); if (cn != null) out.add(cn.getPackageName()); }
        } catch (Exception ignored) { }
        return out;
    }

    static Set<String> adminPkgs(Context c) {
        Set<String> out = new HashSet<>();
        try {
            DevicePolicyManager dpm = (DevicePolicyManager) c.getSystemService(Context.DEVICE_POLICY_SERVICE);
            List<ComponentName> a = dpm == null ? null : dpm.getActiveAdmins();
            if (a != null) for (ComponentName cn : a) out.add(cn.getPackageName());
        } catch (Exception ignored) { }
        return out;
    }

    @SuppressWarnings("deprecation")
    static List<AppRisk> scanApps(Context c, boolean includeSystem) {
        PackageManager pm = c.getPackageManager();
        Set<String> launchable = new HashSet<>();
        try {
            Intent li = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            for (ResolveInfo ri : pm.queryIntentActivities(li, 0)) launchable.add(ri.activityInfo.packageName);
        } catch (Exception ignored) { }
        Set<String> acc = enabledAccessibilityPkgs(c), nl = notificationListenerPkgs(c), adm = adminPkgs(c);
        List<PackageInfo> pkgs;
        try { pkgs = pm.getInstalledPackages(PackageManager.GET_PERMISSIONS); } catch (Exception e) { pkgs = new ArrayList<>(); }
        List<AppRisk> out = new ArrayList<>();
        for (PackageInfo p : pkgs) {
            if (p.packageName.equals(c.getPackageName()) || p.applicationInfo == null) continue;
            ApplicationInfo ai = p.applicationInfo;
            boolean system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0 && (ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0;
            if (system && !includeSystem && !acc.contains(p.packageName) && !adm.contains(p.packageName)) continue;
            AppRisk r = new AppRisk();
            r.pkg = p.packageName;
            r.isSystem = system;
            try { r.label = String.valueOf(pm.getApplicationLabel(ai)); } catch (Exception e) { r.label = p.packageName; }
            Set<String> seen = new HashSet<>();
            if (p.requestedPermissions != null) {
                for (int i = 0; i < p.requestedPermissions.length; i++) {
                    boolean granted = p.requestedPermissionsFlags != null && i < p.requestedPermissionsFlags.length
                            && (p.requestedPermissionsFlags[i] & PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0;
                    if (!granted) continue;
                    for (String[] s : SENSITIVE) if (s[0].equals(p.requestedPermissions[i]) && seen.add(s[1])) r.perms.add(s[1]);
                }
            }
            try {
                String inst = Build.VERSION.SDK_INT >= 30 ? pm.getInstallSourceInfo(p.packageName).getInstallingPackageName() : pm.getInstallerPackageName(p.packageName);
                r.installer = inst == null ? "" : inst;
            } catch (Exception e) { r.installer = ""; }
            r.sideloaded = !system && !TRUSTED_INSTALLERS.contains(r.installer);
            r.hidden = !launchable.contains(p.packageName) && !system;
            r.accessibility = acc.contains(p.packageName);
            r.admin = adm.contains(p.packageName);
            r.notifListener = nl.contains(p.packageName);

            int s = r.perms.size() * 6;
            if (r.perms.contains("✉️ SMS पढ़ना")) s += 10;
            if (r.perms.contains("📍 हमेशा लोकेशन")) s += 10;
            if (r.accessibility) { s += 25; r.flags.add("पूरी स्क्रीन पढ़/चला सकता है (Accessibility)"); }
            if (r.admin) { s += 20; r.flags.add("डिवाइस एडमिन है"); }
            if (r.notifListener) { s += 10; r.flags.add("सारी नोटिफ़िकेशन पढ़ता है"); }
            if (r.hidden && !r.perms.isEmpty()) { s += 30; r.flags.add("आइकॉन छिपा है"); }
            if (r.sideloaded) { s += 10; r.flags.add("ऐप स्टोर के बाहर से इंस्टॉल"); }
            if (r.hidden && r.sideloaded && (r.accessibility || r.admin || r.perms.contains("✉️ SMS पढ़ना") || r.perms.contains("🎤 माइक")))
                s += 30;
            r.score = s;
            if (r.perms.isEmpty() && r.flags.isEmpty()) continue;
            out.add(r);
        }
        Collections.sort(out, (a, b) -> b.score != a.score ? b.score - a.score : a.label.compareToIgnoreCase(b.label));
        return out;
    }

    static String riskWord(AppRisk r) {
        return r.score >= 60 ? "🔴 संदिग्ध" : r.score >= 30 ? "🟠 ध्यान दें" : "🟢 सामान्य";
    }

    // ------------------------------------------------------------------ 5. one-tap privacy health check
    static final class Check {
        final String title; final boolean ok; final String fix; final String action;
        Check(String title, boolean ok, String fix, String action) { this.title = title; this.ok = ok; this.fix = fix; this.action = action; }
    }

    @SuppressWarnings("deprecation")
    static List<Check> health(Context c) {
        List<Check> out = new ArrayList<>();
        boolean lock = false;
        try { KeyguardManager km = (KeyguardManager) c.getSystemService(Context.KEYGUARD_SERVICE); lock = km != null && km.isDeviceSecure(); } catch (Exception ignored) { }
        out.add(new Check("स्क्रीन लॉक (पिन/पैटर्न/फ़िंगरप्रिंट)", lock, "स्क्रीन लॉक लगाएं — फ़ोन खोने पर यही सबसे बड़ी सुरक्षा है।", Settings.ACTION_SECURITY_SETTINGS));

        int adb = 0, dev = 0;
        try { adb = Settings.Global.getInt(c.getContentResolver(), Settings.Global.ADB_ENABLED, 0); } catch (Exception ignored) { }
        try { dev = Settings.Global.getInt(c.getContentResolver(), Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0); } catch (Exception ignored) { }
        out.add(new Check("USB डीबगिंग बंद", adb == 0, "डेवलपर विकल्प में USB डीबगिंग बंद करें।", Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
        out.add(new Check("डेवलपर विकल्प बंद", dev == 0, "ज़रूरत न हो तो डेवलपर विकल्प बंद रखें।", Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));

        // unknown sources: Android 8+ is per app — list user apps that hold "install other apps"
        List<String> installers = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                AppOpsManager ops = (AppOpsManager) c.getSystemService(Context.APP_OPS_SERVICE);
                PackageManager pm = c.getPackageManager();
                for (PackageInfo p : pm.getInstalledPackages(PackageManager.GET_PERMISSIONS)) {
                    if (p.requestedPermissions == null || p.applicationInfo == null) continue;
                    if ((p.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0) continue;
                    boolean asks = false;
                    for (String s : p.requestedPermissions) if ("android.permission.REQUEST_INSTALL_PACKAGES".equals(s)) { asks = true; break; }
                    if (!asks) continue;
                    int mode = AppOpsManager.MODE_DEFAULT;
                    try {
                        mode = Build.VERSION.SDK_INT >= 29 ? ops.unsafeCheckOpNoThrow("android:request_install_packages", p.applicationInfo.uid, p.packageName)
                                : ops.checkOpNoThrow("android:request_install_packages", p.applicationInfo.uid, p.packageName);
                    } catch (Throwable ignored) { }
                    if (mode == AppOpsManager.MODE_ALLOWED) installers.add(String.valueOf(pm.getApplicationLabel(p.applicationInfo)));
                }
            } catch (Throwable ignored) { }
            out.add(new Check(installers.isEmpty() ? "अनजान सोर्स से ऐप इंस्टॉल बंद" : "अनजान सोर्स से इंस्टॉल की छूट: " + TextUtils.join(", ", installers),
                    installers.isEmpty(), "जिन ऐप्स को ज़रूरत नहीं, उनसे \"अनजान ऐप इंस्टॉल\" की अनुमति हटाएं।", "android.settings.MANAGE_UNKNOWN_APP_SOURCES"));
        } else {
            int un = 0;
            try { un = Settings.Secure.getInt(c.getContentResolver(), Settings.Secure.INSTALL_NON_MARKET_APPS, 0); } catch (Exception ignored) { }
            out.add(new Check("अनजान सोर्स से ऐप इंस्टॉल बंद", un == 0, "सुरक्षा सेटिंग में \"अज्ञात स्रोत\" बंद करें।", Settings.ACTION_SECURITY_SETTINGS));
        }

        Set<String> acc = enabledAccessibilityPkgs(c);
        acc.remove(c.getPackageName());
        out.add(new Check(acc.isEmpty() ? "कोई Accessibility ऐप चालू नहीं" : "Accessibility चालू: " + labels(c, acc),
                acc.isEmpty(), "Accessibility पूरी स्क्रीन पढ़ सकता है — जिन्हें आप नहीं पहचानते, उन्हें बंद करें।", Settings.ACTION_ACCESSIBILITY_SETTINGS));

        Set<String> adm = adminPkgs(c);
        adm.remove("com.google.android.gms");
        out.add(new Check(adm.isEmpty() ? "कोई अनजान डिवाइस एडमिन नहीं" : "डिवाइस एडमिन: " + labels(c, adm),
                adm.isEmpty(), "अनजान डिवाइस एडमिन ऐप हटाएं (सुरक्षा › डिवाइस एडमिन ऐप)।", Settings.ACTION_SECURITY_SETTINGS));

        String patch = Build.VERSION.SDK_INT >= 23 ? Build.VERSION.SECURITY_PATCH : "";
        boolean fresh = true;
        try {
            long t = new SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(patch).getTime();
            fresh = System.currentTimeMillis() - t < 180L * 24 * 3600 * 1000;
        } catch (Exception ignored) { }
        out.add(new Check("सिक्योरिटी अपडेट: " + (patch.isEmpty() ? "पता नहीं" : patch), fresh, "सिस्टम अपडेट चेक करें — 6 महीने से पुराना सिक्योरिटी पैच है।", Settings.ACTION_DEVICE_INFO_SETTINGS));

        Wifi w = wifi(c);
        if (w.onWifi) out.add(new Check(w.open ? "Wi-Fi खुला (बिना पासवर्ड) है" : "Wi-Fi सुरक्षित", !w.open, "खुले Wi-Fi पर बैंक/UPI न चलाएं, मोबाइल डेटा इस्तेमाल करें।", Settings.ACTION_WIFI_SETTINGS));
        return out;
    }

    static int score(List<Check> cs) {
        if (cs.isEmpty()) return 0;
        int ok = 0; for (Check c : cs) if (c.ok) ok++;
        return Math.round(100f * ok / cs.size());
    }

    private static String labels(Context c, Set<String> pkgs) {
        List<String> l = new ArrayList<>();
        PackageManager pm = c.getPackageManager();
        for (String p : pkgs) { try { l.add(String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(p, 0)))); } catch (Exception e) { l.add(p); } }
        return TextUtils.join(", ", l);
    }

    // ------------------------------------------------------------------ 3. Wi-Fi & network
    static final class Wifi {
        boolean onWifi, open, known, vpn, privateDns, captive;
        String security = "";
    }

    @SuppressWarnings("deprecation")
    static Wifi wifi(Context c) {
        Wifi w = new Wifi();
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            Network n = cm.getActiveNetwork();
            NetworkCapabilities nc = n == null ? null : cm.getNetworkCapabilities(n);
            if (nc == null) return w;
            w.onWifi = nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
            w.vpn = nc.hasTransport(NetworkCapabilities.TRANSPORT_VPN);
            w.captive = nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL);
            if (Build.VERSION.SDK_INT >= 28) {
                LinkProperties lp = cm.getLinkProperties(n);
                w.privateDns = lp != null && lp.isPrivateDnsActive();
            }
            if (!w.onWifi) return w;
            if (Build.VERSION.SDK_INT >= 31) {
                Object ti = nc.getTransportInfo();
                if (ti instanceof WifiInfo) {
                    int st = ((WifiInfo) ti).getCurrentSecurityType();
                    if (st != WifiInfo.SECURITY_TYPE_UNKNOWN) {
                        w.known = true;
                        w.open = st == WifiInfo.SECURITY_TYPE_OPEN || st == WifiInfo.SECURITY_TYPE_WEP;
                        w.security = st == WifiInfo.SECURITY_TYPE_OPEN ? "खुला (कोई पासवर्ड नहीं)" : st == WifiInfo.SECURITY_TYPE_WEP ? "WEP (पुराना, कमज़ोर)"
                                : st == WifiInfo.SECURITY_TYPE_OWE ? "Enhanced Open" : st == WifiInfo.SECURITY_TYPE_SAE ? "WPA3" : "WPA2/WPA3";
                    }
                }
            }
            if (!w.known && w.captive) { w.known = true; w.open = true; w.security = "पब्लिक Wi-Fi (लॉगिन पेज वाला)"; }
        } catch (Throwable ignored) { }
        return w;
    }

    // ------------------------------------------------------------------ 3b. background data per app (needs "Usage access")
    static boolean hasUsageAccess(Context c) {
        try {
            AppOpsManager ops = (AppOpsManager) c.getSystemService(Context.APP_OPS_SERVICE);
            int mode = Build.VERSION.SDK_INT >= 29
                    ? ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.getPackageName())
                    : ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.getPackageName());
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Throwable e) { return false; }
    }

    static final class DataUse { String label; long bgSent, total; }

    /** Last 24 hours: which apps sent the most data while in the background (Wi-Fi + mobile). */
    static List<DataUse> backgroundData(Context c) {
        List<DataUse> out = new ArrayList<>();
        if (Build.VERSION.SDK_INT < 24 || !hasUsageAccess(c)) return out;
        Map<Integer, DataUse> by = new HashMap<>();
        long end = System.currentTimeMillis(), start = end - 24L * 3600 * 1000;
        try {
            NetworkStatsManager nsm = (NetworkStatsManager) c.getSystemService(Context.NETWORK_STATS_SERVICE);
            for (int type : new int[]{ConnectivityManager.TYPE_WIFI, ConnectivityManager.TYPE_MOBILE}) {
                NetworkStats ns;
                try { ns = nsm.querySummary(type, null, start, end); } catch (Throwable e) { continue; }
                NetworkStats.Bucket b = new NetworkStats.Bucket();
                while (ns.hasNextBucket()) {
                    ns.getNextBucket(b);
                    int uid = b.getUid();
                    if (uid < 10000) continue; // system
                    DataUse d = by.get(uid);
                    if (d == null) { d = new DataUse(); by.put(uid, d); }
                    d.total += b.getTxBytes() + b.getRxBytes();
                    if (b.getState() == NetworkStats.Bucket.STATE_DEFAULT) d.bgSent += b.getTxBytes();
                }
                ns.close();
            }
        } catch (Throwable ignored) { }
        PackageManager pm = c.getPackageManager();
        for (Map.Entry<Integer, DataUse> e : by.entrySet()) {
            String[] names = pm.getPackagesForUid(e.getKey());
            if (names == null || names.length == 0) continue;
            try { e.getValue().label = String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(names[0], 0))); }
            catch (Exception x) { e.getValue().label = names[0]; }
            if (e.getValue().bgSent > 0) out.add(e.getValue());
        }
        Collections.sort(out, (a, b) -> Long.compare(b.bgSent, a.bgSent));
        return out.size() > 8 ? new ArrayList<>(out.subList(0, 8)) : out;
    }

    static String size(long bytes) {
        if (bytes >= 1024L * 1024 * 1024) return String.format(Locale.US, "%.1f GB", bytes / 1073741824.0);
        if (bytes >= 1024L * 1024) return String.format(Locale.US, "%.1f MB", bytes / 1048576.0);
        return Math.max(1, bytes / 1024) + " KB";
    }

    /** Short spoken/chat summary for "फोन की सुरक्षा जांचो". */
    static String summary(Context c) {
        List<Check> h = health(c);
        StringBuilder sb = new StringBuilder("🛡️ फ़ोन की सुरक्षा: " + score(h) + "/100");
        int bad = 0;
        for (Check k : h) if (!k.ok) { sb.append("\n⚠️ ").append(k.title); bad++; }
        if (bad == 0) sb.append("\nसब ठीक है 👍");
        List<AppRisk> apps = scanApps(c, false);
        int sus = 0; for (AppRisk a : apps) if (a.score >= 60) sus++;
        sb.append(sus == 0 ? "\nकोई संदिग्ध ऐप नहीं मिला।" : "\n🔴 " + sus + " ऐप संदिग्ध लगे — सुरक्षा स्क्रीन में देखें।");
        return sb.toString();
    }
}
