package com.playrang.rangstudio;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.speech.tts.TextToSpeech;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * v6.1: videos are made in a foreground service, so they keep going while the user is on a 📞 call with Mitra, in
 * another app, or the screen is off. One job at a time (the next ones wait in a queue); every stage reports to
 * {@link TaskProgress} and to a progress notification with a "रोकें" button.
 */
public class VideoService extends Service {
    static final String ACT_START = "com.playrang.rangstudio.video.START", ACT_CANCEL = "com.playrang.rangstudio.video.CANCEL";
    static final String X_TOPIC = "topic", X_KIND = "kind", X_VERTICAL = "vertical", X_MINUTES = "minutes", X_MUSIC = "music", X_AI = "ai",
            X_PHOTOS = "photos", X_TASK = "task",
            X_QUICK = "quick", X_OFFLINE = "offline"; // quick / offline: emulator smoke test only
    private static final String CH = "mitra_video", CH_DONE = "mitra_video_done";
    private static final int NOTE_ID = 4711, DONE_ID = 4712;

    static volatile VideoEngine.Result lastResult;
    static volatile String lastResultTask;
    private static volatile VideoEngine current;
    private static volatile String currentTask;
    private static final Set<String> CANCELLED = Collections.synchronizedSet(new HashSet<String>());

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService one = Executors.newSingleThreadExecutor();
    private final CountDownLatch ttsReady = new CountDownLatch(1);
    private TextToSpeech tts;
    private int pending;
    private long lastNote;
    private PowerManager.WakeLock wake;

