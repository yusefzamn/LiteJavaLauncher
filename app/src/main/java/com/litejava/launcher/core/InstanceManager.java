package com.litejava.launcher.core;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Owns per-profile Minecraft directories.
 *
 * Shared downloads, Java runtimes, libraries and assets remain in the launcher data root;
 * mutable game data (mods, saves, configs, resource packs, shaders and logs) lives in
 * instances/<id>/.minecraft and must never be resolved through the shared game directory.
 */
public final class InstanceManager {
    private static final String[] GAME_FOLDERS = {
            "mods", "resourcepacks", "shaderpacks", "config", "saves", "logs",
            "screenshots", "crash-reports"
    };

    private final File instancesRoot;

    public InstanceManager(File launcherDataRoot) throws IOException {
        if (launcherDataRoot == null) throw new IllegalArgumentException("launcherDataRoot is null");
        File originalDataRoot = launcherDataRoot.getAbsoluteFile();
        File parent = originalDataRoot.getParentFile();
        if (parent == null || !parent.isDirectory()) {
            throw new IOException("Launcher data parent directory is unavailable");
        }
        File canonicalParent = parent.getCanonicalFile();
        File requestedDataRoot = new File(canonicalParent, originalDataRoot.getName()).getAbsoluteFile();
        File dataRoot = requestedDataRoot.getCanonicalFile();
        if (!requestedDataRoot.equals(dataRoot)) {
            throw new IOException("Symbolic links are not allowed for launcher data root");
        }
        if (!dataRoot.isDirectory() && !dataRoot.mkdirs()) {
            throw new IOException("Cannot create launcher data directory: " + dataRoot);
        }
        if (!requestedDataRoot.equals(dataRoot.getCanonicalFile())) {
            throw new IOException("Launcher data root changed while it was being created");
        }
        File requestedRoot = new File(dataRoot, "instances").getAbsoluteFile();
        File root = requestedRoot.getCanonicalFile();
        if (!requestedRoot.equals(root) || !root.getParentFile().equals(dataRoot)) {
            throw new IOException("Symbolic links are not allowed for the instances root");
        }
        if (!root.isDirectory() && !root.mkdirs()) {
            throw new IOException("Cannot create instances directory: " + root);
        }
        instancesRoot = root;
    }

    public File getInstancesRoot() throws IOException {
        File absolute = instancesRoot.getAbsoluteFile();
        File canonical = instancesRoot.getCanonicalFile();
        if (!absolute.equals(canonical) || !canonical.isDirectory()) {
            throw new IOException("Instances root changed or is no longer safe");
        }
        return canonical;
    }

    public synchronized File createInstance(String id, String name,
                                            String minecraftVersion, String loader,
                                            int ramMb) throws IOException {
        validateId(id);
        String cleanName = name == null || name.trim().isEmpty() ? id : name.trim();
        if (cleanName.length() > 80 || containsControlCharacters(cleanName)) {
            throw new IllegalArgumentException("Profile name must contain 1 to 80 printable characters");
        }
        String cleanVersion = minecraftVersion == null ? "" : minecraftVersion.trim();
        if (!cleanVersion.isEmpty()
                && !cleanVersion.matches("[A-Za-z0-9._+-]{1,128}")) {
            throw new IllegalArgumentException("Invalid Minecraft version");
        }
        String cleanLoader = loader == null || loader.trim().isEmpty()
                ? "vanilla" : loader.trim().toLowerCase(java.util.Locale.ROOT);
        if (!("vanilla".equals(cleanLoader) || "fabric".equals(cleanLoader)
                || "quilt".equals(cleanLoader) || "forge".equals(cleanLoader)
                || "neoforge".equals(cleanLoader))) {
            throw new IllegalArgumentException("Unsupported profile loader");
        }
        int cleanRam = Math.max(512, Math.min(8192, ramMb));

        File root = instanceRoot(id);
        if (root.exists()) throw new IOException("Profile already exists: " + id);
        File staging = stagingProfileRoot(id, "creating");
        if (staging.exists()) deleteRecursively(staging);
        if (!staging.mkdirs()) throw new IOException("Cannot create profile staging directory");

        try {
            File game = new File(staging, ".minecraft");
            if (!game.mkdirs()) throw new IOException("Cannot create game directory");
            for (String folder : GAME_FOLDERS) {
                File dir = new File(game, folder);
                if (!dir.mkdirs() && !dir.isDirectory()) {
                    throw new IOException("Cannot create profile folder: " + folder);
                }
            }
            JSONObject metadata = new JSONObject();
            metadata.put("schema", 1);
            metadata.put("id", id);
            metadata.put("name", cleanName);
            metadata.put("minecraftVersion", cleanVersion);
            metadata.put("loader", cleanLoader);
            metadata.put("ramMb", cleanRam);
            JSONObject settings = new JSONObject();
            settings.put("minecraftVersion", cleanVersion);
            settings.put("javaRuntime", "auto");
            settings.put("resolutionScalePercent", 60);
            settings.put("fpsLimit", 45);
            settings.put("fpsVsync", false);
            settings.put("graphicsApi", "auto");
            metadata.put("settings", settings);
            metadata.put("createdAt", System.currentTimeMillis());
            writeMetadata(staging, metadata);
            publishProfileDirectory(staging, root);
            return root;
        } catch (Exception e) {
            deleteRecursively(staging);
            if (e instanceof IOException) throw (IOException) e;
            throw new IOException("Cannot write profile metadata", e);
        }
    }

