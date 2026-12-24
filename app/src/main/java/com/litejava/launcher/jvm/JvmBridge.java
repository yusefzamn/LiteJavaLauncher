package com.litejava.launcher.jvm;

import com.litejava.launcher.minecraft.LibraryResolver;
import com.litejava.launcher.core.VersionedModsDirectory;

import android.app.ActivityManager;
import android.content.Context;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.json.JSONArray;
import org.json.JSONObject;

/** Starts the installed Java runtime inside this process and launches the game's main class. */
public final class JvmBridge {
    public static native void setDisplaySize(int width, int height);
    public static native void setSurface(android.view.Surface surface);
    public static native void clearSurface();
    /** kind: 0 = move, 1 = finger down, 2 = finger up. x/y use scaled Surface pixel coordinates. */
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
    /** Native crash reporter: appends a backtrace to this file on SIGSEGV and similar signals. */
    public static native void installCrashLog(String path);
    static {
        System.loadLibrary("litejava");
        System.loadLibrary("litejava_egl");
    }


    private static final String JNA_ANDROID_PATH =
            "net/java/dev/jna/jna/5.13.0/jna-5.13.0.jar";
    private static final String JNA_ANDROID_SHA1 =
            "1200e7ebeedbe0d10062093f32925a912020e747";

    private static HttpURLConnection openHttpsConnection(URL initial, int connectTimeout,
                                                              int readTimeout, String userAgent)
            throws IOException {
        URL current = initial;
        for (int redirects = 0; redirects <= 5; redirects++) {
            if (!"https".equalsIgnoreCase(current.getProtocol())
                    || current.getUserInfo() != null) {
                throw new IOException("تم رفض رابط أو تحويل تنزيل غير آمن.");
            }
            HttpURLConnection connection = (HttpURLConnection) current.openConnection();
            connection.setConnectTimeout(connectTimeout);
            connection.setReadTimeout(readTimeout);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("User-Agent", userAgent);
            int code;
            try {
                code = connection.getResponseCode();
            } catch (Exception error) {
                connection.disconnect();
                throw new IOException("تعذر الاتصال بخادم التنزيل الآمن.", error);
            }
            if (code == HttpURLConnection.HTTP_MOVED_PERM
                    || code == HttpURLConnection.HTTP_MOVED_TEMP
                    || code == HttpURLConnection.HTTP_SEE_OTHER
                    || code == 307 || code == 308) {
                String location = connection.getHeaderField("Location");
                connection.disconnect();
                if (location == null || location.trim().isEmpty() || redirects == 5) {
                    throw new IOException("تحويل التنزيل غير صالح أو تجاوز الحد المسموح.");
                }
                try {
                    current = new URL(current, location.trim());
                } catch (Exception error) {
                    throw new IOException("عنوان تحويل التنزيل غير صالح.", error);
                }
                continue;
            }
            if (code < 200 || code >= 300) {
                connection.disconnect();
                throw new IOException("خادم التنزيل رجّع HTTP " + code + ".");
            }
            return connection;
        }
        throw new IOException("عدد تحويلات التنزيل أكبر من الحد المسموح.");
    }

    /** Ensures the Android-compatible JNA artifact exists before building the game classpath. */
    private static String ensureJnaAndroid(File gameDir) throws Exception {
        File target = new File(new File(gameDir, "libraries"), JNA_ANDROID_PATH);

        if (target.isFile()
                && sha1File(target).equalsIgnoreCase(JNA_ANDROID_SHA1)) {
            return "JNA Android: 5.13.0 موجودة وتم التحقق من SHA-1.";
        }

        File parent = target.getParentFile();
        if (!parent.isDirectory() && !parent.mkdirs()) {
            throw new IllegalStateException("تعذر إنشاء مجلد JNA: " + parent);
        }

        File temp = new File(target.getPath() + ".part");
        if (temp.exists() && !temp.delete()) {
            throw new IllegalStateException("تعذر حذف تنزيل JNA المؤقت.");
        }

        String address = "https://repo1.maven.org/maven2/" + JNA_ANDROID_PATH;
        HttpURLConnection connection = openHttpsConnection(
                new URL(address), 20000, 45000, "LiteJavaLauncher/1.0");

        try {

            try (InputStream in = connection.getInputStream();
                 OutputStream out = new FileOutputStream(temp)) {
                byte[] buffer = new byte[32768];
                int count;
                while ((count = in.read(buffer)) != -1) {
                    out.write(buffer, 0, count);
                }
            }
        } catch (Exception error) {
            temp.delete();
            throw error;
        } finally {
            connection.disconnect();
        }

        if (!sha1File(temp).equalsIgnoreCase(JNA_ANDROID_SHA1)) {
            temp.delete();
            throw new java.io.IOException("JNA 5.13.0 SHA-1 verification failed");
        }

        if (target.exists() && !target.delete()) {
            temp.delete();
            throw new java.io.IOException("تعذر استبدال ملف JNA القديم.");
        }
        if (!temp.renameTo(target)) {
            temp.delete();
            throw new java.io.IOException("تعذر تثبيت JNA 5.13.0.");
        }

        return "JNA Android: تم تنزيل 5.13.0 والتحقق من SHA-1 بنجاح.";
    }


    /**
     * Verifies the actual Minecraft client archive before creating the JVM classpath.
     * A missing or damaged client JAR is repaired from the URL in Mojang metadata.
     */
    private static String ensureClientMainJar(File versionDir, JSONObject meta,
                                              String mainClass) throws Exception {
        JSONObject downloads = meta.optJSONObject("downloads");
        JSONObject client = downloads == null ? null : downloads.optJSONObject("client");
        if (client == null) {
            throw new IllegalStateException("بيانات الإصدار لا تحتوي على downloads.client");
        }

        File jar = safeVersionFile(versionDir, versionDir.getName() + ".jar");
        String expectedSha1 = client.optString("sha1", "");
        long expectedSize = client.optLong("size", -1L);
        String mainEntry = mainClass.replace('.', '/') + ".class";

        boolean valid = jar.isFile() && jar.length() > 0;
        if (valid && expectedSize > 0 && jar.length() != expectedSize) valid = false;
        if (valid && !expectedSha1.isEmpty()
                && !sha1File(jar).equalsIgnoreCase(expectedSha1)) valid = false;
        if (valid) {
            try (ZipFile zip = new ZipFile(jar)) {
                valid = zip.getEntry(mainEntry) != null;
            } catch (Exception corruptArchive) {
                valid = false;
            }
        }
        if (valid) {
            return "Minecraft client JAR verified: " + jar.length()
                    + " bytes; contains " + mainEntry;
        }

        String address = client.optString("url", "");
        if (address.isEmpty()) {
            throw new IllegalStateException("ملف اللعبة الأساسي مفقود أو تالف ولا يوجد رابط لإصلاحه: "
                    + jar.getAbsolutePath());
        }

        File parent = jar.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new java.io.IOException("تعذر إنشاء مجلد ملف اللعبة: " + parent);
        }
        File temp = safeVersionFile(versionDir, jar.getName() + ".repair.part");
        if (temp.exists() && !temp.delete()) {
            throw new java.io.IOException("تعذر حذف ملف إصلاح Minecraft المؤقت: " + temp);
        }

        HttpURLConnection connection = openHttpsConnection(
                new URL(address), 20000, 60000, "LiteJavaLauncher/1.0");
        try {
            try (InputStream in = connection.getInputStream();
                 OutputStream out = new FileOutputStream(temp)) {
                byte[] buffer = new byte[32768];
                int count;
                while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
            }
        } catch (Exception error) {
            temp.delete();
            throw error;
        } finally {
            connection.disconnect();
        }

        if (expectedSize > 0 && temp.length() != expectedSize) {
            temp.delete();
            throw new java.io.IOException("حجم ملف Minecraft بعد التنزيل غير مطابق للبيانات الرسمية: "
                    + temp.length() + " / " + expectedSize);
        }
        if (!expectedSha1.isEmpty() && !sha1File(temp).equalsIgnoreCase(expectedSha1)) {
            temp.delete();
            throw new java.io.IOException("فشل SHA-1 لملف Minecraft client بعد إعادة التنزيل");
        }
        try (ZipFile zip = new ZipFile(temp)) {
            if (zip.getEntry(mainEntry) == null) {
                temp.delete();
                throw new java.io.IOException("ملف Minecraft الرسمي لا يحتوي على كلاس التشغيل "
                        + mainEntry);
            }
        } catch (Exception invalidArchive) {
            temp.delete();
            throw invalidArchive;
        }

