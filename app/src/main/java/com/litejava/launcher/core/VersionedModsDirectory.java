package com.litejava.launcher.core;

import android.system.Os;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Resolves per-version/per-loader mods folders and conservatively migrates recognizable legacy jars. */
public final class VersionedModsDirectory {
    private VersionedModsDirectory() { }

    public static File resolve(File profileGameDir, String minecraftVersion, String loader)
            throws IOException {
        if (profileGameDir == null || minecraftVersion == null
                || !minecraftVersion.matches("[A-Za-z0-9._+-]{1,128}")) {
            throw new IOException("إصدار Minecraft غير صالح لمجلد المودات.");
        }
        String cleanLoader = loader == null ? "" : loader.trim().toLowerCase(Locale.ROOT);
        if (!("vanilla".equals(cleanLoader) || "fabric".equals(cleanLoader)
                || "quilt".equals(cleanLoader) || "forge".equals(cleanLoader)
                || "neoforge".equals(cleanLoader))) {
            throw new IOException("نوع اللودر غير صالح لمجلد المودات.");
        }
        File gameRoot = profileGameDir.getAbsoluteFile().getCanonicalFile();
        if (!profileGameDir.getAbsoluteFile().equals(gameRoot) || !gameRoot.isDirectory()) {
            throw new IOException("مجلد اللعبة داخل البروفايل غير آمن.");
        }
        File root = childDirectory(gameRoot, "mods-versions");
        File target = childDirectory(root, minecraftVersion + "-" + cleanLoader);
        migrateKnownLegacyMods(gameRoot, target, minecraftVersion, cleanLoader);
        return target;
    }

    private static File childDirectory(File parent, String name) throws IOException {
        File requested = new File(parent, name).getAbsoluteFile();
        File canonical = requested.getCanonicalFile();
        if (!requested.equals(canonical) || !parent.equals(canonical.getParentFile())) {
            throw new IOException("مسار مجلد المودات غير آمن: " + name);
        }
        if (!canonical.isDirectory() && !canonical.mkdirs()) {
            throw new IOException("تعذر إنشاء مجلد المودات: " + name);
        }
        if (!requested.equals(requested.getCanonicalFile())) {
            throw new IOException("تغيّر مسار مجلد المودات أثناء التجهيز.");
        }
        return canonical;
    }

    private static void migrateKnownLegacyMods(File gameRoot, File target,
                                               String minecraftVersion, String loader)
            throws IOException {
        File requestedLegacy = new File(gameRoot, "mods").getAbsoluteFile();
        File legacy = requestedLegacy.getCanonicalFile();
        if (!requestedLegacy.equals(legacy) || !gameRoot.equals(legacy.getParentFile())
                || !legacy.isDirectory()) return;
        File[] entries = legacy.listFiles();
        if (entries == null) return;
        for (File source : entries) {
            String name = source.getName().toLowerCase(Locale.ROOT);
            if (!name.endsWith(".jar") && !name.endsWith(".jar.disabled")) continue;
            File canonical = source.getCanonicalFile();
            if (!source.getAbsoluteFile().equals(canonical)
                    || !legacy.equals(canonical.getParentFile()) || !source.isFile()) continue;
            if (!matchesTarget(source, minecraftVersion, loader)) continue;
            File destination = new File(target, source.getName()).getAbsoluteFile();
            if (!destination.equals(destination.getCanonicalFile())
                    || !target.equals(destination.getParentFile()) || destination.exists()) {
                // Collisions and unknown files stay untouched in the legacy folder.
                continue;
            }
            try {
                Os.rename(source.getAbsolutePath(), destination.getAbsolutePath());
            } catch (android.system.ErrnoException ignored) {
                // Failed migrations are non-destructive.
            }
        }
    }

