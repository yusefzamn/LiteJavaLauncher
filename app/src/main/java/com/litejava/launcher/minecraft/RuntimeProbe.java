package com.litejava.launcher.minecraft;

import android.content.Context;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;

/** Diagnostic only: runs the installed Java binary with -version and reports its output line by line. */
public final class RuntimeProbe {
    public interface Log {
        void line(String message);
    }

    private RuntimeProbe() {}

    public static void probe(Context context, int javaVersion, Log log) {
        File root = new File(context.getFilesDir(), "LiteJavaLauncherData/runtimes/java" + javaVersion + "-arm64");
        if (!root.isDirectory()) {
            log.line("فحص Java " + javaVersion + ": لم يتم تثبيته بعد.");
            return;
        }
        try {
            File java = findJava(root, 0);
            if (java == null) {
                log.line("فحص Java " + javaVersion + ": لم يُعثر على ملف java داخل المجلد.");
                return;
            }
            java.setExecutable(true, false);
            log.line("فحص Java " + javaVersion + ": تشغيل " + java.getAbsolutePath());
            ProcessBuilder pb = new ProcessBuilder(java.getAbsolutePath(), "-version");
            pb.redirectErrorStream(true);
            File home = java.getParentFile().getParentFile();
            pb.environment().put("LD_LIBRARY_PATH",
                    java.getParentFile().getAbsolutePath() + ":" + new File(home, "lib").getAbsolutePath());
            Process process = pb.start();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) log.line("java: " + line);
            }
            int code = process.waitFor();
            log.line(code == 0
                    ? "فحص Java " + javaVersion + ": نجح التشغيل."
                    : "فحص Java " + javaVersion + ": فشل، رمز الخروج " + code + ".");
        } catch (Exception e) {
            log.line("فحص Java " + javaVersion + ": " + e.getClass().getSimpleName() + " - " + e.getMessage());
        }
    }

    private static File findJava(File dir, int depth) {
        if (depth > 3) return null;
        File[] items = dir.listFiles();
        if (items == null) return null;
        for (File f : items) {
            if (f.isFile() && f.getName().equals("java")) return f;
        }
        for (File f : items) {
            if (f.isDirectory()) {
                File found = findJava(f, depth + 1);
                if (found != null) return found;
            }
        }
        return null;
    }
}
