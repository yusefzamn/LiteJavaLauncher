package com.litejava.launcher.content;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Public Modrinth catalogue access for compatible mods, resource packs and shaders.
 * All downloads are hash-verified and staged before being moved into a profile.
 */
public final class ModrinthClient {
    public interface ProgressListener {
        void onProgress(String fileName, long downloadedBytes, long totalBytes);
    }
    private static final String API = "https://api.modrinth.com/v2";
    private static final String USER_AGENT =
            "yusefzamn/LiteJavaLauncher/2.0.0 (https://github.com/yusefzamn/LiteJavaLauncher)";
    private static final int CONNECT_TIMEOUT_MS = 12000;
    private static final int READ_TIMEOUT_MS = 25000;
    private static final int MAX_JSON_BYTES = 8 * 1024 * 1024;
    private static final long MAX_FILE_BYTES = 300L * 1024L * 1024L;
    private static final long MAX_TOTAL_BYTES = 512L * 1024L * 1024L;
    private static final int MAX_REQUIRED_DEPENDENCIES = 24;
    private static final int MAX_DEPENDENCY_DEPTH = 8;
    private static final byte[] TARGET_RESERVATION_MARKER =
            "LITEJAVA_MODRINTH_TARGET_RESERVATION_V1\\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII);

    private ModrinthClient() { }

    public static JSONArray searchProjects(String query, String projectType,
                                           String gameVersion, String loader)
            throws IOException {
        return searchProjects(query, projectType, gameVersion, loader, 0);
    }

    /** Fetches one Modrinth search page. The caller requests the next offset as the user scrolls. */
    public static JSONArray searchProjects(String query, String projectType,
                                           String gameVersion, String loader, int offset)
            throws IOException {
        if (offset < 0 || offset > 100000) {
            throw new IOException("موضع صفحة Modrinth غير صالح.");
        }
        if (!isSupportedProjectType(projectType)) {
            throw new IOException("نوع محتوى Modrinth غير مدعوم.");
        }
        JSONArray facets = new JSONArray();
        facets.put(new JSONArray().put("project_type:" + projectType));
        if (gameVersion != null && !gameVersion.trim().isEmpty()) {
            facets.put(new JSONArray().put("versions:" + safeFacetValue(gameVersion)));
        }
        if ("mod".equals(projectType) && isSupportedLoader(loader)) {
            facets.put(new JSONArray().put("categories:" + loader.toLowerCase(Locale.ROOT)));
        }

        StringBuilder address = new StringBuilder(API).append("/search?limit=24&offset=")
                .append(offset).append("&index=downloads");
        if (query != null && !query.trim().isEmpty()) {
            address.append("&query=").append(urlEncode(query.trim()));
        }
        address.append("&facets=").append(urlEncode(facets.toString()));
        try {
            JSONObject response = new JSONObject(readText(address.toString(), MAX_JSON_BYTES));
            JSONArray hits = response.optJSONArray("hits");
            return hits == null ? new JSONArray() : hits;
        } catch (JSONException error) {
            throw new IOException("استجابة Modrinth غير مفهومة.", error);
        }
    }

    public static JSONArray getCompatibleVersions(String projectId, String gameVersion,
                                                   String loader, String projectType)
            throws IOException {
        if (projectId == null || !projectId.matches("[A-Za-z0-9]{8}")) {
            throw new IOException("معرّف المشروع غير صالح.");
        }
        if (gameVersion == null || !gameVersion.matches("[A-Za-z0-9._-]{1,64}")) {
            throw new IOException("اختار إصدار Minecraft صحيح الأول.");
        }
        StringBuilder address = new StringBuilder(API).append("/project/")
                .append(projectId).append("/version?game_versions=")
                .append(urlEncode(new JSONArray().put(gameVersion).toString()))
                .append("&include_changelog=false");
        if ("mod".equals(projectType) && isSupportedLoader(loader)) {
            address.append("&loaders=")
                    .append(urlEncode(new JSONArray().put(loader.toLowerCase(Locale.ROOT)).toString()));
        }
        try {
            return new JSONArray(readText(address.toString(), MAX_JSON_BYTES));
        } catch (JSONException error) {
            throw new IOException("تعذر قراءة إصدارات المشروع.", error);
        }
    }

    private static JSONObject getVersionById(String versionId) throws IOException {
        if (versionId == null || !versionId.matches("[A-Za-z0-9]{8}")) {
            throw new IOException("إصدار اعتماد مطلوب لكنه غير معروف.");
        }
        try {
            return new JSONObject(readText(API + "/version/" + versionId, MAX_JSON_BYTES));
        } catch (JSONException error) {
            throw new IOException("تعذر قراءة إصدار اعتماد مطلوب.", error);
        }
    }

