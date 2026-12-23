package com.litejava.launcher.core;

import android.graphics.BitmapFactory;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Launcher-wide library for manually imported Minecraft skin and cape PNG textures. */
public final class CosmeticLibraryManager {
    public static final String SKINS = "skins";
    public static final String CAPES = "capes";
    private static final long MAX_FILE_BYTES = 8L * 1024L * 1024L;
    private static final int MAX_TEXTURE_EDGE = 1024;

    private final File libraryRoot;

    public CosmeticLibraryManager(File launcherDataRoot) throws IOException {
        if (launcherDataRoot == null) throw new IllegalArgumentException("launcherDataRoot is null");
        File parent = launcherDataRoot.getCanonicalFile();
        if (!parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("Cannot create launcher data directory");
        }
        File requestedLibraryRoot = new File(parent, "library/cosmetics").getAbsoluteFile();
        libraryRoot = requestedLibraryRoot.getCanonicalFile();
        String prefix = parent.getCanonicalPath() + File.separator;
        if (!requestedLibraryRoot.equals(libraryRoot)
                || !libraryRoot.getPath().startsWith(prefix)) {
            throw new IOException("Cosmetic library escaped launcher data directory");
        }
        ensureCategory(SKINS);
        ensureCategory(CAPES);
        cleanupInterruptedImports();
    }

    public synchronized File getDirectory(String category) throws IOException {
        validateCategory(category);
        File requestedDirectory = new File(libraryRoot, category).getAbsoluteFile();
        File directory = requestedDirectory.getCanonicalFile();
        if (!requestedDirectory.equals(directory)) {
            throw new IOException("Symbolic links are not allowed in the cosmetic library");
        }
        requireInside(libraryRoot, directory);
        if (!directory.isDirectory() && !directory.mkdirs()) {
            throw new IOException("Cannot create cosmetic library category");
        }
        return directory;
    }

    public synchronized List<File> list(String category) throws IOException {
        File directory = getDirectory(category);
        File[] files = directory.listFiles(file -> {
            if (!file.isFile() || !file.getName().toLowerCase(Locale.ROOT).endsWith(".png")) {
                return false;
            }
            try {
                return file.getAbsoluteFile().equals(file.getCanonicalFile());
            } catch (IOException error) {
                return false;
            }
        });
        List<File> result = new ArrayList<>();
        if (files != null) {
            Collections.addAll(result, files);
        }
        Collections.sort(result, Comparator.comparingLong(File::lastModified).reversed());
        return result;
    }

    /** Copies, bounds, and validates a PNG before making it visible in the library. */
    public synchronized File importPng(String category, String displayName, InputStream input)
            throws IOException {
        validateCategory(category);
        if (input == null) throw new IOException("لم يتم فتح الصورة");
        File directory = getDirectory(category);
        File temporary = new File(directory, ".import-" + UUID.randomUUID() + ".tmp")
                .getAbsoluteFile();
        if (!temporary.getParentFile().equals(directory.getCanonicalFile())
                || !temporary.equals(temporary.getCanonicalFile())) {
            throw new IOException("Cosmetic staging path is not safe");
        }
        long total = 0;
        try (FileOutputStream output = new FileOutputStream(temporary)) {
            byte[] buffer = new byte[32 * 1024];
            int count;
            while ((count = input.read(buffer)) != -1) {
                total += count;
                if (total > MAX_FILE_BYTES) {
                    throw new IOException("حجم الصورة أكبر من 8 ميجابايت");
                }
                output.write(buffer, 0, count);
            }
            output.getFD().sync();
        } catch (Exception error) {
            temporary.delete();
            if (error instanceof IOException) throw (IOException) error;
            throw new IOException("تعذر حفظ الصورة", error);
        }

        try {
            validateTexture(temporary, category);
            String base = safeName(displayName);
            if (base.toLowerCase(Locale.ROOT).endsWith(".png")) {
                base = base.substring(0, base.length() - 4);
            }
            if (base.isEmpty()) base = "texture";
            String filename = base + "-" + UUID.randomUUID().toString().substring(0, 8) + ".png";
            File requestedDestination = new File(directory, filename).getAbsoluteFile();
            File destination = requestedDestination.getCanonicalFile();
            if (!requestedDestination.equals(destination) || destination.exists()) {
                throw new IOException("مسار الصورة النهائي غير آمن أو مستخدم بالفعل.");
            }
            requireInside(directory, destination);
            if (!directory.equals(directory.getCanonicalFile())
                    || !temporary.equals(temporary.getCanonicalFile())) {
                throw new IOException("تغير مسار مكتبة المظاهر أثناء الاستيراد.");
            }
            try {
                android.system.Os.rename(temporary.getAbsolutePath(), destination.getAbsolutePath());
            } catch (android.system.ErrnoException renameError) {
                throw new IOException("تعذر اعتماد الصورة في المكتبة.", renameError);
            }
            return destination;
        } catch (Exception error) {
            temporary.delete();
            if (error instanceof IOException) throw (IOException) error;
            throw new IOException("الصورة غير صالحة", error);
        }
    }

