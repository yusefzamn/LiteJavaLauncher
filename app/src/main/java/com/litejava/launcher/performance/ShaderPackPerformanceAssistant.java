package com.litejava.launcher.performance;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.HashSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Safe, profile-scoped shader and video settings helpers.
 *
 * Iris stores the active pack name in config/iris.properties and custom option
 * values in shaderpacks/<active-pack-name>.txt. This class only edits that
 * Iris-owned settings file; it never rewrites a shader ZIP or shaders.properties.
 */
public final class ShaderPackPerformanceAssistant {
    private static final int MAX_SHADER_PROPERTIES_BYTES = 512 * 1024;
    private static final String BACKUP_DIRECTORY = ".litejava-backups";

    private ShaderPackPerformanceAssistant() { }

    public static String getActiveShaderPackName(File configDirectory) throws IOException {
        if (configDirectory == null) return null;
        File irisConfig = new File(configDirectory, "iris.properties");
        if (!irisConfig.isFile()) return null;
        Properties values = new Properties();
        try (InputStream input = new FileInputStream(irisConfig)) {
            values.load(input);
        }
        String name = values.getProperty("shaderPack", "").trim();
        if (name.isEmpty() || "(internal)".equalsIgnoreCase(name)) return null;
        validatePackName(name);
        return name;
    }

    /**
     * Applies a profile declared by the shader pack itself. Only MakeUp packs
     * exposing both known low-performance profiles are accepted.
     */
    public static String applyMakeUpProfile(File configDirectory, File shaderpacksDirectory,
                                            String profileName) throws IOException {
        if (!"shadowless_low".equals(profileName) && !"no_effects".equals(profileName)) {
            throw new IOException("ملف تحسين الشيدر المطلوب غير مدعوم.");
        }
        String packName = getActiveShaderPackName(configDirectory);
        if (packName == null) {
            throw new IOException("مفيش Shader Pack نشط في بروفايل Minecraft الحالي.");
        }
        if (!packName.toLowerCase(java.util.Locale.ROOT).contains("makeup")) {
            throw new IOException("المساعد الحالي مخصص لـ MakeUp UltraFast. الشيدر النشط: " + packName);
        }
        validatePackName(packName);

        File root = requireDirectory(shaderpacksDirectory, "مجلد الشيدرز");
        File pack = new File(root, packName);
        requireChild(root, pack, "ملف الشيدر");
        if (!pack.exists()) throw new IOException("ملف الشيدر النشط غير موجود: " + packName);

        Properties shaderProperties = loadShaderProperties(pack);
        if (!shaderProperties.containsKey("profile.shadowless_low")
                || !shaderProperties.containsKey("profile.no_effects")) {
            throw new IOException("الملف النشط لا يحتوي ملفات MakeUp منخفضة الحمل المتوقعة.");
        }

        Map<String, String> profileValues = new LinkedHashMap<>();
        expandProfile(profileName, shaderProperties, profileValues, new HashSet<String>());
        if (profileValues.size() < 8) {
            throw new IOException("تعذر قراءة إعدادات ملف الشيدر بأمان.");
        }

        // Iris uses <selected shader pack name>.txt, including ".zip" when present.
        File configFile = new File(root, packName + ".txt");
        requireChild(root, configFile, "ملف إعدادات Iris");
        Properties merged = new Properties();
        if (configFile.isFile()) {
            try (InputStream input = new FileInputStream(configFile)) {
                merged.load(input);
            }
        }

        File backup = null;
        if (configFile.isFile()) {
            backup = createShaderBackup(root, configFile);
        }

        for (Map.Entry<String, String> entry : profileValues.entrySet()) {
            merged.setProperty(entry.getKey(), entry.getValue());
        }
        writePropertiesSafely(configFile, merged);
        return "تم تفعيل " + profileName + " لـ " + packName
                + " (" + profileValues.size() + " إعداد)"
                + (backup == null ? "؛ لم تكن هناك إعدادات سابقة." : "؛ تم حفظ نسخة احتياطية.");
    }

