package com.litejava.launcher;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.AdapterView;
import android.widget.AutoCompleteTextView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import com.litejava.launcher.core.PathManager;
import com.litejava.launcher.minecraft.AutoRuntimeInstaller;
import com.litejava.launcher.minecraft.MinecraftInstaller;
import com.litejava.launcher.minecraft.RuntimeProbe;
import com.litejava.launcher.minecraft.RuntimeStatus;
import com.litejava.launcher.performance.WeakDeviceConfig;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Single scrolling page: Java, Minecraft version, performance, account and logs. */
public class MainActivity extends Activity {
    private static final int REQ_EXPORT_LOG = 104;
    private static final int JAVA_VERSION = 17;
    private static final String PREFS = "launcher_prefs";
    private static final String PREF_RAM = "ram_mb";
    private static final String PREF_ACCOUNT = "account_mode";
    private static final String PREF_PLAYER = "offline_player_name";
    private static final int RAM_STEP_MB = 64;
    private static final int RAM_MIN_MB = 256;

    private TextView tvDeviceInfo, tvJavaStatus, tvPlayStatus, tvRamValue, tvConfigSummary, tvLogs;
    private ProgressBar javaProgress, playProgress;
    private AutoCompleteTextView versionPicker;
    private Button btnPlay, btnRefresh, btnUltraLite, btnBalanced, btnDiagnostics, btnExportLogs, btnClearLogs;
    private SeekBar seekRam;
    private Spinner accountModePicker;
    private EditText offlinePlayerName;

    private SharedPreferences prefs;
    private PathManager pathManager;
    private WeakDeviceConfig currentConfig;
    private int totalRamMb;
    private boolean busy;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final List<MinecraftInstaller.VersionInfo> versions = new ArrayList<>();

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        bindViews();

        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        pathManager = new PathManager(getFilesDir());
        pathManager.ensureDirectoriesExist();
        totalRamMb = totalRamMb();

        tvDeviceInfo.setText("Android " + Build.VERSION.RELEASE + " • " + Build.MANUFACTURER + " "
                + Build.MODEL + "\nRAM الإجمالي: " + totalRamMb + " MB");
        setupRam();
        setupPresets();
        setupAccount();
        setupActions();

