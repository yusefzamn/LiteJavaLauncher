package com.litejava.launcher.minecraft;

import android.content.Context;
import java.io.File;
import java.io.RandomAccessFile;

/**
 * Performs a non-executing integrity check of the bundled Android JRE.
 *
 * The launcher embeds libjvm through JNI. Starting the separate bin/java
 * executable here exercises a different startup path and can abort on
 * Android runtimes that are intended to be embedded by the host application.
 */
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
            File libjvm = findFile(root, "libjvm.so", 0);
            if (libjvm == null || !libjvm.isFile() || libjvm.length() == 0) {
                log.line("فشل فحص Java " + javaVersion + ": ملف libjvm.so مفقود أو فارغ.");
                return;
            }

            File java = findFile(root, "java", 0);
            File libjli = findFile(root, "libjli.so", 0);
            log.line("مجلد Java: " + root.getAbsolutePath());
            log.line("ملف java: " + (java == null ? "غير موجود" : java.getAbsolutePath()));
            log.line("libjli.so: " + (libjli == null ? "غير موجود (اختياري)" : libjli.getAbsolutePath()));
            log.line("libjvm.so: " + libjvm.getAbsolutePath());

            if (!isArm64Elf(libjvm)) {
                log.line("فشل فحص Java " + javaVersion
                        + ": ملف libjvm.so ليس ELF ARM64 صالحاً.");
                return;
            }

            // Java 8 may use lib/aarch64/server/libjvm.so, while Java 17+
            // commonly uses lib/server/libjvm.so. Resolve both layouts explicitly.
            File serverDir = libjvm.getParentFile();
            File archOrLibDir = serverDir == null ? null : serverDir.getParentFile();
            File libDir = archOrLibDir != null && "aarch64".equals(archOrLibDir.getName())
                    ? archOrLibDir.getParentFile() : archOrLibDir;
            File javaHome = libDir == null ? null : libDir.getParentFile();
            if (javaHome == null || !javaHome.isDirectory()
                    || !javaHome.getCanonicalFile().equals(root.getCanonicalFile())) {
                log.line("تحذير: بنية مجلد libjvm.so غير مطابقة لبنية runtime المتوقعة.");
                return;
            }

            if (java != null && !java.canExecute()) {
                log.line("تحذير: ملف bin/java غير قابل للتنفيذ؛ تشغيل اللعبة يستخدم libjvm.so عبر JNI.");
            }

            log.line("فحص ملفات Java " + javaVersion + ": نجح.");
            log.line("تم التحقق من وجود libjvm.so وبنية ELF ARM64 ومجلد Java.");
            log.line("ملاحظة: هذا فحص سلامة الملفات، وليس تشغيل JVM مستقلاً. اختبار JVM الفعلي يتم عند تشغيل اللعبة عبر JNI.");
        } catch (Exception e) {
            log.line("فحص Java " + javaVersion + ": "
                    + e.getClass().getSimpleName() + " - " + e.getMessage());
        }
    }

    private static boolean isArm64Elf(File file) {
        try (RandomAccessFile input = new RandomAccessFile(file, "r")) {
            if (input.length() < 20) return false;
            if (input.read() != 0x7f || input.read() != 'E'
                    || input.read() != 'L' || input.read() != 'F') return false;
            int elfClass = input.read();
            int dataEncoding = input.read();
            if (elfClass != 2 || dataEncoding != 1) return false;
            input.seek(18);
            int machineLow = input.read();
            int machineHigh = input.read();
            return machineLow == 183 && machineHigh == 0;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static File findFile(File dir, String name, int depth) {
        if (dir == null || depth > 8) return null;
        File[] items = dir.listFiles();
        if (items == null) return null;

        for (File file : items) {
            if (file.isFile() && name.equals(file.getName())) return file;
        }
        for (File file : items) {
            if (file.isDirectory()) {
                File found = findFile(file, name, depth + 1);
                if (found != null) return found;
            }
        }
        return null;
    }
}