    /**
     * Installs one compatible version and its required Modrinth dependencies.
     * Files are verified in a staging directory; no partial install is left behind.
     */
    public static List<String> installVersion(JSONObject version, File targetDirectory,
                                               String contentType, String loader,
                                               String gameVersion) throws IOException {
        return installVersion(version, targetDirectory, contentType, loader, gameVersion, null);
    }

    public static List<String> installVersion(JSONObject version, File targetDirectory,
                                               String contentType, String loader,
                                               String gameVersion, ProgressListener progressListener)
            throws IOException {
        if (version == null) throw new IOException("مفيش إصدار محدد للتثبيت.");
        String expectedExtension = extensionFor(contentType);
        if (targetDirectory == null) throw new IOException("مجلد المحتوى غير محدد.");
        File requestedTarget = targetDirectory.getAbsoluteFile();
        File target = requestedTarget.getCanonicalFile();
        if (!requestedTarget.equals(target)) {
            throw new IOException("مجلد المحتوى يشير إلى رابط رمزي غير آمن.");
        }
        if (!target.isDirectory() && !target.mkdirs()) {
            throw new IOException("تعذر تجهيز مجلد المحتوى.");
        }
        if (!target.isDirectory() || !requestedTarget.equals(requestedTarget.getCanonicalFile())) {
            throw new IOException("مجلد المحتوى غير صالح أو تغيّر مساره.");
        }

        LinkedHashMap<String, JSONObject> files = new LinkedHashMap<>();
        Set<String> visitedVersions = new HashSet<>();
        collectVersionFiles(version, contentType, loader, gameVersion,
                files, visitedVersions, 0);
        if (files.isEmpty()) throw new IOException("الإصدار مفيهوش ملف مناسب للتنزيل.");

        File staging = new File(target, ".modrinth-" + UUID.randomUUID().toString()).getAbsoluteFile();
        if (!staging.mkdir()) throw new IOException("تعذر تجهيز مجلد التنزيل المؤقت.");
        File canonicalStage = staging.getCanonicalFile();
        if (!staging.equals(canonicalStage) || !target.equals(canonicalStage.getParentFile())) {
            deleteTree(staging);
            throw new IOException("مسار التنزيل المؤقت خارج مجلد البروفايل.");
        }

        List<File> installed = new ArrayList<>();
        List<JSONObject> installedMetadata = new ArrayList<>();
        List<String> installedNames = new ArrayList<>();
        long totalBytes = 0L;
        try {
            int index = 0;
            for (JSONObject metadata : files.values()) {
                String fileName = safeFileName(metadata.optString("filename", ""));
                if (!fileName.toLowerCase(Locale.ROOT).endsWith(expectedExtension)) {
                    throw new IOException("امتداد ملف Modrinth مش مناسب: " + fileName);
                }
                long expectedSize = metadata.optLong("size", -1L);
                if (expectedSize > MAX_FILE_BYTES || expectedSize < -1L) {
                    throw new IOException("حجم الملف أكبر من الحد المسموح.");
                }
                if (expectedSize > 0L) {
                    totalBytes += expectedSize;
                    if (totalBytes > MAX_TOTAL_BYTES) {
                        throw new IOException("إجمالي ملفات الإصدار واعتماداته أكبر من الحد المسموح.");
                    }
                }

                File stagedFile = new File(staging,
                        String.format(Locale.US, "%02d-%s", index++, fileName)).getAbsoluteFile();
                if (!stagedFile.equals(stagedFile.getCanonicalFile())
                        || !staging.equals(stagedFile.getCanonicalFile().getParentFile())) {
                    throw new IOException("مسار ملف Modrinth المؤقت غير آمن.");
                }
                downloadAndVerify(metadata, stagedFile, progressListener);
                long actualSize = stagedFile.length();
                if (expectedSize >= 0L && actualSize != expectedSize) {
                    throw new IOException("حجم الملف بعد التنزيل مش مطابق لبيانات Modrinth.");
                }
                if (expectedSize < 0L) totalBytes += actualSize;
                if (totalBytes > MAX_TOTAL_BYTES) {
                    throw new IOException("إجمالي التنزيلات أكبر من 512 MB.");
                }
                validateArchive(stagedFile, contentType, loader);
            }

            List<JSONObject> orderedMetadata = new ArrayList<>(files.values());
            index = 0;
            File[] stagedFiles = staging.listFiles();
            if (stagedFiles == null || stagedFiles.length != files.size()) {
                throw new IOException("ملفات التنزيل المؤقتة ناقصة.");
            }
            java.util.Arrays.sort(stagedFiles, (a, b) -> a.getName().compareTo(b.getName()));
            int metadataIndex = 0;
            for (File stagedFile : stagedFiles) {
                if (!stagedFile.isFile()) throw new IOException("عنصر غير متوقع في مجلد التنزيل.");
                if (metadataIndex >= orderedMetadata.size()) {
                    throw new IOException("عدد ملفات التنزيل المؤقتة غير مطابق للبيانات.");
                }
                JSONObject metadata = orderedMetadata.get(metadataIndex++);
                String originalName = stagedFile.getName().replaceFirst("^\\d{2}-", "");
                File existing = new File(target, originalName).getAbsoluteFile();
                if (!existing.equals(existing.getCanonicalFile())) {
                    throw new IOException("الملف الموجود في البروفايل يشير إلى رابط رمزي: "
                            + originalName);
                }
                if (existing.isFile() && matchesExpectedFile(existing, metadata)) {
                    if (!stagedFile.delete()) {
                        throw new IOException("تعذر حذف نسخة التنزيل المكررة: " + originalName);
                    }
                    installedNames.add(existing.getName());
                    continue;
                }

                File destination = reserveUniqueTarget(target, originalName).getAbsoluteFile();
                try {
                    if (!target.equals(destination.getParentFile())
                            || !destination.equals(destination.getCanonicalFile())
                            || !isOwnedReservation(destination)
                            || !stagedFile.equals(stagedFile.getCanonicalFile())) {
                        throw new IOException("مسار تثبيت Modrinth النهائي غير آمن.");
                    }
                    android.system.Os.rename(stagedFile.getAbsolutePath(),
                            destination.getAbsolutePath());
                } catch (android.system.ErrnoException renameError) {
                    deleteEmptyReservation(destination);
                    throw new IOException("تعذر اعتماد الملف في مجلد البروفايل: "
                            + originalName, renameError);
                } catch (IOException validationError) {
                    deleteEmptyReservation(destination);
                    throw validationError;
                }
                installed.add(destination);
                installedMetadata.add(metadata);
                installedNames.add(destination.getName());
            }
            return installedNames;
        } catch (Exception error) {
            for (int i = 0; i < installed.size(); i++) {
                File file = installed.get(i);
                try {
                    if (file.isFile() && matchesExpectedFile(file, installedMetadata.get(i))) {
                        file.delete();
                    }
                } catch (IOException ignored) { }
            }
            if (error instanceof IOException) throw (IOException) error;
            throw new IOException("فشل تثبيت محتوى Modrinth.", error);
        } finally {
            deleteTree(staging);
        }
    }

