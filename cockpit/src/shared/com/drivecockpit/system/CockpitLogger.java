package com.drivecockpit.system;

import android.content.Context;
import android.os.Build;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Zero-permission, reboot-proof rotating file logger for DriveCockpit & EcoSport Cockpit.
 * Writes bounded diagnostic logs (512 KB x 3 = 1.5 MB max) into the app's external files
 * directory (accessible via USB/ADB with zero storage permission) with internal fallback
 * during locked boot, and captures uncaught crashes before chaining to the system handler.
 */
public final class CockpitLogger {
    private static final String LOG_NAME = "cockpit.log";
    private static final long MAX_FILE_BYTES = 512L * 1024L;
    private static final int MAX_BACKUPS = 2; // cockpit.log + .1 + .2 = 1.5 MB max

    private static final Object LOCK = new Object();
    private static final SimpleDateFormat TS = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT);

    private static volatile File logFile;
    private static volatile boolean crashHandlerInstalled;

    private CockpitLogger() {}

    public static void init(Context context) {
        if (context == null) return;
        Context app = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        synchronized (LOCK) {
            try {
                File dir = app.getExternalFilesDir("logs");
                if (dir == null || (!dir.exists() && !dir.mkdirs())) {
                    dir = new File(app.getFilesDir(), "logs");
                    if (!dir.exists()) dir.mkdirs();
                }
                logFile = new File(dir, LOG_NAME);
            } catch (Throwable t) {
                logFile = null;
            }
            if (!crashHandlerInstalled) {
                crashHandlerInstalled = true;
                final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
                Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
                    @Override
                    public void uncaughtException(Thread t, Throwable e) {
                        try {
                            e("Crash", "FATAL uncaught exception on thread=" + (t != null ? t.getName() : "?"), e);
                        } catch (Throwable ignored) {}
                        if (prev != null) prev.uncaughtException(t, e);
                    }
                });
            }
        }
    }

    public static File getLogFile() {
        return logFile;
    }

    public static void i(String tag, String msg) {
        try { Log.i(tag, msg); } catch (Throwable ignored) {}
        append("I", tag, msg, null);
    }

    public static void w(String tag, String msg) {
        try { Log.w(tag, msg); } catch (Throwable ignored) {}
        append("W", tag, msg, null);
    }

    public static void w(String tag, String msg, Throwable t) {
        try { Log.w(tag, msg, t); } catch (Throwable ignored) {}
        append("W", tag, msg, t);
    }

    public static void e(String tag, String msg, Throwable t) {
        try { Log.e(tag, msg, t); } catch (Throwable ignored) {}
        append("E", tag, msg, t);
    }

    public static void logStartupBanner(String appName, String versionName) {
        i("CockpitBoot", "=== " + appName + " " + versionName
                + " | Android " + Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + ")"
                + " | " + Build.MANUFACTURER + " " + Build.MODEL
                + " | abi=" + (Build.SUPPORTED_ABIS != null && Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : "?")
                + " | log=" + (logFile != null ? logFile.getAbsolutePath() : "unavail") + " ===");
    }

    private static void append(String level, String tag, String msg, Throwable t) {
        File f = logFile;
        if (f == null) return;
        StringBuilder sb = new StringBuilder(128);
        synchronized (LOCK) {
            try {
                if (f.exists() && f.length() >= MAX_FILE_BYTES) {
                    rotateLocked(f);
                }
                sb.append(TS.format(new Date()))
                        .append(' ').append(level)
                        .append('/').append(tag)
                        .append(": ").append(msg != null ? msg : "")
                        .append('\n');
                if (t != null) {
                    StringWriter sw = new StringWriter();
                    t.printStackTrace(new PrintWriter(sw));
                    sb.append(sw.toString()).append('\n');
                }
                try (FileOutputStream fos = new FileOutputStream(f, true)) {
                    fos.write(sb.toString().getBytes(StandardCharsets.UTF_8));
                }
            } catch (Throwable ignored) {}
        }
    }

    private static void rotateLocked(File base) {
        File oldest = new File(base.getParentFile(), LOG_NAME + "." + MAX_BACKUPS);
        if (oldest.exists()) oldest.delete();
        for (int i = MAX_BACKUPS - 1; i >= 1; i--) {
            File src = new File(base.getParentFile(), LOG_NAME + "." + i);
            File dst = new File(base.getParentFile(), LOG_NAME + "." + (i + 1));
            if (src.exists()) src.renameTo(dst);
        }
        File first = new File(base.getParentFile(), LOG_NAME + ".1");
        base.renameTo(first);
    }
}
