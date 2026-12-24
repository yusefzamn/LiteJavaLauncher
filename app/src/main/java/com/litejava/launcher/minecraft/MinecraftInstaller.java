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
import java.util.Properties;

/** Downloads official Mojang version metadata and the selected version's common files. */
public final class MinecraftInstaller {
    public interface Listener {
        void onProgress(String message);
        default void onFileProgress(String fileName, int percent) { }
        default void onDownloadProgress(String fileName, long downloadedBytes, long totalBytes) { }
    }
    public static final String MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";
    private static final int MAX_JSON_BYTES = 32 * 1024 * 1024;

    public static final class VersionInfo {
        public final String id;
        public final String type;
        public final String url;
        public VersionInfo(String id, String type, String url) {
            this.id = id; this.type = type; this.url = url;
        }
        @Override public String toString() {
            String label;
            if ("fabric".equals(type)) label = "Fabric";
            else if ("quilt".equals(type)) label = "Quilt";
            else if ("forge".equals(type)) label = "Forge";
            else if ("neoforge".equals(type)) label = "NeoForge";
            else if ("release".equals(type)) label = "Release";
            else if ("snapshot".equals(type)) label = "Snapshot";
            else if ("old_beta".equals(type)) label = "Beta قديم";
            else if ("old_alpha".equals(type)) label = "Alpha قديم";
            else label = type == null || type.isEmpty() ? "Minecraft" : type;
            return id + "  ·  " + label;
        }
    }

    private final File gameDir;
    private final Listener listener;
    private final Properties verifiedDownloads = new Properties();
    private final File verificationFile;

    public MinecraftInstaller(Context context, Listener listener) {
        this.gameDir = new File(android.os.Environment.getExternalStorageDirectory(), "LiteJavaLauncher/game");
        this.listener = listener;
        this.verificationFile = new File(gameDir, ".litejava-download-verification.properties");
        try {
            File safeCache = safeVerificationFile();
            if (safeCache.isFile()) {
                try (InputStream in = new FileInputStream(safeCache)) {
                    verifiedDownloads.load(in);
                }
            }
        } catch (Exception ignored) {
            verifiedDownloads.clear();
        }
    }

    private File safeVerificationFile() throws IOException {
        File requestedRoot = gameDir.getAbsoluteFile();
        File canonicalRoot = requestedRoot.getCanonicalFile();
        if (!requestedRoot.equals(canonicalRoot) || !canonicalRoot.isDirectory()) {
            throw new IOException("مجلد Minecraft المشترك غير موجود أو غير آمن.");
        }
        File requested = new File(canonicalRoot, verificationFile.getName()).getAbsoluteFile();
        File canonical = requested.getCanonicalFile();
        if (!requested.equals(canonical) || canonical.getParentFile() == null
                || !canonical.getParentFile().equals(canonicalRoot)) {
            throw new IOException("ملف ذاكرة تحقق التنزيلات غير آمن.");
        }
        return requested;
    }

    private static boolean isSafeVersionId(String id) {
        return id != null && id.matches("[A-Za-z0-9._+-]{1,128}");
    }

    private static boolean isSupportedOfficialVersionType(String type) {
        return "release".equals(type) || "snapshot".equals(type)
                || "old_beta".equals(type) || "old_alpha".equals(type);
    }

    private File getVersionsDirectory(boolean create) throws IOException {
        File requestedGameRoot = gameDir.getAbsoluteFile();
        File canonicalGameRoot = requestedGameRoot.getCanonicalFile();
        if (!requestedGameRoot.equals(canonicalGameRoot)) {
            throw new IOException("مجلد Minecraft المشترك يشير إلى رابط رمزي غير آمن.");
        }
        if (!canonicalGameRoot.isDirectory() && create && !canonicalGameRoot.mkdirs()) {
            throw new IOException("تعذر إنشاء مجلد Minecraft المشترك.");
        }
        if (canonicalGameRoot.exists() && !canonicalGameRoot.isDirectory()) {
            throw new IOException("مسار Minecraft المشترك ليس مجلداً.");
        }
        if (!canonicalGameRoot.isDirectory()) {
            return new File(canonicalGameRoot, "versions").getAbsoluteFile();
        }
        File requested = new File(canonicalGameRoot, "versions").getAbsoluteFile();
        File versions = requested.getCanonicalFile();
        if (!requested.equals(versions) || versions.getParentFile() == null
                || !versions.getParentFile().equals(canonicalGameRoot)) {
            throw new IOException("مجلد إصدارات Minecraft يحتوي على رابط رمزي غير آمن.");
        }
        if (!versions.isDirectory() && create && !versions.mkdirs()) {
            throw new IOException("تعذر إنشاء مجلد إصدارات Minecraft.");
        }
        return versions;
    }