    /** Deep-clones profile data, including worlds, mods and configuration. */
    public synchronized File cloneInstance(String sourceId, String newId,
                                            String newName) throws IOException {
        validateId(sourceId);
        validateId(newId);
        File source = instanceRoot(sourceId);
        if (!source.isDirectory()) throw new IOException("Source profile does not exist");
        getMetadata(sourceId);
        File destination = instanceRoot(newId);
        if (destination.exists()) throw new IOException("Target profile already exists");
        File staging = stagingProfileRoot(newId, "cloning");
        if (staging.exists()) deleteRecursively(staging);

        try {
            copyRecursively(source, source, staging);
            JSONObject metadata = readMetadata(staging);
            metadata.put("id", newId);
            if (newName != null && !newName.trim().isEmpty()) {
                metadata.put("name", newName.trim());
            } else {
                metadata.put("name", metadata.optString("name", sourceId) + " Copy");
            }
            metadata.put("createdAt", System.currentTimeMillis());
            metadata.put("clonedFrom", sourceId);
            writeMetadata(staging, metadata);
            publishProfileDirectory(staging, destination);
            return destination;
        } catch (Exception e) {
            deleteRecursively(staging);
            if (e instanceof IOException) throw (IOException) e;
            throw new IOException("Cannot update cloned profile metadata", e);
        }
    }

    private File stagingProfileRoot(String id, String operation) throws IOException {
        validateId(id);
        if (!("creating".equals(operation) || "cloning".equals(operation))) {
            throw new IllegalArgumentException("Unsupported profile staging operation");
        }
        File root = getInstancesRoot();
        File staging = new File(root, "." + id + "." + operation).getAbsoluteFile();
        if (!staging.getParentFile().equals(root)
                || !staging.equals(staging.getCanonicalFile())) {
            throw new IOException("Profile staging path is not safe");
        }
        return staging;
    }

    private void publishProfileDirectory(File staging, File destination) throws IOException {
        File root = getInstancesRoot();
        if (staging == null || destination == null
                || !root.equals(staging.getAbsoluteFile().getParentFile())
                || !root.equals(destination.getAbsoluteFile().getParentFile())
                || !staging.equals(staging.getCanonicalFile())
                || !destination.equals(destination.getCanonicalFile())
                || destination.exists()) {
            throw new IOException("Profile cannot be published from an unsafe or occupied path");
        }
        try {
            android.system.Os.rename(staging.getAbsolutePath(), destination.getAbsolutePath());
        } catch (android.system.ErrnoException error) {
            throw new IOException("Cannot publish completed profile directory", error);
        }
        if (!destination.isDirectory() || !destination.equals(destination.getCanonicalFile())) {
            throw new IOException("Published profile directory failed validation");
        }
    }