    private static boolean matchesTarget(File jar, String minecraftVersion, String loader) {
        if (!"fabric".equals(loader) && !"quilt".equals(loader)) return false;
        try (ZipFile zip = new ZipFile(jar)) {
            ZipEntry quiltEntry = zip.getEntry("quilt.mod.json");
            if ("quilt".equals(loader) && quiltEntry != null) {
                JSONObject quilt = readJson(zip, quiltEntry).optJSONObject("quilt_loader");
                if (quilt == null || !quilt.optString("id", "")
                        .matches("[a-z][a-z0-9_.-]{0,63}")) return false;
                JSONArray dependencies = quilt.optJSONArray("depends");
                if (dependencies == null) return false;
                for (int i = 0; i < dependencies.length(); i++) {
                    JSONObject dependency = dependencies.optJSONObject(i);
                    if (dependency != null && "minecraft".equals(dependency.optString("id", ""))) {
                        return versionMatches(minecraftVersion,
                                dependency.optString("versions", ""));
                    }
                }
                return false;
            }
            ZipEntry fabricEntry = zip.getEntry("fabric.mod.json");
            if (fabricEntry == null) return false;
            JSONObject fabric = readJson(zip, fabricEntry);
            if (!fabric.optString("id", "").matches("[a-z][a-z0-9_.-]{0,63}")) return false;
            JSONObject depends = fabric.optJSONObject("depends");
            return depends != null && versionMatches(minecraftVersion,
                    depends.optString("minecraft", ""));
        } catch (Exception ignored) {
            return false;
        }
    }

    private static JSONObject readJson(ZipFile zip, ZipEntry entry) throws IOException {
        if (entry == null || entry.getSize() > 1024L * 1024L) {
            throw new IOException("Mod metadata is missing or too large");
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        long total = 0L;
        try (InputStream in = zip.getInputStream(entry)) {
            int count;
            while ((count = in.read(buffer)) != -1) {
                total += count;
                if (total > 1024L * 1024L) throw new IOException("Mod metadata too large");
                out.write(buffer, 0, count);
            }
        }
        try {
            return new JSONObject(out.toString("UTF-8"));
        } catch (org.json.JSONException error) {
            throw new IOException("ملف تعريف المود غير صالح.", error);
        }
    }

    private static boolean versionMatches(String version, String expression) {
        if (expression == null || expression.trim().isEmpty()) return false;
        String clean = expression.trim();
        if ("*".equals(clean) || version.equals(clean)) return true;
        for (String alternative : clean.split("\\s*\\|\\|\\s*")) {
            boolean accepted = true;
            for (String raw : alternative.trim().split("[ ,]+")) {
                if (raw.isEmpty() || "*".equals(raw)) continue;
                String op = "=";
                String value = raw;
                if (raw.startsWith(">=") || raw.startsWith("<=")) {
                    op = raw.substring(0, 2); value = raw.substring(2);
                } else if (raw.startsWith(">") || raw.startsWith("<") || raw.startsWith("=")) {
                    op = raw.substring(0, 1); value = raw.substring(1);
                }
                if (value.isEmpty() || value.contains("*") || value.contains("x")) {
                    accepted = false; break;
                }
                int cmp = compareVersions(version, value);
                if ((">=".equals(op) && cmp < 0) || ("<=".equals(op) && cmp > 0)
                        || (">".equals(op) && cmp <= 0) || ("<".equals(op) && cmp >= 0)
                        || ("=".equals(op) && cmp != 0)) {
                    accepted = false; break;
                }
            }
            if (accepted) return true;
        }
        return false;
    }

    private static int compareVersions(String left, String right) {
        if (left.equals(right)) return 0;
        String[] a = left.split("\\.");
        String[] b = right.split("\\.");
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            int av = i < a.length ? numericPrefix(a[i]) : 0;
            int bv = i < b.length ? numericPrefix(b[i]) : 0;
            if (av != bv) return av < bv ? -1 : 1;
            if (i < a.length && i < b.length && av == 0 && bv == 0
                    && !a[i].equals(b[i])) return a[i].compareToIgnoreCase(b[i]);
        }
        return 0;
    }

    private static int numericPrefix(String value) {
        int result = 0;
        boolean found = false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < '0' || c > '9') break;
            found = true;
            result = Math.min(1000000, result * 10 + c - '0');
        }
        return found ? result : 0;
    }
}
