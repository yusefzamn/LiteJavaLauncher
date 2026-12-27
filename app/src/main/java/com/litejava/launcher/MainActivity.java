package com.litejava.launcher;

import com.litejava.launcher.minecraft.FabricInstaller;
import com.litejava.launcher.minecraft.QuiltInstaller;
import com.litejava.launcher.content.ModrinthClient;
import com.litejava.launcher.ui.Cosmetic3DPreviewView;
import com.litejava.launcher.ui.Lobby2DBackdropView;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.View;
import android.view.ViewGroup;
import android.view.Gravity;
import android.graphics.drawable.Drawable;
import android.graphics.BitmapFactory;
import android.graphics.Bitmap;
import android.widget.ArrayAdapter;
import android.widget.AdapterView;
import android.widget.AutoCompleteTextView;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ImageView;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import android.text.Editable;
import android.text.TextWatcher;
import com.litejava.launcher.core.PathManager;
import com.litejava.launcher.core.InstanceManager;
import com.litejava.launcher.core.VersionedModsDirectory;
import com.litejava.launcher.core.ProfileArchiveManager;
import com.litejava.launcher.core.CosmeticLibraryManager;
import com.litejava.launcher.minecraft.AutoRuntimeInstaller;
import com.litejava.launcher.minecraft.MinecraftInstaller;
import com.litejava.launcher.minecraft.RuntimeProbe;
import com.litejava.launcher.minecraft.RuntimeStatus;
import com.litejava.launcher.performance.WeakDeviceConfig;
import com.litejava.launcher.performance.ShaderPackPerformanceAssistant;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.ByteArrayOutputStream;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.InputStream;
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
import java.util.Enumeration;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipEntry;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** LiteJava V3 native launcher interface and controls. */
public class MainActivity extends Activity {
    private static final int REQ_EXPORT_LOG = 104;
    private static final int REQ_STORAGE_PERMISSION = 705;
    private static final int REQ_EXPORT_PROFILE = 707;
    private static final int REQ_IMPORT_PROFILE = 708;
    private static final int REQ_EXPORT_PROFILE_JSON = 711;
    private static final int REQ_ADD_CONTENT = 709;
    private String pendingContentType;
    private String pendingContentProfileId;
    private String pendingContentLoader;
    private String pendingLogExportProfileId;
    private String pendingCosmeticType;
    private String openCosmeticCatalogType = "";
    private int cosmeticCatalogRequestSequence = 0;
    private String cosmeticCatalogNextUrl = "";
    private boolean cosmeticCatalogHasMore = false;
    private boolean cosmeticCatalogLoading = false;
    private boolean versionManagerLoading = false;
    private LinearLayout cosmeticCatalogResults;
    private TextView cosmeticCatalogStatus;
    private String modrinthSearchType = "";
    private String modrinthSearchGameVersion = "";
    private String modrinthSearchLoader = "";
    private int modrinthSearchOffset = 0;
    private boolean modrinthSearchHasMore = false;
    private boolean modrinthSearchLoading = false;
    private LinearLayout modrinthSearchResults;
    private TextView modrinthSearchStatus;
    private ImageView ivSelectedLoader;
    private final List<Cosmetic3DPreviewView> cosmetic3DViews = new ArrayList<>();
    private CosmeticLibraryManager cosmeticLibraryManager;
    private String pendingProfileExportId;
    private String pendingProfileJsonExportId;
    private static final String PREFS = "launcher_prefs";
    private static final String PREF_JAVA_SELECTION = "java_runtime_selection";
    private static final String PREF_MINECRAFT_VERSION = "minecraft_version_selection";
    private static final String PREF_RAM = "ram_mb";
    private static final String PREF_SCALE_FACTOR = "resolution_scale_percent";
    private static final int SCALE_MIN_PERCENT = 25;
    private static final int SCALE_MAX_PERCENT = 100;
    private static final int SCALE_DEFAULT_PERCENT = 60;
    private static final String PREF_FPS_LIMIT = "fps_limit";
    private static final String PREF_FPS_VSYNC = "fps_vsync";
    private static final String PREF_GRAPHICS_API = "graphics_api_preference";
    private static final String PREF_HUD_CONTROL_SCALE = "hud_control_scale_percent";
    private static final String PREF_HUD_CONTROL_OPACITY = "hud_control_opacity_percent";
    private static final String PREF_HUD_VIBRATION = "hud_vibration_enabled";
    private static final String PREF_HUD_TOUCH_FEEDBACK = "hud_touch_feedback";
    private static final String PREF_ACCOUNT = "account_mode";
    private static final String PREF_PLAYER = "offline_player_name";
    private static final int RAM_STEP_MB = 64;
    private static final int RAM_MIN_MB = 512;
    private static final String CONTENT_RESERVATION_MARKER =
            "LITEJAVA_CONTENT_TARGET_RESERVATION_V1\\n";
    private static final String WORLD_RESERVATION_MAGIC = "LITEJAVA_WORLD_RESERVATION_V1\\n";

    private TextView tvDeviceInfo, tvJavaStatus, tvPlayStatus, tvRamValue, tvConfigSummary, tvLogs;
    private TextView tvShaderPerformanceStatus;
    private TextView tvDashboardProfile, tvDashboardVersion, tvDashboardRam, tvDashboardJava;
    private LinearLayout pageHome, pageProfiles, pageContent, pageSettings, pageLibrary;
    private LinearLayout profileScreenContent, contentScreenContent, libraryScreenContent;
    private TextView tvProfilesPageTitle, tvProfilesPageSubtitle;
    private TextView tvContentPageTitle, tvContentPageSubtitle;
    private TextView tvLibraryPageTitle, tvLibraryPageSubtitle;
    private static final int PAGE_HOME = 0;
    private static final int PAGE_PROFILES = 1;
    private static final int PAGE_CONTENT = 2;
    private static final int PAGE_SETTINGS = 3;
    private static final int PAGE_LIBRARY = 4;
    private static final int REQ_ADD_COSMETIC = 710;
    private int currentPage = PAGE_HOME;
    private String openProfileActionsId = "";
    private String openContentCategory = "";
    private String openModrinthCategory = "";
    private boolean modrinthVersionsOpen = false;
    private String modrinthActiveQuery = "";
    private int modrinthRequestSequence = 0;
    private boolean contentDownloadBusy = false;
    private String modrinthBrowserProfileId = "";
    private View downloadBar;
    private TextView tvDownloadItem, tvDownloadDetail;
    private ProgressBar downloadBarProgress;
    private Button btnDownloadRetry;
    private Runnable downloadRetryAction;
    private Runnable pendingDownloadRetryAction;
    private int downloadBarGeneration = 0;
    private ProgressBar javaProgress, playProgress;
    private AutoCompleteTextView versionPicker;
    private Button btnPlay, btnRefresh, btnDiagnostics, btnExportLogs, btnClearLogs, btnShareCrashReport, btnSimulateCrash;
    private Button btnInstallJava, btnCheckJava;
    private Button btnInstallFabric, btnInstallQuilt, btnManageMods, btnContentHub;
    private ScrollView mainScroll;
    private TextView navHome, navContent, navSettings, navAccounts;
    private LinearLayout profileDock;
    private FrameLayout lobbyPlayerContainer;
    private LinearLayout lobbyMissingFilesBanner;
    private ImageView ivLobbyLoader;
    private TextView tvLobbyPlayerName, tvLobbyGreeting, tvLobbyVersion, tvLobbyRuntimeInfo, tvLobbyBuild, tvLobbyRam;
    private Button btnLobbyPlay, btnLobbyDownload, btnLobbyProfile, btnLobbyVersionPicker;
    private Lobby2DBackdropView lobbyBackdrop;
    private LinearLayout lobbyBannerProgress;
    private TextView tvLobbyBannerProgressName, tvLobbyBannerProgressDetail;
    private ProgressBar lobbyBannerProgressBar;
    private boolean awaitingGameReturn;
    private TextView tvDockProfile, tvDockAccount;
    private Button btnAddProfile, btnDockProfilePicker, btnDockProfileDetails;
    private Spinner javaVersionPicker;
    private TextView tvJavaVersions;
    private SeekBar seekScale;
    private TextView tvScaleValue;
    private TextView tvFpsValue;
    private SeekBar seekFps;
    private CheckBox checkVsync;
    private Spinner graphicsApiPicker;
    private TextView tvGraphicsApiHint;
    private SeekBar seekHudScale, seekHudOpacity;
    private TextView tvHudScaleValue, tvHudOpacityValue;
    private CheckBox checkHudVibration, checkHudTouchFeedback;
    private SeekBar seekRam;
    private Spinner accountModePicker;
    private Spinner offlineAccountsPicker;
    private EditText offlinePlayerName;
    private final List<String> offlineAccounts = new ArrayList<>();
    private boolean bindingOfflineAccount = false;
    private static final String PREF_OFFLINE_ACCOUNTS = "offline_accounts_json";
    private static final String PREF_SELECTED_OFFLINE_ACCOUNT = "offline_selected_account";

    private SharedPreferences prefs;
    private PathManager pathManager;
    private InstanceManager instanceManager;
    private static final String PREF_INSTANCE_ID = "selected_instance_id";
    private WeakDeviceConfig currentConfig;
    private int totalRamMb;
    private boolean busy;
    private boolean versionsLoading;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final ExecutorService versionExecutor = Executors.newSingleThreadExecutor();
    private ExecutorService imageExecutor = Executors.newFixedThreadPool(2);
    private final List<MinecraftInstaller.VersionInfo> versions = new ArrayList<>();
    private volatile boolean activityDestroyed;

    /** Drops asynchronous UI work once this Activity has been destroyed. */
    private void postToUi(Runnable action) {
        if (action == null || activityDestroyed) return;
        runOnUiThread(() -> {
            if (!activityDestroyed) action.run();
        });
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        bindViews();

        // V2 profile and cosmetic roots live in shared external storage.
        // Request the legacy storage permission before constructing their managers.
        if (!ensureStoragePermissions()) {
            if (tvPlayStatus != null) {
                tvPlayStatus.setText("اسمح بصلاحية الملفات علشان نجهز بروفايلات Minecraft.");
            }
            return;
        }

        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        pathManager = new PathManager(getFilesDir());
        pathManager.ensureDirectoriesExist();
        totalRamMb = totalRamMb();
        try {
            instanceManager = new InstanceManager(new File(
                    android.os.Environment.getExternalStorageDirectory(), "LiteJavaLauncher"));
            ensureSelectedInstance();
            cosmeticLibraryManager = new CosmeticLibraryManager(new File(
                    android.os.Environment.getExternalStorageDirectory(), "LiteJavaLauncher"));
        } catch (Exception error) {
            throw new IllegalStateException("تعذر تجهيز ملفات البروفايلات: " + error.getMessage(), error);
        }
        tvDeviceInfo.setText("Android " + Build.VERSION.RELEASE + " • " + Build.MANUFACTURER + " "
                + Build.MODEL + "\nRAM الإجمالي: " + totalRamMb + " MB"
                + "\nاضغط مطولاً هنا لإدارة البروفايلات");
        tvDeviceInfo.setOnLongClickListener(v -> {
            showProfileQuickPicker();
            return true;
        });
        setupRam();
        setupScaleFactor();
        setupFpsLimit();
        setupGraphicsApi();
        setupHudControlsSettings();
        setupPresets();
        setupShaderPerformanceAssistant();
        setupAccount();
        setupActions();
        setupLobbyV3Backdrop();
        setupJavaManager();
        applySelectedProfileSettingsToUi();

        // Restore the last selected version immediately; the online manifest may still be loading.
        String savedVersion = profileString("minecraftVersion", "");
        if (!savedVersion.isEmpty()) versionPicker.setText(savedVersion, false);
        refreshDashboardSummary();
        versionPicker.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (tvDashboardVersion != null) {
                    String value = s == null ? "" : s.toString().trim();
                    tvDashboardVersion.setText(value.isEmpty() ? "اختار إصدار" : value);
                }
                refreshLoaderInstallButtons();
                refreshDashboardSummary();
            }
            @Override public void afterTextChanged(Editable editable) { }
        });

        appendLog("INFO", "تم تشغيل LiteJava Launcher.");
        setBusy(true);
        executor.execute(() -> {
            int cleaned = 0;
            String cleanupError = null;
            try {
                cleaned = instanceManager.cleanupInterruptedOperations();
                for (String profileId : instanceManager.listInstanceIds()) {
                    String[] contentTypes = {"mods", "resourcepacks", "shaderpacks", "saves"};
                    for (String type : contentTypes) {
                        try {
                            File contentDirectory = profileContentDirectory(profileId, type);
                            cleaned += ModrinthClient.cleanupInterruptedInstalls(contentDirectory);
                            cleaned += cleanupInterruptedManualImports(contentDirectory);
                        } catch (Exception unsafeContentPath) {
                            String warning = "Skipped interrupted content cleanup for " + type + ": "
                                    + unsafeContentPath.getMessage();
                            postToUi(() -> appendLogToProfile("WARN", warning, profileId));
                        }
                    }
                }
            } catch (Exception error) {
                cleanupError = error.getMessage();
            }
            final int cleanedCount = cleaned;
            final String failure = cleanupError;
            postToUi(() -> {
                setBusy(false);
                if (cleanedCount > 0) {
                    appendLog("INFO", "تم تنظيف " + cleanedCount
                            + " عنصر مؤقت متبقي من عملية سابقة.");
                }
                if (failure != null) {
                    appendLog("WARN", "تعذر تنظيف كل ملفات التجهيز المؤقتة: " + failure);
                }
            });
        });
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
                // Re-run the complete startup now that profile storage is accessible.
                recreate();
            } else {
                Toast.makeText(this,
                        "لازم تسمح بصلاحية الملفات علشان المشغّل يفتح البروفايلات.",
                        Toast.LENGTH_LONG).show();
                finish();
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
        seekScale = findViewById(R.id.seekScale);
        tvScaleValue = findViewById(R.id.tvScaleValue);
        tvFpsValue = findViewById(R.id.tvFpsValue);
        seekFps = findViewById(R.id.seekFps);
        checkVsync = findViewById(R.id.checkVsync);
        graphicsApiPicker = findViewById(R.id.graphicsApiPicker);
        tvGraphicsApiHint = findViewById(R.id.tvGraphicsApiHint);
        seekHudScale = findViewById(R.id.seekHudScale);
        seekHudOpacity = findViewById(R.id.seekHudOpacity);
        tvHudScaleValue = findViewById(R.id.tvHudScaleValue);
        tvHudOpacityValue = findViewById(R.id.tvHudOpacityValue);
        checkHudVibration = findViewById(R.id.checkHudVibration);
        checkHudTouchFeedback = findViewById(R.id.checkHudTouchFeedback);
        accountModePicker = findViewById(R.id.accountModePicker);
        offlinePlayerName = findViewById(R.id.offlinePlayerName);
        tvLogs = findViewById(R.id.tvLogs);
        btnDiagnostics = findViewById(R.id.btnDiagnostics);
        btnExportLogs = findViewById(R.id.btnExportLogs);
        btnClearLogs = findViewById(R.id.btnClearLogs);
        btnShareCrashReport = findViewById(R.id.btnShareCrashReport);
        btnSimulateCrash = findViewById(R.id.btnSimulateCrash);
        btnInstallFabric = findViewById(R.id.btnInstallFabric);
        btnInstallQuilt = findViewById(R.id.btnInstallQuilt);
        btnManageMods = findViewById(R.id.btnManageMods);
        btnContentHub = findViewById(R.id.btnContentHub);
        mainScroll = findViewById(R.id.mainScroll);
        downloadBar = findViewById(R.id.downloadBar);
        tvDownloadItem = findViewById(R.id.tvDownloadItem);
        tvDownloadDetail = findViewById(R.id.tvDownloadDetail);
        downloadBarProgress = findViewById(R.id.downloadBarProgress);
        btnDownloadRetry = findViewById(R.id.btnDownloadRetry);
        if (btnDownloadRetry != null) {
            btnDownloadRetry.setOnClickListener(v -> {
                Runnable retry = downloadRetryAction;
                downloadRetryAction = null;
                pendingDownloadRetryAction = null;
                if (btnDownloadRetry != null) btnDownloadRetry.setVisibility(View.GONE);
                if (retry != null) retry.run();
            });
        }
        navHome = findViewById(R.id.navHome);
        navContent = findViewById(R.id.navContent);
        navSettings = findViewById(R.id.navSettings);
        navAccounts = findViewById(R.id.navAccounts);
        ivSelectedLoader = findViewById(R.id.ivSelectedLoader);
        profileDock = findViewById(R.id.profileDock);
        tvDockProfile = findViewById(R.id.tvDockProfile);
        tvDockAccount = findViewById(R.id.tvDockAccount);
        btnAddProfile = findViewById(R.id.btnAddProfile);
        btnDockProfilePicker = findViewById(R.id.btnDockProfilePicker);
        btnDockProfileDetails = findViewById(R.id.btnDockProfileDetails);
        tvDashboardProfile = findViewById(R.id.tvDashboardProfile);
        tvDashboardVersion = findViewById(R.id.tvDashboardVersion);
        tvDashboardRam = findViewById(R.id.tvDashboardRam);
        tvDashboardJava = findViewById(R.id.tvDashboardJava);
        if (tvDashboardRam != null && tvDashboardRam.getParent() instanceof View
                && tvDashboardRam.getParent().getParent() instanceof View) {
            // Keep the memory value in the fixed profile dock; remove the old two-tile row.
            ((View) tvDashboardRam.getParent().getParent()).setVisibility(View.GONE);
        }
        pageHome = findViewById(R.id.pageHome);
        pageProfiles = findViewById(R.id.pageProfiles);
        pageContent = findViewById(R.id.pageContent);
        pageSettings = findViewById(R.id.pageSettings);
        pageLibrary = findViewById(R.id.pageLibrary);
        lobbyPlayerContainer = findViewById(R.id.lobbyPlayerContainer);
        lobbyMissingFilesBanner = findViewById(R.id.lobbyMissingFilesBanner);
        lobbyBannerProgress = findViewById(R.id.lobbyBannerProgress);
        tvLobbyBannerProgressName = findViewById(R.id.tvLobbyBannerProgressName);
        tvLobbyBannerProgressDetail = findViewById(R.id.tvLobbyBannerProgressDetail);
        lobbyBannerProgressBar = findViewById(R.id.lobbyBannerProgressBar);
        ivLobbyLoader = findViewById(R.id.ivLobbyLoader);
        tvLobbyPlayerName = findViewById(R.id.tvLobbyPlayerName);
        tvLobbyGreeting = findViewById(R.id.tvLobbyGreeting);
        tvLobbyVersion = findViewById(R.id.tvLobbyVersion);
        tvLobbyRuntimeInfo = findViewById(R.id.tvLobbyRuntimeInfo);
        tvLobbyBuild = findViewById(R.id.tvLobbyBuild);
        tvLobbyRam = findViewById(R.id.tvLobbyRam);
        btnLobbyPlay = findViewById(R.id.btnLobbyPlay);
        btnLobbyDownload = findViewById(R.id.btnLobbyDownload);
        btnLobbyProfile = findViewById(R.id.btnLobbyProfile);
        btnLobbyVersionPicker = findViewById(R.id.btnLobbyVersionPicker);
        profileScreenContent = findViewById(R.id.profileScreenContent);
        contentScreenContent = findViewById(R.id.contentScreenContent);
        libraryScreenContent = findViewById(R.id.libraryScreenContent);
        tvProfilesPageTitle = findViewById(R.id.tvProfilesPageTitle);
        tvProfilesPageSubtitle = findViewById(R.id.tvProfilesPageSubtitle);
        tvContentPageTitle = findViewById(R.id.tvContentPageTitle);
        tvContentPageSubtitle = findViewById(R.id.tvContentPageSubtitle);
        tvLibraryPageTitle = findViewById(R.id.tvLibraryPageTitle);
        tvLibraryPageSubtitle = findViewById(R.id.tvLibraryPageSubtitle);
    }

    private String launcherVersionName() {
        try {
            String version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            return version == null || version.trim().isEmpty() ? "1.5.1" : version.trim();
        } catch (PackageManager.NameNotFoundException ignored) {
            return "1.5.1";
        }
    }

    private void setupLobbyV3Backdrop() {
        if (lobbyPlayerContainer == null || lobbyBackdrop != null) return;

        // Native Canvas scenery: drawn only when invalidated, with no GL context or render loop.
        lobbyBackdrop = new Lobby2DBackdropView(this);
        lobbyPlayerContainer.removeAllViews();
        lobbyPlayerContainer.addView(lobbyBackdrop, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.CENTER));

        if (tvLobbyBuild != null) {
            tvLobbyBuild.setText("LiteJava Launcher • V" + launcherVersionName() + " • V3");
        }
        String player = prefs == null ? "" :
                prefs.getString(PREF_SELECTED_OFFLINE_ACCOUNT, "").trim();
        boolean hasPlayer = !player.isEmpty() && !"Player".equalsIgnoreCase(player);
        if (tvLobbyPlayerName != null) {
            tvLobbyPlayerName.setText(hasPlayer ? player : "حساب Offline");
            tvLobbyPlayerName.setVisibility(View.VISIBLE);
        }
        if (tvLobbyGreeting != null) tvLobbyGreeting.setText("أهلاً بيك في عالمك");
    }

    private void pauseImageLoading() {
        ExecutorService worker = imageExecutor;
        if (worker != null && !worker.isShutdown()) worker.shutdownNow();
    }

    private void resumeImageLoading() {
        if (imageExecutor == null || imageExecutor.isShutdown()) {
            imageExecutor = Executors.newFixedThreadPool(2);
        }
    }

    private void logLauncherMemory(String phase, String profileId) {
        try {
            ActivityManager manager = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo memory = new ActivityManager.MemoryInfo();
            if (manager != null) manager.getMemoryInfo(memory);
            Runtime runtime = Runtime.getRuntime();
            long heapUsedMb = (runtime.totalMemory() - runtime.freeMemory()) / (1024L * 1024L);
            long heapMaxMb = runtime.maxMemory() / (1024L * 1024L);
            long pssMb = android.os.Debug.getPss() / 1024L;
            long availableMb = memory.availMem / (1024L * 1024L);
            appendLogToProfile("INFO", "LOBBY_RAM phase=" + phase
                    + " pssMb=" + pssMb
                    + " javaHeapUsedMb=" + heapUsedMb
                    + " javaHeapMaxMb=" + heapMaxMb
                    + " systemAvailableMb=" + availableMb, profileId);
        } catch (Exception ignored) { }
    }

    private void updateLobbyBannerProgress(String itemName, String detail,
                                            int percent, boolean indeterminate) {
        if (lobbyBannerProgress == null || lobbyMissingFilesBanner == null
                || lobbyMissingFilesBanner.getVisibility() != View.VISIBLE) return;
        lobbyBannerProgress.setVisibility(View.VISIBLE);
        if (tvLobbyBannerProgressName != null) {
            tvLobbyBannerProgressName.setText(itemName == null || itemName.trim().isEmpty()
                    ? "جاري تنزيل ملفات اللعبة..." : itemName);
        }
        if (tvLobbyBannerProgressDetail != null) {
            tvLobbyBannerProgressDetail.setText(detail == null ? "جاري التنزيل..." : detail);
        }
        if (lobbyBannerProgressBar != null) {
            lobbyBannerProgressBar.setIndeterminate(indeterminate);
            if (!indeterminate) {
                lobbyBannerProgressBar.setProgress(Math.max(0, Math.min(100, percent)));
            }
        }
    }

    private boolean hasSelectedGameFiles(MinecraftInstaller.VersionInfo choice) {
        if (choice == null || choice.id == null || choice.id.trim().isEmpty()) return false;
        try {
            String gameVersion = choice.id;
            JSONObject metadata = readSharedVersionMetadata(choice.id);
            String inherited = metadata.optString("inheritsFrom", "").trim();
            if (inherited.matches("[A-Za-z0-9._+-]{1,128}")) gameVersion = inherited;
            File versionJson = safeSharedVersionFile(gameVersion, ".json");
            File clientJar = safeSharedVersionFile(gameVersion, ".jar");
            return versionJson.isFile() && versionJson.length() > 0L
                    && clientJar.isFile() && clientJar.length() > 0L;
        } catch (Exception ignored) {
            return false;
        }
    }

    private void refreshLobbyMissingFilesBanner() {
        if (lobbyMissingFilesBanner == null) return;
        MinecraftInstaller.VersionInfo choice = selectedVersion();
        boolean show = choice != null && !hasSelectedGameFiles(choice);
        lobbyMissingFilesBanner.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show && lobbyBannerProgress != null) {
            lobbyBannerProgress.setVisibility(View.GONE);
        }
        if (btnLobbyDownload != null) btnLobbyDownload.setEnabled(show && !busy);
    }

    // ---------- Performance ----------

    private int ramMaxMb() {
        // Keep the slider range stable; clamp the actual heap using live free memory at launch.
        int cap = Math.min(2048, (int) (totalRamMb * 0.55f));
        cap = Math.max(512, cap);
        return Math.max(512, (cap / RAM_STEP_MB) * RAM_STEP_MB);
    }

    private int recommendedRamMb() {
        if (totalRamMb >= 6144) return 1536;
        if (totalRamMb >= 4096) return 1280;
        if (totalRamMb >= 2560) return 1024;
        if (totalRamMb >= 2048) return 768;
        return 512;
    }

    private void setupRam() {
        int max = ramMaxMb();
        seekRam.setMax((max - RAM_MIN_MB) / RAM_STEP_MB);
        int saved = selectedProfileRamMb();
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
                // Persist once when the user releases the slider.
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) {
                int mb = RAM_MIN_MB + s.getProgress() * RAM_STEP_MB;
                saveProfileSetting("ramMb", mb);
                appendLog("INFO", "تم حفظ حد الذاكرة: " + mb + " MB.");
            }
        });
    }

    /** Continuous Pojav-style factor applied to the measured full-screen SurfaceView. */
    private void setupScaleFactor() {
        int saved = profileInt("resolutionScalePercent", SCALE_DEFAULT_PERCENT);
        saved = Math.max(SCALE_MIN_PERCENT, Math.min(SCALE_MAX_PERCENT, saved));
        // One-time migration from the former discrete resolution selector.
        prefs.edit().putInt(PREF_SCALE_FACTOR, saved).remove("render_scale_percent").apply();
        saveProfileSetting("resolutionScalePercent", saved);
        seekScale.setMax(SCALE_MAX_PERCENT - SCALE_MIN_PERCENT);
        seekScale.setProgress(saved - SCALE_MIN_PERCENT);
        updateScaleFactorValue(saved);
        seekScale.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                int percent = SCALE_MIN_PERCENT + progress;
                updateScaleFactorValue(percent);
                // Persist once when the user releases the slider.
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) {
                int percent = SCALE_MIN_PERCENT + bar.getProgress();
                saveProfileSetting("resolutionScalePercent", percent);
                appendLog("INFO", "تم حفظ عامل التحجيم: " + percent + "% ("
                        + String.format(Locale.US, "%.2fx", percent / 100.0f) + ").");
            }
        });
    }

    private void updateScaleFactorValue(int percent) {
        tvScaleValue.setText(String.format(Locale.US,
                "عامل تحجيم العرض: %d%% (%.2fx)", percent, percent / 100.0f));
        seekScale.setContentDescription("عامل تحجيم العرض: " + percent + " بالمئة");
    }

    private static final int[] FPS_LIMITS = {30, 45, 60, 90, 120, 260};

    private void setupFpsLimit() {
        seekFps.setMax(FPS_LIMITS.length - 1);
        int savedFps = profileInt("fpsLimit", 45);
        int selected = 1;
        for (int i = 0; i < FPS_LIMITS.length; i++) {
            if (FPS_LIMITS[i] == savedFps) {
                selected = i;
                break;
            }
        }
        seekFps.setProgress(selected);
        checkVsync.setChecked(profileBoolean("fpsVsync", false));
        updateFpsSummary();

        seekFps.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress,
                                                   boolean fromUser) {
                int index = Math.max(0, Math.min(FPS_LIMITS.length - 1, progress));
                int fps = FPS_LIMITS[index];
                updateFpsSummary();
                // Persist once when the user releases the slider.
            }

            @Override public void onStartTrackingTouch(SeekBar seekBar) { }

            @Override public void onStopTrackingTouch(SeekBar seekBar) {
                int fps = FPS_LIMITS[Math.max(0,
                        Math.min(FPS_LIMITS.length - 1, seekBar.getProgress()))];
                saveProfileSetting("fpsLimit", fps);
                appendLog("INFO", "تم حفظ حد الإطارات: "
                        + (fps == 260 ? "مفتوح" : fps + " FPS") + ".");
            }
        });

        checkVsync.setOnCheckedChangeListener((button, checked) -> {
            saveProfileSetting("fpsVsync", checked);
            updateFpsSummary();
            appendLog("INFO", checked
                    ? "تم تفعيل VSync؛ معدل العرض سيتبع تحديث الشاشة."
                    : "تم إيقاف VSync؛ سيُستخدم حد FPS المختار.");
        });
    }

    private static final String[] GRAPHICS_API_VALUES = {"auto", "opengl", "vulkan"};

    private void setupGraphicsApi() {
        String[] labels = {
                "تلقائي (موصى به)",
                "يفضّل OpenGL",
                "يفضّل Vulkan"
        };
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_item, labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        graphicsApiPicker.setAdapter(adapter);
        graphicsApiPicker.setContentDescription(
                "اختيار واجهة الرسوميات المفضلة للعبة: تلقائي أو OpenGL أو Vulkan.");

        String saved = profileString("graphicsApi", "auto");
        int selected = 0;
        for (int i = 0; i < GRAPHICS_API_VALUES.length; i++) {
            if (GRAPHICS_API_VALUES[i].equals(saved)) {
                selected = i;
                break;
            }
        }
        graphicsApiPicker.setSelection(selected);
        updateGraphicsApiHint(selected);

        graphicsApiPicker.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view,
                                                 int position, long id) {
                int index = Math.max(0, Math.min(GRAPHICS_API_VALUES.length - 1, position));
                String value = GRAPHICS_API_VALUES[index];
                saveProfileSetting("graphicsApi", value);
                updateGraphicsApiHint(index);
                appendLog("INFO", "تم حفظ تفضيل واجهة الرسوميات: " + value
                        + " (يُطبّق عند تشغيل Minecraft).");
            }

            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
    }

    private void updateGraphicsApiHint(int position) {
        int vulkanVersion = 0;
        android.content.pm.FeatureInfo[] features = getPackageManager().getSystemAvailableFeatures();
        if (features != null) {
            for (android.content.pm.FeatureInfo feature : features) {
                if ("android.hardware.vulkan.version".equals(feature.name)) {
                    vulkanVersion = feature.version;
                    break;
                }
            }
        }
        int vulkan12 = (1 << 22) | (2 << 12);
        boolean supportsVulkan12 = vulkanVersion >= vulkan12;

        if (position == 1) {
            tvGraphicsApiHint.setText("يفضّل OpenGL. قد تجرب اللعبة Vulkan كبديل إذا تعذّر إنشاء جهاز الرسوميات. يتطلب إعادة تشغيل اللعبة.");
        } else if (position == 2) {
            tvGraphicsApiHint.setText(supportsVulkan12
                    ? "يفضّل Vulkan. قد تجرب اللعبة OpenGL كبديل إذا تعذّر إنشاء جهاز الرسوميات. يتطلب إعادة تشغيل اللعبة."
                    : "تحذير: الجهاز لا يعلن دعم Vulkan 1.2 المطلوب لـ Minecraft 26.4 (الإصدار المكتشف 0x"
                            + Integer.toHexString(vulkanVersion)
                            + "). قد يفشل هذا الاختيار؛ يُفضّل تلقائي أو OpenGL.");
        } else {
            tvGraphicsApiHint.setText(supportsVulkan12
                    ? "تلقائي: يستخدم تفضيل Minecraft الافتراضي (Vulkan) على هذا الجهاز، مع السماح بالواجهة البديلة عند الفشل. يتطلب إعادة تشغيل اللعبة."
                    : "تلقائي: جهازك لا يعلن دعم Vulkan 1.2؛ سيُفضّل اللانشر OpenGL بدل بدء Vulkan. قد تجرب اللعبة الواجهة البديلة إذا تعذّر إنشاء جهاز الرسوميات. يتطلب إعادة التشغيل.");
        }
    }

    private void updateFpsSummary() {
        int index = Math.max(0, Math.min(FPS_LIMITS.length - 1, seekFps.getProgress()));
        int fps = FPS_LIMITS[index];
        boolean vsync = checkVsync.isChecked();
        if (vsync) {
            tvFpsValue.setText("مزامنة الشاشة مفعّلة — الحد يتبع معدل تحديث الشاشة.");
        } else if (fps == 260) {
            tvFpsValue.setText("حد الإطارات: مفتوح");
        } else {
            tvFpsValue.setText("حد الإطارات: " + fps + " FPS");
        }
        seekFps.setEnabled(!vsync && !busy);
        seekFps.setContentDescription(vsync
                ? "محدد الإطارات متوقف لأن مزامنة الشاشة مفعّلة."
                : "محدد الإطارات، " + (fps == 260 ? "مفتوح" : fps + " إطار في الثانية"));
    }

    private void showRam(int mb) {
        tvRamValue.setText("حد الذاكرة للعبة: " + mb + " MB");
        seekRam.setContentDescription("الرام المخصصة للعبة: " + mb + " ميجابايت");
    }

    private void setupHudControlsSettings() {
        if (seekHudScale == null || seekHudOpacity == null
                || tvHudScaleValue == null || tvHudOpacityValue == null
                || checkHudVibration == null || checkHudTouchFeedback == null) return;

        int savedScale = Math.max(50, Math.min(150,
                prefs.getInt(PREF_HUD_CONTROL_SCALE, 100)));
        seekHudScale.setMax(100);
        seekHudScale.setProgress(savedScale - 50);
        tvHudScaleValue.setText("حجم الأزرار: " + savedScale + "%");
        seekHudScale.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                int value = 50 + progress;
                tvHudScaleValue.setText("حجم الأزرار: " + value + "%");
                if (fromUser) prefs.edit().putInt(PREF_HUD_CONTROL_SCALE, value).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });

        int savedOpacity = Math.max(10, Math.min(100,
                prefs.getInt(PREF_HUD_CONTROL_OPACITY, 100)));
        seekHudOpacity.setMax(90);
        seekHudOpacity.setProgress(savedOpacity - 10);
        tvHudOpacityValue.setText("شفافية الأزرار: " + savedOpacity + "%");
        seekHudOpacity.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                int value = 10 + progress;
                tvHudOpacityValue.setText("شفافية الأزرار: " + value + "%");
                if (fromUser) prefs.edit().putInt(PREF_HUD_CONTROL_OPACITY, value).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });

        checkHudVibration.setChecked(prefs.getBoolean(PREF_HUD_VIBRATION, true));
        checkHudVibration.setOnCheckedChangeListener((button, checked) -> {
            prefs.edit().putBoolean(PREF_HUD_VIBRATION, checked).apply();
            appendLog("INFO", checked ? "تم تفعيل اهتزاز أزرار اللمس." : "تم إيقاف اهتزاز أزرار اللمس.");
        });
        checkHudTouchFeedback.setChecked(prefs.getBoolean(PREF_HUD_TOUCH_FEEDBACK, false));
        checkHudTouchFeedback.setOnCheckedChangeListener((button, checked) -> {
            prefs.edit().putBoolean(PREF_HUD_TOUCH_FEEDBACK, checked).apply();
            appendLog("INFO", checked ? "تم تفعيل التأثير البصري عند الضغط." : "تم إيقاف التأثير البصري عند الضغط.");
        });
    }

    private void setupPresets() {
        currentConfig = loadConfig();
        renderConfig();
    }

    /**
     * A profile-scoped MakeUp UltraFast helper. It writes only Iris' external
     * shader settings file and leaves the original shader ZIP untouched.
     */
    private void setupShaderPerformanceAssistant() {
        if (pageSettings == null) return;
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(uiDp(15), uiDp(14), uiDp(15), uiDp(14));
        card.setBackgroundResource(R.drawable.bg_card_minecraft);

        TextView heading = new TextView(this);
        heading.setText("مساعد أداء الشيدرز");
        heading.setTextColor(0xFF8AE9AD);
        heading.setTextSize(15);
        heading.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        card.addView(heading);

        TextView description = new TextView(this);
        description.setText("إعدادات جاهزة لتخفيف حمل الظلال والمؤثرات، مع تقليل دقة الرسم. التغييرات تخص البروفايل الحالي فقط.");
        description.setTextColor(0xFFB8CDBE);
        description.setTextSize(11);
        description.setPadding(0, uiDp(6), 0, uiDp(8));
        card.addView(description);

        tvShaderPerformanceStatus = new TextView(this);
        tvShaderPerformanceStatus.setTextColor(0xFFE5F2E9);
        tvShaderPerformanceStatus.setTextSize(11);
        tvShaderPerformanceStatus.setPadding(0, uiDp(3), 0, uiDp(10));
        card.addView(tvShaderPerformanceStatus);

        Button balanced = createScreenButton("أداء أعلى — بدون ظلال (موصى به)", true,
                v -> showShaderPresetConfirmation("shadowless_low", 50, 30));
        card.addView(balanced, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        Button maximum = createScreenButton("أقصى توفير — بدون مؤثرات", false,
                v -> showShaderPresetConfirmation("no_effects", 40, 30));
        LinearLayout.LayoutParams maximumParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        maximumParams.topMargin = uiDp(7);
        card.addView(maximum, maximumParams);

        Button restore = createScreenButton("استعادة آخر إعدادات شيدر محفوظة", false,
                v -> restoreShaderPerformanceBackup());
        LinearLayout.LayoutParams restoreParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        restoreParams.topMargin = uiDp(7);
        card.addView(restore, restoreParams);

        TextView note = new TextView(this);
        note.setText("بعد التطبيق اقفل اللعبة وافتحها من جديد. لو الأداء ما زال منخفضًا، جرّب ملف «أقصى توفير». حد FPS سيُطبّق فعليًا عند التشغيل.");
        note.setTextColor(0xFF91AA99);
        note.setTextSize(10);
        note.setPadding(0, uiDp(9), 0, 0);
        card.addView(note);

        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cardParams.topMargin = uiDp(14);
        cardParams.bottomMargin = uiDp(10);
        int insertAt = Math.min(2, pageSettings.getChildCount());
        pageSettings.addView(card, insertAt, cardParams);
        refreshShaderPerformanceStatus();
    }

    private void refreshShaderPerformanceStatus() {
        if (tvShaderPerformanceStatus == null || prefs == null) return;
        String profileId = prefs.getString(PREF_INSTANCE_ID, "default");
        try {
            File configDirectory = profileContentDirectory(profileId, "config");
            String activePack = ShaderPackPerformanceAssistant.getActiveShaderPackName(configDirectory);
            if (activePack == null) {
                tvShaderPerformanceStatus.setText("الشيدر النشط: غير محدد في Iris. اختار الشيدر من داخل اللعبة مرة واحدة، وبعدها استخدم المساعد.");
            } else {
                tvShaderPerformanceStatus.setText("الشيدر النشط: " + activePack
                        + (activePack.toLowerCase(Locale.ROOT).contains("makeup")
                        ? "\nملفات تحسين MakeUp جاهزة للتطبيق."
                        : "\nالمساعد التلقائي الحالي مخصص لـ MakeUp UltraFast."));
            }
        } catch (Exception error) {
            tvShaderPerformanceStatus.setText("تعذر قراءة إعدادات Iris لهذا البروفايل: "
                    + error.getClass().getSimpleName());
        }
    }

    private void showShaderPresetConfirmation(String profileName, int resolutionPercent, int fps) {
        String profileLabel = "shadowless_low".equals(profileName)
                ? "بدون ظلال — أداء أعلى" : "بدون مؤثرات — أقصى توفير";
        showV3ConfirmDialog("تطبيق تحسين الشيدر",
                "هيتم تطبيق ملف " + profileLabel
                        + " من MakeUp UltraFast، وضبط دقة الرسم على " + resolutionPercent
                        + "% وحد الإطارات على " + fps
                        + " FPS، مع تقليل بعض مؤثرات Minecraft الأساسية. هنعمل نسخة احتياطية من إعدادات Iris الحالية قبل التعديل.",
                "تطبيق", () -> applyShaderPerformancePreset(profileName, resolutionPercent, fps));
    }


    private void applyShaderPerformancePreset(String profileName, int resolutionPercent, int fps) {
        String profileId = prefs.getString(PREF_INSTANCE_ID, "default");
        try {
            File configDirectory = profileContentDirectory(profileId, "config");
            File shaderpacksDirectory = profileContentDirectory(profileId, "shaderpacks");
            String shaderResult = ShaderPackPerformanceAssistant.applyMakeUpProfile(
                    configDirectory, shaderpacksDirectory, profileName);

            saveProfileSetting("resolutionScalePercent", resolutionPercent);
            saveProfileSetting("fpsLimit", fps);
            saveProfileSetting("fpsVsync", false);
            seekScale.setProgress(resolutionPercent - SCALE_MIN_PERCENT);
            updateScaleFactorValue(resolutionPercent);
            for (int i = 0; i < FPS_LIMITS.length; i++) {
                if (FPS_LIMITS[i] == fps) {
                    seekFps.setProgress(i);
                    break;
                }
            }
            checkVsync.setChecked(false);
            updateFpsSummary();

            File gameDirectory = instanceManager.getGameDirectory(profileId);
            boolean optionsFileExists = new File(gameDirectory, "options.txt").isFile();
            int changedOptions = ShaderPackPerformanceAssistant.applyMinecraftOptions(
                    gameDirectory, fps, false, true);

            String status = shaderResult + "\nدقة الرسم: " + resolutionPercent
                    + "% • حد الإطارات: " + fps + " FPS"
                    + (optionsFileExists ? "\nتم تحديث " + changedOptions + " إعداد داخل options.txt."
                    : "\nإعدادات Minecraft الإضافية ستتطبق بعد إنشاء options.txt.");
            if (tvShaderPerformanceStatus != null) tvShaderPerformanceStatus.setText(status);
            appendLogToProfile("INFO", "تم تطبيق تحسين MakeUp " + profileName
                    + " مع دقة " + resolutionPercent + "% وحد " + fps + " FPS.", profileId);
            Toast.makeText(this, "تم حفظ تحسين الشيدر. أعد تشغيل Minecraft لتطبيقه.",
                    Toast.LENGTH_LONG).show();
        } catch (Exception error) {
            String message = error.getMessage() == null
                    ? error.getClass().getSimpleName() : error.getMessage();
            if (tvShaderPerformanceStatus != null) {
                tvShaderPerformanceStatus.setText("لم يتم تطبيق التحسين: " + message);
            }
            appendLogToProfile("WARN", "تعذر تطبيق تحسين الشيدر: " + message, profileId);
            Toast.makeText(this, "تعذر تطبيق تحسين الشيدر: " + message,
                    Toast.LENGTH_LONG).show();
        }
    }

    private void restoreShaderPerformanceBackup() {
        String profileId = prefs.getString(PREF_INSTANCE_ID, "default");
        try {
            String restored = ShaderPackPerformanceAssistant.restoreLatestShaderBackup(
                    profileContentDirectory(profileId, "config"),
                    profileContentDirectory(profileId, "shaderpacks"));
            if (tvShaderPerformanceStatus != null) tvShaderPerformanceStatus.setText(restored);
            appendLogToProfile("INFO", restored, profileId);
            Toast.makeText(this, restored + "؛ أعد تشغيل Minecraft.", Toast.LENGTH_LONG).show();
        } catch (Exception error) {
            String message = error.getMessage() == null
                    ? error.getClass().getSimpleName() : error.getMessage();
            Toast.makeText(this, "تعذرت الاستعادة: " + message, Toast.LENGTH_LONG).show();
        }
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
        ArrayAdapter<String> modeAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item,
                new String[] {"لاعب محلي (Offline)"});
        modeAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        accountModePicker.setAdapter(modeAdapter);
        accountModePicker.setSelection(0);
        accountModePicker.setContentDescription(
                "طريقة حساب اللعبة. الوضع المتاح حاليًا هو لاعب محلي Offline.");
        offlinePlayerName.setContentDescription(
                "اسم لاعب Offline، من 3 إلى 16 حرفًا إنجليزيًا أو رقمًا أو شرطة سفلية.");
        prefs.edit().putInt(PREF_ACCOUNT, 0).apply();
        loadOfflineAccounts();

        TextView accountModeHint = new TextView(this);
        accountModeHint.setText("تسجيل Microsoft لسه مش متاح. تقدر تستخدم أكتر من حساب Offline وتبدّل بينهم.");
        accountModeHint.setTextColor(0xFF91AA99);
        accountModeHint.setTextSize(11);
        accountModeHint.setPadding(0, uiDp(6), 0, uiDp(2));
        ((LinearLayout) offlinePlayerName.getParent()).addView(accountModeHint,
                ((LinearLayout) offlinePlayerName.getParent()).indexOfChild(offlinePlayerName) + 1);

        LinearLayout accountCard = (LinearLayout) offlinePlayerName.getParent();
        TextView accountLabel = new TextView(this);
        accountLabel.setText("الحسابات المحفوظة");
        accountLabel.setTextColor(android.graphics.Color.rgb(138, 233, 173));
        accountLabel.setTextSize(13);
        accountLabel.setPadding(0, uiDp(14), 0, uiDp(5));
        accountCard.addView(accountLabel);

        offlineAccountsPicker = new Spinner(this);
        offlineAccountsPicker.setBackgroundResource(R.drawable.bg_input_minecraft);
        offlineAccountsPicker.setPadding(uiDp(10), 0, uiDp(10), 0);
        offlineAccountsPicker.setContentDescription("اختيار حساب Offline محفوظ.");
        accountCard.addView(offlineAccountsPicker, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, uiDp(48)));

        LinearLayout accountActions = new LinearLayout(this);
        accountActions.setOrientation(LinearLayout.HORIZONTAL);
        accountActions.setPadding(0, uiDp(8), 0, 0);
        Button addAccount = createScreenButton("＋ إضافة حساب", true, v -> showAddOfflineAccountDialog());
        Button deleteAccount = createScreenButton("حذف الحساب", false, v -> confirmDeleteOfflineAccount());
        LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(0, uiDp(44), 1f);
        actionParams.rightMargin = uiDp(5);
        accountActions.addView(addAccount, actionParams);
        LinearLayout.LayoutParams deleteParams = new LinearLayout.LayoutParams(0, uiDp(44), 1f);
        deleteParams.leftMargin = uiDp(5);
        accountActions.addView(deleteAccount, deleteParams);
        accountCard.addView(accountActions);

        refreshOfflineAccountPicker();
        offlinePlayerName.setText(prefs.getString(PREF_SELECTED_OFFLINE_ACCOUNT,
                offlineAccounts.get(0)));
        offlinePlayerName.setEnabled(accountModePicker.getSelectedItemPosition() == 0);
        offlineAccountsPicker.setEnabled(accountModePicker.getSelectedItemPosition() == 0);
        addAccount.setEnabled(accountModePicker.getSelectedItemPosition() == 0);
        deleteAccount.setEnabled(accountModePicker.getSelectedItemPosition() == 0);
        accountModePicker.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                prefs.edit().putInt(PREF_ACCOUNT, pos).apply();
                boolean offline = pos == 0;
                offlinePlayerName.setEnabled(offline);
                offlineAccountsPicker.setEnabled(offline);
                addAccount.setEnabled(offline);
                deleteAccount.setEnabled(offline);
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
        offlineAccountsPicker.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (bindingOfflineAccount || position < 0 || position >= offlineAccounts.size()) return;
                saveOfflinePlayerName();
                String selected = offlineAccounts.get(position);
                prefs.edit().putString(PREF_SELECTED_OFFLINE_ACCOUNT, selected)
                        .putString(PREF_PLAYER, selected).apply();
                bindingOfflineAccount = true;
                offlinePlayerName.setText(selected);
                bindingOfflineAccount = false;
                updateProfileDockSummary();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
        offlinePlayerName.setOnFocusChangeListener((v, hasFocus) -> {
            if (!hasFocus && !bindingOfflineAccount) saveOfflinePlayerName();
        });
    }

    private void loadOfflineAccounts() {
        offlineAccounts.clear();
        String raw = prefs.getString(PREF_OFFLINE_ACCOUNTS, "");
        if (!raw.isEmpty()) {
            try {
                JSONArray saved = new JSONArray(raw);
                for (int i = 0; i < saved.length(); i++) {
                    String name = saved.optString(i, "").trim();
                    if (isValidOfflineName(name) && !offlineAccounts.contains(name)) offlineAccounts.add(name);
                }
            } catch (Exception ignored) { }
        }
        String legacy = prefs.getString(PREF_PLAYER, "").trim();
        if (offlineAccounts.isEmpty() && isValidOfflineName(legacy)) offlineAccounts.add(legacy);
        if (offlineAccounts.isEmpty()) offlineAccounts.add("Player");
        String selected = prefs.getString(PREF_SELECTED_OFFLINE_ACCOUNT, legacy);
        if (!offlineAccounts.contains(selected)) selected = offlineAccounts.get(0);
        prefs.edit().putString(PREF_SELECTED_OFFLINE_ACCOUNT, selected)
                .putString(PREF_PLAYER, selected).apply();
        persistOfflineAccounts();
    }

    private boolean isValidOfflineName(String name) {
        return name != null && name.matches("[A-Za-z0-9_]{3,16}");
    }

    private static boolean containsControlCharacters(String value) {
        if (value == null) return true;
        for (int i = 0; i < value.length(); i++) {
            if (Character.isISOControl(value.charAt(i))) return true;
        }
        return false;
    }

    private void persistOfflineAccounts() {
        JSONArray saved = new JSONArray();
        for (String name : offlineAccounts) saved.put(name);
        prefs.edit().putString(PREF_OFFLINE_ACCOUNTS, saved.toString()).apply();
    }

    private void refreshOfflineAccountPicker() {
        if (offlineAccountsPicker == null) return;
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, new ArrayList<>(offlineAccounts));
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        bindingOfflineAccount = true;
        offlineAccountsPicker.setAdapter(adapter);
        String selected = prefs.getString(PREF_SELECTED_OFFLINE_ACCOUNT, offlineAccounts.get(0));
        int index = offlineAccounts.indexOf(selected);
        offlineAccountsPicker.setSelection(Math.max(0, index));
        bindingOfflineAccount = false;
    }


    private void showAddOfflineAccountDialog() {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(0, uiDp(4), 0, uiDp(8));
        form.addView(createV3SectionCard("♙", "حساب Offline جديد",
                "لا يحتاج إلى اتصال أو تسجيل دخول Microsoft."));
        EditText nameInput = new EditText(this);
        nameInput.setSingleLine(true);
        nameInput.setMaxLines(1);
        nameInput.setFilters(new android.text.InputFilter[] {
                new android.text.InputFilter.LengthFilter(16)
        });
        nameInput.setHint("مثال: Steve_2026");
        nameInput.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        nameInput.setTextColor(0xFFF4FBF6);
        nameInput.setHintTextColor(0xFF789382);
        nameInput.setPadding(uiDp(14), uiDp(12), uiDp(14), uiDp(12));
        nameInput.setBackground(v3InputBackground());
        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, uiDp(50));
        inputParams.topMargin = uiDp(12);
        form.addView(nameInput, inputParams);
        final Dialog[] dialogRef = new Dialog[1];
        Button add = createScreenButton("إضافة وتفعيل الحساب", true, v -> {
            String name = nameInput.getText().toString().trim();
            if (!isValidOfflineName(name)) {
                Toast.makeText(this, "الاسم لازم يكون من 3 إلى 16 حرف إنجليزي أو رقم أو _", Toast.LENGTH_LONG).show();
                return;
            }
            if (offlineAccounts.contains(name)) {
                Toast.makeText(this, "الحساب ده موجود بالفعل.", Toast.LENGTH_SHORT).show();
                return;
            }
            offlineAccounts.add(name);
            prefs.edit().putString(PREF_SELECTED_OFFLINE_ACCOUNT, name)
                    .putString(PREF_PLAYER, name).apply();
            persistOfflineAccounts();
            refreshOfflineAccountPicker();
            if (offlinePlayerName != null) offlinePlayerName.setText(name);
            updateProfileDockSummary();
            appendLog("INFO", "تمت إضافة حساب Offline: " + name);
            if (dialogRef[0] != null) dialogRef[0].dismiss();
        });
        LinearLayout.LayoutParams addParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, uiDp(46));
        addParams.topMargin = uiDp(12);
        form.addView(add, addParams);
        dialogRef[0] = showV3Panel("إضافة حساب Offline",
                "اكتب اسمًا من 3 إلى 16 حرفًا إنجليزيًا أو رقمًا أو _.", form);
        nameInput.requestFocus();
    }


    private void confirmDeleteOfflineAccount() {
        String selected = prefs.getString(PREF_SELECTED_OFFLINE_ACCOUNT, "");
        if (offlineAccounts.size() <= 1) {
            Toast.makeText(this, "لازم تسيب حساب Offline واحد على الأقل.", Toast.LENGTH_SHORT).show();
            return;
        }
        showV3ConfirmDialog("حذف حساب Offline",
                "هل تريد حذف الحساب " + selected + " من قائمة اللانشر؟ لن يتم حذف أي ملفات لعبة.",
                "حذف الحساب", () -> {
                    offlineAccounts.remove(selected);
                    String next = offlineAccounts.get(0);
                    prefs.edit().putString(PREF_SELECTED_OFFLINE_ACCOUNT, next)
                            .putString(PREF_PLAYER, next).apply();
                    persistOfflineAccounts();
                    refreshOfflineAccountPicker();
                    if (offlinePlayerName != null) offlinePlayerName.setText(next);
                    updateProfileDockSummary();
                    appendLog("INFO", "تم حذف حساب Offline من القائمة: " + selected);
                });
    }

    private void saveOfflinePlayerName() {
        if (bindingOfflineAccount || offlineAccounts.isEmpty()) return;
        String name = offlinePlayerName.getText().toString().trim();
        String selected = prefs.getString(PREF_SELECTED_OFFLINE_ACCOUNT, offlineAccounts.get(0));
        if (!isValidOfflineName(name)) {
            bindingOfflineAccount = true;
            offlinePlayerName.setText(selected);
            bindingOfflineAccount = false;
            return;
        }
        int index = offlineAccounts.indexOf(selected);
        if (index >= 0 && !selected.equals(name)) {
            if (offlineAccounts.contains(name)) {
                Toast.makeText(this, "الاسم ده مستخدم في حساب تاني.", Toast.LENGTH_SHORT).show();
                offlinePlayerName.setText(selected);
                return;
            }
            offlineAccounts.set(index, name);
            prefs.edit().putString(PREF_SELECTED_OFFLINE_ACCOUNT, name)
                    .putString(PREF_PLAYER, name).apply();
            persistOfflineAccounts();
            refreshOfflineAccountPicker();
            updateProfileDockSummary();
            appendLog("INFO", "تم تحديث اسم حساب Offline إلى " + name);
        } else {
            prefs.edit().putString(PREF_PLAYER, selected).apply();
        }
    }

    // ---------- Actions ----------

    private void setupActions() {
        btnRefresh.setOnClickListener(v -> loadVersions());
        btnPlay.setOnClickListener(v -> playSelected());
        btnInstallFabric.setOnClickListener(v -> installFabricForSelectedVersion());
        btnInstallQuilt.setOnClickListener(v -> installQuiltForSelectedVersion());
        btnManageMods.setOnClickListener(v -> {
            showLauncherPage(PAGE_CONTENT);
            showContentCategory("mods");
        });
        navHome.setOnClickListener(v -> showLauncherPage(PAGE_HOME));
        navContent.setOnClickListener(v -> {
            showLauncherPage(PAGE_CONTENT);
            showContentHub();
        });
        navSettings.setOnClickListener(v -> showLauncherPage(PAGE_SETTINGS));
        if (navAccounts != null) navAccounts.setOnClickListener(v -> {
            selectNavigation(navAccounts);
            showOfflineAccountsDialog();
        });
        if (tvDockProfile != null) tvDockProfile.setOnClickListener(v -> showProfileQuickPicker());
        if (btnDockProfilePicker != null) btnDockProfilePicker.setOnClickListener(v -> showVersionManagerDialog());
        if (btnDockProfileDetails != null) {
            btnDockProfileDetails.setContentDescription("فتح واختيار بروفايل اللعب");
            btnDockProfileDetails.setOnClickListener(v -> showProfileQuickPicker());
        }
        if (btnLobbyPlay != null) btnLobbyPlay.setOnClickListener(v -> playSelected());
        if (btnLobbyDownload != null) btnLobbyDownload.setOnClickListener(v -> playSelected());
        if (btnLobbyProfile != null) btnLobbyProfile.setOnClickListener(v -> showProfileQuickPicker());
        if (btnLobbyVersionPicker != null) btnLobbyVersionPicker.setOnClickListener(v -> showVersionManagerDialog());
        navAccounts.setContentDescription("فتح حسابات Offline والتبديل بينها");
        btnContentHub.setOnClickListener(v -> {
            showLauncherPage(PAGE_CONTENT);
            showContentHub();
        });
        if (btnAddProfile != null) btnAddProfile.setOnClickListener(v -> showCreateProfileDialog());
        selectNavigation(navHome);
        btnDiagnostics.setOnClickListener(v -> runDiagnostics());
        btnInstallJava.setOnClickListener(v -> installSelectedJava());
        btnCheckJava.setOnClickListener(v -> runDiagnostics());
        btnExportLogs.setOnClickListener(v -> chooseLogExport());
        btnClearLogs.setOnClickListener(v -> confirmClearLogs());
        btnShareCrashReport.setOnClickListener(v -> confirmShareCrashReport());
        if (btnSimulateCrash != null) btnSimulateCrash.setOnClickListener(v -> simulateCrashForLogs());
        if (mainScroll != null) {
            mainScroll.getViewTreeObserver().addOnScrollChangedListener(this::onLibraryScrollChanged);
        }
    }


    private int profileAccentColor() {
        String loader = "vanilla";
        try {
            JSONObject metadata = instanceManager.getMetadata(
                    prefs.getString(PREF_INSTANCE_ID, "default"));
            loader = metadata.optString("loader", "vanilla").toLowerCase(Locale.ROOT);
        } catch (Exception ignored) { }
        switch (loader) {
            case "fabric": return 0xFF36E69A;
            case "forge": return 0xFF37C7FF;
            case "neoforge": return 0xFFFF963D;
            case "quilt": return 0xFFB78CFF;
            default: return 0xFF9DB8A5;
        }
    }

    private void updateProfileDockSummary() {
        if (tvDockProfile == null || tvDockAccount == null || prefs == null) return;
        tvDockProfile.setText(currentProfileDisplayName());
        tvDockProfile.setContentDescription("البروفايل الحالي: " + currentProfileDisplayName()
                + ". اضغط للتبديل بين البروفايلات.");
        String account = prefs.getString(PREF_SELECTED_OFFLINE_ACCOUNT, "").trim();
        tvDockAccount.setText(account.isEmpty() || "Player".equalsIgnoreCase(account)
                ? "Offline • لم يتم اختيار اسم لاعب" : "Offline: " + account + "  •  حسابك الحالي");
        tvDockAccount.setTextColor(profileAccentColor());
        boolean realPlayerName = !account.isEmpty() && !"Player".equalsIgnoreCase(account);
        if (tvLobbyPlayerName != null) {
            tvLobbyPlayerName.setText(realPlayerName ? account : "");
            tvLobbyPlayerName.setVisibility(realPlayerName ? View.VISIBLE : View.GONE);
        }
        if (tvLobbyGreeting != null) tvLobbyGreeting.setText("مرحبًا بك في عالمك");
    }

    private void applyLoaderAccent() {
        int accent = profileAccentColor();
        if (btnPlay != null) {
            android.graphics.drawable.GradientDrawable playBackground =
                    new android.graphics.drawable.GradientDrawable(
                            android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                            new int[] {accent, accent});
            playBackground.setCornerRadius(uiDp(17));
            playBackground.setStroke(uiDp(1), 0x66FFFFFF);
            btnPlay.setBackground(playBackground);
            btnPlay.setTextColor(0xFF07150D);
            btnPlay.setText("▶  تشغيل اللعبة");
        }
        if (btnDockProfilePicker != null) btnDockProfilePicker.setTextColor(accent);
        if (btnDockProfileDetails != null) btnDockProfileDetails.setTextColor(accent);
        if (ivLobbyLoader != null) ivLobbyLoader.setImageResource(loaderIconResource(currentProfileLoader()));
        if (tvDockAccount != null) tvDockAccount.setTextColor(accent);
        TextView activeTab = currentPage == PAGE_SETTINGS ? navSettings
                : currentPage == PAGE_CONTENT || currentPage == PAGE_LIBRARY ? navContent : navHome;
        if (activeTab != null) selectNavigation(activeTab);
    }


    private void showOfflineAccountsDialog() {
        if (offlineAccounts.isEmpty()) loadOfflineAccounts();
        String selected = prefs.getString(PREF_SELECTED_OFFLINE_ACCOUNT, "Player");
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, 0, 0, uiDp(6));
        final Dialog[] dialogRef = new Dialog[1];
        for (String name : offlineAccounts) {
            boolean active = name.equals(selected);
            LinearLayout row = createV3SectionCard(active ? "✓" : "♙", name,
                    active ? "الحساب النشط • Offline" : "حساب Offline محفوظ على الجهاز");
            row.setBackground(v3SurfaceBackground(active));
            row.setClickable(true);
            row.setFocusable(true);
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rowParams.bottomMargin = uiDp(8);
            body.addView(row, rowParams);
            row.setOnClickListener(v -> {
                prefs.edit().putString(PREF_SELECTED_OFFLINE_ACCOUNT, name)
                        .putString(PREF_PLAYER, name).apply();
                if (offlinePlayerName != null) offlinePlayerName.setText(name);
                refreshOfflineAccountPicker();
                updateProfileDockSummary();
                appendLog("INFO", "تم اختيار حساب Offline: " + name);
                if (dialogRef[0] != null) dialogRef[0].dismiss();
                Toast.makeText(this, "تم تفعيل حساب " + name, Toast.LENGTH_SHORT).show();
            });
        }
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        Button add = createScreenButton("＋ إضافة حساب", true, v -> {
            if (dialogRef[0] != null) dialogRef[0].dismiss();
            showAddOfflineAccountDialog();
        });
        Button delete = createScreenButton("حذف الحالي", false, v -> {
            if (dialogRef[0] != null) dialogRef[0].dismiss();
            confirmDeleteOfflineAccount();
        });
        LinearLayout.LayoutParams addParams = new LinearLayout.LayoutParams(0, uiDp(46), 1f);
        addParams.leftMargin = uiDp(4);
        addParams.rightMargin = uiDp(4);
        actions.addView(add, addParams);
        LinearLayout.LayoutParams deleteParams = new LinearLayout.LayoutParams(0, uiDp(46), 1f);
        deleteParams.leftMargin = uiDp(4);
        deleteParams.rightMargin = uiDp(4);
        actions.addView(delete, deleteParams);
        body.addView(actions);
        if (offlineAccounts.isEmpty()) {
            body.addView(createV3Caption("أضف حساب Offline لبدء اللعب باسمك."));
        }
        dialogRef[0] = showV3Panel("حسابات Offline",
                "حساباتك المحلية تظل متاحة ويمكن التبديل بينها في أي وقت.", body);
    }

    private Set<String> findInstalledVersionIds(List<MinecraftInstaller.VersionInfo> source) {
        Set<String> installedIds = new HashSet<>();
        if (source == null || source.isEmpty()) return installedIds;
        for (MinecraftInstaller.VersionInfo version : source) {
            if (version == null || version.id == null || version.id.trim().isEmpty()) continue;
            try {
                File json = safeSharedVersionFile(version.id, ".json");
                if (!json.isFile() || json.length() <= 0L) continue;
                String type = version.type == null ? "" : version.type.toLowerCase(Locale.ROOT);
                String id = version.id.toLowerCase(Locale.ROOT);
                boolean loaderVersion = "fabric".equals(type) || "quilt".equals(type)
                        || "forge".equals(type) || "neoforge".equals(type)
                        || id.contains("fabric") || id.contains("quilt")
                        || id.contains("forge") || id.contains("neoforge");
                boolean hasClientJar = safeSharedVersionFile(version.id, ".jar").isFile();
                if (loaderVersion || hasClientJar) installedIds.add(version.id);
            } catch (Exception ignored) { }
        }
        return installedIds;
    }

    private List<MinecraftInstaller.VersionInfo> findInstalledVersions() {
        Set<String> installedIds = findInstalledVersionIds(new ArrayList<>(versions));
        List<MinecraftInstaller.VersionInfo> result = new ArrayList<>();
        for (MinecraftInstaller.VersionInfo version : versions) {
            if (version != null && installedIds.contains(version.id)) result.add(version);
        }
        return result;
    }

    private List<MinecraftInstaller.VersionInfo> versionsOfType(String type, boolean installedOnly) {
        List<MinecraftInstaller.VersionInfo> result = new ArrayList<>();
        Set<String> installedIds = findInstalledVersionIds(new ArrayList<>(versions));
        for (MinecraftInstaller.VersionInfo version : versions) {
            if (version == null || !type.equals(version.type)) continue;
            boolean installed = installedIds.contains(version.id);
            if (installedOnly == installed) result.add(version);
        }
        return result;
    }

    private String versionPickerLabel(MinecraftInstaller.VersionInfo version) {
        if (version == null) return "";
        String label;
        String versionId = version.id;
        switch (version.type == null ? "" : version.type) {
            case "fabric": label = "Fabric"; break;
            case "quilt": label = "Quilt"; break;
            case "forge": label = "Forge"; break;
            case "neoforge": label = "NeoForge"; break;
            case "release": label = "Release"; break;
            case "snapshot": label = "Snapshot"; break;
            case "old_beta": label = "Beta قديم"; break;
            case "old_alpha": label = "Alpha قديم"; break;
            default: label = version.type == null || version.type.isEmpty()
                    ? "Minecraft" : version.type;
        }
        if ("fabric".equals(version.type) || "quilt".equals(version.type)
                || "forge".equals(version.type) || "neoforge".equals(version.type)) {
            try {
                String inherited = readSharedVersionMetadata(version.id)
                        .optString("inheritsFrom", "").trim();
                if (inherited.matches("[A-Za-z0-9._+-]{1,128}")) versionId = inherited;
            } catch (Exception ignored) { }
        }
        return versionId + " • " + label;
    }

    private static final class VersionPickerItem {
        final MinecraftInstaller.VersionInfo version;
        final String label;
        VersionPickerItem(MinecraftInstaller.VersionInfo version, String label) {
            this.version = version;
            this.label = label;
        }
        @Override public String toString() { return label; }
    }

    private ArrayAdapter<VersionPickerItem> versionAutoCompleteAdapter(
            List<MinecraftInstaller.VersionInfo> values) {
        List<VersionPickerItem> items = new ArrayList<>();
        for (MinecraftInstaller.VersionInfo version : values) {
            items.add(new VersionPickerItem(version, versionPickerLabel(version)));
        }
        return new ArrayAdapter<VersionPickerItem>(
                this, android.R.layout.simple_dropdown_item_1line, items) {
            @Override public View getView(int position, View convertView,
                                          android.view.ViewGroup parent) {
                VersionPickerItem item = getItem(position);
                return buildVersionSpinnerRow(item == null ? "" : item.label, false, convertView);
            }
            @Override public View getDropDownView(int position, View convertView,
                                                  android.view.ViewGroup parent) {
                VersionPickerItem item = getItem(position);
                return buildVersionSpinnerRow(item == null ? "" : item.label, true, convertView);
            }
        };
    }

    private ArrayAdapter<String> versionLabelsAdapter(List<MinecraftInstaller.VersionInfo> values) {
        List<String> labels = new ArrayList<>();
        for (MinecraftInstaller.VersionInfo value : values) labels.add(versionPickerLabel(value));
        return new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, labels) {
            @Override public View getView(int position, View convertView, android.view.ViewGroup parent) {
                return buildVersionSpinnerRow(getItem(position), false, convertView);
            }
            @Override public View getDropDownView(int position, View convertView,
                                                  android.view.ViewGroup parent) {
                return buildVersionSpinnerRow(getItem(position), true, convertView);
            }
        };
    }

    private View buildVersionSpinnerRow(String label, boolean dropDown, View recycled) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        row.setPadding(uiDp(9), uiDp(dropDown ? 8 : 4), uiDp(9), uiDp(dropDown ? 8 : 4));
        ImageView icon = new ImageView(this);
        icon.setImageResource(loaderIconResource(label));
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(uiDp(30), uiDp(30));
        iconParams.setMargins(0, 0, uiDp(9), 0);
        row.addView(icon, iconParams);
        TextView text = new TextView(this);
        text.setText(label == null ? "" : label);
        text.setTextColor(0xFFEAF5ED);
        text.setTextSize(12);
        text.setMaxLines(1);
        text.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(text, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    private int loaderIconResource(String label) {
        String value = label == null ? "" : label.toLowerCase(Locale.ROOT);
        if (value.contains("neoforge")) return R.drawable.ic_loader_neoforge;
        if (value.contains("forge")) return R.drawable.ic_loader_forge;
        if (value.contains("quilt")) return R.drawable.ic_loader_quilt;
        if (value.contains("fabric")) return R.drawable.ic_loader_fabric;
        return R.drawable.ic_loader_vanilla;
    }


    // V3 shared visual system for dialogs and internal launcher surfaces.
    private android.graphics.drawable.Drawable v3SurfaceBackground(boolean selected) {
        int[] colors = selected ? new int[] {0xFF183B29, 0xFF10261B}
                : new int[] {0xFF17251C, 0xFF101B14};
        android.graphics.drawable.GradientDrawable shape =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, colors);
        shape.setCornerRadius(uiDp(18));
        shape.setStroke(uiDp(1), selected ? 0xFF69D892 : 0xFF355640);
        return shape;
    }

    private android.graphics.drawable.Drawable v3InputBackground() {
        android.graphics.drawable.GradientDrawable shape =
                new android.graphics.drawable.GradientDrawable();
        shape.setColor(0xFF0C1710);
        shape.setCornerRadius(uiDp(13));
        shape.setStroke(uiDp(1), 0xFF41634B);
        return shape;
    }

    private LinearLayout createV3SectionCard(String glyph, String title, String subtitle) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(uiDp(13), uiDp(12), uiDp(13), uiDp(12));
        card.setBackground(v3SurfaceBackground(false));
        card.setElevation(uiDp(3));
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        TextView icon = new TextView(this);
        icon.setText(glyph);
        icon.setTextColor(0xFFBDF4CE);
        icon.setTextSize(19);
        icon.setGravity(Gravity.CENTER);
        icon.setBackground(v3SurfaceBackground(true));
        header.addView(icon, new LinearLayout.LayoutParams(uiDp(42), uiDp(42)));
        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.setGravity(Gravity.CENTER_VERTICAL);
        labels.setPadding(0, 0, uiDp(11), 0);
        TextView heading = new TextView(this);
        heading.setText(title);
        heading.setTextColor(0xFFF1F8F2);
        heading.setTextSize(13);
        heading.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        TextView detail = new TextView(this);
        detail.setText(subtitle == null ? "" : subtitle);
        detail.setTextColor(0xFF9CB5A3);
        detail.setTextSize(10);
        detail.setMaxLines(2);
        detail.setEllipsize(android.text.TextUtils.TruncateAt.END);
        labels.addView(heading);
        LinearLayout.LayoutParams detailParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        detailParams.topMargin = uiDp(3);
        labels.addView(detail, detailParams);
        header.addView(labels, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(header);
        View separator = new View(this);
        separator.setBackgroundColor(0x343F7653);
        LinearLayout.LayoutParams separatorParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, uiDp(1));
        separatorParams.topMargin = uiDp(10);
        separatorParams.bottomMargin = uiDp(10);
        card.addView(separator);
        return card;
    }

    private TextView createV3Caption(String text) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextColor(0xFF9DB5A4);
        label.setTextSize(10);
        label.setPadding(uiDp(2), uiDp(4), uiDp(2), uiDp(5));
        return label;
    }

    private void styleV3Spinner(Spinner spinner) {
        spinner.setBackground(v3InputBackground());
        spinner.setPadding(uiDp(10), 0, uiDp(10), 0);
        if (android.os.Build.VERSION.SDK_INT >= 16) {
            spinner.setPopupBackgroundDrawable(v3SurfaceBackground(false));
        }
    }

    private void addV3SectionSpace(LinearLayout parent) {
        View gap = new View(this);
        parent.addView(gap, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, uiDp(11)));
    }

    private Dialog showV3Panel(String title, String subtitle, View body) {
        final Dialog dialog = new Dialog(this, R.style.LiteJavaDialogTheme);
        LinearLayout shell = new LinearLayout(this);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setPadding(uiDp(18), uiDp(16), uiDp(18), uiDp(12));
        android.graphics.drawable.GradientDrawable background =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[] {0xF016281D, 0xF00B140F});
        background.setCornerRadius(uiDp(26));
        background.setStroke(uiDp(1), 0xFF4A8B61);
        shell.setBackground(background);
        LinearLayout heading = new LinearLayout(this);
        heading.setOrientation(LinearLayout.HORIZONTAL);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        LinearLayout titleStack = new LinearLayout(this);
        titleStack.setOrientation(LinearLayout.VERTICAL);
        TextView brand = new TextView(this);
        brand.setText("LITEJAVA  /  V3 WORKSPACE");
        brand.setTextColor(0xFF80DFA0);
        brand.setTextSize(8);
        brand.setLetterSpacing(0.16f);
        TextView headingTitle = new TextView(this);
        headingTitle.setText(title == null ? "" : title);
        headingTitle.setTextColor(0xFFF4FBF6);
        headingTitle.setTextSize(20);
        headingTitle.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        TextView headingSubtitle = new TextView(this);
        headingSubtitle.setText(subtitle == null ? "" : subtitle);
        headingSubtitle.setTextColor(0xFF9FB9A8);
        headingSubtitle.setTextSize(10);
        headingSubtitle.setMaxLines(2);
        titleStack.addView(brand);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        titleParams.topMargin = uiDp(3);
        titleStack.addView(headingTitle, titleParams);
        LinearLayout.LayoutParams subtitleParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        subtitleParams.topMargin = uiDp(3);
        titleStack.addView(headingSubtitle, subtitleParams);
        heading.addView(titleStack, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView close = new TextView(this);
        close.setText("×");
        close.setTextColor(0xFFB8E9C8);
        close.setTextSize(25);
        close.setGravity(Gravity.CENTER);
        close.setBackground(v3SurfaceBackground(false));
        close.setOnClickListener(v -> dialog.dismiss());
        LinearLayout.LayoutParams closeParams = new LinearLayout.LayoutParams(uiDp(42), uiDp(42));
        closeParams.leftMargin = uiDp(10);
        heading.addView(close, closeParams);
        shell.addView(heading);
        View divider = new View(this);
        divider.setBackgroundColor(0x554A8B61);
        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, uiDp(1));
        dividerParams.topMargin = uiDp(13);
        dividerParams.bottomMargin = uiDp(4);
        shell.addView(divider);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(false);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setPadding(0, uiDp(8), uiDp(3), uiDp(8));
        if (body.getParent() instanceof android.view.ViewGroup) {
            ((android.view.ViewGroup) body.getParent()).removeView(body);
        }
        scroll.addView(body, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        shell.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        footer.setPadding(0, uiDp(8), 0, 0);
        TextView footerNote = new TextView(this);
        footerNote.setText("MINECRAFT JAVA  •  ANDROID");
        footerNote.setTextColor(0xFF6E927B);
        footerNote.setTextSize(8);
        footer.addView(footerNote, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Button closeButton = createScreenButton("إغلاق", false, v -> dialog.dismiss());
        footer.addView(closeButton, new LinearLayout.LayoutParams(uiDp(112), uiDp(42)));
        shell.addView(footer);
        dialog.setContentView(shell);
        dialog.show();
        android.view.Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(
                    android.graphics.Color.TRANSPARENT));
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            android.view.WindowManager.LayoutParams attrs = window.getAttributes();
            attrs.dimAmount = 0.80f;
            window.setAttributes(attrs);
            int maxWidth = getResources().getDisplayMetrics().widthPixels - uiDp(34);
            int maxHeight = getResources().getDisplayMetrics().heightPixels - uiDp(44);
            window.setLayout(Math.max(uiDp(280), Math.min(maxWidth, uiDp(900))),
                    Math.max(uiDp(340), Math.min(maxHeight, uiDp(740))));
        }
        return dialog;
    }


    private interface V3ChoiceHandler {
        void onSelected(int position);
    }

    private void showV3ChoiceDialog(String title, String subtitle,
                                    List<String> labels, V3ChoiceHandler handler) {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, 0, 0, uiDp(6));
        final Dialog[] ref = new Dialog[1];
        for (int i = 0; i < labels.size(); i++) {
            final int index = i;
            String label = labels.get(i);
            LinearLayout choice = createV3SectionCard("›", label, "اختيار هذا العنصر");
            choice.setClickable(true);
            choice.setFocusable(true);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            params.bottomMargin = uiDp(7);
            body.addView(choice, params);
            choice.setOnClickListener(v -> {
                if (ref[0] != null) ref[0].dismiss();
                if (handler != null) handler.onSelected(index);
            });
        }
        if (labels.isEmpty()) body.addView(createV3Caption("لا توجد عناصر متاحة."));
        ref[0] = showV3Panel(title, subtitle, body);
    }

    private void showV3MessageDialog(String title, String subtitle, String message) {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, 0, 0, uiDp(6));
        TextView content = new TextView(this);
        content.setText(message == null || message.isEmpty() ? "لا توجد نتائج." : message);
        content.setTextColor(0xFFE3F1E7);
        content.setTextSize(11);
        content.setTextIsSelectable(true);
        content.setPadding(uiDp(14), uiDp(12), uiDp(14), uiDp(12));
        content.setBackground(v3InputBackground());
        body.addView(content);
        showV3Panel(title, subtitle, body);
    }

    private Dialog showV3FormPanel(String title, String subtitle, LinearLayout form,
                                   String actionLabel, Runnable action) {
        final Dialog[] ref = new Dialog[1];
        Button submit = createScreenButton(actionLabel, true, v -> {
            if (ref[0] != null) ref[0].dismiss();
            if (action != null) action.run();
        });
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, uiDp(48));
        params.topMargin = uiDp(12);
        form.addView(submit, params);
        ref[0] = showV3Panel(title, subtitle, form);
        return ref[0];
    }

    private void showV3ConfirmDialog(String title, String message,
                                    String positiveLabel, Runnable positiveAction) {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, uiDp(4), 0, uiDp(8));
        body.addView(createV3SectionCard("!", "تأكيد الإجراء", message));
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(0, uiDp(12), 0, 0);
        final Dialog[] ref = new Dialog[1];
        Button cancel = createScreenButton("رجوع", false, v -> {
            if (ref[0] != null) ref[0].dismiss();
        });
        Button accept = createScreenButton(positiveLabel, true, v -> {
            if (ref[0] != null) ref[0].dismiss();
            if (positiveAction != null) positiveAction.run();
        });
        LinearLayout.LayoutParams left = new LinearLayout.LayoutParams(0, uiDp(46), 1f);
        left.leftMargin = uiDp(5);
        left.rightMargin = uiDp(5);
        actions.addView(cancel, left);
        LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(0, uiDp(46), 1f);
        right.leftMargin = uiDp(5);
        right.rightMargin = uiDp(5);
        actions.addView(accept, right);
        body.addView(actions);
        ref[0] = showV3Panel(title, "راجع التفاصيل قبل تنفيذ الإجراء.", body);
    }

    private void showVersionManagerDialog() {
        if (versionManagerLoading) return;
        if (versions.isEmpty()) {
            Toast.makeText(this, "جاري تجهيز قائمة الإصدارات...", Toast.LENGTH_SHORT).show();
            loadVersions();
            return;
        }
        versionManagerLoading = true;
        final List<MinecraftInstaller.VersionInfo> snapshot =
                new ArrayList<>(versions);
        Toast.makeText(this, "جاري قراءة الإصدارات المثبتة...", Toast.LENGTH_SHORT).show();
        executor.execute(() -> {
            final Set<String> installedIds = findInstalledVersionIds(snapshot);
            postToUi(() -> {
                versionManagerLoading = false;
                if (isFinishing() || activityDestroyed) return;
                buildVersionManagerDialog(snapshot, installedIds);
            });
        });
    }


    private void buildVersionManagerDialog(
            List<MinecraftInstaller.VersionInfo> snapshot, Set<String> installedIds) {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(0, 0, 0, uiDp(4));
        List<MinecraftInstaller.VersionInfo> installed = new ArrayList<>();
        List<MinecraftInstaller.VersionInfo> releases = new ArrayList<>();
        List<MinecraftInstaller.VersionInfo> experimental = new ArrayList<>();
        for (MinecraftInstaller.VersionInfo version : snapshot) {
            if (version == null) continue;
            if (installedIds.contains(version.id)) {
                installed.add(version);
            } else if ("release".equals(version.type)) {
                releases.add(version);
            } else if ("snapshot".equals(version.type)
                    || "old_beta".equals(version.type)
                    || "old_alpha".equals(version.type)) {
                experimental.add(version);
            }
        }

        LinearLayout installedCard = createV3SectionCard("✓", "إصدارات على جهازك",
                "اختار نسخة مثبتة بالفعل وربطها بالبروفايل الحالي.");
        Spinner installedSpinner = new Spinner(this);
        styleV3Spinner(installedSpinner);
        installedSpinner.setAdapter(versionLabelsAdapter(installed));
        installedCard.addView(installedSpinner, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, uiDp(50)));
        String activeId = profileString("minecraftVersion", "");
        for (int i = 0; i < installed.size(); i++) {
            if (installed.get(i).id.equals(activeId)) {
                installedSpinner.setSelection(i);
                break;
            }
        }
        Button chooseInstalled = createScreenButton("استخدام الإصدار المثبت", true, v -> {
            int pos = installedSpinner.getSelectedItemPosition();
            if (pos >= 0 && pos < installed.size()) selectInstalledVersionForProfile(installed.get(pos));
            else Toast.makeText(this, "لا توجد نسخة مثبتة للاختيار.", Toast.LENGTH_SHORT).show();
        });
        LinearLayout.LayoutParams installedButtonParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, uiDp(46));
        installedButtonParams.topMargin = uiDp(8);
        installedCard.addView(chooseInstalled, installedButtonParams);
        if (installed.isEmpty()) {
            installedCard.addView(createV3Caption("لم يتم العثور على إصدارات مكتملة محليًا."));
            installedSpinner.setEnabled(false);
            chooseInstalled.setEnabled(false);
            chooseInstalled.setAlpha(0.55f);
        }
        form.addView(installedCard);
        addV3SectionSpace(form);

        LinearLayout releaseCard = createV3SectionCard("◆", "إصدارات مستقرة جديدة",
                "الإصدارات الرسمية مرتبة من الأحدث إلى الأقدم.");
        Spinner releaseSpinner = new Spinner(this);
        styleV3Spinner(releaseSpinner);
        releaseSpinner.setAdapter(versionLabelsAdapter(releases));
        releaseCard.addView(releaseSpinner, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, uiDp(50)));
        Button installRelease = createScreenButton("تنزيل الإصدار المحدد", true, v -> {
            int pos = releaseSpinner.getSelectedItemPosition();
            if (pos >= 0 && pos < releases.size()) installVersionOnly(releases.get(pos), true);
        });
        LinearLayout.LayoutParams releaseButtonParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, uiDp(46));
        releaseButtonParams.topMargin = uiDp(8);
        releaseCard.addView(installRelease, releaseButtonParams);
        form.addView(releaseCard);
        addV3SectionSpace(form);

        LinearLayout experimentalCard = createV3SectionCard("✦", "إصدارات تجريبية",
                "Snapshots وإصدارات Beta وAlpha القديمة.");
        Spinner experimentalSpinner = new Spinner(this);
        styleV3Spinner(experimentalSpinner);
        experimentalSpinner.setAdapter(versionLabelsAdapter(experimental));
        experimentalCard.addView(experimentalSpinner, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, uiDp(50)));
        Button installExperimental = createScreenButton("تنزيل الإصدار التجريبي", false, v -> {
            int pos = experimentalSpinner.getSelectedItemPosition();
            if (pos >= 0 && pos < experimental.size()) installVersionOnly(experimental.get(pos), false);
        });
        LinearLayout.LayoutParams experimentalButtonParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, uiDp(46));
        experimentalButtonParams.topMargin = uiDp(8);
        experimentalCard.addView(installExperimental, experimentalButtonParams);
        form.addView(experimentalCard);
        if (releases.isEmpty()) {
            installRelease.setEnabled(false);
            installRelease.setAlpha(0.55f);
        }
        if (experimental.isEmpty()) {
            installExperimental.setEnabled(false);
            installExperimental.setAlpha(0.55f);
        }
        showV3Panel("إصدارات Minecraft", "إدارة النسخ المحلية وتنزيل الإصدارات الجديدة.", form);
    }

    private void selectInstalledVersionForProfile(MinecraftInstaller.VersionInfo version) {
        if (version == null) return;
        String selectedLoader = "fabric".equals(version.type) ? "fabric"
                : "quilt".equals(version.type) ? "quilt"
                : "forge".equals(version.type) ? "forge"
                : "neoforge".equals(version.type) ? "neoforge" : "vanilla";
        try {
            String profileId = prefs.getString(PREF_INSTANCE_ID, "default");
            JSONObject metadata = instanceManager.getMetadata(profileId);
            instanceManager.updateMetadata(profileId,
                    metadata.optString("name", profileId), version.id,
                    selectedLoader, selectedProfileRamMb());
            saveProfileSetting("minecraftVersion", version.id);
            applySelectedProfileSettingsToUi();
            updateVersionBarDisplay();
            refreshDashboardSummary();
            String message = "تم اختيار " + version.id + " وتحديث نوع الإصدار إلى " + selectedLoader + ".";
            if ("forge".equals(selectedLoader) || "neoforge".equals(selectedLoader)) {
                message += " التشغيل غير متاح حاليًا لهذا اللودر.";
            }
            Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        } catch (Exception error) {
            Toast.makeText(this, "تعذر تحديث البروفايل: " + error.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    private void updateVersionBarDisplay() {
        if (versionPicker == null) return;
        String display = selectedVersionDisplay();
        if (display.isEmpty()) display = profileString("minecraftVersion", "");
        if (display.isEmpty()) display = "اختار إصدار Minecraft";
        versionPicker.setText(display, false);
        updateSelectedLoaderIcon();
    }

    private void installVersionOnly(MinecraftInstaller.VersionInfo version, boolean stableRelease) {
        installVersionOnly(version, stableRelease, null);
    }

    private void installVersionOnly(MinecraftInstaller.VersionInfo version, boolean stableRelease,
                                    Runnable onSuccess) {
        if (version == null || busy) return;
        setBusy(true);
        beginDownloadBar("Minecraft " + version.id, () ->
                installVersionOnly(version, stableRelease, onSuccess));
        appendLog("INFO", "بدء تثبيت إصدار Minecraft " + version.id);
        executor.execute(() -> {
            try {
                MinecraftInstaller installer = new MinecraftInstaller(getApplicationContext(),
                        new MinecraftInstaller.Listener() {
                            @Override public void onProgress(String message) {
                                postToUi(() -> appendLog("INFO", message));
                            }
                            @Override public void onFileProgress(String fileName, int percent) { }
                            @Override public void onDownloadProgress(String fileName, long downloaded, long total) {
                                updateDownloadBar(fileName, downloaded, total);
                            }
                        });
                installer.installVersion(version);
                postToUi(() -> {
                    setBusy(false);
                    completeDownloadBar("تم تثبيت Minecraft " + version.id + ".");
                    if (onSuccess != null) onSuccess.run();
                    Toast.makeText(this, "تم تثبيت " + version.id + " على الجهاز.",
                            Toast.LENGTH_LONG).show();
                    appendLog("INFO", "اكتمل تثبيت " + version.id);
                    loadVersions();
                });
            } catch (Exception error) {
                postToUi(() -> {
                    setBusy(false);
                    failDownloadBar("Minecraft " + version.id, error.getMessage(),
                            () -> installVersionOnly(version, stableRelease, onSuccess));
                    Toast.makeText(this, "فشل تثبيت الإصدار: " + error.getMessage(),
                            Toast.LENGTH_LONG).show();
                    appendLog("ERROR", "Version install failed: " + error.getMessage());
                });
            }
        });
    }


    private void showProfileQuickPicker() {
        if (instanceManager == null) return;
        try {
            List<String> ids = instanceManager.listInstanceIds();
            if (ids.isEmpty()) {
                Toast.makeText(this, "لسه مفيش بروفايلات محفوظة.", Toast.LENGTH_SHORT).show();
                return;
            }
            String selected = prefs.getString(PREF_INSTANCE_ID, "default");
            LinearLayout list = new LinearLayout(this);
            list.setOrientation(LinearLayout.VERTICAL);
            list.setPadding(0, uiDp(2), 0, uiDp(6));
            final Dialog[] dialogRef = new Dialog[1];
            for (String id : ids) {
                JSONObject metadata = instanceManager.getMetadata(id);
                String name = metadata.optString("name", id);
                String version = metadata.optString("minecraftVersion", "بدون إصدار");
                String loader = metadata.optString("loader", "vanilla");
                LinearLayout row = createV3SectionCard(id.equals(selected) ? "✓" : "▣",
                        name, version + "  •  " + loader
                                + (id.equals(selected) ? "  •  البروفايل النشط" : ""));
                row.setBackground(v3SurfaceBackground(id.equals(selected)));
                row.setClickable(true);
                row.setFocusable(true);
                LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                rowParams.bottomMargin = uiDp(8);
                list.addView(row, rowParams);
                row.setOnClickListener(v -> {
                    prefs.edit().putString(PREF_INSTANCE_ID, id).apply();
                    applySelectedProfileSettingsToUi();
                    if (currentPage == PAGE_CONTENT) showContentHub();
                    else if (currentPage == PAGE_LIBRARY) showCosmeticLibrary(CosmeticLibraryManager.SKINS);
                    appendLog("INFO", "تم اختيار البروفايل: " + id);
                    if (dialogRef[0] != null) dialogRef[0].dismiss();
                });
                row.setOnLongClickListener(v -> {
                    prefs.edit().putString(PREF_INSTANCE_ID, id).apply();
                    applySelectedProfileSettingsToUi();
                    if (dialogRef[0] != null) dialogRef[0].dismiss();
                    showProfileIsolationDetails();
                    return true;
                });
            }
            LinearLayout actions = new LinearLayout(this);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            Button importButton = createScreenButton("استيراد ZIP", false, v -> {
                if (dialogRef[0] != null) dialogRef[0].dismiss();
                chooseProfileImport();
            });
            Button createButton = createScreenButton("＋ بروفايل جديد", true, v -> {
                if (dialogRef[0] != null) dialogRef[0].dismiss();
                showCreateProfileDialog();
            });
            LinearLayout.LayoutParams importParams = new LinearLayout.LayoutParams(0, uiDp(46), 1f);
            importParams.leftMargin = uiDp(4);
            importParams.rightMargin = uiDp(4);
            actions.addView(importButton, importParams);
            LinearLayout.LayoutParams createParams = new LinearLayout.LayoutParams(0, uiDp(46), 1f);
            createParams.leftMargin = uiDp(4);
            createParams.rightMargin = uiDp(4);
            actions.addView(createButton, createParams);
            list.addView(actions);
            dialogRef[0] = showV3Panel("بروفايلات اللعب",
                    "كل بروفايل يحتفظ بإصداره وموداته وإعداداته بشكل مستقل.", list);
        } catch (Exception error) {
            Toast.makeText(this, "تعذر عرض البروفايلات: " + error.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }


    private void showInstalledVersionsQuickPicker() {
        List<MinecraftInstaller.VersionInfo> installed = new ArrayList<>();
        for (MinecraftInstaller.VersionInfo version : versions) {
            try {
                File metadataFile = safeSharedVersionFile(version.id, ".json");
                if (!metadataFile.isFile() || metadataFile.length() <= 0L) continue;
                String loaderType = version.type == null ? "" : version.type.toLowerCase(Locale.ROOT);
                boolean loaderProfile = "fabric".equals(loaderType) || "quilt".equals(loaderType)
                        || "forge".equals(loaderType) || "neoforge".equals(loaderType);
                boolean clientJar = safeSharedVersionFile(version.id, ".jar").isFile();
                if (loaderProfile || clientJar) installed.add(version);
            } catch (Exception ignored) { }
        }
        if (installed.isEmpty()) {
            Toast.makeText(this, "مفيش نسخ مكتملة محليًا لسه. حدّث قائمة الإصدارات الأول.",
                    Toast.LENGTH_LONG).show();
            if (versions.isEmpty()) loadVersions();
            return;
        }
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        final Dialog[] dialogRef = new Dialog[1];
        for (MinecraftInstaller.VersionInfo version : installed) {
            String expectedLoader = "fabric".equals(version.type) ? "fabric"
                    : "quilt".equals(version.type) ? "quilt"
                    : "forge".equals(version.type) ? "forge"
                    : "neoforge".equals(version.type) ? "neoforge" : "vanilla";
            String label = version.toString();
            LinearLayout row = createV3SectionCard("▣", label,
                    "اللودر: " + expectedLoader + " • مثبت على الجهاز");
            row.setClickable(true);
            row.setFocusable(true);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            params.bottomMargin = uiDp(8);
            body.addView(row, params);
            row.setOnClickListener(v -> {
                String activeLoader = currentProfileLoader();
                if (!expectedLoader.equals(activeLoader)) {
                    Toast.makeText(this, "النسخة موجودة، لكن لودرها " + expectedLoader
                            + " والبروفايل الحالي " + activeLoader
                            + ". اختار بروفايل بنفس اللودر الأول.",
                            Toast.LENGTH_LONG).show();
                    return;
                }
                versionPicker.setText(label, false);
                saveProfileSetting("minecraftVersion", version.id);
                refreshDashboardSummary();
                if (dialogRef[0] != null) dialogRef[0].dismiss();
                Toast.makeText(this, "تم اختيار " + version.id, Toast.LENGTH_SHORT).show();
            });
        }
        dialogRef[0] = showV3Panel("النسخ المثبتة",
                "اختار نسخة متوافقة مع اللودر المستخدم في البروفايل الحالي.", body);
    }


    private void showCreateProfileDialog() {
        if (instanceManager == null) return;
        if (versions.isEmpty() && !versionsLoading) loadVersions();

        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        int pad = uiDp(18);
        form.setPadding(pad, uiDp(6), pad, 0);

        EditText name = new EditText(this);
        name.setSingleLine(true);
        name.setHint("اسم البروفايل");
        name.setTextColor(0xFFFFFFFF);
        name.setHintTextColor(0xFF829989);
        name.setBackground(v3InputBackground());
        name.setPadding(uiDp(14), uiDp(10), uiDp(14), uiDp(10));
        form.addView(name, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, uiDp(48)));

        final String[] selectedVersionId = {profileString("minecraftVersion", "")};
        TextView installedLabel = new TextView(this);
        installedLabel.setText("الإصدارات المثبتة على الجهاز");
        installedLabel.setTextColor(0xFFB9D4C1);
        installedLabel.setTextSize(12);
        installedLabel.setPadding(0, uiDp(10), 0, uiDp(3));
        form.addView(installedLabel);
        List<MinecraftInstaller.VersionInfo> installed = findInstalledVersions();
        Spinner installedSpinner = new Spinner(this);
        styleV3Spinner(installedSpinner);
        installedSpinner.setAdapter(versionLabelsAdapter(installed));
        form.addView(installedSpinner, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, uiDp(48)));
        for (int i = 0; i < installed.size(); i++) {
            if (installed.get(i).id.equals(selectedVersionId[0])) {
                installedSpinner.setSelection(i);
                break;
            }
        }

        TextView newVersionLabel = new TextView(this);
        newVersionLabel.setText("تثبيت إصدار جديد");
        newVersionLabel.setTextColor(0xFFB9D4C1);
        newVersionLabel.setTextSize(12);
        newVersionLabel.setPadding(0, uiDp(12), 0, uiDp(3));
        form.addView(newVersionLabel);
        List<MinecraftInstaller.VersionInfo> releases = versionsOfType("release", false);
        Spinner releaseSpinner = new Spinner(this);
        styleV3Spinner(releaseSpinner);
        releaseSpinner.setAdapter(versionLabelsAdapter(releases));
        form.addView(releaseSpinner, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, uiDp(48)));

        String[] loaderValues = {"vanilla", "fabric", "forge", "neoforge", "quilt"};
        String[] loaderLabels = {"Vanilla", "Fabric", "Forge", "NeoForge", "Quilt"};
        Spinner loader = new Spinner(this);
        ArrayAdapter<String> loaderAdapter = new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_item, loaderLabels);
        loaderAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        loader.setAdapter(loaderAdapter);
        styleV3Spinner(loader);

        Button installRelease = createScreenButton("تنزيل الإصدار المحدد", true, v -> {
            int pos = releaseSpinner.getSelectedItemPosition();
            if (pos >= 0 && pos < releases.size()) {
                MinecraftInstaller.VersionInfo choice = releases.get(pos);
                installVersionOnly(choice, true, () -> {
                    selectedVersionId[0] = choice.id;
                    loader.setSelection(0);
                });
            }
        });
        form.addView(installRelease);
        addPickerCardGap(form);

        TextView experimentalLabel = new TextView(this);
        experimentalLabel.setText("الإصدارات التجريبية");
        experimentalLabel.setTextColor(0xFFB9D4C1);
        experimentalLabel.setTextSize(12);
        form.addView(experimentalLabel);
        List<MinecraftInstaller.VersionInfo> experimental = new ArrayList<>();
        Set<String> alreadyInstalledIds = findInstalledVersionIds(new ArrayList<>(versions));
        for (MinecraftInstaller.VersionInfo v : versions) {
            if (("snapshot".equals(v.type) || "old_beta".equals(v.type)
                    || "old_alpha".equals(v.type))
                    && !alreadyInstalledIds.contains(v.id)) {
                experimental.add(v);
            }
        }
        Spinner experimentalSpinner = new Spinner(this);
        styleV3Spinner(experimentalSpinner);
        experimentalSpinner.setAdapter(versionLabelsAdapter(experimental));
        form.addView(experimentalSpinner, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, uiDp(48)));
        Button installExperimental = createScreenButton("تنزيل الإصدار التجريبي", false, v -> {
            int pos = experimentalSpinner.getSelectedItemPosition();
            if (pos >= 0 && pos < experimental.size()) {
                MinecraftInstaller.VersionInfo choice = experimental.get(pos);
                installVersionOnly(choice, false, () -> {
                    selectedVersionId[0] = choice.id;
                    loader.setSelection(0);
                });
            }
        });
        form.addView(installExperimental);

        TextView loaderTitle = new TextView(this);
        loaderTitle.setText("نوع الإصدار");
        loaderTitle.setTextColor(0xFFB9D4C1);
        loaderTitle.setTextSize(12);
        loaderTitle.setPadding(0, uiDp(12), 0, uiDp(3));
        form.addView(loaderTitle);
        form.addView(loader, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, uiDp(48)));

        installedSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (position < 0 || position >= installed.size()) return;
                MinecraftInstaller.VersionInfo chosen = installed.get(position);
                selectedVersionId[0] = chosen.id;
                String kind = "fabric".equals(chosen.type) ? "fabric"
                        : "quilt".equals(chosen.type) ? "quilt"
                        : "forge".equals(chosen.type) ? "forge"
                        : "neoforge".equals(chosen.type) ? "neoforge" : "vanilla";
                for (int i = 0; i < loaderValues.length; i++) {
                    if (loaderValues[i].equals(kind)) { loader.setSelection(i); break; }
                }
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });

        TextView pathLabel = new TextView(this);
        pathLabel.setText("مسار العزل المستقل");
        pathLabel.setTextColor(0xFFB9D4C1);
        pathLabel.setTextSize(12);
        pathLabel.setPadding(0, uiDp(10), 0, uiDp(3));
        form.addView(pathLabel);
        TextView pathPreview = new TextView(this);
        pathPreview.setTextDirection(View.TEXT_DIRECTION_LTR);
        pathPreview.setTextColor(0xFF7FE2A5);
        pathPreview.setTextSize(10);
        pathPreview.setPadding(uiDp(10), uiDp(9), uiDp(10), uiDp(9));
        pathPreview.setBackground(v3InputBackground());
        form.addView(pathPreview);
        Runnable updatePath = () -> {
            String raw = name.getText().toString().trim().toLowerCase(Locale.ROOT)
                    .replaceAll("[^a-z0-9._-]+", "-").replaceAll("^-+|-+$", "");
            if (raw.isEmpty()) raw = "profile-new";
            if (!raw.matches("[a-z0-9][a-z0-9._-]{0,63}")) raw = "profile-new";
            pathPreview.setText("LiteJavaLauncher/instances/" + raw + "/.minecraft");
        };
        name.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { updatePath.run(); }
            @Override public void afterTextChanged(Editable s) { }
        });
        updatePath.run();

        TextView note = new TextView(this);
        note.setText("كل بروفايل له مجلدات مستقلة. ظهور Forge أو NeoForge في القائمة لا يعني أن تشغيله مدعوم بعد.");
        note.setTextColor(0xFF8EA997);
        note.setTextSize(10);
        note.setPadding(0, uiDp(8), 0, 0);
        form.addView(note);

        final Dialog[] dialogRef = new Dialog[1];
        Button createProfile = createScreenButton("إنشاء البروفايل", true, v -> {
            if (dialogRef[0] != null) dialogRef[0].dismiss();
                    String displayName = name.getText().toString().trim();
                    String rawId = displayName.toLowerCase(Locale.ROOT)
                            .replaceAll("[^a-z0-9._-]+", "-").replaceAll("^-+|-+$", "");
                    if (rawId.isEmpty()) rawId = "profile-" + System.currentTimeMillis();
                    if (rawId.length() > 64) rawId = rawId.substring(0, 64);
                    final String id = rawId;
                    final String minecraftVersion = selectedVersionId[0] == null ? "" : selectedVersionId[0].trim();
                    final String selectedLoader = loaderValues[Math.max(0,
                            Math.min(loaderValues.length - 1, loader.getSelectedItemPosition()))];
                    if (displayName.isEmpty() || displayName.length() > 80 || containsControlCharacters(displayName)) {
                        Toast.makeText(this, "اكتب اسم بروفايل واضح.", Toast.LENGTH_LONG).show();
                        return;
                    }
                    setBusy(true);
                    final int ram = selectedProfileRamMb();
                    executor.execute(() -> {
                        try {
                            String uniqueId = id;
                            int suffix = 2;
                            while (instanceManager.listInstanceIds().contains(uniqueId)) {
                                String ending = "-" + suffix++;
                                uniqueId = id.substring(0, Math.min(id.length(), 64 - ending.length())) + ending;
                            }
                            final String createdId = uniqueId;
                            instanceManager.createInstance(createdId, displayName,
                                    minecraftVersion, selectedLoader, ram);
                            postToUi(() -> {
                                prefs.edit().putString(PREF_INSTANCE_ID, createdId).apply();
                                applySelectedProfileSettingsToUi();
                                showLauncherPage(PAGE_HOME);
                                appendLog("INFO", "تم إنشاء البروفايل " + createdId);
                                setBusy(false);
                                Toast.makeText(this, "اتعمل البروفايل بمجلدات مستقلة.", Toast.LENGTH_LONG).show();
                            });
                        } catch (Exception error) {
                            postToUi(() -> {
                                setBusy(false);
                                Toast.makeText(this, "فشل إنشاء البروفايل: " + error.getMessage(),
                                        Toast.LENGTH_LONG).show();
                                appendLog("ERROR", "Profile creation failed: " + error);
                            });
                        }
                    });
                
        });
        LinearLayout.LayoutParams createParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, uiDp(48));
        createParams.topMargin = uiDp(12);
        form.addView(createProfile, createParams);
        dialogRef[0] = showV3Panel("إنشاء بروفايل جديد",
                "حدد الإصدار واللودر؛ سيتم إنشاء مجلدات مستقلة للمودات والإعدادات والعوالم.", form);
    }

    private void showProfileIsolationDetails() {
        final String id = prefs.getString(PREF_INSTANCE_ID, "default");
        try {
            JSONObject metadata = instanceManager.getMetadata(id);
            File root = instanceManager.getInstanceRoot(id);
            LinearLayout panel = new LinearLayout(this);
            panel.setOrientation(LinearLayout.VERTICAL);
            int pad = uiDp(16);
            panel.setPadding(pad, uiDp(6), pad, uiDp(4));
            TextView pathTitle = new TextView(this);
            pathTitle.setText("مسار العزل المستقل");
            pathTitle.setTextColor(0xFFB9D4C1);
            pathTitle.setTextSize(12);
            panel.addView(pathTitle);
            TextView pathValue = new TextView(this);
            pathValue.setText(root.getAbsolutePath() + File.separator + ".minecraft");
            pathValue.setTextDirection(View.TEXT_DIRECTION_LTR);
            pathValue.setTextColor(profileAccentColor());
            pathValue.setTextSize(10);
            pathValue.setTextIsSelectable(true);
            pathValue.setPadding(0, uiDp(5), 0, uiDp(9));
            panel.addView(pathValue);

            String[] folders = {"mods", "resourcepacks", "shaderpacks", "config", "saves", "logs", "screenshots", "crash-reports"};
            for (String folder : folders) {
                File directory = profileContentDirectory(id, folder);
                File[] entries = directory.listFiles();
                int count = entries == null ? 0 : entries.length;
                TextView row = new TextView(this);
                row.setText("▣  " + folder + "   •   " + count + " عنصر");
                row.setTextDirection(View.TEXT_DIRECTION_LTR);
                row.setTextColor(0xFFE5F2E9);
                row.setTextSize(11);
                row.setPadding(uiDp(10), uiDp(8), uiDp(10), uiDp(8));
                row.setBackgroundResource(R.drawable.bg_dashboard_tile);
                LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                rowParams.topMargin = uiDp(5);
                panel.addView(row, rowParams);
            }

            final Dialog[] dialogRef = new Dialog[1];
            LinearLayout actions = new LinearLayout(this);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            actions.setPadding(0, uiDp(12), 0, 0);
            Button edit = createScreenButton("تعديل", false, v -> {
                dialogRef[0].dismiss();
                editProfileMetadata(id);
            });
            Button clone = createScreenButton("نسخ", false, v -> {
                dialogRef[0].dismiss();
                promptInstanceName(true, id);
            });
            Button exportJson = createScreenButton("JSON", false, v -> {
                dialogRef[0].dismiss();
                chooseProfileJsonExport(id);
            });
            Button export = createScreenButton("ZIP", false, v -> {
                dialogRef[0].dismiss();
                chooseProfileExport(id);
            });
            Button delete = createScreenButton("حذف", false, v -> {
                dialogRef[0].dismiss();
                confirmDeleteProfile(id);
            });
            delete.setBackgroundResource(R.drawable.bg_dashboard_tile_danger);
            Button[] buttons = {edit, clone, exportJson, export, delete};
            for (Button button : buttons) {
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, uiDp(44), 1f);
                p.leftMargin = uiDp(4);
                p.rightMargin = uiDp(4);
                actions.addView(button, p);
            }
            panel.addView(actions);
            dialogRef[0] = showV3Panel(metadata.optString("name", id) + " • العزل المستقل",
                    "محتويات البروفايل ومساراته مستقلة عن باقي النسخ.", panel);
        } catch (Exception error) {
            Toast.makeText(this, "تعذر فتح تفاصيل العزل: " + error.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    private void showLauncherPage(int page) {
        currentPage = page;
        pageHome.setVisibility(page == PAGE_HOME ? View.VISIBLE : View.GONE);
        pageProfiles.setVisibility(page == PAGE_PROFILES ? View.VISIBLE : View.GONE);
        pageContent.setVisibility(page == PAGE_CONTENT ? View.VISIBLE : View.GONE);
        pageSettings.setVisibility(page == PAGE_SETTINGS ? View.VISIBLE : View.GONE);
        pageLibrary.setVisibility(page == PAGE_LIBRARY ? View.VISIBLE : View.GONE);
        if (profileDock != null) profileDock.setVisibility(View.GONE);
        TextView selected = page == PAGE_HOME || page == PAGE_PROFILES ? navHome
                : page == PAGE_CONTENT || page == PAGE_LIBRARY ? navContent : navSettings;
        selectNavigation(selected);
        if (mainScroll != null) {
            mainScroll.setVerticalScrollBarEnabled(page != PAGE_HOME);
            mainScroll.setBackgroundColor(page == PAGE_HOME ? 0x00000000 : 0xFF080E0B);
            mainScroll.smoothScrollTo(0, 0);
        }

    }


    private void addScreenIntro(LinearLayout parent, String title, String subtitle) {
        if (parent == profileScreenContent) {
            tvProfilesPageTitle.setText(title);
            tvProfilesPageSubtitle.setText(subtitle);
            tvProfilesPageTitle.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        } else if (parent == contentScreenContent) {
            tvContentPageTitle.setText(title);
            tvContentPageSubtitle.setText(subtitle);
            tvContentPageTitle.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        } else if (parent == libraryScreenContent) {
            tvLibraryPageTitle.setText(title);
            tvLibraryPageSubtitle.setText(subtitle);
            tvLibraryPageTitle.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        }
        TextView heading = parent == profileScreenContent ? tvProfilesPageTitle
                : parent == contentScreenContent ? tvContentPageTitle
                : parent == libraryScreenContent ? tvLibraryPageTitle : null;
        TextView detail = parent == profileScreenContent ? tvProfilesPageSubtitle
                : parent == contentScreenContent ? tvContentPageSubtitle
                : parent == libraryScreenContent ? tvLibraryPageSubtitle : null;
        if (heading != null) {
            heading.setTextColor(0xFFF4FBF6);
            heading.setTextSize(25);
            heading.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
            heading.setLetterSpacing(-0.01f);
        }
        if (detail != null) {
            detail.setTextColor(0xFFA9C0B0);
            detail.setTextSize(12);
        }
    }


    private Button createScreenButton(String label, boolean primary, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(12);
        button.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        button.setTextColor(primary ? 0xFF07150D : 0xFFC6E8CF);
        button.setBackgroundResource(primary ? R.drawable.bg_btn_play : R.drawable.bg_btn_secondary);
        button.setMinHeight(uiDp(48));
        button.setPadding(uiDp(10), uiDp(6), uiDp(10), uiDp(6));
        button.setAlpha(busy ? 0.55f : 1.0f);
        button.setOnClickListener(v -> {
            if (busy || listener == null) return;
            listener.onClick(v);
        });
        return button;
    }


    private void selectNavigation(TextView selected) {
        TextView[] tabs = {navHome, navContent, navAccounts, navSettings};
        for (TextView tab : tabs) {
            if (tab == null) continue;
            boolean active = tab == selected;
            if (active) {
                android.graphics.drawable.GradientDrawable activeBg =
                        new android.graphics.drawable.GradientDrawable();
                activeBg.setColor(0x3329A85D);
                activeBg.setCornerRadius(uiDp(15));
                activeBg.setStroke(uiDp(1), 0xAA78DFA0);
                tab.setBackground(activeBg);
            } else {
                tab.setBackground(v3SurfaceBackground(false));
            }
            tab.setTextColor(active ? 0xFFBFF6CE : 0xFF9FB5A5);
            tab.setTypeface(android.graphics.Typeface.DEFAULT,
                    active ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
            tab.setAlpha(active ? 1.0f : 0.92f);
            tab.setSelected(active);
        }
    }


    private MinecraftInstaller createMinecraftInstaller() {
        return createMinecraftInstaller(prefs.getString(PREF_INSTANCE_ID, "default"));
    }

    private MinecraftInstaller createMinecraftInstaller(String logProfileId) {
        return new MinecraftInstaller(getApplicationContext(),
                new MinecraftInstaller.Listener() {
                    @Override public void onProgress(String message) {
                        postToUi(() -> {
                            tvPlayStatus.setText(message);
                            appendLogToProfile("INFO", message, logProfileId);
                        });
                    }
                    @Override public void onFileProgress(String fileName, int percent) { }
                    @Override public void onDownloadProgress(String fileName, long downloaded, long total) {
                        updateDownloadBar(fileName, downloaded, total);
                    }
                });
    }

    /** Offers stable Fabric builds for the currently selected vanilla release. */
    private void installFabricForSelectedVersion() {
        if (!ensureStoragePermissions() || busy || versionsLoading) return;
        MinecraftInstaller.VersionInfo selected = selectedVersion();
        if (selected == null || !"release".equals(selected.type)) {
            Toast.makeText(this, "اختار إصدار Minecraft أصلي من القائمة الأول.", Toast.LENGTH_LONG).show();
            return;
        }
        setBusy(true);
        tvPlayStatus.setText("جارٍ جلب إصدارات Fabric المتوافقة...");
        final String gameVersion = selected.id;
        final String targetInstanceId = prefs.getString(PREF_INSTANCE_ID, "default");
        executor.execute(() -> {
            try {
                FabricInstaller fabric = new FabricInstaller(createMinecraftInstaller(targetInstanceId));
                List<FabricInstaller.LoaderVersion> loaders = fabric.listLoaderVersions(gameVersion);
                postToUi(() -> {
                    setBusy(false);
                    if (loaders.isEmpty()) {
                        Toast.makeText(this, "لا يوجد إصدار Fabric متوافق مع " + gameVersion,
                                Toast.LENGTH_LONG).show();
                        return;
                    }
                    List<String> labels = new ArrayList<>();
                    for (FabricInstaller.LoaderVersion loader : loaders) labels.add(loader.toString());
                    showV3ChoiceDialog("إصدارات Fabric لـ " + gameVersion,
                            "اختار إصدار Fabric المتوافق مع نسخة Minecraft المحددة.", labels,
                            which -> {
                                if (which >= 0 && which < loaders.size()) {
                                    installFabricProfile(gameVersion, loaders.get(which).version,
                                            targetInstanceId);
                                }
                            });
                });
            } catch (Exception error) {
                postToUi(() -> {
                    setBusy(false);
                    tvPlayStatus.setText("تعذر جلب Fabric: " + error.getMessage());
                    Toast.makeText(this, "فشل جلب إصدارات Fabric: " + error.getMessage(),
                            Toast.LENGTH_LONG).show();
                    appendLogToProfile("ERROR", "Fabric versions: " + error, targetInstanceId);
                });
            }
        });
    }


    private void installFabricProfile(String gameVersion, String loaderVersion,
                                      String targetInstanceId) {
        setBusy(true);
        beginDownloadBar("Fabric " + gameVersion,
                () -> installFabricProfile(gameVersion, loaderVersion, targetInstanceId));
        tvPlayStatus.setText("جارٍ تثبيت Fabric لـ Minecraft " + gameVersion + "...");
        executor.execute(() -> {
            try {
                MinecraftInstaller installer = createMinecraftInstaller(targetInstanceId);
                String profileId = new FabricInstaller(installer).install(
                        gameVersion, loaderVersion);
                postToUi(() -> {
                    try {
                        JSONObject targetMetadata = instanceManager.getMetadata(targetInstanceId);
                        instanceManager.updateMetadata(targetInstanceId,
                                targetMetadata.optString("name", targetInstanceId),
                                profileId, "fabric",
                                targetMetadata.optInt("ramMb", RAM_MIN_MB));
                        instanceManager.setProfileSetting(targetInstanceId, "minecraftVersion", profileId);
                    } catch (Exception profileError) {
                        appendLogToProfile("ERROR", "تعذر تحديث بيانات البروفايل " + targetInstanceId
                                + " بعد تثبيت Fabric: " + profileError.getMessage(), targetInstanceId);
                        setBusy(false);
                        failDownloadBar("Fabric " + gameVersion,
                                "الملفات نزلت لكن تعذر تحديث بيانات البروفايل.",
                                () -> installFabricProfile(gameVersion, loaderVersion, targetInstanceId));
                        Toast.makeText(this, "Fabric اتثبت لكن تعذر تحديث البروفايل المستهدف.",
                                Toast.LENGTH_LONG).show();
                        return;
                    }

                    boolean stillSelected = targetInstanceId.equals(
                            prefs.getString(PREF_INSTANCE_ID, "default"));
                    if (stillSelected) {
                        prefs.edit().putString(PREF_MINECRAFT_VERSION, profileId).apply();
                        versionPicker.setText(profileId, false);
                        refreshDashboardSummary();
                        loadVersions();
                    }
                    tvPlayStatus.setText("Fabric جاهز للبروفايل " + targetInstanceId + ": " + profileId);
                    completeDownloadBar("تم تجهيز ملفات Fabric والمكتبات.");
                    appendLogToProfile("INFO", "Fabric profile installed for instance "
                            + targetInstanceId + ": " + profileId, targetInstanceId);
                    setBusy(false);
                    Toast.makeText(this, stillSelected
                                    ? "تم تثبيت Fabric. أضف مودات متوافقة من إدارة المودات."
                                    : "تم تثبيت Fabric للبروفايل الذي بدأت منه العملية.",
                            Toast.LENGTH_LONG).show();
                });
            } catch (Exception error) {
                postToUi(() -> {
                    setBusy(false);
                    failDownloadBar("Fabric " + gameVersion, error.getMessage(),
                            () -> installFabricProfile(gameVersion, loaderVersion, targetInstanceId));
                    tvPlayStatus.setText("فشل تثبيت Fabric: " + error.getMessage());
                    appendLogToProfile("ERROR", "Fabric install failed: " + error, targetInstanceId);
                    Toast.makeText(this, "فشل تثبيت Fabric: " + error.getMessage(),
                            Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    /** Offers compatible Quilt builds for the currently selected vanilla release. */
    private void installQuiltForSelectedVersion() {
        if (!ensureStoragePermissions() || busy || versionsLoading) return;
        MinecraftInstaller.VersionInfo selected = selectedVersion();
        if (selected == null || !"release".equals(selected.type)) {
            Toast.makeText(this, "اختار إصدار Minecraft أصلي من القائمة الأول.", Toast.LENGTH_LONG).show();
            return;
        }
        setBusy(true);
        tvPlayStatus.setText("جارٍ جلب إصدارات Quilt المتوافقة...");
        final String gameVersion = selected.id;
        final String targetInstanceId = prefs.getString(PREF_INSTANCE_ID, "default");
        executor.execute(() -> {
            try {
                QuiltInstaller quilt = new QuiltInstaller(createMinecraftInstaller(targetInstanceId));
                List<QuiltInstaller.LoaderVersion> loaders = quilt.listLoaderVersions(gameVersion);
                postToUi(() -> {
                    setBusy(false);
                    if (loaders.isEmpty()) {
                        Toast.makeText(this, "لا يوجد إصدار Quilt متوافق مع " + gameVersion,
                                Toast.LENGTH_LONG).show();
                        return;
                    }
                    List<String> labels = new ArrayList<>();
                    for (QuiltInstaller.LoaderVersion loader : loaders) labels.add(loader.toString());
                    showV3ChoiceDialog("إصدارات Quilt لـ " + gameVersion,
                            "اختار إصدار Quilt المتوافق مع نسخة Minecraft المحددة.", labels,
                            which -> {
                                if (which >= 0 && which < loaders.size()) {
                                    installQuiltProfile(gameVersion, loaders.get(which).version,
                                            targetInstanceId);
                                }
                            });
                });
            } catch (Exception error) {
                postToUi(() -> {
                    setBusy(false);
                    tvPlayStatus.setText("تعذر جلب Quilt: " + error.getMessage());
                    Toast.makeText(this, "فشل جلب إصدارات Quilt: " + error.getMessage(),
                            Toast.LENGTH_LONG).show();
                    appendLogToProfile("ERROR", "Quilt versions: " + error, targetInstanceId);
                });
            }
        });
    }


    private void installQuiltProfile(String gameVersion, String loaderVersion,
                                     String targetInstanceId) {
        setBusy(true);
        beginDownloadBar("Quilt " + gameVersion,
                () -> installQuiltProfile(gameVersion, loaderVersion, targetInstanceId));
        tvPlayStatus.setText("جارٍ تثبيت Quilt لـ Minecraft " + gameVersion + "...");
        executor.execute(() -> {
            try {
                MinecraftInstaller installer = createMinecraftInstaller(targetInstanceId);
                String profileId = new QuiltInstaller(installer).install(gameVersion, loaderVersion);
                postToUi(() -> {
                    try {
                        JSONObject targetMetadata = instanceManager.getMetadata(targetInstanceId);
                        instanceManager.updateMetadata(targetInstanceId,
                                targetMetadata.optString("name", targetInstanceId),
                                profileId, "quilt",
                                targetMetadata.optInt("ramMb", RAM_MIN_MB));
                        instanceManager.setProfileSetting(targetInstanceId, "minecraftVersion", profileId);
                    } catch (Exception profileError) {
                        appendLogToProfile("ERROR", "تعذر تحديث بيانات البروفايل " + targetInstanceId
                                + " بعد تثبيت Quilt: " + profileError.getMessage(), targetInstanceId);
                        setBusy(false);
                        failDownloadBar("Quilt " + gameVersion,
                                "الملفات نزلت لكن تعذر تحديث بيانات البروفايل.",
                                () -> installQuiltProfile(gameVersion, loaderVersion, targetInstanceId));
                        Toast.makeText(this, "Quilt اتثبت لكن تعذر تحديث البروفايل المستهدف.",
                                Toast.LENGTH_LONG).show();
                        return;
                    }

                    boolean stillSelected = targetInstanceId.equals(
                            prefs.getString(PREF_INSTANCE_ID, "default"));
                    if (stillSelected) {
                        prefs.edit().putString(PREF_MINECRAFT_VERSION, profileId).apply();
                        versionPicker.setText(profileId, false);
                        refreshDashboardSummary();
                        loadVersions();
                    }
                    tvPlayStatus.setText("Quilt جاهز للبروفايل " + targetInstanceId + ": " + profileId);
                    completeDownloadBar("تم تجهيز ملفات Quilt والمكتبات.");
                    appendLogToProfile("INFO", "Quilt profile installed for instance "
                            + targetInstanceId + ": " + profileId, targetInstanceId);
                    setBusy(false);
                    Toast.makeText(this, stillSelected
                                    ? "تم تثبيت Quilt. أضف مودات متوافقة من مركز المحتوى."
                                    : "تم تثبيت Quilt للبروفايل الذي بدأت منه العملية.",
                            Toast.LENGTH_LONG).show();
                });
            } catch (Exception error) {
                postToUi(() -> {
                    setBusy(false);
                    failDownloadBar("Quilt " + gameVersion, error.getMessage(),
                            () -> installQuiltProfile(gameVersion, loaderVersion, targetInstanceId));
                    tvPlayStatus.setText("فشل تثبيت Quilt: " + error.getMessage());
                    appendLogToProfile("ERROR", "Quilt install failed: " + error, targetInstanceId);
                    Toast.makeText(this, "فشل تثبيت Quilt: " + error.getMessage(),
                            Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private String queryDisplayName(Uri uri) {
        try (Cursor cursor = getContentResolver().query(uri,
                new String[] { OpenableColumns.DISPLAY_NAME }, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (index >= 0) return cursor.getString(index);
            }
        } catch (Exception ignored) { }
        return "fabric-mod.jar";
    }

    private int uiDp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }


    private LinearLayout createLauncherPickerCard(String glyph, String title, String subtitle) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        card.setPadding(uiDp(15), uiDp(14), uiDp(15), uiDp(14));
        card.setBackground(v3SurfaceBackground(false));
        card.setElevation(uiDp(3));
        card.setMinimumHeight(uiDp(82));
        card.setClickable(false);
        card.setFocusable(false);
        TextView icon = new TextView(this);
        icon.setText(glyph);
        icon.setTextSize(23);
        icon.setGravity(Gravity.CENTER);
        icon.setTextColor(0xFFD5F5DF);
        icon.setBackground(v3SurfaceBackground(true));
        LinearLayout.LayoutParams iconParams =
                new LinearLayout.LayoutParams(uiDp(48), uiDp(48));
        iconParams.setMargins(0, 0, uiDp(13), 0);
        card.addView(icon, iconParams);
        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.setGravity(Gravity.CENTER_VERTICAL);
        TextView heading = new TextView(this);
        heading.setText(title);
        heading.setTextColor(0xFFF4FBF6);
        heading.setTextSize(14);
        heading.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        TextView detail = new TextView(this);
        detail.setText(subtitle);
        detail.setTextColor(0xFFA5BAAC);
        detail.setTextSize(11);
        detail.setMaxLines(2);
        detail.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams detailParams =
                new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        detailParams.topMargin = uiDp(4);
        labels.addView(heading);
        labels.addView(detail, detailParams);
        card.addView(labels, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        return card;
    }

    private void makeCardActionable(LinearLayout card, String title, String description,
                                    View.OnClickListener listener) {
        if (card == null || listener == null) return;
        String accessibleLabel = title == null ? "" : title.trim();
        if (description != null && !description.trim().isEmpty()) {
            accessibleLabel += ". " + description.trim();
        }
        card.setContentDescription(accessibleLabel);
        card.setClickable(true);
        card.setFocusable(true);
        card.setAlpha(busy ? 0.55f : 1.0f);
        card.setOnClickListener(v -> {
            if (busy) return;
            listener.onClick(v);
        });
    }

    private void addPickerCardGap(LinearLayout parent) {
        parent.addView(new View(this), new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, uiDp(9)));
    }

    // ---------- V2 Content Hub: profile-scoped mods, packs, shaders and worlds ----------

    private void showContentHub() {
        openContentCategory = "";
        openModrinthCategory = "";
        modrinthVersionsOpen = false;
        modrinthActiveQuery = "";
        modrinthRequestSequence++;
        if (contentScreenContent == null) return;
        contentScreenContent.removeAllViews();
        addScreenIntro(contentScreenContent, "اكتشف ورتّب محتواك",
                "اختار نوع المحتوى اللي عايز تديره. كل الملفات بتتحفظ داخل البروفايل الحالي.");
        final String[] types = {"mods", "resourcepacks", "shaderpacks", "saves"};
        final String[] titles = {"المودات", "حزم الموارد", "الشيدرز", "العوالم والخرائط"};
        final String[] subtitles = {
                "إضافات لعب متوافقة مع اللودر الحالي",
                "خامات وأصوات وشكل جديد للعبة",
                "إضاءة ومؤثرات بصرية للعوالم",
                "عوالمك المحفوظة والخرائط الخاصة"
        };
        final String[] glyphs = {"✦", "▧", "☼", "▦"};
        for (int i = 0; i < types.length; i++) {
            final String type = types[i];
            LinearLayout card = createLauncherPickerCard(glyphs[i], titles[i], subtitles[i]);
            makeCardActionable(card, titles[i], subtitles[i],
                    v -> showContentCategory(type));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            params.topMargin = uiDp(9);
            contentScreenContent.addView(card, params);
        }
        LinearLayout fabricCard = createLauncherPickerCard("F", "تثبيت Fabric",
                "إضافة Fabric Loader لإصدار Minecraft المختار.");
        makeCardActionable(fabricCard, "تثبيت Fabric", "لإعداد بروفايل Fabric.",
                v -> installFabricForSelectedVersion());
        LinearLayout.LayoutParams loaderParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        loaderParams.topMargin = uiDp(9);
        contentScreenContent.addView(fabricCard, loaderParams);

        LinearLayout quiltCard = createLauncherPickerCard("Q", "تثبيت Quilt",
                "إضافة Quilt Loader لإصدار Minecraft المختار.");
        makeCardActionable(quiltCard, "تثبيت Quilt", "لإعداد بروفايل Quilt.",
                v -> installQuiltForSelectedVersion());
        LinearLayout.LayoutParams quiltParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        quiltParams.topMargin = uiDp(9);
        contentScreenContent.addView(quiltCard, quiltParams);

        LinearLayout cosmeticsCard = createLauncherPickerCard("✧", "السكنات والكابات",
                "مكتبتك المحلية للسكنات والكابات مع إضافة ملفات PNG يدويًا.");
        makeCardActionable(cosmeticsCard, "السكنات والكابات",
                "إدارة المظاهر المحفوظة بعيدًا عن بروفايلات اللعبة.",
                v -> {
                    showLauncherPage(PAGE_LIBRARY);
                    showCosmeticLibrary(CosmeticLibraryManager.SKINS);
                });
        LinearLayout.LayoutParams cosmeticsParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cosmeticsParams.topMargin = uiDp(9);
        contentScreenContent.addView(cosmeticsCard, cosmeticsParams);
        TextView footer = new TextView(this);
        String profileSummary = "البروفايل الحالي: " + currentProfileDisplayName();
        try {
            String profileId = prefs.getString(PREF_INSTANCE_ID, "default");
            JSONObject metadata = instanceManager.getMetadata(profileId);
            String version = metadata.optString("minecraftVersion", "").trim();
            String loader = currentProfileLoader();
            profileSummary += "  •  Minecraft " + (version.isEmpty() ? "غير محدد" : version)
                    + "  •  " + loader;
        } catch (Exception ignored) { }
        footer.setText(profileSummary);
        footer.setTextColor(0xFF80D99A);
        footer.setTextSize(11);
        footer.setPadding(0, uiDp(14), 0, 0);
        contentScreenContent.addView(footer);
    }

    private File[] listProfileContent(String type, File directory) {
        File[] files = directory.listFiles(file -> {
            if (file == null) return false;
            try {
                if (!file.getAbsoluteFile().equals(file.getCanonicalFile())) return false;
            } catch (IOException error) {
                return false;
            }
            String name = file.getName().toLowerCase(Locale.ROOT);
            if ("saves".equals(type)) return file.isDirectory() && new File(file, "level.dat").isFile();
            if ("mods".equals(type)) return file.isFile()
                    && (name.endsWith(".jar") || name.endsWith(".jar.disabled"));
            return file.isFile() && (name.endsWith(".zip") || name.endsWith(".zip.disabled"));
        });
        if (files == null) return new File[0];
        java.util.Arrays.sort(files, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        return files;
    }

    private void showContentCategory(String type) {
        openContentCategory = type == null ? "" : type;
        openModrinthCategory = "";
        modrinthVersionsOpen = false;
        modrinthActiveQuery = "";
        modrinthRequestSequence++;
        final String profileId = prefs.getString(PREF_INSTANCE_ID, "default");
        try {
            showLauncherPage(PAGE_CONTENT);
            contentScreenContent.removeAllViews();
            File directory = profileContentDirectory(profileId, type);
            if (!directory.isDirectory() && !directory.mkdirs()) {
                throw new IOException("تعذر إنشاء مجلد المحتوى");
            }
            File[] entries = listProfileContent(type, directory);
            addScreenIntro(contentScreenContent, contentTypeLabel(type),
                    "محتوى بروفايل " + currentProfileDisplayName()
                            + " • " + entries.length + " عنصر");

            Button back = createScreenButton("← كل الأقسام", false, v -> showContentHub());
            contentScreenContent.addView(back);
            addPickerCardGap(contentScreenContent);

            boolean supportedModLoader = !"mods".equals(type)
                    || isSupportedModrinthLoader(currentProfileLoader());
            if ("mods".equals(type) && !supportedModLoader) {
                TextView loaderHint = new TextView(this);
                loaderHint.setText("تثبيت المودات متاح مع Fabric وQuilt بس. اللودر الحالي: "
                        + currentProfileLoader() + ".");
                loaderHint.setTextColor(0xFFFFC982);
                loaderHint.setTextSize(12);
                loaderHint.setPadding(uiDp(2), uiDp(8), uiDp(2), uiDp(10));
                contentScreenContent.addView(loaderHint);
                Button installLoader = createScreenButton("الرجوع للرئيسية لتثبيت Fabric أو Quilt",
                        true, v -> showLauncherPage(PAGE_HOME));
                contentScreenContent.addView(installLoader);
                addPickerCardGap(contentScreenContent);
            }
            if (!"saves".equals(type)) {
                Button browse = createScreenButton("تصفح وتنزيل من Modrinth", false,
                        v -> showModrinthBrowser(type));
                if ("mods".equals(type) && !supportedModLoader) {
                    browse.setEnabled(false);
                    browse.setAlpha(0.55f);
                }
                contentScreenContent.addView(browse);
                addPickerCardGap(contentScreenContent);
            }
            Button add = createScreenButton("＋ إضافة من الجهاز", true,
                    v -> openContentPicker(type));
            if ("mods".equals(type) && !supportedModLoader) {
                add.setEnabled(false);
                add.setAlpha(0.55f);
            }
            contentScreenContent.addView(add);
            TextView location = new TextView(this);
            location.setText(directory.getAbsolutePath());
            location.setTextColor(0xFF789382);
            location.setTextSize(10);
            location.setPadding(0, uiDp(10), 0, uiDp(12));
            contentScreenContent.addView(location);

            if (entries.length == 0) {
                contentScreenContent.addView(createLauncherPickerCard(
                        "＋", "المكان لسه فاضي", "اضغط إضافة من الجهاز عشان تبدأ."));
            } else {
                JSONObject contentMetadata = readContentPresentationMetadata(directory);
                for (File entry : entries) {
                    if ("saves".equals(type)) {
                        String detail = "عالم محفوظ";
                        LinearLayout card = createLauncherPickerCard("▣", entry.getName(), detail);
                        makeCardActionable(card, entry.getName(), detail,
                                v -> chooseContentRemoval(type, new File[] {entry}, profileId));
                        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                        params.bottomMargin = uiDp(8);
                        contentScreenContent.addView(card, params);
                    } else {
                        addProfileContentCard(type, entry, profileId, contentMetadata);
                    }
                }
            }
        } catch (Exception error) {
            Toast.makeText(this, "تعذر فتح المحتوى: " + error.getMessage(),
                    Toast.LENGTH_LONG).show();
            showContentHub();
        }
    }

    private File safeSharedVersionFile(String versionId, String extension) throws IOException {
        if (versionId == null || !versionId.matches("[A-Za-z0-9._+-]{1,128}")
                || (!".json".equals(extension) && !".jar".equals(extension))) {
            throw new IOException("معرّف ملف إصدار Minecraft غير صالح.");
        }
        File requestedGameRoot = new File(
                android.os.Environment.getExternalStorageDirectory(), "LiteJavaLauncher/game")
                .getAbsoluteFile();
        File gameRoot = requestedGameRoot.getCanonicalFile();
        if (!requestedGameRoot.equals(gameRoot) || !gameRoot.isDirectory()) {
            throw new IOException("مجلد Minecraft المشترك غير موجود أو غير آمن.");
        }

        File requestedVersions = new File(gameRoot, "versions").getAbsoluteFile();
        File versions = requestedVersions.getCanonicalFile();
        if (!requestedVersions.equals(versions) || versions.getParentFile() == null
                || !versions.getParentFile().equals(gameRoot) || !versions.isDirectory()) {
            throw new IOException("مجلد إصدارات Minecraft غير موجود أو غير آمن.");
        }

        File requestedDirectory = new File(versions, versionId).getAbsoluteFile();
        File versionDirectory = requestedDirectory.getCanonicalFile();
        if (!requestedDirectory.equals(versionDirectory)
                || versionDirectory.getParentFile() == null
                || !versionDirectory.getParentFile().equals(versions)
                || !versionDirectory.isDirectory()) {
            throw new IOException("مجلد إصدار Minecraft غير موجود أو غير آمن.");
        }

        File requestedFile = new File(versionDirectory, versionId + extension).getAbsoluteFile();
        File versionFile = requestedFile.getCanonicalFile();
        if (!requestedFile.equals(versionFile) || versionFile.getParentFile() == null
                || !versionFile.getParentFile().equals(versionDirectory)) {
            throw new IOException("ملف إصدار Minecraft يشير إلى رابط رمزي أو مسار غير آمن.");
        }
        return requestedFile;
    }

    private JSONObject readSharedVersionMetadata(String versionId) throws IOException {
        File metadataFile = safeSharedVersionFile(versionId, ".json");
        if (!metadataFile.isFile() || metadataFile.length() <= 0
                || metadataFile.length() > 4L * 1024L * 1024L) {
            throw new IOException("بيانات إصدار Minecraft غير موجودة أو حجمها غير صالح.");
        }
        StringBuilder json = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(metadataFile), "UTF-8"))) {
            char[] buffer = new char[8192];
            int count;
            while ((count = reader.read(buffer)) != -1) {
                json.append(buffer, 0, count);
                if (json.length() > 4 * 1024 * 1024) {
                    throw new IOException("ملف بيانات إصدار Minecraft أكبر من الحد المسموح.");
                }
            }
        }
        JSONObject metadata;
        try {
            metadata = new JSONObject(json.toString());
        } catch (Exception error) {
            throw new IOException("ملف بيانات إصدار Minecraft غير صالح.", error);
        }
        if (!versionId.equals(metadata.optString("id", ""))) {
            throw new IOException("معرّف ملف الإصدار لا يطابق اسم مجلده.");
        }
        return metadata;
    }

    private boolean hasValidVanillaParent(JSONObject loaderMetadata) {
        if (loaderMetadata == null) return false;
        String parent = loaderMetadata.optString("inheritsFrom", "");
        if (!parent.matches("[A-Za-z0-9._+-]{1,128}")) return false;
        try {
            JSONObject parentMetadata = readSharedVersionMetadata(parent);
            JSONObject downloads = parentMetadata.optJSONObject("downloads");
            JSONObject client = downloads == null ? null : downloads.optJSONObject("client");
            String clientUrl = client == null ? "" : client.optString("url", "");
            // Search/filter only needs a verified vanilla parent descriptor. Its JAR may
            // be fetched later by the launch preparation path.
            return "release".equals(parentMetadata.optString("type", ""))
                    && client != null && clientUrl.startsWith("https://");
        } catch (Exception ignored) {
            return false;
        }
    }

    private String detectInstalledLoader(JSONObject metadata) throws IOException {
        if (metadata == null) return "unknown";
        if (FabricInstaller.isFabricProfile(metadata)) {
            return hasValidVanillaParent(metadata) ? "fabric" : "unknown";
        }
        if (QuiltInstaller.isQuiltProfile(metadata)) {
            return hasValidVanillaParent(metadata) ? "quilt" : "unknown";
        }

        boolean forge = false;
        boolean neoForge = false;
        JSONArray libraries = metadata.optJSONArray("libraries");
        if (libraries != null) {
            for (int i = 0; i < libraries.length(); i++) {
                JSONObject library = libraries.optJSONObject(i);
                String name = library == null ? "" : library.optString("name", "");
                if (name.startsWith("net.neoforged:neoforge:")) neoForge = true;
                if (name.startsWith("net.minecraftforge:forge:")) forge = true;
            }
        }
        String localVersionId = metadata.optString("id", "").toLowerCase(Locale.ROOT);
        if (localVersionId.contains("neoforge")) neoForge = true;
        else if (localVersionId.contains("forge")) forge = true;
        if (neoForge || forge) {
            if (!hasValidVanillaParent(metadata)) return "unknown";
            return neoForge ? "neoforge" : "forge";
        }

        JSONObject downloads = metadata.optJSONObject("downloads");
        String id = metadata.optString("id", "");
        if (isSupportedVanillaVersionType(metadata.optString("type", ""))
                && downloads != null && downloads.has("client")
                && safeSharedVersionFile(id, ".jar").isFile()) {
            return "vanilla";
        }
        return "unknown";
    }

    private String declaredProfileLoader() {
        try {
            String id = prefs.getString(PREF_INSTANCE_ID, "default");
            String declared = instanceManager.getMetadata(id).optString("loader", "vanilla")
                    .trim().toLowerCase(Locale.ROOT);
            if ("vanilla".equals(declared) || "fabric".equals(declared)
                    || "quilt".equals(declared) || "forge".equals(declared)
                    || "neoforge".equals(declared)) return declared;
        } catch (Exception ignored) { }
        return "unknown";
    }

    private boolean isSupportedVanillaVersionType(String type) {
        return "release".equals(type) || "snapshot".equals(type)
                || "old_beta".equals(type) || "old_alpha".equals(type);
    }

    private boolean isPlainMinecraftVersionId(String versionId) {
        if (versionId == null || versionId.isEmpty()) return false;
        if (versionId.matches("\\d+\\.\\d+(?:\\.\\d+)?(?:-(?:pre|rc)\\d+)?")
                || versionId.matches("(?i)\\d{2}w\\d{2}[a-z]")) return true;
        for (MinecraftInstaller.VersionInfo version : versions) {
            if (versionId.equals(version.id) && isSupportedVanillaVersionType(version.type)) {
                return true;
            }
        }
        return false;
    }

    private String currentProfileLoader() {
        String versionId = profileString("minecraftVersion", "");
        String declared = declaredProfileLoader();
        if (!"vanilla".equals(declared) && !"fabric".equals(declared)
                && !"quilt".equals(declared) && !"forge".equals(declared)
                && !"neoforge".equals(declared)) return "unknown";
        if (versionId.isEmpty()) return "vanilla".equals(declared) ? "vanilla" : "unknown";
        try {
            String actual = detectInstalledLoader(readSharedVersionMetadata(versionId));
            if ("unknown".equals(actual) && "vanilla".equals(declared)
                    && isPlainMinecraftVersionId(versionId)) {
                // An interrupted first install may leave valid metadata before its client JAR.
                return "vanilla";
            }
            return actual.equals(declared) ? actual : "unknown";
        } catch (Exception ignored) {
            // A vanilla profile may point at a valid official version selected for first-time
            // installation. Modded profile IDs must always have a verifiable local descriptor.
            return "vanilla".equals(declared) && isPlainMinecraftVersionId(versionId)
                    ? "vanilla" : "unknown";
        }
    }

    private boolean isSupportedModrinthLoader(String loader) {
        // These are the loaders with launcher-owned install and launch preparation paths.
        return "fabric".equals(loader) || "quilt".equals(loader);
    }

    private String selectedMinecraftGameVersion() {
        // AutoCompleteTextView holds a display label, not necessarily the saved version ID.
        String selectedText = versionPicker == null ? "" : versionPicker.getText().toString().trim();
        String selectedId = "";
        if (!selectedText.isEmpty()) {
            for (MinecraftInstaller.VersionInfo version : versions) {
                if (version.toString().equals(selectedText) || version.id.equals(selectedText)) {
                    selectedId = version.id;
                    break;
                }
            }
        }
        if (selectedId.isEmpty()) selectedId = profileString("minecraftVersion", "").trim();
        if (selectedId.isEmpty() && !selectedText.isEmpty()) {
            String candidate = selectedText.split("\\s+[·•]\\s+", 2)[0].trim();
            if (candidate.matches("[A-Za-z0-9._+-]{1,128}")) selectedId = candidate;
        }
        if (selectedId.isEmpty()) return "";
        if (isPlainMinecraftVersionId(selectedId)) return selectedId;
        try {
            JSONObject metadata = readSharedVersionMetadata(selectedId);
            String parent = metadata.optString("inheritsFrom", "").trim();
            // This path is used only to filter remote catalogue results. A Fabric/Quilt
            // profile's inherited ID is enough; installing the parent JAR is a launch task.
            if (isPlainMinecraftVersionId(parent)) return parent;
        } catch (Exception ignored) { }
        return "";
    }

    private String modrinthProjectType(String contentType) {
        if ("mods".equals(contentType)) return "mod";
        if ("resourcepacks".equals(contentType)) return "resourcepack";
        if ("shaderpacks".equals(contentType)) return "shader";
        return "";
    }


    // ---------- Cosmetic library: offline-friendly local PNG collection ----------

    private void showCosmeticLibrary(String category) {
        pauseCosmetic3DViews();
        cosmetic3DViews.clear();
        openCosmeticCatalogType = "";
        cosmeticCatalogNextUrl = "";
        cosmeticCatalogHasMore = false;
        cosmeticCatalogLoading = false;
        cosmeticCatalogRequestSequence++;
        if (libraryScreenContent == null || cosmeticLibraryManager == null) return;
        final String type = CosmeticLibraryManager.SKINS.equals(category)
                ? CosmeticLibraryManager.SKINS : CosmeticLibraryManager.CAPES;
        try {
            libraryScreenContent.removeAllViews();
            List<File> items = cosmeticLibraryManager.list(type);
            String player = prefs.getString(PREF_PLAYER, "").trim();
            if (player.isEmpty()) player = "لسه مفيش اسم لاعب";
            addScreenIntro(libraryScreenContent, "مكتبة المظاهر",
                    "مكتبة محلية مستقلة عن البروفايلات • لاعب Offline: " + player);

            LinearLayout tabs = new LinearLayout(this);
            tabs.setOrientation(LinearLayout.HORIZONTAL);
            Button skins = createScreenButton("السكنات", CosmeticLibraryManager.SKINS.equals(type),
                    v -> showCosmeticLibrary(CosmeticLibraryManager.SKINS));
            Button capes = createScreenButton("الكابات", CosmeticLibraryManager.CAPES.equals(type),
                    v -> showCosmeticLibrary(CosmeticLibraryManager.CAPES));
            tabs.addView(skins, new LinearLayout.LayoutParams(0, uiDp(46), 1f));
            LinearLayout.LayoutParams capeParams = new LinearLayout.LayoutParams(0, uiDp(46), 1f);
            capeParams.leftMargin = uiDp(8);
            tabs.addView(capes, capeParams);
            libraryScreenContent.addView(tabs);
            addPickerCardGap(libraryScreenContent);

            Button online = createScreenButton("تصفح وحمّل من الإنترنت", true,
                    v -> showCosmeticOnlineCatalog(type, ""));
            libraryScreenContent.addView(online);
            addPickerCardGap(libraryScreenContent);

            Button add = createScreenButton(
                    CosmeticLibraryManager.SKINS.equals(type) ? "＋ إضافة سكن PNG" : "＋ إضافة كاب PNG",
                    false, v -> openCosmeticPicker(type));
            libraryScreenContent.addView(add);

            TextView hint = new TextView(this);
            hint.setText(CosmeticLibraryManager.SKINS.equals(type)
                    ? "المقاسات المدعومة: 64×64 أو 64×32 ومضاعفاتها. الحد الأقصى 8 ميجابايت."
                    : "المقاس المدعوم: 64×32 ومضاعفاته. الحد الأقصى 8 ميجابايت.");
            hint.setTextColor(0xFF91AA99);
            hint.setTextSize(11);
            hint.setPadding(0, uiDp(9), 0, uiDp(12));
            libraryScreenContent.addView(hint);

            if (items.isEmpty()) {
                libraryScreenContent.addView(createLauncherPickerCard(
                        CosmeticLibraryManager.SKINS.equals(type) ? "▧" : "✦",
                        "المكتبة لسه فاضية",
                        "اضغط إضافة من الجهاز واختار صورة PNG صالحة."));
                return;
            }

            TextView count = new TextView(this);
            count.setText(items.size() + " عنصر محفوظ");
            count.setTextColor(0xFF80D99A);
            count.setTextSize(12);
            count.setPadding(0, 0, 0, uiDp(8));
            libraryScreenContent.addView(count);

            for (File item : items) {
                addCosmeticLibraryCard(type, item);
            }
        } catch (Exception error) {
            Toast.makeText(this, "تعذر فتح المكتبة: " + error.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    private void addCosmeticLibraryCard(String type, File item) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        card.setPadding(uiDp(10), uiDp(10), uiDp(10), uiDp(10));
        card.setBackgroundResource(R.drawable.bg_picker_card);
        card.setAlpha(busy ? 0.55f : 1.0f);

        String filename = item.getName();
        int suffix = filename.lastIndexOf('-');
        String displayName = suffix > 0 ? filename.substring(0, suffix) : filename;
        boolean cape = CosmeticLibraryManager.CAPES.equals(type);

        Button delete = createScreenButton("حذف", false, v -> confirmCosmeticDelete(type, item));
        delete.setTextColor(0xFFFFB5B5);
        LinearLayout.LayoutParams deleteParams = new LinearLayout.LayoutParams(uiDp(58), uiDp(42));
        deleteParams.setMargins(0, 0, uiDp(6), 0);
        card.addView(delete, deleteParams);

        Button previewButton = createScreenButton("معاينة", true, v -> previewCosmetic(item, type));
        LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(uiDp(70), uiDp(42));
        actionParams.setMargins(0, 0, uiDp(7), 0);
        card.addView(previewButton, actionParams);

        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = new TextView(this);
        name.setText(displayName);
        name.setTextColor(0xFFF1F8F2);
        name.setTextSize(13);
        name.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        name.setMaxLines(2);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        TextView details = new TextView(this);
        details.setText(readableFileSize(item.length()) + " • PNG");
        details.setTextColor(0xFF9FB5A4);
        details.setTextSize(11);
        labels.addView(name);
        LinearLayout.LayoutParams detailParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        detailParams.topMargin = uiDp(5);
        labels.addView(details, detailParams);
        card.addView(labels, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        Bitmap texture = decodeCosmeticPreview(item, 256);
        Cosmetic3DPreviewView model = new Cosmetic3DPreviewView(this, texture, cape);
        cosmetic3DViews.add(model);
        model.setContentDescription(cape ? "معاينة كاب ثلاثية الأبعاد، اسحب للتدوير" :
                "معاينة سكن ثلاثية الأبعاد، اسحب للتدوير");
        LinearLayout.LayoutParams modelParams = new LinearLayout.LayoutParams(uiDp(92), uiDp(108));
        modelParams.setMargins(uiDp(10), 0, 0, 0);
        card.addView(model, modelParams);
        card.setContentDescription(displayName + " • " + (cape ? "كاب" : "سكن"));
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cardParams.bottomMargin = uiDp(8);
        libraryScreenContent.addView(card, cardParams);
    }

    private void confirmCosmeticDelete(String type, File item) {
        showV3ConfirmDialog("حذف العنصر؟",
                "هيتم حذف " + item.getName() + " من مكتبة اللانشر.",
                "حذف", () -> {
                    try {
                        cosmeticLibraryManager.delete(type, item);
                        showCosmeticLibrary(type);
                        Toast.makeText(this, "تم حذف العنصر.", Toast.LENGTH_SHORT).show();
                    } catch (Exception error) {
                        Toast.makeText(this, "تعذر الحذف: " + error.getMessage(),
                                Toast.LENGTH_LONG).show();
                    }
                });
    }


    private void previewCosmetic(File item, String type) {
        Bitmap texture = decodeCosmeticPreview(item, 512);
        if (texture == null) {
            Toast.makeText(this, "تعذر قراءة صورة المظهر.", Toast.LENGTH_LONG).show();
            return;
        }
        showCosmetic3DPreview(item.getName(), texture,
                CosmeticLibraryManager.CAPES.equals(type), type, item);
    }

    private void showCosmetic3DPreview(String title, Bitmap texture, boolean cape,
                                       String localType, File localFile) {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(uiDp(10), uiDp(8), uiDp(10), uiDp(8));
        Cosmetic3DPreviewView preview = new Cosmetic3DPreviewView(this, texture, cape);
        cosmetic3DViews.add(preview);
        panel.addView(preview, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, uiDp(300)));
        TextView hint = new TextView(this);
        hint.setText("اسحب يمين وشمال وفوق وتحت للتدوير • قرّب وبعّد بإصبعين");
        hint.setTextColor(0xFF9FB5A4);
        hint.setTextSize(11);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, uiDp(8), 0, uiDp(4));
        panel.addView(hint);
        final Dialog dialog = showV3Panel(title,
                "معاينة ثلاثية الأبعاد • اسحب للتدوير واستخدم إصبعين للتقريب.", panel);
        dialog.setOnDismissListener(d -> {
            preview.onPause();
            cosmetic3DViews.remove(preview);
        });
        preview.onResume();
    }


    private void showCosmeticItemActions(String type, File item) {
        previewCosmetic(item, type);
    }

    private android.graphics.Bitmap decodeCosmeticPreview(File item, int maxEdge) {
        if (item == null || !item.isFile()) return null;
        android.graphics.BitmapFactory.Options bounds =
                new android.graphics.BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        android.graphics.BitmapFactory.decodeFile(item.getAbsolutePath(), bounds);
        if (bounds.outWidth < 1 || bounds.outHeight < 1) return null;

        int sampleSize = 1;
        while (bounds.outWidth / (sampleSize * 2) >= maxEdge
                && bounds.outHeight / (sampleSize * 2) >= maxEdge) {
            sampleSize *= 2;
        }
        android.graphics.BitmapFactory.Options options =
                new android.graphics.BitmapFactory.Options();
        options.inSampleSize = sampleSize;
        options.inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888;
        return android.graphics.BitmapFactory.decodeFile(item.getAbsolutePath(), options);
    }

    private void previewCosmetic(File item) {
        previewCosmetic(item, CosmeticLibraryManager.SKINS);
    }

    private void openCosmeticPicker(String type) {
        pendingCosmeticType = type;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/png");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(intent, REQ_ADD_COSMETIC);
    }

    private void importCosmetic(Uri uri, String type) throws Exception {
        String displayName = queryDisplayName(uri);
        try (InputStream input = getContentResolver().openInputStream(uri)) {
            if (input == null) throw new IOException("تعذر قراءة الصورة المختارة");
            cosmeticLibraryManager.importPng(type, displayName, input);
        }
    }

    private void showModrinthBrowser(String contentType) {
        showModrinthBrowser(contentType, "");
    }

    private void showModrinthBrowser(String contentType, String initialQuery) {
        if (!"mods".equals(contentType) && !"resourcepacks".equals(contentType)
                && !"shaderpacks".equals(contentType)) return;
        openContentCategory = contentType;
        openModrinthCategory = contentType;
        modrinthVersionsOpen = false;
        modrinthActiveQuery = initialQuery == null ? "" : initialQuery;
        showLauncherPage(PAGE_CONTENT);
        modrinthBrowserProfileId = prefs.getString(PREF_INSTANCE_ID, "default");
        contentScreenContent.removeAllViews();
        String label = contentTypeLabel(contentType);
        addScreenIntro(contentScreenContent, "اكتشف " + label,
                "تصفّح مشاريع Modrinth المتوافقة مع بروفايلك، وثبّت النسخة المناسبة مباشرة.");

        Button back = createScreenButton("← رجوع للمحتوى", false,
                v -> showContentCategory(contentType));
        contentScreenContent.addView(back);
        addPickerCardGap(contentScreenContent);

        String gameVersion = selectedMinecraftGameVersion();
        String loader = currentProfileLoader();
        TextView compatibility = new TextView(this);
        String compatibilityText = "Minecraft " + (gameVersion.isEmpty() ? "غير محدد" : gameVersion);
        if ("mods".equals(contentType)) compatibilityText += "  •  " + loader;
        compatibility.setText("المصدر: Modrinth  •  " + compatibilityText);
        compatibility.setTextColor(0xFF83D99D);
        compatibility.setTextSize(11);
        compatibility.setPadding(uiDp(2), uiDp(3), uiDp(2), uiDp(10));
        contentScreenContent.addView(compatibility);

        EditText queryInput = new EditText(this);
        queryInput.setSingleLine(true);
        queryInput.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        queryInput.setHint("اكتب اسم المود أو الحزمة...");
        queryInput.setText(initialQuery == null ? "" : initialQuery);
        queryInput.setTextColor(0xFFF1F8F2);
        queryInput.setHintTextColor(0xFF819889);
        queryInput.setTextSize(14);
        queryInput.setPadding(uiDp(14), uiDp(10), uiDp(14), uiDp(10));
        queryInput.setBackgroundResource(R.drawable.bg_input_minecraft);
        queryInput.setContentDescription("اكتب اسم المود أو حزمة الموارد أو الشيدر للبحث في Modrinth.");
        queryInput.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        contentScreenContent.addView(queryInput);

        Button searchButton = createScreenButton("بحث في Modrinth", true, null);
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, uiDp(46));
        searchParams.topMargin = uiDp(8);
        contentScreenContent.addView(searchButton, searchParams);

        TextView status = new TextView(this);
        status.setTextColor(0xFF9FB8A5);
        status.setTextSize(12);
        status.setPadding(0, uiDp(10), 0, uiDp(8));
        contentScreenContent.addView(status);
        LinearLayout results = new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        contentScreenContent.addView(results);

        if (gameVersion.isEmpty()) {
            status.setText("اختار إصدار Minecraft من الرئيسية الأول علشان نعرض الملفات المتوافقة.");
            searchButton.setEnabled(false);
            return;
        }
        if ("mods".equals(contentType) && !isSupportedModrinthLoader(loader)) {
            status.setText("مركز المودات بيدعم حاليًا Fabric وQuilt بس. ثبّت واحد منهم من الرئيسية الأول.");
            Button installLoader = createScreenButton("العودة للرئيسية لتثبيت Fabric أو Quilt", true,
                    v -> showLauncherPage(PAGE_HOME));
            contentScreenContent.addView(installLoader);
            searchButton.setEnabled(false);
            return;
        }

        queryInput.setOnEditorActionListener((view, actionId, event) -> {
            if (actionId != android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) return false;
            if (!busy) {
                searchModrinthProjects(contentType,
                        queryInput.getText().toString().trim(), gameVersion, loader, status, results);
            }
            android.view.inputmethod.InputMethodManager keyboard =
                    (android.view.inputmethod.InputMethodManager)
                            getSystemService(INPUT_METHOD_SERVICE);
            if (keyboard != null) keyboard.hideSoftInputFromWindow(queryInput.getWindowToken(), 0);
            return true;
        });
        searchButton.setOnClickListener(v -> {
            if (busy) return;
            searchModrinthProjects(contentType,
                    queryInput.getText().toString().trim(), gameVersion, loader, status, results);
        });
        searchModrinthProjects(contentType, initialQuery, gameVersion, loader, status, results);
    }

    private void searchModrinthProjects(String contentType, String query, String gameVersion,
                                        String loader, TextView status, LinearLayout results) {
        if (busy) return;
        modrinthActiveQuery = query == null ? "" : query;
        modrinthSearchType = contentType;
        modrinthSearchGameVersion = gameVersion;
        modrinthSearchLoader = loader;
        modrinthSearchStatus = status;
        modrinthSearchResults = results;
        modrinthSearchOffset = 0;
        modrinthSearchHasMore = true;
        modrinthSearchLoading = false;
        modrinthRequestSequence++;
        results.removeAllViews();
        status.setText("جاري البحث في Modrinth...");
        loadMoreModrinthProjects();
    }

    private void loadMoreModrinthProjects() {
        if (modrinthSearchLoading || !modrinthSearchHasMore
                || modrinthSearchResults == null || modrinthSearchStatus == null
                || currentPage != PAGE_CONTENT || openModrinthCategory.isEmpty()) return;
        final int request = modrinthRequestSequence;
        final int offset = modrinthSearchOffset;
        final String type = modrinthSearchType;
        final String query = modrinthActiveQuery;
        final String gameVersion = modrinthSearchGameVersion;
        final String loader = modrinthSearchLoader;
        final LinearLayout results = modrinthSearchResults;
        final TextView status = modrinthSearchStatus;
        modrinthSearchLoading = true;
        status.setText(offset == 0 ? "جاري البحث في Modrinth..." : "جاري تحميل المزيد من النتائج...");
        versionExecutor.execute(() -> {
            try {
                JSONArray projects = ModrinthClient.searchProjects(query,
                        modrinthProjectType(type), gameVersion, loader, offset);
                postToUi(() -> {
                    if (request != modrinthRequestSequence || currentPage != PAGE_CONTENT
                            || results != modrinthSearchResults) return;
                    modrinthSearchLoading = false;
                    if (projects.length() == 0) {
                        modrinthSearchHasMore = false;
                        status.setText(offset == 0 ? "ملقيناش نتائج متوافقة. جرّب اسم تاني."
                                : "وصلت لآخر النتائج.");
                        return;
                    }
                    for (int i = 0; i < projects.length(); i++) {
                        JSONObject project = projects.optJSONObject(i);
                        if (project == null) continue;
                        String projectId = project.optString("project_id", "");
                        String title = project.optString("title", "مشروع بدون اسم");
                        String author = project.optString("author", "مؤلف غير معروف");
                        String description = project.optString("description", "");
                        String iconUrl = project.optString("icon_url", "");
                        long downloads = project.optLong("downloads", 0L);
                        String details = author + "  •  " + String.format(Locale.US, "%,d", downloads)
                                + " تنزيل  •  Minecraft " + gameVersion;
                        LinearLayout card = createPreviewPickerCard(title,
                                details + (description.isEmpty() ? "" : "\n" + description),
                                iconUrl, null, type);
                        makeCardActionable(card, title, details,
                                v -> showModrinthVersions(type, projectId, title, iconUrl,
                                        query, gameVersion, loader));
                        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                        params.bottomMargin = uiDp(9);
                        results.addView(card, params);
                    }
                    modrinthSearchOffset += projects.length();
                    modrinthSearchHasMore = projects.length() >= 24;
                    status.setText("تم تحميل " + modrinthSearchOffset
                            + " نتيجة • " + (modrinthSearchHasMore
                            ? "اسحب لأسفل لعرض المزيد" : "وصلت لآخر النتائج"));
                });
            } catch (Exception error) {
                String message = error.getMessage();
                postToUi(() -> {
                    if (request != modrinthRequestSequence || currentPage != PAGE_CONTENT) return;
                    modrinthSearchLoading = false;
                    status.setText("تعذر البحث: " + message);
                    appendLog("ERROR", "Modrinth search failed: " + message);
                });
            }
        });
    }

    private void showModrinthVersions(String contentType, String projectId, String title,
                                      String iconUrl, String query,
                                      String gameVersion, String loader) {
        modrinthVersionsOpen = true;
        modrinthActiveQuery = query == null ? "" : query;
        contentScreenContent.removeAllViews();
        addScreenIntro(contentScreenContent, title, "اختار إصدار متوافق مع Minecraft " + gameVersion
                + ("mods".equals(contentType) ? " • " + loader : ""));
        Button back = createScreenButton("← نتائج البحث", false,
                v -> showModrinthBrowser(contentType, query));
        contentScreenContent.addView(back);
        TextView status = new TextView(this);
        status.setText("جاري جلب الإصدارات المتوافقة...");
        status.setTextColor(0xFF9FB8A5);
        status.setTextSize(12);
        status.setPadding(0, uiDp(12), 0, uiDp(8));
        contentScreenContent.addView(status);
        LinearLayout versionList = new LinearLayout(this);
        versionList.setOrientation(LinearLayout.VERTICAL);
        contentScreenContent.addView(versionList);

        final int request = ++modrinthRequestSequence;
        versionExecutor.execute(() -> {
            try {
                JSONArray versions = ModrinthClient.getCompatibleVersions(projectId,
                        gameVersion, loader, modrinthProjectType(contentType));
                postToUi(() -> {
                    if (request != modrinthRequestSequence || currentPage != PAGE_CONTENT) return;
                    versionList.removeAllViews();
                    if (versions.length() == 0) {
                        status.setText("المشروع ده مفيهوش إصدار متوافق مع إعدادات البروفايل الحالي.");
                        return;
                    }
                    status.setText("الإصدارات المتاحة: " + versions.length());
                    for (int i = 0; i < versions.length(); i++) {
                        JSONObject version = versions.optJSONObject(i);
                        if (version == null) continue;
                        String versionNumber = version.optString("version_number", "نسخة");
                        String channel = version.optString("version_type", "release");
                        JSONArray dependencies = version.optJSONArray("dependencies");
                        int required = countRequiredDependencies(dependencies);
                        String detail = "Minecraft " + gameVersion + "  •  " + channel
                                + (required > 0 ? "  •  " + required + " اعتماد مطلوب" : "");
                        LinearLayout card = createPreviewPickerCard(versionNumber, detail,
                                iconUrl, null, contentType);
                        makeCardActionable(card, versionNumber, detail,
                                v -> confirmModrinthInstall(contentType, title, projectId,
                                        iconUrl, gameVersion, loader, version));
                        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                        params.bottomMargin = uiDp(9);
                        versionList.addView(card, params);
                    }
                });
            } catch (Exception error) {
                postToUi(() -> {
                    if (request != modrinthRequestSequence || currentPage != PAGE_CONTENT) return;
                    status.setText("تعذر جلب الإصدارات: " + error.getMessage());
                    appendLog("ERROR", "Modrinth versions failed: " + error.getMessage());
                });
            }
        });
    }

    private int countRequiredDependencies(JSONArray dependencies) {
        if (dependencies == null) return 0;
        int count = 0;
        for (int i = 0; i < dependencies.length(); i++) {
            JSONObject dependency = dependencies.optJSONObject(i);
            if (dependency != null && "required".equals(dependency.optString("dependency_type"))) count++;
        }
        return count;
    }

    private void confirmModrinthInstall(String contentType, String title, String projectId,
                                        String iconUrl, String gameVersion,
                                        String loader, JSONObject version) {
        String activeProfile = prefs.getString(PREF_INSTANCE_ID, "default");
        if (!activeProfile.equals(modrinthBrowserProfileId)
                || !loader.equals(currentProfileLoader())
                || !gameVersion.equals(selectedMinecraftGameVersion())) {
            Toast.makeText(this, "البروفايل أو توافق اللعبة اتغيّر. اعمل بحث جديد قبل التثبيت.",
                    Toast.LENGTH_LONG).show();
            showContentHub();
            return;
        }
        String versionNumber = version.optString("version_number", "نسخة");
        int dependencies = countRequiredDependencies(version.optJSONArray("dependencies"));
        String message = "هيتم تنزيل " + title + " (" + versionNumber + ") داخل البروفايل الحالي."
                + (dependencies > 0 ? "\nهيتم تنزيل " + dependencies + " اعتماد مطلوب كمان." : "")
                + "\nكل الملفات هتتراجع ببصمتها قبل التثبيت.";
        showV3ConfirmDialog("تأكيد التنزيل", message, "تنزيل وتثبيت",
                () -> downloadModrinthVersion(contentType, title, projectId, iconUrl,
                        gameVersion, loader, version));
    }


    private void downloadModrinthVersion(String contentType, String title, String projectId,
                                        String iconUrl, String gameVersion,
                                        String loader, JSONObject version) {
        if (busy || contentDownloadBusy) return;
        final String targetProfileId = modrinthBrowserProfileId;
        if (targetProfileId.isEmpty()
                || !targetProfileId.equals(prefs.getString(PREF_INSTANCE_ID, "default"))) {
            Toast.makeText(this, "البروفايل اتغيّر. افتح البحث من جديد.", Toast.LENGTH_LONG).show();
            showContentHub();
            return;
        }
        contentDownloadBusy = true;
        setBusy(true);
        beginDownloadBar(title + " • Modrinth", () ->
                downloadModrinthVersion(contentType, title, projectId, iconUrl,
                        gameVersion, loader, version));
        LinearLayout downloadState = new LinearLayout(this);
        downloadState.setOrientation(LinearLayout.HORIZONTAL);
        downloadState.setGravity(Gravity.CENTER_VERTICAL);
        ProgressBar downloadProgress = new ProgressBar(this);
        downloadProgress.setIndeterminate(true);
        downloadProgress.setContentDescription("جاري تنزيل " + title + " والتحقق من ملفاته.");
        LinearLayout.LayoutParams progressParams = new LinearLayout.LayoutParams(
                uiDp(28), uiDp(28));
        progressParams.setMargins(0, 0, uiDp(10), 0);
        downloadState.addView(downloadProgress, progressParams);
        TextView status = new TextView(this);
        status.setText("جاري تنزيل " + title + " والتحقق من الملفات...");
        status.setTextColor(0xFF8AE9AD);
        status.setTextSize(12);
        status.setPadding(0, uiDp(12), 0, uiDp(12));
        downloadState.addView(status, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        contentScreenContent.addView(downloadState);
        appendLogToProfile("INFO", "Starting Modrinth download: " + title, targetProfileId);
        executor.execute(() -> {
            try {
                File directory = profileContentDirectory(targetProfileId, contentType);
                List<String> installed = ModrinthClient.installVersion(
                        version, directory, contentType, loader, gameVersion,
                        (fileName, downloaded, total) -> updateDownloadBar(fileName, downloaded, total));
                try {
                    saveContentPresentationMetadata(targetProfileId, contentType, installed,
                            title, projectId, iconUrl);
                } catch (IOException metadataError) {
                    appendLogToProfile("WARN", "Installed content but could not save thumbnail metadata: "
                            + metadataError.getMessage(), targetProfileId);
                }
                postToUi(() -> {
                    contentDownloadBusy = false;
                    setBusy(false);
                    completeDownloadBar("تم تنزيل وتثبيت ملفات المود والاعتمادات.");
                    appendLogToProfile("INFO", "Installed Modrinth content " + title + ": " + installed,
                            targetProfileId);
                    Toast.makeText(this, "تم تجهيز " + installed.size() + " ملف جديد أو موجود في البروفايل "
                            + targetProfileId + " بنجاح.", Toast.LENGTH_LONG).show();
                    if (targetProfileId.equals(prefs.getString(PREF_INSTANCE_ID, "default"))
                            && currentPage == PAGE_CONTENT) {
                        showContentCategory(contentType);
                    }
                });
            } catch (Exception error) {
                postToUi(() -> {
                    contentDownloadBusy = false;
                    setBusy(false);
                    failDownloadBar(title, error.getMessage(), () ->
                            downloadModrinthVersion(contentType, title, projectId, iconUrl,
                                    gameVersion, loader, version));
                    downloadProgress.setVisibility(View.GONE);
                    status.setText("فشل التنزيل: " + error.getMessage());
                    appendLogToProfile("ERROR", "Modrinth install failed: " + error.getMessage(), targetProfileId);
                    Toast.makeText(this, "فشل تنزيل المحتوى: " + error.getMessage(),
                            Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private String readableFileSize(long bytes) {
        if (bytes < 1024L) return bytes + " B";
        if (bytes < 1024L * 1024L) return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
    }

    private String contentTypeLabel(String type) {
        if ("mods".equals(type)) return "المودات";
        if ("resourcepacks".equals(type)) return "حزم الموارد";
        if ("shaderpacks".equals(type)) return "الشيدرز";
        return "العوالم والخرائط";
    }


    // ---------- Profile content thumbnails and enable/disable controls ----------

    // ---------- Online skins and capes catalogue ----------

    private void showCosmeticOnlineCatalog(String type, String initialQuery) {
        pauseCosmetic3DViews();
        cosmetic3DViews.clear();
        final String category = CosmeticLibraryManager.SKINS.equals(type)
                ? CosmeticLibraryManager.SKINS : CosmeticLibraryManager.CAPES;
        openCosmeticCatalogType = category;
        cosmeticCatalogNextUrl = "";
        cosmeticCatalogHasMore = true;
        cosmeticCatalogLoading = false;
        cosmeticCatalogRequestSequence++;
        showLauncherPage(PAGE_LIBRARY);
        libraryScreenContent.removeAllViews();
        addScreenIntro(libraryScreenContent,
                CosmeticLibraryManager.SKINS.equals(category) ? "تصفح السكنات" : "تصفح الكابات",
                "ابحث في الكتالوج وحمّل الصورة إلى مكتبة LiteJava.");
        Button back = createScreenButton("← رجوع للمكتبة", false, v -> {
            openCosmeticCatalogType = "";
            showCosmeticLibrary(category);
        });
        libraryScreenContent.addView(back);
        addPickerCardGap(libraryScreenContent);

        EditText query = new EditText(this);
        query.setSingleLine(true);
        query.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        query.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        query.setHint(CosmeticLibraryManager.SKINS.equals(category)
                ? "ابحث عن سكن..." : "ابحث عن كاب...");
        query.setText(initialQuery == null ? "" : initialQuery);
        query.setTextColor(0xFFF1F8F2);
        query.setHintTextColor(0xFF819889);
        query.setTextSize(14);
        query.setPadding(uiDp(14), uiDp(10), uiDp(14), uiDp(10));
        query.setBackgroundResource(R.drawable.bg_input_minecraft);
        libraryScreenContent.addView(query);

        Button search = createScreenButton("بحث", true, null);
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, uiDp(44));
        searchParams.topMargin = uiDp(8);
        libraryScreenContent.addView(search, searchParams);

        TextView credit = new TextView(this);
        credit.setText("الكتالوج والصور من Mosaicary • اضغط تنزيل لحفظ PNG في مكتبتك");
        credit.setTextColor(0xFF91AA99);
        credit.setTextSize(10);
        credit.setPadding(0, uiDp(9), 0, uiDp(8));
        credit.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://mosaicary.com/"
                                + (CosmeticLibraryManager.SKINS.equals(category) ? "skins" : "capes"))));
            } catch (Exception ignored) { }
        });
        libraryScreenContent.addView(credit);

        TextView status = new TextView(this);
        status.setTextColor(0xFF9FB8A5);
        status.setTextSize(12);
        status.setPadding(0, uiDp(8), 0, uiDp(8));
        libraryScreenContent.addView(status);
        LinearLayout results = new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        libraryScreenContent.addView(results);

        search.setOnClickListener(v -> searchCosmeticCatalog(category,
                query.getText().toString().trim(), status, results));
        query.setOnEditorActionListener((view, actionId, event) -> {
            if (actionId != android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) return false;
            searchCosmeticCatalog(category, query.getText().toString().trim(), status, results);
            android.view.inputmethod.InputMethodManager keyboard =
                    (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (keyboard != null) keyboard.hideSoftInputFromWindow(query.getWindowToken(), 0);
            return true;
        });
        searchCosmeticCatalog(category, initialQuery, status, results);
    }

    private void searchCosmeticCatalog(String type, String query,
                                       TextView status, LinearLayout results) {
        final String category = CosmeticLibraryManager.SKINS.equals(type)
                ? CosmeticLibraryManager.SKINS : CosmeticLibraryManager.CAPES;
        final int request = ++cosmeticCatalogRequestSequence;
        openCosmeticCatalogType = category;
        cosmeticCatalogResults = results;
        cosmeticCatalogStatus = status;
        cosmeticCatalogNextUrl = "";
        cosmeticCatalogHasMore = true;
        cosmeticCatalogLoading = false;
        results.removeAllViews();
        String endpoint = "https://mosaicary.com/api/"
                + (CosmeticLibraryManager.SKINS.equals(category) ? "skins" : "capes")
                + "?per=48&" + (CosmeticLibraryManager.SKINS.equals(category)
                        ? "size=64&sort=popular" : "sort=quality&source=all");
        try {
            if (query != null && !query.trim().isEmpty()) {
                endpoint += "&q=" + URLEncoder.encode(query.trim(), "UTF-8");
            }
        } catch (Exception error) {
            status.setText("كلمة البحث غير صالحة.");
            return;
        }
        status.setText("جاري جلب النتائج...");
        loadCosmeticCatalogPage(endpoint, false, request);
    }

    private void loadNextCosmeticCatalogPage() {
        if (cosmeticCatalogLoading || !cosmeticCatalogHasMore
                || cosmeticCatalogNextUrl.isEmpty() || cosmeticCatalogResults == null
                || cosmeticCatalogStatus == null || currentPage != PAGE_LIBRARY
                || openCosmeticCatalogType.isEmpty()) return;
        loadCosmeticCatalogPage(cosmeticCatalogNextUrl, true, cosmeticCatalogRequestSequence);
    }

    private void loadCosmeticCatalogPage(String endpoint, boolean append, int request) {
        final String category = openCosmeticCatalogType;
        if (!isSafeCosmeticCatalogPageUrl(endpoint, category)) {
            cosmeticCatalogHasMore = false;
            cosmeticCatalogStatus.setText("رابط صفحة الكتالوج غير آمن.");
            return;
        }
        final LinearLayout results = cosmeticCatalogResults;
        final TextView status = cosmeticCatalogStatus;
        cosmeticCatalogLoading = true;
        status.setText(append ? "جاري تحميل المزيد..." : "جاري جلب النتائج...");
        imageExecutor.execute(() -> {
            HttpURLConnection connection = null;
            try {
                URL url = new URL(endpoint);
                connection = (HttpURLConnection) url.openConnection();
                connection.setConnectTimeout(12000);
                connection.setReadTimeout(20000);
                connection.setInstanceFollowRedirects(false);
                connection.setRequestProperty("User-Agent",
                        "LiteJavaLauncher/2.0 (+https://github.com/yusefzamn/LiteJavaLauncher)");
                connection.setRequestProperty("Accept", "application/json");
                int code = connection.getResponseCode();
                if (code != HttpURLConnection.HTTP_OK
                        || !"mosaicary.com".equalsIgnoreCase(connection.getURL().getHost())) {
                    throw new IOException("تعذر الوصول إلى كتالوج Mosaicary (HTTP " + code + ").");
                }
                JSONObject root = new JSONObject(readHttpText(connection.getInputStream(), 4 * 1024 * 1024));
                JSONArray items = root.optJSONArray(
                        CosmeticLibraryManager.SKINS.equals(category) ? "skins" : "capes");
                String next = root.optString("next", "");
                if (next.equals("null")) next = "";
                final String nextPageUrl = next;
                postToUi(() -> {
                    if (request != cosmeticCatalogRequestSequence || currentPage != PAGE_LIBRARY
                            || !category.equals(openCosmeticCatalogType)
                            || results != cosmeticCatalogResults) return;
                    cosmeticCatalogLoading = false;
                    if (!append) results.removeAllViews();
                    if (items == null || items.length() == 0) {
                        cosmeticCatalogNextUrl = "";
                        cosmeticCatalogHasMore = false;
                        status.setText(append ? "وصلت لآخر النتائج." : "مفيش نتائج مطابقة.");
                        return;
                    }
                    for (int i = 0; i < items.length(); i++) {
                        JSONObject item = items.optJSONObject(i);
                        if (item == null) continue;
                        String id = item.optString("id", "");
                        String name = item.optString("name", "بدون اسم");
                        String by = item.optString("by", "");
                        String picture = item.optString("picture", "");
                        String png = item.optString("png", "");
                        if (!id.matches("[A-Za-z0-9]{8,16}")
                                && !id.matches("[a-z0-9]+(?:-[a-z0-9]+)*")) continue;
                        String detail = by.isEmpty() ? "Mosaicary" : "بواسطة " + by;
                        LinearLayout row = new LinearLayout(this);
                        row.setOrientation(LinearLayout.HORIZONTAL);
                        row.setGravity(Gravity.CENTER_VERTICAL);
                        row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
                        row.setPadding(uiDp(10), uiDp(8), uiDp(10), uiDp(8));
                        row.setBackgroundResource(R.drawable.bg_picker_card);

                        Button download = createScreenButton("تنزيل", true,
                                v -> downloadCosmeticFromCatalog(category, name, png, id));
                        LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(
                                uiDp(76), uiDp(42));
                        actionParams.setMargins(0, 0, uiDp(8), 0);
                        row.addView(download, actionParams);

                        LinearLayout labels = new LinearLayout(this);
                        labels.setOrientation(LinearLayout.VERTICAL);
                        TextView title = new TextView(this);
                        title.setText(name);
                        title.setTextColor(0xFFF1F8F2);
                        title.setTextSize(12);
                        title.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
                        title.setMaxLines(2);
                        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
                        TextView subtitle = new TextView(this);
                        subtitle.setText(detail);
                        subtitle.setTextColor(0xFF9FB5A4);
                        subtitle.setTextSize(10);
                        labels.addView(title);
                        labels.addView(subtitle);
                        row.addView(labels, new LinearLayout.LayoutParams(0,
                                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

                        ImageView image = new ImageView(this);
                        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
                        image.setBackgroundResource(R.drawable.bg_input_minecraft);
                        LinearLayout.LayoutParams imageParams =
                                new LinearLayout.LayoutParams(uiDp(60), uiDp(60));
                        imageParams.setMargins(uiDp(10), 0, 0, 0);
                        row.addView(image, imageParams);
                        bindContentThumbnail(image, picture, null, category);
                        row.setContentDescription(name + " • اضغط للمعاينة ثلاثية الأبعاد، أو استخدم زر التنزيل.");
                        row.setOnClickListener(v -> previewCosmeticFromCatalog(name, png, category, id));
                        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                        rowParams.bottomMargin = uiDp(8);
                        results.addView(row, rowParams);
                    }
                    cosmeticCatalogNextUrl = nextPageUrl;
                    cosmeticCatalogHasMore = !nextPageUrl.isEmpty()
                            && isSafeCosmeticCatalogPageUrl(nextPageUrl, category);
                    status.setText("النتائج: " + root.optInt("total", results.getChildCount())
                            + " • تم تحميل " + results.getChildCount()
                            + (cosmeticCatalogHasMore ? " • اسحب لأسفل لعرض المزيد" : " • وصلنا لآخر النتائج"));
                });
            } catch (Exception error) {
                String message = error.getMessage();
                postToUi(() -> {
                    if (request != cosmeticCatalogRequestSequence || currentPage != PAGE_LIBRARY
                            || !category.equals(openCosmeticCatalogType)) return;
                    cosmeticCatalogLoading = false;
                    status.setText("تعذر تحميل الكتالوج: " + message);
                });
            } finally {
                if (connection != null) connection.disconnect();
            }
        });
    }

    private boolean isSafeCosmeticCatalogPageUrl(String value, String category) {
        if (value == null || value.trim().isEmpty()) return false;
        try {
            URL url = new URL(value.trim());
            if (!"https".equalsIgnoreCase(url.getProtocol())
                    || !"mosaicary.com".equalsIgnoreCase(url.getHost())) return false;
            String expected = "/api/" + (CosmeticLibraryManager.SKINS.equals(category) ? "skins" : "capes");
            return expected.equals(url.getPath());
        } catch (Exception ignored) {
            return false;
        }
    }

    private void onLibraryScrollChanged() {
        if (mainScroll == null || mainScroll.getChildCount() == 0) return;
        View child = mainScroll.getChildAt(0);
        int remaining = child.getHeight() - (mainScroll.getScrollY() + mainScroll.getHeight());
        if (remaining > uiDp(220)) return;
        if (currentPage == PAGE_LIBRARY && !openCosmeticCatalogType.isEmpty()) {
            loadNextCosmeticCatalogPage();
        } else if (currentPage == PAGE_CONTENT && !openModrinthCategory.isEmpty()
                && !modrinthVersionsOpen) {
            loadMoreModrinthProjects();
        }
    }

    private void downloadCosmeticFromCatalog(String type, String name, String pngUrl, String id) {
        if (busy) return;
        final String category = CosmeticLibraryManager.SKINS.equals(type)
                ? CosmeticLibraryManager.SKINS : CosmeticLibraryManager.CAPES;
        final String safeDownloadUrl = normalizeCosmeticDownloadUrl(pngUrl, category, id);
        if (safeDownloadUrl.isEmpty()) {
            Toast.makeText(this, "رابط الصورة غير صالح أو غير موثوق.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        setBusy(true);
        executor.execute(() -> {
            HttpURLConnection connection = null;
            try {
                URL url = new URL(safeDownloadUrl);
                connection = (HttpURLConnection) url.openConnection();
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(25000);
                connection.setInstanceFollowRedirects(true);
                connection.setRequestProperty("User-Agent",
                        "LiteJavaLauncher/2.0 (+https://github.com/yusefzamn/LiteJavaLauncher)");
                int code = connection.getResponseCode();
                String finalUrl = connection.getURL().toString();
                if (code != HttpURLConnection.HTTP_OK
                        || normalizeCosmeticDownloadUrl(finalUrl, category, id).isEmpty()) {
                    throw new IOException("فشل تنزيل الصورة من المصدر.");
                }
                int length = connection.getContentLength();
                if (length > 8 * 1024 * 1024) throw new IOException("الصورة أكبر من 8 ميجابايت.");
                try (InputStream input = connection.getInputStream()) {
                    cosmeticLibraryManager.importPng(category, name + "-" + id, input);
                }
                postToUi(() -> {
                    setBusy(false);
                    openCosmeticCatalogType = "";
                    showCosmeticLibrary(category);
                    Toast.makeText(this, "تم تنزيل الصورة وإضافتها للمكتبة.",
                            Toast.LENGTH_LONG).show();
                });
            } catch (Exception error) {
                String message = error.getMessage();
                postToUi(() -> {
                    setBusy(false);
                    Toast.makeText(this, "فشل تنزيل الصورة: " + message,
                            Toast.LENGTH_LONG).show();
                });
            } finally {
                if (connection != null) connection.disconnect();
            }
        });
    }

    private void previewCosmeticFromCatalog(String title, String pngUrl, String type, String id) {
        String fileUrl = normalizeCosmeticDownloadUrl(pngUrl, type, id);
        if (fileUrl.isEmpty()) {
            Toast.makeText(this, "رابط المعاينة غير صالح.", Toast.LENGTH_LONG).show();
            return;
        }
        String viewUrl = fileUrl + (fileUrl.contains("?") ? "&" : "?") + "for=view";
        imageExecutor.execute(() -> {
            Bitmap texture = downloadThumbnailBitmap(viewUrl, 512);
            postToUi(() -> {
                if (texture == null) {
                    Toast.makeText(this, "تعذر تحميل صورة المعاينة ثلاثية الأبعاد.",
                            Toast.LENGTH_LONG).show();
                    return;
                }
                showCosmetic3DPreview(title, texture,
                        CosmeticLibraryManager.CAPES.equals(type), type, null);
            });
        });
    }

    private String normalizeCosmeticDownloadUrl(String value, String type, String id) {
        if (value == null || value.trim().isEmpty()) return "";
        try {
            URL url = new URL(value.trim());
            if (!"https".equalsIgnoreCase(url.getProtocol())) return "";
            String host = url.getHost().toLowerCase(Locale.ROOT);
            boolean allowed = "mosaicary.com".equals(host)
                    || "textures.minecraft.net".equals(host);
            if (!allowed) return "";
            String path = url.getPath();
            if ("mosaicary.com".equals(host)) {
                String requiredPrefix = "/api/"
                        + (CosmeticLibraryManager.SKINS.equals(type) ? "skins/" : "capes/");
                if (!path.startsWith(requiredPrefix) || !path.endsWith(".png")) return "";
            }
            return url.toString();
        } catch (Exception ignored) {
            return "";
        }
    }

    private String readHttpText(InputStream input, int maxBytes) throws IOException {
        try (InputStream in = input; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int total = 0;
            int count;
            while ((count = in.read(buffer)) != -1) {
                total += count;
                if (total > maxBytes) throw new IOException("استجابة الكتالوج أكبر من الحد.");
                output.write(buffer, 0, count);
            }
            return output.toString("UTF-8");
        }
    }

    private String contentEntryKey(File entry) {
        if (entry == null) return "";
        String name = entry.getName();
        return name.endsWith(".disabled")
                ? name.substring(0, name.length() - ".disabled".length()) : name;
    }

    private JSONObject readContentPresentationMetadata(File directory) {
        try {
            File requested = new File(directory, ".litejava-content-metadata.json").getAbsoluteFile();
            File metadataFile = requested.getCanonicalFile();
            if (!requested.equals(metadataFile) || !directory.getCanonicalFile().equals(metadataFile.getParentFile())
                    || !metadataFile.isFile() || metadataFile.length() > 1024L * 1024L) {
                return new JSONObject();
            }
            byte[] bytes = new byte[(int) metadataFile.length()];
            try (InputStream input = new FileInputStream(metadataFile)) {
                int offset = 0;
                while (offset < bytes.length) {
                    int count = input.read(bytes, offset, bytes.length - offset);
                    if (count < 0) return new JSONObject();
                    offset += count;
                }
            }
            return new JSONObject(new String(bytes, "UTF-8"));
        } catch (Exception ignored) {
            return new JSONObject();
        }
    }

    private void writeContentPresentationMetadata(File directory, JSONObject root) throws IOException {
        File requested = new File(directory, ".litejava-content-metadata.json").getAbsoluteFile();
        File target = requested.getCanonicalFile();
        File temporary = new File(directory, ".litejava-content-metadata.tmp").getAbsoluteFile();
        if (!requested.equals(target) || !directory.getCanonicalFile().equals(target.getParentFile())
                || !temporary.equals(temporary.getCanonicalFile())) {
            throw new IOException("مسار بيانات صور المحتوى غير آمن.");
        }
        final byte[] bytes;
        try {
            bytes = (root.toString(2) + "\n").getBytes("UTF-8");
        } catch (org.json.JSONException serializationError) {
            throw new IOException("تعذر تجهيز بيانات صور المحتوى للحفظ.", serializationError);
        }
        try (FileOutputStream output = new FileOutputStream(temporary, false)) {
            output.write(bytes);
            output.flush();
            output.getFD().sync();
        }
        try {
            if (!directory.equals(directory.getCanonicalFile())
                    || !temporary.equals(temporary.getCanonicalFile())
                    || !target.equals(target.getCanonicalFile())) {
                throw new IOException("تغير مسار بيانات صور المحتوى.");
            }
            android.system.Os.rename(temporary.getAbsolutePath(), target.getAbsolutePath());
        } catch (android.system.ErrnoException error) {
            temporary.delete();
            throw new IOException("تعذر حفظ بيانات صور المحتوى.", error);
        } catch (IOException error) {
            temporary.delete();
            throw error;
        }
    }

    private void saveContentPresentationMetadata(String profileId, String type,
                                                 List<String> filenames, String title,
                                                 String projectId, String iconUrl) throws IOException {
        File directory = profileContentDirectory(profileId, type);
        JSONObject root = readContentPresentationMetadata(directory);
        JSONObject files = root.optJSONObject("files");
        if (files == null) files = new JSONObject();
        JSONObject metadata = new JSONObject();
        try {
            metadata.put("title", title == null ? "" : title);
            metadata.put("projectId", projectId == null ? "" : projectId);
            metadata.put("iconUrl", normalizeThumbnailUrl(iconUrl));
            metadata.put("source", "modrinth");
            for (String filename : filenames) {
                if (filename == null || filename.isEmpty()
                        || filename.contains("/") || filename.contains("\\")) continue;
                String key = filename.endsWith(".disabled")
                        ? filename.substring(0, filename.length() - ".disabled".length()) : filename;
                files.put(key, metadata);
            }
            root.put("schema", 1);
            root.put("files", files);
        } catch (org.json.JSONException error) {
            throw new IOException("تعذر تجهيز بيانات صورة المحتوى.", error);
        }
        writeContentPresentationMetadata(directory, root);
    }

    private void removeContentPresentationMetadata(String profileId, String type,
                                                   String filename) throws IOException {
        File directory = profileContentDirectory(profileId, type);
        JSONObject root = readContentPresentationMetadata(directory);
        JSONObject files = root.optJSONObject("files");
        if (files == null) return;
        files.remove(contentEntryKey(new File(filename)));
        try {
            root.put("files", files);
        } catch (org.json.JSONException error) {
            throw new IOException("تعذر تحديث بيانات صور المحتوى.", error);
        }
        writeContentPresentationMetadata(directory, root);
    }

    private void addProfileContentCard(String type, File entry, String profileId,
                                       JSONObject metadataRoot) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        card.setPadding(uiDp(10), uiDp(9), uiDp(10), uiDp(9));
        card.setBackgroundResource(R.drawable.bg_picker_card);

        boolean enabled = !entry.getName().endsWith(".disabled");
        String baseName = contentEntryKey(entry);
        String detail = readableFileSize(entry.length()) + (enabled ? "  •  شغال" : "  •  متوقف");
        JSONObject files = metadataRoot == null ? null : metadataRoot.optJSONObject("files");
        JSONObject metadata = files == null ? null : files.optJSONObject(baseName);
        String iconUrl = metadata == null ? "" : metadata.optString("iconUrl", "");
        String displayName = metadata == null ? baseName : metadata.optString("title", baseName);
        if (displayName.trim().isEmpty()) displayName = baseName;

        // In RTL order the first control is the far-right action.
        Button delete = new Button(this);
        delete.setText("حذف");
        delete.setTextSize(10);
        delete.setAllCaps(false);
        delete.setTextColor(0xFFFFC2C2);
        delete.setMinWidth(0);
        delete.setPadding(uiDp(5), 0, uiDp(5), 0);
        delete.setBackgroundResource(R.drawable.bg_dashboard_tile_danger);
        LinearLayout.LayoutParams deleteParams = new LinearLayout.LayoutParams(uiDp(54), uiDp(42));
        deleteParams.setMargins(0, 0, uiDp(6), 0);
        card.addView(delete, deleteParams);

        Button toggle = new Button(this);
        toggle.setText(enabled ? "إيقاف" : "تفعيل");
        toggle.setTextSize(10);
        toggle.setAllCaps(false);
        toggle.setTextColor(0xFFBFEBCB);
        toggle.setMinWidth(0);
        toggle.setPadding(uiDp(4), 0, uiDp(4), 0);
        toggle.setBackgroundResource(R.drawable.bg_dashboard_tile);
        LinearLayout.LayoutParams toggleParams = new LinearLayout.LayoutParams(uiDp(62), uiDp(42));
        toggleParams.setMargins(0, 0, uiDp(7), 0);
        card.addView(toggle, toggleParams);

        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = new TextView(this);
        name.setText(displayName);
        name.setTextColor(0xFFF1F8F2);
        name.setTextSize(12);
        name.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        name.setMaxLines(2);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        TextView size = new TextView(this);
        size.setText(detail);
        size.setTextColor(0xFF9FB5A4);
        size.setTextSize(10);
        LinearLayout.LayoutParams sizeParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sizeParams.topMargin = uiDp(4);
        labels.addView(name);
        labels.addView(size, sizeParams);
        card.addView(labels, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        ImageView preview = new ImageView(this);
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        preview.setBackgroundResource(R.drawable.bg_input_minecraft);
        preview.setPadding(uiDp(3), uiDp(3), uiDp(3), uiDp(3));
        LinearLayout.LayoutParams imageParams = new LinearLayout.LayoutParams(uiDp(58), uiDp(58));
        imageParams.setMargins(uiDp(10), 0, 0, 0);
        card.addView(preview, imageParams);
        bindContentThumbnail(preview, iconUrl, entry, type);

        delete.setOnClickListener(v -> confirmDeleteProfileContent(type, entry, profileId));
        toggle.setOnClickListener(v -> toggleProfileContent(type, entry, profileId));
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cardParams.bottomMargin = uiDp(8);
        contentScreenContent.addView(card, cardParams);
    }

    private void confirmDeleteProfileContent(String type, File entry, String profileId) {
        showV3ConfirmDialog("حذف العنصر؟",
                "هيتم حذف " + contentEntryKey(entry) + " من البروفايل " + profileId + ".",
                "حذف", () -> {
                    setBusy(true);
                    executor.execute(() -> {
                        try {
                            File root = profileContentDirectory(profileId, type).getCanonicalFile();
                            File requested = entry.getAbsoluteFile();
                            File canonical = entry.getCanonicalFile();
                            if (!requested.equals(canonical) || canonical.getParentFile() == null
                                    || !canonical.getParentFile().equals(root)) {
                                throw new IOException("مسار العنصر غير آمن أو رابط رمزي");
                            }
                            deleteContentTree(canonical);
                            removeContentPresentationMetadata(profileId, type, entry.getName());
                            postToUi(() -> {
                                setBusy(false);
                                Toast.makeText(this, "تم حذف العنصر.", Toast.LENGTH_SHORT).show();
                                if (currentPage == PAGE_CONTENT && profileId.equals(
                                        prefs.getString(PREF_INSTANCE_ID, "default"))) {
                                    showContentCategory(type);
                                }
                            });
                        } catch (Exception error) {
                            postToUi(() -> {
                                setBusy(false);
                                Toast.makeText(this, "فشل الحذف: " + error.getMessage(),
                                        Toast.LENGTH_LONG).show();
                            });
                        }
                    });
                });
    }


    private void toggleProfileContent(String type, File entry, String profileId) {
        if (busy) return;
        try {
            File directory = profileContentDirectory(profileId, type).getCanonicalFile();
            File source = entry.getAbsoluteFile();
            if (!source.equals(source.getCanonicalFile())
                    || !directory.equals(source.getCanonicalFile().getParentFile())) {
                throw new IOException("مسار المحتوى غير آمن.");
            }
            String name = entry.getName();
            boolean currentlyEnabled = !name.endsWith(".disabled");
            String destinationName = currentlyEnabled
                    ? name + ".disabled" : name.substring(0, name.length() - ".disabled".length());
            File destination = new File(directory, destinationName).getAbsoluteFile();
            if (!destination.equals(destination.getCanonicalFile())
                    || !directory.equals(destination.getParentFile()) || destination.exists()) {
                throw new IOException("فيه ملف تاني بنفس الاسم؛ مش هغيّر حالة العنصر.");
            }
            android.system.Os.rename(source.getAbsolutePath(), destination.getAbsolutePath());
            appendLogToProfile("INFO", (currentlyEnabled ? "Disabled " : "Enabled ")
                    + type + ": " + destinationName, profileId);
            Toast.makeText(this, currentlyEnabled ? "تم إيقاف العنصر." : "تم تفعيل العنصر.",
                    Toast.LENGTH_SHORT).show();
            showContentCategory(type);
        } catch (Exception error) {
            Toast.makeText(this, "تعذر تغيير حالة العنصر: " + error.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    private LinearLayout createPreviewPickerCard(String title, String subtitle,
                                                 String imageUrl, File localFile, String type) {
        LinearLayout card = createLauncherPickerCard("▣", title, subtitle);
        View glyph = card.getChildAt(0);
        if (glyph != null) glyph.setVisibility(View.GONE);
        ImageView preview = new ImageView(this);
        preview.setScaleType(ImageView.ScaleType.CENTER_CROP);
        preview.setBackgroundResource(R.drawable.bg_input_minecraft);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(uiDp(48), uiDp(48));
        params.setMargins(0, 0, uiDp(12), 0);
        card.addView(preview, 0, params);
        bindContentThumbnail(preview, imageUrl, localFile, type);
        return card;
    }

    private void bindContentThumbnail(ImageView target, String imageUrl,
                                      File localFile, String type) {
        if (target == null) return;
        String safeUrl = normalizeThumbnailUrl(imageUrl);
        String tag = !safeUrl.isEmpty() ? safeUrl
                : (localFile == null ? "" : localFile.getAbsolutePath());
        target.setTag(tag);
        target.setImageDrawable(null);
        imageExecutor.execute(() -> {
            android.graphics.Bitmap bitmap = null;
            try {
                if (!safeUrl.isEmpty()) bitmap = downloadThumbnailBitmap(safeUrl, 128);
                if (bitmap == null && localFile != null && localFile.isFile()) {
                    bitmap = decodeContentThumbnail(localFile, type, 128);
                }
            } catch (Exception ignored) { }
            final android.graphics.Bitmap result = bitmap;
            postToUi(() -> {
                if (tag.equals(target.getTag()) && result != null) target.setImageBitmap(result);
            });
        });
    }

    private String normalizeThumbnailUrl(String value) {
        if (value == null || value.trim().isEmpty()) return "";
        try {
            URL url = new URL(value.trim());
            if (!"https".equalsIgnoreCase(url.getProtocol())) return "";
            String host = url.getHost().toLowerCase(Locale.ROOT);
            boolean allowed = "mosaicary.com".equals(host) || host.endsWith(".mosaicary.com")
                    || "cdn.modrinth.com".equals(host) || "cdn-raw.modrinth.com".equals(host)
                    || "textures.minecraft.net".equals(host);
            return allowed ? url.toString() : "";
        } catch (Exception ignored) {
            return "";
        }
    }

    private android.graphics.Bitmap downloadThumbnailBitmap(String imageUrl, int maxEdge) {
        String safeUrl = normalizeThumbnailUrl(imageUrl);
        if (safeUrl.isEmpty()) return null;
        File directory = new File(getCacheDir(), "content-thumbnails");
        if (!directory.isDirectory() && !directory.mkdirs()) return null;
        File cached = new File(directory, sha256Hex(safeUrl) + ".img");
        if (cached.isFile() && cached.length() > 0L) return decodeBitmapFile(cached, maxEdge);
        HttpURLConnection connection = null;
        File temporary = new File(directory, cached.getName() + ".part");
        try {
            connection = (HttpURLConnection) new URL(safeUrl).openConnection();
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(15000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", "LiteJavaLauncher/2.0 (+https://github.com/yusefzamn/LiteJavaLauncher)");
            int code = connection.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK
                    || normalizeThumbnailUrl(connection.getURL().toString()).isEmpty()) return null;
            int length = connection.getContentLength();
            if (length > 3 * 1024 * 1024) return null;
            long total = 0L;
            try (InputStream input = connection.getInputStream();
                 FileOutputStream output = new FileOutputStream(temporary, false)) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    total += count;
                    if (total > 3L * 1024L * 1024L) throw new IOException("الصورة أكبر من الحد.");
                    output.write(buffer, 0, count);
                }
                output.flush();
                output.getFD().sync();
            }
            if (total <= 0L) return null;
            android.system.Os.rename(temporary.getAbsolutePath(), cached.getAbsolutePath());
            return decodeBitmapFile(cached, maxEdge);
        } catch (Exception ignored) {
            temporary.delete();
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private android.graphics.Bitmap decodeBitmapFile(File file, int maxEdge) {
        if (file == null || !file.isFile()) return null;
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
        if (bounds.outWidth < 1 || bounds.outHeight < 1) return null;
        int sample = 1;
        while (Math.max(bounds.outWidth / (sample * 2), bounds.outHeight / (sample * 2)) > maxEdge) {
            sample *= 2;
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sample;
        options.inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888;
        return BitmapFactory.decodeFile(file.getAbsolutePath(), options);
    }

    private android.graphics.Bitmap decodeContentThumbnail(File file, String type, int maxEdge) {
        if (file == null || !file.isFile()) return null;
        try (ZipFile archive = new ZipFile(file)) {
            String iconPath = null;
            if ("mods".equals(type)) {
                ZipEntry metadataEntry = archive.getEntry("fabric.mod.json");
                if (metadataEntry != null) iconPath = readModIconPath(archive, metadataEntry, false);
                if (iconPath == null) {
                    ZipEntry quilt = archive.getEntry("quilt.mod.json");
                    if (quilt != null) iconPath = readModIconPath(archive, quilt, true);
                }
            } else if ("resourcepacks".equals(type)) {
                if (archive.getEntry("pack.png") != null) iconPath = "pack.png";
            } else if ("shaderpacks".equals(type)) {
                String[] candidates = {"icon.png", "preview.png", "thumbnail.png", "thumb.png",
                        "cover.png", "preview.jpg", "thumbnail.jpg"};
                for (String candidate : candidates) {
                    if (archive.getEntry(candidate) != null) { iconPath = candidate; break; }
                }
            }
            if (iconPath == null && ("mods".equals(type) || "shaderpacks".equals(type))) {
                Enumeration<? extends ZipEntry> entries = archive.entries();
                int checked = 0;
                while (entries.hasMoreElements() && checked++ < 1200) {
                    ZipEntry entry = entries.nextElement();
                    String name = entry.getName().toLowerCase(Locale.ROOT);
                    boolean imageCandidate = name.equals("icon.png") || name.endsWith("/icon.png")
                            || name.equals("preview.png") || name.endsWith("/preview.png")
                            || name.equals("thumbnail.png") || name.endsWith("/thumbnail.png")
                            || name.equals("thumb.png") || name.endsWith("/thumb.png")
                            || name.equals("preview.jpg") || name.endsWith("/preview.jpg")
                            || name.equals("thumbnail.jpg") || name.endsWith("/thumbnail.jpg");
                    if (!entry.isDirectory() && imageCandidate
                            && entry.getSize() > 0 && entry.getSize() <= 2L * 1024L * 1024L) {
                        iconPath = entry.getName();
                        break;
                    }
                }
            }
            if (iconPath == null || iconPath.contains("..") || iconPath.startsWith("/")) return null;
            ZipEntry imageEntry = archive.getEntry(iconPath);
            if (imageEntry == null || imageEntry.getSize() > 2L * 1024L * 1024L) return null;
            byte[] bytes = readZipEntry(archive, imageEntry, 2 * 1024 * 1024);
            if (bytes == null || bytes.length == 0) return null;
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
            if (bounds.outWidth < 1 || bounds.outHeight < 1) return null;
            int sample = 1;
            while (Math.max(bounds.outWidth / (sample * 2), bounds.outHeight / (sample * 2)) > maxEdge) {
                sample *= 2;
            }
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sample;
            options.inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888;
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
        } catch (Exception ignored) {
            return null;
        }
    }

    private String readModIconPath(ZipFile archive, ZipEntry metadataEntry, boolean quilt) {
        try {
            byte[] bytes = readZipEntry(archive, metadataEntry, 512 * 1024);
            if (bytes == null) return null;
            JSONObject metadata = new JSONObject(new String(bytes, "UTF-8"));
            Object icon = metadata.opt("icon");
            if (quilt) {
                JSONObject loader = metadata.optJSONObject("quilt_loader");
                JSONObject details = loader == null ? null : loader.optJSONObject("metadata");
                if (details != null) icon = details.opt("icon");
            }
            if (icon instanceof String) return sanitizeZipIconPath((String) icon);
            if (icon instanceof JSONObject) {
                JSONObject choices = (JSONObject) icon;
                java.util.Iterator<String> keys = choices.keys();
                while (keys.hasNext()) {
                    String candidate = choices.optString(keys.next(), "");
                    String safe = sanitizeZipIconPath(candidate);
                    if (!safe.isEmpty()) return safe;
                }
            }
        } catch (Exception ignored) { }
        return null;
    }

    private String sanitizeZipIconPath(String value) {
        if (value == null) return "";
        String path = value.trim().replace("\\", "/");
        while (path.startsWith("/")) path = path.substring(1);
        if (path.isEmpty() || path.contains("..") || path.contains(":")) return "";
        return path;
    }

    private byte[] readZipEntry(ZipFile archive, ZipEntry entry, int maxBytes) throws IOException {
        if (archive == null || entry == null) return null;
        try (InputStream input = archive.getInputStream(entry);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int total = 0;
            int count;
            while ((count = input.read(buffer)) != -1) {
                total += count;
                if (total > maxBytes) throw new IOException("صورة الأرشيف أكبر من الحد.");
                output.write(buffer, 0, count);
            }
            return output.toByteArray();
        }
    }

    private String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes("UTF-8"));
            StringBuilder result = new StringBuilder();
            for (byte b : bytes) result.append(String.format(Locale.US, "%02x", b & 0xff));
            return result.toString();
        } catch (Exception error) {
            return Integer.toHexString(value.hashCode());
        }
    }

    private void chooseContentRemoval(String type, File[] entries, String profileId) {
        List<String> names = new ArrayList<>();
        for (File entry : entries) names.add(entry.getName());
        showV3ChoiceDialog("اختار العنصر المراد حذفه",
                "سيتم حذف العنصر المحدد من البروفايل الحالي.", names, which -> {
                    if (which < 0 || which >= entries.length) return;
                    File target = entries[which];
                    showV3ConfirmDialog("تأكيد الحذف",
                            "هيتم حذف " + target.getName()
                                    + " من البروفايل " + profileId + ".",
                            "حذف", () -> {
                                setBusy(true);
                                executor.execute(() -> {
                                    try {
                                        File root = profileContentDirectory(profileId, type).getCanonicalFile();
                                        File requested = target.getAbsoluteFile();
                                        File canonical = target.getCanonicalFile();
                                        if (!requested.equals(canonical)
                                                || canonical.getParentFile() == null
                                                || !canonical.getParentFile().equals(root)) {
                                            throw new IOException("مسار العنصر غير آمن أو رابط رمزي");
                                        }
                                        deleteContentTree(canonical);
                                        postToUi(() -> {
                                            appendLogToProfile("INFO", "Removed " + type + ": "
                                                    + target.getName(), profileId);
                                            setBusy(false);
                                            Toast.makeText(this, "تم حذف العنصر من البروفايل "
                                                    + profileId + ".", Toast.LENGTH_SHORT).show();
                                            if (currentPage == PAGE_CONTENT
                                                    && profileId.equals(prefs.getString(
                                                            PREF_INSTANCE_ID, "default"))) {
                                                showContentCategory(type);
                                            }
                                        });
                                    } catch (Exception error) {
                                        postToUi(() -> {
                                            setBusy(false);
                                            Toast.makeText(this, "فشل الحذف: "
                                                    + error.getMessage(), Toast.LENGTH_LONG).show();
                                        });
                                    }
                                });
                            });
                });
    }


    private void deleteContentTree(File file) throws IOException {
        // Never recurse through a symbolic link into data outside the profile.
        if (!file.getAbsoluteFile().equals(file.getCanonicalFile())) {
            if (!file.delete()) throw new IOException("تعذر حذف الرابط: " + file.getName());
            return;
        }
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children == null) throw new IOException("تعذر قراءة المجلد");
            for (File child : children) deleteContentTree(child);
        }
        if (!file.delete()) throw new IOException("تعذر حذف " + file.getName());
    }

    private void openContentPicker(String type) {
        String loader = currentProfileLoader();
        if ("mods".equals(type) && !isSupportedModrinthLoader(loader)) {
            Toast.makeText(this,
                    "استيراد المودات متاح حاليًا لبروفايلات Fabric وQuilt المثبتة فقط.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        pendingContentType = type;
        pendingContentProfileId = prefs.getString(PREF_INSTANCE_ID, "default");
        pendingContentLoader = loader;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[] {
                "application/java-archive", "application/zip", "application/octet-stream"
        });
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivityForResult(intent, REQ_ADD_CONTENT);
    }

    private void importProfileContent(Uri uri, String type, String profileId,
                                      String loader) throws Exception {
        String original = queryDisplayName(uri);
        String safe = original == null ? "content" : original.replaceAll("[^A-Za-z0-9._-]", "_");
        if (safe.isEmpty() || ".".equals(safe) || "..".equals(safe)) safe = "content";
        if (safe.length() > 180) {
            int dot = safe.lastIndexOf('.');
            String extension = dot > 0 ? safe.substring(dot) : "";
            String stem = dot > 0 ? safe.substring(0, dot) : safe;
            int keep = Math.max(1, 180 - extension.length());
            safe = stem.substring(0, Math.min(stem.length(), keep)) + extension;
        }
        String lower = safe.toLowerCase(Locale.ROOT);
        if ("mods".equals(type)) {
            if (!lower.endsWith(".jar")) throw new IOException("المود لازم يكون ملف JAR.");
        } else if (!lower.endsWith(".zip")) {
            throw new IOException("الملف لازم يكون بصيغة ZIP.");
        }

        if (profileId == null || profileId.isEmpty()) {
            throw new IOException("البروفايل المستهدف غير محدد");
        }
        File directory = profileContentDirectory(profileId, type);
        File requestedDirectory = directory.getAbsoluteFile();
        File canonicalDirectory = requestedDirectory.getCanonicalFile();
        if (!requestedDirectory.equals(canonicalDirectory)) {
            throw new IOException("مجلد المحتوى يشير إلى رابط رمزي غير آمن.");
        }
        directory = canonicalDirectory;
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("تعذر إنشاء المجلد");
        if (!directory.isDirectory() || !directory.equals(directory.getCanonicalFile())) {
            throw new IOException("مجلد المحتوى تغيّر أو أصبح غير آمن.");
        }
        if ("saves".equals(type)) {
            importWorldArchive(uri, safe, directory, profileId);
            return;
        }

        File target = uniqueContentTarget(directory, safe).getAbsoluteFile();
        if (!directory.equals(target.getParentFile())
                || !target.equals(target.getCanonicalFile())
                || !isOwnedContentReservation(target)) {
            deleteOwnedContentReservation(target);
            throw new IOException("مسار الملف النهائي غير آمن أو مستخدم بالفعل.");
        }
        File temporary = new File(directory, ".import-" + java.util.UUID.randomUUID()
                + ".part").getAbsoluteFile();
        if (!temporary.getParentFile().equals(directory)
                || !temporary.equals(temporary.getCanonicalFile())) {
            throw new IOException("مسار الاستيراد المؤقت غير آمن");
        }
        long total = 0;
        try (InputStream input = getContentResolver().openInputStream(uri);
             FileOutputStream output = new FileOutputStream(temporary)) {
            if (input == null) throw new IOException("تعذر قراءة الملف");
            byte[] buffer = new byte[32768];
            int count;
            while ((count = input.read(buffer)) != -1) {
                total += count;
                if (total > 512L * 1024L * 1024L) throw new IOException("حجم الملف أكبر من 512 MB");
                output.write(buffer, 0, count);
            }
            output.flush();
            output.getFD().sync();
        } catch (Exception error) {
            temporary.delete();
            deleteOwnedContentReservation(target);
            throw error;
        }

        try (ZipFile zip = new ZipFile(temporary)) {
            validateContentZip(zip);
            if ("mods".equals(type) && !hasCompatibleModDescriptor(zip, loader)) {
                throw new IOException("ملف المود مش متوافق أو بيانات Fabric/Quilt داخله غير صالحة: "
                        + loader + ".");
            }
            if ("resourcepacks".equals(type) && !hasValidResourcePackMetadata(zip)) {
                throw new IOException("ملف الموارد مش صالح: بيانات pack.mcmeta غير موجودة أو غير سليمة.");
            }
            if ("shaderpacks".equals(type) && !hasShaderProgram(zip)) {
                throw new IOException("ملف الشيدر مش صالح: مفيهوش ملفات تظليل داخل مجلد shaders.");
            }
        } catch (IOException error) {
            temporary.delete();
            deleteOwnedContentReservation(target);
            throw error;
        }
        try {
            if (!directory.equals(directory.getCanonicalFile())
                    || !temporary.equals(temporary.getCanonicalFile())
                    || !target.equals(target.getCanonicalFile())
                    || !isOwnedContentReservation(target)) {
                throw new IOException("تغير مسار الاستيراد أو حجز الملف قبل الحفظ.");
            }
            android.system.Os.rename(temporary.getAbsolutePath(), target.getAbsolutePath());
        } catch (android.system.ErrnoException renameError) {
            temporary.delete();
            deleteOwnedContentReservation(target);
            throw new IOException("تعذر اعتماد الملف في مجلد " + type, renameError);
        } catch (IOException validationError) {
            temporary.delete();
            deleteOwnedContentReservation(target);
            throw validationError;
        }
    }

    private boolean hasCompatibleModDescriptor(ZipFile zip, String loader) throws IOException {
        if ("fabric".equals(loader)) {
            return hasValidModDescriptor(readZipJson(zip, zip.getEntry("fabric.mod.json"),
                    "fabric.mod.json"), false);
        }
        if ("quilt".equals(loader)) {
            ZipEntry quiltEntry = zip.getEntry("quilt.mod.json");
            if (quiltEntry != null) {
                return hasValidModDescriptor(readZipJson(zip, quiltEntry, "quilt.mod.json"), true);
            }
            return hasValidModDescriptor(readZipJson(zip, zip.getEntry("fabric.mod.json"),
                    "fabric.mod.json"), false);
        }
        return false;
    }

    private JSONObject readZipJson(ZipFile zip, ZipEntry entry, String label) throws IOException {
        if (entry == null) throw new IOException("ملف تعريف " + label + " مش موجود.");
        final long maxDescriptorBytes = 1024L * 1024L;
        if (entry.getSize() > maxDescriptorBytes) {
            throw new IOException("ملف تعريف " + label + " أكبر من الحد المسموح.");
        }
        java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        long total = 0L;
        try (InputStream input = zip.getInputStream(entry)) {
            int count;
            while ((count = input.read(buffer)) != -1) {
                total += count;
                if (total > maxDescriptorBytes) {
                    throw new IOException("ملف تعريف " + label + " أكبر من الحد المسموح.");
                }
                output.write(buffer, 0, count);
            }
        }
        try {
            return new JSONObject(output.toString("UTF-8"));
        } catch (Exception error) {
            throw new IOException("ملف تعريف " + label + " مش بصيغة JSON سليمة.", error);
        }
    }

    private boolean hasValidModDescriptor(JSONObject descriptor, boolean quiltDescriptor) {
        if (descriptor == null) return false;
        JSONObject values = descriptor;
        if (quiltDescriptor) {
            values = descriptor.optJSONObject("quilt_loader");
            if (values == null) return false;
        }
        String id = values.optString("id", "");
        String version = values.optString("version", "");
        return id.matches("[a-z][a-z0-9_.-]{0,63}")
                && !version.trim().isEmpty() && version.length() <= 128;
    }

    private boolean hasValidResourcePackMetadata(ZipFile zip) throws IOException {
        JSONObject root = readZipJson(zip, zip.getEntry("pack.mcmeta"), "pack.mcmeta");
        JSONObject pack = root.optJSONObject("pack");
        if (pack == null) return false;
        Object rawFormat = pack.opt("pack_format");
        return rawFormat instanceof Number && ((Number) rawFormat).intValue() > 0;
    }

    private boolean hasShaderProgram(ZipFile zip) {
        java.util.Enumeration<? extends ZipEntry> entries = zip.entries();
        while (entries.hasMoreElements()) {
            String name = entries.nextElement().getName().toLowerCase(Locale.ROOT);
            if (!name.startsWith("shaders/")) continue;
            if (name.endsWith(".vsh") || name.endsWith(".fsh")
                    || name.endsWith(".gsh") || name.endsWith(".csh")
                    || name.endsWith(".tcs") || name.endsWith(".tes")
                    || name.endsWith(".glsl")) return true;
        }
        return false;
    }

    private void validateContentZip(ZipFile zip) throws IOException {
        final long maxEntryBytes = 300L * 1024L * 1024L;
        final long maxExpandedBytes = 512L * 1024L * 1024L;
        Set<String> names = new HashSet<>();
        java.util.Enumeration<? extends ZipEntry> entries = zip.entries();
        byte[] buffer = new byte[32768];
        long totalExpanded = 0L;
        int count = 0;
        while (entries.hasMoreElements()) {
            ZipEntry entry = entries.nextElement();
            if (++count > 30000) throw new IOException("ملف ZIP يحتوي على عناصر كثيرة جدًا");
            validateWorldArchivePath(entry.getName());
            if (!names.add(entry.getName())) throw new IOException("ملف ZIP يحتوي على مسارات مكررة");
            if (entry.getSize() > maxEntryBytes) {
                throw new IOException("أحد ملفات ZIP أكبر من الحد المسموح بعد فك الضغط.");
            }
            try (InputStream input = zip.getInputStream(entry)) {
                int read;
                long entryBytes = 0L;
                while ((read = input.read(buffer)) != -1) {
                    entryBytes += read;
                    totalExpanded += read;
                    if (entryBytes > maxEntryBytes || totalExpanded > maxExpandedBytes) {
                        throw new IOException("حجم ZIP بعد فك الضغط أكبر من الحد المسموح.");
                    }
                }
            }
        }
    }

    private File uniqueContentTarget(File directory, String name) throws IOException {
        if (directory == null || !directory.isDirectory()
                || !directory.equals(directory.getCanonicalFile())) {
            throw new IOException("مجلد المحتوى غير آمن لحجز اسم ملف.");
        }
        int dot = name.lastIndexOf('.');
        String stem = dot > 0 ? name.substring(0, dot) : name;
        String extension = dot > 0 ? name.substring(dot) : "";
        for (int suffix = 0; suffix < 10000; suffix++) {
            String candidateName = suffix == 0 ? name : stem + "-" + suffix + extension;
            File candidate = new File(directory, candidateName).getAbsoluteFile();
            if (!directory.equals(candidate.getParentFile())
                    || !candidate.equals(candidate.getCanonicalFile())) {
                throw new IOException("مسار ملف المحتوى النهائي غير آمن.");
            }
            try {
                if (candidate.createNewFile()) {
                    try (FileOutputStream output = new FileOutputStream(candidate, false)) {
                        output.write(CONTENT_RESERVATION_MARKER.getBytes("UTF-8"));
                        output.flush();
                        output.getFD().sync();
                    } catch (IOException markerError) {
                        deleteOwnedContentReservation(candidate);
                        throw markerError;
                    }
                    return candidate;
                }
            } catch (IOException error) {
                throw new IOException("تعذر حجز اسم الملف: " + candidateName, error);
            }
        }
        throw new IOException("تعذر العثور على اسم متاح للملف.");
    }

    private boolean isOwnedContentReservation(File file) throws IOException {
        if (file == null || !file.isFile() || !file.equals(file.getCanonicalFile())) return false;
        byte[] expected = CONTENT_RESERVATION_MARKER.getBytes("UTF-8");
        // A zero-byte JAR/ZIP may be a user file; never treat it as our reservation.
        if (file.length() == 0L || file.length() > expected.length) return false;
        byte[] actual = new byte[(int) file.length()];
        try (InputStream input = new FileInputStream(file)) {
            int offset = 0;
            while (offset < actual.length) {
                int count = input.read(actual, offset, actual.length - offset);
                if (count < 0) return false;
                offset += count;
            }
            if (input.read() >= 0) return false;
        }
        for (int i = 0; i < actual.length; i++) {
            if (actual[i] != expected[i]) return false;
        }
        return true;
    }

    private void deleteOwnedContentReservation(File file) {
        if (file == null) return;
        try {
            if (isOwnedContentReservation(file)) file.delete();
        } catch (IOException ignored) { }
    }

    private int cleanupInterruptedManualImports(File directory) throws IOException {
        if (directory == null || !directory.equals(directory.getAbsoluteFile().getCanonicalFile())
                || !directory.isDirectory()) {
            throw new IOException("مجلد الاستيراد اليدوي غير آمن.");
        }
        File[] entries = directory.listFiles();
        if (entries == null) return 0;
        int cleaned = 0;
        for (File entry : entries) {
            String name = entry.getName().toLowerCase(Locale.ROOT);
            if (name.startsWith(".world-reservation-") && name.endsWith(".tmp")) {
                try {
                    File marker = entry.getAbsoluteFile();
                    if (!marker.equals(marker.getCanonicalFile()) || marker.length() > 256L) continue;
                    String prefix = ".world-reservation-";
                    String targetName = marker.getName().substring(prefix.length(),
                            marker.getName().length() - 4);
                    if (!targetName.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,99}")
                            || !marker.equals(worldReservationFile(directory, targetName))
                            || !directory.equals(marker.getCanonicalFile().getParentFile())) continue;
                    byte[] data = new byte[(int) marker.length()];
                    try (InputStream input = new FileInputStream(marker)) {
                        int offset = 0;
                        while (offset < data.length) {
                            int count = input.read(data, offset, data.length - offset);
                            if (count < 0) throw new IOException("Incomplete world reservation marker");
                            offset += count;
                        }
                    }
                    String expectedMarker = WORLD_RESERVATION_MAGIC + targetName;
                    String actualMarker = new String(data, "UTF-8");
                    if (data.length == 0 || !expectedMarker.startsWith(actualMarker)) continue;
                    File target = new File(directory, targetName).getAbsoluteFile();
                    if (!target.equals(target.getCanonicalFile())
                            || !directory.equals(target.getParentFile())) continue;
                    if (target.isDirectory() && isDirectoryEmpty(target) && !target.delete()) continue;
                    if (marker.delete()) cleaned++;
                } catch (IOException ignored) { }
                continue;
            }
            if (!(name.endsWith(".jar") || name.endsWith(".zip"))) continue;
            try {
                if (isOwnedContentReservation(entry) && entry.delete()) cleaned++;
            } catch (IOException ignored) { }
        }
        return cleaned;
    }

    private void importWorldArchive(Uri uri, String archiveName, File savesDirectory,
                                    String profileId) throws Exception {
        String base = archiveName == null ? "world" : archiveName;
        if (base.toLowerCase(Locale.ROOT).endsWith(".zip")) {
            base = base.substring(0, base.length() - 4);
        }
        File requestedSaves = savesDirectory.getAbsoluteFile();
        File safeSaves = requestedSaves.getCanonicalFile();
        if (!requestedSaves.equals(safeSaves) || !safeSaves.isDirectory()) {
            throw new IOException("مجلد العوالم غير موجود أو غير آمن.");
        }

        File target = reserveUniqueContentDirectory(safeSaves, base);
        File reservation = worldReservationFile(safeSaves, target.getName());
        File staging = new File(safeSaves, ".import-" + java.util.UUID.randomUUID())
                .getAbsoluteFile();
        if (!staging.equals(staging.getCanonicalFile()) || !staging.mkdirs()) {
            deleteEmptyDirectory(target);
            deleteWorldReservation(reservation);
            throw new IOException("تعذر تجهيز مجلد استيراد العالم بشكل آمن");
        }
        boolean done = false;
        try {
            Set<String> seen = new HashSet<>();
            long total = 0L;
            int countEntries = 0;
            final long maxSingleFileBytes = 512L * 1024L * 1024L;
            final long maxExpandedBytes = 1024L * 1024L * 1024L;
            try (InputStream raw = getContentResolver().openInputStream(uri)) {
                if (raw == null) throw new IOException("تعذر قراءة ملف العالم");
                try (ZipInputStream zip = new ZipInputStream(raw)) {
                    ZipEntry entry;
                    byte[] buffer = new byte[32768];
                    while ((entry = zip.getNextEntry()) != null) {
                        if (++countEntries > 30000) {
                            throw new IOException("العالم يحتوي على ملفات كثيرة جدًا");
                        }
                        String name = entry.getName();
                        validateWorldArchivePath(name);
                        if (!seen.add(name)) {
                            throw new IOException("ملف العالم يحتوي على مسارات مكررة");
                        }
                        if (entry.getSize() > maxSingleFileBytes) {
                            throw new IOException("أحد ملفات العالم أكبر من الحد المسموح.");
                        }
                        File requestedOut = new File(staging, name).getAbsoluteFile();
                        File out = requestedOut.getCanonicalFile();
                        String root = staging.getCanonicalPath();
                        if (!requestedOut.equals(out)
                                || (!out.getPath().startsWith(root + File.separator)
                                && !out.equals(staging))) {
                            throw new IOException("مسار غير آمن داخل ZIP");
                        }
                        if (entry.isDirectory()) {
                            if (!out.isDirectory() && !out.mkdirs()) {
                                throw new IOException("تعذر إنشاء مجلد");
                            }
                        } else {
                            File parent = out.getParentFile();
                            if (parent == null || !parent.getPath().startsWith(root + File.separator)) {
                                throw new IOException("مجلد ملف العالم خارج مساحة الاستيراد.");
                            }
                            if (!parent.isDirectory() && !parent.mkdirs()) {
                                throw new IOException("تعذر إنشاء مجلد");
                            }
                            if (!requestedOut.equals(requestedOut.getCanonicalFile())) {
                                throw new IOException("مسار ملف العالم تغيّر أثناء فك الضغط.");
                            }
                            try (FileOutputStream output = new FileOutputStream(out)) {
                                int n;
                                long entryBytes = 0L;
                                while ((n = zip.read(buffer)) != -1) {
                                    entryBytes += n;
                                    total += n;
                                    if (entryBytes > maxSingleFileBytes
                                            || total > maxExpandedBytes) {
                                        throw new IOException("حجم العالم بعد فك الضغط أكبر من الحد المسموح.");
                                    }
                                    output.write(buffer, 0, n);
                                }
                                output.flush();
                                output.getFD().sync();
                            }
                        }
                        zip.closeEntry();
                    }
                }
            }
            File worldRoot = findWorldRoot(staging);
            if (worldRoot == null || !worldRoot.equals(worldRoot.getCanonicalFile())) {
                throw new IOException("ملف ZIP مش عالم Minecraft صالح: level.dat مش موجود");
            }
            if (!safeSaves.equals(safeSaves.getCanonicalFile())
                    || !target.equals(target.getCanonicalFile())
                    || !target.isDirectory() || !isDirectoryEmpty(target)) {
                throw new IOException("تغير مجلد الوجهة أثناء استيراد العالم.");
            }
            try {
                android.system.Os.rename(worldRoot.getAbsolutePath(), target.getAbsolutePath());
            } catch (android.system.ErrnoException renameError) {
                throw new IOException("تعذر اعتماد العالم المستورد.", renameError);
            }
            done = true;
            deleteWorldReservation(reservation);
            if (!worldRoot.equals(staging) && staging.exists()) {
                try { deleteContentTree(staging); } catch (IOException ignored) { }
            }
        } finally {
            if (!done) {
                if (staging.exists()) {
                    try { deleteContentTree(staging); } catch (Exception ignored) { }
                }
                deleteEmptyDirectory(target);
                deleteWorldReservation(reservation);
            }
        }
    }

    private File reserveUniqueContentDirectory(File parent, String requestedName)
            throws IOException {
        String name = requestedName == null ? "world" : requestedName.trim();
        name = name.replaceAll("[^A-Za-z0-9._-]", "_");
        name = name.replaceAll("^[^A-Za-z0-9]+", "");
        if (name.isEmpty()) name = "world";
        if (name.length() > 100) name = name.substring(0, 100);
        for (int index = 0; index < 10000; index++) {
            String suffix = index == 0 ? "" : "-" + index;
            int stemLimit = Math.max(1, 100 - suffix.length());
            String candidateName = name.substring(0, Math.min(name.length(), stemLimit)) + suffix;
            File candidate = new File(parent, candidateName).getAbsoluteFile();
            File reservation = worldReservationFile(parent, candidateName);
            if (!candidate.equals(candidate.getCanonicalFile())
                    || !reservation.equals(reservation.getCanonicalFile())) {
                throw new IOException("اسم مجلد العالم يشير إلى مسار غير آمن.");
            }
            if (candidate.exists()) continue;
            boolean reserved = false;
            try {
                reserved = reservation.createNewFile();
                if (!reserved) continue;
                try (FileOutputStream output = new FileOutputStream(reservation, false)) {
                    output.write((WORLD_RESERVATION_MAGIC + candidateName).getBytes("UTF-8"));
                    output.flush();
                    output.getFD().sync();
                }
                if (!candidate.mkdir()) {
                    deleteWorldReservation(reservation);
                    if (candidate.exists()) continue;
                    throw new IOException("تعذر تجهيز مجلد حفظ العالم.");
                }
                if (!candidate.equals(candidate.getCanonicalFile())
                        || !parent.equals(candidate.getCanonicalFile().getParentFile())
                        || !reservation.equals(reservation.getCanonicalFile())) {
                    deleteEmptyDirectory(candidate);
                    deleteWorldReservation(reservation);
                    throw new IOException("تغير مسار مجلد العالم أثناء إنشائه.");
                }
                return candidate;
            } catch (IOException error) {
                if (reserved) deleteWorldReservation(reservation);
                throw new IOException("تعذر حجز اسم مجلد العالم بأمان.", error);
            }
        }
        throw new IOException("تعذر العثور على اسم متاح لحفظ العالم.");
    }

    private File worldReservationFile(File savesDirectory, String targetName) {
        return new File(savesDirectory, ".world-reservation-" + targetName + ".tmp")
                .getAbsoluteFile();
    }

    private void deleteWorldReservation(File reservation) {
        if (reservation == null || !reservation.isFile()) return;
        try {
            File canonical = reservation.getCanonicalFile();
            if (!reservation.equals(canonical) || canonical.getParentFile() == null) return;
            String name = canonical.getName();
            String prefix = ".world-reservation-";
            if (!name.startsWith(prefix) || !name.endsWith(".tmp")) return;
            String targetName = name.substring(prefix.length(), name.length() - 4);
            if (!targetName.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,99}")
                    || canonical.length() > 256L) return;
            byte[] data = new byte[(int) canonical.length()];
            try (InputStream input = new FileInputStream(canonical)) {
                int offset = 0;
                while (offset < data.length) {
                    int count = input.read(data, offset, data.length - offset);
                    if (count < 0) return;
                    offset += count;
                }
            }
            String expected = WORLD_RESERVATION_MAGIC + targetName;
            String actual = new String(data, "UTF-8");
            if (data.length > 0 && expected.startsWith(actual)) canonical.delete();
        } catch (IOException ignored) { }
    }

    private boolean isDirectoryEmpty(File directory) {
        File[] children = directory == null ? null : directory.listFiles();
        return children != null && children.length == 0;
    }

    private void deleteEmptyDirectory(File directory) {
        if (directory == null || !directory.isDirectory()) return;
        if (!isDirectoryEmpty(directory)) return;
        try {
            if (directory.equals(directory.getCanonicalFile())) directory.delete();
        } catch (IOException ignored) { }
    }

    private File findWorldRoot(File staging) {
        if (new File(staging, "level.dat").isFile()) return staging;
        File[] children = staging.listFiles(File::isDirectory);
        if (children != null) {
            for (File child : children) {
                if (new File(child, "level.dat").isFile()) return child;
            }
        }
        return null;
    }

    private void validateWorldArchivePath(String path) throws IOException {
        if (path == null || path.length() == 0 || path.length() > 4096
                || path.startsWith("/") || path.startsWith("\\")
                || path.indexOf(':') >= 0 || path.indexOf('\\') >= 0
                || path.indexOf('\u0000') >= 0) {
            throw new IOException("مسار ZIP غير صالح");
        }
        String normalized = path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
        if (normalized.length() == 0) throw new IOException("مسار ZIP فارغ");
        for (String part : normalized.split("/", -1)) {
            if (part.length() == 0 || ".".equals(part) || "..".equals(part)) {
                throw new IOException("مسار ZIP بيحاول يخرج بره مجلد العالم");
            }
        }
    }

    private void beginDownloadBar(String itemName, Runnable retry) {
        downloadBarGeneration++;
        pendingDownloadRetryAction = retry;
        downloadRetryAction = null;
        if (downloadBar != null) downloadBar.setVisibility(View.VISIBLE);
        if (tvDownloadItem != null) tvDownloadItem.setText(
                itemName == null || itemName.trim().isEmpty() ? "جاري التنزيل..." : itemName);
        if (tvDownloadDetail != null) tvDownloadDetail.setText("جاري تجهيز الملف...");
        if (downloadBarProgress != null) {
            downloadBarProgress.setIndeterminate(true);
            downloadBarProgress.setProgress(0);
        }
        updateLobbyBannerProgress(itemName, "جاري تجهيز الملف...", 0, true);
        if (btnDownloadRetry != null) btnDownloadRetry.setVisibility(View.GONE);
    }

    private void updateDownloadBar(String fileName, long downloaded, long total) {
        postToUi(() -> {
            if (downloadBar == null || downloadBar.getVisibility() != View.VISIBLE
                    || downloadRetryAction != null) return;
            if (tvDownloadItem != null && fileName != null && !fileName.isEmpty()) {
                tvDownloadItem.setText(fileName);
            }
            if (total > 0L) {
                int percent = (int) Math.min(100L, downloaded * 100L / total);
                int remaining = Math.max(0, 100 - percent);
                String detail = readableFileSize(downloaded) + " / "
                        + readableFileSize(total) + "  •  " + percent
                        + "% تم  •  " + remaining + "% باقي";
                if (downloadBarProgress != null) {
                    downloadBarProgress.setIndeterminate(false);
                    downloadBarProgress.setProgress(percent);
                }
                if (tvDownloadDetail != null) tvDownloadDetail.setText(detail);
                updateLobbyBannerProgress(fileName, detail, percent, false);
            } else {
                String detail = readableFileSize(downloaded)
                        + " تم تنزيلها  •  الحجم الكلي غير معروف";
                if (downloadBarProgress != null) downloadBarProgress.setIndeterminate(true);
                if (tvDownloadDetail != null) tvDownloadDetail.setText(detail);
                updateLobbyBannerProgress(fileName, detail, 0, true);
            }
        });
    }

    private void completeDownloadBar(String message) {
        postToUi(() -> {
            final int generation = ++downloadBarGeneration;
            downloadRetryAction = null;
            pendingDownloadRetryAction = null;
            if (tvDownloadItem != null) tvDownloadItem.setText("اكتمل التنزيل");
            if (tvDownloadDetail != null) tvDownloadDetail.setText(
                    message == null || message.isEmpty() ? "اكتمل التحقق من الملفات." : message);
            if (downloadBarProgress != null) {
                downloadBarProgress.setIndeterminate(false);
                downloadBarProgress.setProgress(100);
            }
            if (btnDownloadRetry != null) btnDownloadRetry.setVisibility(View.GONE);
            updateLobbyBannerProgress("اكتمل التنزيل", message, 100, false);
            if (downloadBar != null) {
                downloadBar.setVisibility(View.VISIBLE);
                downloadBar.postDelayed(() -> {
                    if (generation == downloadBarGeneration && downloadRetryAction == null) {
                        downloadBar.setVisibility(View.GONE);
                    }
                }, 2200L);
            }
        });
    }

    private void failDownloadBar(String itemName, String message, Runnable retry) {
        postToUi(() -> {
            downloadBarGeneration++;
            downloadRetryAction = retry != null ? retry : pendingDownloadRetryAction;
            pendingDownloadRetryAction = null;
            if (downloadBar != null) downloadBar.setVisibility(View.VISIBLE);
            if (tvDownloadItem != null) tvDownloadItem.setText("فشل تنزيل " + itemName);
            if (tvDownloadDetail != null) tvDownloadDetail.setText(
                    message == null ? "حصل خطأ أثناء التنزيل." : message);
            if (downloadBarProgress != null) downloadBarProgress.setIndeterminate(false);
            updateLobbyBannerProgress("فشل التنزيل", message, 0, false);
            if (btnDownloadRetry != null) btnDownloadRetry.setVisibility(
                    downloadRetryAction == null ? View.GONE : View.VISIBLE);
        });
    }

    private File profileContentDirectory(String profileId, String contentType) throws IOException {
        if (!"mods".equals(contentType)) {
            return instanceManager.getContentDirectory(profileId, contentType);
        }
        JSONObject metadata = instanceManager.getMetadata(profileId);
        String versionId = metadata.optString("minecraftVersion", "").trim();
        String loader = metadata.optString("loader", "vanilla").trim()
                .toLowerCase(Locale.ROOT);
        if (versionId.isEmpty()) {
            throw new IOException("اختار إصدار Minecraft للبروفايل قبل إدارة المودات.");
        }
        String minecraftVersion = versionId;
        if (!"vanilla".equals(loader)) {
            JSONObject versionMetadata = readSharedVersionMetadata(versionId);
            String inherited = versionMetadata.optString("inheritsFrom", "").trim();
            if (inherited.matches("[A-Za-z0-9._+-]{1,128}")) {
                minecraftVersion = inherited;
            } else if ("fabric".equals(loader) || "quilt".equals(loader)) {
                throw new IOException("مش قادر أحدد إصدار Minecraft الأساسي من بيانات اللودر.");
            }
        }
        return VersionedModsDirectory.resolve(instanceManager.getGameDirectory(profileId),
                minecraftVersion, loader);
    }

    private void setBusy(boolean value) {
        busy = value;
        setControlEnabled(btnPlay, !value);
        setControlEnabled(btnLobbyPlay, !value);
        setControlEnabled(btnLobbyDownload, !value);
        setControlEnabled(btnLobbyProfile, !value);
        setControlEnabled(btnLobbyVersionPicker, !value);
        setControlEnabled(btnRefresh, !value && !versionsLoading);
        setControlEnabled(btnInstallJava, !value);
        setControlEnabled(btnCheckJava, !value);
        setControlEnabled(btnInstallFabric, !value);
        setControlEnabled(btnInstallQuilt, !value);
        setControlEnabled(btnManageMods, !value);
        setControlEnabled(btnContentHub, !value);
        setControlEnabled(btnDiagnostics, !value);
        setControlEnabled(btnExportLogs, !value);
        setControlEnabled(btnClearLogs, !value);
        setControlEnabled(btnShareCrashReport, !value);
        setControlEnabled(btnSimulateCrash, !value);
        setControlEnabled(versionPicker, !value && !versionsLoading);
        setControlEnabled(seekHudScale, !value);
        setControlEnabled(seekHudOpacity, !value);
        setControlEnabled(checkHudVibration, !value);
        setControlEnabled(checkHudTouchFeedback, !value);
        setControlEnabled(javaVersionPicker, !value);
        setControlEnabled(seekRam, !value);
        setControlEnabled(seekScale, !value);
        setControlEnabled(seekFps, !value && (checkVsync == null || !checkVsync.isChecked()));
        setControlEnabled(checkVsync, !value);
        setControlEnabled(graphicsApiPicker, !value);
        setControlEnabled(accountModePicker, !value);
        setControlEnabled(offlineAccountsPicker, !value);
        setControlEnabled(offlinePlayerName, !value);
        refreshLoaderInstallButtons();
        updateBusyVisuals(pageHome);
        updateBusyVisuals(pageProfiles);
        updateBusyVisuals(pageContent);
        updateBusyVisuals(pageLibrary);
        updateBusyVisuals(pageSettings);
        refreshLobbyMissingFilesBanner();
    }

    private void updateBusyVisuals(View view) {
        if (view == null) return;
        if (view instanceof Button || view.isClickable()) {
            // Keep permanently unavailable actions dim even after another task finishes.
            view.setAlpha((busy || !view.isEnabled()) ? 0.55f : 1.0f);
        }
        if (view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                updateBusyVisuals(group.getChildAt(i));
            }
        }
    }

    private void refreshLoaderInstallButtons() {
        if (btnInstallFabric == null || btnInstallQuilt == null) return;
        MinecraftInstaller.VersionInfo selected = selectedVersion();
        boolean stableVanilla = selected != null && "release".equals(selected.type);
        boolean enabled = stableVanilla && !busy && !versionsLoading;
        setControlEnabled(btnInstallFabric, enabled);
        setControlEnabled(btnInstallQuilt, enabled);
        float alpha = enabled ? 1.0f : 0.55f;
        btnInstallFabric.setAlpha(alpha);
        btnInstallQuilt.setAlpha(alpha);
        String description = stableVanilla
                ? "تثبيت اللودر على إصدار Minecraft المستقر المحدد."
                : "تثبيت Fabric وQuilt متاح حاليًا لإصدارات Minecraft المستقرة فقط.";
        btnInstallFabric.setContentDescription(description);
        btnInstallQuilt.setContentDescription(description);
    }

    private void setControlEnabled(View control, boolean enabled) {
        if (control != null) control.setEnabled(enabled);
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
        javaVersionPicker.setContentDescription(
                "اختيار نسخة Java لهذا البروفايل أو تركها تلقائية حسب متطلبات Minecraft.");

        String saved = profileString("javaRuntime", "auto");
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
                saveProfileSetting("javaRuntime", value);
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

    /** Chooses the first bundled runtime that satisfies Mojang's declared Java minimum. */
    private int resolveJavaRuntimeVersion(MinecraftInstaller installer,
                                          MinecraftInstaller.VersionInfo choice) throws Exception {
        return resolveJavaRuntimeVersion(installer, choice,
                profileString("javaRuntime", "auto"));
    }

    private int resolveJavaRuntimeVersion(MinecraftInstaller installer,
                                          MinecraftInstaller.VersionInfo choice,
                                          String selection) throws Exception {
        int requiredMajor = installer.getDeclaredJavaMajorVersion(choice);
        if (requiredMajor <= 0) requiredMajor = javaVersionFor(choice.id, choice.type);
        if (!"auto".equals(selection)) {
            try {
                int forced = Integer.parseInt(selection);
                boolean supported = false;
                for (int value : JAVA_VERSIONS) if (value == forced) supported = true;
                if (!supported) throw new IllegalArgumentException("اختيار Java اليدوي غير مدعوم: " + selection);
                if (forced < requiredMajor) {
                    throw new IllegalArgumentException("الإصدار " + choice.id + " يحتاج Java "
                            + requiredMajor + " أو أحدث؛ اختيارك الحالي Java " + forced + ".");
                }
                return forced;
            } catch (NumberFormatException ignored) {
                throw new IllegalArgumentException("اختيار Java اليدوي غير مدعوم: " + selection);
            }
        }
        for (int supported : JAVA_VERSIONS) {
            if (supported >= requiredMajor) return supported;
        }
        throw new IllegalArgumentException("الإصدار " + choice.id + " يحتاج Java "
                + requiredMajor + " أو أحدث، ولا توجد نسخة Runtime مناسبة مدمجة حالياً.");
    }

    private void refreshJavaOverview() {
        StringBuilder status = new StringBuilder("حالة النسخ المثبتة:\n");
        for (int version : JAVA_VERSIONS) {
            status.append("Java ").append(version).append(": ")
                    .append(javaInstalled(version) ? "مثبتة" : "غير مثبتة")
                    .append("\n");
        }
        tvJavaVersions.setText(status.toString());

        String selected = profileString("javaRuntime", "auto");
        tvJavaStatus.setText("وضع الاختيار: " +
                ("auto".equals(selected) ? "تلقائي حسب إصدار Minecraft" : "Java " + selected));
    }

    private void installSelectedJava() {
        if (busy) return;

        final MinecraftInstaller.VersionInfo choice = selectedVersion();
        final String selection = profileString("javaRuntime", "auto");
        if ("auto".equals(selection) && choice == null) {
            Toast.makeText(this,
                    "اختار إصدار Minecraft أولاً لتحديد Java المناسبة تلقائياً.",
                    Toast.LENGTH_LONG).show();
            return;
        }

        setBusy(true);
        javaProgress.setVisibility(View.VISIBLE);
        javaProgress.setIndeterminate(true);
        javaProgress.setProgress(0);
        tvJavaStatus.setText("جارٍ تحديد Java المطلوبة...");

        executor.execute(() -> {
            final int[] javaVersion = {0};
            try {
                MinecraftInstaller metadataInstaller = new MinecraftInstaller(
                        getApplicationContext(), new MinecraftInstaller.Listener() {
                    @Override public void onProgress(String message) {
                        postToUi(() -> { tvJavaStatus.setText(message); appendLog("INFO", message); });
                    }
                    @Override public void onFileProgress(String fileName, int percent) { }
                });
                javaVersion[0] = resolveJavaRuntimeVersion(metadataInstaller, choice);
                if (javaInstalled(javaVersion[0])) {
                    final int installed = javaVersion[0];
                    postToUi(() -> {
                        javaProgress.setVisibility(View.GONE);
                        tvJavaStatus.setText("Java " + installed + " مثبتة بالفعل.");
                        appendLog("INFO", "Java " + installed + " مثبتة بالفعل.");
                        refreshJavaOverview();
                        setBusy(false);
                    });
                    return;
                }

                final int installing = javaVersion[0];
                postToUi(() -> tvJavaStatus.setText(
                        "جارٍ تجهيز Java " + installing + " ARM64..."));
                installJavaBlocking(installing);
                postToUi(() -> {
                    javaProgress.setIndeterminate(false);
                    javaProgress.setProgress(100);
                    javaProgress.setVisibility(View.GONE);
                    tvJavaStatus.setText("تم تثبيت Java " + installing + " بنجاح.");
                    appendLog("INFO", "اكتمل تثبيت Java " + installing + ".");
                    refreshJavaOverview();
                    setBusy(false);
                });
            } catch (Exception e) {
                final int failedVersion = javaVersion[0];
                postToUi(() -> {
                    javaProgress.setIndeterminate(false);
                    javaProgress.setVisibility(View.GONE);
                    String prefix = failedVersion > 0 ? "Java " + failedVersion : "Java";
                    tvJavaStatus.setText("فشل التثبيت (" + prefix + "): " + e.getMessage());
                    appendLog("ERROR", "فشل التثبيت (" + prefix + "): " + e.getMessage());
                    refreshJavaOverview();
                    setBusy(false);
                });
            }
        });
    }

    /**
     * Fallback for old metadata that predates javaVersion.majorVersion.
     * Prefer the official per-version Mojang field whenever it is available.
     */
    static int javaVersionFor(String versionId, String type) {
        if ("old_beta".equals(type) || "old_alpha".equals(type)) return 8;
        String id = versionId == null ? "" : versionId;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("^(\\d+)\\.(\\d+)(?:\\.(\\d+))?").matcher(id);
        if (!m.find()) return 25;

        int major = Integer.parseInt(m.group(1));
        int minor = Integer.parseInt(m.group(2));
        int patch = m.group(3) == null ? 0 : Integer.parseInt(m.group(3));

        if (major == 1 && minor < 17) return 8;
        if (major == 1 && minor == 17) return 17; // Mojang's Java 16 minimum; Java 17 runtime is compatible.
        if (major == 1 && (minor < 20 || (minor == 20 && patch < 5))) return 17;
        if (major == 1 && minor <= 21) return 21;
        return 25;
    }

    private void installJavaBlocking(int javaVersion) throws Exception {
        installJavaBlocking(javaVersion, prefs.getString(PREF_INSTANCE_ID, "default"));
    }

    private void installJavaBlocking(int javaVersion, String logProfileId) throws Exception {
        AutoRuntimeInstaller installer = new AutoRuntimeInstaller(getApplicationContext(),
                new AutoRuntimeInstaller.Listener() {
                    @Override public void onStatus(String message) {
                        postToUi(() -> {
                            tvJavaStatus.setText(message);
                            appendLogToProfile("INFO", message, logProfileId);
                        });
                    }
                    @Override public void onProgress(int percent) {
                        postToUi(() -> {
                            if (percent < 0) javaProgress.setIndeterminate(true);
                            else { javaProgress.setIndeterminate(false); javaProgress.setProgress(percent); }
                        });
                    }
                });
        installer.installArm64(javaVersion);
    }

    private void runDiagnostics() {
        String selected = profileString("javaRuntime", "auto");
        MinecraftInstaller.VersionInfo choice = selectedVersion();
        if ("auto".equals(selected) && choice == null) {
            Toast.makeText(this, "اختار إصدار Minecraft أولاً للفحص التلقائي.", Toast.LENGTH_LONG).show();
            return;
        }
        int javaVersion = selectedJavaVersion(choice == null ? null : choice.id,
                choice == null ? null : choice.type);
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
                postToUi(() -> {
                    setBusy(false);
                    showV3MessageDialog("نتيجة فحص Java " + javaVersion,
                            "تقرير حالة بيئة Java المختارة.", report.toString());
                });
            }
        });
    }


    private boolean usesLwjgl3Version(String versionId) {
        return metadataUsesLibrary(versionId, "org.lwjgl:lwjgl:3.", 0);
    }

    /** Detects SDL3 in the selected profile or any inherited parent. */
    private boolean usesSdl3Version(String versionId) {
        return metadataUsesLibrary(versionId, "org.lwjgl:lwjgl-sdl:", 0);
    }

    private boolean metadataUsesLibrary(String versionId, String prefix, int depth) {
        if (depth > 8 || versionId == null
                || !versionId.matches("[A-Za-z0-9._+-]{1,128}")) return false;
        try {
            JSONObject metadata = readSharedVersionMetadata(versionId);
            JSONArray libraries = metadata.optJSONArray("libraries");
            if (libraries != null) {
                for (int i = 0; i < libraries.length(); i++) {
                    JSONObject library = libraries.optJSONObject(i);
                    if (library != null
                            && library.optString("name", "").startsWith(prefix)) return true;
                }
            }
            String parent = metadata.optString("inheritsFrom", "");
            if (!parent.isEmpty() && !parent.equals(versionId)) {
                return metadataUsesLibrary(parent, prefix, depth + 1);
            }
        } catch (Exception ignored) { }
        if ("org.lwjgl:lwjgl:3.".equals(prefix)) {
            java.util.regex.Matcher matcher = java.util.regex.Pattern
                    .compile("^1\\.(\\d+)").matcher(versionId);
            if (!matcher.find()) return false;
            try {
                return Integer.parseInt(matcher.group(1)) >= 13;
            } catch (NumberFormatException ignored) {
                return false;
            }
        }
        return false;
    }

    // ---------- Minecraft versions and play ----------

    private void loadVersions() {
        if (!ensureStoragePermissions() || versionsLoading) return;
        versionsLoading = true;
        refreshLoaderInstallButtons();
        btnRefresh.setEnabled(false);
        versionPicker.setEnabled(false);
        appendLog("INFO", "جارٍ تحديث قائمة إصدارات Minecraft...");
        versionExecutor.execute(() -> {
            try {
                MinecraftInstaller installer = new MinecraftInstaller(getApplicationContext(),
                        new MinecraftInstaller.Listener() {
                            @Override public void onProgress(String message) { postToUi(() -> appendLog("INFO", message)); }
                            @Override public void onFileProgress(String fileName, int percent) { }
                        });
                List<MinecraftInstaller.VersionInfo> found = installer.listAllVersions();
                postToUi(() -> {
                    versions.clear();
                    versions.addAll(found);
                    MinecraftInstaller.VersionInfo latestRelease = null;
                    for (MinecraftInstaller.VersionInfo v : found) {
                        if (latestRelease == null && "release".equals(v.type)) latestRelease = v;
                    }
                    versionPicker.setAdapter(versionAutoCompleteAdapter(found));
                    String savedVersion = profileString("minecraftVersion", "");
                    String selectedLabel = null;
                    if (!savedVersion.isEmpty()) {
                        for (MinecraftInstaller.VersionInfo v : found) {
                            if (v.id.equals(savedVersion)) {
                                selectedLabel = versionPickerLabel(v);
                                break;
                            }
                        }
                    }
                    if (selectedLabel == null && !savedVersion.isEmpty()) {
                        selectedLabel = selectedVersionDisplay();
                        if (selectedLabel.isEmpty()) selectedLabel = savedVersion;
                    }
                    if (selectedLabel == null && latestRelease != null) {
                        selectedLabel = versionPickerLabel(latestRelease);
                        saveProfileSetting("minecraftVersion", latestRelease.id);
                    }
                    if (selectedLabel != null) {
                        versionPicker.setText(selectedLabel, false);
                    }
                    versionPicker.setOnItemClickListener((parent, view, position, id) -> {
                        Object selected = parent.getItemAtPosition(position);
                        if (selected instanceof VersionPickerItem) {
                            selectInstalledVersionForProfile(
                                    ((VersionPickerItem) selected).version);
                        }
                        refreshLoaderInstallButtons();
                    });
                    updateVersionBarDisplay();
                    refreshDashboardSummary();
                    versionsLoading = false;
                    refreshLoaderInstallButtons();
                    btnRefresh.setEnabled(!busy);
                    versionPicker.setEnabled(!busy);
                    appendLog("INFO", "الإصدارات جاهزة: " + found.size() + ".");
                });
            } catch (Exception e) {
                postToUi(() -> {
                    versionsLoading = false;
                    refreshLoaderInstallButtons();
                    btnRefresh.setEnabled(!busy);
                    versionPicker.setEnabled(!busy);
                    appendLog("ERROR", "تعذر جلب الإصدارات: " + e.getMessage());
                });
            }
        });
    }

    private MinecraftInstaller.VersionInfo selectedVersion() {
        String savedId = profileString("minecraftVersion", "").trim();
        MinecraftInstaller.VersionInfo listedVersion = null;
        if (!savedId.isEmpty()) {
            for (MinecraftInstaller.VersionInfo version : versions) {
                if (version.id.equals(savedId)) { listedVersion = version; break; }
            }
        }
        if (listedVersion == null) {
            String selectedText = versionPicker == null ? "" : versionPicker.getText().toString().trim();
            for (MinecraftInstaller.VersionInfo version : versions) {
                if (version.toString().equals(selectedText) || version.id.equals(selectedText)) {
                    listedVersion = version;
                    break;
                }
            }
        }
        String candidate = listedVersion == null ? savedId : listedVersion.id;
        if (candidate.isEmpty() || !candidate.matches("[A-Za-z0-9._+-]{1,128}")) return null;
        try {
            JSONObject metadata = readSharedVersionMetadata(candidate);
            String installedLoader = detectInstalledLoader(metadata);
            if ("unknown".equals(installedLoader)) {
                if (listedVersion != null && isSupportedVanillaVersionType(listedVersion.type)
                        && listedVersion.url != null && listedVersion.url.startsWith("https://")
                        && "vanilla".equals(currentProfileLoader())) return listedVersion;
                return null;
            }
            if ("forge".equals(installedLoader) || "neoforge".equals(installedLoader)) return null;
            if ("fabric".equals(installedLoader) || "quilt".equals(installedLoader)) {
                if (!hasValidVanillaParent(metadata)) return null;
                return new MinecraftInstaller.VersionInfo(candidate, installedLoader,
                        listedVersion == null ? "" : listedVersion.url);
            }
            if (!"vanilla".equals(installedLoader)) return null;
            return new MinecraftInstaller.VersionInfo(candidate,
                    metadata.optString("type", "release"),
                    listedVersion == null ? "" : listedVersion.url);
        } catch (Exception ignored) {
            if (listedVersion != null && isSupportedVanillaVersionType(listedVersion.type)
                    && listedVersion.url != null && listedVersion.url.startsWith("https://")
                    && "vanilla".equals(currentProfileLoader())) return listedVersion;
            return null;
        }
    }

    /** Main action: make sure Java and the selected version are ready, then open the game. */
    private void playSelected() {
        if (!ensureStoragePermissions()) return;
        if (busy) return;
        final MinecraftInstaller.VersionInfo choice = selectedVersion();
        if (choice == null) {
            String selectedId = profileString("minecraftVersion", "");
            if (selectedId.isEmpty() && versionPicker != null) {
                selectedId = versionPicker.getText().toString().trim();
            }
            try {
                String detected = detectInstalledLoader(readSharedVersionMetadata(selectedId));
                if ("forge".equals(detected) || "neoforge".equals(detected)) {
                    Toast.makeText(this,
                            "الإصدار موجود، لكن تشغيل " + detected
                                    + " لسه مش متاح في مسار التشغيل الحالي.",
                            Toast.LENGTH_LONG).show();
                    return;
                }
            } catch (Exception ignored) { }
            Toast.makeText(this, "اختار إصدار متوافق مع البروفايل الحالي من سهم الإصدارات.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        String selectedLoader = "fabric".equals(choice.type) ? "fabric"
                : "quilt".equals(choice.type) ? "quilt" : "vanilla";
        String profileLoader = currentProfileLoader();
        if ("unknown".equals(profileLoader)) {
            Toast.makeText(this,
                    "مش قادر أتحقق من ملف اللودر أو نسخة Minecraft الأساسية داخل البروفايل. أعد تثبيت الإصدار أو اللودر.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        if (!"vanilla".equals(profileLoader) && !isSupportedModrinthLoader(profileLoader)) {
            Toast.makeText(this,
                    "اللودر " + profileLoader + " لسه مش مدعوم في مسار التشغيل الحالي. استخدم Vanilla أو Fabric أو Quilt.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        if (!selectedLoader.equals(profileLoader)) {
            Toast.makeText(this,
                    "الإصدار المحدد مش مطابق للودر البروفايل (" + profileLoader + "). اختار إصدارًا مناسبًا أو غيّر البروفايل.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        final String launchInstanceId = prefs.getString(PREF_INSTANCE_ID, "default");
        final String launchJavaSelection = profileString("javaRuntime", "auto");
        final int launchRamMb = selectedProfileRamMb();
        final int launchScalePercent = profileInt("resolutionScalePercent", SCALE_DEFAULT_PERCENT);
        final int launchFpsLimit = profileInt("fpsLimit", 45);
        final boolean launchFpsVsync = profileBoolean("fpsVsync", false);
        final String launchPlayerName = prefs.getString(PREF_SELECTED_OFFLINE_ACCOUNT,
                prefs.getString(PREF_PLAYER, "Player"));
        saveProfileSetting("minecraftVersion", choice.id);

        setBusy(true);
        beginDownloadBar("تجهيز Minecraft " + choice.id, this::playSelected);
        playProgress.setVisibility(View.VISIBLE);
        playProgress.setIndeterminate(true);
        tvPlayStatus.setText("جارٍ التجهيز للإصدار " + choice.id + "...");
        executor.execute(() -> {
            final int[] javaVersion = {0};
            try {
                MinecraftInstaller installer = new MinecraftInstaller(getApplicationContext(),
                        new MinecraftInstaller.Listener() {
                            @Override public void onProgress(String message) {
                                postToUi(() -> { tvPlayStatus.setText(message); appendLogToProfile("INFO", message, launchInstanceId); });
                            }
                            @Override public void onFileProgress(String fileName, int percent) {
                                postToUi(() -> {
                                    playProgress.setIndeterminate(percent < 0);
                                    if (percent >= 0) playProgress.setProgress(percent);
                                    tvPlayStatus.setText("تنزيل " + fileName + (percent >= 0 ? " — " + percent + "%" : ""));
                                });
                            }
                            @Override public void onDownloadProgress(String fileName, long downloaded, long total) {
                                updateDownloadBar(fileName, downloaded, total);
                            }
                        });
                javaVersion[0] = resolveJavaRuntimeVersion(installer, choice, launchJavaSelection);
                if (!javaInstalled(javaVersion[0])) {
                    final int requiredRuntime = javaVersion[0];
                    postToUi(() -> tvPlayStatus.setText("تنزيل Java " + requiredRuntime + " أولاً..."));
                    installJavaBlocking(requiredRuntime, launchInstanceId);
                }
                String version;
                if ("fabric".equals(choice.type)) {
                    new FabricInstaller(installer).prepareForLaunch(choice.id);
                    version = choice.id;
                } else if ("quilt".equals(choice.type)) {
                    new QuiltInstaller(installer).prepareForLaunch(choice.id);
                    version = choice.id;
                } else {
                    version = installer.installVersion(choice);
                }
                try {
                    int appliedVideoOptions = ShaderPackPerformanceAssistant.applyMinecraftOptions(
                            instanceManager.getGameDirectory(launchInstanceId),
                            launchFpsLimit, launchFpsVsync, false);
                    if (appliedVideoOptions > 0) {
                        postToUi(() -> appendLogToProfile("INFO",
                                "تم تطبيق " + appliedVideoOptions + " إعداد FPS/VSync على options.txt.",
                                launchInstanceId));
                    }
                } catch (Exception videoOptionsError) {
                    postToUi(() -> appendLogToProfile("WARN",
                            "تعذر تطبيق FPS/VSync على options.txt: "
                                    + videoOptionsError.getMessage(), launchInstanceId));
                }
                postToUi(() -> {
                    playProgress.setIndeterminate(false);
                    playProgress.setProgress(100);
                    tvPlayStatus.setText("جاهز للتشغيل: " + version);
                    completeDownloadBar("تم تجهيز ملفات اللعبة والمكتبات.");
                    appendLogToProfile("INFO", "الإصدار " + version + " جاهز، يتم فتح اللعبة.", launchInstanceId);
                    setBusy(false);
                    Intent game = new Intent(this, GameActivity.class);
                    game.putExtra("version_id", version);
                    game.putExtra("java_version", javaVersion[0]);
                    game.putExtra("ram_mb", launchRamMb);
                    game.putExtra("scale_factor_percent", launchScalePercent);
                    game.putExtra("uses_lwjgl3", usesLwjgl3Version(version));
                    game.putExtra("uses_sdl3", usesSdl3Version(version));
                    game.putExtra("instance_id", launchInstanceId);
                    game.putExtra("offline_player_name", launchPlayerName);
                    logLauncherMemory("before-game", launchInstanceId);
                    awaitingGameReturn = true;
                    startActivity(game);
                });
            } catch (Exception e) {
                failDownloadBar("Minecraft " + choice.id, e.getMessage(), this::playSelected);
                postToUi(() -> {
                    playProgress.setIndeterminate(false);
                    playProgress.setVisibility(View.GONE);
                    tvPlayStatus.setText("توقف التجهيز: " + e.getMessage());
                    appendLogToProfile("ERROR", "فشل تجهيز اللعب: " + e.getMessage(), launchInstanceId);
                    setBusy(false);
                });
            }
        });
    }

    // ---------- V2 profile management ----------

    private Object readProfileSetting(String key, Object fallback) {
        if (instanceManager == null) return fallback;
        try {
            String id = prefs.getString(PREF_INSTANCE_ID, "default");
            org.json.JSONObject metadata = instanceManager.getMetadata(id);
            if ("minecraftVersion".equals(key) && metadata.has("minecraftVersion")) {
                // An explicitly empty version belongs to this profile; never borrow another
                // profile's legacy SharedPreferences value as a fallback.
                return metadata.optString("minecraftVersion", "");
            }
            org.json.JSONObject settings = metadata.optJSONObject("settings");
            return settings != null && settings.has(key) ? settings.get(key) : fallback;
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private int profileInt(String key, int fallback) {
        Object value = readProfileSetting(key, fallback);
        return value instanceof Number ? ((Number) value).intValue() : fallback;
    }

    private boolean profileBoolean(String key, boolean fallback) {
        Object value = readProfileSetting(key, fallback);
        return value instanceof Boolean ? (Boolean) value : fallback;
    }

    private String profileString(String key, String fallback) {
        Object value = readProfileSetting(key, fallback);
        return value instanceof String ? (String) value : fallback;
    }

    private void saveProfileSetting(String key, Object value) {
        try {
            String id = prefs.getString(PREF_INSTANCE_ID, "default");
            instanceManager.setProfileSetting(id, key, value);
            if ("javaRuntime".equals(key)) prefs.edit().putString(PREF_JAVA_SELECTION, String.valueOf(value)).apply();
            else if ("minecraftVersion".equals(key)) prefs.edit().putString(PREF_MINECRAFT_VERSION, String.valueOf(value)).apply();
            else if ("resolutionScalePercent".equals(key)) prefs.edit().putInt(PREF_SCALE_FACTOR, ((Number) value).intValue()).apply();
            else if ("fpsLimit".equals(key)) prefs.edit().putInt(PREF_FPS_LIMIT, ((Number) value).intValue()).apply();
            else if ("fpsVsync".equals(key)) prefs.edit().putBoolean(PREF_FPS_VSYNC, (Boolean) value).apply();
            else if ("graphicsApi".equals(key)) prefs.edit().putString(PREF_GRAPHICS_API, String.valueOf(value)).apply();
        } catch (Exception error) {
            appendLog("ERROR", "تعذر حفظ إعداد البروفايل " + key + ": " + error.getMessage());
            Toast.makeText(this, "تعذر حفظ الإعداد داخل البروفايل.", Toast.LENGTH_SHORT).show();
        }
    }

    private void applySelectedProfileSettingsToUi() {
        int ram = selectedProfileRamMb();
        seekRam.setProgress(Math.max(0, Math.min(seekRam.getMax(), (ram - RAM_MIN_MB) / RAM_STEP_MB)));
        int scale = profileInt("resolutionScalePercent", SCALE_DEFAULT_PERCENT);
        seekScale.setProgress(Math.max(0, Math.min(seekScale.getMax(), scale - SCALE_MIN_PERCENT)));
        int fps = profileInt("fpsLimit", 45);
        int fpsIndex = 1;
        for (int i = 0; i < FPS_LIMITS.length; i++) if (FPS_LIMITS[i] == fps) fpsIndex = i;
        seekFps.setProgress(fpsIndex);
        checkVsync.setChecked(profileBoolean("fpsVsync", false));
        String graphics = profileString("graphicsApi", "auto");
        for (int i = 0; i < GRAPHICS_API_VALUES.length; i++) {
            if (GRAPHICS_API_VALUES[i].equals(graphics)) { graphicsApiPicker.setSelection(i); break; }
        }
        String java = profileString("javaRuntime", "auto");
        int javaPosition = 0;
        if (!"auto".equals(java)) {
            try {
                int version = Integer.parseInt(java);
                for (int i = 0; i < JAVA_VERSIONS.length; i++) if (JAVA_VERSIONS[i] == version) javaPosition = i + 1;
            } catch (NumberFormatException ignored) { }
        }
        javaVersionPicker.setSelection(javaPosition);
        String version = profileString("minecraftVersion", "");
        // Always clear the old profile selection when the new profile has no version yet.
        versionPicker.setText(version, false);
        updateFpsSummary();
        updateScaleFactorValue(scale);
        updateGraphicsApiHint(graphicsApiPicker.getSelectedItemPosition());
        refreshJavaOverview();
        refreshDashboardSummary();
        refreshShaderPerformanceStatus();
        TextView settingsSubtitle = findViewById(R.id.tvSettingsPageSubtitle);
        if (settingsSubtitle != null) {
            settingsSubtitle.setText("إعدادات Java والأداء للبروفايل "
                    + currentProfileDisplayName()
                    + ". حسابات Offline محفوظة بشكل مستقل في اللانشر.");
        }
    }

    private String currentProfileDisplayName() {
        String profileId = prefs == null
                ? "default" : prefs.getString(PREF_INSTANCE_ID, "default");
        try {
            JSONObject metadata = instanceManager == null ? null : instanceManager.getMetadata(profileId);
            if (metadata != null) {
                String name = metadata.optString("name", "").trim();
                if (!name.isEmpty()) return name;
            }
        } catch (Exception ignored) { }
        return profileId;
    }

    private void refreshDashboardSummary() {
        if (tvDashboardProfile == null) return;
        tvDashboardProfile.setText(usedSystemRamSummary());
        String selectedVersion = selectedMinecraftGameVersion();
        if (selectedVersion.isEmpty()) selectedVersion = profileString("minecraftVersion", "");
        if (selectedVersion.isEmpty()) selectedVersion = "اختار إصدار";
        String versionDisplay = selectedVersionDisplay();
        tvDashboardVersion.setText(versionDisplay.isEmpty() ? selectedVersion : versionDisplay);
        if (tvDashboardRam != null) tvDashboardRam.setText(selectedProfileRamMb() + " MB");
        String javaRuntime = profileString("javaRuntime", "auto");
        tvDashboardJava.setText("auto".equals(javaRuntime) ? "تلقائي" : "Java " + javaRuntime);
        updateProfileDockSummary();
        updateSelectedLoaderIcon();
        if (tvLobbyVersion != null) {
            String display = selectedVersionDisplay();
            tvLobbyVersion.setText(display.isEmpty() ? selectedVersion : display);
        }
        if (tvLobbyRuntimeInfo != null) {
            String runtime = profileString("javaRuntime", "auto");
            String javaLabel = "auto".equalsIgnoreCase(runtime) ? "Java تلقائي" : "Java " + runtime;
            String loader = currentProfileLoader();
            String loaderLabel;
            if ("vanilla".equals(loader)) loaderLabel = "Vanilla";
            else if ("fabric".equals(loader)) loaderLabel = "Fabric";
            else if ("quilt".equals(loader)) loaderLabel = "Quilt";
            else if ("forge".equals(loader)) loaderLabel = "Forge";
            else if ("neoforge".equals(loader)) loaderLabel = "NeoForge";
            else loaderLabel = "لودر غير متحقق";
            tvLobbyRuntimeInfo.setText(loaderLabel + " • " + javaLabel);
        }
        if(tvLobbyRam!=null)tvLobbyRam.setText(selectedProfileRamMb()+" MB");
        if (ivLobbyLoader != null) {
            String loader = currentProfileLoader();
            if ("unknown".equals(loader)) loader = declaredProfileLoader();
            ivLobbyLoader.setImageResource(loaderIconResource(loader));
        }
        refreshLobbyMissingFilesBanner();
        applyLoaderAccent();
    }

    private String usedSystemRamSummary() {
        try {
            ActivityManager manager = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
            if (manager != null) {
                manager.getMemoryInfo(info);
                long total = info.totalMem;
                long used = Math.max(0L, total - info.availMem);
                return String.format(Locale.US, "%.2f GB / %.2f GB",
                        used / 1073741824.0, total / 1073741824.0);
            }
        } catch (Exception ignored) { }
        return "غير متاح";
    }

    private String selectedVersionDisplay() {
        String versionId = profileString("minecraftVersion", "").trim();
        if (versionId.isEmpty()) return "";
        String loader = currentProfileLoader();
        if ("unknown".equals(loader)) loader = declaredProfileLoader();
        String displayVersion = versionId;
        if (!"vanilla".equals(loader)) {
            try {
                String inherited = readSharedVersionMetadata(versionId)
                        .optString("inheritsFrom", "").trim();
                if (inherited.matches("[A-Za-z0-9._+-]{1,128}")
                        && !"null".equalsIgnoreCase(inherited)) displayVersion = inherited;
            } catch (Exception ignored) { }
        }
        String label;
        if ("fabric".equals(loader)) label = "Fabric";
        else if ("quilt".equals(loader)) label = "Quilt";
        else if ("forge".equals(loader)) label = "Forge";
        else if ("neoforge".equals(loader)) label = "NeoForge";
        else {
            String type = "release";
            try {
                type = readSharedVersionMetadata(versionId).optString("type", "release");
            } catch (Exception ignored) { }
            label = "snapshot".equals(type) ? "Snapshot"
                    : "old_beta".equals(type) ? "Beta قديم"
                    : "old_alpha".equals(type) ? "Alpha قديم" : "Release";
        }
        return displayVersion + " • " + label;
    }

    private void updateSelectedLoaderIcon() {
        if (ivSelectedLoader == null) return;
        String loader = currentProfileLoader();
        if ("unknown".equals(loader)) loader = declaredProfileLoader();
        ivSelectedLoader.setImageResource(loaderIconResource(loader));
        ivSelectedLoader.setContentDescription("نوع الإصدار: " + loader);
    }

    private int selectedProfileRamMb() {
        int fallback = recommendedRamMb();
        if (instanceManager == null) return fallback;
        try {
            String id = prefs.getString(PREF_INSTANCE_ID, "default");
            int configured = instanceManager.getMetadata(id).optInt("ramMb", fallback);
            return Math.max(RAM_MIN_MB, Math.min(ramMaxMb(), configured));
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private void ensureSelectedInstance() throws Exception {
        List<String> ids = instanceManager.listInstanceIds();
        if (ids.isEmpty()) {
            instanceManager.createInstance("default", "الأساسي",
                    profileString("minecraftVersion", prefs.getString(PREF_MINECRAFT_VERSION, "")), "vanilla",
                    prefs.getInt(PREF_RAM, recommendedRamMb()));
            ids = instanceManager.listInstanceIds();
        }
        String selected = prefs.getString(PREF_INSTANCE_ID, "default");
        if (!ids.contains(selected)) selected = ids.get(0);
        prefs.edit().putString(PREF_INSTANCE_ID, selected).apply();
    }

    private void showInstanceManager() {
        openProfileActionsId = "";
        if (instanceManager == null || profileScreenContent == null) return;
        try {
            profileScreenContent.removeAllViews();
            addScreenIntro(profileScreenContent, "مساحات لعبك",
                    "اختار عالم محفوظ أو اعمل بروفايل جديد. كل واحد ليه إعداداته وموداته لوحده.");

            LinearLayout actionRow = new LinearLayout(this);
            actionRow.setOrientation(LinearLayout.HORIZONTAL);
            Button create = createScreenButton("＋ بروفايل جديد", true,
                    v -> promptInstanceName(false));
            Button importButton = createScreenButton("استيراد ZIP", false,
                    v -> chooseProfileImport());
            actionRow.addView(create, new LinearLayout.LayoutParams(0, uiDp(48), 1f));
            LinearLayout.LayoutParams importParams = new LinearLayout.LayoutParams(0, uiDp(48), 1f);
            importParams.leftMargin = uiDp(8);
            actionRow.addView(importButton, importParams);
            profileScreenContent.addView(actionRow);

            List<String> ids = instanceManager.listInstanceIds();
            String selected = prefs.getString(PREF_INSTANCE_ID, "default");
            if (ids.isEmpty()) {
                addPickerCardGap(profileScreenContent);
                profileScreenContent.addView(createLauncherPickerCard(
                        "＋", "لسه مفيش بروفايلات", "ابدأ بإنشاء أول مساحة لعب."));
                return;
            }

            for (String id : ids) {
                JSONObject metadata = instanceManager.getMetadata(id);
                String name = metadata.optString("name", id);
                String version = metadata.optString("minecraftVersion", "");
                String loader = metadata.optString("loader", "vanilla");
                int ram = metadata.optInt("ramMb", 512);
                boolean active = id.equals(selected);
                String details = (version.isEmpty() ? "اختار إصدار" : "Minecraft " + version)
                        + "  •  " + loader + "  •  " + ram + " MB RAM"
                        + (active ? "  •  محدد دلوقتي" : "");
                LinearLayout card = createLauncherPickerCard(
                        active ? "✓" : "▣", name, details);
                if (active) card.setBackgroundResource(R.drawable.bg_dashboard_tile_accent);
                makeCardActionable(card, name, details, v -> {
                    prefs.edit().putString(PREF_INSTANCE_ID, id).apply();
                    applySelectedProfileSettingsToUi();
                    appendLog("INFO", "تم اختيار البروفايل: " + id);
                    showProfileActions(id);
                });
                LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                cardParams.topMargin = uiDp(10);
                profileScreenContent.addView(card, cardParams);
            }
        } catch (Exception error) {
            Toast.makeText(this, "تعذر عرض البروفايلات: " + error.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    private void showProfileActions(String profileId) {
        openProfileActionsId = profileId == null ? "" : profileId;
        try {
            profileScreenContent.removeAllViews();
            JSONObject metadata = instanceManager.getMetadata(profileId);
            addScreenIntro(profileScreenContent,
                    metadata.optString("name", profileId),
                    "إدارة مستقلة للبروفايل • " + profileId);

            Button back = createScreenButton("← كل البروفايلات", false,
                    v -> showInstanceManager());
            profileScreenContent.addView(back);

            addPickerCardGap(profileScreenContent);
            String version = metadata.optString("minecraftVersion", "").trim();
            if (version.isEmpty()) version = "غير محدد";
            String loader = metadata.optString("loader", "vanilla");
            int ram = metadata.optInt("ramMb", recommendedRamMb());
            profileScreenContent.addView(createLauncherPickerCard(
                    "✓", "ملخص البروفايل",
                    "Minecraft " + version + "  •  " + loader + "  •  " + ram + " MB RAM"));

            final String[] titles = {"تعديل البيانات", "نسخ البروفايل", "تصدير ZIP", "حذف البروفايل"};
            final String[] subtitles = {
                    "الاسم والإصدار والـ loader والرام",
                    "نسخة مستقلة من إعداداتك وعالمك",
                    "احفظ البروفايل وانقله لجهاز تاني",
                    "حذف البروفايل وكل ملفاته نهائيًا"
            };
            final String[] glyphs = {"✎", "▣", "⇧", "×"};
            for (int i = 0; i < titles.length; i++) {
                final int action = i;
                LinearLayout card = createLauncherPickerCard(glyphs[i], titles[i], subtitles[i]);
                if (i == 3) card.setBackgroundResource(R.drawable.bg_dashboard_tile_danger);
                makeCardActionable(card, titles[i], subtitles[i], v -> {
                    if (action == 0) editProfileMetadata(profileId);
                    else if (action == 1) promptInstanceName(true, profileId);
                    else if (action == 2) chooseProfileExport(profileId);
                    else confirmDeleteProfile(profileId);
                });
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                params.topMargin = uiDp(9);
                profileScreenContent.addView(card, params);
            }
        } catch (Exception error) {
            Toast.makeText(this, "تعذر فتح البروفايل: " + error.getMessage(),
                    Toast.LENGTH_LONG).show();
            showInstanceManager();
        }
    }

    private void editProfileMetadata(String profileId) {
        try {
            JSONObject metadata = instanceManager.getMetadata(profileId);
            LinearLayout form = new LinearLayout(this);
            form.setOrientation(LinearLayout.VERTICAL);
            form.setPadding(0, uiDp(4), 0, uiDp(8));

            TextView note = createV3Caption("التغييرات تحدّث بيانات البروفايل ولا تحذف العوالم أو المودات. اختيار اللودر هنا لا يثبّته.");
            form.addView(note);

            EditText name = new EditText(this);
            name.setSingleLine(true);
            name.setHint("اسم البروفايل");
            name.setContentDescription("اسم البروفايل الظاهر في قائمة المساحات.");
            name.setText(metadata.optString("name", profileId));
            name.setTextColor(0xFFF4FBF6);
            name.setHintTextColor(0xFF789382);
            name.setBackground(v3InputBackground());
            name.setPadding(uiDp(13), uiDp(10), uiDp(13), uiDp(10));
            form.addView(name, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, uiDp(48)));

            EditText version = new EditText(this);
            version.setSingleLine(true);
            version.setHint("إصدار Minecraft (مثال: 1.20.1 أو 24w14a)");
            version.setTextDirection(View.TEXT_DIRECTION_LTR);
            version.setContentDescription("معرّف إصدار Minecraft الرسمي الذي سيستخدمه البروفايل.");
            version.setText(metadata.optString("minecraftVersion", ""));
            version.setTextColor(0xFFF4FBF6);
            version.setHintTextColor(0xFF789382);
            version.setBackground(v3InputBackground());
            version.setPadding(uiDp(13), uiDp(10), uiDp(13), uiDp(10));
            LinearLayout.LayoutParams versionParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, uiDp(48));
            versionParams.topMargin = uiDp(8);
            form.addView(version, versionParams);

            form.addView(createV3Caption("نوع اللودر"));
            String[] loaderValues = {"vanilla", "fabric", "quilt", "forge", "neoforge"};
            String[] loaderLabels = {
                    "Vanilla", "Fabric", "Quilt",
                    "Forge (غير مدعوم للتشغيل)", "NeoForge (غير مدعوم للتشغيل)"
            };
            Spinner loader = new Spinner(this);
            ArrayAdapter<String> loaderAdapter = new ArrayAdapter<>(
                    this, android.R.layout.simple_spinner_item, loaderLabels);
            loaderAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            loader.setAdapter(loaderAdapter);
            styleV3Spinner(loader);
            loader.setContentDescription(
                    "اختيار نوع اللودر. Vanilla وFabric وQuilt متاحة حسب الإصدار؛ Forge وNeoForge غير مدعومين للتشغيل.");
            String currentLoader = metadata.optString("loader", "vanilla");
            for (int index = 0; index < loaderValues.length; index++) {
                if (loaderValues[index].equals(currentLoader)) {
                    loader.setSelection(index);
                    break;
                }
            }
            form.addView(loader, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, uiDp(48)));

            form.addView(createV3Caption("حد الذاكرة بالميجابايت"));
            EditText ram = new EditText(this);
            ram.setSingleLine(true);
            ram.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
            ram.setTextDirection(View.TEXT_DIRECTION_LTR);
            ram.setContentDescription("حد الذاكرة المخصصة لهذا البروفايل بالميجابايت.");
            ram.setHint("512 - 8192");
            ram.setText(String.valueOf(metadata.optInt("ramMb", recommendedRamMb())));
            ram.setTextColor(0xFFF4FBF6);
            ram.setHintTextColor(0xFF789382);
            ram.setBackground(v3InputBackground());
            ram.setPadding(uiDp(13), uiDp(10), uiDp(13), uiDp(10));
            form.addView(ram, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, uiDp(48)));

            showV3FormPanel("تعديل بيانات البروفايل",
                    "تقدر تعدّل الاسم والإصدار واللودر وحد الرام بدون المساس بمحتويات البروفايل.",
                    form, "حفظ التغييرات", () -> {
                        try {
                            int ramMb = Integer.parseInt(ram.getText().toString().trim());
                            int loaderPosition = Math.max(0, Math.min(
                                    loaderValues.length - 1, loader.getSelectedItemPosition()));
                            instanceManager.updateMetadata(profileId, name.getText().toString(),
                                    version.getText().toString(), loaderValues[loaderPosition], ramMb);
                            if (profileId.equals(prefs.getString(PREF_INSTANCE_ID, "default"))) {
                                prefs.edit().putString(PREF_MINECRAFT_VERSION,
                                        version.getText().toString().trim()).putInt(PREF_RAM, ramMb).apply();
                                applySelectedProfileSettingsToUi();
                            }
                            appendLog("INFO", "تم تحديث بيانات البروفايل: " + profileId);
                            Toast.makeText(this, "تم حفظ بيانات البروفايل.", Toast.LENGTH_LONG).show();
                            showProfileActions(profileId);
                        } catch (Exception error) {
                            Toast.makeText(this, "تعذر حفظ البيانات: " + error.getMessage(),
                                    Toast.LENGTH_LONG).show();
                        }
                    });
        } catch (Exception error) {
            Toast.makeText(this, "تعذر فتح بيانات البروفايل: " + error.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }


    private void confirmDeleteProfile(String profileId) {
        String displayName = profileId;
        try {
            displayName = instanceManager.getMetadata(profileId).optString("name", profileId);
        } catch (Exception ignored) { }
        final String confirmedName = displayName;
        showV3ConfirmDialog("حذف البروفايل",
                "هتحذف نهائيًا بروفايل " + confirmedName + " (" + profileId + ")"
                        + " وكل العوالم والمودات والإعدادات الموجودة جواه. مش هتقدر ترجع البيانات دي إلا لو عندك نسخة ZIP.",
                "حذف نهائي", () -> {
                    setBusy(true);
                    executor.execute(() -> {
                        try {
                            instanceManager.deleteInstance(profileId);
                            List<String> remaining = instanceManager.listInstanceIds();
                            postToUi(() -> {
                                boolean deletedSelection = profileId.equals(
                                        prefs.getString(PREF_INSTANCE_ID, "default"));
                                if (deletedSelection && !remaining.isEmpty()) {
                                    prefs.edit().putString(PREF_INSTANCE_ID, remaining.get(0)).apply();
                                    applySelectedProfileSettingsToUi();
                                }
                                appendLog("INFO", "Deleted profile: " + profileId);
                                setBusy(false);
                                Toast.makeText(this, "تم حذف البروفايل.", Toast.LENGTH_LONG).show();
                                if (currentPage == PAGE_PROFILES) showInstanceManager();
                            });
                        } catch (Exception error) {
                            postToUi(() -> {
                                setBusy(false);
                                Toast.makeText(this, "تعذر حذف البروفايل: " + error.getMessage(),
                                        Toast.LENGTH_LONG).show();
                            });
                        }
                    });
                });
    }


    private void chooseProfileExport(String profileId) {
        pendingProfileExportId = profileId;
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/zip");
        intent.putExtra(Intent.EXTRA_TITLE, "LiteJava-" + profileId + ".zip");
        startActivityForResult(intent, REQ_EXPORT_PROFILE);
    }

    private void chooseProfileJsonExport(String profileId) {
        pendingProfileJsonExportId = profileId;
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/json");
        intent.putExtra(Intent.EXTRA_TITLE, "LiteJava-" + profileId + ".json");
        startActivityForResult(intent, REQ_EXPORT_PROFILE_JSON);
    }

    private void chooseProfileImport() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/zip");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivityForResult(intent, REQ_IMPORT_PROFILE);
    }

    private void promptProfileImportName(Uri archiveUri) {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(0, uiDp(4), 0, uiDp(8));
        form.addView(createV3SectionCard("⇧", "استيراد بروفايل",
                "سيتم استيراد بيانات اللعبة فقط من غير تنزيل مكتبات أو Java من جديد."));
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setFilters(new android.text.InputFilter[] {
                new android.text.InputFilter.LengthFilter(80)
        });
        input.setHint("اسم البروفايل الجديد (إنجليزي أو أرقام)");
        input.setTextColor(0xFFF4FBF6);
        input.setHintTextColor(0xFF789382);
        input.setBackground(v3InputBackground());
        input.setPadding(uiDp(13), uiDp(10), uiDp(13), uiDp(10));
        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, uiDp(50));
        inputParams.topMargin = uiDp(10);
        form.addView(input, inputParams);

        showV3FormPanel("استيراد بروفايل",
                "اكتب الاسم الذي سيظهر في قائمة البروفايلات.", form, "استيراد ZIP", () -> {
                    String name = input.getText().toString().trim();
                    String id = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]+", "-")
                            .replaceAll("^-+|-+$", "");
                    if (name.isEmpty() || name.length() > 80 || containsControlCharacters(name)
                            || id.isEmpty() || !id.matches("[a-z0-9][a-z0-9._-]{0,63}")) {
                        Toast.makeText(this, "اكتب اسم صالح من حروف إنجليزية أو أرقام.",
                                Toast.LENGTH_LONG).show();
                        return;
                    }
                    final String startingSelection = prefs.getString(PREF_INSTANCE_ID, "default");
                    setBusy(true);
                    executor.execute(() -> {
                        try (InputStream inputStream = getContentResolver().openInputStream(archiveUri)) {
                            if (inputStream == null) throw new IOException("تعذر قراءة ملف ZIP.");
                            ProfileArchiveManager.importProfile(
                                    inputStream, instanceManager.getInstancesRoot(), id, name);
                            postToUi(() -> {
                                boolean selectionUnchanged = startingSelection.equals(
                                        prefs.getString(PREF_INSTANCE_ID, "default"));
                                if (selectionUnchanged) {
                                    prefs.edit().putString(PREF_INSTANCE_ID, id).apply();
                                    applySelectedProfileSettingsToUi();
                                }
                                appendLogToProfile("INFO", "Imported profile archive: " + id, id);
                                setBusy(false);
                                Toast.makeText(this, "تم استيراد البروفايل: " + id,
                                        Toast.LENGTH_LONG).show();
                                if (currentPage == PAGE_PROFILES) {
                                    if (selectionUnchanged) showProfileActions(id);
                                    else showInstanceManager();
                                }
                            });
                        } catch (Exception error) {
                            postToUi(() -> {
                                setBusy(false);
                                Toast.makeText(this, "فشل استيراد البروفايل: "
                                        + error.getMessage(), Toast.LENGTH_LONG).show();
                                appendLog("ERROR", "Profile import failed: " + error);
                            });
                        }
                    });
                });
    }


    private void exportProfileJsonTo(Uri uri, String profileId) {
        setBusy(true);
        executor.execute(() -> {
            try {
                JSONObject metadata = instanceManager.getMetadata(profileId);
                JSONObject export = new JSONObject();
                export.put("format", "LiteJavaLauncher.ProfileMetadata");
                export.put("schemaVersion", 1);
                export.put("metadata", metadata);
                JSONArray folders = new JSONArray();
                String[] names = {"mods", "resourcepacks", "shaderpacks", "config", "saves", "logs", "screenshots", "crash-reports"};
                for (String name : names) {
                    File directory = profileContentDirectory(profileId, name);
                    JSONObject folder = new JSONObject();
                    folder.put("name", name);
                    JSONArray entries = new JSONArray();
                    File[] children = directory.listFiles();
                    if (children != null) {
                        for (File child : children) {
                            JSONObject item = new JSONObject();
                            item.put("name", child.getName());
                            item.put("directory", child.isDirectory());
                            item.put("bytes", child.isFile() ? child.length() : 0);
                            entries.put(item);
                        }
                    }
                    folder.put("items", entries);
                    folders.put(folder);
                }
                export.put("folders", folders);
                try (OutputStream output = getContentResolver().openOutputStream(uri)) {
                    if (output == null) throw new IOException("تعذر فتح ملف JSON للحفظ.");
                    output.write(export.toString(2).getBytes("UTF-8"));
                    output.flush();
                }
                postToUi(() -> {
                    setBusy(false);
                    appendLogToProfile("INFO", "Exported profile metadata JSON: " + profileId, profileId);
                    Toast.makeText(this, "تم تصدير بيانات البروفايل JSON. ملفات العالم والمودات نفسها بتحتاج تصدير ZIP.",
                            Toast.LENGTH_LONG).show();
                });
            } catch (Exception error) {
                postToUi(() -> {
                    setBusy(false);
                    Toast.makeText(this, "فشل تصدير JSON: " + error.getMessage(),
                            Toast.LENGTH_LONG).show();
                    appendLog("ERROR", "Profile JSON export failed: " + error);
                });
            }
        });
    }

    private void exportProfileTo(Uri destinationUri, String profileId) {
        setBusy(true);
        executor.execute(() -> {
            try (OutputStream output = getContentResolver().openOutputStream(destinationUri)) {
                if (output == null) throw new IOException("تعذر فتح ملف الحفظ.");
                ProfileArchiveManager.exportProfile(instanceManager.getInstanceRoot(profileId), output);
                postToUi(() -> {
                    setBusy(false);
                    appendLog("INFO", "Exported profile archive: " + profileId);
                    Toast.makeText(this, "تم تصدير البروفايل بنجاح.", Toast.LENGTH_LONG).show();
                });
            } catch (Exception error) {
                postToUi(() -> {
                    setBusy(false);
                    Toast.makeText(this, "فشل تصدير البروفايل: "
                            + error.getMessage(), Toast.LENGTH_LONG).show();
                    appendLog("ERROR", "Profile export failed: " + error);
                });
            }
        });
    }

    private void promptInstanceName(boolean clone, String cloneSourceId) {
        final String startingSelection = prefs.getString(PREF_INSTANCE_ID, "default");
        final String sourceId = clone ? cloneSourceId : startingSelection;
        final String inheritedVersion = profileString("minecraftVersion", "");
        final int inheritedRam = selectedProfileRamMb();
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(0, uiDp(4), 0, uiDp(8));
        form.addView(createV3SectionCard(clone ? "⧉" : "＋",
                clone ? "نسخ بروفايل موجود" : "إنشاء بروفايل",
                clone ? "سيتم نسخ ملفات البروفايل ومحتوياته إلى مساحة مستقلة."
                        : "سيتم تجهيز بروفايل جديد بإعداداتك الحالية."));
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("اسم البروفايل (حروف إنجليزية أو أرقام)");
        input.setTextColor(0xFFF4FBF6);
        input.setHintTextColor(0xFF789382);
        input.setBackground(v3InputBackground());
        input.setPadding(uiDp(13), uiDp(10), uiDp(13), uiDp(10));
        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, uiDp(50));
        inputParams.topMargin = uiDp(10);
        form.addView(input, inputParams);

        showV3FormPanel(clone ? "نسخ البروفايل الحالي" : "إنشاء بروفايل",
                "أدخل اسمًا واضحًا لمساحة اللعب الجديدة.", form,
                clone ? "نسخ البروفايل" : "إنشاء", () -> {
                    String name = input.getText().toString().trim();
                    String id = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]+", "-")
                            .replaceAll("^-+|-+$", "");
                    if (id.isEmpty() || !id.matches("[a-z0-9][a-z0-9._-]{0,63}")) {
                        Toast.makeText(this, "اكتب اسم صالح من حروف إنجليزية أو أرقام.",
                                Toast.LENGTH_LONG).show();
                        return;
                    }
                    setBusy(true);
                    executor.execute(() -> {
                        try {
                            if (clone) {
                                instanceManager.cloneInstance(sourceId, id, name);
                            } else {
                                instanceManager.createInstance(id, name,
                                        inheritedVersion, "vanilla", inheritedRam);
                            }
                            postToUi(() -> {
                                boolean selectionUnchanged = startingSelection.equals(
                                        prefs.getString(PREF_INSTANCE_ID, "default"));
                                if (selectionUnchanged) {
                                    prefs.edit().putString(PREF_INSTANCE_ID, id).apply();
                                    applySelectedProfileSettingsToUi();
                                }
                                appendLogToProfile("INFO", (clone ? "تم نسخ" : "تم إنشاء")
                                        + " البروفايل " + id, id);
                                setBusy(false);
                                Toast.makeText(this, "تم تجهيز البروفايل: " + id,
                                        Toast.LENGTH_LONG).show();
                                if (currentPage == PAGE_PROFILES) {
                                    if (selectionUnchanged) showProfileActions(id);
                                    else showInstanceManager();
                                }
                            });
                        } catch (Exception error) {
                            postToUi(() -> {
                                setBusy(false);
                                Toast.makeText(this, "فشل تجهيز البروفايل: "
                                        + error.getMessage(), Toast.LENGTH_LONG).show();
                            });
                        }
                    });
                });
    }


    private void promptInstanceName(boolean clone, String cloneSourceId) {
        final String startingSelection = prefs.getString(PREF_INSTANCE_ID, "default");
        final String sourceId = clone ? cloneSourceId : startingSelection;
        final String inheritedVersion = profileString("minecraftVersion", "");
        final int inheritedRam = selectedProfileRamMb();
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("اسم البروفايل (حروف إنجليزية أو أرقام)");
        new AlertDialog.Builder(this)
                .setTitle(clone ? "نسخ البروفايل الحالي" : "إنشاء بروفايل")
                .setView(input)
                .setNegativeButton("إلغاء", null)
                .setPositiveButton(clone ? "نسخ" : "إنشاء", (dialog, which) -> {
                    String name = input.getText().toString().trim();
                    String id = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]+", "-")
                            .replaceAll("^-+|-+$", "");
                    if (id.isEmpty() || !id.matches("[a-z0-9][a-z0-9._-]{0,63}")) {
                        Toast.makeText(this, "اكتب اسم صالح من حروف إنجليزية أو أرقام.",
                                Toast.LENGTH_LONG).show();
                        return;
                    }
                    setBusy(true);
                    executor.execute(() -> {
                        try {
                            if (clone) {
                                instanceManager.cloneInstance(sourceId, id, name);
                            } else {
                                instanceManager.createInstance(id, name,
                                        inheritedVersion, "vanilla", inheritedRam);
                            }
                            postToUi(() -> {
                                boolean selectionUnchanged = startingSelection.equals(
                                        prefs.getString(PREF_INSTANCE_ID, "default"));
                                if (selectionUnchanged) {
                                    prefs.edit().putString(PREF_INSTANCE_ID, id).apply();
                                    applySelectedProfileSettingsToUi();
                                }
                                appendLogToProfile("INFO", (clone ? "تم نسخ" : "تم إنشاء")
                                        + " البروفايل " + id, id);
                                setBusy(false);
                                Toast.makeText(this, "تم تجهيز البروفايل: " + id,
                                        Toast.LENGTH_LONG).show();
                                if (currentPage == PAGE_PROFILES) {
                                    if (selectionUnchanged) showProfileActions(id);
                                    else showInstanceManager();
                                }
                            });
                        } catch (Exception error) {
                            postToUi(() -> {
                                setBusy(false);
                                Toast.makeText(this, "فشل تجهيز البروفايل: "
                                        + error.getMessage(), Toast.LENGTH_LONG).show();
                            });
                        }
                    });
                }).show();
    }

    // ---------- Logs ----------

    private File selectedProfileLogsDirectory() throws IOException {
        return selectedProfileLogsDirectory(prefs.getString(PREF_INSTANCE_ID, "default"));
    }

    private File selectedProfileLogsDirectory(String profileId) throws IOException {
        if (instanceManager == null) throw new IOException("Profile manager is unavailable");
        return instanceManager.getContentDirectory(profileId, "logs");
    }

    private File selectedProfileCrashReportsDirectory() throws IOException {
        return selectedProfileCrashReportsDirectory(prefs.getString(PREF_INSTANCE_ID, "default"));
    }

    private File selectedProfileCrashReportsDirectory(String profileId) throws IOException {
        if (instanceManager == null) throw new IOException("Profile manager is unavailable");
        return instanceManager.getContentDirectory(profileId, "crash-reports");
    }

    private void appendLog(String level, String message) {
        appendLogToProfile(level, message, prefs.getString(PREF_INSTANCE_ID, "default"));
    }

    private File safeProfileLogFile(String profileId) throws IOException {
        File directory = selectedProfileLogsDirectory(profileId);
        File requested = new File(directory, "launcher.log").getAbsoluteFile();
        File canonical = requested.getCanonicalFile();
        if (!requested.equals(canonical)) {
            if (!requested.delete()) {
                throw new IOException("تعذر إزالة رابط سجل البروفايل غير الآمن.");
            }
        }
        if (!requested.equals(requested.getCanonicalFile())) {
            throw new IOException("مسار سجل البروفايل ما زال غير آمن.");
        }
        return requested;
    }

    private void appendLogToProfile(String level, String message, String profileId) {
        String stamp = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        String line = stamp + " [" + level + "] " + message;
        if (tvLogs != null && profileId.equals(prefs.getString(PREF_INSTANCE_ID, "default"))) {
            tvLogs.append("\n" + line);
        }
        File sharedLog = pathManager.getLogFile();
        rotateLogFile(sharedLog, 1024L * 1024L, 2);
        try (FileWriter writer = new FileWriter(sharedLog, true)) {
            writer.write(line + "\n");
        } catch (IOException ignored) { }
        try {
            File profileLog = safeProfileLogFile(profileId);
            rotateLogFile(profileLog, 1024L * 1024L, 2);
            try (FileWriter writer = new FileWriter(profileLog, true)) {
                writer.write(line + "\n");
            }
        } catch (Exception ignored) { }
    }

    private static void rotateLogFile(File log, long maxBytes, int backups) {
        if (log == null || !log.isFile() || log.length() < maxBytes) return;
        File parent = log.getParentFile();
        if (parent == null) return;
        for (int index = backups; index >= 1; index--) {
            File source = index == 1 ? log : new File(parent, log.getName() + "." + (index - 1));
            File target = new File(parent, log.getName() + "." + index);
            if (target.exists() && !target.delete()) continue;
            if (source.exists()) source.renameTo(target);
        }
    }

    private static void clearLogFileAndBackups(File log, int backups) throws IOException {
        if (log == null) return;
        try (FileWriter writer = new FileWriter(log, false)) {
            writer.write("");
        }
        File parent = log.getParentFile();
        if (parent == null) return;
        for (int index = 1; index <= backups; index++) {
            File backup = new File(parent, log.getName() + "." + index);
            if (backup.exists() && !backup.delete()) {
                throw new IOException("تعذر حذف نسخة السجل القديمة: " + backup.getName());
            }
        }
    }

    private void confirmClearLogs() {
        showV3ConfirmDialog("مسح سجلات التشخيص",
                "هيتم مسح سجل اللانشر وسجل البروفايل الحالي والنسخ القديمة. مش هتقدر تسترجعهم بعد المسح.",
                "مسح السجلات", () -> clearLogs());
    }


    private void simulateCrashForLogs() {
        String simulated = "تم تسجيل خطأ تجريبي لعرض شكل سجل الأعطال. التطبيق نفسه ما اتقفلش.";
        appendLog("ERROR", "SIMULATED_CRASH: " + simulated);
        appendLog("ERROR", "java.lang.IllegalStateException: Test crash entry (simulated only)");
        appendLog("ERROR", "    at com.litejava.launcher.MainActivity.simulateCrashForLogs(MainActivity.java)");
        Toast.makeText(this, "اتضاف خطأ تجريبي في السجل. مفيش كراش حقيقي حصل.",
                Toast.LENGTH_LONG).show();
    }

    private void clearLogs() {
        tvLogs.setText("");
        try {
            clearLogFileAndBackups(pathManager.getLogFile(), 2);
        } catch (IOException ignored) { }
        try {
            clearLogFileAndBackups(
                    safeProfileLogFile(prefs.getString(PREF_INSTANCE_ID, "default")), 2);
        } catch (Exception error) {
            Toast.makeText(this, "تعذر مسح سجل البروفايل: " + error.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
        appendLog("INFO", "تم مسح السجل.");
    }

    private void confirmShareCrashReport() {
        showV3ConfirmDialog("مشاركة تقرير الأعطال",
                "سيتم تجهيز تقرير مختصر من jvm.log بعد تنقية القيم الحساسة. لن يُرسل تلقائياً؛ اختر أنت تطبيق المشاركة. إذا نشرت التقرير في GitHub فسيكون مرئياً للعامة.",
                "متابعة", () -> shareCrashReport());
    }


    private void shareCrashReport() {
        final File log = new File(android.os.Environment.getExternalStorageDirectory(),
                "LiteJavaLauncher/jvm.log");
        final String version = profileString("minecraftVersion", "").isEmpty()
                ? "غير محدد" : profileString("minecraftVersion", "");
        final String javaSelection = profileString("javaRuntime", "auto");
        final String javaVersion = "auto".equals(javaSelection) ? "تلقائي" : javaSelection;
        final String profileId = prefs.getString(PREF_INSTANCE_ID, "default");
        setBusy(true);
        executor.execute(() -> {
            StringBuilder report = new StringBuilder();
            report.append("LiteJavaLauncher crash report\n")
                    .append("Profile: ").append(profileId).append("\n")
                    .append("Device: ").append(Build.MANUFACTURER).append(" ").append(Build.MODEL).append("\n")
                    .append("Android: ").append(Build.VERSION.RELEASE).append(" (API ")
                    .append(Build.VERSION.SDK_INT).append(")\n")
                    .append("Minecraft: ").append(version).append("\n")
                    .append("Java selection: ").append(javaVersion).append("\n\n")
                    .append("===== Sanitized jvm.log (last 260 lines) =====\n")
                    .append(readSanitizedTail(log, 260, 30000));
            if (!log.isFile()) report.append("\n[jvm.log not found]");
            try {
                File profileLogs = selectedProfileLogsDirectory(profileId);
                report.append("\n===== Selected profile launcher.log =====\n")
                        .append(readSanitizedTail(new File(profileLogs, "launcher.log"), 180, 18000));
                File gameLog = new File(instanceManager.getGameDirectory(profileId), "logs/latest.log");
                report.append("\n===== Selected profile Minecraft latest.log =====\n")
                        .append(readSanitizedTail(gameLog, 220, 26000));
                File[] crashes = selectedProfileCrashReportsDirectory(profileId).listFiles();
                if (crashes != null && crashes.length > 0) {
                    java.util.Arrays.sort(crashes, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
                    report.append("\n===== Latest profile crash report =====\n")
                            .append(readSanitizedTail(crashes[0], 180, 18000));
                }
            } catch (Exception profileError) {
                report.append("\n[Profile diagnostics unavailable: ")
                        .append(profileError.getClass().getSimpleName()).append("]");
            }
            final String reportText = report.toString();
            postToUi(() -> {
                setBusy(false);
                Intent send = new Intent(Intent.ACTION_SEND);
                send.setType("text/plain");
                send.putExtra(Intent.EXTRA_SUBJECT,
                        "LiteJavaLauncher crash report - Minecraft " + version);
                send.putExtra(Intent.EXTRA_TEXT, reportText);
                try {
                    startActivity(Intent.createChooser(send, "مشاركة تقرير الأعطال"));
                } catch (Exception error) {
                    Toast.makeText(this, "تعذرت مشاركة التقرير: " + error.getMessage(),
                            Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    private String readSanitizedTail(File file, int maxLines, int maxChars) {
        if (file == null || !file.isFile()) return "[jvm.log not found]";
        try {
            File requested = file.getAbsoluteFile();
            File parent = requested.getParentFile();
            if (parent == null) return "[Unsafe diagnostic path omitted]";
            File canonicalParent = parent.getCanonicalFile();
            File canonicalRequested = new File(canonicalParent, requested.getName()).getAbsoluteFile();
            if (!canonicalRequested.equals(canonicalRequested.getCanonicalFile())) {
                return "[Unsafe symbolic-link diagnostic file omitted]";
            }
        } catch (IOException error) {
            return "[Unsafe diagnostic path omitted]";
        }
        ArrayList<String> lines = new ArrayList<>();
        long maxTailBytes = Math.max(64L * 1024L, (long) maxChars * 4L);
        long originalLength = file.length();
        long bytesToSkip = Math.max(0L, originalLength - maxTailBytes);
        try (FileInputStream input = new FileInputStream(file)) {
            long remaining = bytesToSkip;
            while (remaining > 0L) {
                long skipped = input.skip(remaining);
                if (skipped <= 0L) {
                    if (input.read() < 0) break;
                    skipped = 1L;
                }
                remaining -= skipped;
            }
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(input, "UTF-8"))) {
                if (bytesToSkip > 0L) reader.readLine();
                String line;
                while ((line = reader.readLine()) != null) {
                    lines.add(sanitizeDiagnosticLine(line));
                    if (lines.size() > maxLines) lines.remove(0);
                }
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
        pendingLogExportProfileId = prefs.getString(PREF_INSTANCE_ID, "default");
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TITLE, "LiteJavaLauncher-diagnostics.txt");
        startActivityForResult(intent, REQ_EXPORT_LOG);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_ADD_COSMETIC) {
            final String type = pendingCosmeticType;
            pendingCosmeticType = null;
            if (resultCode == RESULT_OK && data != null && data.getData() != null && type != null) {
                final Uri uri = data.getData();
                setBusy(true);
                executor.execute(() -> {
                    try {
                        importCosmetic(uri, type);
                        postToUi(() -> {
                            setBusy(false);
                            appendLog("INFO", "Added " + type + " texture: " + queryDisplayName(uri));
                            Toast.makeText(this, "اتضافت الصورة للمكتبة بنجاح.",
                                    Toast.LENGTH_LONG).show();
                            showCosmeticLibrary(type);
                        });
                    } catch (Exception error) {
                        postToUi(() -> {
                            setBusy(false);
                            Toast.makeText(this, "فشلت إضافة الصورة: " + error.getMessage(),
                                    Toast.LENGTH_LONG).show();
                        });
                    }
                });
            }
            return;
        }
        if (requestCode == REQ_ADD_CONTENT) {
            final String type = pendingContentType;
            final String profileId = pendingContentProfileId;
            final String loader = pendingContentLoader;
            pendingContentType = null;
            pendingContentProfileId = null;
            pendingContentLoader = null;
            if (resultCode == RESULT_OK && data != null && data.getData() != null
                    && type != null && profileId != null) {
                final Uri uri = data.getData();
                setBusy(true);
                executor.execute(() -> {
                    try {
                        importProfileContent(uri, type, profileId, loader);
                        postToUi(() -> {
                            setBusy(false);
                            appendLogToProfile("INFO", "Imported content into " + type + ": "
                                    + queryDisplayName(uri), profileId);
                            Toast.makeText(this, "تمت إضافة المحتوى للبروفايل " + profileId + ".",
                                    Toast.LENGTH_LONG).show();
                            if (profileId.equals(prefs.getString(PREF_INSTANCE_ID, "default"))
                                    && currentPage == PAGE_CONTENT) {
                                showContentCategory(type);
                            }
                        });
                    } catch (Exception error) {
                        postToUi(() -> {
                            setBusy(false);
                            appendLogToProfile("ERROR", "Content import failed: " + error, profileId);
                            Toast.makeText(this, "فشلت إضافة المحتوى: " + error.getMessage(),
                                    Toast.LENGTH_LONG).show();
                        });
                    }
                });
            }
            return;
        }
        if (requestCode == REQ_EXPORT_LOG) {
            String profileId = pendingLogExportProfileId;
            pendingLogExportProfileId = null;
            if (resultCode == RESULT_OK && data != null && data.getData() != null
                    && profileId != null) {
                exportLogTo(data.getData(), profileId);
            }
            return;
        }
        if (requestCode == REQ_EXPORT_PROFILE) {
            String profileId = pendingProfileExportId;
            pendingProfileExportId = null;
            if (resultCode == RESULT_OK && data != null && data.getData() != null
                    && profileId != null) {
                exportProfileTo(data.getData(), profileId);
            }
            return;
        }
        if (requestCode == REQ_EXPORT_PROFILE_JSON) {
            String profileId = pendingProfileJsonExportId;
            pendingProfileJsonExportId = null;
            if (resultCode == RESULT_OK && data != null && data.getData() != null
                    && profileId != null) {
                exportProfileJsonTo(data.getData(), profileId);
            }
            return;
        }
        if (requestCode == REQ_IMPORT_PROFILE && resultCode == RESULT_OK
                && data != null && data.getData() != null) {
            promptProfileImportName(data.getData());
        }
    }

    private void exportLogTo(Uri uri, String profileId) {
        final String fallbackLogs = tvLogs == null ? "" : tvLogs.getText().toString();
        setBusy(true);
        executor.execute(() -> {
            try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                if (out == null) throw new IOException("تعذر فتح ملف الحفظ");
                out.write(("LiteJavaLauncher diagnostics\nProfile: " + profileId + "\n")
                        .getBytes("UTF-8"));

                int exported = 0;
                exported += copyDiagnosticFile(out, "Launcher activity log (sanitized)",
                        pathManager.getLogFile()) ? 1 : 0;
                exported += copyDiagnosticFile(out, "Game process logcat and native/GLFW diagnostics (sanitized)",
                        GameLog.latestFile(getApplicationContext())) ? 1 : 0;

                File sharedRoot = new File(android.os.Environment.getExternalStorageDirectory(),
                        "LiteJavaLauncher");
                exported += copyDiagnosticFile(out, "JVM launch and native crash log (sanitized)",
                        new File(sharedRoot, "jvm.log")) ? 1 : 0;
                exported += copySanitizedDiagnosticFile(out, "Selected profile launcher.log",
                        new File(selectedProfileLogsDirectory(profileId), "launcher.log"), 500, 48000) ? 1 : 0;
                File profileGame = instanceManager.getGameDirectory(profileId);
                exported += copySanitizedDiagnosticFile(out, "Selected profile Minecraft latest.log",
                        new File(profileGame, "logs/latest.log"), 500, 48000) ? 1 : 0;
                File[] profileCrashes = selectedProfileCrashReportsDirectory(profileId).listFiles();
                if (profileCrashes != null && profileCrashes.length > 0) {
                    java.util.Arrays.sort(profileCrashes,
                            (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
                    exported += copySanitizedDiagnosticFile(out, "Latest selected profile crash report",
                            profileCrashes[0], 500, 48000) ? 1 : 0;
                }

                if (exported == 0) {
                    out.write(sanitizeDiagnosticText(fallbackLogs).getBytes("UTF-8"));
                }
                final int exportedCount = exported;
                postToUi(() -> {
                    setBusy(false);
                    Toast.makeText(this, "تم تصدير سجل التشخيص المنقّى ("
                            + exportedCount + " ملفات)", Toast.LENGTH_LONG).show();
                });
            } catch (Exception e) {
                final String errorMessage = e.getMessage();
                postToUi(() -> {
                    setBusy(false);
                    Toast.makeText(this, "فشل التصدير: " + errorMessage,
                            Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private boolean copyDiagnosticFile(OutputStream out, String title, File file) throws IOException {
        if (file == null || !file.isFile()) return false;
        out.write(("\n\n===== " + title + " =====\n").getBytes("UTF-8"));
        out.write(readSanitizedTail(file, 500, 48000).getBytes("UTF-8"));
        return true;
    }

    private String sanitizeDiagnosticText(String source) {
        if (source == null || source.isEmpty()) return "";
        String[] lines = source.split("\\r?\\n", -1);
        StringBuilder result = new StringBuilder();
        for (String line : lines) result.append(sanitizeDiagnosticLine(line)).append('\n');
        return result.toString();
    }

    private String sanitizeDiagnosticLine(String line) {
        String sensitiveKey = "(?:x-(?:(?:access|refresh|auth)[_-]?token|api[_-]?key)|access[_-]?token|refresh[_-]?token|token|auth[_-]?code|code|"
                + "secret|client[_-]?secret|api[_-]?key|authorization|password|passwd|bearer|"
                + "cookie|set-cookie)";
        String quotedOrPlainKey = "(?i).*(?:^|[^A-Za-z0-9_.-])[\\\"']?"
                + sensitiveKey + "[\\\"']?\\s*[:=].*";
        if (line.matches(quotedOrPlainKey)) {
            return "[REDACTED: sensitive value]";
        }
        return line.replaceAll("(?i)((?:access|refresh)[_-]?token|auth[_-]?code|token|code|secret|client[_-]?secret|api[_-]?key|password|passwd|authorization|cookie)=([^&\\s\\\"'}]+)", "$1=[REDACTED]")
                .replaceAll("(?i)(--(?:access|refresh)?[_-]?(?:token|code|secret|password)\\s+)\\S+", "$1[REDACTED]")
                .replaceAll("(?i)Bearer\\s+[A-Za-z0-9._~+/=-]+", "Bearer [REDACTED]")
                .replaceAll("[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}", "[EMAIL REDACTED]");
    }

    private boolean copySanitizedDiagnosticFile(OutputStream out, String title, File file,
                                                int maxLines, int maxChars) throws IOException {
        if (file == null || !file.isFile()) return false;
        out.write(("\n\n===== " + title + " (sanitized) =====\n").getBytes("UTF-8"));
        out.write(readSanitizedTail(file, maxLines, maxChars).getBytes("UTF-8"));
        return true;
    }

    // ---------- Helpers ----------

    @Override public void onBackPressed() {
        if (currentPage == PAGE_CONTENT) {
            if (!openModrinthCategory.isEmpty()) {
                String type = openModrinthCategory;
                if (modrinthVersionsOpen) {
                    showModrinthBrowser(type, modrinthActiveQuery);
                } else {
                    openModrinthCategory = "";
                    showContentCategory(type);
                }
                return;
            }
            if (!openContentCategory.isEmpty()) {
                showContentHub();
                return;
            }
            showLauncherPage(PAGE_HOME);
            return;
        }
        if (currentPage == PAGE_PROFILES) {
            if (!openProfileActionsId.isEmpty()) {
                showInstanceManager();
                return;
            }
            showLauncherPage(PAGE_HOME);
            return;
        }
        if (currentPage == PAGE_LIBRARY) {
            if (!openCosmeticCatalogType.isEmpty()) {
                String type = openCosmeticCatalogType;
                openCosmeticCatalogType = "";
                showCosmeticLibrary(type);
                return;
            }
            showLauncherPage(PAGE_HOME);
            return;
        }
        if (currentPage == PAGE_SETTINGS) {
            showLauncherPage(PAGE_HOME);
            return;
        }
        super.onBackPressed();
    }

    private int totalRamMb() {
        ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(info);
        return (int) Math.max(512, info.totalMem / (1024 * 1024));
    }

    @Override protected void onPause() {

        downloadBarGeneration++;
        pauseImageLoading();

        pauseCosmetic3DViews();
        saveOfflinePlayerName();
        super.onPause();
    }

    @Override protected void onDestroy() {
        saveOfflinePlayerName();
        activityDestroyed = true;
        executor.shutdown();
        versionExecutor.shutdown();
        if (imageExecutor != null) imageExecutor.shutdownNow();
        super.onDestroy();
    }
    private void pauseCosmetic3DViews() {
        for (Cosmetic3DPreviewView view : new ArrayList<>(cosmetic3DViews)) {
            try { view.onPause(); } catch (Exception ignored) { }
        }
    }

    @Override protected void onResume() {
        super.onResume();

        resumeImageLoading();

        if (awaitingGameReturn) {
            awaitingGameReturn = false;
            logLauncherMemory("after-game-return", prefs.getString(PREF_INSTANCE_ID, "default"));
        }
        for (Cosmetic3DPreviewView view : new ArrayList<>(cosmetic3DViews)) {
            try { view.onResume(); } catch (Exception ignored) { }
        }
        refreshDashboardSummary();
    }


}