    /** Queues a video job and returns its TaskProgress id. Call from a visible screen (Android forbids background FGS starts). */
    static String start(Context c, VideoEngine.Job j) {
        boolean queued = current != null || TaskProgress.anyActive();
        String kind = j.kind == VideoKind.SLIDESHOW ? "slideshow" : "video";
        String id = TaskProgress.start(kind, j.kind.topicFor(j.topic), System.currentTimeMillis(), queued);
        Intent i = new Intent(c, VideoService.class).setAction(ACT_START)
                .putExtra(X_TOPIC, j.topic).putExtra(X_KIND, j.kind.id).putExtra(X_VERTICAL, j.vertical).putExtra(X_MINUTES, j.minutes)
                .putExtra(X_MUSIC, j.music).putExtra(X_AI, j.ai).putStringArrayListExtra(X_PHOTOS, new ArrayList<>(j.photos)).putExtra(X_TASK, id)
                .putExtra(X_QUICK, j.quick).putExtra(X_OFFLINE, j.offline);
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
        } catch (Exception e) {
            TaskProgress.finish(id, TaskProgress.FAILED, "बैकग्राउंड में शुरू नहीं हो पाया — मित्र अस्त्र खोलकर फिर कहिए।", System.currentTimeMillis());
        }
        return id;
    }

    /** Stops the running video (taskId null) or a queued one. */
    static void cancel(Context c, String taskId) {
        if (taskId != null) CANCELLED.add(taskId);
        VideoEngine e = current;
        if (e != null && (taskId == null || taskId.equals(currentTask))) e.cancel();
    }

    static boolean busy() { return current != null; }
    static String currentTask() { return currentTask; }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override
    public void onCreate() {
        super.onCreate();
        channels();
        TextToSpeech.OnInitListener l = st -> {
            if (st == TextToSpeech.SUCCESS) {
                try { tts.setLanguage(new Locale("hi", "IN")); tts.setSpeechRate(0.95f); } catch (Exception ignored) { }
            }
            ttsReady.countDown();
        };
        tts = Voice.hasGoogle(this) ? new TextToSpeech(this, l, Voice.GOOGLE_TTS) : new TextToSpeech(this, l);
    }

    @Override
    public int onStartCommand(Intent i, int flags, int startId) {
        String act = i == null ? null : i.getAction();
        if (ACT_CANCEL.equals(act)) {
            cancel(this, i.getStringExtra(X_TASK));
            if (pending == 0) stopSelf();
            return START_NOT_STICKY;
        }
        foreground(note("🎬 वीडियो बनाने की तैयारी…", "", 0, true));
        if (i == null || !ACT_START.equals(act)) { if (pending == 0) { stopForegroundCompat(); stopSelf(); } return START_NOT_STICKY; }
        final VideoEngine.Job j = new VideoEngine.Job();
        j.topic = i.getStringExtra(X_TOPIC) == null ? "" : i.getStringExtra(X_TOPIC);
        j.kind = VideoKind.byId(i.getStringExtra(X_KIND));
        j.vertical = i.getBooleanExtra(X_VERTICAL, true);
        j.minutes = i.getIntExtra(X_MINUTES, 0);
        j.music = i.getBooleanExtra(X_MUSIC, true);
        j.ai = i.getBooleanExtra(X_AI, true);
        ArrayList<String> ph = i.getStringArrayListExtra(X_PHOTOS);
        if (ph != null) j.photos = ph;
        j.taskId = i.getStringExtra(X_TASK);
        j.quick = i.getBooleanExtra(X_QUICK, false);
        j.offline = i.getBooleanExtra(X_OFFLINE, false);
        pending++;
        one.execute(() -> run(j));
        return START_NOT_STICKY;
    }

    private void run(VideoEngine.Job j) {
        final String id = j.taskId;
        try {
            if (id != null && CANCELLED.remove(id)) { TaskProgress.finish(id, TaskProgress.CANCELLED, "", System.currentTimeMillis()); return; }
            try { ttsReady.await(20, TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
            TaskProgress.begin(id, System.currentTimeMillis());
            acquireWake();
            SharedPreferences prefs = getSharedPreferences("mitra", MODE_PRIVATE);
            final String title0 = j.kind.topicFor(j.topic);
            VideoEngine e = new VideoEngine(this, tts, prefs.getString("gemini_key", ""), prefs.getString("gemini_model", "gemini-flash-latest"),
                    (pct, msg) -> {
                        long now = System.currentTimeMillis();
                        if (now - lastNote < 900 && pct < 100) return;
                        lastNote = now;
                        TaskProgress.Task t = TaskProgress.get(id);
                        String ttl = t == null || t.title.isEmpty() ? title0 : t.title;
                        main.post(() -> notifyProgress("🎬 " + (ttl.isEmpty() ? "वीडियो" : ttl) + " — " + Math.max(0, pct) + "%", msg, pct));
                    });
            current = e;
            currentTask = id;
            VideoEngine.Result r = e.make(j);
            lastResult = r;
            lastResultTask = id;
            TaskProgress.finish(id, TaskProgress.DONE, "गैलरी › Movies › Mitra में सेव है।", System.currentTimeMillis());
            TaskProgress.title(id, r.title);
            notifyDone("✅ वीडियो तैयार: " + r.title, "देखने या शेयर करने के लिए दबाइए", true);
        } catch (InterruptedException ie) {
            TaskProgress.finish(id, TaskProgress.CANCELLED, "", System.currentTimeMillis());
        } catch (Throwable ex) {
            VideoEngine e = current;
            boolean stopped = e != null && e.cancelled.get();
            String m = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
            TaskProgress.finish(id, stopped ? TaskProgress.CANCELLED : TaskProgress.FAILED, stopped ? "" : m, System.currentTimeMillis());
            if (!stopped) notifyDone("⚠️ वीडियो नहीं बन पाया", m, false);
        } finally {
            current = null;
            currentTask = null;
            releaseWake();
            main.post(() -> {
                pending = Math.max(0, pending - 1);
                if (pending == 0) { stopForegroundCompat(); stopSelf(); }
            });
        }
    }

    // ------------------------------------------------------------------ notifications
    private void channels() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel a = new NotificationChannel(CH, "वीडियो बन रहा है", NotificationManager.IMPORTANCE_LOW);
        a.setShowBadge(false);
        nm.createNotificationChannel(a);
        nm.createNotificationChannel(new NotificationChannel(CH_DONE, "वीडियो तैयार", NotificationManager.IMPORTANCE_DEFAULT));
    }

    private PendingIntent openMaker(boolean showResult) {
        int fl = Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT : PendingIntent.FLAG_UPDATE_CURRENT;
        Intent o = new Intent(this, VideoMakerActivity.class).putExtra(VideoMakerActivity.EXTRA_SHOW, showResult)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(this, showResult ? 2 : 1, o, fl);
    }

    @SuppressWarnings("deprecation")
    private Notification note(String title, String text, int pct, boolean ongoing) {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, ongoing ? CH : CH_DONE) : new Notification.Builder(this);
        b.setSmallIcon(R.mipmap.ic_launcher).setContentTitle(title).setContentText(text == null ? "" : text.replace('\n', ' '))
                .setContentIntent(openMaker(!ongoing)).setOnlyAlertOnce(true).setOngoing(ongoing).setAutoCancel(!ongoing);
        if (ongoing) {
            b.setProgress(100, Math.max(0, Math.min(100, pct)), pct <= 0);
            int fl = Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT : PendingIntent.FLAG_UPDATE_CURRENT;
            PendingIntent stop = PendingIntent.getService(this, 3, new Intent(this, VideoService.class).setAction(ACT_CANCEL), fl);
            b.addAction(new Notification.Action.Builder(null, "■ रोकें", stop).build());
        }
        return b.build();
    }

    private void foreground(Notification n) {
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            else startForeground(NOTE_ID, n);
        } catch (Exception ignored) { }
    }

    @SuppressWarnings("deprecation")
    private void stopForegroundCompat() {
        try { if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE); else stopForeground(true); } catch (Exception ignored) { }
    }

    private void notifyProgress(String title, String text, int pct) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        try { if (nm != null && pending > 0) nm.notify(NOTE_ID, note(title, text, pct, true)); } catch (Exception ignored) { }
    }

    private void notifyDone(String title, String text, boolean ok) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        try { if (nm != null) nm.notify(DONE_ID, note(title, text, 100, false)); } catch (Exception ignored) { }
    }

    private void acquireWake() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm == null) return;
            wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "mitra:video");
            wake.acquire(60 * 60 * 1000L);
        } catch (Exception ignored) { }
    }

    private void releaseWake() {
        try { if (wake != null && wake.isHeld()) wake.release(); } catch (Exception ignored) { }
        wake = null;
    }

    @Override
    public void onDestroy() {
        VideoEngine e = current;
        if (e != null) e.cancel();
        one.shutdownNow();
        releaseWake();
        try { tts.stop(); tts.shutdown(); } catch (Exception ignored) { }
        super.onDestroy();
    }
}