        if (jar.exists() && !jar.delete()) {
            temp.delete();
            throw new java.io.IOException("تعذر استبدال ملف Minecraft التالف: " + jar);
        }
        if (!temp.renameTo(jar)) {
            temp.delete();
            throw new java.io.IOException("تعذر تثبيت ملف Minecraft بعد إصلاحه: " + jar);
        }
        return "تم إصلاح ملف Minecraft client والتحقق منه: " + jar.length()
                + " bytes; contains " + mainEntry;
    }

    private static boolean attempted;
    private static File profileLaunchLogFile;

    private JvmBridge() {}

    /** Copies libGL.so out of the APK and exposes its path to the native bridge through LITEJAVA_LIBGL. */
    
    /**
     * Prepares the renderer before PojavExec receives the Android Surface.
     * The modified LWJGL 3 bridge requires AMETHYST_RENDERER and a valid
     * native window before it creates Minecraft's GLFW context.
     */
    public static void prepareRendererEnvironment(Context context, boolean lwjgl3) {
        prepareRendererEnvironment(context, lwjgl3, false);
    }

    /**
     * Removes inherited launcher-identification variables checked by Sodium.
     * Renderer selection uses the private LITEJAVA_RENDERER variable instead.
     */
    private static String clearSodiumPojavMarkers() {
        try {
            String inheritedLauncher = android.system.Os.getenv("POJAV_LAUNCHER");
            String inheritedRenderer = android.system.Os.getenv("POJAV_RENDERER");
            android.system.Os.unsetenv("POJAV_LAUNCHER");
            android.system.Os.unsetenv("POJAV_RENDERER");
            if (android.system.Os.getenv("POJAV_LAUNCHER") != null
                    || android.system.Os.getenv("POJAV_RENDERER") != null) {
                throw new IllegalStateException("Sodium Pojav marker remains after unsetenv");
            }
            return inheritedLauncher == null && inheritedRenderer == null
                    ? "Sodium Pojav detection markers were already absent"
                    : "Removed inherited Sodium Pojav detection marker(s) (values hidden)";
        } catch (Exception error) {
            throw new IllegalStateException(
                    "تعذر إزالة متغيرات كشف Pojav قبل تشغيل Minecraft", error);
        }
    }

    private static boolean sdlWindowHookLoaded;

    /** Installs SDL3 Android one-window compatibility before SDL's Java bridge loads libSDL3. */
    private static synchronized void loadSdlWindowHook() {
        if (sdlWindowHookLoaded) return;
        System.loadLibrary("litejava_sdl_window_hook");
        sdlWindowHookLoaded = true;
        android.util.Log.i("LiteJavaRenderer",
                "SDL3 primary-window reuse hook loaded before SDL initialization.");
    }

    public static void prepareRendererEnvironment(Context context, boolean lwjgl3, boolean sdl3) {
        String markerStatus = clearSodiumPojavMarkers();
        android.util.Log.i("LiteJavaLauncher", markerStatus);
        File tempDir = new File(context.getCacheDir(), "jvm-tmp");
        if (!tempDir.isDirectory() && !tempDir.mkdirs()) {
            throw new IllegalStateException("تعذر إنشاء مجلد Java المؤقت: " + tempDir);
        }
        if (sdl3) {
            loadSdlWindowHook();
            setSdl3RendererEnvironment(tempDir);
            return;
        }
        setGl4esEnv(context, tempDir, lwjgl3);
        if (lwjgl3) {
            try {
                Class.forName("org.lwjgl.glfw.CallbackBridge", true,
                        JvmBridge.class.getClassLoader());
            } catch (ClassNotFoundException error) {
                throw new IllegalStateException("تعذر تحميل جسر PojavExec الخاص بأندرويد", error);
            }
        }
    }

    private static void setSdl3RendererEnvironment(File tempDir) {
        try {
            android.system.Os.setenv("TMPDIR", tempDir.getAbsolutePath(), true);
            android.system.Os.setenv("LITEJAVA_SDL3", "1", true);
            android.system.Os.setenv("LITEJAVA_SDL_REUSE_WINDOW", "1", true);
            android.system.Os.unsetenv("AMETHYST_RENDERER");
            android.system.Os.unsetenv("POJAV_NATIVEDIR");
            android.system.Os.unsetenv("LITEJAVA_LIBGL");
            android.system.Os.unsetenv("LIBGL_ES");
            android.system.Os.unsetenv("LIBGL_GL");
            android.system.Os.unsetenv("LIBGL_MIPMAP");
            android.util.Log.i("LiteJavaRenderer",
                    "SDL3 path selected: primary Android window reuse enabled; no GLFW/PojavExec.");
        } catch (Exception error) {
            throw new IllegalStateException("تعذر تهيئة بيئة SDL3: " + error.getMessage(), error);
        }
    }

    /** Selects PojavExec GLES3 for LWJGL3, or the legacy GL4ES GLES2 path for LWJGL2. */
    private static void setGl4esEnv(Context context, File tempDir, boolean lwjgl3) {
        try {
            android.system.Os.setenv("TMPDIR", tempDir.getAbsolutePath(), true);
            if (lwjgl3) {
                android.system.Os.setenv("AMETHYST_RENDERER", "opengles3", true);
                android.system.Os.setenv("POJAV_NATIVEDIR",
                        context.getApplicationInfo().nativeLibraryDir, true);
                android.system.Os.setenv("LIBGL_ES", "3", true);
                android.system.Os.setenv("LIBGL_GL", "21", true);
                // Preserve Minecraft's own mipmaps. GL4ES value 3 disables all mipmap use,
                // which can cause texture shimmer and unstable sharpness during camera movement.
                android.system.Os.setenv("LIBGL_MIPMAP", "0", true);
                android.util.Log.i("LiteJavaRenderer",
                        "LWJGL3 texture profile: LIBGL_MIPMAP=0 (Minecraft mipmaps preserved)");
                android.system.Os.setenv("LIBGL_NOERROR", "1", true);
                android.system.Os.setenv("LIBGL_NORMALIZE", "1", true);
                android.system.Os.setenv("LIBGL_NOINTOVLHACK", "1", true);
            } else {
                // Do not leave PojavExec's GLES3 renderer selected for old LWJGL2 games.
                android.system.Os.unsetenv("AMETHYST_RENDERER");
                android.system.Os.unsetenv("POJAV_NATIVEDIR");
                android.system.Os.setenv("LIBGL_ES", "2", true);
                android.system.Os.setenv("LIBGL_GL", "21", true);
                android.system.Os.setenv("LIBGL_MIPMAP", "0", true);
                android.system.Os.setenv("LIBGL_NOERROR", "1", true);
                android.system.Os.setenv("LIBGL_NORMALIZE", "1", true);
                android.system.Os.setenv("LIBGL_NOINTOVLHACK", "1", true);
            }
        } catch (Exception e) {
            android.util.Log.w("LiteJavaLauncher", "Renderer environment failed: " + e);
        }
    }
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
                                          String mainClass, String args, String logPath, int ramMb, String tempDir, String gameDir, String nativeLibDir);

    private static void appendLaunchLog(File log, String message) throws Exception {
        writeLaunchLogFile(log, message);
        File profileLog = profileLaunchLogFile;
        if (profileLog != null && !profileLog.equals(log)) {
            rotateLaunchLogFile(profileLog, 2L * 1024L * 1024L, 2);
            writeLaunchLogFile(profileLog, message);
        }
    }

    private static void writeLaunchLogFile(File log, String message) throws Exception {
        File parent = log.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IllegalStateException("تعذر إنشاء مجلد السجل: " + parent);
        }
        try (OutputStreamWriter writer =
                     new OutputStreamWriter(new FileOutputStream(log, true), "UTF-8")) {
            writer.write("[" + System.currentTimeMillis() + "] " + message + "\n");
            writer.flush();
        }
    }

    private static void rotateLaunchLogFile(File log, long maxBytes, int backups) {
        if (log == null || !log.isFile() || log.length() < maxBytes) return;
        File parent = log.getParentFile();
        if (parent == null) return;
        for (int index = backups; index >= 1; index--) {
            File source = index == 1 ? log : new File(parent, log.getName() + "." + (index - 1));
            File target = new File(parent, log.getName() + "." + index);
            if (target.exists() && !target.delete()) continue;
            if (source.exists()) source.renameTo(target);
        }
    }

    private static String launchFailure(File log, String message) {
        try {
            appendLaunchLog(log, "FAIL: " + message);
        } catch (Throwable e) {
            android.util.Log.e("LiteJavaLauncher", message, e);
        }
        return "JVM: " + message;
    }

    private static void appendLaunchThrowable(File log, String stage, Throwable error) {
        java.io.StringWriter buffer = new java.io.StringWriter();
        error.printStackTrace(new java.io.PrintWriter(buffer));
        try {
            appendLaunchLog(log, "EXCEPTION at " + stage + ": " + error);
            appendLaunchLog(log, buffer.toString());
        } catch (Throwable e) {
            android.util.Log.e("LiteJavaLauncher", "Log write failed", e);
            android.util.Log.e("LiteJavaLauncher", "Launch failed at " + stage, error);
        }
    }

    /** Runs once per app session and records failures before and after JVM startup. */
    public static synchronized String startFromRuntime(Context context, int javaVersion,
                                                             String versionId, int ramMb,
                                                             int displayWidth, int displayHeight,
                                                             String instanceId, String offlinePlayerName) {
        if (attempted) return "JVM: سبق تشغيله في هذه الجلسة.";
        attempted = true;
        profileLaunchLogFile = null;

        File log = new File(android.os.Environment.getExternalStorageDirectory(),
                "LiteJavaLauncher/jvm.log");
        String previous = tail(log, 8);
        String stage = "initialize-log";

        try {
            File parent = log.getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                return "JVM: تعذر إنشاء مجلد السجل: " + parent;
            }
            try (OutputStreamWriter w =
                         new OutputStreamWriter(new FileOutputStream(log, false), "UTF-8")) {
                w.write("=== LiteJava launch attempt ===\n");
                w.write("timestamp_ms=" + System.currentTimeMillis() + "\n");
                w.write("version_id=" + versionId + "\n");
                w.write("profile_id=" + (instanceId == null ? "" : instanceId) + "\n");
                w.write("java_version=" + javaVersion + "\n");
                w.write("ram_mb=" + ramMb + "\n");
                w.write("surface_width=" + displayWidth + "\n");
                w.write("surface_height=" + displayHeight + "\n");
                w.write("stage=initialize-log\n");
                w.flush();
            }

            appendLaunchLog(log, "START: launch request");
            appendLaunchLog(log, clearSodiumPojavMarkers());
            installCrashLog(log.getAbsolutePath());
            appendLaunchLog(log, "NATIVE crash handler installed: " + log.getAbsolutePath());
            stage = "push-focus";
            appendLaunchLog(log, "BEGIN: " + stage);
            pushFocusIn();
            appendLaunchLog(log, "END: " + stage);

            File data = new File(context.getFilesDir(), "LiteJavaLauncherData");
            File root = new File(data, "runtimes/java" + javaVersion + "-arm64");

            stage = "find-libjvm";
            appendLaunchLog(log, "BEGIN: " + stage + " root=" + root.getAbsolutePath());
            File libjvm = root.isDirectory() ? findFile(root, "libjvm.so", 0) : null;
            if (libjvm == null) {
                return launchFailure(log, "لم يُعثر على libjvm.so داخل " + root);
            }
            // libjvm.so is <javaHome>/lib/<arch>/server/libjvm.so; include all four parent levels.
            // Runtime layouts differ: Java 8 uses lib/aarch64/server/libjvm.so,
            // while Java 17+ uses lib/server/libjvm.so. Resolve the actual JDK root.
            File serverDir = libjvm.getParentFile();
            File archOrLibDir = serverDir == null ? null : serverDir.getParentFile();
            File libDir = archOrLibDir != null && "aarch64".equals(archOrLibDir.getName())
                    ? archOrLibDir.getParentFile() : archOrLibDir;
            File javaHome = libDir == null ? null : libDir.getParentFile();
            if (javaHome == null || !new File(javaHome, "lib").isDirectory()) {
                return launchFailure(log, "تعذر تحديد مجلد Java الرئيسي من مسار libjvm.so: " + libjvm);
            }
            appendLaunchLog(log, "END: " + stage + " libjvm=" + libjvm);
            appendLaunchLog(log, "java_home=" + javaHome);

            File storageRoot = android.os.Environment.getExternalStorageDirectory().getCanonicalFile();
            File requestedLauncherRoot = new File(storageRoot, "LiteJavaLauncher").getAbsoluteFile();
            File launcherRoot = requestedLauncherRoot.getCanonicalFile();
            if (!requestedLauncherRoot.equals(launcherRoot)
                    || !launcherRoot.getParentFile().equals(storageRoot)) {
                return launchFailure(log, "مسار بيانات LiteJavaLauncher غير آمن.");
            }

            File requestedGameDir = new File(launcherRoot, "game").getAbsoluteFile();
            File gameDir = requestedGameDir.getCanonicalFile();
            if (!requestedGameDir.equals(gameDir) || !gameDir.getParentFile().equals(launcherRoot)) {
                return launchFailure(log, "مجلد ملفات Minecraft المشترك غير آمن.");
            }
            if (instanceId == null || !instanceId.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,63}")) {
                return launchFailure(log, "معرّف البروفايل غير صالح.");
            }

            File requestedInstancesRoot = new File(launcherRoot, "instances").getAbsoluteFile();
            File instancesRoot = requestedInstancesRoot.getCanonicalFile();
            if (!requestedInstancesRoot.equals(instancesRoot)
                    || !instancesRoot.getParentFile().equals(launcherRoot)) {
                return launchFailure(log, "مجلد البروفايلات الرئيسي غير آمن.");
            }

            File requestedProfileRoot = new File(instancesRoot, instanceId).getAbsoluteFile();
            File profileRoot = requestedProfileRoot.getCanonicalFile();
            if (!requestedProfileRoot.equals(profileRoot)
                    || !profileRoot.getParentFile().equals(instancesRoot)
                    || !profileRoot.isDirectory()) {
                return launchFailure(log, "جذر البروفايل غير موجود أو غير آمن: " + instanceId);
            }
            File metadataFile = new File(profileRoot, "instance.json");
            if (!metadataFile.isFile()
                    || !metadataFile.getAbsoluteFile().equals(metadataFile.getCanonicalFile())
                    || metadataFile.length() > 64 * 1024) {
                return launchFailure(log, "ملف بيانات البروفايل غير موجود أو غير آمن.");
            }
            JSONObject profileMetadata = new JSONObject(readAll(metadataFile));
            if (!instanceId.equals(profileMetadata.optString("id", ""))) {
                return launchFailure(log, "معرّف البروفايل لا يطابق ملف بياناته.");
            }

            File requestedProfileGameDir = new File(profileRoot, ".minecraft").getAbsoluteFile();
            File profileGameDir = requestedProfileGameDir.getCanonicalFile();
            if (!requestedProfileGameDir.equals(profileGameDir)
                    || !profileGameDir.getParentFile().equals(profileRoot)
                    || !profileGameDir.isDirectory()) {
                return launchFailure(log, "مجلد بيانات اللعبة داخل البروفايل غير صالح.");
            }

            String[] profileGameFolders = {
                    "mods", "resourcepacks", "shaderpacks", "config", "saves",
                    "logs", "screenshots", "crash-reports"
            };
            for (String folderName : profileGameFolders) {
                File requestedFolder = new File(profileGameDir, folderName).getAbsoluteFile();
                File canonicalFolder = requestedFolder.getCanonicalFile();
                if (!requestedFolder.equals(canonicalFolder)
                        || !canonicalFolder.getParentFile().equals(profileGameDir)) {
                    return launchFailure(log, "مجلد " + folderName
                            + " داخل البروفايل يشير لمسار غير آمن.");
                }
                if (!canonicalFolder.isDirectory() && !canonicalFolder.mkdirs()) {
                    return launchFailure(log, "تعذر تجهيز مجلد " + folderName
                            + " داخل البروفايل.");
                }
            }

            File requestedProfileLogsDir = new File(profileGameDir, "logs").getAbsoluteFile();
            File profileLogsDir = requestedProfileLogsDir.getCanonicalFile();
            if (!requestedProfileLogsDir.equals(profileLogsDir)
                    || !profileLogsDir.getParentFile().equals(profileGameDir)) {
                return launchFailure(log, "مسار سجل البروفايل غير آمن.");
            }
            if (!profileLogsDir.isDirectory() && !profileLogsDir.mkdirs()) {
                return launchFailure(log, "تعذر إنشاء مجلد سجلات البروفايل: " + profileLogsDir);
            }
            File requestedProfileLog = new File(profileLogsDir, "launcher.log").getAbsoluteFile();
            File profileLog = requestedProfileLog.getCanonicalFile();
            if (!requestedProfileLog.equals(profileLog)) {
                if (!requestedProfileLog.delete()) {
                    return launchFailure(log, "تعذر إزالة رابط سجل البروفايل غير الآمن.");
                }
            }
            profileLaunchLogFile = requestedProfileLog;
            rotateLaunchLogFile(profileLaunchLogFile, 2L * 1024L * 1024L, 2);
            appendLaunchLog(log, "INSTANCE: id=" + instanceId + " gameDir=" + profileGameDir);
            if (versionId == null || !versionId.matches("[A-Za-z0-9._+-]{1,128}")) {
                return launchFailure(log, "معرّف إصدار Minecraft غير صالح.");
            }
            File requestedVersionsDir = new File(gameDir, "versions").getAbsoluteFile();
            File versionsDir = requestedVersionsDir.getCanonicalFile();
            if (!requestedVersionsDir.equals(versionsDir)
                    || versionsDir.getParentFile() == null
                    || !versionsDir.getParentFile().equals(gameDir)
                    || !versionsDir.isDirectory()) {
                return launchFailure(log, "مجلد إصدارات Minecraft غير موجود أو غير آمن.");
            }
            File versionDir;
            File versionMetadataFile;
            try {
                versionDir = safeVersionDirectory(versionsDir, versionId);
                versionMetadataFile = safeVersionFile(versionDir, versionId + ".json");
            } catch (IOException unsafeVersionPath) {
                return launchFailure(log, unsafeVersionPath.getMessage());
            }

            stage = "check-version-metadata";
            appendLaunchLog(log, "BEGIN: " + stage);
            if (!versionMetadataFile.isFile()) {
                return launchFailure(log, "الإصدار " + versionId
                        + " غير منزّل: " + versionMetadataFile);
            }
            appendLaunchLog(log, "END: " + stage);

            stage = "read-metadata";
            appendLaunchLog(log, "BEGIN: " + stage);
            String id = versionDir.getName();
            JSONObject rawMeta = new JSONObject(readAll(versionMetadataFile));
            ResolvedVersion resolvedVersion = resolveVersionMetadata(
                    versionsDir, id, rawMeta, 0,
                    new java.util.HashSet<String>());
            JSONObject meta = resolvedVersion.metadata;
            JSONObject clientMeta = resolvedVersion.clientMetadata;
            File clientVersionDir = resolvedVersion.clientVersionDir;
            String mainClass = meta.getString("mainClass");
            boolean lwjgl3 = usesLwjgl3(meta);
            boolean sdl3 = usesSdl3(meta);
            appendLaunchLog(log, "END: " + stage + " mainClass=" + mainClass
                    + " lwjgl3=" + lwjgl3 + " sdl3=" + sdl3);
            if (sdl3) {
                String declaredLwjgl = metadataLwjglVersion(meta);
                String declaredSdl = metadataSdlVersion(meta);
                if (!lwjgl3 || !isLwjgl343(declaredLwjgl) || !isLwjgl343(declaredSdl)) {
                    return launchFailure(log, id + " يحتاج حزمة Android المطابقة لـ LWJGL/SDL 3.4.3؛ "
                            + "metadata lwjgl=" + declaredLwjgl + " sdl=" + declaredSdl);
                }
                if (javaVersion != 25) {
                    return launchFailure(log, id + " يحتاج Java 25 حسب بيانات الإصدار؛ المحدد حالياً Java "
                            + javaVersion + ".");
                }
            } else if (lwjgl3) {
                String declaredLwjgl = metadataLwjglVersion(meta);
                if (requiresNewerAndroidLwjglBundle(declaredLwjgl)) {
                    return launchFailure(log, id + " يحتاج LWJGL " + declaredLwjgl
                            + "، لكن مسار Android GLFW الحالي هو 3.3.3. "
                            + "تم إيقاف التشغيل لتجنب خلط Java وNative غير متطابقين.");
                }
            }

            stage = "verify-client-main-jar";
            appendLaunchLog(log, "BEGIN: " + stage);
            String clientJarStatus = ensureClientMainJar(clientVersionDir, clientMeta,
                    clientMeta.optString("mainClass", mainClass));
            appendLaunchLog(log, "END: " + stage + " " + clientJarStatus);
            if (lwjgl3 && !sdl3) {
                stage = "initialize-pojavexec-android-bridge";
                appendLaunchLog(log, "BEGIN: " + stage);
                Class.forName("org.lwjgl.glfw.CallbackBridge", true,
                        JvmBridge.class.getClassLoader());
                appendLaunchLog(log, "END: " + stage
                        + " (Android ART registered before the game JVM)");
            } else if (sdl3) {
                appendLaunchLog(log, "SDL3: GLFW/PojavExec bridge intentionally skipped.");
            }
            String performanceStatus = applyWeakDeviceOptions(profileGameDir);
            appendLaunchLog(log, "PERFORMANCE: " + performanceStatus);
            String framePacingStatus = applyFramePacingOptions(context, profileGameDir);
            appendLaunchLog(log, "FRAME_PACING: " + framePacingStatus);
            if (sdl3) {
                String graphicsApiStatus = applySdl3GraphicsPreference(context, profileGameDir);
                appendLaunchLog(log, "GRAPHICS_API: " + graphicsApiStatus);
            }

            stage = "install-lwjgl";
            appendLaunchLog(log, "BEGIN: " + stage);
            String lwjglStatus = installLwjgl(context, new File(javaHome, "lib"), meta);
            appendLaunchLog(log, "END: " + stage + " " + lwjglStatus);
            File lwjglNativeProbe = new File(new File(javaHome, "lib"), "liblwjgl.so");
            appendLaunchLog(log, "LWJGL native probe: path=" + lwjglNativeProbe.getAbsolutePath()
                    + " exists=" + lwjglNativeProbe.isFile()
                    + " bytes=" + (lwjglNativeProbe.isFile() ? lwjglNativeProbe.length() : 0L));

            if (usesLwjgl3(meta) && !sdl3
                    && !new File(javaHome, "lib/libpojavexec.so").isFile()) {
                return launchFailure(log, id + " يحتاج libpojavexec.so (جسر PojavExec لأندرويد) داخل "
                        + javaHome + "/lib، ولم يتم تثبيته.");
            }

            if (!sdl3) {
                stage = "install-libgl";
                appendLaunchLog(log, "BEGIN: " + stage);
                installLibGl(context, new File(javaHome, "lib"));
                appendLaunchLog(log, "END: " + stage);
            } else {
                appendLaunchLog(log, "SDL3: legacy libGL.so extraction skipped; SDL/Vulkan owns presentation.");
            }

            stage = "ensure-jna-android";
            appendLaunchLog(log, "BEGIN: " + stage);
            String jnaStatus = ensureJnaAndroid(gameDir);
            File jnaFile = new File(new File(gameDir, "libraries"), JNA_ANDROID_PATH);
            appendLaunchLog(log, "END: " + stage + " " + jnaStatus
                    + " path=" + jnaFile.getAbsolutePath()
                    + " sha1=" + (jnaFile.isFile() ? sha1File(jnaFile) : "MISSING"));

            stage = "build-classpath";
            appendLaunchLog(log, "BEGIN: " + stage);
            List<File> bundledLwjgl = lwjgl3 && !sdl3
                    ? copyBundledLwjgl(context, gameDir) : new ArrayList<File>();
            appendLaunchLog(log, "LWJGL selection: minecraft=" + metadataLwjglVersion(meta)
                    + " SDL=" + metadataSdlVersion(meta)
                    + " Android native bundle=" + (sdl3 ? "SDL3/LWJGL-3.4.3" :
                        (lwjgl3 ? "GLFW/LWJGL-3.3.3" : "LWJGL2"))
                    + " bundledJars=" + bundledLwjgl.size());
            File inheritedClientJar = new File(clientVersionDir,
                    clientVersionDir.getName() + ".jar");
            String classpath = buildClasspath(gameDir, versionDir, inheritedClientJar,
                    meta, bundledLwjgl);
            File jnaGlobal = new File(new File(gameDir, "libraries"), JNA_ANDROID_PATH);
            File jnaVersion = new File(versionDir, "libs/" + JNA_ANDROID_PATH);
            if (lwjgl3 && !classpath.contains(jnaGlobal.getAbsolutePath())
                    && !classpath.contains(jnaVersion.getAbsolutePath())) {
                throw new IllegalStateException("JNA 5.13.0 missing from game classpath");
            }
            appendLaunchLog(log, "END: " + stage + " length=" + classpath.length());

            stage = "build-game-arguments";
            appendLaunchLog(log, "BEGIN: " + stage);
            String args = buildArgs(gameDir, profileGameDir, id, meta, lwjgl3, displayWidth, displayHeight, offlinePlayerName);
            String modLoader = profileMetadata.optString("loader", "vanilla")
                    .trim().toLowerCase(java.util.Locale.ROOT);
            if (modLoader.isEmpty() || "unknown".equals(modLoader)) {
                return launchFailure(log, "نوع اللودر في البروفايل غير معروف؛ تم إيقاف التشغيل لحماية ملفات المودات.");
            }
            String minecraftVersion = meta.optString("inheritsFrom", "").trim();
            if (minecraftVersion.isEmpty()) minecraftVersion = id;
            File versionedModsDir = VersionedModsDirectory.resolve(
                    profileGameDir, minecraftVersion, modLoader);
            android.system.Os.setenv("LITEJAVA_MODS_DIR",
                    versionedModsDir.getAbsolutePath(), true);
            android.system.Os.setenv("LITEJAVA_MODS_LOADER", modLoader, true);
            appendLaunchLog(log, "MODS_DIRECTORY: mc=" + minecraftVersion + " loader="
                    + modLoader + " path=" + versionedModsDir.getAbsolutePath());
            appendLaunchLog(log, "END: " + stage + " chars=" + args.length());
            appendLaunchLog(log, "DISPLAY_ARGUMENTS: lwjgl3=" + lwjgl3
                    + " surface=" + displayWidth + "x" + displayHeight
                    + (("1.12.2".equals(id) && !lwjgl3)
                        ? " forced-Minecraft-size=" + displayWidth + "x" + displayHeight
                        : " unchanged"));

            stage = "prepare-temp-directory";
            appendLaunchLog(log, "BEGIN: " + stage);
            File tempDir = new File(context.getCacheDir(), "jvm-tmp");
            if (!tempDir.isDirectory() && !tempDir.mkdirs()) {
                throw new IllegalStateException("تعذر إنشاء مجلد Java المؤقت: " + tempDir);
            }
            appendLaunchLog(log, "END: " + stage);

            MemoryBudget memoryBudget = calculateMemoryBudget(context, ramMb);
            appendLaunchLog(log, "MEMORY: " + memoryBudget.toLogLine());

            stage = "start-jvm";
            appendLaunchLog(log, "BEGIN: " + stage + " nativeLibDir="
                    + context.getApplicationInfo().nativeLibraryDir);
            if (sdl3) setSdl3RendererEnvironment(tempDir);
            else setGl4esEnv(context, tempDir, lwjgl3);

            // Diagnostics are opt-in only. Clear any stale process value so normal
            // launches never inherit the VM watchdog or verbose LWJGL/GC logging.
            android.system.Os.unsetenv("LITEJAVA_DEBUG_DIAGNOSTICS");

            // Fabric Knot may define its own loader. Make the exact Android LWJGL
            // jars visible as system libraries so Knot and GLFW share one class loader.
            String fabricSystemLibraries = buildFabricSystemLibraries(
                    meta, mainClass, bundledLwjgl, sdl3);
            if (!fabricSystemLibraries.isEmpty()) {
                android.system.Os.setenv("LITEJAVA_FABRIC_SYSTEM_LIBRARIES",
                        fabricSystemLibraries, true);
                appendLaunchLog(log, "FABRIC_SYSTEM_LIBRARIES: enabled bundledJars="
                        + bundledLwjgl.size() + " paths=" + fabricSystemLibraries);
            } else {
                android.system.Os.unsetenv("LITEJAVA_FABRIC_SYSTEM_LIBRARIES");
                appendLaunchLog(log, "FABRIC_SYSTEM_LIBRARIES: not enabled (non-Fabric or SDL3 launch)");
            }
            String status = startJvm(javaHome.getAbsolutePath(), libjvm.getAbsolutePath(),
                    classpath, mainClass, args, log.getAbsolutePath(), memoryBudget.heapMb,
                    tempDir.getAbsolutePath(), gameDir.getAbsolutePath(),
                    context.getApplicationInfo().nativeLibraryDir);
            appendLaunchLog(log, "END: " + stage + " status=" + status);
            appendLaunchLog(log, "INFO: returning launch status without fixed delay");

            return "JVM: " + status + "\n" + lwjglStatus + "\n" + jnaStatus
                    + "\nالإصدار: " + id
                    + "\n--- سجل الجلسة السابقة ---\n" + previous
                    + "\n--- سجل هذه الجلسة ---\n" + tail(log, 30);
        } catch (Throwable t) {
            appendLaunchThrowable(log, stage, t);
            return "JVM: فشل في المرحلة " + stage + ": " + t
                    + "\n--- سجل الجلسة السابقة ---\n" + previous
                    + "\n--- سجل هذه الجلسة ---\n" + tail(log, 40);
        }
    }

    private static final class MemoryBudget {
        final int requestedMb;
        final int heapMb;
        final int availableMb;
        final int totalMb;
        final boolean lowMemory;

        MemoryBudget(int requestedMb, int heapMb, int availableMb, int totalMb,
                     boolean lowMemory) {
            this.requestedMb = requestedMb;
            this.heapMb = heapMb;
            this.availableMb = availableMb;
            this.totalMb = totalMb;
            this.lowMemory = lowMemory;
        }

        String toLogLine() {
            return "requested=" + requestedMb + "MB effective-Xmx=" + heapMb
                    + "MB available=" + availableMb + "MB total=" + totalMb
                    + "MB lowMemory=" + lowMemory + " policy=slider-exact";
        }
    }

    /**
     * Keeps -Xmx aligned with the selected RAM slider. The total-RAM cap mirrors the slider;
     * current available memory is logged for diagnosis but does not silently lower the selection.
     */
    private static MemoryBudget calculateMemoryBudget(Context context, int requestedMb) {
        ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
        ActivityManager manager =
                (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        if (manager != null) manager.getMemoryInfo(info);

        int totalMb = (int) Math.max(512L, info.totalMem / (1024L * 1024L));
        int availableMb = (int) Math.max(0L, info.availMem / (1024L * 1024L));
        // Match MainActivity.ramMaxMb(): the selected slider value is the actual -Xmx.
        // Available memory is recorded for diagnostics, but never silently shrinks the user's choice.
        int totalCapMb = (int) (totalMb * 0.55f);
        int maximumMb = Math.max(512, (Math.min(2048, totalCapMb) / 64) * 64);

        int requested = requestedMb < 512
                ? (totalMb >= 2560 ? 1024 : 768) : requestedMb;
        int effective = Math.max(512, Math.min(requested, maximumMb));
        effective = (effective / 64) * 64;
        return new MemoryBudget(requested, effective, availableMb, totalMb,
                info.lowMemory);
    }

    private static File safeProfileGameFile(File gameDir, String fileName) throws IOException {
        if (gameDir == null || fileName == null
                || !fileName.matches("[A-Za-z0-9._-]{1,128}")
                || ".".equals(fileName) || "..".equals(fileName)) {
            throw new IOException("اسم ملف البروفايل غير صالح.");
        }
        File absoluteGameDir = gameDir.getAbsoluteFile();
        File canonicalGameDir = gameDir.getCanonicalFile();
        if (!absoluteGameDir.equals(canonicalGameDir) || !canonicalGameDir.isDirectory()) {
            throw new IOException("مجلد اللعبة الخاص بالبروفايل غير آمن.");
        }
        File requested = new File(canonicalGameDir, fileName).getAbsoluteFile();
        File canonical = requested.getCanonicalFile();
        if (!requested.equals(canonical) || canonical.getParentFile() == null
                || !canonical.getParentFile().equals(canonicalGameDir)) {
            throw new IOException("ملف " + fileName + " يشير لمسار خارج البروفايل أو رابط رمزي.");
        }
        return requested;
    }

    /** Writes one profile-local file through a synced temporary file and atomic rename. */
    private static void writeProfileFileAtomically(File gameDir, String fileName, String content)
            throws IOException {
        File target = safeProfileGameFile(gameDir, fileName);
        File temporary = safeProfileGameFile(gameDir, fileName + ".litejava-part");
        try (FileOutputStream output = new FileOutputStream(temporary, false)) {
            output.write(content.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            output.flush();
            output.getFD().sync();
        } catch (IOException writeError) {
            if (temporary.exists() && temporary.equals(temporary.getCanonicalFile())
                    && !temporary.delete()) {
                writeError.addSuppressed(new IOException("تعذر حذف الملف المؤقت: " + temporary.getName()));
            }
            throw writeError;
        }
        try {
            safeProfileGameFile(gameDir, fileName);
            safeProfileGameFile(gameDir, fileName + ".litejava-part");
            android.system.Os.rename(temporary.getAbsolutePath(), target.getAbsolutePath());
        } catch (android.system.ErrnoException renameError) {
            if (temporary.exists() && temporary.equals(temporary.getCanonicalFile())
                    && !temporary.delete()) {
                renameError.addSuppressed(new IOException("تعذر حذف الملف المؤقت: " + temporary.getName()));
            }
            throw new IOException("تعذر حفظ ملف البروفايل بصورة ذرّية: " + fileName,
                    renameError);
        } catch (IOException validationError) {
            if (temporary.exists() && temporary.equals(temporary.getCanonicalFile())) {
                temporary.delete();
            }
            throw validationError;
        }
    }

    /**
     * Applies conservative chunk/render defaults once. Existing unrelated options are preserved,
     * and a marker prevents later launches from overwriting the player's settings.
     */
    private static String applyWeakDeviceOptions(File gameDir) throws Exception {
        if (!gameDir.isDirectory() && !gameDir.mkdirs()) {
            throw new IllegalStateException("تعذر إنشاء مجلد اللعبة لضبط الأداء: " + gameDir);
        }
        File marker = safeProfileGameFile(gameDir, ".litejava-performance-applied-v1");
        if (marker.isFile()) return "إعدادات الأداء مطبقة مسبقاً؛ لم يتم تغيير إعدادات اللاعب.";

        File options = safeProfileGameFile(gameDir, "options.txt");
        List<String> lines = new ArrayList<>();
        if (options.isFile()) {
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(new FileInputStream(options), "UTF-8"))) {
                String line;
                while ((line = reader.readLine()) != null) lines.add(line);
            }
        }

        String[][] settings = {
                {"renderDistance", "4"},
                {"simulationDistance", "4"},
                {"maxFps", "45"},
                {"graphics", "0"},
                {"fancyGraphics", "false"},
                {"cloudStatus", "0"},
                {"clouds", "false"},
                {"particles", "1"},
                {"biomeBlendRadius", "0"},
                {"entityDistanceScaling", "0.5"},
                {"mipmapLevels", "0"},
                {"ao", "0"},
                {"enableVsync", "false"},
                {"entityShadows", "false"}
        };
        boolean[] written = new boolean[settings.length];
        List<String> output = new ArrayList<>();
        for (String line : lines) {
            int separator = line.indexOf(':');
            if (separator > 0) {
                String key = line.substring(0, separator);
                int match = -1;
                for (int i = 0; i < settings.length; i++) {
                    if (settings[i][0].equals(key)) {
                        match = i;
                        break;
                    }
                }
                if (match >= 0) {
                    if (!written[match]) {
                        output.add(settings[match][0] + ":" + settings[match][1]);
                        written[match] = true;
                    }
                    continue;
                }
            }
            output.add(line);
        }
        for (int i = 0; i < settings.length; i++) {
            if (!written[i]) output.add(settings[i][0] + ":" + settings[i][1]);
        }

        StringBuilder optionText = new StringBuilder();
        for (String line : output) optionText.append(line).append('\n');
        writeProfileFileAtomically(gameDir, "options.txt", optionText.toString());
        writeProfileFileAtomically(gameDir, ".litejava-performance-applied-v1", "applied\n");
        return "تم ضبط مسافة الرؤية إلى 4 وتقليل المؤثرات ومعدل الإطارات إلى 45 مرة واحدة.";
    }

    private static JSONObject readProfileSettings(File gameDir) {
        try {
            File profileRoot = gameDir.getParentFile();
            File metadata = profileRoot == null ? null : new File(profileRoot, "instance.json");
            if (metadata == null || !metadata.isFile() || metadata.length() > 65536) {
                return new JSONObject();
            }
            try (InputStream input = new FileInputStream(metadata)) {
                byte[] data = new byte[(int) metadata.length()];
                int offset = 0;
                while (offset < data.length) {
                    int count = input.read(data, offset, data.length - offset);
                    if (count < 0) break;
                    offset += count;
                }
                if (offset != data.length) return new JSONObject();
                JSONObject root = new JSONObject(new String(data, java.nio.charset.StandardCharsets.UTF_8));
                JSONObject settings = root.optJSONObject("settings");
                return settings == null ? new JSONObject() : settings;
            }
        } catch (Exception ignored) {
            return new JSONObject();
        }
    }

    /**
     * Applies the launcher's graphics API preference for Minecraft versions that support it.
     * Auto prefers Vulkan only when Android advertises the Vulkan 1.2 feature level;
     * explicit OpenGL/Vulkan selections are preserved as user preferences.
     */
    private static String applySdl3GraphicsPreference(Context context, File gameDir)
            throws Exception {
        JSONObject profileSettings = readProfileSettings(gameDir);
        String requested = profileSettings.optString("graphicsApi",
                context.getSharedPreferences("launcher_prefs", Context.MODE_PRIVATE)
                        .getString("graphics_api_preference", "auto"));
        if (!"auto".equals(requested)
                && !"opengl".equals(requested)
                && !"vulkan".equals(requested)) {
            requested = "auto";
        }

        int vulkanVersion = 0;
        android.content.pm.FeatureInfo[] features =
                context.getPackageManager().getSystemAvailableFeatures();
        if (features != null) {
            for (android.content.pm.FeatureInfo feature : features) {
                if ("android.hardware.vulkan.version".equals(feature.name)) {
                    vulkanVersion = feature.version;
                    break;
                }
            }
        }
        int vulkan12 = (1 << 22) | (2 << 12);
        boolean supportsVulkan12 = vulkanVersion >= vulkan12;
        String preference = "auto".equals(requested)
                ? (supportsVulkan12 ? "default" : "opengl")
                : requested;

        if (!gameDir.isDirectory() && !gameDir.mkdirs()) {
            throw new IllegalStateException("تعذر إنشاء مجلد اللعبة لإعداد Graphics API: " + gameDir);
        }
        File options = safeProfileGameFile(gameDir, "options.txt");
        List<String> lines = new ArrayList<>();
        if (options.isFile()) {
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(new FileInputStream(options), "UTF-8"))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (!line.startsWith("preferredGraphicsBackend:")) {
                        lines.add(line);
                    }
                }
            }
        }
        String optionLine = "preferredGraphicsBackend:\"" + preference + "\"";
        lines.add(optionLine);
        StringBuilder optionText = new StringBuilder();
        for (String line : lines) optionText.append(line).append('\n');
        writeProfileFileAtomically(gameDir, "options.txt", optionText.toString());

        return "requested=" + requested + " applied=" + preference
                + " optionLine=" + optionLine
                + " Vulkan feature version=0x" + Integer.toHexString(vulkanVersion)
                + " supportsVulkan12=" + supportsVulkan12;
    }

    /**
     * Writes the launcher's frame-pacing choice on every launch. Minecraft 1.20.1
     * reads maxFps and enableVsync from options.txt; GLFW/EGL already forwards
     * the requested swap interval, so a second native limiter would conflict.
     */
    private static String applyFramePacingOptions(Context context, File gameDir)
            throws Exception {
        JSONObject profileSettings = readProfileSettings(gameDir);
        int requestedFps = profileSettings.optInt("fpsLimit",
                context.getSharedPreferences("launcher_prefs", Context.MODE_PRIVATE)
                        .getInt("fps_limit", 45));
        int[] supportedFps = {30, 45, 60, 90, 120, 260};
        boolean supported = false;
        for (int value : supportedFps) {
            if (value == requestedFps) {
                supported = true;
                break;
            }
        }
        if (!supported) requestedFps = 45;

        boolean vsync = profileSettings.optBoolean("fpsVsync",
                context.getSharedPreferences("launcher_prefs", Context.MODE_PRIVATE)
                        .getBoolean("fps_vsync", false));
        // Let VSync be the only limiter when selected; 260 is Minecraft's Unlimited value.
        int effectiveFps = vsync ? 260 : requestedFps;

        if (!gameDir.isDirectory() && !gameDir.mkdirs()) {
            throw new IllegalStateException("تعذر إنشاء مجلد اللعبة لإعداد FPS: " + gameDir);
        }
        File options = safeProfileGameFile(gameDir, "options.txt");
        List<String> lines = new ArrayList<>();
        if (options.isFile()) {
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(new FileInputStream(options), "UTF-8"))) {
                String line;
                while ((line = reader.readLine()) != null) lines.add(line);
            }
        }

        String[][] settings = {
                {"maxFps", String.valueOf(effectiveFps)},
                {"enableVsync", String.valueOf(vsync)}
        };
        boolean[] written = new boolean[settings.length];
        List<String> output = new ArrayList<>();
        for (String line : lines) {
            int separator = line.indexOf(':');
            int match = -1;
            if (separator > 0) {
                String key = line.substring(0, separator);
                for (int i = 0; i < settings.length; i++) {
                    if (settings[i][0].equals(key)) {
                        match = i;
                        break;
                    }
                }
            }
            if (match >= 0) {
                if (!written[match]) {
                    output.add(settings[match][0] + ":" + settings[match][1]);
                    written[match] = true;
                }
            } else {
                output.add(line);
            }
        }
        for (int i = 0; i < settings.length; i++) {
            if (!written[i]) output.add(settings[i][0] + ":" + settings[i][1]);
        }

        StringBuilder optionText = new StringBuilder();
        for (String line : output) optionText.append(line).append('\n');
        writeProfileFileAtomically(gameDir, "options.txt", optionText.toString());
        return "requested=" + requestedFps + " effective=" + effectiveFps
                + " enableVsync=" + vsync + " (Minecraft options.txt)";
    }

    private static File safeVersionDirectory(File versionsDir, String versionId)
            throws IOException {
        if (versionsDir == null || versionId == null
                || !versionId.matches("[A-Za-z0-9._+-]{1,128}")) {
            throw new IOException("معرّف مجلد الإصدار غير صالح.");
        }
        File canonicalVersions = versionsDir.getCanonicalFile();
        if (!versionsDir.getAbsoluteFile().equals(canonicalVersions)
                || !canonicalVersions.isDirectory()) {
            throw new IOException("مجلد إصدارات Minecraft غير موجود أو غير آمن.");
        }
        File requested = new File(canonicalVersions, versionId).getAbsoluteFile();
        File canonical = requested.getCanonicalFile();
        if (!requested.equals(canonical) || canonical.getParentFile() == null
                || !canonical.getParentFile().equals(canonicalVersions)
                || !canonical.isDirectory()) {
            throw new IOException("مجلد الإصدار " + versionId + " غير موجود أو يحتوي على رابط رمزي.");
        }
        return canonical;
    }

    private static File safeVersionFile(File versionDir, String fileName)
            throws IOException {
        if (versionDir == null || fileName == null
                || !fileName.matches("[A-Za-z0-9._+-]{1,180}")
                || ".".equals(fileName) || "..".equals(fileName)) {
            throw new IOException("اسم ملف بيانات الإصدار غير صالح.");
        }
        File canonicalDir = versionDir.getCanonicalFile();
        if (!versionDir.getAbsoluteFile().equals(canonicalDir) || !canonicalDir.isDirectory()) {
            throw new IOException("مجلد ملف الإصدار غير آمن.");
        }
        File requested = new File(canonicalDir, fileName).getAbsoluteFile();
        File canonical = requested.getCanonicalFile();
        if (!requested.equals(canonical) || canonical.getParentFile() == null
                || !canonical.getParentFile().equals(canonicalDir)) {
            throw new IOException("ملف الإصدار " + fileName + " يشير إلى مسار غير آمن.");
        }
        return requested;
    }

    private static final class ResolvedVersion {
        final JSONObject metadata;
        final JSONObject clientMetadata;
        final File clientVersionDir;

        ResolvedVersion(JSONObject metadata, JSONObject clientMetadata, File clientVersionDir) {
            this.metadata = metadata;
            this.clientMetadata = clientMetadata;
            this.clientVersionDir = clientVersionDir;
        }
    }

    /**
     * Resolves launcher-profile inheritance (Fabric -> vanilla) while keeping the
     * loader main class and prioritizing loader libraries over parent libraries.
     */
    private static ResolvedVersion resolveVersionMetadata(File versionsDir, String versionId,
            JSONObject current, int depth, java.util.Set<String> visited) throws Exception {
        if (depth > 8 || versionId == null
                || !versionId.matches("[A-Za-z0-9._+-]{1,128}")) {
            throw new IllegalStateException("سلسلة توريث إصدارات Minecraft غير صالحة.");
        }
        if (!visited.add(versionId)) {
            throw new IllegalStateException("تم اكتشاف حلقة في inheritsFrom عند " + versionId);
        }

        File currentVersionDir = safeVersionDirectory(versionsDir, versionId);
        JSONObject downloads = current.optJSONObject("downloads");
        if (downloads != null && downloads.optJSONObject("client") != null) {
            return new ResolvedVersion(current, current, currentVersionDir);
        }

        String parentId = current.optString("inheritsFrom", "");
        if (parentId.isEmpty() || !parentId.matches("[A-Za-z0-9._+-]{1,128}")) {
            throw new IllegalStateException("بيانات الإصدار لا تحتوي على downloads.client أو inheritsFrom صالح.");
        }
        File parentDir = safeVersionDirectory(versionsDir, parentId);
        File parentFile = safeVersionFile(parentDir, parentId + ".json");
        if (!parentFile.isFile()) {
            throw new IllegalStateException("الإصدار الأب " + parentId + " غير مثبت: " + parentFile);
        }
        JSONObject parent = new JSONObject(readAll(parentFile));
        if (!parentId.equals(parent.optString("id", ""))) {
            throw new IllegalStateException("معرّف ملف الإصدار الأب لا يطابق اسمه: " + parentId);
        }
        ResolvedVersion resolvedParent = resolveVersionMetadata(
                versionsDir, parentId, parent, depth + 1, visited);
        JSONObject merged = mergeVersionMetadata(resolvedParent.metadata, current);
        return new ResolvedVersion(merged, resolvedParent.clientMetadata,
                resolvedParent.clientVersionDir);
    }

    private static JSONObject mergeVersionMetadata(JSONObject parent, JSONObject child)
            throws Exception {
        JSONObject merged = new JSONObject(parent.toString());
        java.util.Iterator<String> keys = child.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            if ("libraries".equals(key) || "arguments".equals(key)) continue;
            merged.put(key, child.get(key));
        }

        JSONArray libraries = new JSONArray();
        java.util.Set<String> seenLibraries = new java.util.HashSet<>();
        appendLibraries(libraries, seenLibraries, child.optJSONArray("libraries"));
        appendLibraries(libraries, seenLibraries, parent.optJSONArray("libraries"));
        merged.put("libraries", libraries);

        JSONObject arguments = mergeArguments(parent.optJSONObject("arguments"),
                child.optJSONObject("arguments"));
        if (arguments.length() > 0) merged.put("arguments", arguments);
        return merged;
    }

    private static void appendLibraries(JSONArray output, java.util.Set<String> seen,
                                        JSONArray libraries) throws Exception {
        if (libraries == null) return;
        for (int i = 0; i < libraries.length(); i++) {
            JSONObject library = libraries.optJSONObject(i);
            if (library == null) continue;
            String name = library.optString("name", "");
            String key = name.isEmpty() ? library.toString() : name;
            if (seen.add(key)) output.put(library);
        }
    }

    private static JSONObject mergeArguments(JSONObject parent, JSONObject child)
            throws Exception {
        JSONObject merged = parent == null ? new JSONObject() : new JSONObject(parent.toString());
        if (child == null) return merged;
        java.util.Iterator<String> keys = child.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            Object childValue = child.get(key);
            Object parentValue = merged.opt(key);
            if (childValue instanceof JSONArray) {
                JSONArray combined = new JSONArray();
                if (parentValue instanceof JSONArray) {
                    JSONArray parentArray = (JSONArray) parentValue;
                    for (int i = 0; i < parentArray.length(); i++) combined.put(parentArray.get(i));
                }
                JSONArray childArray = (JSONArray) childValue;
                for (int i = 0; i < childArray.length(); i++) combined.put(childArray.get(i));
                merged.put(key, combined);
            } else {
                merged.put(key, childValue);
            }
        }
        return merged;
    }

    /** True when the official version metadata selects LWJGL 3. */
    private static boolean usesLwjgl3(JSONObject meta) {
        JSONArray libraries = meta.optJSONArray("libraries");
        if (libraries == null) return false;
        for (int i = 0; i < libraries.length(); i++) {
            JSONObject lib = libraries.optJSONObject(i);
            if (lib != null && lib.optString("name", "").startsWith("org.lwjgl:lwjgl:3.")) return true;
        }
        return false;
    }

    /** True for Fabric Knot launches whose LWJGL classes must be visible to Knot's system loader. */
    private static boolean isFabricLaunch(JSONObject meta, String mainClass) {
        if (mainClass != null && mainClass.startsWith("net.fabricmc.loader.")) return true;
        JSONArray libraries = meta == null ? null : meta.optJSONArray("libraries");
        if (libraries == null) return false;
        for (int i = 0; i < libraries.length(); i++) {
            JSONObject library = libraries.optJSONObject(i);
            String name = library == null ? "" : library.optString("name", "");
            if (name.startsWith("net.fabricmc:fabric-loader:")) return true;
        }
        return false;
    }

    /** Minecraft 26.4 uses LWJGL's SDL backend rather than the legacy GLFW bridge. */
    private static boolean usesSdl3(JSONObject meta) {
        JSONArray libraries = meta.optJSONArray("libraries");
        if (libraries == null) return false;
        for (int i = 0; i < libraries.length(); i++) {
            JSONObject lib = libraries.optJSONObject(i);
            if (lib != null && lib.optString("name", "").startsWith("org.lwjgl:lwjgl-sdl:")) return true;
        }
        return false;
    }

    private static String metadataSdlVersion(JSONObject meta) {
        JSONArray libraries = meta.optJSONArray("libraries");
        if (libraries == null) return "not-found";
        for (int i = 0; i < libraries.length(); i++) {
            JSONObject library = libraries.optJSONObject(i);
            String name = library == null ? "" : library.optString("name", "");
            if (name.startsWith("org.lwjgl:lwjgl-sdl:")) {
                return name.substring("org.lwjgl:lwjgl-sdl:".length());
            }
        }
        return "not-found";
    }

    private static boolean isLwjgl343(String version) {
        return version != null && (version.equals("3.4.3") || version.startsWith("3.4.3-"));
    }

    private static boolean isArm64Elf(byte[] data) {
        return data != null && data.length >= 20
                && data[0] == 0x7f && data[1] == 'E' && data[2] == 'L' && data[3] == 'F'
                && data[4] == 2 && data[5] == 1
                && (data[18] & 0xff) == 183 && data[19] == 0;
    }

    /**
     * Streams one ZIP native entry to disk while validating its ELF64/ARM64 header.
     * Never buffers an entire .so in the launcher heap; some packaged native modules
     * are larger than the app's available Java heap on low-memory Android devices.
     */
    private static long copyArm64Elf(InputStream in, File target) throws java.io.IOException {
        byte[] header = new byte[20];
        int headerLength = 0;
        while (headerLength < header.length) {
            int count = in.read(header, headerLength, header.length - headerLength);
            if (count < 0) break;
            if (count == 0) continue;
            headerLength += count;
        }
        if (headerLength != header.length || !isArm64Elf(header)) {
            throw new java.io.IOException("المكتبة ليست ELF ARM64 صالحاً: " + target.getName());
        }

        long totalBytes = header.length;
        boolean complete = false;
        try {
            try (OutputStream out = new FileOutputStream(target)) {
                out.write(header);
                byte[] buffer = new byte[32768];
                int count;
                while ((count = in.read(buffer)) != -1) {
                    if (count == 0) continue;
                    out.write(buffer, 0, count);
                    totalBytes += count;
                }
            }
            complete = true;
            return totalBytes;
        } finally {
            if (!complete && target.exists()) {
                // Do not leave a truncated native library that a later launch may load.
                // A subsequent launch will report a clear install error if deletion fails.
                target.delete();
            }
        }
    }

    /** Installs the matched Android ARM64 JNI modules for the SDL/LWJGL 3.4.3 runtime. */
    private static String installSdl3LwjglNatives(Context context, File destDir) throws Exception {
        final String assetRoot = "lwjgl3/3.4.3/natives";
        String[] archives = context.getAssets().list(assetRoot);
        if (archives == null || archives.length == 0) {
            throw new IllegalStateException("أرشيفات LWJGL 3.4.3 ARM64 غير موجودة داخل APK");
        }
        if (!destDir.isDirectory() && !destDir.mkdirs()) {
            throw new IllegalStateException("تعذر إنشاء مجلد مكتبات Java: " + destDir);
        }
        File[] existing = destDir.listFiles();
        if (existing != null) {
            for (File file : existing) {
                String name = file.getName();
                boolean staleLwjgl = name.startsWith("liblwjgl") && name.endsWith(".so");
                boolean staleSdl3 = "libSDL3.so".equals(name);
                boolean staleShaderc = "libshaderc.so".equals(name)
                        || "libshaderc_shared.so".equals(name);
                if (file.isFile() && (staleLwjgl || staleSdl3 || staleShaderc)
                        && !file.delete()) {
                    throw new java.io.IOException("تعذر إزالة مكتبة LWJGL/SDL3/Shaderc القديمة: " + file);
                }
            }
        }
        java.util.Set<String> copied = new java.util.HashSet<>();
        for (String archive : archives) {
            if (!archive.endsWith(".jar")) continue;
            try (java.util.zip.ZipInputStream zip = new java.util.zip.ZipInputStream(
                    context.getAssets().open(assetRoot + "/" + archive))) {
                ZipEntry entry;
                while ((entry = zip.getNextEntry()) != null) {
                    if (entry.isDirectory() || !entry.getName().endsWith(".so")) continue;
                    String entryName = entry.getName();
                    String name = entryName.substring(entryName.lastIndexOf('/') + 1);
                    // SDL3 is shared with Android's SDLActivity bridge. Do not extract
                    // a second copy into javaHome/lib: duplicate copies have independent
                    // SDL_MainIsReady state, so SDL_SetMainReady could target the wrong one.
                    if ("libSDL3.so".equals(name)) {
                        android.util.Log.i("LiteJavaLWJGL",
                                "Using the single APK-packaged SDL3 library; skipped JRE duplicate.");
                        continue;
                    }
                    if (!name.matches("lib[A-Za-z0-9_+-]+\\.so")) {
                        throw new java.io.IOException("اسم مكتبة LWJGL غير صالح: " + entryName);
                    }
                    // The compatibility wrapper is the java.library.path entry
                    // "libshaderc.so". Keep the unmodified Android implementation
                    // under its SONAME so the wrapper can depend on it.
                    String installedName = "libshaderc.so".equals(name)
                            ? "libshaderc_shared.so" : name;
                    if (copied.contains(name)) {
                        throw new java.io.IOException("مكتبة native مكررة في أرشيفات LWJGL: " + name);
                    }
                    File nativeFile = new File(destDir, installedName);
                    long payloadBytes = copyArm64Elf(zip, nativeFile);
                    copied.add(name);
                    android.util.Log.i("LiteJavaLWJGL", "Installed 3.4.3 native: " + name
                            + (name.equals(installedName) ? "" : " -> " + installedName)
                            + " (" + payloadBytes + " bytes; streamed to disk)");
                }
            }
        }
        String[] required = {"liblwjgl.so", "liblwjgl_opengl.so", "liblwjgl_stb.so",
                "liblwjgl_vma.so", "libshaderc.so"};
        for (String name : required) {
            if (!copied.contains(name)) {
                throw new IllegalStateException("حزمة LWJGL 3.4.3 ناقصة: " + name);
            }
        }

        File shadercCompat = new File(context.getApplicationInfo().nativeLibraryDir,
                "liblitejava_shaderc_compat.so");
        if (!shadercCompat.isFile()) {
            throw new IllegalStateException("طبقة توافق Shaderc غير موجودة داخل APK: "
                    + shadercCompat);
        }
        try (InputStream in = new FileInputStream(shadercCompat);
             OutputStream out = new FileOutputStream(new File(destDir, "libshaderc.so"))) {
            byte[] buffer = new byte[32768];
            int count;
            while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
        }
        android.util.Log.i("LiteJavaLWJGL",
                "Installed shaderc ABI shim: libshaderc.so -> libshaderc_shared.so "
                + "(default max ID bound 0x3FFFFF preserved).");

        File shadercImplementation = new File(destDir, "libshaderc_shared.so");
        if (!shadercImplementation.isFile() || shadercImplementation.length() == 0L) {
            throw new IllegalStateException("مكتبة Shaderc الأصلية غير موجودة بعد تثبيت الحزمة");
        }

        File sdl3 = new File(context.getApplicationInfo().nativeLibraryDir, "libSDL3.so");
        if (!sdl3.isFile()
                || !sha1File(sdl3).equalsIgnoreCase("3d66e2d4d846eb88481e8c31ef430d19e026e9c8")) {
            throw new IllegalStateException("مكتبة SDL3 3.4.22 المطابقة غير موجودة أو SHA-1 غير صحيح داخل APK");
        }
        File openal = new File(context.getApplicationInfo().nativeLibraryDir, "libopenal.so");
        if (!openal.isFile()) {
            throw new IllegalStateException("مكتبة OpenAL ARM64 غير موجودة داخل APK");
        }
        try (InputStream in = new FileInputStream(openal);
             OutputStream out = new FileOutputStream(new File(destDir, "libopenal.so"))) {
            byte[] buffer = new byte[32768];
            int count;
            while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
        }
        return "LWJGL 3.4.3: تم تثبيت " + copied.size()
                + " مكتبة native ARM64؛ Shaderc ABI shim مثبت مع التنفيذ الأصلي؛ "
                + "SDL3 3.4.22 موحدة من APK، بالإضافة إلى libopenal.so.";
    }

    /** Copies liblwjgl.so out of the APK into the runtime's lib directory, where the JVM can find it. */
    private static String installLwjgl(Context context, File destDir, JSONObject meta) throws Exception {
        boolean lwjgl3 = usesLwjgl3(meta);
        if (usesSdl3(meta)) return installSdl3LwjglNatives(context, destDir);

        File target = new File(destDir, "liblwjgl.so");
        if (lwjgl3) {
            if (target.isFile() && !target.delete()) {
                throw new IllegalStateException("تعذر إزالة مكتبة LWJGL 2 القديمة: " + target);
            }
            String[] natives = context.getAssets().list("lwjgl3/natives/arm64-v8a");
            if (natives == null || natives.length == 0) {
                throw new IllegalStateException("مكتبات LWJGL 3 (arm64) غير موجودة داخل APK");
            }
            for (String name : natives) {
                try (InputStream in = context.getAssets().open("lwjgl3/natives/arm64-v8a/" + name);
                     OutputStream out = new FileOutputStream(new File(destDir, name))) {
                    byte[] buf = new byte[32768];
                    int n;
                    while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
                }
            }
            // LWJGL 3 uses the Android GLFW bridge, PojavExec, and NG-GL4ES.
            // PojavRendererInit in the bundled LWJGL 3.3.3 jar recognizes libng_gl4es.so.
            // Keep these libraries beside the JVM so java.library.path resolves them consistently.
            String[] packaged = {"libpojavexec.so", "libng_gl4es.so", "libopenal.so"};
            StringBuilder copied = new StringBuilder();
            for (String lib : packaged) {
                File src = new File(context.getApplicationInfo().nativeLibraryDir, lib);
                if (!src.isFile()) {
                    throw new IllegalStateException("مكتبة تشغيل مطلوبة غير موجودة داخل APK: " + lib);
                }
                try (InputStream in = new FileInputStream(src);
                     OutputStream out = new FileOutputStream(new File(destDir, lib))) {
                    byte[] buf = new byte[32768];
                    int n;
                    while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
                }
                copied.append(' ').append(lib);
            }
            return "LWJGL 3: تم تثبيت " + natives.length + " مكتبة أصلية (arm64)"
                    + " ومكتبات:" + copied + ".";
        }

        String apk = context.getApplicationInfo().sourceDir;
        try (ZipFile zip = new ZipFile(apk)) {
            ZipEntry entry = zip.getEntry("lib/arm64-v8a/liblwjgl2.so");
            if (entry == null) throw new IllegalStateException("liblwjgl2.so (LWJGL 2) غير موجود داخل APK");
            try (InputStream in = zip.getInputStream(entry);
                 OutputStream out = new FileOutputStream(target)) {
                byte[] buf = new byte[32768];
                int n;
                while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            }
            return "LWJGL 2: تم تثبيت المكتبة القديمة (" + target.length() + " بايت).";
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

    /** Copies an APK asset to a file if it is missing or has a different size. */
    private static File copyAssetJar(Context context, String asset, File target) throws Exception {
        File parent = target.getParentFile();
        if (!parent.isDirectory() && !parent.mkdirs()) {
            throw new IllegalStateException("تعذر إنشاء مجلد: " + parent);
        }
        long size;
        try (InputStream probe = context.getAssets().open(asset)) {
            size = probe.available();
        }
        if (target.isFile() && target.length() == size) return target;
        try (InputStream in = context.getAssets().open(asset);
             OutputStream out = new FileOutputStream(target)) {
            byte[] buf = new byte[32768];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        }
        return target;
    }

    /**
     * Installs a matched LWJGL 3.3.3 Java class set.
     * The core lwjgl.jar must precede Minecraft's metadata libraries so the
     * Java classes match the 3.3.3 ARM64 native libraries installed in javaHome/lib.
     */
    private static List<File> copyBundledLwjgl(Context context, File gameDir) throws Exception {
        String assetRoot = "lwjgl3";
        String[] assets = context.getAssets().list(assetRoot);
        if (assets == null || assets.length == 0) {
            throw new IllegalStateException("ملفات Java الخاصة بـ LWJGL 3 غير موجودة داخل APK");
        }

        java.util.Arrays.sort(assets);
        List<String> ordered = new ArrayList<>();
        if (java.util.Arrays.asList(assets).contains("lwjgl.jar")) {
            ordered.add("lwjgl.jar"); // Core version must match liblwjgl.so.
        }
        if (java.util.Arrays.asList(assets).contains("lwjgl-3.3.3-merged-modules.jar")) {
            ordered.add("lwjgl-3.3.3-merged-modules.jar");
        } else {
            throw new IllegalStateException("ملف LWJGL 3.3.3 merged-modules مفقود من APK");
        }
        for (String name : assets) {
            if (!name.endsWith(".jar")
                    || name.equals("lwjgl.jar")
                    || name.equals("lwjgl-3.3.3-merged-modules.jar")
                    || name.equals("lwjgl-lwjglx.jar")) {
                continue;
            }
            ordered.add(name);
        }
        if (!ordered.contains("lwjgl.jar")) {
            throw new IllegalStateException("ملف LWJGL core (lwjgl.jar) مفقود من APK");
        }

        File targetRoot = new File(new File(gameDir, "lwjgl3"), "3.3.3");
        List<File> result = new ArrayList<>();
        for (String name : ordered) {
            File target = copyAssetJar(context, assetRoot + "/" + name,
                    new File(targetRoot, name));
            result.add(target);
        }
        return result;
    }

    private static boolean requiresNewerAndroidLwjglBundle(String version) {
        if (version == null || version.isEmpty()) return false;
        String[] parts = version.split("[.-]");
        if (parts.length < 2) return false;
        try {
            int major = Integer.parseInt(parts[0]);
            int minor = Integer.parseInt(parts[1]);
            return major > 3 || (major == 3 && minor > 3);
        } catch (NumberFormatException ignored) {
            return false;
        }
    }

    private static String metadataLwjglVersion(JSONObject meta) {
        JSONArray libraries = meta.optJSONArray("libraries");
        if (libraries == null) return "unknown";
        for (int i = 0; i < libraries.length(); i++) {
            JSONObject library = libraries.optJSONObject(i);
            String name = library == null ? "" : library.optString("name", "");
            if (name.startsWith("org.lwjgl:lwjgl:")) return name.substring("org.lwjgl:lwjgl:".length());
        }
        return "not-found";
    }

    private static String buildClasspath(File gameDir, File versionDir, File clientJar,
                                         JSONObject meta, List<File> bundledLwjgl) throws Exception {
        StringBuilder cp = new StringBuilder();
        for (File jar : bundledLwjgl) {
            if (cp.length() > 0) cp.append(File.pathSeparator);
            cp.append(jar.getAbsolutePath());
        }

        boolean lwjgl3 = usesLwjgl3(meta);
        if (lwjgl3) {
            // The Android-compatible JNA jar is installed separately from Mojang metadata.
            // Prefer it over desktop JNA artifacts for the LWJGL3 Android runtime only.
            File androidJna = new File(new File(gameDir, "libraries"), JNA_ANDROID_PATH);
            if (!androidJna.isFile() || androidJna.length() == 0L) {
                throw new IllegalStateException("JNA Android 5.13.0 is missing: " + androidJna);
            }
            if (cp.length() > 0) cp.append(File.pathSeparator);
            cp.append(androidJna.getAbsolutePath());
        }

        JSONArray libs = meta.optJSONArray("libraries");
        File libsRoot = new File(gameDir, "libraries");

        if (libs != null) {
            for (int i = 0; i < libs.length(); i++) {
                JSONObject lib = libs.getJSONObject(i);
                String libraryName = lib.optString("name", "");
                // The bundled Android LWJGL jars are a complete, version-matched replacement.
                // Never mix Mojang desktop LWJGL artifacts (especially natives-linux/x64)
                // into this classpath. SDL3 has no bundledLwjgl list and remains unchanged.
                if (!bundledLwjgl.isEmpty() && libraryName.startsWith("org.lwjgl:")) continue;
                // Keep Mojang's JNA untouched for legacy LWJGL2 versions.
                // LWJGL3 uses the Android-compatible JNA jar inserted above.
                if (lwjgl3 && libraryName.startsWith("net.java.dev.jna:jna:")) continue;
                if (!allowedRule(lib.optJSONArray("rules"))) continue;

                LibraryResolver.Artifact artifact = LibraryResolver.resolve(lib);
                if (artifact == null) continue;

                String path = artifact.path;
                File global = new File(libsRoot, path);
                File own = new File(versionDir, "libs/" + path);
                String sha = artifact.sha1;
                File selected = null;

                if (sha == null || sha.isEmpty()) {
                    if (own.isFile()) selected = own;
                    else if (global.isFile()) selected = global;
                } else {
                    if (own.isFile() && sha1File(own).equalsIgnoreCase(sha)) {
                        selected = own;
                    } else if (global.isFile() && sha1File(global).equalsIgnoreCase(sha)) {
                        selected = global;
                    }
                }

                if (selected != null) {
                    File root = selected.equals(own) ? versionDir : libsRoot;
                    String rootPath = root.getCanonicalPath() + File.separator;
                    if (!selected.getCanonicalPath().startsWith(rootPath)) {
                        throw new IllegalStateException("مسار مكتبة خارج مجلدها: " + path);
                    }
                    if (cp.length() > 0) cp.append(File.pathSeparator);
                    cp.append(selected.getAbsolutePath());
                }
            }
        }
        if (clientJar == null || !clientJar.isFile()) {
            throw new IllegalStateException("Minecraft client JAR غير موجود: " + clientJar);
        }
        if (cp.length() > 0) cp.append(File.pathSeparator);
        cp.append(clientJar.getAbsolutePath());
        return cp.toString();
    }

    private static String buildFabricSystemLibraries(JSONObject meta, String mainClass,
                                                     List<File> bundledLwjgl, boolean sdl3) {
        if (sdl3 || bundledLwjgl == null || bundledLwjgl.isEmpty()
                || !isFabricLaunch(meta, mainClass)) return "";
        StringBuilder paths = new StringBuilder();
        for (File jar : bundledLwjgl) {
            if (jar == null || !jar.isFile()) continue;
            if (paths.length() > 0) paths.append(File.pathSeparator);
            paths.append(jar.getAbsolutePath());
        }
        return paths.toString();
    }

    private static String sha1File(File file) throws Exception {
        java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-1");
        try (InputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[32768];
            int n;
            while ((n = in.read(buffer)) != -1) digest.update(buffer, 0, n);
        }
        StringBuilder result = new StringBuilder();
        for (byte b : digest.digest()) result.append(String.format(java.util.Locale.ROOT, "%02x", b & 0xff));
        return result.toString();
    }

    private static boolean allowedRule(JSONArray rules) {
        return LibraryResolver.allowed(rules);
    }

    private static String buildArgs(File sharedGameDir, File profileGameDir, String versionId, JSONObject meta,
                                    boolean lwjgl3, int surfaceWidth, int surfaceHeight,
                                    String offlinePlayerName) throws Exception {
        JSONObject assetIndex = meta.optJSONObject("assetIndex");
        String assetsId = assetIndex == null ? "legacy" : assetIndex.optString("id", "legacy");

        java.util.Map<String, String> values = new java.util.HashMap<>();
        String playerName = offlinePlayerName != null && offlinePlayerName.matches("[A-Za-z0-9_]{3,16}")
                ? offlinePlayerName : "Player";
        String playerUuid = java.util.UUID.nameUUIDFromBytes(
                ("OfflinePlayer:" + playerName).getBytes(java.nio.charset.StandardCharsets.UTF_8))
                .toString().replace("-", "");
        values.put("auth_player_name", playerName);
        values.put("version_name", versionId);
        values.put("game_directory", profileGameDir.getAbsolutePath());
        values.put("assets_root", new File(sharedGameDir, "assets").getAbsolutePath());
        values.put("assets_index_name", assetsId);
        values.put("auth_uuid", playerUuid);
        values.put("auth_access_token", "0");
        values.put("auth_session", "token:0:" + playerUuid);
        values.put("clientid", "");
        values.put("auth_xuid", "");
        values.put("user_type", "legacy");
        values.put("version_type", meta.optString("type", "release"));
        boolean useSurfaceSize = "1.12.2".equals(versionId) && !lwjgl3
                && surfaceWidth >= 2 && surfaceWidth <= 8192
                && surfaceHeight >= 2 && surfaceHeight <= 8192;
        int launchWidth = useSurfaceSize ? surfaceWidth : 854;
        int launchHeight = useSurfaceSize ? surfaceHeight : 480;
        values.put("resolution_width", Integer.toString(launchWidth));
        values.put("resolution_height", Integer.toString(launchHeight));

        List<String> result = new ArrayList<>();

        JSONArray modern = meta.optJSONObject("arguments") == null
                ? null : meta.getJSONObject("arguments").optJSONArray("game");

        if (modern != null) {
            for (int i = 0; i < modern.length(); i++) {
                Object item = modern.get(i);
                if (item instanceof String) {
                    result.add(expandArgument((String) item, values));
                } else if (item instanceof JSONObject) {
                    JSONObject entry = (JSONObject) item;
                    if (!argumentRulesAllow(entry.optJSONArray("rules"))) continue;

                    Object value = entry.opt("value");
                    if (value instanceof String) {
                        result.add(expandArgument((String) value, values));
                    } else if (value instanceof JSONArray) {
                        JSONArray alternatives = (JSONArray) value;
                        for (int j = 0; j < alternatives.length(); j++) {
                            if (alternatives.get(j) instanceof String) {
                                result.add(expandArgument(alternatives.getString(j), values));
                            }
                        }
                    }
                }
            }
        } else {
            String legacy = meta.optString("minecraftArguments", "");
            result.addAll(splitLegacyArguments(legacy));
            for (int i = 0; i < result.size(); i++) {
                result.set(i, expandArgument(result.get(i), values));
            }
        }

        // Minecraft 1.12.2 defaults to an 854x480 window when these options are absent.
        // Match its LWJGL2 Display dimensions to the actual Android Surface buffer instead.
        if (useSurfaceSize) {
            setOrAppendArgument(result, "--width", Integer.toString(launchWidth));
            setOrAppendArgument(result, "--height", Integer.toString(launchHeight));
        }

        StringBuilder out = new StringBuilder();
        for (String arg : result) {
            if (arg.indexOf('\n') >= 0 || arg.indexOf('\r') >= 0) {
                throw new IllegalArgumentException("وسيط تشغيل يحتوي على سطر جديد");
            }
            if (out.length() > 0) out.append('\n');
            out.append(arg);
        }
        return out.toString();
    }

    private static void setOrAppendArgument(List<String> args, String option, String value) {
        for (int i = 0; i < args.size(); i++) {
            String arg = args.get(i);
            if (option.equals(arg)) {
                if (i + 1 < args.size()) args.set(i + 1, value);
                else args.add(value);
                return;
            }
            if (arg.startsWith(option + "=")) {
                args.set(i, option + "=" + value);
                return;
            }
        }
        args.add(option);
        args.add(value);
    }

    private static String expandArgument(String arg, java.util.Map<String, String> values) {
        String result = arg;
        for (java.util.Map.Entry<String, String> entry : values.entrySet()) {
            result = result.replace("${" + entry.getKey() + "}", entry.getValue());
        }
        return result;
    }

    private static String normalizeArch(String arch) {
        String value = arch == null ? "" : arch.trim().toLowerCase(java.util.Locale.ROOT);

        if (value.equals("aarch64") || value.equals("arm64") || value.equals("armv8-a")) {
            return "aarch64";
        }
        if (value.equals("amd64") || value.equals("x86_64") || value.equals("x64")) {
            return "x86_64";
        }
        if (value.equals("x86") || value.matches("i[3-6]86")) {
            return "x86";
        }
        if (value.equals("arm") || value.equals("arm32") || value.equals("armv7l")) {
            return "arm";
        }
        return value;
    }

    private static boolean argumentRulesAllow(JSONArray rules) {
        if (rules == null || rules.length() == 0) return true;

        boolean allowed = false;
        for (int i = 0; i < rules.length(); i++) {
            JSONObject rule = rules.optJSONObject(i);
            if (rule == null) continue;

            boolean matches = true;
            JSONObject os = rule.optJSONObject("os");
            if (os != null) {
                String name = os.optString("name", "");
                if (!name.isEmpty() && !"linux".equals(name)) matches = false;

                String arch = os.optString("arch", "");
                if (!arch.isEmpty()) {
                    String current = System.getProperty("os.arch", "");
                    if (!normalizeArch(current).equals(normalizeArch(arch))) matches = false;
                }
            }

            JSONObject features = rule.optJSONObject("features");
            if (features != null) {
                java.util.Iterator<String> keys = features.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    if (features.optBoolean(key, false)) matches = false;
                }
            }

            if (matches) {
                allowed = "allow".equals(rule.optString("action", "allow"));
            }
        }
        return allowed;
    }

    private static List<String> splitLegacyArguments(String input) {
        List<String> result = new ArrayList<>();
        StringBuilder token = new StringBuilder();
        boolean quoted = false;
        boolean escaped = false;

        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);

            if (escaped) {
                token.append(c);
                escaped = false;
            } else if (c == '\\' && quoted) {
                escaped = true;
            } else if (c == '"') {
                quoted = !quoted;
            } else if (Character.isWhitespace(c) && !quoted) {
                if (token.length() > 0) {
                    result.add(token.toString());
                    token.setLength(0);
                }
            } else {
                token.append(c);
            }
        }

        if (escaped) token.append('\\');
        if (token.length() > 0) result.add(token.toString());
        return result;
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