    /**
     * Removes only known temporary paths left by a force-stopped create/clone/import.
     * Valid profile data and visible content files are never selected for cleanup.
     */
    public synchronized int cleanupInterruptedOperations() throws IOException {
        File root = getInstancesRoot();
        int cleaned = 0;
        File[] rootEntries = root.listFiles();
        if (rootEntries != null) {
            for (File entry : rootEntries) {
                if (entry.getName().matches("\\.[A-Za-z0-9][A-Za-z0-9._-]{0,63}\\.(creating|cloning|importing)")) {
                    deleteRecursively(entry);
                    if (!entry.exists()) cleaned++;
                }
            }
        }

        for (String id : listInstanceIds()) {
            File profile = getInstanceRoot(id);
            File metadataTemp = new File(profile, "instance.json.tmp");
            if (metadataTemp.exists()) {
                deleteRecursively(metadataTemp);
                if (!metadataTemp.exists()) cleaned++;
            }
            try {
                File gameDirectory = getGameDirectory(id);
                File optionsTemp = new File(gameDirectory, "options.txt.litejava-part")
                        .getAbsoluteFile();
                if (optionsTemp.exists()
                        && optionsTemp.equals(optionsTemp.getCanonicalFile())
                        && gameDirectory.equals(optionsTemp.getParentFile())) {
                    if (optionsTemp.delete()) cleaned++;
                }
            } catch (IOException unsafeGamePath) {
                // Never clean through an invalid profile game directory.
            }
            String[] contentTypes = {"mods", "resourcepacks", "shaderpacks", "saves"};
            for (String type : contentTypes) {
                try {
                    File content = getContentDirectory(id, type);
                    File[] entries = content.listFiles();
                    if (entries == null) continue;
                    for (File entry : entries) {
                        String name = entry.getName();
                        if (name.matches("\\.import-[A-Fa-f0-9-]{36}(\\.part)?")) {
                            deleteRecursively(entry);
                            if (!entry.exists()) cleaned++;
                        }
                    }
                } catch (IOException unsafeContentPath) {
                    // Skip a profile folder that fails path validation; never clean through it.
                }
            }
        }
        return cleaned;
    }

    public File getInstanceRoot(String id) throws IOException {
        validateId(id);
        File root = instanceRoot(id);
        if (!root.isDirectory()) throw new IOException("Profile does not exist: " + id);
        JSONObject metadata = readMetadata(root);
        if (!id.equals(metadata.optString("id", ""))) {
            throw new IOException("Profile metadata ID does not match its folder");
        }
        return root;
    }

    public File getGameDirectory(String id) throws IOException {
        File profileRoot = instanceRoot(id);
        if (!profileRoot.isDirectory()) {
            throw new IOException("Profile does not exist: " + id);
        }
        JSONObject metadata = readMetadata(profileRoot);
        if (!id.equals(metadata.optString("id", ""))) {
            throw new IOException("Profile metadata ID does not match its folder");
        }
        File requested = new File(profileRoot, ".minecraft");
        File game = requested.getCanonicalFile();
        requireInside(profileRoot, game);
        if (!requested.getAbsoluteFile().equals(game)) {
            throw new IOException("Symbolic links are not allowed for profile game data");
        }
        return game;
    }