    private File getVersionDirectory(String versionId, boolean create) throws IOException {
        if (!isSafeVersionId(versionId)) {
            throw new IllegalArgumentException("معرّف إصدار Minecraft غير صالح.");
        }
        File versions = getVersionsDirectory(create);
        if (!versions.isDirectory()) {
            throw new IOException("مجلد إصدارات Minecraft غير موجود.");
        }
        File requested = new File(versions, versionId).getAbsoluteFile();
        File directory = requested.getCanonicalFile();
        if (!requested.equals(directory) || directory.getParentFile() == null
                || !directory.getParentFile().equals(versions)) {
            throw new IOException("مجلد إصدار Minecraft يشير إلى رابط رمزي أو مسار غير آمن.");
        }
        if (!directory.isDirectory() && create && !directory.mkdirs()) {
            throw new IOException("تعذر إنشاء مجلد الإصدار " + versionId);
        }
        if (!directory.isDirectory()) {
            throw new IOException("مجلد الإصدار غير موجود: " + versionId);
        }
        return directory;
    }

    private static File safeChildFile(File parent, String name) throws IOException {
        if (parent == null || name == null
                || !name.matches("[A-Za-z0-9._+-]{1,180}")
                || ".".equals(name) || "..".equals(name)) {
            throw new IOException("اسم ملف إصدار Minecraft غير صالح.");
        }
        File requestedParent = parent.getAbsoluteFile();
        File canonicalParent = requestedParent.getCanonicalFile();
        if (!requestedParent.equals(canonicalParent)) {
            throw new IOException("مجلد الملف يحتوي على رابط رمزي غير آمن.");
        }
        File requested = new File(canonicalParent, name).getAbsoluteFile();
        File canonical = requested.getCanonicalFile();
        if (!requested.equals(canonical) || canonical.getParentFile() == null
                || !canonical.getParentFile().equals(canonicalParent)) {
            throw new IOException("ملف إصدار Minecraft يشير إلى رابط رمزي أو مسار غير آمن.");
        }
        return requested;
    }

    private File safeGameFile(File candidate) throws IOException {
        if (candidate == null) throw new IOException("مسار ملف Minecraft غير محدد.");
        File requestedRoot = gameDir.getAbsoluteFile();
        File canonicalRoot = requestedRoot.getCanonicalFile();
        if (!requestedRoot.equals(canonicalRoot) || !canonicalRoot.isDirectory()) {
            throw new IOException("مجلد Minecraft المشترك غير موجود أو غير آمن.");
        }
        File requested = candidate.getAbsoluteFile();
        File canonical = requested.getCanonicalFile();
        String prefix = canonicalRoot.getPath() + File.separator;
        if (!requested.equals(canonical)
                || (!canonical.equals(canonicalRoot)
                && !canonical.getPath().startsWith(prefix))) {
            throw new IOException("ملف Minecraft يشير إلى رابط رمزي أو مسار خارج مجلد اللعبة.");
        }
        return requested;
    }

    private File safePathUnder(File root, String relativePath) throws IOException {
        if (root == null) throw new IOException("مجلد ملفات Minecraft غير محدد.");
        String safeRelative = LibraryResolver.safePath(relativePath);
        File safeRoot = safeGameFile(root);
        File requested = new File(safeRoot, safeRelative).getAbsoluteFile();
        File canonical = requested.getCanonicalFile();
        String prefix = safeRoot.getCanonicalPath() + File.separator;
        if (!requested.equals(canonical) || !canonical.getPath().startsWith(prefix)) {
            throw new IOException("مسار ملفات Minecraft يحتوي على رابط رمزي أو خروج من المجلد.");
        }
        return requested;
    }

    private static boolean isForgeProfile(JSONObject metadata) {
        if (metadata == null) return false;
        String mainClass = metadata.optString("mainClass", "").toLowerCase(Locale.ROOT);
        if (mainClass.contains("net.minecraftforge.")) return true;
        JSONArray libraries = metadata.optJSONArray("libraries");
        if (libraries == null) return false;
        for (int i = 0; i < libraries.length(); i++) {
            JSONObject library = libraries.optJSONObject(i);
            if (library == null) continue;
            String name = library.optString("name", "").toLowerCase(Locale.ROOT);
            if (name.startsWith("net.minecraftforge:forge:")
                    || name.startsWith("net.minecraftforge:fml")
                    || name.startsWith("net.minecraftforge:fmlloader:")) return true;
        }
        return false;
    }

