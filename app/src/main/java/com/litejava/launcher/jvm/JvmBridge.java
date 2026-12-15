package com.litejava.launcher.jvm;

import android.content.Context;
import java.io.File;

/** Starts the installed Java runtime inside this process through a native bridge. */
public final class JvmBridge {
    static {
        System.loadLibrary("litejava");
    }

    private static boolean attempted;

    private JvmBridge() {}

    private static native String startJvm(String javaHome, String libjvmPath);

    /** Runs once per app session and returns a status line for the activity log. */
    public static synchronized String startFromRuntime(Context context, int javaVersion) {
        if (attempted) return "JVM: سبق تشغيله في هذه الجلسة.";
        attempted = true;
        File root = new File(context.getFilesDir(), "LiteJavaLauncherData/runtimes/java" + javaVersion + "-arm64");
        File libjvm = findFile(root, "libjvm.so", 0);
        if (libjvm == null) return "JVM: لم يُعثر على libjvm.so داخل " + root.getName();
        File javaHome = libjvm.getParentFile().getParentFile().getParentFile();
        try {
            return "JVM: " + startJvm(javaHome.getAbsolutePath(), libjvm.getAbsolutePath());
        } catch (Throwable t) {
            return "JVM: فشل الاستدعاء الأصلي: " + t;
        }
    }

    private static File findFile(File dir, String name, int depth) {
        if (depth > 4) return null;
        File[] items = dir.listFiles();
        if (items == null) return null;
        for (File f : items) {
            if (f.isFile() && f.getName().equals(name)) return f;
        }
        for (File f : items) {
            if (f.isDirectory()) {
                File found = findFile(f, name, depth + 1);
                if (found != null) return found;
            }
        }
        return null;
    }
}
