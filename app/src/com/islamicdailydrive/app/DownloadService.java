package com.islamicdailydrive.app;
import android.app.*;
import android.content.*;
import android.os.*;

/** Foreground service running the offline-pack download (light ~100 MB
 *  or full ~1.9 GB, chosen via the "mode" intent extra) with a progress
 *  notification, so the download survives leaving the app. */
public class DownloadService extends Service {
    public static OfflinePack.Progress listener;
    public static volatile boolean running = false;
    private OfflinePack pack;
    private NotificationManager nm;

    public IBinder onBind(Intent i) { return null; }
    public int onStartCommand(Intent intent, int flags, int startId) {
        // v2.1 audit: startForeground() must happen on EVERY start,
        // including when already running, or Android crashes the app
        // with ForegroundServiceDidNotStartInTimeException.
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationManager m =
                        (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
                m.createNotificationChannel(new NotificationChannel(
                        "offline-download", "Offline download",
                        NotificationManager.IMPORTANCE_LOW));
            }
            startForeground(77, notification("Starting offline download\u2026", 0, 0));
        } catch (Throwable ignored) {}
        if (running) return START_STICKY;
        running = true;
        pack = new OfflinePack(this);
        nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel("offline-download",
                    "Offline download", NotificationManager.IMPORTANCE_LOW);
            nm.createNotificationChannel(ch);
        }
        final int mode = intent != null
                ? intent.getIntExtra("mode", OfflinePack.MODE_LIGHT)
                : OfflinePack.MODE_LIGHT;
        new Thread(new Runnable() { public void run() {
            pack.download(mode, new OfflinePack.Progress() {
                public void onProgress(int done, int total, long bytes, String cur) {
                    int pct = total == 0 ? 0 : (int) (100L * done / total);
                    nm.notify(77, notification("Downloading for offline use: "
                            + cur + " (" + done + "/" + total + " files, "
                            + (bytes / (1024 * 1024)) + " MB)", pct, 100));
                    OfflinePack.Progress l = listener;
                    if (l != null) l.onProgress(done, total, bytes, cur);
                }
                public void onFinished(boolean complete, String message) {
                    running = false;
                    nm.notify(78, notification(message, 0, 0));
                    OfflinePack.Progress l = listener;
                    if (l != null) l.onFinished(complete, message);
                    stopForeground(true);
                    stopSelf();
                }
            });
        } }).start();
        return START_STICKY;
    }
    public void onDestroy() {
        if (pack != null) pack.cancel = true;
        running = false;
        super.onDestroy();
    }
    private Notification notification(String text, int progress, int max) {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, "offline-download")
                : new Notification.Builder(this);
        b.setContentTitle("Islamic Daily Drive — Offline")
         .setContentText(text)
         .setSmallIcon(android.R.drawable.stat_sys_download)
         .setContentIntent(pi)
         .setOngoing(max > 0);
        if (max > 0) b.setProgress(max, progress, false);
        return b.build();
    }
}