    public File getContentDirectory(String id, String contentType) throws IOException {
        if (!"mods".equals(contentType) && !"resourcepacks".equals(contentType)
                && !"shaderpacks".equals(contentType) && !"saves".equals(contentType)
                && !"config".equals(contentType) && !"logs".equals(contentType)
                && !"screenshots".equals(contentType) && !"crash-reports".equals(contentType)) {
            throw new IllegalArgumentException("Unsupported profile content type");
        }
        File gameRoot = getGameDirectory(id);
        File requested = new File(gameRoot, contentType);
        File dir = requested.getCanonicalFile();
        requireInside(gameRoot, dir);
        if (!requested.getAbsoluteFile().equals(dir)) {
            throw new IOException("Symbolic links are not allowed for profile content directories");
        }
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("Cannot create profile content directory: " + contentType);
        }
        return dir;
    }

    public synchronized List<String> listInstanceIds() {
        try {
            if (!instancesRoot.getAbsoluteFile().equals(instancesRoot.getCanonicalFile())
                    || !instancesRoot.isDirectory()) {
                return Collections.emptyList();
            }
        } catch (IOException error) {
            return Collections.emptyList();
        }
        File[] children = instancesRoot.listFiles();
        if (children == null) return Collections.emptyList();
        List<String> ids = new ArrayList<>();
        for (File child : children) {
            try {
                String id = child.getName();
                if (!id.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,63}")
                        || !child.isDirectory()
                        || !child.getAbsoluteFile().equals(child.getCanonicalFile())) continue;
                File metadataFile = new File(child, "instance.json");
                if (!metadataFile.isFile()
                        || !metadataFile.getAbsoluteFile().equals(metadataFile.getCanonicalFile())) continue;
                JSONObject metadata = readMetadata(child);
                if (id.equals(metadata.optString("id", ""))) ids.add(id);
            } catch (Exception ignored) { }
        }
        Collections.sort(ids);
        return ids;
    }

    /** Deletes one profile permanently; the last remaining profile is protected. */
    public synchronized void deleteInstance(String id) throws IOException {
        validateId(id);
        if (listInstanceIds().size() <= 1) {
            throw new IOException("At least one profile must remain");
        }
        File target = instanceRoot(id);
        if (!target.isDirectory()) throw new IOException("Profile does not exist");
        deleteProfileTree(instancesRoot, target);
    }

    private static void deleteProfileTree(File root, File target) throws IOException {
        File absolute = target.getAbsoluteFile();
        File canonical = target.getCanonicalFile();
        if (!canonical.equals(absolute)) {
            // Delete a linked entry itself; never traverse or delete its destination.
            if (!target.delete()) throw new IOException("Cannot remove symbolic link from profile");
            return;
        }
        requireInside(root, canonical);
        if (canonical.isDirectory()) {
            File[] children = canonical.listFiles();
            if (children == null) throw new IOException("Cannot read profile directory");
            for (File child : children) deleteProfileTree(root, child);
        }
        if (!canonical.delete()) throw new IOException("Cannot delete profile data");
    }

    /** Updates editable profile metadata without touching profile game data. */
    public synchronized void updateMetadata(String id, String name, String minecraftVersion,
                                            String loader, int ramMb) throws Exception {
        File root = instanceRoot(id);
        if (!root.isDirectory()) throw new IOException("Profile does not exist");
        String cleanName = name == null ? "" : name.trim();
        if (cleanName.isEmpty() || cleanName.length() > 80
                || containsControlCharacters(cleanName)) {
            throw new IllegalArgumentException("Profile name must contain 1 to 80 printable characters");
        }
        String cleanVersion = minecraftVersion == null ? "" : minecraftVersion.trim();
        if (!cleanVersion.isEmpty()
                && !cleanVersion.matches("[A-Za-z0-9._+-]{1,128}")) {
            throw new IllegalArgumentException("Invalid Minecraft version");
        }
        String cleanLoader = loader == null ? "vanilla"
                : loader.trim().toLowerCase(java.util.Locale.ROOT);
        if (!("vanilla".equals(cleanLoader) || "fabric".equals(cleanLoader)
                || "quilt".equals(cleanLoader) || "forge".equals(cleanLoader)
                || "neoforge".equals(cleanLoader))) {
            throw new IllegalArgumentException("Unsupported profile loader");
        }
        if (ramMb < 512 || ramMb > 8192) {
            throw new IllegalArgumentException("RAM must be between 512 and 8192 MB");
        }
        JSONObject metadata = getMetadata(id);
        metadata.put("name", cleanName);
        metadata.put("minecraftVersion", cleanVersion);
        metadata.put("loader", cleanLoader);
        metadata.put("ramMb", ramMb);
        JSONObject settings = metadata.optJSONObject("settings");
        if (settings != null) {
            settings.put("minecraftVersion", cleanVersion);
            metadata.put("settings", settings);
        }
        metadata.put("updatedAt", System.currentTimeMillis());
        writeMetadata(root, metadata);
    }

    /** Returns the settings object stored with one profile. */
    public synchronized JSONObject getProfileSettings(String id) throws Exception {
        JSONObject metadata = getMetadata(id);
        JSONObject settings = metadata.optJSONObject("settings");
        return settings == null ? new JSONObject() : new JSONObject(settings.toString());
    }

    /** Persists a validated launcher setting inside the selected profile archive. */
    public synchronized void setProfileSetting(String id, String key, Object value) throws Exception {
        if (key == null) throw new IllegalArgumentException("Setting key is required");
        boolean valid = false;
        if ("javaRuntime".equals(key)) {
            String v = String.valueOf(value);
            valid = "auto".equals(v) || "8".equals(v) || "17".equals(v)
                    || "21".equals(v) || "25".equals(v);
        } else if ("minecraftVersion".equals(key)) {
            String v = String.valueOf(value);
            valid = v.isEmpty() || v.matches("[A-Za-z0-9._+-]{1,128}");
        } else if ("ramMb".equals(key)) {
            valid = value instanceof Integer && ((Integer) value) >= 512 && ((Integer) value) <= 8192;
        } else if ("resolutionScalePercent".equals(key)) {
            valid = value instanceof Integer && ((Integer) value) >= 25 && ((Integer) value) <= 100;
        } else if ("fpsLimit".equals(key)) {
            int v = value instanceof Integer ? (Integer) value : -1;
            valid = v == 30 || v == 45 || v == 60 || v == 90 || v == 120 || v == 260;
        } else if ("fpsVsync".equals(key)) {
            valid = value instanceof Boolean;
        } else if ("graphicsApi".equals(key)) {
            String v = String.valueOf(value);
            valid = "auto".equals(v) || "opengl".equals(v) || "vulkan".equals(v);
        }
        if (!valid) throw new IllegalArgumentException("Invalid value for profile setting: " + key);
        File root = instanceRoot(id);
        JSONObject metadata = getMetadata(id);
        JSONObject settings = metadata.optJSONObject("settings");
        if (settings == null) settings = new JSONObject();
        settings.put(key, value);
        metadata.put("settings", settings);
        if ("ramMb".equals(key)) metadata.put("ramMb", value);
        if ("minecraftVersion".equals(key)) metadata.put("minecraftVersion", value);
        metadata.put("updatedAt", System.currentTimeMillis());
        writeMetadata(root, metadata);
    }

    public JSONObject getMetadata(String id) throws IOException {
        File root = instanceRoot(id);
        if (!root.isDirectory()) throw new IOException("Profile does not exist: " + id);
        JSONObject metadata = readMetadata(root);
        if (!id.equals(metadata.optString("id", ""))) {
            throw new IOException("Profile metadata ID does not match its folder");
        }
        return metadata;
    }

    private File instanceRoot(String id) throws IOException {
        validateId(id);
        File absolute = new File(instancesRoot, id).getAbsoluteFile();
        File result = absolute.getCanonicalFile();
        requireInside(instancesRoot, result);
        if (!absolute.equals(result)) {
            throw new IOException("Symbolic links are not allowed for profile roots");
        }
        return result;
    }

    private static boolean containsControlCharacters(String value) {
        if (value == null) return true;
        for (int i = 0; i < value.length(); i++) {
            if (Character.isISOControl(value.charAt(i))) return true;
        }
        return false;
    }

    private static void validateId(String id) {
        if (id == null || !id.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,63}")) {
            throw new IllegalArgumentException("Invalid profile id");
        }
    }

    private static void requireInside(File parent, File child) throws IOException {
        String prefix = parent.getCanonicalPath() + File.separator;
        if (!child.getCanonicalPath().startsWith(prefix)) {
            throw new IOException("Profile path escaped instances directory");
        }
    }

    private static void writeMetadata(File root, JSONObject metadata) throws IOException {
        File safeRoot = root.getAbsoluteFile();
        if (!safeRoot.equals(safeRoot.getCanonicalFile()) || !safeRoot.isDirectory()) {
            throw new IOException("Profile metadata root is not safe");
        }
        File target = new File(safeRoot, "instance.json").getAbsoluteFile();
        File temporary = new File(safeRoot, "instance.json.tmp").getAbsoluteFile();
        if (!target.equals(target.getCanonicalFile())) {
            throw new IOException("Profile metadata target is a symbolic link");
        }
        if (!temporary.equals(temporary.getCanonicalFile())) {
            throw new IOException("Profile metadata temporary file is a symbolic link");
        }
        final String serializedMetadata;
        try {
            serializedMetadata = metadata.toString(2);
        } catch (org.json.JSONException serializationError) {
            throw new IOException("Cannot serialize profile metadata", serializationError);
        }
        byte[] bytes = (serializedMetadata + "\n").getBytes(StandardCharsets.UTF_8);
        try (FileOutputStream out = new FileOutputStream(temporary, false)) {
            out.write(bytes);
            out.flush();
            out.getFD().sync();
        } catch (IOException writeError) {
            if (temporary.exists() && !temporary.delete()) {
                writeError.addSuppressed(new IOException("Cannot delete incomplete metadata temporary file"));
            }
            throw writeError;
        }
        try {
            if (!safeRoot.equals(safeRoot.getCanonicalFile())
                    || !target.equals(target.getCanonicalFile())
                    || !temporary.equals(temporary.getCanonicalFile())) {
                throw new IOException("Profile metadata path changed before publication");
            }
            android.system.Os.rename(temporary.getAbsolutePath(), target.getAbsolutePath());
        } catch (android.system.ErrnoException renameError) {
            if (temporary.exists() && !temporary.delete()) {
                renameError.addSuppressed(new IOException("Cannot delete unpublished metadata file"));
            }
            throw new IOException("Cannot atomically publish profile metadata", renameError);
        } catch (IOException validationError) {
            if (temporary.exists()) temporary.delete();
            throw validationError;
        }
    }

    private static JSONObject readMetadata(File root) throws IOException {
        File file = new File(root, "instance.json");
        if (!file.getAbsoluteFile().equals(file.getCanonicalFile())) {
            throw new IOException("Symbolic links are not allowed for profile metadata");
        }
        if (!file.isFile()) throw new IOException("Profile metadata is missing");
        if (file.length() > 64 * 1024) throw new IOException("Profile metadata is too large");
        byte[] data = new byte[(int) file.length()];
        try (FileInputStream in = new FileInputStream(file)) {
            int offset = 0;
            while (offset < data.length) {
                int count = in.read(data, offset, data.length - offset);
                if (count < 0) break;
                offset += count;
            }
            if (offset != data.length) throw new IOException("Incomplete profile metadata");
        }
        try {
            return new JSONObject(new String(data, StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IOException("Invalid profile metadata", e);
        }
    }

    private static void copyRecursively(File sourceRoot, File source,
                                         File destination) throws IOException {
        File absolute = source.getAbsoluteFile();
        File canonical = source.getCanonicalFile();
        if (!canonical.equals(absolute)) {
            throw new IOException("Symbolic links are not allowed in profile data");
        }
        String rootPath = sourceRoot.getCanonicalPath();
        String sourcePath = canonical.getPath();
        if (!sourcePath.equals(rootPath)
                && !sourcePath.startsWith(rootPath + File.separator)) {
            throw new IOException("Profile clone source escaped its root");
        }
        if (canonical.isDirectory()) {
            if (!destination.mkdirs() && !destination.isDirectory()) {
                throw new IOException("Cannot create clone directory: " + destination);
            }
            File[] children = source.listFiles();
            if (children == null) throw new IOException("Cannot read profile directory");
            for (File child : children) {
                String childName = child.getName();
                if ("instance.json.tmp".equals(childName)
                        || "options.txt.litejava-part".equals(childName)
                        || childName.endsWith(".part")
                        || childName.startsWith(".import-")
                        || childName.startsWith(".modrinth-")
                        || childName.startsWith(".world-reservation-")) continue;
                copyRecursively(sourceRoot, child, new File(destination, childName));
            }
        } else {
            File parent = destination.getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                throw new IOException("Cannot create clone parent");
            }
            try (FileInputStream in = new FileInputStream(source);
                 FileOutputStream out = new FileOutputStream(destination)) {
                byte[] buffer = new byte[64 * 1024];
                int count;
                while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
                out.getFD().sync();
            }
        }
    }

    private static void deleteRecursively(File file) {
        if (file == null || !file.exists()) return;
        File canonical;
        try {
            canonical = file.getCanonicalFile();
        } catch (IOException error) {
            // Cleanup must not dereference a path that could not be resolved.
            file.delete();
            return;
        }
        if (!canonical.equals(file.getAbsoluteFile())) {
            // Remove a symbolic link itself, never recurse into its target.
            file.delete();
            return;
        }
        if (canonical.isDirectory()) {
            File[] children = canonical.listFiles();
            if (children != null) for (File child : children) deleteRecursively(child);
        }
        // Best effort cleanup after a failed create/clone; never used for user deletion.
        canonical.delete();
    }
}
