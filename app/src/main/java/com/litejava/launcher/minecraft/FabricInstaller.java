package com.litejava.launcher.minecraft;

import android.os.Environment;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;

/** Installs official Fabric client profiles through the Fabric Meta v2 API. */
public final class FabricInstaller {
    private static final String META = "https://meta.fabricmc.net/v2/versions/loader/";
    private static final int MAX_META_RESPONSE_BYTES = 4 * 1024 * 1024;
    private final MinecraftInstaller minecraft;
    private final File gameDir;

    public static final class LoaderVersion {
        public final String version;
        public final boolean stable;

        LoaderVersion(String version, boolean stable) {
            this.version = version;
            this.stable = stable;
        }

        @Override public String toString() {
            return version + (stable ? "  ·  مستقر" : "");
        }
    }

    public FabricInstaller(MinecraftInstaller minecraft) {
        if (minecraft == null) throw new IllegalArgumentException("Minecraft installer is required.");
        this.minecraft = minecraft;
        this.gameDir = new File(Environment.getExternalStorageDirectory(),
                "LiteJavaLauncher/game");
    }

    private File getVersionDirectory(String versionId, boolean create) throws IOException {
        requireSafeId(versionId);
        File requestedGameRoot = gameDir.getAbsoluteFile();
        File canonicalGameRoot = requestedGameRoot.getCanonicalFile();
        if (!requestedGameRoot.equals(canonicalGameRoot) || !canonicalGameRoot.isDirectory()) {
            throw new IOException("مجلد Minecraft المشترك غير موجود أو غير آمن.");
        }
        File requestedVersions = new File(canonicalGameRoot, "versions").getAbsoluteFile();
        File versions = requestedVersions.getCanonicalFile();
        if (!requestedVersions.equals(versions) || versions.getParentFile() == null
                || !versions.getParentFile().equals(canonicalGameRoot)) {
            throw new IOException("مجلد إصدارات Minecraft يحتوي على رابط رمزي غير آمن.");
        }
        if (!versions.isDirectory() && create && !versions.mkdirs()) {
            throw new IOException("تعذر إنشاء مجلد إصدارات Minecraft.");
        }
        if (!versions.isDirectory()) {
            throw new IOException("مجلد إصدارات Minecraft غير موجود.");
        }
        File requested = new File(versions, versionId).getAbsoluteFile();
        File directory = requested.getCanonicalFile();
        if (!requested.equals(directory) || directory.getParentFile() == null
                || !directory.getParentFile().equals(versions)) {
            throw new IOException("مجلد الإصدار يشير إلى مسار غير آمن.");
        }
        if (!directory.isDirectory() && create && !directory.mkdirs()) {
            throw new IOException("تعذر إنشاء مجلد الإصدار " + versionId);
        }
        if (!directory.isDirectory()) {
            throw new IOException("مجلد الإصدار غير موجود: " + versionId);
        }
        return directory;
    }

    /** Returns Fabric loader builds compatible with the selected official Minecraft release. */
    public List<LoaderVersion> listLoaderVersions(String minecraftVersion) throws Exception {
        requireSafeId(minecraftVersion);
        JSONArray data = getArray(META + encode(minecraftVersion));
        List<LoaderVersion> stable = new ArrayList<>();
        List<LoaderVersion> other = new ArrayList<>();
        for (int i = 0; i < data.length(); i++) {
            JSONObject entry = data.optJSONObject(i);
            JSONObject loader = entry == null ? null : entry.optJSONObject("loader");
            if (loader == null) continue;
            String version = loader.optString("version", "");
            if (!version.matches("[A-Za-z0-9._+-]{1,80}")) continue;
            LoaderVersion item = new LoaderVersion(version, loader.optBoolean("stable", false));
            if (item.stable) stable.add(item);
            else other.add(item);
        }
        return stable.isEmpty() ? other : stable;
    }

