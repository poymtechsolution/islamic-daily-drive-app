package com.islamicdailydrive.app;
import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.media.*;
import android.net.Uri;
import android.os.*;
import java.io.File;

/**
 * v2.0 MINIMAL known-good foreground audio service.
 *
 * v1.7-v1.9 crashed with "Islamic Daily Drive keeps stopping" the
 * moment the app was minimized / Recents opened while Al-Fatihah was
 * playing (Basheer's screen recording, 27 Dec). The old service had
 * grown many moving parts that all run around minimize time:
 * MediaSession + MediaStyle notification, audio-focus listener,
 * wake/wifi locks, persisted-state position saver every 5s, sticky
 * restart, stream retry with headers, idle timers. Any one of them
 * throwing on the Itel/HiOS build kills the whole process.
 *
 * This version keeps ONLY what background playback needs:
 *  - one MediaPlayer, one plain notification, Play/Pause/Stop actions
 *  - startForeground() FIRST on every start command (including
 *    Pause/Stop from the notification, which arrive via
 *    getForegroundService PendingIntents and legally require it —
 *    missing it throws ForegroundServiceDidNotStartInTimeException)
 *  - no MediaSession, no audio focus, no locks beyond MediaPlayer
 *    wake mode, no persistence, no sticky restart, no timers except
 *    one idle stop after a track ends (adhkar next-track window)
 *  - every entry point wrapped; breadcrumbs + crashes to crash-log.txt
 * Target SDK lowered to 33 in build.sh to avoid Android 14 FGS
 * enforcement differences on this device while diagnosing.
 */
public class AudioService extends Service {
    public interface Listener { void onEvent(String type, int gen, double durationSec); }
    public static volatile Listener listener;
    public static volatile boolean active = false;

    public static final String ACTION_PLAY = "com.islamicdailydrive.app.PLAY";
    public static final String ACTION_PAUSE = "com.islamicdailydrive.app.PAUSE";
    public static final String ACTION_RESUME = "com.islamicdailydrive.app.RESUME";
    public static final String ACTION_STOP = "com.islamicdailydrive.app.STOP";
    public static final String ACTION_SEEK = "com.islamicdailydrive.app.SEEK";

    private static final int NOTIF_ID = 88;
    private MediaPlayer player;
    private String currentUrl;
    private String currentTitle = "Islamic Daily Drive";
    private int currentGen = 0;
    private boolean prepared = false;
    private boolean wantPlaying = false;
    private int pendingSeekMs = -1;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable idleStop = new Runnable() {
        public void run() { if (!wantPlaying) stopPlayback(); }
    };

    public IBinder onBind(Intent i) { return null; }

