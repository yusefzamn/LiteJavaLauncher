package com.litejava.launcher.minecraft;

import android.content.Context;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.util.LinkedHashSet;
import java.util.Set;

public final class RuntimeProbe {
    public interface Log {
        void line(String message);
    }

    private RuntimeProbe() {}

    public static void probe(Context context, int javaVersion, Log log) {
        File root = new File(context.getFilesDir(),
                "LiteJavaLauncherData/runtimes/java" + javaVersion + "-arm64");

        if (!root.isDirectory()) {
            log.line("فحص Java " + javaVersion + ": لم يتم تثبيته بعد.");
            return;
        }

        try {
            File java = findFile(root, "java", 0);
            if (java == null) {
                log.line("فحص Java " + javaVersion + ": لم يُعثر على ملف java.");
                return;
            }

            File libjli = findFile(root, "libjli.so", 0);
            File libjvm = findFile(root, "libjvm.so", 0);

            log.line("ملف Java: " + java.getAbsolutePath());
            log.line("libjli.so: " + (libjli == null ? "غير موجود" : libjli.getAbsolutePath()));
            log.line("libjvm.so: " + (libjvm == null ? "غير موجود" : libjvm.getAbsolutePath()));

            Set<String> libraryDirs = new LinkedHashSet<>();
            addDir(libraryDirs, java.getParentFile());
            addDir(libraryDirs, new File(root, "lib"));
            if (libjli != null) addDir(libraryDirs, libjli.getParentFile());
            if (libjvm != null) addDir(libraryDirs, libjvm.getParentFile());

            StringBuilder paths = new StringBuilder();
            for (String dir : libraryDirs) {
                if (paths.length() > 0) paths.append(File.pathSeparator);
                paths.append(dir);
            }

            log.line("LD_LIBRARY_PATH: " + paths);
            java.setExecutable(true, false);

            log.line("وضع الاختبار: -Xint (تعطيل JIT)");
            ProcessBuilder pb = new ProcessBuilder(java.getAbsolutePath(), "-Xint", "-version");
            pb.redirectErrorStream(true);
            pb.environment().put("LD_LIBRARY_PATH", paths.toString());

            Process process = pb.start();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    log.line("java: " + line);
                }
            }

            int result = process.waitFor();
            log.line(result == 0
                    ? "فحص Java " + javaVersion + ": نجح التشغيل."
                    : "فحص Java " + javaVersion + ": فشل، رمز الخروج " + result + ".");
        } catch (Exception e) {
            log.line("فحص Java " + javaVersion + ": "
                    + e.getClass().getSimpleName() + " - " + e.getMessage());
        }
    }

    private static void addDir(Set<String> dirs, File dir) {
        if (dir != null && dir.isDirectory()) dirs.add(dir.getAbsolutePath());
    }

    private static File findFile(File dir, String name, int depth) {
        if (dir == null || depth > 8) return null;

        File[] items = dir.listFiles();
        if (items == null) return null;

        for (File f : items) {
            if (f.isFile() && name.equals(f.getName())) return f;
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