    /** Installs vanilla first, then downloads and stores the official Fabric profile JSON. */
    public String install(String minecraftVersion, String loaderVersion) throws Exception {
        requireSafeId(minecraftVersion);
        if (loaderVersion == null
                || !loaderVersion.matches("[A-Za-z0-9._+-]{1,80}")) {
            throw new IllegalArgumentException("إصدار Fabric غير صالح.");
        }

        minecraft.installVersion(resolveOfficialVersion(minecraftVersion));

        String address = META + encode(minecraftVersion) + "/"
                + encode(loaderVersion) + "/profile/json";
        JSONObject profile = getJson(address);
        if (!isFabricProfile(profile)
                || !minecraftVersion.equals(profile.optString("inheritsFrom", ""))) {
            throw new IOException("ملف Fabric لا يطابق إصدار Minecraft المختار.");
        }

        String profileId = profile.optString("id", "");
        requireSafeId(profileId);
        File versionDir = getVersionDirectory(profileId, true);

        minecraft.installLibraries(profile, profileId);
        writeAtomically(new File(versionDir, profileId + ".json"), profile.toString());

        return profileId;
    }

    /** Re-validates an installed profile and repairs missing parent/libraries before launch. */
    public void prepareForLaunch(String profileId) throws Exception {
        requireSafeId(profileId);
        File versionDir = getVersionDirectory(profileId, false);
        File profileFile = new File(versionDir, profileId + ".json");
        if (!profileFile.isFile()
                || !profileFile.getAbsoluteFile().equals(profileFile.getCanonicalFile())) {
            throw new IOException("ملف إعداد Fabric غير موجود أو غير آمن: " + profileId);
        }
        JSONObject profile = new JSONObject(readText(profileFile));
        if (!isFabricProfile(profile)) {
            throw new IOException("الإصدار المحدد ليس ملف Fabric صالحاً.");
        }

        String parent = profile.optString("inheritsFrom", "");
        requireSafeId(parent);
        minecraft.installVersion(resolveOfficialVersion(parent));
        minecraft.installLibraries(profile, profileId);

    }

    private MinecraftInstaller.VersionInfo resolveOfficialVersion(String versionId)
            throws Exception {
        List<MinecraftInstaller.VersionInfo> versions = minecraft.listAllVersions();
        for (MinecraftInstaller.VersionInfo version : versions) {
            if (versionId.equals(version.id) && "release".equals(version.type)) {
                return version;
            }
        }
        throw new IOException("إصدار Minecraft الأصلي " + versionId
                + " غير موجود في قائمة الإصدارات الرسمية.");
    }

    public static boolean isFabricProfile(JSONObject metadata) {
        if (metadata == null) return false;
        String id = metadata.optString("id", "");
        String parent = metadata.optString("inheritsFrom", "");
        String mainClass = metadata.optString("mainClass", "");
        return id.startsWith("fabric-loader-")
                && parent.matches("[A-Za-z0-9._-]{1,128}")
                && mainClass.startsWith("net.fabricmc.loader.");
    }

    private static void requireSafeId(String id) {
        if (id == null || !id.matches("[A-Za-z0-9._+-]{1,128}")) {
            throw new IllegalArgumentException("معرّف إصدار Minecraft/Fabric غير صالح.");
        }
    }

    private static String encode(String value) throws Exception {
        return URLEncoder.encode(value, "UTF-8").replace("+", "%20");
    }

    private JSONObject getJson(String address) throws Exception {
        HttpURLConnection connection = open(address);
        try (InputStream input = new BufferedInputStream(connection.getInputStream())) {
            return new JSONObject(read(input));
        } finally {
            connection.disconnect();
        }
    }

    private JSONArray getArray(String address) throws Exception {
        HttpURLConnection connection = open(address);
        try (InputStream input = new BufferedInputStream(connection.getInputStream())) {
            return new JSONArray(read(input));
        } finally {
            connection.disconnect();
        }
    }

