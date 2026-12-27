package com.islamicdailydrive.app;
import android.content.Context;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Writes uncaught crashes + breadcrumbs to a file Basheer can share.
 *  Location: Android/data/com.islamicdailydrive.app/files/crash-log.txt
 *  (also internal files dir as fallback). Never throws. */
public class CrashLog {
    private static boolean installed = false;
    private static Context appCtx;

    public static synchronized void install(Context ctx) {
        try {
            appCtx = ctx.getApplicationContext();
            if (installed) return;
            installed = true;
            final Thread.UncaughtExceptionHandler prev =
                    Thread.getDefaultUncaughtExceptionHandler();
            Thread.setDefaultUncaughtExceptionHandler(
                    new Thread.UncaughtExceptionHandler() {
                public void uncaughtException(Thread t, Throwable e) {
                    try {
                        StringWriter sw = new StringWriter();
                        e.printStackTrace(new PrintWriter(sw));
                        append("CRASH thread=" + t.getName() + "\n" + sw.toString());
                    } catch (Throwable ignored) {}
                    if (prev != null) prev.uncaughtException(t, e);
                }
            });
        } catch (Throwable ignored) {}
    }

    public static void breadcrumb(Context ctx, String msg) {
        try {
            if (appCtx == null && ctx != null) appCtx = ctx.getApplicationContext();
            append(msg);
        } catch (Throwable ignored) {}
    }

    /** Last ~6000 chars of the log, for the in-app Share button. */
    public static String readTail(Context ctx) {
        try {
            if (appCtx == null && ctx != null) appCtx = ctx.getApplicationContext();
            File f = new File(appCtx.getFilesDir(), "crash-log.txt");
            if (!f.exists()) return "(no crash log yet)";
            FileInputStream in = new FileInputStream(f);
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[8192]; int n;
            while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
            in.close();
            String s = new String(o.toByteArray(), "UTF-8");
            return s.length() > 6000 ? s.substring(s.length() - 6000) : s;
        } catch (Throwable t) {
            return "(could not read log: " + t + ")";
        }
    }

    private static synchronized void append(String msg) {
        if (appCtx == null) return;
        String line = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                .format(new Date()) + " " + msg + "\n";
        writeTo(appCtx.getExternalFilesDir(null), line);
        writeTo(appCtx.getFilesDir(), line);
    }

    private static void writeTo(File dir, String line) {
        try {
            if (dir == null) return;
            if (!dir.exists()) dir.mkdirs();
            File f = new File(dir, "crash-log.txt");
            if (f.exists() && f.length() > 65536) f.delete();
            FileWriter w = new FileWriter(f, true);
            w.write(line);
            w.close();
        } catch (Throwable ignored) {}
    }
}
