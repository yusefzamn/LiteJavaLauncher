package com.litejava.launcher.minecraft;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.IOException;
import java.util.Locale;
import java.util.regex.Pattern;

public final class LibraryResolver {
    private LibraryResolver() {}

    public static final class Artifact {
        public final String path;
        public final String url;
        public final String sha1;

        Artifact(String path, String url, String sha1) {
            this.path = path;
            this.url = url;
            this.sha1 = sha1;
        }
    }

    private static Artifact jnaAndroidOverride(JSONObject library) {
        String name = library.optString("name", "");
        String prefix = "net.java.dev.jna:jna:";
        if (!name.startsWith(prefix)) return null;

        String[] parts = name.split(":", -1);
        if (parts.length != 3) return null;

        String[] version = parts[2].split("\\.");
        if (version.length < 2) return null;

        try {
            int major = Integer.parseInt(version[0]);
            int minor = Integer.parseInt(version[1]);

            // Keep JNA 5.13.0 and newer; replace older Android-incompatible artifacts.
            if (major > 5 || (major == 5 && minor >= 13)) return null;
        } catch (NumberFormatException invalidVersion) {
            return null;
        }

        String path = "net/java/dev/jna/jna/5.13.0/jna-5.13.0.jar";
        String url = "https://repo1.maven.org/maven2/" + path;
        String sha1 = "1200e7ebeedbe0d10062093f32925a912020e747";
        return new Artifact(path, url, sha1);
    }

    public static Artifact resolve(JSONObject library) throws IOException {

        // Override: Mojang removed jinput-platform 2.0.5 (404) for Minecraft 1.12.2.
        // Use Maven Central copy instead.
        String jinputName = library.optString("name", "");
        if (jinputName.startsWith("net.java.jinput:jinput-platform:")) {
            String jinputPath = "net/java/jinput/jinput-platform/2.0.5/jinput-platform-2.0.5.jar";
            String jinputUrl = "https://repo1.maven.org/maven2/" + jinputPath;
            return new Artifact(jinputPath, jinputUrl, "");
        }

        Artifact jnaOverride = jnaAndroidOverride(library);
        if (jnaOverride != null) return jnaOverride;

        JSONObject downloads = library.optJSONObject("downloads");
        JSONObject artifact = downloads == null ? null : downloads.optJSONObject("artifact");

        if (artifact != null) {
            String rawPath = artifact.optString("path", "");
            if (rawPath.isEmpty()) return null;
            String path = safePath(rawPath);

            String url = artifact.optString("url", "");
            if (url.isEmpty()) {
                url = repository(library) + path;
            }
            return new Artifact(path, url, artifact.optString("sha1", null));
        }

        // Legacy Maven metadata: group:artifact:version[:classifier]
        String[] parts = library.optString("name", "").split(":", -1);
        if (parts.length < 3 || parts.length > 4) return null;

        for (String part : parts) {
            if (part.isEmpty() || part.contains("/") || part.contains("\\")
                    || part.equals(".") || part.equals("..")) return null;
        }

        if (parts.length == 4 && parts[3].toLowerCase(Locale.ROOT).startsWith("natives-")) {
            return null;
        }

        String group = parts[0].replace('.', '/');
        String artifactName = parts[1];
        String version = parts[2];
        String classifier = parts.length == 4 ? "-" + parts[3] : "";
        String fileName = artifactName + "-" + version + classifier + ".jar";
        String path = safePath(group + "/" + artifactName + "/" + version + "/" + fileName);

        return new Artifact(path, repository(library) + path, null);
    }

    private static String repository(JSONObject library) {
        String base = library.optString("url", "https://libraries.minecraft.net/");
        if (base.isEmpty()) base = "https://libraries.minecraft.net/";
        return base.endsWith("/") ? base : base + "/";
    }

    public static String safePath(String path) throws IOException {
        if (path == null || path.isEmpty() || path.startsWith("/")
                || path.startsWith("\\") || path.contains("\\")) {
            throw new IOException("مسار مكتبة غير آمن: " + path);
        }
        for (String part : path.split("/")) {
            if (part.isEmpty() || part.equals(".") || part.equals("..")) {
                throw new IOException("مسار مكتبة غير آمن: " + path);
            }
        }
        return path;
    }

    public static boolean allowed(JSONArray rules) {
        if (rules == null || rules.length() == 0) return true;

        boolean result = false;
        String arch = normalizeArch(System.getProperty("os.arch", ""));
        String osVersion = System.getProperty("os.version", "");

        for (int i = 0; i < rules.length(); i++) {
            JSONObject rule = rules.optJSONObject(i);
            if (rule == null) continue;

            boolean matches = true;
            JSONObject os = rule.optJSONObject("os");
            if (os != null) {
                String name = os.optString("name", "");
                if (!name.isEmpty() && !"linux".equals(name)) matches = false;

                String wantedArch = os.optString("arch", "");
                if (!wantedArch.isEmpty()
                        && !arch.equals(normalizeArch(wantedArch))) matches = false;

                String wantedVersion = os.optString("version", "");
                if (!wantedVersion.isEmpty()) {
                    try {
                        if (!Pattern.matches(wantedVersion, osVersion)) matches = false;
                    } catch (RuntimeException invalidRegex) {
                        matches = false;
                    }
                }
            }

            JSONObject features = rule.optJSONObject("features");
            if (features != null) {
                java.util.Iterator<String> keys = features.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    // Unsupported launcher features are currently false.
                    if (features.optBoolean(key, false)) matches = false;
                }
            }

            if (matches) {
                result = "allow".equals(rule.optString("action", "allow"));
            }
        }
        return result;
    }

    private static String normalizeArch(String value) {
        String a = value.toLowerCase(Locale.ROOT);
        if (a.equals("aarch64") || a.equals("arm64") || a.equals("armv8-a")) return "aarch64";
        if (a.equals("amd64") || a.equals("x86_64") || a.equals("x64")) return "x86_64";
        if (a.equals("x86") || a.matches("i[3-6]86")) return "x86";
        if (a.equals("arm") || a.equals("arm32") || a.equals("armv7l")) return "arm";
        return a;
    }
}