    private HttpURLConnection open(String address) throws Exception {
        URL current = new URL(address);
        for (int redirects = 0; redirects <= 5; redirects++) {
            String host = current.getHost();
            if (!"https".equalsIgnoreCase(current.getProtocol())
                    || current.getUserInfo() != null
                    || host == null
                    || !("meta.fabricmc.net".equalsIgnoreCase(host)
                    || host.toLowerCase(java.util.Locale.ROOT).endsWith(".fabricmc.net"))) {
                throw new IOException("تم رفض رابط أو تحويل Fabric Meta غير آمن.");
            }
            HttpURLConnection connection = (HttpURLConnection) current.openConnection();
            connection.setConnectTimeout(20000);
            connection.setReadTimeout(45000);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("User-Agent", "LiteJavaLauncher/1.5");
            int code;
            try {
                code = connection.getResponseCode();
            } catch (Exception error) {
                connection.disconnect();
                throw error;
            }
            if (code == HttpURLConnection.HTTP_MOVED_PERM
                    || code == HttpURLConnection.HTTP_MOVED_TEMP
                    || code == HttpURLConnection.HTTP_SEE_OTHER
                    || code == 307 || code == 308) {
                String location = connection.getHeaderField("Location");
                connection.disconnect();
                if (location == null || location.trim().isEmpty() || redirects == 5) {
                    throw new IOException("تحويل Fabric Meta غير صالح أو تجاوز الحد المسموح.");
                }
                current = new URL(current, location.trim());
                continue;
            }
            if (code < 200 || code >= 300) {
                connection.disconnect();
                throw new IOException("Fabric Meta HTTP " + code + " أثناء الاتصال بالخدمة.");
            }
            return connection;
        }
        throw new IOException("عدد تحويلات Fabric Meta أكبر من الحد المسموح.");
    }

    private static String read(InputStream input) throws IOException {
        java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        long total = 0L;
        while ((count = input.read(buffer)) != -1) {
            total += count;
            if (total > MAX_META_RESPONSE_BYTES) {
                throw new IOException("Fabric Meta response exceeds the allowed size.");
            }
            output.write(buffer, 0, count);
        }
        return output.toString("UTF-8");
    }

    private static String readText(File file) throws IOException {
        try (InputStream input = new java.io.FileInputStream(file)) {
            return read(input);
        }
    }

    private static void writeAtomically(File target, String content) throws IOException {
        if (target == null || target.getParentFile() == null) {
            throw new IOException("مسار ملف إعداد Fabric غير صالح.");
        }
        File parent = target.getParentFile().getCanonicalFile();
        if (!parent.isDirectory() || !target.getParentFile().getAbsoluteFile().equals(parent)) {
            throw new IOException("مجلد ملف إعداد Fabric غير آمن.");
        }
        File safeTarget = new File(parent, target.getName()).getAbsoluteFile();
        if (!safeTarget.equals(safeTarget.getCanonicalFile())) {
            throw new IOException("ملف إعداد Fabric يشير إلى رابط رمزي.");
        }
        File temp = new File(parent, target.getName() + ".part").getAbsoluteFile();
        if (!temp.equals(temp.getCanonicalFile())) {
            throw new IOException("ملف Fabric المؤقت يشير إلى رابط رمزي.");
        }
        try (FileOutputStream output = new FileOutputStream(temp, false)) {
            output.write(content.getBytes("UTF-8"));
            output.flush();
            output.getFD().sync();
        } catch (IOException writeError) {
            if (temp.exists() && !temp.delete()) {
                writeError.addSuppressed(new IOException("تعذر حذف ملف إعداد Fabric المؤقت."));
            }
            throw writeError;
        }
        // Revalidate entries immediately before the atomic same-filesystem replace.
        try {
            if (!parent.equals(parent.getCanonicalFile())
                    || !safeTarget.equals(safeTarget.getCanonicalFile())
                    || !temp.equals(temp.getCanonicalFile())) {
                throw new IOException("تغير مسار ملف إعداد Fabric أثناء الحفظ.");
            }
            android.system.Os.rename(temp.getAbsolutePath(), safeTarget.getAbsolutePath());
        } catch (android.system.ErrnoException renameError) {
            if (temp.exists() && !temp.delete()) {
                renameError.addSuppressed(new IOException("تعذر حذف ملف إعداد Fabric المؤقت."));
            }
            throw new IOException("تعذر حفظ ملف إعداد Fabric بصورة ذرّية.", renameError);
        } catch (IOException validationError) {
            if (temp.exists()) temp.delete();
            throw validationError;
        }
    }
}
