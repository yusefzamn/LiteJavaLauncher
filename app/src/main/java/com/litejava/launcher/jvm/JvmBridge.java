package com.litejava.launcher.jvm;

import android.content.Context;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.json.JSONArray;
import org.json.JSONObject;

/** Starts the installed Java runtime inside this process and launches the game's main class. */
public final class JvmBridge {
    public static native void setSurface(android.view.Surface surface);
    public static native void clearSurface();
    /** kind: 0 = move, 1 = finger down, 2 = finger up. x/y are in game pixels (854x480). */
    public static native void pushTouch(int kind, int x, int y);
    /** Sends an Esc key press (down = true) or release (down = false) to the game. */
    public static native void pushKey(boolean down);
    /** Sends any X11 keycode (evdev + 8) press (down = true) or release to the game. */
    public static native void pushKeyCode(int keycode, boolean down);
    /** Mouse button at the crosshair/cursor: 1 = left (break), 3 = right (place). */
    public static native void pushMouseButton(int button, boolean down);
    /** Moves the virtual mouse cursor by a relative delta without changing touch-pointer state. */
    public static native void pushMouseMove(int dx, int dy);
    /** True while LWJGL has the mouse grabbed (in game, not in menus). */
    public static native boolean isGrabbed();
    /** Sends a FocusIn event so the game does not auto-pause at start. */
    public static native void pushFocusIn();
    static {
        System.loadLibrary("litejava");
    }

    private static boolean attempted;

    private JvmBridge() {}

    /** Copies libGL.so out of the APK and exposes its path to the native bridge through LITEJAVA_LIBGL. */
    private static void installLibGl(Context context, File destDir) throws Exception {
        String apk = context.getApplicationInfo().sourceDir;
        try (ZipFile zip = new ZipFile(apk)) {
            ZipEntry entry = zip.getEntry("lib/arm64-v8a/libGL.so");
            if (entry == null) throw new IllegalStateException("libGL.so غير موجود داخل APK");
            File target = new File(destDir, "libGL.so");
            try (InputStream in = zip.getInputStream(entry);
                 OutputStream out = new FileOutputStream(target)) {
                byte[] buf = new byte[32768];
                int n;
                while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            }
            android.system.Os.setenv("LITEJAVA_LIBGL", target.getAbsolutePath(), true);
        }
    }

    private static native String startJvm(String javaHome, String libjvmPath, String classpath,
                                          String mainClass, String args, String logPath, int ramMb);

    /** Runs once per app session and returns a status report for the activity log. */
    public static synchronized String startFromRuntime(Context context, int javaVersion,
                                                             String versionId, int ramMb) {
        if (attempted) return "JVM: سبق تشغيله في هذه الجلسة.";
        pushFocusIn();
        attempted = true;
        File data = new File(context.getFilesDir(), "LiteJavaLauncherData");
        File root = new File(data, "runtimes/java" + javaVersion + "-arm64");
        File libjvm = findFile(root, "libjvm.so", 0);
        if (libjvm == null) return "JVM: لم يُعثر على libjvm.so داخل " + root.getName();
        File javaHome = libjvm.getParentFile().getParentFile().getParentFile();
        File gameDir = new File(android.os.Environment.getExternalStorageDirectory(), "LiteJavaLauncher/game");
        File versionDir = new File(new File(gameDir, "versions"), versionId);
        if (!new File(versionDir, versionId + ".json").isFile()) return "JVM: الإصدار " + versionId + " غير منزّل.";
        File log = new File(android.os.Environment.getExternalStorageDirectory(), "LiteJavaLauncher/jvm.log"); log.getParentFile().mkdirs();
        String previous = tail(log, 8);
        try {
            String id = versionDir.getName();
            String lwjglStatus = installLwjgl(context, new File(javaHome, "lib"));
            installLibGl(context, new File(javaHome, "lib"));
            JSONObject meta = new JSONObject(readAll(new File(versionDir, id + ".json")));
            String mainClass = meta.getString("mainClass");
            String classpath = buildClasspath(gameDir, versionDir, meta);
            String args = buildArgs(gameDir, id, meta);
            String status = startJvm(javaHome.getAbsolutePath(), libjvm.getAbsolutePath(),
                                     classpath, mainClass, args, log.getAbsolutePath(), ramMb);
            Thread.sleep(10000);
            return "JVM: " + status + "\n" + lwjglStatus + "\nالإصدار: " + id
                    + "\n--- سجل الجلسة السابقة ---\n" + previous
                    + "\n--- سجل هذه الجلسة ---\n" + tail(log, 20);
        } catch (Throwable t) {
            return "JVM: فشل: " + t + "\n--- سجل الجلسة السابقة ---\n" + previous;
        }
    }