    private static boolean isNeoForgeProfile(JSONObject metadata) {
        if (metadata == null) return false;
        String mainClass = metadata.optString("mainClass", "").toLowerCase(Locale.ROOT);
        if (mainClass.contains("net.neoforged.")) return true;
        JSONArray libraries = metadata.optJSONArray("libraries");
        if (libraries == null) return false;
        for (int i = 0; i < libraries.length(); i++) {
            JSONObject library = libraries.optJSONObject(i);
            if (library == null) continue;
            String name = library.optString("name", "").toLowerCase(Locale.ROOT);
            if (name.startsWith("net.neoforged:neoforge:")
                    || name.startsWith("net.neoforged:fancymodloader")) return true;
        }
        return false;
    }

    /** Returns Mojang versions plus valid versions already present on local storage. */
    public List<VersionInfo> listAllVersions() throws Exception {
        List<VersionInfo> result = new ArrayList<>();
        Exception networkError = null;
        File manifestCache = safeChildFile(gameDir, "version_manifest_v2.json");
        JSONObject manifest = null;
        long cacheAge = manifestCache.isFile()
                ? System.currentTimeMillis() - manifestCache.lastModified() : Long.MAX_VALUE;
        if (manifestCache.isFile() && cacheAge >= 0 && cacheAge < 6L * 60L * 60L * 1000L) {
            try {
                manifest = new JSONObject(readText(manifestCache));
                progress("استخدام فهرس الإصدارات المحفوظ محلياً...");
            } catch (Exception ignored) {
                manifest = null;
            }
        }
        if (manifest == null) {
            try {
                progress("تحديث فهرس إصدارات Minecraft...");
                manifest = getJson(MANIFEST);
                writeJson(manifestCache, manifest.toString());
            } catch (Exception e) {
                networkError = e;
                if (manifestCache.isFile()) {
                    try {
                        manifest = new JSONObject(readText(manifestCache));
                        progress("تعذر الاتصال؛ استخدام فهرس الإصدارات المحفوظ.");
                    } catch (Exception ignored) {
                        manifest = null;
                    }
                }
            }
        }
        if (manifest != null) {
            JSONArray entries = manifest.getJSONArray("versions");
            for (int i = 0; i < entries.length(); i++) {
                JSONObject v = entries.getJSONObject(i);
                // Include every official Mojang channel; loader installers still apply
                // their own compatibility rules and currently require stable releases.
                String type = v.optString("type", "");
                if (!isSupportedOfficialVersionType(type)) continue;
                String id = v.optString("id", "");
                String url = v.optString("url", "");
                if (!isSafeVersionId(id) || !url.startsWith("https://")) continue;
                result.add(new VersionInfo(id, type, url));
            }
        } else {
            progress("جارٍ فحص الإصدارات المثبتة محلياً...");
        }

        File versionsDir = getVersionsDirectory(false);
        File[] localDirs = versionsDir.listFiles();
        if (localDirs != null) {
            for (File dir : localDirs) {
                String localId = dir.getName();
                if (!isSafeVersionId(localId) || !dir.isDirectory()
                        || !dir.getAbsoluteFile().equals(dir.getCanonicalFile())) continue;
                File jsonFile = new File(dir, localId + ".json");
                if (!jsonFile.isFile()
                        || !jsonFile.getAbsoluteFile().equals(jsonFile.getCanonicalFile())) continue;
                try {
                    JSONObject local = new JSONObject(readText(jsonFile));
                    // Fabric and Quilt profiles inherit their client JAR from vanilla.
                    boolean fabricProfile = isFabricProfile(local);
                    boolean quiltProfile = QuiltInstaller.isQuiltProfile(local);
                    String localIdLower = localId.toLowerCase(Locale.ROOT);
                    boolean neoForgeProfile = isNeoForgeProfile(local)
                            || localIdLower.contains("neoforge");
                    boolean forgeProfile = !neoForgeProfile && (isForgeProfile(local)
                            || localIdLower.contains("-forge-") || localIdLower.startsWith("forge-"));
                    boolean loaderProfile = fabricProfile || quiltProfile
                            || forgeProfile || neoForgeProfile;
                    JSONObject downloads = local.optJSONObject("downloads");
                    boolean hasOwnClient = downloads != null && downloads.has("client");
                    String localVersionType = local.optString("type", "");
                    if (!loaderProfile && (!isSupportedOfficialVersionType(localVersionType)
                            || !hasOwnClient)) continue;
                    boolean exists = false;
                    for (VersionInfo item : result) {
                        if (item.id.equals(dir.getName())) { exists = true; break; }
                    }
                    if (!exists) {
                        String localType = fabricProfile ? "fabric"
                                : quiltProfile ? "quilt"
                                : forgeProfile ? "forge"
                                : neoForgeProfile ? "neoforge" : localVersionType;
                        result.add(new VersionInfo(dir.getName(), localType, ""));
                    }
                } catch (Exception ignored) {
                    // Ignore incomplete local metadata; it cannot be launched safely.
                }
            }
        }

        if (result.isEmpty() && networkError != null) throw networkError;
        progress("الإصدارات المتاحة: " + result.size()
                + " (تشمل النسخ المحلية).");
        return result;
    }