    public void onCreate() {
        super.onCreate();
        CrashLog.install(this);
        CrashLog.breadcrumb(this, "AudioService.onCreate sdk=" + Build.VERSION.SDK_INT);
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationManager nm =
                        (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
                NotificationChannel ch = new NotificationChannel("audio-playback",
                        "Qur'an and adhkar audio", NotificationManager.IMPORTANCE_LOW);
                ch.setShowBadge(false);
                nm.createNotificationChannel(ch);
            }
        } catch (Throwable t) {
            CrashLog.breadcrumb(this, "channel failed: " + t);
        }
    }

    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        try {
            // Foreground FIRST, for EVERY action. Notification actions
            // arrive via getForegroundService(); Android requires
            // startForeground() promptly or it crashes the process
            // (ForegroundServiceDidNotStartInTimeException).
            active = true;
            startForegroundCompat(notification(!ACTION_PAUSE.equals(action)));
            CrashLog.breadcrumb(this, "onStartCommand action=" + action
                    + " foreground=ok");
            if (action == null) {
                stopPlayback();
            } else if (ACTION_PLAY.equals(action)) {
                String title = intent.getStringExtra("title");
                if (title != null && !title.isEmpty()) currentTitle = title;
                play(intent.getStringExtra("url"), intent.getIntExtra("gen", 0),
                        intent.getBooleanExtra("restart", false),
                        intent.getIntExtra("seekMs", -1));
            } else if (ACTION_PAUSE.equals(action)) {
                pause();
            } else if (ACTION_RESUME.equals(action)) {
                resume();
            } else if (ACTION_SEEK.equals(action)) {
                seek(intent.getIntExtra("seekMs", 0));
            } else if (ACTION_STOP.equals(action)) {
                stopPlayback();
            }
        } catch (Throwable t) {
            CrashLog.breadcrumb(this, "onStartCommand error: " + t);
            try { stopForeground(true); } catch (Throwable ignored) {}
            try { stopSelf(); } catch (Throwable ignored) {}
            active = false;
        }
        return START_NOT_STICKY;
    }

    public void onTaskRemoved(Intent rootIntent) {
        CrashLog.breadcrumb(this, "onTaskRemoved (keep playing)");
        super.onTaskRemoved(rootIntent);
    }

    private void play(String url, int gen, boolean restart, int seekMs) {
        if (url == null || url.isEmpty()) { emit("error", gen); return; }
        handler.removeCallbacks(idleStop);
        currentGen = gen;
        wantPlaying = true;
        if (!restart && url.equals(currentUrl) && player != null && prepared) {
            if (seekMs >= 0) seek(seekMs);
            resume();
            return;
        }
        currentUrl = url;
        pendingSeekMs = seekMs;
        prepared = false;
        releasePlayer();
        final MediaPlayer mp = new MediaPlayer();
        player = mp;
        try {
            mp.setWakeMode(getApplicationContext(), PowerManager.PARTIAL_WAKE_LOCK);
        } catch (Throwable ignored) {}
        try {
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build());
        } catch (Throwable ignored) {}
        mp.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
            public void onPrepared(MediaPlayer p) {
                prepared = true;
                CrashLog.breadcrumb(AudioService.this, "prepared gen=" + gen);
                if (pendingSeekMs > 0) {
                    try { p.seekTo(pendingSeekMs); } catch (Throwable ignored) {}
                }
                pendingSeekMs = -1;
                if (wantPlaying) {
                    try { p.start(); } catch (Throwable ignored) {}
                    startForegroundCompat(notification(true));
                    emit("playing", gen);
                } else {
                    startForegroundCompat(notification(false));
                }
            }
        });
        mp.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
            public void onCompletion(MediaPlayer p) {
                wantPlaying = false;
                CrashLog.breadcrumb(AudioService.this, "ended gen=" + gen);
                startForegroundCompat(notification(false));
                emit("ended", gen);
                // Stay foreground so the page JS can start the next
                // adhkar/ruqyah track while minimized; stop if idle.
                handler.removeCallbacks(idleStop);
                handler.postDelayed(idleStop, 10 * 60 * 1000L);
            }
        });
        mp.setOnErrorListener(new MediaPlayer.OnErrorListener() {
            public boolean onError(MediaPlayer p, int what, int extra) {
                prepared = false;
                wantPlaying = false;
                CrashLog.breadcrumb(AudioService.this,
                        "player error what=" + what + " extra=" + extra);
                startForegroundCompat(notification(false));
                emit("error", gen);
                handler.removeCallbacks(idleStop);
                handler.postDelayed(idleStop, 60 * 1000L);
                return true;
            }
        });
        try {
            File local = null;
            try { local = new OfflinePack(this).resolveAudioFile(url); }
            catch (Throwable ignored) {}
            if (local != null) mp.setDataSource(local.getAbsolutePath());
            else mp.setDataSource(this, Uri.parse(url));
            mp.prepareAsync();
        } catch (Throwable t) {
            CrashLog.breadcrumb(this, "setDataSource failed: " + t);
            wantPlaying = false;
            emit("error", gen);
        }
    }

    private void pause() {
        wantPlaying = false;
        if (player != null && prepared) {
            try { if (player.isPlaying()) player.pause(); } catch (Throwable ignored) {}
        }
        startForegroundCompat(notification(false));
        emit("pause", currentGen);
        handler.removeCallbacks(idleStop);
        handler.postDelayed(idleStop, 10 * 60 * 1000L);
    }

    private void resume() {
        handler.removeCallbacks(idleStop);
        wantPlaying = true;
        if (player == null) {
            if (currentUrl != null) play(currentUrl, currentGen, true, -1);
            return;
        }
        if (!prepared) return; // onPrepared will start it
        try { player.start(); } catch (Throwable ignored) {}
        startForegroundCompat(notification(true));
        emit("playing", currentGen);
    }

    private void seek(int ms) {
        if (player != null && prepared) {
            try { player.seekTo(Math.max(0, ms)); } catch (Throwable ignored) {}
        } else {
            pendingSeekMs = Math.max(0, ms);
        }
    }

    private void stopPlayback() {
        active = false;
        wantPlaying = false;
        handler.removeCallbacks(idleStop);
        releasePlayer();
        prepared = false;
        currentUrl = null;
        emit("pause", currentGen);
        try { stopForeground(true); } catch (Throwable ignored) {}
        try { stopSelf(); } catch (Throwable ignored) {}
    }

    public void onDestroy() {
        CrashLog.breadcrumb(this, "AudioService.onDestroy");
        active = false;
        handler.removeCallbacks(idleStop);
        releasePlayer();
        super.onDestroy();
    }

    private void releasePlayer() {
        if (player != null) {
            try { player.stop(); } catch (Throwable ignored) {}
            try { player.release(); } catch (Throwable ignored) {}
            player = null;
        }
    }

    private void emit(String type, int gen) {
        Listener l = listener;
        double dur = -1;
        if (player != null && prepared) {
            try { dur = player.getDuration() / 1000.0; } catch (Throwable ignored) {}
        }
        if (l != null) {
            try { l.onEvent(type, gen, dur); } catch (Throwable ignored) {}
        }
    }

    private void startForegroundCompat(Notification n) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, n,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            } else {
                startForeground(NOTIF_ID, n);
            }
        } catch (Throwable t) {
            CrashLog.breadcrumb(this, "startForeground typed failed: " + t);
            try {
                startForeground(NOTIF_ID, n);
            } catch (Throwable t2) {
                CrashLog.breadcrumb(this, "startForeground failed: " + t2);
            }
        }
    }

    private PendingIntent serviceIntent(String action, int code) {
        Intent i = new Intent(this, AudioService.class);
        i.setAction(action);
        int flags = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 26) {
            return PendingIntent.getForegroundService(this, code, i, flags);
        }
        return PendingIntent.getService(this, code, i, flags);
    }

    private Notification notification(boolean playing) {
        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent content = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, "audio-playback")
                : new Notification.Builder(this);
        b.setContentTitle(currentTitle)
         .setContentText(playing ? "Playing — Islamic Daily Drive"
                                 : "Paused — Islamic Daily Drive")
         .setSmallIcon(android.R.drawable.ic_media_play)
         .setContentIntent(content)
         .setOngoing(true)
         .setOnlyAlertOnce(true)
         .setShowWhen(false);
        if (playing) {
            b.addAction(new Notification.Action.Builder(
                    android.R.drawable.ic_media_pause, "Pause",
                    serviceIntent(ACTION_PAUSE, 1)).build());
        } else {
            b.addAction(new Notification.Action.Builder(
                    android.R.drawable.ic_media_play, "Play",
                    serviceIntent(ACTION_RESUME, 2)).build());
        }
        b.addAction(new Notification.Action.Builder(
                android.R.drawable.ic_menu_close_clear_cancel, "Stop",
                serviceIntent(ACTION_STOP, 3)).build());
        return b.build();
    }
}
