package com.litejava.launcher;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Build;
import android.provider.OpenableColumns;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.AutoCompleteTextView;
import android.widget.ArrayAdapter;
import android.widget.ProgressBar;
import android.widget.Spinner;
import android.widget.EditText;
import android.view.View;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import com.litejava.launcher.core.PathManager;
import com.litejava.launcher.performance.WeakDeviceConfig;
import com.litejava.launcher.minecraft.AutoRuntimeInstaller;
import com.litejava.launcher.minecraft.MinecraftInstaller;
import com.litejava.launcher.minecraft.RuntimeStatus;
import com.litejava.launcher.minecraft.RuntimeProbe;
import com.litejava.launcher.jvm.JvmBridge;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.util.Date;
import java.util.Properties;
import java.util.List;
import java.util.ArrayList;

public class MainActivity extends Activity {
    private static final int PICK_JAVA = 101;
    private static final int PICK_LWJGL = 102;
    private static final int PICK_RENDERER = 103;
    private static final int PICK_LOG_EXPORT = 104;

    private TextView tvConfigSummary, tvLogs, tvDeviceInfo, tvRuntimeStatus;
    private TextView tvDownloadProgress, tvJavaFile, tvLwjglFile, tvRendererFile;
    private WeakDeviceConfig currentConfig;
    private PathManager pathManager;
    private int availableRamMb;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private Button btnInstall;
    private AutoCompleteTextView versionPicker;
    private ProgressBar downloadProgress;
    private final List<MinecraftInstaller.VersionInfo> availableVersions = new ArrayList<>();
    private SharedPreferences componentPrefs;
    private Spinner javaVersionPicker;
    private Spinner accountModePicker;
    private EditText offlinePlayerName;
    private ProgressBar autoRuntimeProgress;
    private TextView tvAutoRuntimeStatus;
    private Button btnAutoInstallJava;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        tvConfigSummary = findViewById(R.id.tvConfigSummary);
        tvLogs = findViewById(R.id.tvLogs);
        tvDeviceInfo = findViewById(R.id.tvDeviceInfo);
        tvRuntimeStatus = findViewById(R.id.tvRuntimeStatus);
        tvDownloadProgress = findViewById(R.id.tvDownloadProgress);
        downloadProgress = findViewById(R.id.downloadProgress);
        tvJavaFile = findViewById(R.id.tvJavaFile);
        tvLwjglFile = findViewById(R.id.tvLwjglFile);
        tvRendererFile = findViewById(R.id.tvRendererFile);
        javaVersionPicker = findViewById(R.id.javaVersionPicker);
        autoRuntimeProgress = findViewById(R.id.autoRuntimeProgress);
        tvAutoRuntimeStatus = findViewById(R.id.tvAutoRuntimeStatus);
        btnAutoInstallJava = findViewById(R.id.btnAutoInstallJava);
        Button btnExportLogs = findViewById(R.id.btnExportLogs);
        btnExportLogs.setOnClickListener(v -> chooseLogExportLocation());
        ArrayAdapter<String> javaAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, new String[]{"Java 17 (Minecraft 1.17 – 1.20.4)", "Java 21 (Minecraft 1.20.5 وما بعده)"});
        javaAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        javaVersionPicker.setAdapter(javaAdapter);
        btnAutoInstallJava.setOnClickListener(v -> installJavaAutomatically());

        Button weak = findViewById(R.id.btnWeakPreset);
        Button balanced = findViewById(R.id.btnBalancedPreset);
        btnInstall = findViewById(R.id.btnInstallSelected);
        Button refresh = findViewById(R.id.btnRefreshVersions);
        versionPicker = findViewById(R.id.versionPicker);
        Button play = findViewById(R.id.btnPlay);

        componentPrefs = getSharedPreferences("selected_components", MODE_PRIVATE);

        accountModePicker = findViewById(R.id.accountModePicker);
        offlinePlayerName = findViewById(R.id.offlinePlayerName);

        ArrayAdapter<String> accountAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item,
                new String[]{"ملف لاعب محلي (Offline)",
                "تسجيل Microsoft"});
        accountAdapter.setDropDownViewResource(
                android.R.layout.simple_spinner_dropdown_item);
        accountModePicker.setAdapter(accountAdapter);

        accountModePicker.setSelection(
                componentPrefs.getInt("account_mode", 0));
        offlinePlayerName.setText(
                componentPrefs.getString("offline_player_name", ""));

        accountModePicker.setOnItemSelectedListener(
                new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(
                    android.widget.AdapterView<?> parent,
                    View view, int position, long id) {
                componentPrefs.edit().putInt("account_mode", position).apply();
                offlinePlayerName.setEnabled(position == 0);
            }
            @Override public void onNothingSelected(
                    android.widget.AdapterView<?> parent) { }
        });

        offlinePlayerName.setEnabled(
                accountModePicker.getSelectedItemPosition() == 0);
        offlinePlayerName.setOnFocusChangeListener((view, hasFocus) -> {
            if (!hasFocus) saveOfflinePlayerName();
        });
        availableRamMb = getAvailableRamMb();
        pathManager = new PathManager(getFilesDir());
        if (!pathManager.ensureDirectoriesExist()) appendLog("تعذر إنشاء بعض مجلدات البيانات.");

        currentConfig = loadConfig();
        renderConfig();
        tvDeviceInfo.setText("Android " + Build.VERSION.RELEASE + " • " + Build.MANUFACTURER
                + " " + Build.MODEL + "\nإجمالي RAM تقريباً: " + availableRamMb + "MB");
        tvRuntimeStatus.setText(RuntimeStatus.describe(this));
        refreshComponentLabels();
        appendLog("تم تشغيل LiteJava Launcher.");
        if (android.os.Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {
                    android.Manifest.permission.WRITE_EXTERNAL_STORAGE,
                    android.Manifest.permission.READ_EXTERNAL_STORAGE }, 1);
        }

        weak.setOnClickListener(v -> {
            currentConfig = WeakDeviceConfig.createDefaultWeakPreset("UltraLite", availableRamMb);
            saveConfig(); renderConfig(); appendLog("تم تطبيق وحفظ إعداد UltraLite.");
        });
        balanced.setOnClickListener(v -> {
            currentConfig = WeakDeviceConfig.createBalancedPreset(availableRamMb);
            saveConfig(); renderConfig(); appendLog("تم تطبيق وحفظ الإعداد المتوازن.");
        });
        btnInstall.setOnClickListener(v -> installSelected());
        refresh.setOnClickListener(v -> loadAllVersions());

        findViewById(R.id.btnPickJava).setOnClickListener(v -> openComponentPicker(PICK_JAVA));
        findViewById(R.id.btnPickLwjgl).setOnClickListener(v -> openComponentPicker(PICK_LWJGL));
        findViewById(R.id.btnPickRenderer).setOnClickListener(v -> openComponentPicker(PICK_RENDERER));

        loadAllVersions();
        play.setOnClickListener(v -> {
            appendLog("فحص محرك التشغيل: اختيار الملفات لا يعني أنها مثبتة أو متوافقة.");
        new Thread(() -> {
            StringBuilder report = new StringBuilder();
            RuntimeProbe.probe(getApplicationContext(), 17, probeLine -> report.append(probeLine).append("\n"));
            RuntimeProbe.probe(getApplicationContext(), 21, probeLine -> report.append(probeLine).append("\n"));
            report.append("\n").append(JvmBridge.startFromRuntime(getApplicationContext(), 17));
            runOnUiThread(() -> new android.app.AlertDialog.Builder(this)
                    .setTitle("نتيجة فحص Java")
                    .setMessage(report.toString())
                    .setPositiveButton("حسناً", null)
                    .show());
        }).start();
            new android.app.AlertDialog.Builder(this)
                    .setTitle("محرك التشغيل غير جاهز")
                    .setMessage(RuntimeStatus.describe(this)
                            + "\n\nتم حفظ مراجع الملفات المختارة فقط. يلزم استخراج Runtime والتحقق من المكتبات وربط Renderer بمحرك Android قبل التشغيل.")
                    .setPositiveButton("حسناً", null).show();
        });
    }

    private void saveOfflinePlayerName() {
        if (offlinePlayerName == null || componentPrefs == null) return;
        String name = offlinePlayerName.getText().toString().trim();
        if (name.length() > 16) name = name.substring(0, 16);
        componentPrefs.edit().putString("offline_player_name", name).apply();
    }

    private void openComponentPicker(int requestCode) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(intent, requestCode);
        } catch (Exception e) {
            Toast.makeText(this, "تعذر فتح مدير الملفات", Toast.LENGTH_LONG).show();
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == PICK_LOG_EXPORT) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                exportLogToUri(data.getData());
            }
            return;
        }
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        try {
            getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException ignored) { }

        String key;
        String label;
        if (requestCode == PICK_JAVA) { key = "java_uri"; label = "Java Runtime"; }
        else if (requestCode == PICK_LWJGL) { key = "lwjgl_uri"; label = "LWJGL"; }
        else if (requestCode == PICK_RENDERER) { key = "renderer_uri"; label = "Renderer"; }
        else return;

        String displayName = queryDisplayName(uri);
        componentPrefs.edit().putString(key, uri.toString()).putString(key + "_name", displayName).apply();
        refreshComponentLabels();
        appendLog("تم اختيار ملف " + label + ": " + displayName);
        Toast.makeText(this, "تم حفظ اختيار " + label, Toast.LENGTH_SHORT).show();
    }

    private String queryDisplayName(Uri uri) {
        Cursor cursor = null;
        try {
            cursor = getContentResolver().query(uri, null, null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (index >= 0) return cursor.getString(index);
            }
        } catch (Exception ignored) {
        } finally {
            if (cursor != null) cursor.close();
        }
        return uri.getLastPathSegment() == null ? "ملف مختار" : uri.getLastPathSegment();
    }

    private void refreshComponentLabels() {
        tvJavaFile.setText("Java Runtime: " + componentPrefs.getString("java_uri_name", "لم يتم اختيار ملف"));
        tvLwjglFile.setText("LWJGL: " + componentPrefs.getString("lwjgl_uri_name", "لم يتم اختيار ملف"));
        tvRendererFile.setText("Renderer: " + componentPrefs.getString("renderer_uri_name", "لم يتم اختيار ملف"));
    }

    private void loadAllVersions() {
        btnInstall.setEnabled(false);
        appendLog("جارٍ تحديث فهرس جميع إصدارات Minecraft...");
        executor.execute(() -> {
            try {
                MinecraftInstaller installer = new MinecraftInstaller(getApplicationContext(),
                        message -> runOnUiThread(() -> appendLog(message)));
                List<MinecraftInstaller.VersionInfo> found = installer.listAllVersions();
                runOnUiThread(() -> {
                    availableVersions.clear();
                    availableVersions.addAll(found);
                    List<String> labels = new ArrayList<>();
                    for (MinecraftInstaller.VersionInfo v : found) labels.add(v.id + "  ·  " + v.type);
                    ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                            android.R.layout.simple_dropdown_item_1line, labels);
                    versionPicker.setAdapter(adapter);
                    String latestRelease = null;
                    for (MinecraftInstaller.VersionInfo v : found) {
                        if ("release".equals(v.type)) { latestRelease = v.id; break; }
                    }
                    if (latestRelease != null) versionPicker.setText(latestRelease, false);
                    else if (!found.isEmpty()) versionPicker.setText(found.get(0).id, false);
                    appendLog("قائمة الإصدارات جاهزة: " + found.size() + " إصداراً ولقطة.");
                    btnInstall.setEnabled(!found.isEmpty());
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    appendLog("تعذر جلب قائمة الإصدارات: " + e.getMessage());
                    btnInstall.setEnabled(false);
                });
            }
        });
    }

    private void installJavaAutomatically() {
        final int javaVersion = javaVersionPicker.getSelectedItemPosition() == 0 ? 17 : 21;
        btnAutoInstallJava.setEnabled(false);
        autoRuntimeProgress.setIndeterminate(true);
        autoRuntimeProgress.setProgress(0);
        tvAutoRuntimeStatus.setText("بدء تجهيز Java " + javaVersion + "...");
        executor.execute(() -> {
            try {
                AutoRuntimeInstaller installer = new AutoRuntimeInstaller(getApplicationContext(), new AutoRuntimeInstaller.Listener() {
                    @Override public void onStatus(String message) {
                        runOnUiThread(() -> { tvAutoRuntimeStatus.setText(message); appendLog(message); });
                    }
                    @Override public void onProgress(int percent) {
                        runOnUiThread(() -> {
                            if (percent < 0) autoRuntimeProgress.setIndeterminate(true);
                            else { autoRuntimeProgress.setIndeterminate(false); autoRuntimeProgress.setProgress(percent); }
                        });
                    }
                });
                java.io.File installed = installer.installArm64(javaVersion);
                runOnUiThread(() -> {
                    autoRuntimeProgress.setIndeterminate(false);
                    autoRuntimeProgress.setProgress(100);
                    tvAutoRuntimeStatus.setText("تم تنزيل وفك ضغط Java " + javaVersion + " في: " + installed.getAbsolutePath()
                            + "\nملاحظة: لم يتم ربطه بعد بمحرك تشغيل Minecraft.");
                    appendLog("تم تجهيز ملفات Java " + javaVersion + " ARM64 والتحقق من SHA-256.");
                    btnAutoInstallJava.setEnabled(true);
                    Toast.makeText(this, "اكتمل تجهيز ملفات Java", Toast.LENGTH_LONG).show();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    autoRuntimeProgress.setIndeterminate(false);
                    tvAutoRuntimeStatus.setText("فشل تجهيز Java: " + e.getMessage());
                    appendLog("فشل تنزيل Runtime: " + e.getMessage());
                    btnAutoInstallJava.setEnabled(true);
                    Toast.makeText(this, "فشل تجهيز Java، راجع السجل", Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void installSelected() {
        String selected = versionPicker.getText().toString().trim();
        int separator = selected.indexOf("  ·  ");
        if (separator >= 0) selected = selected.substring(0, separator).trim();
        MinecraftInstaller.VersionInfo choice = null;
        for (MinecraftInstaller.VersionInfo v : availableVersions) if (v.id.equals(selected)) { choice = v; break; }
        if (choice == null) {
            Toast.makeText(this, "اختر إصداراً من القائمة أولاً", Toast.LENGTH_LONG).show();
            return;
        }

        final MinecraftInstaller.VersionInfo selectedVersion = choice;
        btnInstall.setEnabled(false);
        btnInstall.setText("جارٍ تنزيل " + selectedVersion.id + "...");
        downloadProgress.setProgress(0);
        tvDownloadProgress.setText("بدء تنزيل " + selectedVersion.id + " — 0%");
        executor.execute(() -> {
            try {
                MinecraftInstaller.Listener listener = new MinecraftInstaller.Listener() {
                    @Override public void onProgress(String message) {
                        runOnUiThread(() -> {
                            appendLog(message);
                            tvDownloadProgress.setText(message);
                        });
                    }
                    @Override public void onFileProgress(String fileName, int percent) {
                        runOnUiThread(() -> {
                            if (percent >= 0) {
                                downloadProgress.setIndeterminate(false);
                                downloadProgress.setProgress(percent);
                                tvDownloadProgress.setText("تنزيل " + fileName + " — " + percent + "%");
                            } else {
                                downloadProgress.setIndeterminate(true);
                                tvDownloadProgress.setText("تنزيل " + fileName + " — جارٍ حساب التقدم");
                            }
                        });
                    }
                };
                MinecraftInstaller installer = new MinecraftInstaller(getApplicationContext(), listener);
                String version = installer.installVersion(selectedVersion);
                runOnUiThread(() -> {
                    downloadProgress.setIndeterminate(false);
                    downloadProgress.setProgress(100);
                    tvDownloadProgress.setText("اكتمل تنزيل الملفات الأساسية لـ " + version + " — 100%");
                    appendLog("اكتمل تنزيل الملفات العامة للإصدار " + version + ".");
                    Toast.makeText(this, "اكتمل تنزيل " + version, Toast.LENGTH_LONG).show();
                    btnInstall.setEnabled(true);
                    btnInstall.setText("تنزيل الإصدار المحدد");
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    downloadProgress.setIndeterminate(false);
                    tvDownloadProgress.setText("توقف التنزيل: " + e.getMessage());
                    appendLog("فشل التنزيل: " + e.getMessage());
                    Toast.makeText(this, "فشل التنزيل، راجع السجل", Toast.LENGTH_LONG).show();
                    btnInstall.setEnabled(true);
                    btnInstall.setText("إعادة محاولة تنزيل الإصدار");
                });
            }
        });
    }

    private int getAvailableRamMb() {
        ActivityManager m = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo i = new ActivityManager.MemoryInfo();
        m.getMemoryInfo(i);
        return (int) Math.max(512, i.totalMem / (1024 * 1024));
    }
    private WeakDeviceConfig loadConfig() {
        Properties p = new Properties();
        try (FileInputStream in = new FileInputStream(pathManager.getWeakProfileConfigFile())) {
            p.load(in); appendLog("تم تحميل الإعدادات المحفوظة.");
        } catch (IOException ignored) { appendLog("استخدام الإعداد الافتراضي."); }
        return p.isEmpty() ? WeakDeviceConfig.createDefaultWeakPreset("Weak3GB", availableRamMb)
                : WeakDeviceConfig.fromProperties(p, availableRamMb);
    }
    private void saveConfig() {
        try (FileOutputStream out = new FileOutputStream(pathManager.getWeakProfileConfigFile())) {
            currentConfig.toProperties().store(out, "LiteJava Launcher settings");
        } catch (IOException e) { appendLog("فشل حفظ الإعدادات: " + e.getMessage()); }
    }
    private void renderConfig() { tvConfigSummary.setText(currentConfig.getSummary()); }
    private void chooseLogExportLocation() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TITLE, "launcher.log");
        startActivityForResult(intent, PICK_LOG_EXPORT);
    }

    private void exportLogToUri(Uri uri) {
        try (java.io.OutputStream out = getContentResolver().openOutputStream(uri)) {
            if (out == null) throw new IOException("تعذر فتح ملف الحفظ");
            java.io.File logFile = pathManager.getLogFile();
            if (logFile.isFile()) {
                try (FileInputStream in = new FileInputStream(logFile)) {
                    byte[] buffer = new byte[8192];
                    int count;
                    while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
                }
            } else {
                out.write(tvLogs.getText().toString().getBytes("UTF-8"));
            }
            Toast.makeText(this, "تم تصدير سجل النشاط بنجاح", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, "فشل تصدير السجل: " + e.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    private void appendLog(String message) {
        String line = "[" + new Date() + "] " + message;
        tvLogs.append("\n" + line);
        if (pathManager != null && pathManager.getLogsDir().exists()) {
            try (FileWriter w = new FileWriter(pathManager.getLogFile(), true)) { w.write(line + "\n"); }
            catch (IOException ignored) { }
        }
    }
    @Override protected void onDestroy() { saveOfflinePlayerName(); super.onDestroy(); executor.shutdown(); }
}
