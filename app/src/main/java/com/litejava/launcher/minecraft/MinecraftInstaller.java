package com.litejava.launcher.minecraft;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Downloads official Mojang version metadata and the selected version's common files. */
public final class MinecraftInstaller {
    public interface Listener {
        void onProgress(String message);
        default void onFileProgress(String fileName, int percent) { }
    }
    public static final String MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";

    public static final class VersionInfo {
        public final String id;
        public final String type;
        public final String url;
        public VersionInfo(String id, String type, String url) {
            this.id = id; this.type = type; this.url = url;
        }
        @Override public String toString() { return id + "  ·  " + type; }
    }

    private final File gameDir;
    private final Listener listener;

    public MinecraftInstaller(Context context, Listener listener) {
        this.gameDir = new File(android.os.Environment.getExternalStorageDirectory(), "LiteJavaLauncher/game");
        this.listener = listener;
    }

    /** Returns every entry in Mojang's manifest: release, snapshot, old_beta and old_alpha. */
    public List<VersionInfo> listAllVersions() throws Exception {
        progress("جلب قائمة إصدارات Minecraft الرسمية...");
        JSONObject manifest = getJson(MANIFEST);
        JSONArray versions = manifest.getJSONArray("versions");
        List<VersionInfo> result = new ArrayList<>();
        for (int i = 0; i < versions.length(); i++) {
            JSONObject v = versions.getJSONObject(i);
            result.add(new VersionInfo(v.getString("id"), v.optString("type", "unknown"), v.getString("url")));
        }
        progress("تم العثور على " + result.size() + " إصداراً/لقطة في فهرس Mojang.");
        return result;
    }

    public String installVersion(VersionInfo version) throws Exception {
        if (version == null) throw new IllegalArgumentException("اختر إصداراً أولاً.");
        progress("تحميل بيانات Minecraft " + version.id);
        JSONObject metadata = getJson(version.url);
        File versionDir = new File(new File(gameDir, "versions"), version.id);
        if (!versionDir.exists() && !versionDir.mkdirs()) throw new IOException("تعذر إنشاء مجلد الإصدار");
        writeJson(new File(versionDir, version.id + ".json"), metadata.toString());

        JSONObject downloads = metadata.optJSONObject("downloads");
        if (downloads == null || !downloads.has("client")) {
            throw new IOException("لا يتوفر ملف Client لهذا الإدخال في فهرس Mojang: " + version.id);
        }
        JSONObject client = downloads.getJSONObject("client");
        progress("تنزيل ملف اللعبة الأساسي " + version.id + "...");
        download(client.getString("url"), new File(versionDir, version.id + ".jar"), client.optString("sha1", null));

        downloadLibraries(metadata.optJSONArray("libraries"), versionDir);
        JSONObject lock = new JSONObject();
        lock.put("id", version.id);
        lock.put("clientSha1", client.optString("sha1", ""));
        writeJson(new File(versionDir, "lock.json"), lock.toString());
        downloadAssets(metadata.optJSONObject("assetIndex"));
        progress("اكتمل تنزيل الملفات العامة للإصدار " + version.id + ".");
        return version.id;
    }

    private void downloadLibraries(JSONArray libraries, File versionDir) throws Exception {
        if (libraries == null) return;
        File libsRoot = new File(gameDir, "libraries");
        for (int i = 0; i < libraries.length(); i++) {
            JSONObject lib = libraries.getJSONObject(i);
            if (!allowed(lib.optJSONArray("rules"))) continue;
            JSONObject downloads = lib.optJSONObject("downloads");
            if (downloads == null) continue;
            JSONObject artifact = downloads.optJSONObject("artifact");
            if (artifact == null) continue;
            String path = artifact.optString("path", "");
            if (path.isEmpty()) continue;
            String url = artifact.optString("url", "");
            if (url.isEmpty()) url = "https://libraries.minecraft.net/" + path;
            progress("مكتبة: " + new File(path).getName());
            String sha = artifact.optString("sha1", null);
            File target = new File(libsRoot, path);
            // A different version already owns this path with other bytes: keep both, store ours per version.
            if (target.isFile() && sha != null && !sha.isEmpty() && !sha1(target).equalsIgnoreCase(sha)) {
                target = new File(versionDir, "libs/" + path);
            }
            download(url, target, sha);
        }
    }

