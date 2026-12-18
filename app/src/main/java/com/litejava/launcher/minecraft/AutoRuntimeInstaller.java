package com.litejava.launcher.minecraft;

import android.content.Context;
import android.system.Os;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.tukaani.xz.XZInputStream;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Locale;

/** Downloads official Amethyst/AngelAura Android ARM64 JRE archives and safely extracts them. */
public final class AutoRuntimeInstaller {
    public interface Listener {
        void onStatus(String message);
        void onProgress(int percent);
    }
    private static final String BASE = "https://github.com/AngelAuraMC/angelauramc-openjdk-build/releases/download/";
    private final File runtimeRoot;
    private final Listener listener;

    public AutoRuntimeInstaller(Context context, Listener listener) {
        runtimeRoot = new File(context.getFilesDir(), "LiteJavaLauncherData/runtimes");
        this.listener = listener;
    }

    public File installArm64(int javaVersion) throws Exception {
        String asset;
        String sha256;
        if (javaVersion == 8) {
            asset = "jre8-android-arm64.tar.xz";
            sha256 = "9a59124d9791957d55c68be664ab76831f336cf2e1e1cd4414220c6fdbf0e06d";
        } else if (javaVersion == 17) {
            asset = "jre17-android-arm64.tar.xz";
            sha256 = "e162c860fe05ee4a4e4af7606437419879f6c748386a7b09fa77d10db6a64091";
        } else if (javaVersion == 21) {
            asset = "jre21-android-arm64.tar.xz";
            sha256 = "8d41ec401ee59f7722df60ed991f81ad146e130452804bfdd8a05d3436f7bbfe";
        } else if (javaVersion == 25) {
            asset = "jre25-android-arm64.tar.xz";
            sha256 = "d3eb7afe2240c26728a1bb440502c5f18ac3883e932d202dd7f0c9bcbbce4c37";
        } else {
            throw new IllegalArgumentException("إصدار Java غير مدعوم: " + javaVersion);
        }
        if (!runtimeRoot.isDirectory() && !runtimeRoot.mkdirs()) throw new IOException("تعذر إنشاء مجلد Runtime");
        File archive = new File(runtimeRoot, asset);
        File target = new File(runtimeRoot, "java" + javaVersion + "-arm64");
        if (new File(target, ".litejava-installed").isFile()) {
            status("Java " + javaVersion + " موجود مسبقاً.");
            return target;
        }
        status("تنزيل Java " + javaVersion + " ARM64 من مستودع Amethyst الرسمي...");
        download(BASE + "download_jre" + javaVersion + "/" + asset, archive);
        status("التحقق من SHA-256...");
        String actual = sha256(archive);
        if (!sha256.equals(actual)) {
            archive.delete();
            throw new IOException("فشل التحقق من سلامة أرشيف Java (SHA-256)");
        }
        status("فك ضغط ملفات Java " + javaVersion + "...");
        File staging = new File(runtimeRoot, "java" + javaVersion + ".staging");
        deleteTree(staging);
        if (!staging.mkdirs()) throw new IOException("تعذر إنشاء مجلد مؤقت");
        try (InputStream file = new BufferedInputStream(new FileInputStream(archive));
             XZInputStream xz = new XZInputStream(file);
             TarArchiveInputStream tar = new TarArchiveInputStream(xz)) {
            TarArchiveEntry entry;
            byte[] buffer = new byte[32768];
            while ((entry = tar.getNextTarEntry()) != null) {
                String entryName = entry.getName();
                while (entryName.startsWith("./")) entryName = entryName.substring(2);
                if (entryName.isEmpty() || entryName.equals(".")) continue;
                File out = new File(staging, entryName);
                String root = staging.getCanonicalPath() + File.separator;
                if (!out.getCanonicalPath().startsWith(root)) throw new IOException("أرشيف غير آمن: مسار خارج المجلد");
                if (entry.isDirectory()) { if (!out.isDirectory() && !out.mkdirs()) throw new IOException("تعذر إنشاء مجلد داخل Runtime"); continue; }
                File parent = out.getParentFile();
                if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new IOException("تعذر إنشاء مجلد ملف Runtime");
                if (entry.isSymbolicLink()) {
                    File linkTarget = new File(parent, entry.getLinkName());
                    if (!linkTarget.getCanonicalPath().startsWith(root)) throw new IOException("رابط رمزي خارج مجلد Runtime");
                    Os.symlink(entry.getLinkName(), out.getAbsolutePath());
                    continue;
                }
                if (entry.isLink()) {
                    File hardTarget = new File(staging, entry.getLinkName());
                    if (!hardTarget.getCanonicalPath().startsWith(root) || !hardTarget.isFile()) throw new IOException("رابط صلب غير صالح داخل Runtime");
                    Os.link(hardTarget.getAbsolutePath(), out.getAbsolutePath());
                    continue;
                }
                try (OutputStream os = new BufferedOutputStream(new FileOutputStream(out))) {
                    int n; while ((n = tar.read(buffer)) != -1) os.write(buffer, 0, n);
                }
                if ((entry.getMode() & 0111) != 0) out.setExecutable(true, false);
            }
        } catch (Exception e) { deleteTree(staging); throw e; }
        File marker = new File(staging, ".litejava-installed");
        try (FileWriter w = new FileWriter(marker)) { w.write("source=AngelAuraMC\njava=" + javaVersion + "\narch=arm64\nsha256=" + sha256 + "\n"); }
        deleteTree(target);
        if (!staging.renameTo(target)) throw new IOException("تعذر تثبيت ملفات Java بعد فك الضغط");
        archive.delete();
        status("تم تنزيل وفك ضغط Java " + javaVersion + " بنجاح.");
        return target;
    }

    private void download(String address, File target) throws Exception {
        File temp = new File(target.getPath() + ".part");
        HttpURLConnection c = (HttpURLConnection) new URL(address).openConnection();
        c.setConnectTimeout(20000); c.setReadTimeout(45000); c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", "LiteJavaLauncher/1.5");
        int code = c.getResponseCode();
        if (code < 200 || code >= 300) { c.disconnect(); throw new IOException("خادم التنزيل أعاد HTTP " + code); }
        int total = c.getContentLength(); long done = 0;
        try (InputStream in = new BufferedInputStream(c.getInputStream()); OutputStream out = new BufferedOutputStream(new FileOutputStream(temp))) {
            byte[] b = new byte[32768]; int n; int last = -1;
            while ((n = in.read(b)) != -1) {
                out.write(b, 0, n); done += n;
                int p = total > 0 ? (int)(done * 100 / total) : -1;
                if (p != last) { if (listener != null) listener.onProgress(p); last = p; }
            }
        } catch (Exception e) { temp.delete(); throw e; }
        finally { c.disconnect(); }
        if (target.exists()) target.delete();
        if (!temp.renameTo(target)) { temp.delete(); throw new IOException("تعذر حفظ أرشيف Java"); }
    }

    private String sha256(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(f)) { byte[] b = new byte[32768]; int n; while ((n = in.read(b)) != -1) md.update(b, 0, n); }
        StringBuilder s = new StringBuilder(); for (byte b : md.digest()) s.append(String.format(Locale.US, "%02x", b & 255)); return s.toString();
    }
    private void status(String s) { if (listener != null) listener.onStatus(s); }
    private void deleteTree(File f) { if (f == null || !f.exists()) return; if (f.isDirectory()) { File[] children = f.listFiles(); if (children != null) for (File c : children) deleteTree(c); } f.delete(); }
}