    /** Copies liblwjgl.so out of the APK into the runtime's lib directory, where the JVM can find it. */
    private static String installLwjgl(Context context, File destDir) throws Exception {
        String apk = context.getApplicationInfo().sourceDir;
        try (ZipFile zip = new ZipFile(apk)) {
            ZipEntry entry = zip.getEntry("lib/arm64-v8a/liblwjgl.so");
            if (entry == null) throw new IllegalStateException("liblwjgl.so غير موجود داخل APK");
            File target = new File(destDir, "liblwjgl.so");
            try (InputStream in = zip.getInputStream(entry);
                 OutputStream out = new FileOutputStream(target)) {
                byte[] buf = new byte[32768];
                int n;
                while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            }
            return "LWJGL: تم نسخ liblwjgl.so (" + target.length() + " بايت) إلى " + destDir.getName();
        }
    }

    private static File findInstalledVersion(File gameDir) {
        File versions = new File(gameDir, "versions");
        File preferred = new File(new File(versions, "1.20.4"), "1.20.4.jar");
        if (preferred.isFile()) return preferred.getParentFile();
        File[] dirs = versions.listFiles();
        if (dirs == null) return null;
        for (File d : dirs) {
            if (new File(d, d.getName() + ".jar").isFile() && new File(d, d.getName() + ".json").isFile()) {
                return d;
            }
        }
        return null;
    }

    private static String buildClasspath(File gameDir, File versionDir, JSONObject meta) throws Exception {
        StringBuilder cp = new StringBuilder();
        cp.append(new File(versionDir, versionDir.getName() + ".jar").getAbsolutePath());
        JSONArray libs = meta.optJSONArray("libraries");
        if (libs == null) return cp.toString();
        File libsRoot = new File(gameDir, "libraries");
        for (int i = 0; i < libs.length(); i++) {
            JSONObject lib = libs.getJSONObject(i);
            if (!allowedRule(lib.optJSONArray("rules"))) continue;
            JSONObject downloads = lib.optJSONObject("downloads");
            JSONObject artifact = downloads == null ? null : downloads.optJSONObject("artifact");
            if (artifact == null) continue;
            String libPath = artifact.optString("path", "");
            File own = new File(versionDir, "libs/" + libPath);   // per-version copy wins
            File f = own.isFile() ? own : new File(libsRoot, libPath);
            if (f.isFile()) cp.append(File.pathSeparator).append(f.getAbsolutePath());
        }
        return cp.toString();
    }

    private static boolean allowedRule(JSONArray rules) throws Exception {
        if (rules == null) return true;
        boolean allowed = false;
        for (int i = 0; i < rules.length(); i++) {
            JSONObject r = rules.optJSONObject(i);
            if (r == null) continue;
            boolean match = !r.has("features");
            if (r.has("os")) {
                String name = r.getJSONObject("os").optString("name", "");
                match = match && (name.isEmpty() || name.equals("linux"));
            }
            if (match) allowed = "allow".equals(r.optString("action", "allow"));
        }
        return allowed;
    }

    private static String buildArgs(File gameDir, String versionId, JSONObject meta) {
        JSONObject ai = meta.optJSONObject("assetIndex");
        String assetIndex = ai == null ? "legacy" : ai.optString("id", "legacy");
        String[] a = {
            "--username", "LiteJava",
            "--version", versionId,
            "--gameDir", gameDir.getAbsolutePath(),
            "--assetsDir", new File(gameDir, "assets").getAbsolutePath(),
            "--assetIndex", assetIndex,
            "--uuid", "00000000000000000000000000000000",
            "--accessToken", "0",
            "--userType", "legacy",
            "--versionType", meta.optString("type", "release")
        };
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < a.length; i++) {
            if (i > 0) sb.append('\n');
            sb.append(a[i]);
        }
        return sb.toString();
    }

    private static String readAll(File f) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"))) {
            String line;
            while ((line = r.readLine()) != null) sb.append(line).append('\n');
        }
        return sb.toString();
    }

    private static String tail(File f, int n) {
        if (!f.isFile()) return "(لا يوجد سجل)";
        List<String> lines = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"))) {
            String line;
            while ((line = r.readLine()) != null) {
                lines.add(line);
                if (lines.size() > n) lines.remove(0);
            }
        } catch (Exception e) {
            return "(تعذر قراءة السجل: " + e + ")";
        }
        if (lines.isEmpty()) return "(السجل فارغ)";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) sb.append('\n');
            sb.append(lines.get(i));
        }
        return sb.toString();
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