    public static String restoreLatestShaderBackup(File configDirectory,
                                                   File shaderpacksDirectory) throws IOException {
        String packName = getActiveShaderPackName(configDirectory);
        if (packName == null) throw new IOException("مفيش Shader Pack نشط في البروفايل الحالي.");
        validatePackName(packName);
        File root = requireDirectory(shaderpacksDirectory, "مجلد الشيدرز");
        File target = new File(root, packName + ".txt");
        requireChild(root, target, "ملف إعدادات Iris");
        File backupDirectory = new File(root, BACKUP_DIRECTORY);
        if (!backupDirectory.isDirectory()) throw new IOException("مفيش نسخة احتياطية محفوظة للشيدر ده.");
        File[] backups = backupDirectory.listFiles((dir, name) ->
                name.startsWith(target.getName() + ".") && name.endsWith(".bak"));
        if (backups == null || backups.length == 0) {
            throw new IOException("مفيش نسخة احتياطية محفوظة للشيدر ده.");
        }
        List<File> ordered = new ArrayList<>();
        Collections.addAll(ordered, backups);
        ordered.sort(Comparator.comparingLong(File::lastModified).reversed());
        File latest = ordered.get(0);
        copyFile(latest, target);
        return "تمت استعادة نسخة الشيدر من " + latest.getName();
    }