    private static void collectVersionFiles(JSONObject version, String contentType,
                                            String loader, String gameVersion,
                                            LinkedHashMap<String, JSONObject> collected,
                                            Set<String> visited, int depth) throws IOException {
        if (depth > MAX_DEPENDENCY_DEPTH) {
            throw new IOException("سلسلة اعتماد المودات أعمق من الحد الآمن.");
        }
        String versionId = version.optString("id", "");
        if (versionId == null || !versionId.matches("[A-Za-z0-9]{8}")) {
            throw new IOException("معرّف إصدار Modrinth غير صالح.");
        }
        if (!visited.add(versionId)) return;
        if (visited.size() > MAX_REQUIRED_DEPENDENCIES + 1) {
            throw new IOException("الإصدار يطلب عدد اعتمادات أكبر من الحد الآمن.");
        }
        ensureVersionCompatible(version, contentType, loader, gameVersion);

        JSONObject primary = chooseFile(version.optJSONArray("files"), extensionFor(contentType));
        if (primary == null) throw new IOException("الإصدار مفيهوش ملف " + extensionFor(contentType) + ".");
        String key = primary.optJSONObject("hashes") == null
                ? versionId : primary.optJSONObject("hashes").optString("sha512",
                        primary.optJSONObject("hashes").optString("sha1", versionId));
        collected.put(key, primary);

        if (!"mods".equals(contentType)) return;
        JSONArray dependencies = version.optJSONArray("dependencies");
        if (dependencies == null) return;
        for (int i = 0; i < dependencies.length(); i++) {
            JSONObject dependency = dependencies.optJSONObject(i);
            if (dependency == null || !"required".equals(dependency.optString("dependency_type"))) {
                continue;
            }
            String exactVersionId = dependency.isNull("version_id")
                    ? "" : dependency.optString("version_id", "");
            String projectId = dependency.isNull("project_id")
                    ? "" : dependency.optString("project_id", "");
            if ("null".equalsIgnoreCase(exactVersionId)) exactVersionId = "";
            if ("null".equalsIgnoreCase(projectId)) projectId = "";
            JSONObject compatible;
            if (!exactVersionId.isEmpty()) {
                compatible = getVersionById(exactVersionId);
            } else if (!projectId.isEmpty()) {
                JSONArray versions = getCompatibleVersions(projectId, gameVersion, loader, "mod");
                compatible = chooseReleaseVersion(versions);
                if (compatible == null) {
                    throw new IOException("مش لاقي إصدار متوافق لأحد الاعتمادات المطلوبة: "
                            + dependency.optString("file_name", projectId));
                }
            } else {
                throw new IOException("في اعتماد مطلوب خارجي مش متاح للتثبيت التلقائي: "
                        + dependency.optString("file_name", "unknown"));
            }
            collectVersionFiles(compatible, contentType, loader, gameVersion,
                    collected, visited, depth + 1);
        }
    }