    /** Identifies a Fabric client profile whose game JAR is inherited from vanilla. */
    private static boolean isFabricProfile(JSONObject metadata) {
        if (metadata == null) return false;
        String parent = metadata.optString("inheritsFrom", "");
        String mainClass = metadata.optString("mainClass", "");
        String id = metadata.optString("id", "");
        return !parent.isEmpty()
                && parent.matches("[A-Za-z0-9._-]{1,128}")
                && id.startsWith("fabric-loader-")
                && mainClass.startsWith("net.fabricmc.loader.");
    }

    /**
     * Reads the required Java major version from Mojang's per-version metadata.
     * Returns 0 when older metadata does not declare a Java requirement.
     */
    public int getDeclaredJavaMajorVersion(VersionInfo version) throws Exception {
        if (version == null) throw new IllegalArgumentException("اختر إصداراً أولاً.");
        if (!isSafeVersionId(version.id)) {
            throw new IllegalArgumentException("معرّف إصدار Minecraft غير صالح.");
        }
        File versionDir = getVersionDirectory(version.id, true);
        File metadataFile = safeChildFile(versionDir, version.id + ".json");
        JSONObject metadata = null;
        if (metadataFile.isFile()) {
            try {
                JSONObject cached = new JSONObject(readText(metadataFile));
                if (version.id.equals(cached.optString("id", ""))) metadata = cached;
            } catch (Exception ignored) {
                metadata = null;
            }
        }
        if (metadata == null) {
            if (version.url == null || version.url.isEmpty()) {
                throw new IOException("بيانات الإصدار المحلي غير متاحة لتحديد Java: " + version.id);
            }
            progress("قراءة متطلبات Java الرسمية للإصدار " + version.id + "...");
            metadata = getJson(version.url);
            if (!versionDir.isDirectory() && !versionDir.mkdirs()) {
                throw new IOException("تعذر إنشاء مجلد بيانات الإصدار " + version.id);
            }
            writeJson(metadataFile, metadata.toString());
        }
        JSONObject java = metadata.optJSONObject("javaVersion");
        if (java == null) {
            String parent = metadata.optString("inheritsFrom", "");
            if (!parent.isEmpty() && !parent.equals(version.id)
                    && parent.matches("[A-Za-z0-9._-]{1,128}")) {
                return getDeclaredJavaMajorVersion(new VersionInfo(parent, "release", ""));
            }
            return 0;
        }
        int major = java.optInt("majorVersion", 0);
        if (major < 1 || major > 100) {
            throw new IOException("قيمة Java غير صالحة في بيانات Mojang للإصدار " + version.id);
        }
        return major;
    }