    /**
     * Applies the launcher's FPS/VSync controls to Minecraft's real options.txt.
     * With compactGraphics=true, it also enables low-cost vanilla settings.
     *
     * @return number of changed options; zero when options.txt does not exist yet
     */
    public static int applyMinecraftOptions(File gameDirectory, int fpsLimit,
                                             boolean vsync, boolean compactGraphics)
            throws IOException {
        if (gameDirectory == null || !gameDirectory.isDirectory()) return 0;
        File root = gameDirectory.getCanonicalFile();
        File optionsFile = new File(root, "options.txt");
        if (!optionsFile.exists()) return 0;
        if (!optionsFile.isFile() || !optionsFile.getCanonicalFile().equals(optionsFile.getAbsoluteFile())) {
            throw new IOException("مسار options.txt غير آمن.");
        }

        List<String> lines = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                new FileInputStream(optionsFile), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) lines.add(line);
        }
        // A missing data-version marker means Minecraft may replace this file on startup.
        boolean hasVersion = false;
        for (String line : lines) {
            int split = line.indexOf(':');
            if (split > 0 && "version".equals(line.substring(0, split))) {
                hasVersion = true;
                break;
            }
        }
        if (!hasVersion) return 0;

        Map<String, String> desired = new LinkedHashMap<>();
        desired.put("maxFps", String.valueOf(Math.max(10, Math.min(260, fpsLimit))));
        desired.put("enableVsync", Boolean.toString(vsync));
        if (compactGraphics) {
            desired.put("renderDistance", "2");
            desired.put("simulationDistance", "5");
            desired.put("particles", "2");
            desired.put("renderClouds", "false");
            desired.put("biomeBlendRadius", "0");
            desired.put("entityDistanceScaling", "0.5");
            desired.put("entityShadows", "false");
        }

        Set<String> found = new HashSet<>();
        int changed = 0;
        List<String> updated = new ArrayList<>(lines.size() + desired.size());
        for (String line : lines) {
            int split = line.indexOf(':');
            if (split <= 0) {
                updated.add(line);
                continue;
            }
            String key = line.substring(0, split);
            String value = desired.get(key);
            if (value == null) {
                updated.add(line);
                continue;
            }
            found.add(key);
            String replacement = key + ":" + value;
            if (!replacement.equals(line)) changed++;
            updated.add(replacement);
        }
        for (Map.Entry<String, String> option : desired.entrySet()) {
            if (!found.contains(option.getKey())) {
                updated.add(option.getKey() + ":" + option.getValue());
                changed++;
            }
        }
        if (changed == 0) return 0;

        File backup = new File(root, "options.txt.litejava-backup");
        if (!backup.exists()) copyFile(optionsFile, backup);

        File temporary = new File(root, "options.txt.litejava-part");
        try (Writer writer = new OutputStreamWriter(new FileOutputStream(temporary),
                StandardCharsets.UTF_8)) {
            for (String line : updated) {
                writer.write(line);
                writer.write('\n');
            }
            writer.flush();
        }

        File displaced = new File(root, "options.txt.litejava-old");
        if (displaced.exists() && !displaced.delete()) {
            temporary.delete();
            throw new IOException("تعذر تنظيف ملف إعداد مؤقت سابق.");
        }
        if (!optionsFile.renameTo(displaced)) {
            temporary.delete();
            throw new IOException("تعذر تجهيز options.txt للحفظ الآمن.");
        }
        if (!temporary.renameTo(optionsFile)) {
            displaced.renameTo(optionsFile);
            temporary.delete();
            throw new IOException("تعذر حفظ إعدادات Minecraft؛ تمت محاولة استعادة الملف السابق.");
        }
        displaced.delete();
        return changed;
    }

    private static Properties loadShaderProperties(File pack) throws IOException {
        if (pack.isDirectory()) {
            File propertiesFile = findShaderProperties(pack, 0);
            if (propertiesFile == null) throw new IOException("ملف shaders.properties غير موجود داخل الشيدر.");
            if (propertiesFile.length() > MAX_SHADER_PROPERTIES_BYTES) {
                throw new IOException("ملف إعدادات الشيدر أكبر من الحد المسموح.");
            }
            try (InputStream input = new FileInputStream(propertiesFile)) {
                Properties values = new Properties();
                values.load(input);
                return values;
            }
        }
        if (!pack.isFile() || !pack.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".zip")) {
            throw new IOException("صيغة ملف الشيدر غير مدعومة.");
        }
        try (ZipFile zip = new ZipFile(pack)) {
            java.util.Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName().replace('\\', '/');
                if (entry.isDirectory() || !(name.equals("shaders/shaders.properties")
                        || name.endsWith("/shaders/shaders.properties"))) continue;
                if (entry.getSize() > MAX_SHADER_PROPERTIES_BYTES) {
                    throw new IOException("ملف إعدادات الشيدر أكبر من الحد المسموح.");
                }
                try (InputStream input = zip.getInputStream(entry)) {
                    byte[] bytes = readBounded(input, MAX_SHADER_PROPERTIES_BYTES);
                    Properties values = new Properties();
                    try (ByteArrayInputStream bounded = new ByteArrayInputStream(bytes)) {
                        values.load(bounded);
                    }
                    return values;
                }
            }
        }
        throw new IOException("ملف shaders.properties غير موجود داخل ZIP.");
    }

    private static File findShaderProperties(File directory, int depth) throws IOException {
        if (depth > 4) return null;
        File direct = new File(directory, "shaders/shaders.properties");
        if (direct.isFile() && isChild(directory.getCanonicalFile(), direct.getCanonicalFile())) {
            return direct;
        }
        File[] children = directory.listFiles();
        if (children == null) return null;
        for (File child : children) {
            if (child.isDirectory() && !child.getName().startsWith(".")) {
                File found = findShaderProperties(child, depth + 1);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static byte[] readBounded(InputStream input, int maximum) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int total = 0;
        int count;
        while ((count = input.read(buffer)) != -1) {
            total += count;
            if (total > maximum) throw new IOException("ملف إعدادات الشيدر أكبر من الحد المسموح.");
            output.write(buffer, 0, count);
        }
        return output.toByteArray();
    }

    private static void expandProfile(String name, Properties source,
                                      Map<String, String> output, Set<String> visiting)
            throws IOException {
        if (!visiting.add(name)) throw new IOException("ملفات تحسين الشيدر تحتوي إحالة دائرية.");
        String value = source.getProperty("profile." + name);
        if (value == null || value.trim().isEmpty()) {
            throw new IOException("ملف الشيدر لا يحتوي profile." + name);
        }
        for (String token : value.trim().split("\\s+")) {
            if (token.isEmpty() || token.startsWith("#")) continue;
            if (token.startsWith("!program.")) continue;
            if (token.startsWith("profile.")) {
                expandProfile(token.substring("profile.".length()), source, output, visiting);
                continue;
            }
            boolean enabled = true;
            String option = token;
            if (option.startsWith("!") && option.length() > 1) {
                enabled = false;
                option = option.substring(1);
            }
            int separator = option.indexOf('=');
            if (separator < 0) separator = option.indexOf(':');
            if (separator > 0) {
                String key = option.substring(0, separator);
                String setting = option.substring(separator + 1);
                if (key.matches("[A-Za-z0-9_.-]{1,100}") && !setting.isEmpty()) {
                    output.put(key, setting);
                }
            } else if (option.matches("[A-Za-z0-9_.-]{1,100}")) {
                output.put(option, Boolean.toString(enabled));
            }
        }
        visiting.remove(name);
    }

    private static File createShaderBackup(File root, File configFile) throws IOException {
        File backupDirectory = new File(root, BACKUP_DIRECTORY);
        if (!backupDirectory.exists() && !backupDirectory.mkdirs()) {
            throw new IOException("تعذر إنشاء مجلد النسخ الاحتياطية لإعدادات الشيدر.");
        }
        requireChild(root, backupDirectory, "مجلد النسخ الاحتياطية");
        File backup = new File(backupDirectory,
                configFile.getName() + "." + System.currentTimeMillis() + ".bak");
        copyFile(configFile, backup);
        return backup;
    }

    private static void writePropertiesSafely(File target, Properties properties) throws IOException {
        File parent = target.getParentFile();
        File temporary = File.createTempFile(".litejava-shader-", ".tmp", parent);
        try (FileOutputStream output = new FileOutputStream(temporary)) {
            properties.store(output, "LiteJavaLauncher shader performance preset");
            output.getFD().sync();
        } catch (IOException error) {
            temporary.delete();
            throw error;
        }

        File displaced = new File(parent, target.getName() + ".litejava-old");
        if (displaced.exists() && !displaced.delete()) {
            temporary.delete();
            throw new IOException("تعذر تنظيف ملف إعدادات شيدر مؤقت.");
        }
        if (target.exists() && !target.renameTo(displaced)) {
            temporary.delete();
            throw new IOException("تعذر تجهيز ملف إعدادات الشيدر للحفظ.");
        }
        if (!temporary.renameTo(target)) {
            if (displaced.exists()) displaced.renameTo(target);
            temporary.delete();
            throw new IOException("فشل حفظ إعدادات الشيدر؛ تمت محاولة استرجاع النسخة السابقة.");
        }
        if (displaced.exists()) displaced.delete();
    }

    private static void copyFile(File source, File destination) throws IOException {
        File parent = destination.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("تعذر إنشاء مجلد النسخة الاحتياطية.");
        }
        try (InputStream input = new FileInputStream(source);
             FileOutputStream output = new FileOutputStream(destination)) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            output.getFD().sync();
        }
    }

    private static File requireDirectory(File directory, String description) throws IOException {
        if (directory == null || !directory.isDirectory()) {
            throw new IOException(description + " غير موجود.");
        }
        return directory.getCanonicalFile();
    }

    private static void requireChild(File parent, File child, String description) throws IOException {
        File canonicalParent = parent.getCanonicalFile();
        File canonicalChild = child.getCanonicalFile();
        if (!isChild(canonicalParent, canonicalChild)) {
            throw new IOException("مسار " + description + " خارج مجلد البروفايل.");
        }
    }

    private static boolean isChild(File parent, File child) {
        String parentPath = parent.getPath();
        String childPath = child.getPath();
        return childPath.startsWith(parentPath + File.separator);
    }

    private static void validatePackName(String name) throws IOException {
        if (name == null || name.isEmpty() || name.length() > 180
                || name.contains("/") || name.contains("\\")
                || name.equals(".") || name.equals("..") || name.contains("..")) {
            throw new IOException("اسم ملف الشيدر غير صالح.");
        }
    }
}