    private static JSONObject chooseReleaseVersion(JSONArray versions) {
        if (versions == null) return null;
        JSONObject firstNonRelease = null;
        for (int i = 0; i < versions.length(); i++) {
            JSONObject version = versions.optJSONObject(i);
            if (version == null) continue;
            if ("release".equals(version.optString("version_type", "release"))) return version;
            if (firstNonRelease == null) firstNonRelease = version;
        }
        return firstNonRelease;
    }

    private static JSONObject chooseFile(JSONArray files, String extension) {
        if (files == null) return null;
        JSONObject fallback = null;
        for (int i = 0; i < files.length(); i++) {
            JSONObject file = files.optJSONObject(i);
            if (file == null) continue;
            String name = file.optString("filename", "").toLowerCase(Locale.ROOT);
            if (!name.endsWith(extension)) continue;
            if (file.optBoolean("primary", false)) return file;
            if (fallback == null) fallback = file;
        }
        return fallback;
    }

    private static void ensureVersionCompatible(JSONObject version, String contentType,
                                                String loader, String gameVersion) throws IOException {
        if (gameVersion == null || !gameVersion.matches("[A-Za-z0-9._-]{1,64}")) {
            throw new IOException("إصدار Minecraft المطلوب غير صالح.");
        }
        JSONArray gameVersions = version.optJSONArray("game_versions");
        if (gameVersions == null || !contains(gameVersions, gameVersion)) {
            throw new IOException("بيانات Modrinth لا تثبت توافق الملف مع Minecraft "
                    + gameVersion + ".");
        }
        if ("mods".equals(contentType)) {
            if (!"fabric".equals(loader) && !"quilt".equals(loader)) {
                throw new IOException("اللودر المحدد غير مدعوم لتثبيت المودات.");
            }
            JSONArray loaders = version.optJSONArray("loaders");
            if (loaders == null || !contains(loaders, loader)) {
                throw new IOException("بيانات Modrinth لا تثبت توافق المود مع اللودر " + loader + ".");
            }
        }
    }

    private static boolean contains(JSONArray values, String expected) {
        if (values == null || expected == null) return false;
        for (int i = 0; i < values.length(); i++) {
            if (expected.equalsIgnoreCase(values.optString(i))) return true;
        }
        return false;
    }

    private static boolean matchesExpectedFile(File file, JSONObject metadata)
            throws IOException {
        long expectedSize = metadata.optLong("size", -1L);
        if (expectedSize >= 0L && file.length() != expectedSize) return false;
        JSONObject hashes = metadata.optJSONObject("hashes");
        if (hashes == null) return false;
        String expectedSha512 = hashes.optString("sha512", "");
        String algorithm;
        String expected;
        if (!expectedSha512.isEmpty()) {
            algorithm = "SHA-512";
            expected = expectedSha512;
        } else {
            algorithm = "SHA-1";
            expected = hashes.optString("sha1", "");
        }
        if (expected.isEmpty()) return false;
        MessageDigest digest = digest(algorithm);
        try (InputStream input = new FileInputStream(file)) {
            byte[] buffer = new byte[32768];
            int count;
            while ((count = input.read(buffer)) != -1) {
                digest.update(buffer, 0, count);
            }
        }
        return expected.equalsIgnoreCase(toHex(digest.digest()));
    }