    public String installVersion(VersionInfo version) throws Exception {
        if (version == null) throw new IllegalArgumentException("اختر إصداراً أولاً.");
        if (!isSafeVersionId(version.id)) {
            throw new IllegalArgumentException("معرّف إصدار Minecraft غير صالح.");
        }
        File versionDir = getVersionDirectory(version.id, true);
        File metadataFile = safeChildFile(versionDir, version.id + ".json");
        JSONObject metadata = null;
        if (metadataFile.isFile()) {
            try {
                JSONObject cached = new JSONObject(readText(metadataFile));
                JSONObject cachedDownloads = cached.optJSONObject("downloads");
                if (version.id.equals(cached.optString("id", ""))
                        && cachedDownloads != null && cachedDownloads.has("client")) {
                    metadata = cached;
                    progress("استخدام بيانات Minecraft المحلية للإصدار " + version.id + "...");
                }
            } catch (Exception ignored) {
                // Invalid local metadata is refreshed from Mojang below.
            }
        }
        if (metadata == null) {
            if (version.url == null || version.url.isEmpty()) {
                throw new IOException("بيانات الإصدار المحلي تالفة ولا يتوفر رابط لتجديدها: " + version.id);
            }
            progress("تحديث بيانات Minecraft " + version.id);
            metadata = getJson(version.url);
            writeJson(metadataFile, metadata.toString());
        }

        JSONObject downloads = metadata.optJSONObject("downloads");
        if (downloads == null || !downloads.has("client")) {
            throw new IOException("لا يتوفر ملف Client لهذا الإدخال في فهرس Mojang: " + version.id);
        }
        JSONObject client = downloads.getJSONObject("client");
        progress("تنزيل ملف اللعبة الأساسي " + version.id + "...");
        File clientJar = safeChildFile(versionDir, version.id + ".jar");
        download(client.getString("url"), clientJar, client.optString("sha1", null));

        downloadLibraries(metadata.optJSONArray("libraries"), versionDir);
        JSONObject lock = new JSONObject();
        lock.put("id", version.id);
        lock.put("clientSha1", client.optString("sha1", ""));
        writeJson(safeChildFile(versionDir, "lock.json"), lock.toString());
        downloadAssets(metadata.optJSONObject("assetIndex"));
        try {
            saveDownloadVerificationCache();
        } catch (IOException cacheError) {
            progress("اكتمل تجهيز اللعبة؛ تعذر حفظ ذاكرة التحقق المؤقتة.");
        }
        progress("اكتمل تجهيز الملفات المحلية للإصدار " + version.id + ".");
        return version.id;
    }

    private void downloadLibraries(JSONArray libraries, File versionDir) throws Exception {
        if (libraries == null) return;
        File libsRoot = new File(gameDir, "libraries");
        for (int i = 0; i < libraries.length(); i++) {
            JSONObject lib = libraries.getJSONObject(i);
            if (!LibraryResolver.allowed(lib.optJSONArray("rules"))) continue;

            LibraryResolver.Artifact artifact = LibraryResolver.resolve(lib);
            if (artifact == null) continue;

            String path = artifact.path;
            File globalTarget = safePathUnder(libsRoot, path);
            File versionTarget = safePathUnder(new File(versionDir, "libs"), path);
            File target = globalTarget;

            String sha = artifact.sha1;
            // Some Maven metadata omits hashes. Reuse a non-empty cached artifact rather
            // than downloading the same file again every time a modded profile launches.
            if (globalTarget.isFile() && (sha == null || sha.isEmpty())
                    && globalTarget.length() > 0) {
                continue;
            }
            if (globalTarget.isFile() && sha != null && !sha.isEmpty()
                    && !sha1(globalTarget).equalsIgnoreCase(sha)) {
                target = versionTarget;
            }

            // Keep every resolved library inside its intended directory.
            File root = target.equals(versionTarget) ? versionDir : libsRoot;
            String canonicalRoot = root.getCanonicalPath() + File.separator;
            if (!target.getCanonicalPath().startsWith(canonicalRoot)) {
                throw new IOException("مسار مكتبة خارج مجلد التثبيت: " + path);
            }

            progress("مكتبة: " + new File(path).getName());
            download(artifact.url, target, sha);
        }
    }

    /**
     * Installs loader-specific Maven libraries. Any checksum-mismatch fallback is kept
     * inside the selected profile folder instead of overwriting shared verified files.
     */
    public void installLibraries(JSONObject metadata, String versionId) throws Exception {
        if (metadata == null || !isSafeVersionId(versionId)) {
            throw new IllegalArgumentException("بيانات مكتبات المحمّل غير صالحة.");
        }
        File versionDir = getVersionDirectory(versionId, true);
        downloadLibraries(metadata.optJSONArray("libraries"), versionDir);
        saveDownloadVerificationCache();
    }