        appendLog("INFO", "تم تشغيل LiteJava Launcher.");
        tvJavaStatus.setText(RuntimeStatus.describe(this));
        loadVersions();
        installJava();
    }

    private void bindViews() {
        tvDeviceInfo = findViewById(R.id.tvDeviceInfo);
        tvJavaStatus = findViewById(R.id.tvJavaStatus);
        javaProgress = findViewById(R.id.javaProgress);
        versionPicker = findViewById(R.id.versionPicker);
        btnRefresh = findViewById(R.id.btnRefreshVersions);
        btnPlay = findViewById(R.id.btnPlay);
        playProgress = findViewById(R.id.playProgress);
        tvPlayStatus = findViewById(R.id.tvPlayStatus);
        seekRam = findViewById(R.id.seekRam);
        tvRamValue = findViewById(R.id.tvRamValue);
        btnUltraLite = findViewById(R.id.btnWeakPreset);
        btnBalanced = findViewById(R.id.btnBalancedPreset);
        tvConfigSummary = findViewById(R.id.tvConfigSummary);
        accountModePicker = findViewById(R.id.accountModePicker);
        offlinePlayerName = findViewById(R.id.offlinePlayerName);
        tvLogs = findViewById(R.id.tvLogs);
        btnDiagnostics = findViewById(R.id.btnDiagnostics);
        btnExportLogs = findViewById(R.id.btnExportLogs);
        btnClearLogs = findViewById(R.id.btnClearLogs);
    }

    // ---------- Performance ----------

    private int ramMaxMb() {
        int cap = Math.min((int) (totalRamMb * 0.6), 4096);
        return Math.max(RAM_MIN_MB, cap);
    }

    private void setupRam() {
        int max = ramMaxMb();
        seekRam.setMax((max - RAM_MIN_MB) / RAM_STEP_MB);
        int saved = prefs.getInt(PREF_RAM, Math.min(256, max));
        seekRam.setProgress(Math.max(0, Math.min(seekRam.getMax(), (saved - RAM_MIN_MB) / RAM_STEP_MB)));
        showRam(RAM_MIN_MB + seekRam.getProgress() * RAM_STEP_MB);
        seekRam.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                showRam(RAM_MIN_MB + p * RAM_STEP_MB);
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) {
                int mb = RAM_MIN_MB + s.getProgress() * RAM_STEP_MB;
                prefs.edit().putInt(PREF_RAM, mb).apply();
                appendLog("INFO", "تم حفظ حد الذاكرة: " + mb + " MB.");
            }
        });
    }

    private void showRam(int mb) {
        tvRamValue.setText("حد الذاكرة للعبة: " + mb + " MB");
    }

    private void setupPresets() {
        currentConfig = loadConfig();
        renderConfig();
        btnUltraLite.setOnClickListener(v -> {
            currentConfig = WeakDeviceConfig.createDefaultWeakPreset("UltraLite", totalRamMb);
            saveConfig();
            renderConfig();
            appendLog("INFO", "تم تطبيق وضع UltraLite.");
        });
        btnBalanced.setOnClickListener(v -> {
            currentConfig = WeakDeviceConfig.createBalancedPreset(totalRamMb);
            saveConfig();
            renderConfig();
            appendLog("INFO", "تم تطبيق الوضع المتوازن.");
        });
    }

    private void renderConfig() {
        tvConfigSummary.setText(currentConfig.getSummary());
    }

    private WeakDeviceConfig loadConfig() {
        Properties p = new Properties();
        try (FileInputStream in = new FileInputStream(pathManager.getWeakProfileConfigFile())) {
            p.load(in);
        } catch (IOException ignored) {
            appendLog("INFO", "لا توجد إعدادات محفوظة، استخدام الافتراضي.");
        }
        return p.isEmpty() ? WeakDeviceConfig.createBalancedPreset(totalRamMb)
                : WeakDeviceConfig.fromProperties(p, totalRamMb);
    }

    private void saveConfig() {
        try (FileOutputStream out = new FileOutputStream(pathManager.getWeakProfileConfigFile())) {
            currentConfig.toProperties().store(out, "LiteJava Launcher settings");
        } catch (IOException e) {
            appendLog("ERROR", "فشل حفظ الإعدادات: " + e.getMessage());
        }
    }

    // ---------- Account ----------

    private void setupAccount() {
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item,
                new String[] {"لاعب محلي (Offline)", "تسجيل Microsoft"});
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        accountModePicker.setAdapter(adapter);
        accountModePicker.setSelection(prefs.getInt(PREF_ACCOUNT, 0));
        offlinePlayerName.setText(prefs.getString(PREF_PLAYER, ""));
        offlinePlayerName.setEnabled(accountModePicker.getSelectedItemPosition() == 0);
        accountModePicker.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                prefs.edit().putInt(PREF_ACCOUNT, pos).apply();
                offlinePlayerName.setEnabled(pos == 0);
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
        offlinePlayerName.setOnFocusChangeListener((v, hasFocus) -> {
            if (!hasFocus) saveOfflinePlayerName();
        });
    }

    private void saveOfflinePlayerName() {
        String name = offlinePlayerName.getText().toString().trim();
        if (name.length() > 16) name = name.substring(0, 16);
        prefs.edit().putString(PREF_PLAYER, name).apply();
    }

    // ---------- Actions ----------

    private void setupActions() {
        btnRefresh.setOnClickListener(v -> loadVersions());
        btnPlay.setOnClickListener(v -> playSelected());
        btnDiagnostics.setOnClickListener(v -> runDiagnostics());
        btnExportLogs.setOnClickListener(v -> chooseLogExport());
        btnClearLogs.setOnClickListener(v -> clearLogs());
    }

    private void setBusy(boolean value) {
        busy = value;
        btnPlay.setEnabled(!value);
        btnRefresh.setEnabled(!value);
    }

    // ---------- Java runtime ----------

    private File javaMarker(int javaVersion) {
        return new File(getFilesDir(), "LiteJavaLauncherData/runtimes/java" + javaVersion
                + "-arm64/.litejava-installed");
    }

    private boolean javaInstalled(int javaVersion) {
        return javaMarker(javaVersion).isFile();
    }

    /** Java lock per version: Minecraft 1.20.5+ and snapshots need Java 21; older versions use Java 17. */
    static int javaVersionFor(String versionId) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^1\\.(\\d+)(?:\\.(\\d+))?").matcher(versionId);
        if (m.find()) {
            int minor = Integer.parseInt(m.group(1));
            int patch = m.group(2) == null ? 0 : Integer.parseInt(m.group(2));
            return (minor > 20 || (minor == 20 && patch >= 5)) ? 21 : 17;
        }
        return 21;   // snapshots such as 24w14a
    }

    /** Downloads and verifies Java automatically (no user action needed). */
    private void installJava() {
        if (busy || javaInstalled(JAVA_VERSION)) return;
        setBusy(true);
        javaProgress.setIndeterminate(true);
        tvJavaStatus.setText("جارٍ تنزيل Java " + JAVA_VERSION + " ARM64...");
        executor.execute(() -> {
            try {
                installJavaBlocking(JAVA_VERSION);
                runOnUiThread(() -> {
                    javaProgress.setIndeterminate(false);
                    javaProgress.setProgress(100);
                    tvJavaStatus.setText("Java " + JAVA_VERSION + " جاهز.");
                    appendLog("INFO", "تم تجهيز Java " + JAVA_VERSION + " والتحقق من SHA-256.");
                    setBusy(false);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    javaProgress.setIndeterminate(false);
                    tvJavaStatus.setText("فشل تجهيز Java: " + e.getMessage());
                    appendLog("ERROR", "فشل تنزيل Java: " + e.getMessage());
                    setBusy(false);
                });
            }
        });
    }

    private void installJavaBlocking(int javaVersion) throws Exception {
        AutoRuntimeInstaller installer = new AutoRuntimeInstaller(getApplicationContext(),
                new AutoRuntimeInstaller.Listener() {
                    @Override public void onStatus(String message) {
                        runOnUiThread(() -> { tvJavaStatus.setText(message); appendLog("INFO", message); });
                    }
                    @Override public void onProgress(int percent) {
                        runOnUiThread(() -> {
                            if (percent < 0) javaProgress.setIndeterminate(true);
                            else { javaProgress.setIndeterminate(false); javaProgress.setProgress(percent); }
                        });
                    }
                });
        installer.installArm64(javaVersion);
    }

    private void runDiagnostics() {
        appendLog("INFO", "بدء فحص Java...");
        executor.execute(() -> {
            StringBuilder report = new StringBuilder();
            RuntimeProbe.probe(getApplicationContext(), JAVA_VERSION,
                    line -> report.append(line).append("\n"));
            runOnUiThread(() -> new AlertDialog.Builder(this)
                    .setTitle("نتيجة فحص Java")
                    .setMessage(report.length() == 0 ? "لا توجد نتائج." : report.toString())
                    .setPositiveButton("حسناً", null)
                    .show());
        });
    }

    // ---------- Minecraft versions and play ----------

    private void loadVersions() {
        btnRefresh.setEnabled(false);
        appendLog("INFO", "جارٍ تحديث قائمة إصدارات Minecraft...");
        executor.execute(() -> {
            try {
                MinecraftInstaller installer = new MinecraftInstaller(getApplicationContext(),
                        new MinecraftInstaller.Listener() {
                            @Override public void onProgress(String message) { runOnUiThread(() -> appendLog("INFO", message)); }
                            @Override public void onFileProgress(String fileName, int percent) { }
                        });
                List<MinecraftInstaller.VersionInfo> found = installer.listAllVersions();
                runOnUiThread(() -> {
                    versions.clear();
                    versions.addAll(found);
                    List<String> labels = new ArrayList<>();
                    String latest = null;
                    for (MinecraftInstaller.VersionInfo v : found) {
                        labels.add(v.toString());
                        if (latest == null && "release".equals(v.type)) latest = v.toString();
                    }
                    versionPicker.setAdapter(new ArrayAdapter<>(this,
                            android.R.layout.simple_dropdown_item_1line, labels));
                    if (latest != null) versionPicker.setText(latest, false);
                    btnRefresh.setEnabled(true);
                    appendLog("INFO", "الإصدارات جاهزة: " + found.size() + ".");
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    btnRefresh.setEnabled(true);
                    appendLog("ERROR", "تعذر جلب الإصدارات: " + e.getMessage());
                });
            }
        });
    }

    private MinecraftInstaller.VersionInfo selectedVersion() {
        String text = versionPicker.getText().toString().trim();
        for (MinecraftInstaller.VersionInfo v : versions) {
            if (v.toString().equals(text) || v.id.equals(text)) return v;
        }
        return null;
    }

    /** Main action: make sure Java and the selected version are ready, then open the game. */
    private void playSelected() {
        if (busy) return;
        final MinecraftInstaller.VersionInfo choice = selectedVersion();
        if (choice == null) {
            Toast.makeText(this, "اختر إصداراً من القائمة أولاً", Toast.LENGTH_LONG).show();
            return;
        }
        setBusy(true);
        playProgress.setVisibility(View.VISIBLE);
        playProgress.setIndeterminate(true);
        tvPlayStatus.setText("جارٍ التجهيز للإصدار " + choice.id + "...");
        executor.execute(() -> {
            try {
                final int javaVersion = javaVersionFor(choice.id);
                if (!javaInstalled(javaVersion)) {
                    runOnUiThread(() -> tvPlayStatus.setText("تنزيل Java " + javaVersion + " أولاً..."));
                    installJavaBlocking(javaVersion);
                }
                MinecraftInstaller installer = new MinecraftInstaller(getApplicationContext(),
                        new MinecraftInstaller.Listener() {
                            @Override public void onProgress(String message) {
                                runOnUiThread(() -> { tvPlayStatus.setText(message); appendLog("INFO", message); });
                            }
                            @Override public void onFileProgress(String fileName, int percent) {
                                runOnUiThread(() -> {
                                    playProgress.setIndeterminate(percent < 0);
                                    if (percent >= 0) playProgress.setProgress(percent);
                                    tvPlayStatus.setText("تنزيل " + fileName + (percent >= 0 ? " — " + percent + "%" : ""));
                                });
                            }
                        });
                String version = installer.installVersion(choice);
                runOnUiThread(() -> {
                    playProgress.setIndeterminate(false);
                    playProgress.setProgress(100);
                    tvPlayStatus.setText("جاهز للتشغيل: " + version);
                    appendLog("INFO", "الإصدار " + version + " جاهز، يتم فتح اللعبة.");
                    setBusy(false);
                    Intent game = new Intent(this, GameActivity.class);
                    game.putExtra("version_id", version);
                    game.putExtra("java_version", javaVersion);
                    game.putExtra("ram_mb", prefs.getInt(PREF_RAM, 256));
                    startActivity(game);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    playProgress.setIndeterminate(false);
                    playProgress.setVisibility(View.GONE);
                    tvPlayStatus.setText("توقف التجهيز: " + e.getMessage());
                    appendLog("ERROR", "فشل تجهيز اللعب: " + e.getMessage());
                    setBusy(false);
                });
            }
        });
    }

    // ---------- Logs ----------

    private void appendLog(String level, String message) {
        String stamp = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        String line = stamp + " [" + level + "] " + message;
        tvLogs.append("\n" + line);
        try (FileWriter w = new FileWriter(pathManager.getLogFile(), true)) {
            w.write(line + "\n");
        } catch (IOException ignored) { }
    }

    private void clearLogs() {
        tvLogs.setText("");
        try (FileWriter w = new FileWriter(pathManager.getLogFile(), false)) {
            w.write("");
        } catch (IOException ignored) { }
        appendLog("INFO", "تم مسح السجل.");
    }

    private void chooseLogExport() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TITLE, "launcher.log");
        startActivityForResult(intent, REQ_EXPORT_LOG);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_EXPORT_LOG && resultCode == RESULT_OK && data != null && data.getData() != null) {
            exportLogTo(data.getData());
        }
    }

    private void exportLogTo(Uri uri) {
        try (OutputStream out = getContentResolver().openOutputStream(uri)) {
            if (out == null) throw new IOException("تعذر فتح ملف الحفظ");
            File log = pathManager.getLogFile();
            if (log.isFile()) {
                try (FileInputStream in = new FileInputStream(log)) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
                }
            } else {
                out.write(tvLogs.getText().toString().getBytes("UTF-8"));
            }
            Toast.makeText(this, "تم تصدير السجل", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, "فشل التصدير: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    // ---------- Helpers ----------

    private int totalRamMb() {
        ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(info);
        return (int) Math.max(512, info.totalMem / (1024 * 1024));
    }

    @Override protected void onPause() {
        super.onPause();
        saveOfflinePlayerName();
    }

    @Override protected void onDestroy() {
        saveOfflinePlayerName();
        super.onDestroy();
        executor.shutdown();
    }
}