    private static void downloadAndVerify(JSONObject metadata, File destination,
                                          ProgressListener progressListener) throws IOException {
        String address = metadata.optString("url", "");
        URL parsed;
        try {
            parsed = new URL(address);
        } catch (Exception error) {
            throw new IOException("رابط التنزيل غير صالح.", error);
        }
        if (!"https".equalsIgnoreCase(parsed.getProtocol())
                || !"cdn.modrinth.com".equalsIgnoreCase(parsed.getHost())) {
            throw new IOException("رابط الملف مش من CDN الآمن لـ Modrinth.");
        }

        JSONObject hashes = metadata.optJSONObject("hashes");
        if (hashes == null) throw new IOException("بيانات التحقق من الملف ناقصة.");
        String expectedSha512 = hashes.optString("sha512", "");
        String expectedSha1 = hashes.optString("sha1", "");
        if (expectedSha512.isEmpty() && expectedSha1.isEmpty()) {
            throw new IOException("Modrinth لم يوفر بصمة للتحقق من الملف.");
        }

        File safeParent = destination.getAbsoluteFile().getParentFile();
        if (safeParent == null || !safeParent.isDirectory()
                || !safeParent.equals(safeParent.getCanonicalFile())) {
            throw new IOException("مجلد ملف Modrinth المؤقت غير آمن.");
        }
        File safeDestination = destination.getAbsoluteFile();
        if (!safeDestination.equals(safeDestination.getCanonicalFile())
                || !safeParent.equals(safeDestination.getCanonicalFile().getParentFile())) {
            throw new IOException("ملف Modrinth المؤقت يشير إلى رابط رمزي.");
        }

        HttpURLConnection connection = null;
        try {
            connection = openModrinthConnection(parsed, "application/octet-stream");
            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) {
                throw new IOException("خادم Modrinth رجّع HTTP " + status + ".");
            }
            URL finalUrl = connection.getURL();
            if (!"https".equalsIgnoreCase(finalUrl.getProtocol())
                    || !isModrinthHost(finalUrl.getHost())) {
                throw new IOException("رابط التنزيل النهائي مش تابع لدومين Modrinth الآمن.");
            }
            int responseLength = connection.getContentLength();
            if (responseLength > MAX_FILE_BYTES) {
                throw new IOException("حجم الملف أكبر من 300 MB.");
            }
            MessageDigest sha512 = digest("SHA-512");
            MessageDigest sha1 = digest("SHA-1");
            long total = 0L;
            long lastProgressAt = 0L;
            String progressName = metadata.optString("filename", destination.getName());
            try (InputStream input = connection.getInputStream();
                 FileOutputStream output = new FileOutputStream(destination)) {
                byte[] buffer = new byte[32768];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    total += count;
                    if (total > MAX_FILE_BYTES) throw new IOException("حجم الملف تجاوز 300 MB.");
                    sha512.update(buffer, 0, count);
                    sha1.update(buffer, 0, count);
                    output.write(buffer, 0, count);
                    long now = System.currentTimeMillis();
                    if (progressListener != null && (now - lastProgressAt >= 150L
                            || (responseLength > 0 && total >= responseLength))) {
                        progressListener.onProgress(progressName, total, responseLength);
                        lastProgressAt = now;
                    }
                }
                output.flush();
                output.getFD().sync();
            }
            if (responseLength >= 0L && total != responseLength) {
                throw new IOException("التنزيل لم يكتمل.");
            }
            if (progressListener != null) {
                progressListener.onProgress(progressName, total,
                        responseLength >= 0L ? responseLength : total);
            }
            String actual512 = toHex(sha512.digest());
            String actual1 = toHex(sha1.digest());
            if (!expectedSha512.isEmpty() && !expectedSha512.equalsIgnoreCase(actual512)) {
                throw new IOException("فشل التحقق SHA-512؛ تم رفض الملف.");
            }
            if (expectedSha512.isEmpty() && !expectedSha1.equalsIgnoreCase(actual1)) {
                throw new IOException("فشل التحقق SHA-1؛ تم رفض الملف.");
            }
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static void validateArchive(File file, String contentType, String loader)
            throws IOException {
        final long maxEntryBytes = 300L * 1024L * 1024L;
        final long maxExpandedBytes = 512L * 1024L * 1024L;
        try (ZipFile archive = new ZipFile(file)) {
            Enumeration<? extends ZipEntry> entries = archive.entries();
            Set<String> names = new HashSet<>();
            int count = 0;
            long totalExpanded = 0L;
            ZipEntry fabricDescriptor = null;
            ZipEntry quiltDescriptor = null;
            ZipEntry resourcePackMetadata = null;
            boolean shaderProgram = false;
            byte[] buffer = new byte[32768];
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (++count > 30000) throw new IOException("الأرشيف فيه عناصر أكتر من الحد المسموح.");
                String name = entry.getName();
                validateArchivePath(name);
                if (!names.add(name)) throw new IOException("الأرشيف فيه مسارات مكررة.");
                if ("fabric.mod.json".equals(name)) fabricDescriptor = entry;
                if ("quilt.mod.json".equals(name)) quiltDescriptor = entry;
                if ("pack.mcmeta".equals(name)) resourcePackMetadata = entry;
                String lowerName = name.toLowerCase(Locale.ROOT);
                if (lowerName.startsWith("shaders/")
                        && (lowerName.endsWith(".vsh") || lowerName.endsWith(".fsh")
                        || lowerName.endsWith(".gsh") || lowerName.endsWith(".csh")
                        || lowerName.endsWith(".tcs") || lowerName.endsWith(".tes")
                        || lowerName.endsWith(".glsl"))) {
                    shaderProgram = true;
                }
                if (entry.getSize() > maxEntryBytes) {
                    throw new IOException("أحد عناصر الأرشيف أكبر من الحد المسموح بعد فك الضغط.");
                }
                try (InputStream input = archive.getInputStream(entry)) {
                    int read;
                    long entryBytes = 0L;
                    while ((read = input.read(buffer)) != -1) {
                        entryBytes += read;
                        totalExpanded += read;
                        if (entryBytes > maxEntryBytes || totalExpanded > maxExpandedBytes) {
                            throw new IOException("حجم الأرشيف بعد فك الضغط أكبر من الحد المسموح.");
                        }
                    }
                }
            }
            if (count == 0) throw new IOException("الملف المضغوط فارغ.");
            if ("mods".equals(contentType)) {
                boolean valid = false;
                if ("fabric".equals(loader) && fabricDescriptor != null) {
                    valid = hasValidModDescriptor(readZipJson(archive, fabricDescriptor,
                            "fabric.mod.json"), false);
                } else if ("quilt".equals(loader)) {
                    if (quiltDescriptor != null) {
                        valid = hasValidModDescriptor(readZipJson(archive, quiltDescriptor,
                                "quilt.mod.json"), true);
                    } else if (fabricDescriptor != null) {
                        valid = hasValidModDescriptor(readZipJson(archive, fabricDescriptor,
                                "fabric.mod.json"), false);
                    }
                }
                if (!valid) {
                    throw new IOException("ملف JAR مفيهوش بيانات مود صالحة للودر " + loader + ".");
                }
            } else if ("resourcepacks".equals(contentType)) {
                if (resourcePackMetadata == null
                        || !hasValidResourcePackMetadata(readZipJson(archive,
                                resourcePackMetadata, "pack.mcmeta"))) {
                    throw new IOException("بيانات pack.mcmeta في حزمة الموارد غير صالحة.");
                }
            } else if ("shaderpacks".equals(contentType) && !shaderProgram) {
                throw new IOException("حزمة الشيدر مفيهاش ملفات تظليل معروفة داخل مجلد shaders.");
            }
        } catch (java.util.zip.ZipException error) {
            throw new IOException("الملف تالف أو مش ZIP/JAR صالح.", error);
        }
    }

    private static JSONObject readZipJson(ZipFile archive, ZipEntry entry, String label)
            throws IOException {
        if (entry == null) throw new IOException("ملف " + label + " غير موجود.");
        final long maxBytes = 1024L * 1024L;
        if (entry.getSize() > maxBytes) {
            throw new IOException("ملف " + label + " أكبر من الحد المسموح.");
        }
        java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        long total = 0L;
        try (InputStream input = archive.getInputStream(entry)) {
            int count;
            while ((count = input.read(buffer)) != -1) {
                total += count;
                if (total > maxBytes) throw new IOException("ملف " + label + " أكبر من الحد المسموح.");
                output.write(buffer, 0, count);
            }
        }
        try {
            return new JSONObject(output.toString("UTF-8"));
        } catch (Exception error) {
            throw new IOException("ملف " + label + " مش بصيغة JSON سليمة.", error);
        }
    }

    private static boolean hasValidModDescriptor(JSONObject descriptor, boolean quiltDescriptor) {
        if (descriptor == null) return false;
        JSONObject values = descriptor;
        if (quiltDescriptor) {
            values = descriptor.optJSONObject("quilt_loader");
            if (values == null) return false;
        }
        String id = values.optString("id", "");
        String version = values.optString("version", "");
        return id.matches("[a-z][a-z0-9_.-]{0,63}")
                && !version.trim().isEmpty() && version.length() <= 128;
    }

    private static boolean hasValidResourcePackMetadata(JSONObject root) {
        if (root == null) return false;
        JSONObject pack = root.optJSONObject("pack");
        if (pack == null) return false;
        Object format = pack.opt("pack_format");
        return format instanceof Number && ((Number) format).intValue() > 0;
    }

    private static void validateArchivePath(String name) throws IOException {
        if (name == null || name.isEmpty() || name.startsWith("/")
                || name.indexOf('\\') >= 0 || name.indexOf(':') >= 0) {
            throw new IOException("الأرشيف يحتوي على مسار غير آمن.");
        }
        String[] segments = name.split("/", -1);
        for (String segment : segments) {
            if (segment.isEmpty() && !name.endsWith("/")) {
                throw new IOException("الأرشيف يحتوي على مسار فارغ.");
            }
            if (".".equals(segment) || "..".equals(segment)) {
                throw new IOException("الأرشيف يحتوي على مسار خارج المجلد.");
            }
        }
    }

    private static File reserveUniqueTarget(File directory, String name) throws IOException {
        if (directory == null || !directory.isDirectory()
                || !directory.equals(directory.getCanonicalFile())) {
            throw new IOException("مجلد تثبيت Modrinth غير آمن.");
        }
        int dot = name.lastIndexOf('.');
        String stem = dot > 0 ? name.substring(0, dot) : name;
        String extension = dot > 0 ? name.substring(dot) : "";
        for (int suffix = 0; suffix < 10000; suffix++) {
            String candidateName = suffix == 0 ? name : stem + "-" + suffix + extension;
            File candidate = new File(directory, candidateName).getAbsoluteFile();
            if (!directory.equals(candidate.getParentFile())
                    || !candidate.equals(candidate.getCanonicalFile())) {
                throw new IOException("مسار ملف Modrinth النهائي غير آمن.");
            }
            try {
                if (candidate.createNewFile()) {
                    try (FileOutputStream output = new FileOutputStream(candidate, false)) {
                        output.write(TARGET_RESERVATION_MARKER);
                        output.flush();
                        output.getFD().sync();
                    } catch (IOException markerError) {
                        if (candidate.isFile() && candidate.length() == 0L) candidate.delete();
                        throw markerError;
                    }
                    return candidate;
                }
            } catch (IOException error) {
                throw new IOException("تعذر حجز اسم ملف Modrinth: " + candidateName, error);
            }
        }
        throw new IOException("لم يتم العثور على اسم متاح لملف Modrinth.");
    }

    private static boolean isOwnedReservation(File file) throws IOException {
        if (file == null || !file.isFile() || !file.equals(file.getCanonicalFile())
                || file.length() == 0L || file.length() > TARGET_RESERVATION_MARKER.length) {
            return false;
        }
        byte[] actual = new byte[(int) file.length()];
        try (InputStream input = new FileInputStream(file)) {
            int offset = 0;
            while (offset < actual.length) {
                int count = input.read(actual, offset, actual.length - offset);
                if (count < 0) return false;
                offset += count;
            }
            if (input.read() >= 0) return false;
        }
        for (int i = 0; i < actual.length; i++) {
            if (actual[i] != TARGET_RESERVATION_MARKER[i]) return false;
        }
        return true;
    }

    private static void deleteEmptyReservation(File file) {
        if (file == null) return;
        try {
            if (isOwnedReservation(file)) file.delete();
        } catch (IOException ignored) { }
    }

    private static String extensionFor(String contentType) throws IOException {
        if ("mods".equals(contentType)) return ".jar";
        if ("resourcepacks".equals(contentType) || "shaderpacks".equals(contentType)) return ".zip";
        throw new IOException("تنزيل النوع ده من Modrinth مش مدعوم.");
    }

    private static boolean isSupportedProjectType(String type) {
        return "mod".equals(type) || "resourcepack".equals(type) || "shader".equals(type);
    }

    private static boolean isSupportedLoader(String loader) {
        return "fabric".equals(loader) || "quilt".equals(loader);
    }

    private static String safeFacetValue(String value) throws IOException {
        if (value == null || !value.matches("[A-Za-z0-9._-]{1,64}")) {
            throw new IOException("قيمة فلتر التوافق غير صالحة.");
        }
        return value;
    }

    private static String safeFileName(String value) throws IOException {
        if (value == null || value.trim().isEmpty()) throw new IOException("اسم الملف غير موجود.");
        String name = value.replaceAll("[^A-Za-z0-9._-]", "_");
        if (name.startsWith(".") || name.contains("..") || name.length() > 180) {
            throw new IOException("اسم الملف غير آمن.");
        }
        return name;
    }

    private static String urlEncode(String value) throws IOException {
        try {
            return URLEncoder.encode(value, "UTF-8");
        } catch (Exception error) {
            throw new IOException("تعذر ترميز رابط Modrinth.", error);
        }
    }

    private static boolean isModrinthHost(String host) {
        if (host == null) return false;
        String normalized = host.toLowerCase(Locale.ROOT);
        return "modrinth.com".equals(normalized) || normalized.endsWith(".modrinth.com");
    }

    private static HttpURLConnection openModrinthConnection(URL initial, String accept)
            throws IOException {
        URL current = initial;
        for (int redirects = 0; redirects <= 5; redirects++) {
            if (!"https".equalsIgnoreCase(current.getProtocol())
                    || current.getUserInfo() != null
                    || !isModrinthHost(current.getHost())) {
                throw new IOException("رابط أو تحويل Modrinth خرج عن النطاق الآمن.");
            }
            HttpURLConnection connection = (HttpURLConnection) current.openConnection();
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("User-Agent", USER_AGENT);
            connection.setRequestProperty("Accept", accept);
            int status;
            try {
                status = connection.getResponseCode();
            } catch (Exception error) {
                connection.disconnect();
                throw new IOException("تعذر الاتصال بخدمة Modrinth.", error);
            }
            if (status == HttpURLConnection.HTTP_MOVED_PERM
                    || status == HttpURLConnection.HTTP_MOVED_TEMP
                    || status == HttpURLConnection.HTTP_SEE_OTHER
                    || status == 307 || status == 308) {
                String location = connection.getHeaderField("Location");
                connection.disconnect();
                if (location == null || location.trim().isEmpty() || redirects == 5) {
                    throw new IOException("تحويل Modrinth غير صالح أو تجاوز الحد المسموح.");
                }
                try {
                    current = new URL(current, location.trim());
                } catch (Exception error) {
                    throw new IOException("عنوان تحويل Modrinth غير صالح.", error);
                }
                continue;
            }
            return connection;
        }
        throw new IOException("عدد تحويلات Modrinth أكبر من الحد المسموح.");
    }

    private static String readText(String address, int maxBytes) throws IOException {
        URL url;
        try {
            url = new URL(address);
        } catch (Exception error) {
            throw new IOException("عنوان Modrinth غير صالح.", error);
        }
        if (!"https".equalsIgnoreCase(url.getProtocol())
                || !"api.modrinth.com".equalsIgnoreCase(url.getHost())) {
            throw new IOException("تم رفض عنوان API غير موثوق.");
        }
        HttpURLConnection connection = null;
        try {
            connection = openModrinthConnection(url, "application/json");
            int status = connection.getResponseCode();
            InputStream stream = status >= 200 && status < 300
                    ? connection.getInputStream() : connection.getErrorStream();
            URL finalUrl = connection.getURL();
            if (!"https".equalsIgnoreCase(finalUrl.getProtocol())
                    || !isModrinthHost(finalUrl.getHost())) {
                throw new IOException("تحويل API خرج من نطاق Modrinth الآمن.");
            }
            String body = readLimited(stream, maxBytes);
            if (status < 200 || status >= 300) {
                String detail = body.length() > 300 ? body.substring(0, 300) : body;
                throw new IOException("Modrinth HTTP " + status + ": " + detail);
            }
            return body;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static String readLimited(InputStream input, int maxBytes) throws IOException {
        if (input == null) return "";
        try (InputStream stream = input; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[16384];
            int count;
            int total = 0;
            while ((count = stream.read(buffer)) != -1) {
                total += count;
                if (total > maxBytes) throw new IOException("استجابة Modrinth أكبر من الحد المسموح.");
                output.write(buffer, 0, count);
            }
            return output.toString("UTF-8");
        }
    }

    private static MessageDigest digest(String algorithm) throws IOException {
        try {
            return MessageDigest.getInstance(algorithm);
        } catch (Exception error) {
            throw new IOException("خوارزمية التحقق مش متاحة: " + algorithm, error);
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder value = new StringBuilder(bytes.length * 2);
        for (byte item : bytes) value.append(String.format(Locale.ROOT, "%02x", item & 0xff));
        return value.toString();
    }

    /**
     * Removes only Modrinth staging folders and zero-byte target reservations left
     * by a force-stopped install. Completed files with content are preserved.
     */
    public static int cleanupInterruptedInstalls(File targetDirectory) throws IOException {
        if (targetDirectory == null) throw new IOException("مجلد المحتوى غير محدد.");
        File requested = targetDirectory.getAbsoluteFile();
        File target = requested.getCanonicalFile();
        if (!requested.equals(target) || !target.isDirectory()) {
            throw new IOException("مجلد المحتوى غير موجود أو غير آمن.");
        }
        int cleaned = 0;
        File[] children = target.listFiles();
        if (children == null) return 0;
        for (File child : children) {
            String name = child.getName();
            if (name.matches("\\.modrinth-[A-Fa-f0-9-]{36}")) {
                deleteTree(child);
                if (!child.exists()) cleaned++;
                continue;
            }
            try {
                if (isOwnedReservation(child) && child.delete()) cleaned++;
            } catch (IOException unsafeReservation) {
                // Unknown files are preserved; cleanup only removes our exact marker.
            }
        }
        return cleaned;
    }

    private static void deleteTree(File directory) {
        if (directory == null || !directory.exists()) return;
        File canonical;
        try {
            canonical = directory.getCanonicalFile();
        } catch (IOException error) {
            directory.delete();
            return;
        }
        if (!canonical.equals(directory.getAbsoluteFile())) {
            // A staging link is removed as a link; its destination is never traversed.
            directory.delete();
            return;
        }
        if (canonical.isDirectory()) {
            File[] children = canonical.listFiles();
            if (children != null) {
                for (File child : children) deleteTree(child);
            }
        }
        canonical.delete();
    }
}
