package com.litejava.launcher;

import android.os.Process;
import android.util.Log;
import com.litejava.launcher.jvm.JvmBridge;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.io.Writer;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * One log file per game session. It collects:
 *  - launcher events written by this class (lifecycle, touches, keys, JVM stages, exceptions);
 *  - this process's own logcat (native printf/stderr, GLFW, Minecraft output), read without extra permissions;
 *  - the Minecraft log copied when the session ends.
 * Location: /storage/emulated/0/LiteJavaLauncher/logs/session-<time>.log
 */
final class GameLog {
    private static final String DIR = "/storage/emulated/0/LiteJavaLauncher/logs";
    private static final SimpleDateFormat STAMP = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US);
    private static final SimpleDateFormat FILE_STAMP = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US);

    private static Writer writer;
    private static File file;
    private static java.lang.Process logcat;
    private static Thread logcatThread;

    private GameLog() { }

    /** Opens the session file and starts copying this process's logcat into it. Call once per launch. */
    static synchronized void start(String version) {
        if (writer != null) return;
        try {
            File dir = new File(DIR);
            if (!dir.isDirectory()) dir.mkdirs();
            file = new File(dir, "session-" + FILE_STAMP.format(new Date()) + ".log");
            writer = new OutputStreamWriter(new FileOutputStream(file, true), "UTF-8");
            write("LAUNCH", "version=" + version + " pid=" + Process.myPid());
            JvmBridge.installCrashLog(file.getAbsolutePath());
            startLogcat();
        } catch (Exception e) {
            Log.e("LiteJava", "GameLog start failed", e);
        }
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            log("CRASH", "uncaught in " + t.getName() + ": " + stack(e));
            close();
        });
    }

    /** Writes one launcher event line. */
    static synchronized void log(String kind, String message) {
        write(kind, message);
    }

    static String stack(Throwable e) {
        StringWriter sw = new StringWriter();
        e.printStackTrace(new PrintWriter(sw));
        return sw.toString();
    }

    private static void write(String kind, String message) {
        if (writer == null) return;
        try {
            writer.write(STAMP.format(new Date()) + " [" + kind + "] " + message + "\n");
            writer.flush();
        } catch (IOException ignored) {
        }
    }

    /** Copies this process's logcat, all levels and tags, into the session file. */
    private static void startLogcat() {
        try {
            logcat = new ProcessBuilder("logcat", "-v", "threadtime", "--pid=" + Process.myPid())
                    .redirectErrorStream(true).start();
        } catch (IOException e) {
            write("LOGCAT", "cannot start logcat: " + e.getMessage());
            return;
        }
        logcatThread = new Thread(() -> {
            try (BufferedReader in = new BufferedReader(new InputStreamReader(logcat.getInputStream(), "UTF-8"))) {
                String line;
                while ((line = in.readLine()) != null) {
                    synchronized (GameLog.class) {
                        if (writer != null) {
                            writer.write(line + "\n");
                            writer.flush();
                        }
                    }
                }
            } catch (IOException ignored) {
            }
        }, "GameLog-logcat");
        logcatThread.setDaemon(true);
        logcatThread.start();
    }

    /** Copies Minecraft's own log into the session file (call when the game activity ends). */
    static synchronized void appendFile(String title, File source) {
        if (writer == null || source == null || !source.isFile()) return;
        write("FILE", title + " (" + source.getAbsolutePath() + ")");
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
                new java.io.FileInputStream(source), "UTF-8"))) {
            String line;
            while ((line = in.readLine()) != null) writer.write(line + "\n");
            writer.flush();
        } catch (IOException e) {
            write("FILE", "cannot read " + source + ": " + e.getMessage());
        }
    }

    /** Stops logcat and closes the file. */
    static synchronized void close() {
        if (logcat != null) logcat.destroy();
        if (writer != null) {
            try {
                write("END", "session closed");
                writer.close();
            } catch (IOException ignored) {
            }
        }
        writer = null;
    }

    static File currentFile() {
        return file;
    }
}
