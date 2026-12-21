package com.litejava.launcher;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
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
import android.widget.CheckBox;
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
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.BufferedReader;
import java.io.InputStreamReader;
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
    private static final int REQ_STORAGE_PERMISSION = 705;
    private static final String PREFS = "launcher_prefs";
    private static final String PREF_JAVA_SELECTION = "java_runtime_selection";
    private static final String PREF_MINECRAFT_VERSION = "minecraft_version_selection";
    private static final String PREF_RAM = "ram_mb";
    private static final String PREF_RENDER_SCALE = "render_scale_percent";
    private static final String PREF_FPS_LIMIT = "fps_limit";
    private static final String PREF_FPS_VSYNC = "fps_vsync";
    private static final String PREF_ACCOUNT = "account_mode";
    private static final String PREF_PLAYER = "offline_player_name";
    private static final int RAM_STEP_MB = 64;
    private static final int RAM_MIN_MB = 512;

    private TextView tvDeviceInfo, tvJavaStatus, tvPlayStatus, tvRamValue, tvConfigSummary, tvLogs;
    private ProgressBar javaProgress, playProgress;
    private AutoCompleteTextView versionPicker;
    private Button btnPlay, btnRefresh, btnDiagnostics, btnExportLogs, btnClearLogs, btnShareCrashReport;
    private Button btnInstallJava, btnCheckJava;
    private Spinner javaVersionPicker;
    private TextView tvJavaVersions;
    private Spinner resolutionPicker;
    private TextView tvResolutionInfo;
    private TextView tvFpsValue;
    private SeekBar seekFps;
    private CheckBox checkVsync;
    private SeekBar seekRam;
    private Spinner accountModePicker;
    private EditText offlinePlayerName;

    private SharedPreferences prefs;
    private PathManager pathManager;
    private WeakDeviceConfig currentConfig;
    private int totalRamMb;
    private boolean busy;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final ExecutorService versionExecutor = Executors.newSingleThreadExecutor();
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
        setupResolution();
        setupFpsLimit();
        setupPresets();
        setupAccount();
        setupActions();
        setupJavaManager();

        // Restore the last selected version immediately; the online manifest may still be loading.
        String savedVersion = prefs.getString(PREF_MINECRAFT_VERSION, "");
        if (!savedVersion.isEmpty()) versionPicker.setText(savedVersion, false);

        appendLog("INFO", "تم تشغيل LiteJava Launcher.");
        loadVersions();
    }

    private boolean hasStoragePermissions() {
        if (Build.VERSION.SDK_INT < 23) return true;
        return checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE)
                    == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    == PackageManager.PERMISSION_GRANTED;
    }

    private boolean ensureStoragePermissions() {
        if (hasStoragePermissions()) return true;
        requestPermissions(new String[] {
                Manifest.permission.READ_EXTERNAL_STORAGE,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
        }, REQ_STORAGE_PERMISSION);
        return false;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_STORAGE_PERMISSION) {
            if (hasStoragePermissions()) {
                appendLog("INFO", "تم منح صلاحية قراءة وكتابة الملفات.");
                loadVersions();
            } else {
                Toast.makeText(this,
                        "يحتاج المشغّل صلاحية الملفات لتنزيل وتشغيل إصدارات Minecraft.",
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    private void bindViews() {
        tvDeviceInfo = findViewById(R.id.tvDeviceInfo);
        tvJavaStatus = findViewById(R.id.tvJavaStatus);
        javaProgress = findViewById(R.id.javaProgress);
        javaVersionPicker = findViewById(R.id.javaVersionPicker);
        tvJavaVersions = findViewById(R.id.tvJavaVersions);
        btnInstallJava = findViewById(R.id.btnInstallJava);
        btnCheckJava = findViewById(R.id.btnCheckJava);
        versionPicker = findViewById(R.id.versionPicker);
        btnRefresh = findViewById(R.id.btnRefreshVersions);
        btnPlay = findViewById(R.id.btnPlay);
        playProgress = findViewById(R.id.playProgress);
        tvPlayStatus = findViewById(R.id.tvPlayStatus);
        seekRam = findViewById(R.id.seekRam);
        tvRamValue = findViewById(R.id.tvRamValue);
        tvConfigSummary = findViewById(R.id.tvConfigSummary);
        resolutionPicker = findViewById(R.id.resolutionPicker);
        tvResolutionInfo = findViewById(R.id.tvResolutionInfo);
        tvFpsValue = findViewById(R.id.tvFpsValue);
        seekFps = findViewById(R.id.seekFps);
        checkVsync = findViewById(R.id.checkVsync);
        accountModePicker = findViewById(R.id.accountModePicker);
        offlinePlayerName = findViewById(R.id.offlinePlayerName);
        tvLogs = findViewById(R.id.tvLogs);
        btnDiagnostics = findViewById(R.id.btnDiagnostics);
        btnExportLogs = findViewById(R.id.btnExportLogs);
        btnClearLogs = findViewById(R.id.btnClearLogs);
        btnShareCrashReport = findViewById(R.id.btnShareCrashReport);
    }

    // ---------- Performance ----------

    /**
     * Allocate at most 40% of physical RAM to the Java heap, in 64 MB steps.
     * The remaining memory is reserved for Android, the launcher, EGL and GL4ES.
     * For 2705 MB RAM this gives a user-selectable maximum of 1024 MB.
     */
    private int ramMaxMb() {
        long proportionalCap = ((long) totalRamMb * 40L / 100L);
        int steppedCap = (int) (proportionalCap / RAM_STEP_MB) * RAM_STEP_MB;
        return Math.max(RAM_MIN_MB, Math.min(2048, steppedCap));
    }

    private int recommendedRamMb() {
        int maximum = ramMaxMb();
        int recommended = (int) (maximum * 75L / 100L / RAM_STEP_MB) * RAM_STEP_MB;
        return Math.max(RAM_MIN_MB, Math.min(maximum, recommended));
    }

    private void setupRam() {
        int max = ramMaxMb();
        seekRam.setMax((max - RAM_MIN_MB) / RAM_STEP_MB);
        int saved = prefs.getInt(PREF_RAM, 0);
        if (saved < 512) {
            saved = Math.min(recommendedRamMb(), max);
        }
        saved = Math.max(RAM_MIN_MB, Math.min(max, saved));
        prefs.edit().putInt(PREF_RAM, saved).apply();
        seekRam.setProgress(Math.max(0, Math.min(seekRam.getMax(),
                (saved - RAM_MIN_MB) / RAM_STEP_MB)));
        showRam(RAM_MIN_MB + seekRam.getProgress() * RAM_STEP_MB);
        seekRam.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                int mb = RAM_MIN_MB + p * RAM_STEP_MB;
                showRam(mb);
                if (fromUser) prefs.edit().putInt(PREF_RAM, mb).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) {
                int mb = RAM_MIN_MB + s.getProgress() * RAM_STEP_MB;
                prefs.edit().putInt(PREF_RAM, mb).apply();
                appendLog("INFO", "تم حفظ حد الذاكرة: " + mb + " MB.");
            }
        });
    }

    private static final int[] RENDER_SCALES = {40, 50, 60, 75, 90, 100};
    private static final String[] RENDER_SCALE_LABELS = {
            "40% — 342×192 (أعلى أداء)",
            "50% — 426×240",
            "60% — 512×288",
            "75% — 640×360",
            "90% — 768×432",
            "100% — 854×480 (أوضح صورة)"
    };

    private void setupResolution() {
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, RENDER_SCALE_LABELS);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        resolutionPicker.setAdapter(adapter);
        int saved = prefs.getInt(PREF_RENDER_SCALE, 60);
        int selected = 2;
        for (int i = 0; i < RENDER_SCALES.length; i++) {
            if (RENDER_SCALES[i] == saved) { selected = i; break; }
        }
        resolutionPicker.setSelection(selected);
        updateResolutionInfo(RENDER_SCALES[selected]);
        resolutionPicker.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view,
                                                 int position, long id) {
                int scale = RENDER_SCALES[Math.max(0,
                        Math.min(RENDER_SCALES.length - 1, position))];
                prefs.edit().putInt(PREF_RENDER_SCALE, scale).apply();
                updateResolutionInfo(scale);
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
    }

    private void updateResolutionInfo(int scale) {
        int width = ((854 * scale / 100 + 1) / 2) * 2;
        int height = ((480 * scale / 100 + 1) / 2) * 2;
        tvResolutionInfo.setText("دقة الرسم الفعلية: " + width + " × " + height
                + " — تمتد الصورة لملء الشاشة، ويطبق التغيير عند تشغيل اللعبة.");
    }

    private static final int[] FPS_LIMITS = {30, 45, 60, 90, 120, 260};

    private void setupFpsLimit() {
        seekFps.setMax(FPS_LIMITS.length - 1);
        int savedFps = prefs.getInt(PREF_FPS_LIMIT, 45);
        int selected = 1;
        for (int i = 0; i < FPS_LIMITS.length; i++) {
            if (FPS_LIMITS[i] == savedFps) {
                selected = i;
                break;
            }
        }
        seekFps.setProgress(selected);
        checkVsync.setChecked(prefs.getBoolean(PREF_FPS_VSYNC, false));
        updateFpsSummary();

        seekFps.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress,
                                                   boolean fromUser) {
                int index = Math.max(0, Math.min(FPS_LIMITS.length - 1, progress));
                int fps = FPS_LIMITS[index];
                updateFpsSummary();
                if (fromUser) prefs.edit().putInt(PREF_FPS_LIMIT, fps).apply();
            }

            @Override public void onStartTrackingTouch(SeekBar seekBar) { }

            @Override public void onStopTrackingTouch(SeekBar seekBar) {
                int fps = FPS_LIMITS[Math.max(0,
                        Math.min(FPS_LIMITS.length - 1, seekBar.getProgress()))];
                prefs.edit().putInt(PREF_FPS_LIMIT, fps).apply();
                appendLog("INFO", "تم حفظ حد الإطارات: "
                        + (fps == 260 ? "Unlimited" : fps + " FPS") + ".");
            }
        });

        checkVsync.setOnCheckedChangeListener((button, checked) -> {
            prefs.edit().putBoolean(PREF_FPS_VSYNC, checked).apply();
            updateFpsSummary();
            appendLog("INFO", checked
                    ? "تم تفعيل VSync؛ معدل العرض سيتبع تحديث الشاشة."
                    : "تم إيقاف VSync؛ سيُستخدم حد FPS المختار.");
        });
    }

    private void updateFpsSummary() {
        int index = Math.max(0, Math.min(FPS_LIMITS.length - 1, seekFps.getProgress()));
        int fps = FPS_LIMITS[index];
        boolean vsync = checkVsync.isChecked();
        if (vsync) {
            tvFpsValue.setText("مزامنة الشاشة مفعّلة — الحد يتبع معدل تحديث الشاشة.");
        } else if (fps == 260) {
            tvFpsValue.setText("حد الإطارات: مفتوح (Unlimited)");
        } else {
            tvFpsValue.setText("حد الإطارات: " + fps + " FPS");
        }
        seekFps.setEnabled(!vsync);
    }

    private void showRam(int mb) {
        tvRamValue.setText("ذاكرة Java للعبة: " + mb + " / " + ramMaxMb()
                + " MB — RAM الجهاز: " + totalRamMb + " MB");
    }

    private void setupPresets() {
        currentConfig = loadConfig();
        renderConfig();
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
        btnInstallJava.setOnClickListener(v -> installSelectedJava());
        btnCheckJava.setOnClickListener(v -> runDiagnostics());
        btnExportLogs.setOnClickListener(v -> chooseLogExport());
        btnClearLogs.setOnClickListener(v -> clearLogs());
        btnShareCrashReport.setOnClickListener(v -> confirmShareCrashReport());
    }

    private void setBusy(boolean value) {
        busy = value;
        btnPlay.setEnabled(!value);
        btnRefresh.setEnabled(!value);
        btnInstallJava.setEnabled(!value);
        btnCheckJava.setEnabled(!value);
        javaVersionPicker.setEnabled(!value);
    }

    // ---------- Java runtime ----------

    private File javaMarker(int javaVersion) {
        return new File(getFilesDir(), "LiteJavaLauncherData/runtimes/java" + javaVersion
                + "-arm64/.litejava-installed");
    }

    private boolean javaInstalled(int javaVersion) {
        return javaMarker(javaVersion).isFile();
    }

    // ---------- Java runtime manager ----------

    private static final int[] JAVA_VERSIONS = {8, 17, 21, 25};

    private void setupJavaManager() {
        String[] choices = {
                "تلقائي حسب إصدار Minecraft",
                "Java 8",
                "Java 17",
                "Java 21",
                "Java 25 (تجريبي)"
        };

        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_item, choices);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        javaVersionPicker.setAdapter(adapter);

        String saved = prefs.getString(PREF_JAVA_SELECTION, "auto");
        int position = 0;
        if (!"auto".equals(saved)) {
            try {
                int version = Integer.parseInt(saved);
                for (int i = 0; i < JAVA_VERSIONS.length; i++) {
                    if (JAVA_VERSIONS[i] == version) position = i + 1;
                }
            } catch (NumberFormatException ignored) { }
        }
        javaVersionPicker.setSelection(position);

        javaVersionPicker.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                String value = pos == 0 ? "auto" : String.valueOf(JAVA_VERSIONS[pos - 1]);
                prefs.edit().putString(PREF_JAVA_SELECTION, value).apply();
                refreshJavaOverview();
            }

            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });

        refreshJavaOverview();
    }

    private int selectedJavaVersion(String minecraftVersion, String minecraftType) {
        int position = javaVersionPicker.getSelectedItemPosition();
        if (position > 0 && position <= JAVA_VERSIONS.length) {
            return JAVA_VERSIONS[position - 1];
        }
        return javaVersionFor(minecraftVersion, minecraftType);
    }

    private void refreshJavaOverview() {
        StringBuilder status = new StringBuilder("حالة النسخ المثبتة:\n");
        for (int version : JAVA_VERSIONS) {
            status.append("Java ").append(version).append(": ")
                    .append(javaInstalled(version) ? "مثبتة" : "غير مثبتة")
                    .append("\n");
        }
        tvJavaVersions.setText(status.toString());

        String selected = prefs.getString(PREF_JAVA_SELECTION, "auto");
        tvJavaStatus.setText("وضع الاختيار: " +
                ("auto".equals(selected) ? "تلقائي حسب إصدار Minecraft" : "Java " + selected));
    }

    private void installSelectedJava() {
        if (busy) return;

        MinecraftInstaller.VersionInfo choice = selectedVersion();
        String selection = prefs.getString(PREF_JAVA_SELECTION, "auto");
        int javaVersion = selectedJavaVersion(choice == null ? "1.20.1" : choice.id, choice == null ? null : choice.type);

        if ("auto".equals(selection) && choice == null) {
            Toast.makeText(this,
                    "اختار إصدار Minecraft أولاً لتحديد Java المناسبة تلقائياً.",
                    Toast.LENGTH_LONG).show();
            return;
        }

        if (javaInstalled(javaVersion)) {
            tvJavaStatus.setText("Java " + javaVersion + " مثبتة بالفعل.");
            appendLog("INFO", "Java " + javaVersion + " مثبتة بالفعل.");
            return;
        }

        setBusy(true);
        javaProgress.setVisibility(View.VISIBLE);
        javaProgress.setIndeterminate(true);
        javaProgress.setProgress(0);
        tvJavaStatus.setText("جارٍ تجهيز Java " + javaVersion + " ARM64...");

        executor.execute(() -> {
            try {
                installJavaBlocking(javaVersion);
                runOnUiThread(() -> {
                    javaProgress.setIndeterminate(false);
                    javaProgress.setProgress(100);
                    javaProgress.setVisibility(View.GONE);
                    tvJavaStatus.setText("تم تثبيت Java " + javaVersion + " بنجاح.");
                    appendLog("INFO", "اكتمل تثبيت Java " + javaVersion + ".");
                    refreshJavaOverview();
                    setBusy(false);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    javaProgress.setIndeterminate(false);
                    javaProgress.setVisibility(View.GONE);
                    tvJavaStatus.setText("فشل تثبيت Java " + javaVersion + ": " + e.getMessage());
                    appendLog("ERROR", "فشل تثبيت Java " + javaVersion + ": " + e.getMessage());
                    refreshJavaOverview();
                    setBusy(false);
                });
            }
        });
    }

    /** Java 8 for versions before 1.17, Java 17 through 1.20.4, Java 21 for newer versions. */
    static int javaVersionFor(String versionId, String type) {
        if ("old_beta".equals(type) || "old_alpha".equals(type)) return 8;

        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("^1\\.(\\d+)(?:\\.(\\d+))?").matcher(
                        versionId == null ? "" : versionId);

        if (m.find()) {
            int minor = Integer.parseInt(m.group(1));
            int patch = m.group(2) == null ? 0 : Integer.parseInt(m.group(2));

            if (minor < 17) return 8;
            if (minor < 20 || (minor == 20 && patch < 5)) return 17;
            return 21;
        }

        return 21;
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
        String selected = prefs.getString(PREF_JAVA_SELECTION, "auto");
        MinecraftInstaller.VersionInfo choice = selectedVersion();

        if ("auto".equals(selected) && choice == null) {
            Toast.makeText(this, "اختار إصدار Minecraft أولاً للفحص التلقائي.", Toast.LENGTH_LONG).show();
            return;
        }

        int javaVersion = selectedJavaVersion(choice == null ? null : choice.id, choice == null ? null : choice.type);

        if (busy) {
            Toast.makeText(this, "انتظر انتهاء العملية الحالية أولاً.", Toast.LENGTH_SHORT).show();
            return;
        }

        if (!javaInstalled(javaVersion)) {
            tvJavaStatus.setText("Java " + javaVersion + " غير مثبتة.");
            Toast.makeText(this, "ثبّت Java " + javaVersion + " أولاً ثم أعد الفحص.", Toast.LENGTH_LONG).show();
            appendLog("WARN", "تعذر فحص Java " + javaVersion + ": النسخة غير مثبتة.");
            return;
        }

        setBusy(true);
        appendLog("INFO", "بدء فحص Java " + javaVersion + "...");

        executor.execute(() -> {
            StringBuilder report = new StringBuilder();
            try {
                RuntimeProbe.probe(getApplicationContext(), javaVersion,
                        line -> report.append(line).append("\n"));
            } catch (Exception e) {
                report.append("فشل الفحص: ").append(e.getMessage());
            } finally {
                runOnUiThread(() -> {
                    setBusy(false);
                    new AlertDialog.Builder(this)
                            .setTitle("نتيجة فحص Java " + javaVersion)
                            .setMessage(report.length() == 0 ? "لا توجد نتائج." : report.toString())
                            .setPositiveButton("حسناً", null)
                            .show();
                });
            }
        });
    }

    /** Reads installed version metadata and selects LWJGL2 or LWJGL3 accordingly. */
    private boolean usesLwjgl3Version(String versionId) {
        File metadataFile = new File(
                new File(new File(android.os.Environment.getExternalStorageDirectory(),
                        "LiteJavaLauncher/game"), "versions/" + versionId),
                versionId + ".json");
        try (FileInputStream in = new FileInputStream(metadataFile)) {
            byte[] buffer = new byte[(int) Math.min(metadataFile.length(), 2 * 1024 * 1024)];
            int count = in.read(buffer);
            if (count > 0) {
                JSONObject metadata = new JSONObject(new String(buffer, 0, count, "UTF-8"));
                JSONArray libraries = metadata.optJSONArray("libraries");
                if (libraries != null) {
                    for (int i = 0; i < libraries.length(); i++) {
                        JSONObject library = libraries.optJSONObject(i);
                        if (library != null && library.optString("name", "")
                                .startsWith("org.lwjgl:lwjgl:3.")) return true;
                    }
                }
                return false;
            }
        } catch (Exception error) {
            appendLog("WARN", "تعذر تحديد محرك الرسوم من metadata للإصدار "
                    + versionId + ": " + error.getMessage());
        }
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("^1\\.(\\d+)").matcher(versionId == null ? "" : versionId);
        return matcher.find() && Integer.parseInt(matcher.group(1)) >= 13;
    }

    // ---------- Minecraft versions and play ----------

    private void loadVersions() {
        if (!ensureStoragePermissions()) return;
        btnRefresh.setEnabled(false);
        appendLog("INFO", "جارٍ تحديث قائمة إصدارات Minecraft...");
        versionExecutor.execute(() -> {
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
                    String savedVersion = prefs.getString(PREF_MINECRAFT_VERSION, "");
                    String selectedLabel = null;
                    if (!savedVersion.isEmpty()) {
                        for (MinecraftInstaller.VersionInfo v : found) {
                            if (v.id.equals(savedVersion)) {
                                selectedLabel = v.toString();
                                break;
                            }
                        }
                    }
                    if (selectedLabel == null && !savedVersion.isEmpty()) selectedLabel = savedVersion;
                    if (selectedLabel == null) selectedLabel = latest;
                    if (selectedLabel != null) {
                        versionPicker.setText(selectedLabel, false);
                        MinecraftInstaller.VersionInfo initial = null;
                        for (MinecraftInstaller.VersionInfo v : found) {
                            if (v.toString().equals(selectedLabel)) { initial = v; break; }
                        }
                        if (initial != null) {
                            prefs.edit().putString(PREF_MINECRAFT_VERSION, initial.id).apply();
                        }
                    }
                    versionPicker.setOnItemClickListener((parent, view, position, id) -> {
                        if (position >= 0 && position < versions.size()) {
                            prefs.edit().putString(PREF_MINECRAFT_VERSION,
                                    versions.get(position).id).apply();
                        }
                    });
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

        // The saved version can be launched from local metadata before the remote list loads.
        String candidate = text.isEmpty()
                ? prefs.getString(PREF_MINECRAFT_VERSION, "") : text;
        if (candidate.isEmpty()
                || !candidate.matches("[A-Za-z0-9._-]+")) return null;

        File gameDir = new File(android.os.Environment.getExternalStorageDirectory(),
                "LiteJavaLauncher/game");
        File versionDir = new File(new File(gameDir, "versions"), candidate);
        File metadataFile = new File(versionDir, candidate + ".json");
        File clientJar = new File(versionDir, candidate + ".jar");
        if (!metadataFile.isFile() || !clientJar.isFile()) return null;

        String type = "release";
        try (FileInputStream in = new FileInputStream(metadataFile)) {
            byte[] buffer = new byte[(int) Math.min(metadataFile.length(), 1024 * 1024)];
            int count = in.read(buffer);
            if (count > 0) type = new JSONObject(
                    new String(buffer, 0, count, "UTF-8")).optString("type", "release");
        } catch (Exception ignored) {
            return null;
        }
        return new MinecraftInstaller.VersionInfo(candidate, type, "");
    }

    /** Main action: make sure Java and the selected version are ready, then open the game. */
    private void playSelected() {
        if (!ensureStoragePermissions()) return;
        if (busy) return;
        final MinecraftInstaller.VersionInfo choice = selectedVersion();
        if (choice == null) {
            Toast.makeText(this, "اختر إصداراً من القائمة أولاً", Toast.LENGTH_LONG).show();
            return;
        }
        final int javaVersion = selectedJavaVersion(choice.id, choice.type);
        prefs.edit().putString(PREF_MINECRAFT_VERSION, choice.id).apply();

        setBusy(true);
        playProgress.setVisibility(View.VISIBLE);
        playProgress.setIndeterminate(true);
        tvPlayStatus.setText("جارٍ التجهيز للإصدار " + choice.id + "...");
        executor.execute(() -> {
            try {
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
                    game.putExtra("ram_mb", prefs.getInt(PREF_RAM, recommendedRamMb()));
                    game.putExtra("render_scale_percent", prefs.getInt(PREF_RENDER_SCALE, 60));
                    game.putExtra("uses_lwjgl3", usesLwjgl3Version(version));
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

    private void confirmShareCrashReport() {
        new AlertDialog.Builder(this)
                .setTitle("مشاركة تقرير الأعطال")
                .setMessage("سيتم تجهيز تقرير مختصر من jvm.log بعد تنقية القيم الحساسة. لن يُرسل تلقائياً؛ اختر أنت تطبيق المشاركة. إذا نشرت التقرير في GitHub فسيكون مرئياً للعامة.")
                .setNegativeButton("إلغاء", null)
                .setPositiveButton("متابعة", (dialog, which) -> shareCrashReport())
                .show();
    }

    private void shareCrashReport() {
        File log = new File(android.os.Environment.getExternalStorageDirectory(),
                "LiteJavaLauncher/jvm.log");
        String version = prefs.getString(PREF_MINECRAFT_VERSION, "غير محدد");
        String javaSelection = prefs.getString(PREF_JAVA_SELECTION, "auto");
        String javaVersion = "auto".equals(javaSelection) ? "تلقائي" : javaSelection;
        StringBuilder report = new StringBuilder();
        report.append("LiteJavaLauncher crash report\n")
                .append("Device: ").append(Build.MANUFACTURER).append(" ").append(Build.MODEL).append("\n")
                .append("Android: ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n")
                .append("Minecraft: ").append(version).append("\n")
                .append("Java selection: ").append(javaVersion).append("\n\n")
                .append("===== Sanitized jvm.log (last 260 lines) =====\n")
                .append(readSanitizedTail(log, 260, 32000));
        if (!log.isFile()) report.append("\n[jvm.log not found]");

        // The session log contains TOUCH_MAP/TOUCH_GLFW records and the process
        // logcat. Include its newest tail so a shared report is sufficient to
        // diagnose Android -> GLFW coordinate mismatches without a second export.
        File sessionLog = latestGameSessionLog();
        report.append("\n===== Sanitized game session log (last 500 lines) =====\n")
                .append(sessionLog == null
                        ? "[game session log not found]"
                        : readSanitizedTail(sessionLog, 500, 42000));
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, "LiteJavaLauncher crash report - Minecraft " + version);
        send.putExtra(Intent.EXTRA_TEXT, report.toString());
        try {
            startActivity(Intent.createChooser(send, "مشاركة تقرير الأعطال"));
        } catch (Exception error) {
            Toast.makeText(this, "تعذرت مشاركة التقرير: " + error.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private File latestGameSessionLog() {
        File directory = new File(
                android.os.Environment.getExternalStorageDirectory(),
                "LiteJavaLauncher/logs");
        File[] files = directory.listFiles((dir, name) ->
                name.startsWith("session-") && name.endsWith(".log"));
        if (files == null || files.length == 0) return null;
        File latest = files[0];
        for (int i = 1; i < files.length; i++) {
            if (files[i].lastModified() > latest.lastModified()) latest = files[i];
        }
        return latest;
    }

    private String readSanitizedTail(File file, int maxLines, int maxChars) {
        if (!file.isFile()) return "[jvm.log not found]";
        ArrayList<String> lines = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(file), "UTF-8"))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String clean;
                if (line.matches("(?i).*(access[_-]?token|refresh[_-]?token|client[_-]?secret|authorization|password|passwd|bearer)\\s*[:=].*")) {
                    clean = "[REDACTED: sensitive value]";
                } else {
                    clean = line.replaceAll("(?i)(token|code|secret|password)=([^&\\s]+)", "$1=[REDACTED]")
                            .replaceAll("[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}", "[EMAIL REDACTED]");
                }
                lines.add(clean);
                if (lines.size() > maxLines) lines.remove(0);
            }
        } catch (IOException error) {
            return "[Unable to read jvm.log: " + error.getClass().getSimpleName() + "]";
        }
        StringBuilder result = new StringBuilder();
        for (String line : lines) result.append(line).append('\n');
        if (result.length() > maxChars) {
            return "[Earlier report text omitted]\n" + result.substring(result.length() - maxChars);
        }
        return result.toString();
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