    private void downloadAssets(JSONObject assetIndex) throws Exception {
        if (assetIndex == null) return;
        String id = assetIndex.optString("id", "");
        String url = assetIndex.optString("url", "");
        if (id.isEmpty() || url.isEmpty()) return;
        File indexFile = new File(new File(gameDir, "assets/indexes"), id + ".json");
        progress("تنزيل فهرس الأصول " + id + "...");
        download(url, indexFile, assetIndex.optString("sha1", null));
        JSONObject index = new JSONObject(readText(indexFile));
        JSONObject objects = index.optJSONObject("objects");
        if (objects == null) return;
        File objectsDir = new File(gameDir, "assets/objects");
        java.util.Iterator<String> keys = objects.keys();
        int count = 0;
        while (keys.hasNext()) {
            String name = keys.next();
            JSONObject obj = objects.getJSONObject(name);
            String hash = obj.getString("hash");
            if (hash.length() < 2) continue;
            File target = new File(new File(objectsDir, hash.substring(0, 2)), hash);
            if (!target.isFile() || !sha1(target).equalsIgnoreCase(hash)) {
                String assetUrl = "https://resources.download.minecraft.net/" + hash.substring(0, 2) + "/" + hash;
                download(assetUrl, target, hash);
            }
            count++;
            if (count % 100 == 0) progress("الأصول: " + count + " / " + objects.length());
        }
    }

    private boolean allowed(JSONArray rules) {
        if (rules == null || rules.length() == 0) return true;
        boolean result = false;
        for (int i = 0; i < rules.length(); i++) {
            JSONObject rule = rules.optJSONObject(i);
            if (rule == null) continue;
            JSONObject os = rule.optJSONObject("os");
            boolean matches = true;
            if (os != null) {
                String name = os.optString("name", "");
                if (!name.isEmpty() && !"linux".equals(name)) matches = false;
                String arch = os.optString("arch", "");
                if (!arch.isEmpty() && !System.getProperty("os.arch", "").contains(arch)) matches = false;
            }
            if (matches) result = "allow".equals(rule.optString("action"));
        }
        return result;
    }

    private JSONObject getJson(String url) throws Exception {
        HttpURLConnection c = open(url);
        try { return new JSONObject(read(c.getInputStream())); } finally { c.disconnect(); }
    }
    private HttpURLConnection open(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(20000); c.setReadTimeout(30000); c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", "LiteJavaLauncher/1.3");
        int code = c.getResponseCode();
        if (code < 200 || code >= 300) { c.disconnect(); throw new IOException("HTTP " + code + " عند تنزيل " + url); }
        return c;
    }
    private void download(String url, File target, String expectedSha1) throws Exception {
        if (target.isFile() && expectedSha1 != null && !expectedSha1.isEmpty() && sha1(target).equalsIgnoreCase(expectedSha1)) return;
        File parent = target.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) throw new IOException("تعذر إنشاء " + parent);
        File temp = new File(target.getPath() + ".part");
        HttpURLConnection c = open(url);
        int totalBytes = c.getContentLength();
        long downloadedBytes = 0L;
        int lastReported = -1;
        try (InputStream in = new BufferedInputStream(c.getInputStream()); OutputStream out = new BufferedOutputStream(new FileOutputStream(temp))) {
            byte[] buffer = new byte[32768]; int n;
            while ((n = in.read(buffer)) != -1) {
                out.write(buffer, 0, n);
                downloadedBytes += n;
                if (listener != null && totalBytes > 0) {
                    int percent = (int) Math.min(100L, downloadedBytes * 100L / totalBytes);
                    if (percent != lastReported) {
                        listener.onFileProgress(target.getName(), percent);
                        lastReported = percent;
                    }
                } else if (listener != null && lastReported == -1) {
                    listener.onFileProgress(target.getName(), -1);
                    lastReported = -2;
                }
            }
        } finally { c.disconnect(); }
        if (listener != null) listener.onFileProgress(target.getName(), 100);
        if (expectedSha1 != null && !expectedSha1.isEmpty() && !sha1(temp).equalsIgnoreCase(expectedSha1)) {
            temp.delete(); throw new IOException("فشل التحقق SHA-1 للملف: " + target.getName());
        }
        if (target.exists() && !target.delete()) throw new IOException("تعذر استبدال " + target.getName());
        if (!temp.renameTo(target)) throw new IOException("تعذر حفظ " + target.getName());
    }
    private String sha1(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-1");
        try (InputStream in = new FileInputStream(f)) { byte[] b = new byte[32768]; int n; while ((n = in.read(b)) != -1) md.update(b, 0, n); }
        StringBuilder s = new StringBuilder();
        for (byte b : md.digest()) s.append(String.format(Locale.US, "%02x", b & 255));
        return s.toString();
    }
    private String read(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream(); byte[] x = new byte[8192]; int n;
        while ((n = in.read(x)) != -1) b.write(x, 0, n);
        return b.toString("UTF-8");
    }
    private String readText(File f) throws IOException { try (InputStream in = new FileInputStream(f)) { return read(in); } }
    private void writeJson(File f, String s) throws IOException { try (Writer w = new OutputStreamWriter(new FileOutputStream(f), "UTF-8")) { w.write(s); } }
    private void progress(String s) { if (listener != null) listener.onProgress(s); }
}