    private void downloadAssets(JSONObject assetIndex) throws Exception {
        if (assetIndex == null) return;
        String id = assetIndex.optString("id", "");
        String url = assetIndex.optString("url", "");
        if (id.isEmpty() || url.isEmpty()) return;
        if (!id.matches("[A-Za-z0-9._-]{1,128}")) {
            throw new IOException("معرّف فهرس الأصول غير صالح.");
        }
        File assetsDir = new File(gameDir, "assets");
        File indexFile = safePathUnder(assetsDir, "indexes/" + id + ".json");
        progress("تنزيل فهرس الأصول " + id + "...");
        download(url, indexFile, assetIndex.optString("sha1", null));
        JSONObject index = new JSONObject(readText(indexFile));
        JSONObject objects = index.optJSONObject("objects");
        if (objects == null) return;
        File objectsDir = new File(assetsDir, "objects");
        File verificationFile = safePathUnder(assetsDir, ".litejava-asset-verification.properties");
        Properties verified = new Properties();
        if (verificationFile.isFile()) {
            try (InputStream in = new FileInputStream(verificationFile)) {
                verified.load(in);
            } catch (IOException ignored) { }
        }
        java.util.Iterator<String> keys = objects.keys();
        int count = 0;
        boolean cacheChanged = false;
        while (keys.hasNext()) {
            String name = keys.next();
            JSONObject obj = objects.getJSONObject(name);
            String hash = obj.optString("hash", "");
            if (!hash.matches("(?i)[0-9a-f]{40}")) {
                throw new IOException("بصمة أحد أصول Minecraft غير صالحة.");
            }
            File target = safePathUnder(objectsDir, hash.substring(0, 2) + "/" + hash);
            boolean valid = false;
            if (target.isFile()) {
                String stamp = target.length() + ":" + target.lastModified();
                valid = stamp.equals(verified.getProperty(hash));
                if (!valid && sha1(target).equalsIgnoreCase(hash)) {
                    verified.setProperty(hash, stamp);
                    cacheChanged = true;
                    valid = true;
                }
            }
            if (!valid) {
                String assetUrl = "https://resources.download.minecraft.net/" + hash.substring(0, 2) + "/" + hash;
                download(assetUrl, target, hash);
                verified.setProperty(hash, target.length() + ":" + target.lastModified());
                cacheChanged = true;
            }
            count++;
            if (count % 100 == 0) progress("الأصول: " + count + " / " + objects.length());
        }
        if (cacheChanged) {
            File parent = verificationFile.getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                throw new IOException("تعذر إنشاء مجلد فهرس تحقق الأصول");
            }
            writePropertiesAtomically(verificationFile, verified,
                    "Verified Minecraft asset file stamps");
        }
    }

    private boolean allowed(JSONArray rules) {
        return LibraryResolver.allowed(rules);
    }

    private JSONObject getJson(String url) throws Exception {
        HttpURLConnection c = open(url);
        try { return new JSONObject(read(c.getInputStream())); } finally { c.disconnect(); }
    }
    private HttpURLConnection open(String url) throws Exception {
        URL current = new URL(url);
        for (int redirects = 0; redirects <= 5; redirects++) {
            if (!"https".equalsIgnoreCase(current.getProtocol())
                    || current.getUserInfo() != null) {
                throw new IOException("تم رفض رابط أو تحويل تنزيل Minecraft غير آمن.");
            }
            HttpURLConnection connection = (HttpURLConnection) current.openConnection();
            connection.setConnectTimeout(20000);
            connection.setReadTimeout(30000);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("User-Agent", "LiteJavaLauncher/1.3");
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
                    throw new IOException("تحويل تنزيل Minecraft غير صالح أو تجاوز الحد المسموح.");
                }
                current = new URL(current, location.trim());
                continue;
            }
            if (code < 200 || code >= 300) {
                connection.disconnect();
                throw new IOException("HTTP " + code + " عند تنزيل " + url);
            }
            return connection;
        }
        throw new IOException("عدد تحويلات تنزيل Minecraft أكبر من الحد المسموح.");
    }
    private void download(String url, File target, String expectedSha1) throws Exception {
        if (target == null) throw new IOException("مسار تنزيل Minecraft غير محدد.");
        File requestedTarget = target.getAbsoluteFile();
        File parent = requestedTarget.getParentFile();
        if (parent == null) throw new IOException("مجلد ملف التنزيل غير صالح.");

        File requestedGameRoot = gameDir.getAbsoluteFile();
        File canonicalGameRoot = requestedGameRoot.getCanonicalFile();
        if (!requestedGameRoot.equals(canonicalGameRoot) || !canonicalGameRoot.isDirectory()) {
            throw new IOException("مجلد Minecraft المشترك غير موجود أو غير آمن.");
        }

        File requestedParent = parent.getAbsoluteFile();
        File canonicalParent = requestedParent.getCanonicalFile();
        if (!requestedParent.equals(canonicalParent)) {
            throw new IOException("مجلد تنزيل Minecraft يحتوي على رابط رمزي.");
        }
        String gamePrefix = canonicalGameRoot.getPath() + File.separator;
        if (!canonicalParent.equals(canonicalGameRoot)
                && !canonicalParent.getPath().startsWith(gamePrefix)) {
            throw new IOException("مسار تنزيل Minecraft خرج عن مجلد اللعبة المشترك.");
        }
        if (!canonicalParent.isDirectory() && !canonicalParent.mkdirs()) {
            throw new IOException("تعذر إنشاء مجلد التنزيل: " + canonicalParent);
        }
        if (!requestedParent.equals(requestedParent.getCanonicalFile())) {
            throw new IOException("مجلد تنزيل Minecraft تغيّر أثناء التجهيز.");
        }

        File safeTarget = new File(canonicalParent, requestedTarget.getName()).getAbsoluteFile();
        if (!safeTarget.equals(safeTarget.getCanonicalFile())) {
            throw new IOException("ملف تنزيل Minecraft يشير إلى رابط رمزي: " + safeTarget.getName());
        }
        File temp = new File(canonicalParent, safeTarget.getName() + ".part").getAbsoluteFile();
        if (!temp.equals(temp.getCanonicalFile())) {
            throw new IOException("ملف التنزيل المؤقت يشير إلى رابط رمزي: " + temp.getName());
        }

        // Validate the existing file path before hashing or reusing it.
        if (safeTarget.isFile() && expectedSha1 != null && !expectedSha1.isEmpty()) {
            String stamp = safeTarget.length() + ":" + safeTarget.lastModified();
            if (stamp.equals(verifiedDownloads.getProperty(expectedSha1))) return;
            if (sha1(safeTarget).equalsIgnoreCase(expectedSha1)) {
                verifiedDownloads.setProperty(expectedSha1, stamp);
                return;
            }
        }

        HttpURLConnection connection = null;
        boolean installed = false;
        try {
            connection = open(url);
            int expectedLength = connection.getContentLength();
            long downloadedBytes = 0L;
            long lastProgressAt = 0L;
            int lastReported = -1;
            try (InputStream in = new BufferedInputStream(connection.getInputStream());
                 FileOutputStream rawOutput = new FileOutputStream(temp, false)) {
                OutputStream out = new BufferedOutputStream(rawOutput);
                byte[] buffer = new byte[32768];
                int count;
                while ((count = in.read(buffer)) != -1) {
                    out.write(buffer, 0, count);
                    downloadedBytes += count;
                    long now = System.currentTimeMillis();
                    if (listener != null && (now - lastProgressAt >= 150L
                            || (expectedLength > 0 && downloadedBytes >= expectedLength))) {
                        listener.onDownloadProgress(safeTarget.getName(), downloadedBytes,
                                expectedLength > 0 ? expectedLength : -1L);
                        lastProgressAt = now;
                    }
                    if (listener != null && expectedLength > 0) {
                        int percent = (int) Math.min(100L,
                                downloadedBytes * 100L / expectedLength);
                        if (percent != lastReported) {
                            listener.onFileProgress(safeTarget.getName(), percent);
                            lastReported = percent;
                        }
                    } else if (listener != null && lastReported == -1) {
                        listener.onFileProgress(safeTarget.getName(), -1);
                        lastReported = -2;
                    }
                }
                out.flush();
                rawOutput.getFD().sync();
                out.close();
            }

            if (expectedLength >= 0 && downloadedBytes != expectedLength) {
                throw new IOException("حجم الملف بعد التنزيل غير مكتمل: "
                        + downloadedBytes + " / " + expectedLength + " بايت.");
            }
            if (expectedSha1 != null && !expectedSha1.isEmpty()
                    && !sha1(temp).equalsIgnoreCase(expectedSha1)) {
                throw new IOException("فشل التحقق SHA-1 للملف: " + safeTarget.getName());
            }

            // Re-check both entries immediately before the atomic same-filesystem replace.
            safeGameFile(safeTarget);
            safeGameFile(temp);
            try {
                android.system.Os.rename(temp.getAbsolutePath(), safeTarget.getAbsolutePath());
            } catch (android.system.ErrnoException renameError) {
                throw new IOException("تعذر اعتماد الملف المكتمل: " + safeTarget.getName(),
                        renameError);
            }
            installed = true;
            if (listener != null) listener.onDownloadProgress(safeTarget.getName(),
                    downloadedBytes, expectedLength > 0 ? expectedLength : downloadedBytes);
            if (expectedSha1 != null && !expectedSha1.isEmpty()) {
                verifiedDownloads.setProperty(expectedSha1,
                        safeTarget.length() + ":" + safeTarget.lastModified());
            }
            if (listener != null) listener.onFileProgress(safeTarget.getName(), 100);
        } catch (Exception error) {
            if (temp.exists() && !temp.delete()) {
                error.addSuppressed(new IOException("تعذر حذف الملف المؤقت: " + temp.getName()));
            }
            throw error;
        } finally {
            if (connection != null) connection.disconnect();
            if (!installed && temp.exists()) temp.delete();
        }
    }
    private void writePropertiesAtomically(File target, Properties properties, String comment)
            throws IOException {
        File safeTarget = safeGameFile(target);
        File parent = safeTarget.getParentFile();
        if (parent == null || !parent.isDirectory()) {
            throw new IOException("مجلد ملف التحقق غير موجود.");
        }
        File temporary = safeGameFile(new File(parent, safeTarget.getName() + ".part"));
        try (FileOutputStream output = new FileOutputStream(temporary, false)) {
            properties.store(output, comment);
            output.flush();
            output.getFD().sync();
        } catch (IOException writeError) {
            if (temporary.exists() && !temporary.delete()) {
                writeError.addSuppressed(new IOException("تعذر حذف ملف التحقق المؤقت."));
            }
            throw writeError;
        }
        try {
            safeGameFile(safeTarget);
            safeGameFile(temporary);
            android.system.Os.rename(temporary.getAbsolutePath(), safeTarget.getAbsolutePath());
        } catch (android.system.ErrnoException renameError) {
            if (temporary.exists() && !temporary.delete()) {
                renameError.addSuppressed(new IOException("تعذر حذف ملف التحقق المؤقت."));
            }
            throw new IOException("تعذر حفظ ملف التحقق بصورة ذرّية: " + safeTarget.getName(),
                    renameError);
        } catch (IOException validationError) {
            if (temporary.exists()) temporary.delete();
            throw validationError;
        }
    }

    private void saveDownloadVerificationCache() throws IOException {
        File parent = verificationFile.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("تعذر إنشاء مجلد سجل التحقق من الملفات");
        }
        writePropertiesAtomically(safeVerificationFile(), verifiedDownloads,
                "LiteJavaLauncher verified download stamps");
    }
    private String sha1(File f) throws Exception {
        File safeFile = safeGameFile(f);
        if (!safeFile.isFile()) throw new IOException("ملف Minecraft غير موجود للتحقق: " + safeFile.getName());
        MessageDigest md = MessageDigest.getInstance("SHA-1");
        try (InputStream in = new FileInputStream(safeFile)) { byte[] b = new byte[32768]; int n; while ((n = in.read(b)) != -1) md.update(b, 0, n); }
        StringBuilder s = new StringBuilder();
        for (byte b : md.digest()) s.append(String.format(Locale.US, "%02x", b & 255));
        return s.toString();
    }
    private String read(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] x = new byte[8192];
        int n;
        long total = 0L;
        while ((n = in.read(x)) != -1) {
            total += n;
            if (total > MAX_JSON_BYTES) {
                throw new IOException("بيانات Minecraft JSON أكبر من الحد المسموح.");
            }
            b.write(x, 0, n);
        }
        return b.toString("UTF-8");
    }
    private String readText(File f) throws IOException {
        File safe = safeGameFile(f);
        if (!safe.isFile()) throw new IOException("ملف Minecraft غير موجود: " + safe.getName());
        try (InputStream in = new FileInputStream(safe)) {
            return read(in);
        }
    }

    private void writeJson(File f, String s) throws IOException {
        File safe = safeGameFile(f);
        File parent = safe.getParentFile();
        if (parent == null || !parent.isDirectory()) {
            throw new IOException("مجلد ملف Minecraft غير موجود.");
        }
        File temporary = safeGameFile(new File(parent, safe.getName() + ".part"));
        try (FileOutputStream output = new FileOutputStream(temporary, false)) {
            Writer writer = new OutputStreamWriter(output, "UTF-8");
            writer.write(s);
            writer.flush();
            output.getFD().sync();
        } catch (IOException writeError) {
            if (temporary.exists() && !temporary.delete()) {
                writeError.addSuppressed(new IOException("تعذر حذف ملف JSON المؤقت."));
            }
            throw writeError;
        }
        try {
            safeGameFile(safe);
            safeGameFile(temporary);
            android.system.Os.rename(temporary.getAbsolutePath(), safe.getAbsolutePath());
        } catch (android.system.ErrnoException renameError) {
            if (temporary.exists() && !temporary.delete()) {
                renameError.addSuppressed(new IOException("تعذر حذف ملف JSON المؤقت."));
            }
            throw new IOException("تعذر حفظ بيانات Minecraft بصورة ذرّية: " + safe.getName(),
                    renameError);
        } catch (IOException validationError) {
            if (temporary.exists()) temporary.delete();
            throw validationError;
        }
    }
    private void progress(String s) { if (listener != null) listener.onProgress(s); }
}
