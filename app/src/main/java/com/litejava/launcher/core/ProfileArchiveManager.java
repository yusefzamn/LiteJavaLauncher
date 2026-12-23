package com.litejava.launcher.core;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Safe, streaming ZIP backup/restore for one LiteJava profile.
 *
 * Archive entries are relative to the profile root and contain instance.json
 * plus .minecraft/. No shared launcher downloads or Java runtimes are included.
 */
public final class ProfileArchiveManager {
    private static final int BUFFER_SIZE = 64 * 1024;
    private static final int MAX_ENTRIES = 100_000;
    private static final long MAX_UNCOMPRESSED_BYTES = 4L * 1024L * 1024L * 1024L;
    private static final long MAX_SINGLE_FILE_BYTES = 2L * 1024L * 1024L * 1024L;

    private ProfileArchiveManager() { }

    private static final class ExportState {
        int entries;
        long totalBytes;
    }

    /** Writes a profile archive without loading the profile into memory. */
    public static void exportProfile(File profileRoot, OutputStream destination)
            throws IOException {
        if (profileRoot == null || destination == null) {
            throw new IllegalArgumentException("profileRoot and destination are required");
        }
        File requestedRoot = profileRoot.getAbsoluteFile();
        File root = profileRoot.getCanonicalFile();
        if (!requestedRoot.equals(root)) {
            throw new IOException("Symbolic links are not allowed for profile archive roots");
        }
        if (!root.isDirectory() || !new File(root, "instance.json").isFile()
                || !new File(root, ".minecraft").isDirectory()) {
            throw new IOException("Profile is incomplete and cannot be exported");
        }

        try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(destination))) {
            addRecursively(root, root, zip, new ExportState());
            zip.finish();
            zip.flush();
        }
    }

    private static void addRecursively(File root, File current, ZipOutputStream zip,
                                       ExportState state) throws IOException {
        File absolute = current.getAbsoluteFile();
        File canonical = current.getCanonicalFile();
        if (!canonical.equals(absolute)) {
            throw new IOException("Symbolic links are not allowed in profile archives");
        }
        requireInside(root, canonical);
        if (canonical.isDirectory()) {
            File[] children = canonical.listFiles();
            if (children == null) throw new IOException("Cannot read profile directory");
            for (File child : children) {
                String childName = child.getName();
                if ("instance.json.tmp".equals(childName)
                        || "options.txt.litejava-part".equals(childName)
                        || childName.endsWith(".part")
                        || childName.startsWith(".import-")
                        || childName.startsWith(".modrinth-")
                        || childName.startsWith(".world-reservation-")) continue;
                addRecursively(root, child, zip, state);
            }
            return;
        }

        if (++state.entries > MAX_ENTRIES) {
            throw new IOException("Profile contains too many files for a backup archive");
        }
        String relative = root.toURI().relativize(canonical.toURI()).getPath();
        validateArchivePath(relative);
        ZipEntry entry = new ZipEntry(relative);
        entry.setTime(canonical.lastModified());
        zip.putNextEntry(entry);
        try (InputStream input = new BufferedInputStream(new FileInputStream(canonical))) {
            byte[] buffer = new byte[BUFFER_SIZE];
            int count;
            long written = 0;
            while ((count = input.read(buffer)) != -1) {
                written += count;
                state.totalBytes += count;
                if (written > MAX_SINGLE_FILE_BYTES
                        || state.totalBytes > MAX_UNCOMPRESSED_BYTES) {
                    throw new IOException("Profile exceeds the allowed backup archive size");
                }
                zip.write(buffer, 0, count);
            }
        } finally {
            zip.closeEntry();
        }
    }

    /**
     * Imports an archive under a caller-selected new ID. Extraction happens in a
     * private staging directory and is published only after metadata validation.
     */
    public static File importProfile(InputStream source, File instancesRoot, String newId)
            throws IOException {
        return importProfile(source, instancesRoot, newId, null);
    }

    public static File importProfile(InputStream source, File instancesRoot, String newId,
                                     String newDisplayName) throws IOException {
        if (source == null || instancesRoot == null) {
            throw new IllegalArgumentException("source and instancesRoot are required");
        }
        validateId(newId);
        File requestedRoot = instancesRoot.getAbsoluteFile();
        File root = instancesRoot.getCanonicalFile();
        if (!requestedRoot.equals(root)) {
            throw new IOException("Symbolic links are not allowed for the instances archive root");
        }
        if (!root.isDirectory() && !root.mkdirs()) {
            throw new IOException("Cannot create instances directory");
        }

        File destination = new File(root, newId).getCanonicalFile();
        requireInside(root, destination);
        if (destination.exists()) throw new IOException("A profile with this ID already exists");

        File staging = new File(root, "." + newId + ".importing").getAbsoluteFile();
        requireInside(root, staging);
        if (staging.exists()) deleteRecursively(staging);
        if (!staging.mkdirs()) throw new IOException("Cannot create import staging directory");

        boolean published = false;
        try {
            extractSafely(source, staging);
            File metadataFile = new File(staging, "instance.json");
            File gameDirectory = new File(staging, ".minecraft");
            if (!metadataFile.isFile() || !gameDirectory.isDirectory()) {
                throw new IOException("Archive is missing profile metadata or game data");
            }

            JSONObject metadata = readMetadata(metadataFile);
            try {
                if (newDisplayName != null) {
                    String displayName = newDisplayName.trim();
                    if (displayName.isEmpty() || displayName.length() > 80
                            || containsControlCharacters(displayName)) {
                        throw new IOException("The requested imported profile name is invalid");
                    }
                    metadata.put("name", displayName);
                }
                validateImportedMetadata(metadata, newId);
                metadata.put("importedAt", System.currentTimeMillis());
            } catch (IOException error) {
                throw error;
            } catch (Exception error) {
                throw new IOException("Profile archive metadata could not be normalized", error);
            }
            writeMetadata(metadataFile, metadata);

            // Ensure the common profile directories exist after restoring older archives.
            String[] folders = {
                    "mods", "resourcepacks", "shaderpacks", "config", "saves",
                    "logs", "screenshots", "crash-reports"
            };
            for (String folder : folders) {
                File directory = new File(gameDirectory, folder).getCanonicalFile();
                requireInside(staging, directory);
                if (!directory.isDirectory() && !directory.mkdirs()) {
                    throw new IOException("Cannot restore profile folder: " + folder);
                }
            }

            if (!staging.equals(staging.getCanonicalFile())
                    || !root.equals(staging.getCanonicalFile().getParentFile())
                    || !destination.equals(destination.getCanonicalFile())
                    || destination.exists()) {
                throw new IOException("Profile import destination changed before publication");
            }
            try {
                android.system.Os.rename(staging.getAbsolutePath(), destination.getAbsolutePath());
            } catch (android.system.ErrnoException renameError) {
                throw new IOException("Cannot atomically publish imported profile", renameError);
            }
            published = true;
            return destination;
        } finally {
            if (!published) deleteRecursively(staging);
        }
    }


    private static void validateImportedMetadata(JSONObject metadata, String newId)
            throws Exception {
        String name = readOptionalString(metadata, "name", newId);
        name = name.trim();
        if (name.isEmpty() || name.length() > 80 || containsControlCharacters(name)) {
            throw new IOException("Profile archive contains an invalid profile name");
        }

        String minecraftVersion = readOptionalString(metadata, "minecraftVersion", "");
        if (!minecraftVersion.isEmpty()
                && !minecraftVersion.matches("[A-Za-z0-9._+-]{1,128}")) {
            throw new IOException("Profile archive contains an invalid Minecraft version");
        }

        String loader = readOptionalString(metadata, "loader", "vanilla")
                .trim().toLowerCase(Locale.ROOT);
        if (!("vanilla".equals(loader) || "fabric".equals(loader)
                || "quilt".equals(loader) || "forge".equals(loader)
                || "neoforge".equals(loader))) {
            throw new IOException("Profile archive contains an unsupported loader setting");
        }

        int ramMb = readOptionalInteger(metadata, "ramMb", 2048, 512, 8192);
        JSONObject settings = metadata.optJSONObject("settings");
        if (settings == null) {
            Object rawSettings = metadata.opt("settings");
            if (rawSettings != null && rawSettings != JSONObject.NULL) {
                throw new IOException("Profile archive settings are not a JSON object");
            }
            settings = new JSONObject();
        }

        String javaRuntime = readOptionalString(settings, "javaRuntime", "auto");
        if (!("auto".equals(javaRuntime) || "8".equals(javaRuntime)
                || "17".equals(javaRuntime) || "21".equals(javaRuntime)
                || "25".equals(javaRuntime))) {
            throw new IOException("Profile archive contains an invalid Java runtime selection");
        }
        int scale = readOptionalInteger(settings, "resolutionScalePercent", 60, 25, 100);
        int fps = readOptionalInteger(settings, "fpsLimit", 45, 30, 260);
        if (!(fps == 30 || fps == 45 || fps == 60 || fps == 90 || fps == 120 || fps == 260)) {
            throw new IOException("Profile archive contains an unsupported FPS limit");
        }
        boolean vsync = readOptionalBoolean(settings, "fpsVsync", false);
        String graphicsApi = readOptionalString(settings, "graphicsApi", "auto");
        if (!("auto".equals(graphicsApi) || "opengl".equals(graphicsApi)
                || "vulkan".equals(graphicsApi))) {
            throw new IOException("Profile archive contains an invalid graphics API preference");
        }

        // Imported metadata is normalized so old archives and the profile UI share one source.
        metadata.put("schema", Math.max(1, metadata.optInt("schema", 1)));
        metadata.put("id", newId);
        metadata.put("name", name);
        metadata.put("minecraftVersion", minecraftVersion);
        metadata.put("loader", loader);
        metadata.put("ramMb", ramMb);
        settings.put("javaRuntime", javaRuntime);
        settings.put("minecraftVersion", minecraftVersion);
        settings.put("ramMb", ramMb);
        settings.put("resolutionScalePercent", scale);
        settings.put("fpsLimit", fps);
        settings.put("fpsVsync", vsync);
        settings.put("graphicsApi", graphicsApi);
        metadata.put("settings", settings);
    }

    private static String readOptionalString(JSONObject object, String key, String fallback)
            throws IOException {
        Object value = object.opt(key);
        if (value == null || value == JSONObject.NULL) return fallback;
        if (!(value instanceof String)) {
            throw new IOException("Profile archive field is not text: " + key);
        }
        return (String) value;
    }

    private static int readOptionalInteger(JSONObject object, String key, int fallback,
                                           int minimum, int maximum) throws IOException {
        Object value = object.opt(key);
        if (value == null || value == JSONObject.NULL) return fallback;
        if (!(value instanceof Number)) {
            throw new IOException("Profile archive field is not numeric: " + key);
        }
        Number number = (Number) value;
        double exact = number.doubleValue();
        int result = number.intValue();
        if (exact != result || result < minimum || result > maximum) {
            throw new IOException("Profile archive field is outside its allowed range: " + key);
        }
        return result;
    }

    private static boolean readOptionalBoolean(JSONObject object, String key, boolean fallback)
            throws IOException {
        Object value = object.opt(key);
        if (value == null || value == JSONObject.NULL) return fallback;
        if (!(value instanceof Boolean)) {
            throw new IOException("Profile archive field is not boolean: " + key);
        }
        return (Boolean) value;
    }

    private static boolean containsControlCharacters(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (Character.isISOControl(value.charAt(i))) return true;
        }
        return false;
    }

    private static void extractSafely(InputStream source, File staging) throws IOException {
        Set<String> seen = new HashSet<>();
        long totalBytes = 0;
        int entryCount = 0;
        try (ZipInputStream zip = new ZipInputStream(new BufferedInputStream(source))) {
            ZipEntry entry;
            byte[] buffer = new byte[BUFFER_SIZE];
            while ((entry = zip.getNextEntry()) != null) {
                if (++entryCount > MAX_ENTRIES) throw new IOException("Archive has too many entries");
                String name = entry.getName();
                validateArchivePath(name);
                if (!seen.add(name)) throw new IOException("Archive contains duplicate paths");

                File requestedTarget = new File(staging, name).getAbsoluteFile();
                File target = requestedTarget.getCanonicalFile();
                requireInside(staging, target);
                if (entry.isDirectory() || name.endsWith("/")) {
                    if (!requestedTarget.equals(target)) {
                        throw new IOException("Archive directory path contains a symbolic link");
                    }
                    if (!target.isDirectory() && !target.mkdirs()) {
                        throw new IOException("Cannot create archive directory");
                    }
                    if (!requestedTarget.equals(requestedTarget.getCanonicalFile())) {
                        throw new IOException("Archive directory changed during extraction");
                    }
                    zip.closeEntry();
                    continue;
                }

                File parent = target.getParentFile();
                if (parent == null) throw new IOException("Archive file has no parent directory");
                if (!parent.isDirectory() && !parent.mkdirs()) {
                    throw new IOException("Cannot create archive parent directory");
                }
                if (!requestedTarget.equals(requestedTarget.getCanonicalFile())
                        || !parent.equals(parent.getCanonicalFile())) {
                    throw new IOException("Archive file path contains a symbolic link");
                }
                if (target.exists()) throw new IOException("Archive entry conflicts with an existing path");
                long entryBytes = 0;
                try (FileOutputStream rawOutput = new FileOutputStream(target);
                     BufferedOutputStream output = new BufferedOutputStream(rawOutput)) {
                    int count;
                    while ((count = zip.read(buffer)) != -1) {
                        entryBytes += count;
                        totalBytes += count;
                        if (entryBytes > MAX_SINGLE_FILE_BYTES
                                || totalBytes > MAX_UNCOMPRESSED_BYTES) {
                            throw new IOException("Archive exceeds the allowed expanded size");
                        }
                        output.write(buffer, 0, count);
                    }
                    output.flush();
                    rawOutput.getFD().sync();
                }
                zip.closeEntry();
            }
        }
    }

    private static void validateArchivePath(String path) throws IOException {
        if (path == null || path.length() == 0 || path.length() > 4096
                || path.startsWith("/") || path.startsWith("\\")
                || path.indexOf(':') >= 0 || path.indexOf('\u0000') >= 0
                || path.indexOf('\\') >= 0) {
            throw new IOException("Archive contains an invalid path");
        }
        String normalized = path.endsWith("/")
                ? path.substring(0, path.length() - 1) : path;
        if (normalized.length() == 0) {
            throw new IOException("Archive contains an empty path");
        }
        String[] segments = normalized.split("/", -1);
        for (String segment : segments) {
            if ("..".equals(segment) || ".".equals(segment) || segment.length() == 0) {
                throw new IOException("Archive path traversal is not allowed");
            }
        }
    }

    private static void validateId(String id) {
        if (id == null || !id.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,63}")) {
            throw new IllegalArgumentException("Invalid profile ID");
        }
    }

    private static void requireInside(File root, File child) throws IOException {
        String base = root.getCanonicalPath();
        String path = child.getCanonicalPath();
        if (!path.equals(base) && !path.startsWith(base + File.separator)) {
            throw new IOException("Profile archive path escaped its root");
        }
    }

    private static JSONObject readMetadata(File file) throws IOException {
        if (file.length() > 64 * 1024) throw new IOException("Profile metadata is too large");
        byte[] bytes = new byte[(int) file.length()];
        try (InputStream input = new FileInputStream(file)) {
            int offset = 0;
            while (offset < bytes.length) {
                int count = input.read(bytes, offset, bytes.length - offset);
                if (count < 0) throw new IOException("Incomplete profile metadata");
                offset += count;
            }
        }
        try {
            return new JSONObject(new String(bytes, StandardCharsets.UTF_8));
        } catch (Exception error) {
            throw new IOException("Invalid profile metadata", error);
        }
    }

    private static void writeMetadata(File file, JSONObject metadata) throws IOException {
        if (file == null || file.getParentFile() == null) {
            throw new IOException("Profile metadata destination is invalid");
        }
        File parent = file.getParentFile().getAbsoluteFile();
        if (!parent.equals(parent.getCanonicalFile()) || !parent.isDirectory()) {
            throw new IOException("Profile metadata directory is unsafe");
        }
        File target = new File(parent, "instance.json").getAbsoluteFile();
        File temporary = new File(parent, "instance.json.tmp").getAbsoluteFile();
        if (!target.equals(target.getCanonicalFile())
                || !temporary.equals(temporary.getCanonicalFile())) {
            throw new IOException("Profile metadata path contains a symbolic link");
        }
        final String serializedMetadata;
        try {
            serializedMetadata = metadata.toString(2);
        } catch (org.json.JSONException serializationError) {
            throw new IOException("Cannot serialize imported profile metadata", serializationError);
        }
        byte[] bytes = (serializedMetadata + "\n").getBytes(StandardCharsets.UTF_8);
        try (FileOutputStream output = new FileOutputStream(temporary, false)) {
            output.write(bytes);
            output.flush();
            output.getFD().sync();
        } catch (IOException writeError) {
            if (temporary.exists() && temporary.equals(temporary.getCanonicalFile())
                    && !temporary.delete()) {
                writeError.addSuppressed(new IOException("Cannot remove incomplete metadata temporary file"));
            }
            throw writeError;
        }
        try {
            if (!parent.equals(parent.getCanonicalFile())
                    || !target.equals(target.getCanonicalFile())
                    || !temporary.equals(temporary.getCanonicalFile())) {
                throw new IOException("Profile metadata path changed before publication");
            }
            android.system.Os.rename(temporary.getAbsolutePath(), target.getAbsolutePath());
        } catch (android.system.ErrnoException renameError) {
            if (temporary.exists() && temporary.equals(temporary.getCanonicalFile())
                    && !temporary.delete()) {
                renameError.addSuppressed(new IOException("Cannot remove unpublished metadata"));
            }
            throw new IOException("Cannot atomically publish imported profile metadata", renameError);
        } catch (IOException validationError) {
            if (temporary.exists() && temporary.equals(temporary.getCanonicalFile())) {
                temporary.delete();
            }
            throw validationError;
        }
    }

    private static void deleteRecursively(File file) throws IOException {
        if (file == null || !file.exists()) return;
        File absolute = file.getAbsoluteFile();
        File canonical = file.getCanonicalFile();
        if (!canonical.equals(absolute)) {
            // Delete the link itself; never walk through its target.
            if (!file.delete()) throw new IOException("Cannot remove profile staging link");
            return;
        }
        if (canonical.isDirectory()) {
            File[] children = canonical.listFiles();
            if (children == null) throw new IOException("Cannot read profile staging directory");
            for (File child : children) deleteRecursively(child);
        }
        if (!canonical.delete()) throw new IOException("Cannot remove profile staging data");
    }
}
