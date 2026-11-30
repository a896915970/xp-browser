package com.xpbrowser.app.core;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Deque;
import java.util.Locale;

/**
 * 统一日志接口。第三方/后续模块可注册 Sink，核心同时保留环形缓冲，设置页可导出。
 */
public final class XpLog {
    public interface Sink {
        void log(int level, String tag, String message, Throwable error);
    }

    private static final int MAX_LINES = 800;
    private static final Deque<String> RING = new ArrayDeque<>();
    private static final SimpleDateFormat TIME = new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US);
    private static Sink sink;

    private XpLog() {}

    public static void setSink(Sink newSink) {
        sink = newSink;
    }

    public static void d(String tag, String message) { log(Log.DEBUG, tag, message, null); }
    public static void i(String tag, String message) { log(Log.INFO, tag, message, null); }
    public static void w(String tag, String message) { log(Log.WARN, tag, message, null); }
    public static void e(String tag, String message, Throwable error) { log(Log.ERROR, tag, message, error); }

    private static void log(int level, String tag, String message, Throwable error) {
        String line = TIME.format(new Date()) + " " + levelName(level) + "/" + tag + ": " + message;
        if (error != null) line += " | " + Log.getStackTraceString(error);
        synchronized (RING) {
            RING.addLast(line);
            while (RING.size() > MAX_LINES) RING.removeFirst();
        }
        switch (level) {
            case Log.ERROR: Log.e(tag, message, error); break;
            case Log.WARN: Log.w(tag, message); break;
            case Log.DEBUG: Log.d(tag, message); break;
            default: Log.i(tag, message); break;
        }
        Sink s = sink;
        if (s != null) s.log(level, tag, message, error);
    }

    private static String levelName(int level) {
        switch (level) {
            case Log.ERROR: return "E";
            case Log.WARN: return "W";
            case Log.DEBUG: return "D";
            default: return "I";
        }
    }

    public static String dump() {
        StringBuilder builder = new StringBuilder();
        synchronized (RING) {
            for (String line : RING) builder.append(line).append('\n');
        }
        return builder.toString();
    }

    public static File exportToFile(Context context) {
        try {
            File file = new File(context.getCacheDir(), "xp-browser-log.txt");
            FileWriter writer = new FileWriter(file, false);
            writer.write(dump());
            writer.close();
            i("XpLog", "log exported: " + file.getAbsolutePath());
            return file;
        } catch (Exception e) {
            e("XpLog", "export failed", e);
            return null;
        }
    }
}
