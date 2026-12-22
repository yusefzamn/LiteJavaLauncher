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
        File versionDir = new File(new File(gameDir, "versions"), profileId);
        if (!versionDir.isDirectory() && !versionDir.mkdirs()) {
            throw new IOException("تعذر إنشاء مجلد إصدار Fabric.");
        }

        minecraft.installLibraries(profile, profileId);
        writeAtomically(new File(versionDir, profileId + ".json"), profile.toString());

        File mods = new File(gameDir, "mods");
        if (!mods.isDirectory() && !mods.mkdirs()) {
            throw new IOException("تعذر إنشاء مجلد المودات.");
        }
        return profileId;
    }

    /** Re-validates an installed profile and repairs missing parent/libraries before launch. */
    public void prepareForLaunch(String profileId) throws Exception {
        requireSafeId(profileId);
        File profileFile = new File(new File(gameDir, "versions/" + profileId),
                profileId + ".json");
        if (!profileFile.isFile()) {
            throw new IOException("ملف إعداد Fabric غير موجود: " + profileId);
        }
        JSONObject profile = new JSONObject(readText(profileFile));
        if (!isFabricProfile(profile)) {
            throw new IOException("الإصدار المحدد ليس ملف Fabric صالحاً.");
        }

        String parent = profile.optString("inheritsFrom", "");
        requireSafeId(parent);
        minecraft.installVersion(resolveOfficialVersion(parent));
        minecraft.installLibraries(profile, profileId);

        File mods = new File(gameDir, "mods");
        if (!mods.isDirectory() && !mods.mkdirs()) {
            throw new IOException("تعذر إنشاء مجلد المودات.");
        }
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
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setConnectTimeout(20000);
        connection.setReadTimeout(45000);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("User-Agent", "LiteJavaLauncher/1.5");
        int code = connection.getResponseCode();
        if (code < 200 || code >= 300) {
            connection.disconnect();
            throw new IOException("Fabric Meta HTTP " + code + " أثناء الاتصال بالخدمة.");
        }
        return connection;
    }

    private static String read(InputStream input) throws IOException {
        java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
        return output.toString("UTF-8");
    }

    private static String readText(File file) throws IOException {
        try (InputStream input = new java.io.FileInputStream(file)) {
            return read(input);
        }
    }

    private static void writeAtomically(File target, String content) throws IOException {
        File parent = target.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("تعذر إنشاء مجلد ملف إعداد Fabric.");
        }
        File temp = new File(target.getPath() + ".part");
        try (FileOutputStream output = new FileOutputStream(temp)) {
            output.write(content.getBytes("UTF-8"));
            output.flush();
            output.getFD().sync();
        }
        if (target.exists() && !target.delete()) {
            temp.delete();
            throw new IOException("تعذر استبدال ملف إعداد Fabric.");
        }
        if (!temp.renameTo(target)) {
            temp.delete();
            throw new IOException("تعذر حفظ ملف إعداد Fabric.");
        }
    }
}