    public synchronized void delete(String category, File item) throws IOException {
        File directory = getDirectory(category);
        if (item == null) throw new IOException("العنصر غير موجود");
        File target = item.getCanonicalFile();
        if (!item.getAbsoluteFile().equals(target)) {
            throw new IOException("Symbolic links cannot be deleted as cosmetic files");
        }
        requireInside(directory, target);
        if (!target.isFile() || !target.getName().toLowerCase(Locale.ROOT).endsWith(".png")) {
            throw new IOException("ملف المكتبة غير صالح");
        }
        if (!target.delete()) throw new IOException("تعذر حذف العنصر");
    }

    private void cleanupInterruptedImports() throws IOException {
        for (String category : new String[] {SKINS, CAPES}) {
            File directory = ensureCategory(category);
            File[] entries = directory.listFiles();
            if (entries == null) continue;
            for (File entry : entries) {
                if (!entry.getName().matches("\\.import-[A-Fa-f0-9-]{36}\\.tmp")) continue;
                File absolute = entry.getAbsoluteFile();
                File canonical = entry.getCanonicalFile();
                if (!absolute.equals(canonical)) {
                    // Remove the staging link itself; never follow it.
                    entry.delete();
                } else if (directory.equals(canonical.getParentFile()) && canonical.isFile()) {
                    canonical.delete();
                }
            }
        }
    }

    private File ensureCategory(String category) throws IOException {
        validateCategory(category);
        File requestedDirectory = new File(libraryRoot, category).getAbsoluteFile();
        File directory = requestedDirectory.getCanonicalFile();
        if (!requestedDirectory.equals(directory)) {
            throw new IOException("Symbolic links are not allowed in the cosmetic library");
        }
        requireInside(libraryRoot, directory);
        if (!directory.isDirectory() && !directory.mkdirs()) {
            throw new IOException("Cannot create cosmetic category: " + category);
        }
        return directory;
    }

    private static void validateTexture(File file, String category) throws IOException {
        if (!file.isFile() || file.length() < 32 || file.length() > MAX_FILE_BYTES) {
            throw new IOException("ملف PNG غير صالح أو حجمه غير مناسب");
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), options);
        int width = options.outWidth;
        int height = options.outHeight;
        if (!"image/png".equalsIgnoreCase(options.outMimeType)
                || width < 1 || height < 1
                || width > MAX_TEXTURE_EDGE || height > MAX_TEXTURE_EDGE) {
            throw new IOException("الملف لازم يكون صورة PNG بأبعاد مناسبة");
        }

        if (SKINS.equals(category)) {
            boolean squareSkin = width == height && width >= 64 && width % 64 == 0;
            boolean legacySkin = width == height * 2 && width >= 64
                    && width % 64 == 0 && height % 32 == 0;
            if (!squareSkin && !legacySkin) {
                throw new IOException("مقاس السكن لازم يكون 64×64 أو 64×32 أو مضاعفاتهم");
            }
        } else {
            if (width != height * 2 || width < 64 || width % 64 != 0 || height % 32 != 0) {
                throw new IOException("مقاس الكاب لازم يكون 64×32 أو مضاعفاته");
            }
        }
    }

    private static String safeName(String value) {
        if (value == null) return "";
        String clean = value.trim().replaceAll("[^\\p{L}\\p{N}._-]+", "_");
        clean = clean.replaceAll("^[.]+", "").replaceAll("[.]+$", "");
        if (clean.length() > 48) clean = clean.substring(0, 48);
        return clean;
    }

    private static void validateCategory(String category) {
        if (!SKINS.equals(category) && !CAPES.equals(category)) {
            throw new IllegalArgumentException("Unsupported cosmetic category");
        }
    }

    private static void requireInside(File parent, File child) throws IOException {
        String prefix = parent.getCanonicalPath() + File.separator;
        if (!child.getCanonicalPath().startsWith(prefix)) {
            throw new IOException("Cosmetic library path escaped its directory");
        }
    }
}
