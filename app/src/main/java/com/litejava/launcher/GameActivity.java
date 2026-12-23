package com.litejava.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import com.litejava.launcher.jvm.JvmBridge;
import org.libsdl.app.SdlBridge;
import org.lwjgl.glfw.CallbackBridge;
import net.kdt.pojavlaunch.utils.JREUtils;
import com.zhayi.qookix.tauri.TauriBridge;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/** Full-screen game: SurfaceView, customizable controls (keys, toggle keys, joystick), and settings. */
public class GameActivity extends Activity implements SurfaceHolder.Callback {
    private static final int SCALE_MIN_PERCENT = 25;
    private static final int SCALE_MAX_PERCENT = 100;
    private static final int SCALE_DEFAULT_PERCENT = 60;
    private static final int LONG_PRESS_MS = 350;
    private static final String PREFS = "launcher_prefs";
    private static final String PREF_LAYOUT = "layout_v2";
    private static final String PREF_TOUCH_FEEDBACK = "hud_touch_feedback";
    private static final int REQ_EXPORT = 301;
    private static final int REQ_IMPORT = 302;

    private static final int KEY_W = 25, KEY_A = 38, KEY_S = 39, KEY_D = 40;

    private final List<Control> controls = new ArrayList<>();
    private final Map<String, View> views = new HashMap<>();
    private final Set<String> latched = new HashSet<>();   // toggle keys and mouse buttons currently held
    private final Map<String, float[]> mouseDragPoints = new HashMap<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private FrameLayout overlay;
    // Reused on the UI thread to avoid per-MotionEvent coordinate-array allocations.
    private final int[] touchOverlayInWindow = new int[2];
    private final int[] touchOverlayOnScreen = new int[2];
    // Full-screen background touch target. Keeping it as the bottom child lets Android
    // split a later pointer to a HUD button while the first pointer controls the camera.
    private View touchCatcher;
    private final Deque<String> undoHistory = new ArrayDeque<>();
    private final Deque<String> redoHistory = new ArrayDeque<>();
    private static final int HISTORY_LIMIT = 30;
    private boolean editMode;
    private boolean actionsEnabled = true;
    private boolean jvmStarted;
    private boolean surfaceReady;
    private boolean rendererSurfaceInitialized;
    private SurfaceView gameSurface;
    private int scaleFactorPercent = SCALE_DEFAULT_PERCENT;
    private float resolutionScaleFactor = SCALE_DEFAULT_PERCENT / 100.0f;
    private String versionId = "";
    private String instanceId = "default";
    private String offlinePlayerName = "Player";
    private int javaVersion = 17;
    private boolean usesLwjgl3 = true;
    private boolean usesSdl3;
    private int ramMb = 256;
    private int renderWidth;
    private int renderHeight;
    // Actual scaled buffer dimensions shared by framebuffer and both input paths.
    private int surfaceBufferWidth;
    private int surfaceBufferHeight;
    private float density;
    private float screenWdp;
    private float screenHdp;

    private boolean longFired;
    private boolean moved;
    // Only one finger drives the camera/mouse. Other fingers can operate the left joystick
    // and on-screen buttons at the same time without stealing this pointer.
    private int cameraPointerId = MotionEvent.INVALID_POINTER_ID;
    private int joystickPointerId = MotionEvent.INVALID_POINTER_ID;
    private boolean cameraGestureInGame;
    private float downX;
    private float downY;
    private int lastCameraGameX;
    private int lastCameraGameY;
    private long lastTouchDiagnosticMs;
    private final Runnable longPress = () -> {
        if (!isMouseGrabbed() || !actionsEnabled) return;
        longFired = true;
        sendMouseButton(1, true);   // hold left button: break
    };

    private boolean isMouseGrabbed() {
        if (usesSdl3) return SdlBridge.isGrabbed();
        return usesLwjgl3 ? CallbackBridge.isGrabbing() : JvmBridge.isGrabbed();
    }

    private void setKey(int x11, boolean down) {
        if (usesLwjgl3) {
            int index = KeyTable.indexOfX11(x11);
            if (index >= 0) {
                int key = KeyTable.GLFW[index];
                if (usesSdl3) SdlBridge.sendKey(key, down);
                else CallbackBridge.sendKeycode(key, down);
            }
        } else {
            JvmBridge.pushKeyCode(x11, down);
        }
    }

    /** Send mouse buttons through the correct generation of LWJGL. */
    private void sendMouseButton(int x11Button, boolean down) {
        if (!usesLwjgl3) {
            JvmBridge.pushMouseButton(x11Button, down);
            return;
        }
        int glfwButton;
        if (x11Button == 1) glfwButton = 0;
        else if (x11Button == 3) glfwButton = 1;
        else if (x11Button == 2) glfwButton = 2;
        else return;
        if (usesSdl3) SdlBridge.sendMouseButton(glfwButton, down);
        else CallbackBridge.sendMouseButton(glfwButton, down);
    }

    private void moveCursorBy(float dx, float dy) {
        if (usesSdl3) {
            SdlBridge.sendMouseMove(Math.round(dx), Math.round(dy));
        } else if (usesLwjgl3) {
            CallbackBridge.moveCursorBy(dx, dy);
        } else {
            JvmBridge.pushMouseMove(Math.round(dx), Math.round(dy));
        }
    }

    private int dp(float v) {
        return Math.round(v * density);
    }

    // ---------- Central multitouch routing ----------

    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        boolean cameraHandled = false;

        if (overlay != null && !editMode) {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                // The first game touch may arrive after Android's initial focus callback,
                // so refresh GLFW focus once a real game window is already visible.
                try {
                    if (usesSdl3) SdlBridge.setFocused(true);
                    else if (usesLwjgl3) CallbackBridge.setWindowFocused(true);
                    else JvmBridge.pushFocusIn();
                } catch (Throwable error) {
                    logGameActivity("PojavExec touch-focus refresh failed", error);
                }
            }
            // Activity.dispatchTouchEvent receives coordinates in the window's
            // coordinate space. Convert once to overlay-local pixels; using window
            // coordinates avoids status-bar/notch screen offsets and split-screen origins.
            overlay.getLocationInWindow(touchOverlayInWindow);
            overlay.getLocationOnScreen(touchOverlayOnScreen);

            // Activity dispatch coordinates and View coordinates can differ when the
            // decor/window is inset or translated. Derive the event-to-screen offset
            // from the same MotionEvent, then subtract the overlay's screen origin.
            // The offset is common to all pointers in a MotionEvent.
            float eventToScreenX = e.getRawX() - e.getX(0);
            float eventToScreenY = e.getRawY() - e.getY(0);
            float screenToOverlayX = eventToScreenX - touchOverlayOnScreen[0];
            float screenToOverlayY = eventToScreenY - touchOverlayOnScreen[1];

            MotionEvent adjusted = MotionEvent.obtain(e);
            adjusted.offsetLocation(screenToOverlayX, screenToOverlayY);

            try {
                int action = adjusted.getActionMasked();
                int pointerIndex = adjusted.getActionIndex();
                if ((action == MotionEvent.ACTION_DOWN
                        || action == MotionEvent.ACTION_POINTER_DOWN)
                        && overlay.getWidth() > 0 && overlay.getHeight() > 0) {
                    long now = System.currentTimeMillis();
                    if (now - lastTouchDiagnosticMs >= 500) {
                        lastTouchDiagnosticMs = now;
                        int logicalX = gameX(overlay, adjusted.getX(pointerIndex));
                        int logicalY = gameY(overlay, adjusted.getY(pointerIndex));
                        float eventScreenX = e.getX(pointerIndex) + eventToScreenX;
                        float eventScreenY = e.getY(pointerIndex) + eventToScreenY;
                        float windowMappedX = e.getX(pointerIndex) - touchOverlayInWindow[0];
                        float windowMappedY = e.getY(pointerIndex) - touchOverlayInWindow[1];
                        logGameActivity("TOUCH_MAP pointer=" + e.getPointerId(pointerIndex)
                                + " eventWindow=(" + e.getX(pointerIndex) + ","
                                + e.getY(pointerIndex) + ") eventScreen=("
                                + eventScreenX + "," + eventScreenY + ")"
                                + " overlayWindow=(" + touchOverlayInWindow[0] + ","
                                + touchOverlayInWindow[1] + ") overlayScreen=("
                                + touchOverlayOnScreen[0] + "," + touchOverlayOnScreen[1] + ")"
                                + " windowMapped=(" + windowMappedX + "," + windowMappedY + ")"
                                + " screenMapped=(" + adjusted.getX(pointerIndex) + ","
                                + adjusted.getY(pointerIndex) + ")"
                                + " mappingDelta=("
                                + (adjusted.getX(pointerIndex) - windowMappedX) + ","
                                + (adjusted.getY(pointerIndex) - windowMappedY) + ")"
                                + " overlaySize=" + overlay.getWidth() + "x" + overlay.getHeight()
                                + " logical=" + inputWidth() + "x" + inputHeight()
                                + " mapped=(" + logicalX + "," + logicalY + ")"
                                + " actualBuffer=" + surfaceBufferWidth + "x" + surfaceBufferHeight
                                + " scale=" + (usesLwjgl3 ? "logical-854x480" : "surface-buffer"), null);
                    }
                }
                cameraHandled = onSurfaceTouch(overlay, adjusted);
                handleJoystickTouch(adjusted);
            } finally {
                adjusted.recycle();
            }
        }

        boolean viewHandled = super.dispatchTouchEvent(e);
        return cameraHandled || viewHandled;
    }

    private void handleJoystickTouch(MotionEvent e) {
        if (overlay == null) return;

        Joystick joystick = null;
        for (Control c : controls) {
            if (c.type == Control.TYPE_JOYSTICK) {
                View v = views.get(c.id);
                if (v instanceof Joystick) joystick = (Joystick) v;
                break;
            }
        }
        if (joystick == null) return;

        int action = e.getActionMasked();
        int index = e.getActionIndex();

        if (action == MotionEvent.ACTION_DOWN
                || action == MotionEvent.ACTION_POINTER_DOWN) {
            if (joystickPointerId == MotionEvent.INVALID_POINTER_ID) {
                float x = e.getX(index);
                float y = e.getY(index);
                float left = joystick.getX();
                float top = joystick.getY();

                if (x >= left && x < left + joystick.getWidth()
                        && y >= top && y < top + joystick.getHeight()) {
                    performHudHaptic(joystick);
                    joystickPointerId = e.getPointerId(index);
                    joystick.beginCentralTouch(
                            joystickPointerId, x - left, y - top);
                }
            }
            return;
        }

        if (action == MotionEvent.ACTION_MOVE) {
            if (joystickPointerId != MotionEvent.INVALID_POINTER_ID) {
                int activeIndex = e.findPointerIndex(joystickPointerId);
                if (activeIndex >= 0) {
                    joystick.moveCentralTouch(
                            e.getX(activeIndex) - joystick.getX(),
                            e.getY(activeIndex) - joystick.getY());
                }
            }
            return;
        }

        if (action == MotionEvent.ACTION_POINTER_UP
                || action == MotionEvent.ACTION_UP) {
            if (e.getPointerId(index) == joystickPointerId) {
                joystickPointerId = MotionEvent.INVALID_POINTER_ID;
                joystick.endCentralTouch();
            }
            return;
        }

        if (action == MotionEvent.ACTION_CANCEL) {
            joystickPointerId = MotionEvent.INVALID_POINTER_ID;
            joystick.endCentralTouch();
        }
    }

    private boolean isControlAt(float x, float y) {
        if (overlay == null) return false;

        // Only actual HUD controls may reserve a touch. Drawing-only overlay children
        // (SelectionOverlay and inventoryFrame) use full-screen FrameLayout bounds
        // and must never block Minecraft menu/camera input.
        Rect rect = new Rect();
        for (Control control : controls) {
            View child = views.get(control.id);
            if (child == null || child.getVisibility() != View.VISIBLE) continue;
            child.getHitRect(rect);
            if (rect.contains((int) x, (int) y)) return true;
        }
        return false;
    }

    // ---------- Early GameActivity diagnostics ----------

    private void logGameActivity(String stage, Throwable error) {
        StringBuilder entry = new StringBuilder();
        entry.append("[").append(System.currentTimeMillis()).append("] ")
                .append(stage).append(" thread=")
                .append(Thread.currentThread().getName()).append("\n");

        GameLog.log("ACTIVITY", stage + (error == null ? "" : " error=" + error));
        if (error != null) {
            StringWriter trace = new StringWriter();
            error.printStackTrace(new PrintWriter(trace));
            entry.append(trace).append("\n");
        }

        File[] targets = new File[] {
                new File(new File(getFilesDir(), "LiteJavaLauncherData/logs"),
                        "gameactivity.log"),
                getExternalFilesDir("LiteJavaLauncherData/logs") == null
                        ? null
                        : new File(getExternalFilesDir("LiteJavaLauncherData/logs"),
                                "gameactivity.log")
        };

        boolean saved = false;
        for (File log : targets) {
            if (log == null) continue;
            try {
                File dir = log.getParentFile();
                if (dir != null && !dir.isDirectory() && !dir.mkdirs()) {
                    throw new IllegalStateException("Cannot create log directory: " + dir);
                }
                try (FileWriter writer = new FileWriter(log, true)) {
                    writer.write(entry.toString());
                    writer.flush();
                }
                saved = true;
            } catch (Throwable loggingError) {
                android.util.Log.e("LiteJavaLauncher",
                        "GameActivity log failed: " + log, loggingError);
            }
        }

        if (!saved) {
            android.util.Log.e("LiteJavaLauncher",
                    "GameActivity diagnostic could not be saved: " + stage, error);
        }
    }

    private void showGameActivityFailure(String message) {
        try {
            Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        } catch (Throwable error) {
            android.util.Log.e("LiteJavaLauncher", "Unable to show failure message", error);
        }
    }

    // ---------- Lifecycle ----------

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        logGameActivity("onCreate-start", null);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        density = getResources().getDisplayMetrics().density;
        screenWdp = getResources().getDisplayMetrics().widthPixels / density;
        screenHdp = getResources().getDisplayMetrics().heightPixels / density;
        versionId = getIntent().getStringExtra("version_id");
        instanceId = getIntent().getStringExtra("instance_id");
        offlinePlayerName = getIntent().getStringExtra("offline_player_name");
        if (offlinePlayerName == null || !offlinePlayerName.matches("[A-Za-z0-9_]{3,16}")) {
            offlinePlayerName = "Player";
        }
        if (instanceId == null || !instanceId.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,63}")) {
            instanceId = "default";
        }
        javaVersion = getIntent().getIntExtra("java_version", 17);
        usesLwjgl3 = getIntent().getBooleanExtra("uses_lwjgl3", true);
        usesSdl3 = getIntent().getBooleanExtra("uses_sdl3", false);
        if (usesSdl3 && !usesLwjgl3) {
            throw new IllegalStateException("SDL3 versions must use LWJGL3.");
        }
        ramMb = getIntent().getIntExtra("ram_mb", 512);
        scaleFactorPercent = Math.max(SCALE_MIN_PERCENT, Math.min(SCALE_MAX_PERCENT,
                getIntent().getIntExtra("scale_factor_percent", SCALE_DEFAULT_PERCENT)));
        resolutionScaleFactor = scaleFactorPercent / 100.0f;
        renderWidth = 0;
        renderHeight = 0;
        surfaceBufferWidth = 0;
        surfaceBufferHeight = 0;
        GameLog.start(versionId, getApplicationContext());
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        loadLayout();
        applyHudPreferences();
        logGameActivity("onCreate-layout-ready", null);

        FrameLayout root = new FrameLayout(this);
        root.setMotionEventSplittingEnabled(true);
        SurfaceView surface = new SurfaceView(this);
        gameSurface = surface;
        logGameActivity("Pojav Scale Factor=" + scaleFactorPercent + "% ("
                + resolutionScaleFactor + "x); awaiting measured Surface dimensions.", null);
        surface.getHolder().addCallback(this);
        surface.addOnLayoutChangeListener((v, left, top, right, bottom,
                                           oldLeft, oldTop, oldRight, oldBottom) -> {
            if (right > left && bottom > top && surface.getHolder().getSurface().isValid()) {
                surface.post(() -> requestScaledSurfaceBuffer(surface.getHolder()));
            }
        });
        logGameActivity("onCreate-surface-callback-registered", null);
        surface.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                logGameActivity("SurfaceView-attached", null);
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                logGameActivity("SurfaceView-detached", null);
            }
        });
        // Camera input is handled centrally by Activity.dispatchTouchEvent().
        root.addView(surface, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        logGameActivity("onCreate-surface-added-to-root", null);

        overlay = new FrameLayout(this);
        overlay.setMotionEventSplittingEnabled(true);
        overlay.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, orr, ob) -> layoutControls());
        root.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        logGameActivity("onCreate-overlay-added", null);

        // Use a real bottom-layer child instead of the FrameLayout's own touch listener.
        // The first camera pointer lands here; Android can then route a later pointer to
        // a Button child without the background target swallowing that button's DOWN.
        touchCatcher = new View(this);
        touchCatcher.setOnTouchListener((v, e) -> true);
        overlay.addView(touchCatcher, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        logGameActivity("onCreate-touchCatcher-added", null);

        logGameActivity("onCreate-before-setContentView", null);
        setContentView(root);
        logGameActivity("onCreate-setContentView", null);

        logGameActivity("onCreate-before-rebuildControls", null);
        rebuildControls();
        logGameActivity("onCreate-after-rebuildControls", null);

        logGameActivity("onCreate-before-ensureInventoryFrame", null);
        try {
            ensureInventoryFrame();
            logGameActivity("onCreate-after-ensureInventoryFrame", null);
        } catch (Throwable error) {
            logGameActivity("FAIL-ensureInventoryFrame", error);
            showGameActivityFailure("ensureInventoryFrame failed: " + error);
        }
        logGameActivity("onCreate-complete", null);
    }

    /** Pojav getDisplayFriendlyRes: multiply measured View size, then round down to even. */
    private static int scaledSurfaceSide(int viewSide, float factor) {
        int scaled = (int) (viewSide * factor);
        if ((scaled & 1) != 0) scaled--;
        return Math.max(2, scaled);
    }

    /** Request scaled Surface dimensions only after Android has measured the full-screen view. */
    private void requestScaledSurfaceBuffer(SurfaceHolder holder) {
        if (gameSurface == null) return;
        int viewWidth = gameSurface.getWidth();
        int viewHeight = gameSurface.getHeight();
        if (viewWidth <= 0 || viewHeight <= 0) return;

        renderWidth = scaledSurfaceSide(viewWidth, resolutionScaleFactor);
        renderHeight = scaledSurfaceSide(viewHeight, resolutionScaleFactor);
        if (surfaceBufferWidth != renderWidth || surfaceBufferHeight != renderHeight) {
            logGameActivity("Pojav scale: View=" + viewWidth + "x" + viewHeight
                    + " factor=" + resolutionScaleFactor + " buffer="
                    + renderWidth + "x" + renderHeight, null);
            holder.setFixedSize(renderWidth, renderHeight);
        }
    }

    /** Initialize renderer/JVM only after surfaceChanged confirms the requested scaled buffer. */
    private void initializeRendererSurface(SurfaceHolder holder) {
        if (rendererSurfaceInitialized || surfaceBufferWidth <= 0 || surfaceBufferHeight <= 0) return;
        rendererSurfaceInitialized = true;
        try {
            JvmBridge.setDisplaySize(surfaceBufferWidth, surfaceBufferHeight);
            logGameActivity("Scaled logical/input size=" + surfaceBufferWidth + "x" + surfaceBufferHeight
                    + "; framebuffer=" + surfaceBufferWidth + "x" + surfaceBufferHeight
                    + "; factor=" + resolutionScaleFactor, null);
            if (usesSdl3) {
                logGameActivity("before-SDL3-surface-init", null);
                JvmBridge.prepareRendererEnvironment(getApplicationContext(), true, true);
                if (!SdlBridge.isEnabled()) {
                    SdlBridge.initialize(this, overlay, holder.getSurface(),
                            surfaceBufferWidth, surfaceBufferHeight);
                } else {
                    SdlBridge.onSurfaceCreated(holder.getSurface());
                    SdlBridge.onSurfaceChanged(holder, 0, surfaceBufferWidth, surfaceBufferHeight);
                }
                logGameActivity("SDL3 surface ready " + surfaceBufferWidth + "x" + surfaceBufferHeight, null);
            } else {
                logGameActivity("before-prepare-PojavExec-renderer", null);
                JvmBridge.prepareRendererEnvironment(getApplicationContext(), usesLwjgl3);
                logGameActivity("after-prepare-renderer lwjgl3=" + usesLwjgl3, null);

                if (usesLwjgl3) {
                    logGameActivity("before-PojavExec-setWindow", null);
                    TauriBridge.nativeSetupBridgeWindow(holder.getSurface());
                    logGameActivity("after-PojavExec-setWindow", null);
                }

                logGameActivity("before-JvmBridge-setSurface", null);
                JvmBridge.setSurface(holder.getSurface());
                logGameActivity("after-setSurface", null);
                if (usesLwjgl3) {
                    CallbackBridge.sendScreenSize(surfaceBufferWidth, surfaceBufferHeight);
                    logGameActivity("PojavExec logical/input size set to "
                            + surfaceBufferWidth + "x" + surfaceBufferHeight, null);
                }
            }
            surfaceReady = true;
            ensureInventoryFrame();
        } catch (Throwable error) {
            rendererSurfaceInitialized = false;
            surfaceReady = false;
            logGameActivity("FAIL-renderer-surface-initialization", error);
            if (usesSdl3) {
                try { SdlBridge.onSurfaceDestroyed(null); }
                catch (Throwable cleanupError) {
                    logGameActivity("FAIL-release-SDL3-surface-after-init-error", cleanupError);
                }
            } else {
                if (usesLwjgl3) {
                    try { JREUtils.releaseBridgeWindow(); }
                    catch (Throwable cleanupError) {
                        logGameActivity("FAIL-release-PojavExec-window-after-init-error", cleanupError);
                    }
                }
                try { JvmBridge.clearSurface(); }
                catch (Throwable cleanupError) {
                    logGameActivity("FAIL-clear-LiteJava-window-after-init-error", cleanupError);
                }
            }
            showGameActivityFailure(
                    "فشل تهيئة مكتبات اللعبة: " + error.getClass().getSimpleName());
            return;
        }

        if (!jvmStarted) {
            jvmStarted = true;
            final android.content.Context app = getApplicationContext();
            final String v = versionId == null ? "" : versionId;
            final int j = javaVersion;
            final int r = ramMb;
            final int gameDisplayWidth = surfaceBufferWidth;
            final int gameDisplayHeight = surfaceBufferHeight;
            logGameActivity("before-startFromRuntime-thread display="
                    + gameDisplayWidth + "x" + gameDisplayHeight, null);
            new Thread(() -> {
                try {
                    String result = JvmBridge.startFromRuntime(
                            app, j, v, r, gameDisplayWidth, gameDisplayHeight, instanceId, offlinePlayerName);
                    logGameActivity("startFromRuntime-returned: " + result, null);
                } catch (Throwable error) {
                    logGameActivity("FAIL-startFromRuntime", error);
                    handler.post(() -> showGameActivityFailure(
                            "فشل بدء JVM: " + error.getClass().getSimpleName()));
                }
            }, "LiteJava-JVM-Starter").start();
        }
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        logGameActivity("surfaceCreated-enter", null);
        surfaceReady = false;
        rendererSurfaceInitialized = false;
        surfaceBufferWidth = 0;
        surfaceBufferHeight = 0;
        if (gameSurface != null) gameSurface.post(() -> requestScaledSurfaceBuffer(holder));
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        if (width <= 0 || height <= 0) return;
        surfaceBufferWidth = width;
        surfaceBufferHeight = height;
        requestScaledSurfaceBuffer(holder);
        boolean matchesScaledBuffer = renderWidth > 0 && renderHeight > 0
                && width == renderWidth && height == renderHeight;
        logGameActivity("surfaceChanged format=" + format
                + " actualBuffer=" + width + "x" + height
                + " view=" + (gameSurface == null ? "unknown" :
                        gameSurface.getWidth() + "x" + gameSurface.getHeight())
                + " scale=" + resolutionScaleFactor
                + " expectedBuffer=" + renderWidth + "x" + renderHeight
                + " matched=" + matchesScaledBuffer, null);
        if (matchesScaledBuffer) {
            /*
             * SDL3 keeps its own native window dimensions after first initialization.
             * Android can resize the same Surface without calling surfaceDestroyed(),
             * so forward every confirmed post-init size change to SDL instead of
             * letting RenderPearl keep using a stale/minimized 1x1 surface.
             */
            if (usesSdl3 && rendererSurfaceInitialized && surfaceReady
                    && SdlBridge.isEnabled()) {
                try {
                    JvmBridge.setDisplaySize(width, height);
                    SdlBridge.onSurfaceChanged(holder, format, width, height);
                    logGameActivity("SDL3 surface resized " + width + "x" + height, null);
                } catch (Throwable error) {
                    logGameActivity("FAIL-SDL3-surface-resize", error);
                    showGameActivityFailure(
                            "فشل تحديث سطح SDL3: " + error.getClass().getSimpleName());
                }
            } else {
                initializeRendererSurface(holder);
            }
        }
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        logGameActivity("surfaceDestroyed-enter", null);
        surfaceReady = false;
        rendererSurfaceInitialized = false;
        surfaceBufferWidth = 0;
        surfaceBufferHeight = 0;
        ensureInventoryFrame();
        if (usesSdl3) {
            try {
                SdlBridge.onSurfaceDestroyed(holder);
                logGameActivity("surfaceDestroyed-release-SDL3-surface-complete", null);
            } catch (Throwable error) {
                logGameActivity("FAIL-surfaceDestroyed-release-SDL3-surface", error);
            }
        } else {
            if (usesLwjgl3) {
                try {
                    JREUtils.releaseBridgeWindow();
                    logGameActivity("surfaceDestroyed-release-PojavExec-window-complete", null);
                } catch (Throwable error) {
                    logGameActivity("FAIL-surfaceDestroyed-release-PojavExec-window", error);
                }
            }
            try {
                JvmBridge.clearSurface();
                logGameActivity("surfaceDestroyed-clearSurface-complete", null);
            } catch (Throwable error) {
                logGameActivity("FAIL-surfaceDestroyed-clearSurface", error);
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (usesSdl3) SdlBridge.onResume();
        logGameActivity("onResume", null);
    }

    @Override
    protected void onPause() {
        logGameActivity("onPause-enter", null);
        try {
            releaseAll();
            logGameActivity("onPause-releaseAll-complete", null);
        } catch (Throwable error) {
            logGameActivity("FAIL-onPause-releaseAll", error);
        }
        if (usesSdl3) SdlBridge.onPause();
        super.onPause();
        logGameActivity("onPause-exit", null);
    }

    @Override
    protected void onStop() {
        logGameActivity("onStop-enter", null);
        super.onStop();
        logGameActivity("onStop-exit", null);
    }

    @Override
    protected void onDestroy() {
        logGameActivity("onDestroy-enter", null);
        GameLog.close();
        super.onDestroy();
        logGameActivity("onDestroy-exit", null);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        try {
            if (usesSdl3) SdlBridge.setFocused(hasFocus);
            else if (usesLwjgl3) CallbackBridge.setWindowFocused(hasFocus);
            else if (hasFocus) JvmBridge.pushFocusIn();
        } catch (Throwable error) {
            logGameActivity("Game input focus bridge failed", error);
        }
        logGameActivity("onWindowFocusChanged hasFocus=" + hasFocus, null);
    }

    @Override
    public void onBackPressed() {
        if (usesSdl3) {
            SdlBridge.sendKey(256, true);
            SdlBridge.sendKey(256, false);
        } else if (usesLwjgl3) {
            CallbackBridge.sendKeycode(256, true);
            CallbackBridge.sendKeycode(256, false);
        } else {
            JvmBridge.pushKey(true);
            JvmBridge.pushKey(false);
        }
    }

    // ---------- Surface touch: tap = place, long press = break, drag = camera ----------

    private int inputWidth() {
        return Math.max(2, surfaceBufferWidth > 0 ? surfaceBufferWidth : renderWidth);
    }

    private int inputHeight() {
        return Math.max(2, surfaceBufferHeight > 0 ? surfaceBufferHeight : renderHeight);
    }

    private int gameX(View v, float x) {
        int width = inputWidth();
        // Use the same factor as Surface buffer sizing, like PojavLauncher.
        int mapped = (int) Math.floor(x * resolutionScaleFactor);
        return Math.max(0, Math.min(width - 1, mapped));
    }

    private int gameY(View v, float y) {
        int height = inputHeight();
        // Android and GLFW cursor coordinates both start at the top-left; do not invert Y.
        int mapped = (int) Math.floor(y * resolutionScaleFactor);
        return Math.max(0, Math.min(height - 1, mapped));
    }

    private boolean isCameraSide(View v, float x, float y) {
        // Never capture touches intended for on-screen controls.
        if (isControlAt(x, y)) return false;

        // In-world camera control is reserved for the right half.
        return !isMouseGrabbed() || x >= v.getWidth() * 0.50f;
    }

    private void beginCameraPointer(View v, MotionEvent e, int pointerIndex) {
        cameraPointerId = e.getPointerId(pointerIndex);
        cameraGestureInGame = isMouseGrabbed();
        float x = e.getX(pointerIndex);
        float y = e.getY(pointerIndex);
        int gx = gameX(v, x);
        int gy = gameY(v, y);
        lastCameraGameX = gx;
        lastCameraGameY = gy;
        if (cameraGestureInGame) {
            if (!usesLwjgl3) JvmBridge.pushTouch(1, gx, gy);
        } else if (usesSdl3) {
            SdlBridge.sendMousePosition(gx, gy);
            SdlBridge.sendMouseButton(0, true);
        } else if (usesLwjgl3) {
            CallbackBridge.sendCursorPos(gx, gy);
            CallbackBridge.sendMouseButton(0, true);
        } else {
            JvmBridge.pushTouch(1, gx, gy);
        }
        longFired = false;
        moved = false;
        downX = x;
        downY = y;
        if (cameraGestureInGame && actionsEnabled) {
            handler.postDelayed(longPress, LONG_PRESS_MS);
        }
    }

    private void finishCameraPointer(View v, MotionEvent e, int pointerIndex, boolean allowTap) {
        if (cameraPointerId == MotionEvent.INVALID_POINTER_ID) return;
        handler.removeCallbacks(longPress);
        float x = e.getX(pointerIndex);
        float y = e.getY(pointerIndex);
        int gx = gameX(v, x);
        int gy = gameY(v, y);
        if (cameraGestureInGame) {
            if (!usesLwjgl3 && !usesSdl3) JvmBridge.pushTouch(2, gx, gy);
            if (longFired) {
                sendMouseButton(1, false);
            } else if (allowTap && !moved && actionsEnabled) {
                sendMouseButton(3, true);
                sendMouseButton(3, false);
            }
        } else if (usesSdl3) {
            SdlBridge.sendMousePosition(gx, gy);
            SdlBridge.sendMouseButton(0, false);
        } else if (usesLwjgl3) {
            CallbackBridge.sendCursorPos(gx, gy);
            CallbackBridge.sendMouseButton(0, false);
        } else {
            JvmBridge.pushTouch(2, gx, gy);
        }
        longFired = false;
        cameraPointerId = MotionEvent.INVALID_POINTER_ID;
    }

    // ---------- Multi-touch: right half = camera, left half = joystick ----------

    private boolean onSurfaceTouch(View v, MotionEvent e) {
        final int action = e.getActionMasked();
        final int actionIndex = e.getActionIndex();

        if (action == MotionEvent.ACTION_DOWN) {
            if (isCameraSide(v, e.getX(actionIndex), e.getY(actionIndex))) {
                beginCameraPointer(v, e, actionIndex);
            }
            return true;
        }

        if (action == MotionEvent.ACTION_POINTER_DOWN) {
            // If the first finger started on the reserved left side, allow a later
            // finger on the right side to become the camera finger.
            if (cameraPointerId == MotionEvent.INVALID_POINTER_ID
                    && isCameraSide(v, e.getX(actionIndex), e.getY(actionIndex))) {
                beginCameraPointer(v, e, actionIndex);
            }
            return true;
        }

        if (action == MotionEvent.ACTION_MOVE) {
            if (cameraPointerId != MotionEvent.INVALID_POINTER_ID) {
                int index = e.findPointerIndex(cameraPointerId);
                if (index >= 0) {
                    float x = e.getX(index);
                    float y = e.getY(index);
                    int gx = gameX(v, x);
                    int gy = gameY(v, y);
                    // Android may deliver repeated stationary MOVE events while a finger is held.
                    // Avoid flooding the native input queue with identical cursor updates.
                    if (gx != lastCameraGameX || gy != lastCameraGameY) {
                        if (usesSdl3) {
                            if (cameraGestureInGame) {
                                SdlBridge.sendMouseMove(gx - lastCameraGameX, gy - lastCameraGameY);
                            } else {
                                SdlBridge.sendMousePosition(gx, gy);
                            }
                        } else if (usesLwjgl3) {
                            if (cameraGestureInGame) {
                                CallbackBridge.moveCursorBy(gx - lastCameraGameX, gy - lastCameraGameY);
                            } else {
                                CallbackBridge.sendCursorPos(gx, gy);
                            }
                        } else {
                            JvmBridge.pushTouch(0, gx, gy);
                        }
                        lastCameraGameX = gx;
                        lastCameraGameY = gy;
                    }
                    if (Math.abs(x - downX) > dp(10) || Math.abs(y - downY) > dp(10)) {
                        moved = true;
                        handler.removeCallbacks(longPress);
                    }
                }
            }
            return true;
        }

        if (action == MotionEvent.ACTION_POINTER_UP) {
            if (e.getPointerId(actionIndex) == cameraPointerId) {
                finishCameraPointer(v, e, actionIndex, true);
            }
            return true;
        }

        if (action == MotionEvent.ACTION_UP) {
            if (cameraPointerId != MotionEvent.INVALID_POINTER_ID) {
                finishCameraPointer(v, e, actionIndex, true);
            }
            return true;
        }

        if (action == MotionEvent.ACTION_CANCEL) {
            if (cameraPointerId != MotionEvent.INVALID_POINTER_ID) {
                handler.removeCallbacks(longPress);
                if (longFired) {
                    sendMouseButton(1, false);
                }
                if (!cameraGestureInGame) {
                    if (usesSdl3) SdlBridge.sendMouseButton(0, false);
                    else if (usesLwjgl3) CallbackBridge.sendMouseButton(0, false);
                    else JvmBridge.pushTouch(2, lastCameraGameX, lastCameraGameY);
                }
                longFired = false;
                cameraPointerId = MotionEvent.INVALID_POINTER_ID;
                cameraGestureInGame = false;
            }
            return true;
        }
        return true;
    }

    private void releaseAll() {
        handler.removeCallbacks(longPress);
        if (longFired) {
            sendMouseButton(1, false);
            longFired = false;
        }
        cameraPointerId = MotionEvent.INVALID_POINTER_ID;
        joystickPointerId = MotionEvent.INVALID_POINTER_ID;
        for (Control c : controls) {
            if (c.type == Control.TYPE_KEY) {
                if (latched.remove(c.id)) setKey(c.x11, false);
            } else if (c.type == Control.TYPE_MOUSE_LEFT || c.type == Control.TYPE_MOUSE_RIGHT) {
                latched.remove(c.id);
                sendMouseButton(c.type == Control.TYPE_MOUSE_LEFT ? 1 : 3, false);
            }
            mouseDragPoints.remove(c.id);
            View controlView = views.get(c.id);
            if (controlView != null) {
                controlView.setPressed(false);
                if (controlView instanceof Button) ((Button) controlView).setText(labelFor(c));
            }
            if (c.type == Control.TYPE_JOYSTICK && controlView instanceof Joystick) {
                ((Joystick) controlView).releaseStick();
            }
        }
        latched.clear();
    }

    // ---------- Layout persistence ----------

    private void applyHudPreferences() {
        if (prefs == null) return;
        int scalePercent = Math.max(50, Math.min(150,
                prefs.getInt("hud_control_scale_percent", 100)));
        int opacityPercent = Math.max(10, Math.min(100,
                prefs.getInt("hud_control_opacity_percent", 100)));
        float scale = scalePercent / 100.0f;
        float opacity = opacityPercent / 100.0f;
        for (Control control : controls) {
            if (control.type == Control.TYPE_JOYSTICK) {
                control.sizeDp = Math.max(20, Math.min(1000,
                        Math.round(control.sizeDp * scale)));
            } else {
                control.widthDp = Math.max(20, Math.min(1000,
                        Math.round(control.widthDp * scale)));
                control.heightDp = Math.max(20, Math.min(1000,
                        Math.round(control.heightDp * scale)));
                control.sizeDp = Math.max(control.widthDp, control.heightDp);
            }
            control.opacity = opacity;
        }
        logGameActivity("HUD preferences applied: size=" + scalePercent
                + "% opacity=" + opacityPercent + "% vibration="
                + prefs.getBoolean("hud_vibration_enabled", true), null);
    }

    private void performHudHaptic(View target) {
        if (target == null || prefs == null
                || !prefs.getBoolean("hud_vibration_enabled", true)) return;
        target.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
    }

    private void loadLayout() {
        controls.clear();
        String raw = prefs.getString(PREF_LAYOUT, null);
        if (raw != null) {
            try {
                ControlsIo.Result r = ControlsIo.fromJson(raw, screenWdp, screenHdp);
                controls.addAll(r.controls);
                actionsEnabled = r.actionsEnabled;
                ensureSettingsControl();
                return;
            } catch (Exception ignored) {
                controls.clear();
            }
        }
        applyDefaults();
        ensureSettingsControl();
    }

    private void ensureSettingsControl() {
        for (Control control : controls) {
            if ("settings".equals(control.id)) return;
        }
        controls.add(new Control("settings", "⚙", Control.TYPE_KEY, 9,
                false, 0.02f, 0.16f, 44));
    }

    private void applyDefaults() {
        controls.clear();
        controls.add(new Control("esc", "Esc", Control.TYPE_KEY, 9, false, 0.02f, 0.02f, 46));
        controls.add(new Control("f3", "F3", Control.TYPE_KEY, 69, false, 0.20f, 0.02f, 46));
        controls.add(new Control("f5", "F5", Control.TYPE_KEY, 71, false, 0.38f, 0.02f, 46));
        controls.add(new Control("inv", "Inv", Control.TYPE_KEY, 26, false, 0.56f, 0.02f, 46));
        controls.add(new Control("sneak", "Sneak", Control.TYPE_KEY, 50, false, 0.90f, 0.70f, 60));
        controls.add(new Control("jump", "Jump", Control.TYPE_KEY, 65, false, 0.92f, 0.90f, 66));
        controls.add(new Control("stick", "عصا التحكم", Control.TYPE_JOYSTICK, 0, false, 0.02f, 0.62f, 132));
        actionsEnabled = true;
    }

    private void saveLayout() {
        prefs.edit().putString(PREF_LAYOUT, ControlsIo.toJson(controls, actionsEnabled)).apply();
    }

    private String layoutSnapshot() {
        return ControlsIo.toJson(controls, actionsEnabled);
    }

    private void recordUndo() {
        undoHistory.push(layoutSnapshot());
        while (undoHistory.size() > HISTORY_LIMIT) undoHistory.removeLast();
        redoHistory.clear();
    }

    private void restoreHistory(boolean undo) {
        Deque<String> from = undo ? undoHistory : redoHistory;
        Deque<String> to = undo ? redoHistory : undoHistory;
        if (from.isEmpty()) {
            Toast.makeText(this, undo ? "لا توجد تعديلات للتراجع عنها" : "لا توجد خطوة لإعادتها", Toast.LENGTH_SHORT).show();
            return;
        }
        to.push(layoutSnapshot());
        try {
            ControlsIo.Result result = ControlsIo.fromJson(from.pop(), screenWdp, screenHdp);
            controls.clear();
            controls.addAll(result.controls);
            ensureSettingsControl();
            actionsEnabled = result.actionsEnabled;
            latched.clear();
            selectedControlId = null;
            saveLayout();
            rebuildControls();
            Toast.makeText(this, undo ? "تم التراجع عن آخر تعديل" : "تمت إعادة التعديل", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "تعذر استعادة التعديل: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    // ---------- Building the controls ----------

    private boolean isHudTouchFeedbackEnabled() {
        return prefs != null && prefs.getBoolean(PREF_TOUCH_FEEDBACK, false);
    }

    private StateListDrawable surface(boolean oval, float radiusDp) {
        GradientDrawable normal = new GradientDrawable();
        GradientDrawable pressed = new GradientDrawable();
        for (GradientDrawable g : new GradientDrawable[] {normal, pressed}) {
            g.setShape(oval ? GradientDrawable.OVAL : GradientDrawable.RECTANGLE);
            if (!oval) g.setCornerRadius(dp(radiusDp));
            g.setStroke(dp(1), 0x33FFFFFF);
        }
        normal.setColor(0x99101418);
        if (isHudTouchFeedbackEnabled()) {
            pressed.setColor(0xCC2E3A46);
            pressed.setStroke(dp(2), 0xFF5AA9E6);
        } else {
            // Same pixels for pressed and idle states: no temporary HUD tint.
            pressed.setColor(0x99101418);
            pressed.setStroke(dp(1), 0x33FFFFFF);
        }
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[] {android.R.attr.state_pressed}, pressed);
        states.addState(new int[] {}, normal);
        return states;
    }

    private void rebuildControls() {
        for (View v : views.values()) overlay.removeView(v);
        views.clear();
        for (Control c : controls) {
            View v;
            if (c.type == Control.TYPE_JOYSTICK) {
                v = new Joystick(this);
            } else {
                Button b = new Button(this);
                b.setAllCaps(false);
                b.setTextColor(0xFFF2F5F8);
                b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                b.setPadding(0, 0, 0, 0);
                b.setBackground(surface(c.circular, 10));
                b.setText(labelFor(c));
                applyButtonIcon(b, c);
                v = b;
            }
            v.setAlpha(Math.max(0.10f, Math.min(1.0f, c.opacity)));
            v.setOnTouchListener((vv, e) -> onControlTouch(c, vv, e));
            overlay.addView(v, new FrameLayout.LayoutParams(
                    dp(c.type == Control.TYPE_JOYSTICK ? c.sizeDp : c.widthDp),
                    dp(c.type == Control.TYPE_JOYSTICK ? c.sizeDp : c.heightDp)));
            views.put(c.id, v);
        }

        if (selectionOverlay == null) {
            selectionOverlay = new SelectionOverlay(this);
            overlay.addView(selectionOverlay, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } else {
            selectionOverlay.bringToFront();
        }
        if (selectedControlId != null && !views.containsKey(selectedControlId)) {
            selectedControlId = null;
        }
        selectionOverlay.setVisibility(editMode ? View.VISIBLE : View.GONE);
        layoutControls();
        selectionOverlay.invalidate();
        if (editorRoot != null) editorRoot.bringToFront();
    }

    private String labelFor(Control c) {
        return latched.contains(c.id) ? c.name + " ●" : c.name;
    }

    private void applyButtonIcon(Button button, Control control) {
        String iconName = control.id;
        if ("esc".equals(iconName)) iconName = "pause";
        if ("inv".equals(iconName)) iconName = "inventory";
        if ("f3".equals(iconName) || "f5".equals(iconName)) iconName = "key_pill";
        int resourceId = getResources().getIdentifier(
                "hud_" + iconName, "drawable", getPackageName());
        if (resourceId == 0) return;
        android.graphics.Bitmap bitmap = BitmapFactory.decodeResource(getResources(), resourceId);
        if (bitmap == null) return;
        Drawable icon = new android.graphics.drawable.BitmapDrawable(getResources(), bitmap);
        int iconSize = dp(Math.max(18, Math.min(30, control.sizeDp / 2)));
        int iconHeight = "key_pill".equals(iconName) ? Math.max(dp(10), iconSize / 2) : iconSize;
        icon.setBounds(0, 0, iconSize, iconHeight);
        button.setCompoundDrawables(null, icon, null, null);
        button.setCompoundDrawablePadding(dp(1));
    }

    private void layoutControls() {
        int w = overlay.getWidth();
        int h = overlay.getHeight();
        if (w <= 0 || h <= 0) return;
        for (Control c : controls) {
            View v = views.get(c.id);
            if (v == null) continue;
            int width = dp(c.type == Control.TYPE_JOYSTICK ? c.sizeDp : c.widthDp);
            int height = dp(c.type == Control.TYPE_JOYSTICK ? c.sizeDp : c.heightDp);
            v.setX(c.xFrac * Math.max(0, w - width));
            v.setY(c.yFrac * Math.max(0, h - height));
        }
    }

    private float dragRawX;
    private float dragRawY;
    private float dragX;
    private float dragY;
    private boolean dragged;

    // HUD editor selection and resize state. This is active only while editMode is enabled.
    private static final int EDITOR_LONG_PRESS_MS = 550;
    private String selectedControlId;
    private SelectionOverlay selectionOverlay;
    private FrameLayout editorRoot;
    private TextView editorPanelReopenButton;
    private LinearLayout editorProperties;
    private TextView editorSelectedTitle;
    private View inventoryFrame;
    private float inventoryX = 0.28f, inventoryY = 0.90f, inventoryWidth = 0.43f, inventoryHeight = 0.075f;
    private float inventoryOpacity = 0.55f;
    private boolean inventoryDragging;
    private float inventoryDownX, inventoryDownY, inventoryStartX, inventoryStartY;
    private float inventoryTouchX;
    private int inventorySelectedSlot;

    private Control pendingEditorControl;
    private float resizeStartTouchX;
    private float resizeStartTouchY;
    private float resizeStartLeft;
    private float resizeStartTop;
    private int resizeStartSizeDp;
    private int resizeStartWidthDp;
    private int resizeStartHeightDp;
    private Control resizingControl;
    private View resizingView;
    private final Runnable editorLongPress = () -> {
        if (editMode && pendingEditorControl != null && !dragged) {
            openEditor(pendingEditorControl, false);
        }
    };

    private boolean onControlTouch(Control c, View v, MotionEvent e) {
        if (editMode) return onEditTouch(c, v, e);
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) performHudHaptic(v);
        if ("settings".equals(c.id)) {
            if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                selectedControlId = c.id;
                openSettings();
            }
            return true;
        }
        if (c.type == Control.TYPE_JOYSTICK) return true;
        if (c.type == Control.TYPE_MOUSE_LEFT || c.type == Control.TYPE_MOUSE_RIGHT) {
            int button = c.type == Control.TYPE_MOUSE_LEFT ? 1 : 3;
            int action = e.getActionMasked();

            if (action == MotionEvent.ACTION_DOWN) {
                mouseDragPoints.put(c.id, new float[] {e.getX(), e.getY()});
                if (c.toggle) {
                    if (latched.remove(c.id)) {
                        sendMouseButton(button, false);
                    } else {
                        latched.add(c.id);
                        sendMouseButton(button, true);
                    }
                    if (v instanceof Button) ((Button) v).setText(labelFor(c));
                    v.setPressed(latched.contains(c.id));
                } else {
                    sendMouseButton(button, true);
                    v.setPressed(true);
                }
                return true;
            }

            if (action == MotionEvent.ACTION_MOVE) {
                float[] last = mouseDragPoints.get(c.id);
                boolean held = c.toggle ? latched.contains(c.id) : v.isPressed();
                if (c.dragAim && held && last != null && overlay != null
                        && overlay.getWidth() > 0 && overlay.getHeight() > 0) {
                    float dx = e.getX() - last[0];
                    float dy = e.getY() - last[1];
                    int gameDx = Math.round(dx * resolutionScaleFactor);
                    int gameDy = Math.round(dy * resolutionScaleFactor);
                    if (gameDx != 0 || gameDy != 0) moveCursorBy(gameDx, gameDy);
                }
                mouseDragPoints.put(c.id, new float[] {e.getX(), e.getY()});
                return true;
            }

            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                mouseDragPoints.remove(c.id);
                if (!c.toggle) {
                    sendMouseButton(button, false);
                    v.setPressed(false);
                } else {
                    v.setPressed(latched.contains(c.id));
                }
                return true;
            }
            return true;
        }
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            mouseDragPoints.put(c.id, new float[] {e.getX(), e.getY()});
            if (c.toggle) {
                if (latched.remove(c.id)) {
                    setKey(c.x11, false);
                } else {
                    latched.add(c.id);
                    setKey(c.x11, true);
                }
                ((Button) v).setText(labelFor(c));
                v.setPressed(latched.contains(c.id));
            } else {
                setKey(c.x11, true);
                v.setPressed(true);
            }
            return true;
        }
        if (action == MotionEvent.ACTION_MOVE) {
            float[] last = mouseDragPoints.get(c.id);
            boolean held = c.toggle ? latched.contains(c.id) : v.isPressed();
            if (c.dragAim && held && last != null && overlay != null
                    && overlay.getWidth() > 0 && overlay.getHeight() > 0) {
                int gameDx = Math.round((e.getX() - last[0]) * resolutionScaleFactor);
                int gameDy = Math.round((e.getY() - last[1]) * resolutionScaleFactor);
                if (gameDx != 0 || gameDy != 0) moveCursorBy(gameDx, gameDy);
            }
            mouseDragPoints.put(c.id, new float[] {e.getX(), e.getY()});
            return true;
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            mouseDragPoints.remove(c.id);
            if (!c.toggle) setKey(c.x11, false);
            v.setPressed(c.toggle && latched.contains(c.id));
            return true;
        }
        return true;
    }

    private boolean onEditTouch(Control c, View v, MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                selectedControlId = c.id;
                showEditorPanelForSelection();
                if (selectionOverlay != null) selectionOverlay.invalidate();
                refreshEditorProperties();
                handler.removeCallbacks(editorLongPress);
                pendingEditorControl = c;
                dragRawX = e.getRawX();
                dragRawY = e.getRawY();
                dragX = v.getX();
                dragY = v.getY();
                dragged = false;
                handler.postDelayed(editorLongPress, EDITOR_LONG_PRESS_MS);
                return true;
            case MotionEvent.ACTION_MOVE: {
                float dx = e.getRawX() - dragRawX;
                float dy = e.getRawY() - dragRawY;
                if ((Math.abs(dx) > dp(6) || Math.abs(dy) > dp(6)) && !dragged) {
                    recordUndo();
                    dragged = true;
                    handler.removeCallbacks(editorLongPress);
                }
                float nx = dragX + dx;
                float ny = dragY + dy;
                nx = Math.max(0, Math.min(nx, overlay.getWidth() - v.getWidth()));
                ny = Math.max(0, Math.min(ny, overlay.getHeight() - v.getHeight()));
                v.setX(nx);
                v.setY(ny);
                if (selectionOverlay != null) selectionOverlay.invalidate();
                return true;
            }
            case MotionEvent.ACTION_UP:
                handler.removeCallbacks(editorLongPress);
                pendingEditorControl = null;
                if (dragged) {
                    int free = Math.max(1, overlay.getWidth() - v.getWidth());
                    int freeY = Math.max(1, overlay.getHeight() - v.getHeight());
                    c.xFrac = Math.max(0f, Math.min(1f, v.getX() / free));
                    c.yFrac = Math.max(0f, Math.min(1f, v.getY() / freeY));
                    saveLayout();
                    showEditorPanelForSelection();
                    refreshEditorProperties();
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                handler.removeCallbacks(editorLongPress);
                pendingEditorControl = null;
                return true;
            default:
                return true;
        }
    }

    /** Draws the selected HUD frame and handles touches only on its resize knob. */
    private final class SelectionOverlay extends View {
        private final Paint framePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint knobOuterPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint knobInnerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint labelBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint labelTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        SelectionOverlay(Context context) {
            super(context);
            // Must be clickable so its empty-area tap handler can dismiss the side panel.
            // It returns false for normal control-body touches, preserving drag handling.
            setClickable(true);
            setFocusable(false);
            framePaint.setStyle(Paint.Style.STROKE);
            framePaint.setStrokeWidth(dp(2));
            framePaint.setColor(0xFF58B7FF);
            knobOuterPaint.setColor(0xFF102A3C);
            knobInnerPaint.setColor(0xFFFFFFFF);
            labelBgPaint.setColor(0xE6101822);
            labelTextPaint.setColor(0xFFFFFFFF);
            labelTextPaint.setTextSize(dp(12));
            labelTextPaint.setFakeBoldText(true);
        }

        private Control selectedControl() {
            if (selectedControlId == null) return null;
            for (Control c : controls) if (selectedControlId.equals(c.id)) return c;
            return null;
        }

        private View selectedView() {
            return selectedControlId == null ? null : views.get(selectedControlId);
        }

        private float handleX(Control c, View target) {
            float margin = dp(13);
            int width = c.type == Control.TYPE_JOYSTICK ? c.sizeDp : c.widthDp;
            return Math.max(margin, Math.min(target.getX() + dp(width), getWidth() - margin));
        }

        private float handleY(Control c, View target) {
            float margin = dp(13);
            int height = c.type == Control.TYPE_JOYSTICK ? c.sizeDp : c.heightDp;
            return Math.max(margin, Math.min(target.getY() + dp(height), getHeight() - margin));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (!editMode) return;
            Control c = selectedControl();
            View target = selectedView();
            if (c == null || target == null) return;

            float pad = dp(4);
            float left = target.getX() - pad;
            float top = target.getY() - pad;
            int controlWidth = c.type == Control.TYPE_JOYSTICK ? c.sizeDp : c.widthDp;
            int controlHeight = c.type == Control.TYPE_JOYSTICK ? c.sizeDp : c.heightDp;
            float right = target.getX() + dp(controlWidth) + pad;
            float bottom = target.getY() + dp(controlHeight) + pad;
            canvas.drawRoundRect(left, top, right, bottom, dp(10), dp(10), framePaint);

            float hx = handleX(c, target);
            float hy = handleY(c, target);
            canvas.drawCircle(hx, hy, dp(13), knobOuterPaint);
            canvas.drawCircle(hx, hy, dp(8), knobInnerPaint);

            String label = c.type == Control.TYPE_JOYSTICK
                    ? c.sizeDp + " dp" : c.widthDp + " × " + c.heightDp + " dp";
            float textWidth = labelTextPaint.measureText(label);
            float boxWidth = textWidth + dp(16);
            float boxHeight = dp(25);
            float boxLeft = target.getX() + (dp(controlWidth) - boxWidth) / 2f;
            boxLeft = Math.max(dp(4), Math.min(boxLeft, getWidth() - boxWidth - dp(4)));
            float boxTop = Math.max(dp(4), top - boxHeight - dp(5));
            canvas.drawRoundRect(boxLeft, boxTop, boxLeft + boxWidth, boxTop + boxHeight,
                    dp(8), dp(8), labelBgPaint);
            canvas.drawText(label, boxLeft + dp(8), boxTop + dp(17), labelTextPaint);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (!editMode) return false;
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                Control c = selectedControl();
                View target = selectedView();
                if (c == null || target == null) {
                    if (editorRoot != null && editorRoot.getChildCount() > 0) {
                        View panel = editorRoot.getChildAt(0);
                        if (panel.getVisibility() == View.VISIBLE) {
                            panel.setVisibility(View.GONE);
                            if (editorPanelReopenButton != null) {
                                editorPanelReopenButton.setVisibility(View.VISIBLE);
                            }
                        }
                    }
                    return false;
                }
                float hx = handleX(c, target);
                float hy = handleY(c, target);
                float hit = dp(22);
                if (Math.abs(e.getX() - hx) > hit || Math.abs(e.getY() - hy) > hit) {
                    if (editorRoot != null && editorRoot.getChildCount() > 0) {
                        View panel = editorRoot.getChildAt(0);
                        float px = e.getX(), py = e.getY();
                        if (panel.getVisibility() == View.VISIBLE
                                && (px < panel.getX() || px > panel.getX() + panel.getWidth()
                                || py < panel.getY() || py > panel.getY() + panel.getHeight())) {
                            panel.setVisibility(View.GONE);
                            if (editorPanelReopenButton != null) {
                                editorPanelReopenButton.setVisibility(View.VISIBLE);
                            }
                        }
                    }
                    return false; // Let the actual control receive body-drag touches.
                }
                resizingControl = c;
                resizingView = target;
                recordUndo();
                resizeStartTouchX = e.getX();
                resizeStartTouchY = e.getY();
                resizeStartLeft = target.getX();
                resizeStartTop = target.getY();
                resizeStartSizeDp = c.sizeDp;
                resizeStartWidthDp = c.widthDp;
                resizeStartHeightDp = c.heightDp;
                return true;
            }

            if (resizingControl == null || resizingView == null) return false;
            if (action == MotionEvent.ACTION_MOVE) {
                float dx = e.getX() - resizeStartTouchX;
                float dy = e.getY() - resizeStartTouchY;
                int nextWidth = Math.max(10, Math.min(1000,
                        resizeStartWidthDp + Math.round(dx / density)));
                int nextHeight = Math.max(10, Math.min(1000,
                        resizeStartHeightDp + Math.round(dy / density)));
                if (resizingControl.type == Control.TYPE_JOYSTICK) {
                    int nextSize = Math.max(10, Math.min(1000,
                            resizeStartSizeDp + Math.round(((dx + dy) * 0.5f) / density)));
                    resizingControl.sizeDp = nextSize;
                    nextWidth = nextHeight = nextSize;
                } else {
                    resizingControl.widthDp = nextWidth;
                    resizingControl.heightDp = nextHeight;
                    resizingControl.sizeDp = Math.max(nextWidth, nextHeight);
                }

                int pxWidth = dp(nextWidth);
                int pxHeight = dp(nextHeight);
                ViewGroup.LayoutParams lp = resizingView.getLayoutParams();
                lp.width = pxWidth;
                lp.height = pxHeight;
                resizingView.setLayoutParams(lp);
                float maxX = Math.max(0, overlay.getWidth() - pxWidth);
                float maxY = Math.max(0, overlay.getHeight() - pxHeight);
                resizingView.setX(Math.max(0, Math.min(resizeStartLeft, maxX)));
                resizingView.setY(Math.max(0, Math.min(resizeStartTop, maxY)));
                invalidate();
                return true;
            }

            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                if (action == MotionEvent.ACTION_UP) {
                    int pxWidth = dp(resizingControl.type == Control.TYPE_JOYSTICK
                            ? resizingControl.sizeDp : resizingControl.widthDp);
                    int pxHeight = dp(resizingControl.type == Control.TYPE_JOYSTICK
                            ? resizingControl.sizeDp : resizingControl.heightDp);
                    float freeX = Math.max(1, overlay.getWidth() - pxWidth);
                    float freeY = Math.max(1, overlay.getHeight() - pxHeight);
                    resizingControl.xFrac = Math.max(0f, Math.min(1f, resizingView.getX() / freeX));
                    resizingControl.yFrac = Math.max(0f, Math.min(1f, resizingView.getY() / freeY));
                    saveLayout();
                }
                resizingControl = null;
                resizingView = null;
                invalidate();
                return true;
            }
            return true;
        }
    }

    // ---------- Settings ----------

    private GradientDrawable editorCard(int color, int stroke) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(12));
        bg.setStroke(dp(1), stroke);
        return bg;
    }

    private View editorMenuItem(String title, String subtitle, Dialog dialog, Runnable action) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setPadding(dp(15), dp(9), dp(15), dp(9));
        item.setBackground(editorCard(0xFF202B3A, 0xFF35485E));
        item.setMinimumHeight(dp(58));

        TextView heading = new TextView(this);
        heading.setText(title);
        heading.setTextColor(0xFFF2F6FC);
        heading.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        heading.setGravity(Gravity.RIGHT);
        heading.setTypeface(null, android.graphics.Typeface.BOLD);
        item.addView(heading, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView detail = new TextView(this);
            detail.setText(subtitle);
            detail.setTextColor(0xFF9EADBF);
            detail.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            detail.setGravity(Gravity.RIGHT);
            LinearLayout.LayoutParams detailLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            detailLp.topMargin = dp(3);
            item.addView(detail, detailLp);
        }
        item.setOnClickListener(v -> {
            dialog.dismiss();
            action.run();
        });
        return item;
    }

    /** Screenshot-inspired editor: live game preview on the right, tools and properties on the left. */
    private void openSettings() {
        String[] options = {
                "إيماءات التكسير والبناء: " + (actionsEnabled ? "تشغيل" : "إيقاف"),
                "تحرير أزرار HUD",
                "استيراد إعدادات الأزرار",
                "تصدير إعدادات الأزرار",
                "القوالب",
                "تأثير الضغط البصري على HUD: "
                        + (isHudTouchFeedbackEnabled() ? "تشغيل" : "إيقاف"),
                "إلغاء"
        };
        new AlertDialog.Builder(this)
                .setTitle("إعدادات اللعبة")
                .setItems(options, (dialog, which) -> {
                    if (which == 0) {
                        actionsEnabled = !actionsEnabled;
                        saveLayout();
                        Toast.makeText(this,
                                actionsEnabled ? "تم تشغيل الإيماءات" : "تم إيقاف الإيماءات",
                                Toast.LENGTH_SHORT).show();
                    } else if (which == 1) {
                        openHudEditor();
                    } else if (which == 2) {
                        startFileIo(REQ_IMPORT);
                    } else if (which == 3) {
                        startFileIo(REQ_EXPORT);
                    } else if (which == 4) {
                        showHudPresets();
                    } else if (which == 5) {
                        boolean enabled = !isHudTouchFeedbackEnabled();
                        prefs.edit().putBoolean(PREF_TOUCH_FEEDBACK, enabled).apply();
                        rebuildControls();
                        Toast.makeText(this,
                                enabled ? "تم تشغيل تأثيرات الضغط على HUD"
                                        : "تم إيقاف تأثيرات الضغط على HUD",
                                Toast.LENGTH_SHORT).show();
                    }
                })
                .show();
    }

    private void openHudEditor() {
        if (editorRoot != null) {
            editorRoot.setVisibility(View.VISIBLE);
            showEditorPanelForSelection();
            return;
        }
        editMode = true;
        handler.removeCallbacks(editorLongPress);
        pendingEditorControl = null;
        if (selectedControlId == null && !controls.isEmpty()) selectedControlId = controls.get(0).id;
        rebuildControls();

        editorRoot = new FrameLayout(this);
        editorRoot.setBackgroundColor(0x00000000);
        editorRoot.setClickable(false);
        editorRoot.setElevation(dp(100));
        Control initialSelected = findSelectedControl();
        boolean panelOnLeft = initialSelected == null || initialSelected.xFrac >= 0.5f;
        FrameLayout.LayoutParams panelLp = new FrameLayout.LayoutParams(dp(238),
                ViewGroup.LayoutParams.MATCH_PARENT, Gravity.TOP | (panelOnLeft ? Gravity.LEFT : Gravity.RIGHT));
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(10), dp(10), dp(10), dp(10));
        panel.setBackground(editorCard(0xFF101827, 0xFF26374D));
        panel.setElevation(dp(101));
        panel.setClickable(true);
        panel.setOnClickListener(v -> { });
        editorRoot.addView(panel, panelLp);

        editorPanelReopenButton = editorText("إظهار القائمة", 12, 0xFFFFFFFF, true);
        editorPanelReopenButton.setGravity(Gravity.CENTER);
        editorPanelReopenButton.setBackground(editorCard(0xFF174D50, 0xFF21B58A));
        editorPanelReopenButton.setVisibility(View.GONE);
        FrameLayout.LayoutParams reopenLp = new FrameLayout.LayoutParams(
                dp(108), dp(42), Gravity.TOP | Gravity.RIGHT);
        reopenLp.topMargin = dp(12);
        reopenLp.rightMargin = dp(12);
        editorRoot.addView(editorPanelReopenButton, reopenLp);
        editorPanelReopenButton.setOnClickListener(v -> showEditorPanelForSelection());

        // Left panel header and item list.
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setOrientation(LinearLayout.HORIZONTAL);
        panel.addView(header, new LinearLayout.LayoutParams(-1, dp(42)));

        TextView heading = editorText("مصمم أزرار Minecraft", 16, 0xFFF1F5FA, true);
        heading.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        header.addView(heading, new LinearLayout.LayoutParams(0, -1, 1f));

        TextView closePanel = editorText("×", 26, 0xFFFFFFFF, true);
        closePanel.setGravity(Gravity.CENTER);
        closePanel.setBackground(editorCard(0xFF8B3038, 0xFFB94A55));
        closePanel.setOnClickListener(v -> {
            panel.setVisibility(View.GONE);
            if (editorPanelReopenButton != null) {
                editorPanelReopenButton.setVisibility(View.VISIBLE);
            }
        });
        header.addView(closePanel, new LinearLayout.LayoutParams(dp(38), dp(36)));
        TextView sub = editorText("قائمة العناصر", 13, 0xFF9EADBF, true);
        sub.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        panel.addView(sub, new LinearLayout.LayoutParams(-1, dp(30)));

         ScrollView itemScroll = new ScrollView(this);
        LinearLayout itemList = new LinearLayout(this);
        itemList.setOrientation(LinearLayout.VERTICAL);
        itemScroll.addView(itemList);
        panel.addView(itemScroll, new LinearLayout.LayoutParams(-1, dp(115)));
        for (Control c : new ArrayList<>(controls)) {
            final Control item = c;
            Button row = new Button(this);
            row.setAllCaps(false);
            row.setText(item.name + (item.type == Control.TYPE_JOYSTICK ? "  ·  عصا" : "  ·  زر"));
            row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            row.setTextColor(0xFFEAF2FA);
            row.setGravity(Gravity.CENTER_VERTICAL | Gravity.RIGHT);
            row.setBackground(editorCard(item.id.equals(selectedControlId) ? 0xFF174D50 : 0xFF202B3A,
                    item.id.equals(selectedControlId) ? 0xFF21B58A : 0xFF35485E));
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, dp(43));
            rowLp.bottomMargin = dp(5);
            itemList.addView(row, rowLp);
            row.setOnClickListener(v -> {
                selectedControlId = item.id;
                showEditorPanelForSelection();
                selectionOverlay.invalidate();
                refreshEditorProperties();
            });
        }

        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.CENTER);
        panel.addView(actions, new LinearLayout.LayoutParams(-1, dp(44)));
        addCompactEditorButton(actions, "+ زر", this::showAddControlDialog);
        addCompactEditorButton(actions, "شريط الإنفنتوري", this::showInventoryFrameProperties);
        addCompactEditorButton(actions, "حذف", () -> {
            Control selected = findSelectedControl();
            if (selected == null || selected.type == Control.TYPE_JOYSTICK) {
                Toast.makeText(this, "لا يمكن حذف عصا الحركة من هنا", Toast.LENGTH_SHORT).show();
                return;
            }
            recordUndo();
            latched.remove(selected.id);
            if (selected.type == Control.TYPE_MOUSE_LEFT || selected.type == Control.TYPE_MOUSE_RIGHT) {
                sendMouseButton(selected.type == Control.TYPE_MOUSE_LEFT ? 1 : 3, false);
            }
            mouseDragPoints.remove(selected.id);
            controls.remove(selected);
            selectedControlId = controls.isEmpty() ? null : controls.get(0).id;
            saveLayout();
            rebuildControls();
            reopenEditorPanel();
        });

        TextView propertiesTitle = editorText("خصائص الزر", 14, 0xFF26C69A, true);
        propertiesTitle.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        panel.addView(propertiesTitle, new LinearLayout.LayoutParams(-1, dp(36)));
        editorSelectedTitle = editorText("اختر عنصرًا", 13, 0xFFF1F5FA, true);
        editorSelectedTitle.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        panel.addView(editorSelectedTitle, new LinearLayout.LayoutParams(-1, dp(32)));
        ScrollView propertiesScroll = new ScrollView(this);
        propertiesScroll.setFillViewport(false);
        editorProperties = new LinearLayout(this);
        editorProperties.setOrientation(LinearLayout.VERTICAL);
        propertiesScroll.addView(editorProperties);
        panel.addView(propertiesScroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout bottomTools = new LinearLayout(this);
        bottomTools.setGravity(Gravity.CENTER);
        panel.addView(bottomTools, new LinearLayout.LayoutParams(-1, dp(44)));
        addCompactEditorButton(bottomTools, "تراجع", () -> { restoreHistory(true); reopenEditorPanel(); });
        addCompactEditorButton(bottomTools, "إعادة", () -> { restoreHistory(false); reopenEditorPanel(); });

        LinearLayout doneTools = new LinearLayout(this);
        doneTools.setGravity(Gravity.CENTER);
        panel.addView(doneTools, new LinearLayout.LayoutParams(-1, dp(44)));
        addCompactEditorButton(doneTools, "تم", this::closeHudEditor);

        // The old JSON / add / preset toolbar was removed; all editing actions live in the side panel.
        TextView hint = editorText("اسحب أي زر في المعاينة لتغيير مكانه", 12, 0xFFFFFFFF, true);
        hint.setGravity(Gravity.CENTER);
        hint.setBackground(editorCard(0xAA17283D, 0x553FFFFF));
        FrameLayout.LayoutParams hintLp = new FrameLayout.LayoutParams(-2, dp(34),
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        hintLp.topMargin = dp(62);
        editorRoot.addView(hint, hintLp);
        overlay.addView(editorRoot, new FrameLayout.LayoutParams(-1, -1));
        ensureInventoryFrame();
        if (selectionOverlay != null) selectionOverlay.bringToFront();
        editorRoot.bringToFront();
        refreshEditorProperties();
    }

    private void showEditorPanelForSelection() {
        if (editorRoot == null || editorRoot.getChildCount() == 0) return;
        View panel = editorRoot.getChildAt(0);
        Control selected = findSelectedControl();
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) panel.getLayoutParams();
        lp.gravity = Gravity.TOP | (selected == null || selected.xFrac >= 0.5f ? Gravity.LEFT : Gravity.RIGHT);
        panel.setLayoutParams(lp);
        panel.setVisibility(View.VISIBLE);
        if (editorPanelReopenButton != null) {
            editorPanelReopenButton.setVisibility(View.GONE);
        }
        panel.bringToFront();
        editorRoot.bringToFront();
    }

    private TextView editorText(String value, int size, int color, boolean bold) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextColor(color);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        if (bold) text.setTypeface(null, android.graphics.Typeface.BOLD);
        return text;
    }

    private Control findSelectedControl() {
        if (selectedControlId == null) return null;
        for (Control c : controls) if (selectedControlId.equals(c.id)) return c;
        return null;
    }

    private interface EditorValueChanged { void onChanged(int value); }

    private void addEditorSlider(String label, int value, int max, EditorValueChanged changed) {
        TextView title = editorText(label + "  " + (max == 990 ? value + 10 : value) + (max == 990 ? " dp" : "%"), 11,
                0xFFDCE6F1, false);
        title.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        editorProperties.addView(title, new LinearLayout.LayoutParams(-1, dp(24)));
        SeekBar bar = new SeekBar(this);
        bar.setMax(max);
        bar.setProgress(Math.max(0, Math.min(max, value)));
        editorProperties.addView(bar, new LinearLayout.LayoutParams(-1, dp(30)));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seek, int progress, boolean fromUser) {
                title.setText(label + "  " + (max == 990 ? progress + 10 : progress) + (max == 990 ? " dp" : "%"));
                if (fromUser) changed.onChanged(progress);
            }
            @Override public void onStartTrackingTouch(SeekBar seek) { recordUndo(); }
            @Override public void onStopTrackingTouch(SeekBar seek) { saveLayout(); }
        });
    }

    private void addEditorDimensionControl(String label, int value, EditorValueChanged changed) {
        TextView title = editorText(label, 11, 0xFFDCE6F1, true);
        title.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        editorProperties.addView(title, new LinearLayout.LayoutParams(-1, dp(24)));

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        editorProperties.addView(row, new LinearLayout.LayoutParams(-1, dp(38)));

        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setText(String.valueOf(value));
        input.setSelectAllOnFocus(true);
        row.addView(input, new LinearLayout.LayoutParams(dp(72), dp(38)));

        TextView unit = editorText("dp", 11, 0xFFDCE6F1, false);
        row.addView(unit, new LinearLayout.LayoutParams(dp(28), dp(38)));

        SeekBar bar = new SeekBar(this);
        bar.setMax(990);
        bar.setProgress(Math.max(0, Math.min(990, value - 10)));
        editorProperties.addView(bar, new LinearLayout.LayoutParams(-1, dp(30)));

        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seek, int progress, boolean fromUser) {
                int next = progress + 10;
                input.setText(String.valueOf(next));
                if (fromUser) changed.onChanged(next);
            }
            @Override public void onStartTrackingTouch(SeekBar seek) { recordUndo(); }
            @Override public void onStopTrackingTouch(SeekBar seek) { saveLayout(); }
        });

        input.setOnFocusChangeListener((view, hasFocus) -> {
            if (hasFocus) return;
            int next;
            try {
                next = Integer.parseInt(input.getText().toString().trim());
            } catch (Exception ex) {
                next = bar.getProgress() + 10;
            }
            next = Math.max(10, Math.min(1000, next));
            input.setText(String.valueOf(next));
            bar.setProgress(next - 10);
            recordUndo();
            changed.onChanged(next);
            saveLayout();
        });
    }

    private void applyControlDimensions(Control c) {
        View v = views.get(c.id);
        if (v == null) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) v.getLayoutParams();
        lp.width = dp(c.type == Control.TYPE_JOYSTICK ? c.sizeDp : c.widthDp);
        lp.height = dp(c.type == Control.TYPE_JOYSTICK ? c.sizeDp : c.heightDp);
        v.setLayoutParams(lp);
        layoutControls();
        if (selectionOverlay != null) selectionOverlay.invalidate();
    }

    private void refreshEditorProperties() {
        if (editorProperties == null) return;
        editorProperties.removeAllViews();
        Control c = findSelectedControl();
        if (c == null) {
            if (editorSelectedTitle != null) editorSelectedTitle.setText("اختر زرًا من القائمة أو المعاينة");
            return;
        }
        if (editorSelectedTitle != null) editorSelectedTitle.setText("العنصر المحدد: " + c.name);
        if (c.type == Control.TYPE_KEY || c.type == Control.TYPE_MOUSE_LEFT || c.type == Control.TYPE_MOUSE_RIGHT) {
            LinearLayout shapeRow = new LinearLayout(this);
            shapeRow.setGravity(Gravity.CENTER);
            editorProperties.addView(shapeRow, new LinearLayout.LayoutParams(-1, dp(38)));
            addCompactEditorButton(shapeRow, "دائري", () -> {
                recordUndo(); c.circular = true; View v = views.get(c.id);
                if (v instanceof Button) ((Button) v).setBackground(surface(true, 10));
                saveLayout(); refreshEditorProperties();
            });
            addCompactEditorButton(shapeRow, "مربع", () -> {
                recordUndo(); c.circular = false; View v = views.get(c.id);
                if (v instanceof Button) ((Button) v).setBackground(surface(false, 10));
                saveLayout(); refreshEditorProperties();
            });
        }
        if (c.type == Control.TYPE_KEY || c.type == Control.TYPE_MOUSE_LEFT
                || c.type == Control.TYPE_MOUSE_RIGHT) {
            CheckBox toggleOption = new CheckBox(this);
            toggleOption.setText("تبديل الضغط: ضغطة للتثبيت وضغطة للتحرير");
            toggleOption.setTextColor(0xFFEAF2FA);
            toggleOption.setChecked(c.toggle);
            editorProperties.addView(toggleOption);
            toggleOption.setOnCheckedChangeListener((button, checked) -> {
                if (c.toggle == checked) return;
                recordUndo();
                View controlView = views.get(c.id);
                if (latched.remove(c.id)) {
                    if (c.type == Control.TYPE_KEY) setKey(c.x11, false);
                    else sendMouseButton(c.type == Control.TYPE_MOUSE_LEFT ? 1 : 3, false);
                }
                mouseDragPoints.remove(c.id);
                if (controlView != null) controlView.setPressed(false);
                c.toggle = checked;
                saveLayout();
                if (controlView instanceof Button) ((Button) controlView).setText(labelFor(c));
            });

            CheckBox dragAim = new CheckBox(this);
            dragAim.setText("تحريك التصويب أثناء استمرار الضغط");
            dragAim.setTextColor(0xFFEAF2FA);
            dragAim.setChecked(c.dragAim);
            editorProperties.addView(dragAim);
            dragAim.setOnCheckedChangeListener((button, checked) -> {
                if (c.dragAim == checked) return;
                recordUndo();
                c.dragAim = checked;
                saveLayout();
            });
        }

        if (c.type == Control.TYPE_JOYSTICK) {
            addEditorSlider("حجم عصا التحكم", c.sizeDp - 10, 990, progress -> {
                c.sizeDp = progress + 10;
                applyControlDimensions(c);
            });
        } else {
            addEditorDimensionControl("العرض X", c.widthDp, value -> {
                c.widthDp = value;
                applyControlDimensions(c);
            });
            addEditorDimensionControl("الارتفاع Y", c.heightDp, value -> {
                c.heightDp = value;
                applyControlDimensions(c);
            });
        }
        addEditorSlider("الشفافية", Math.round(c.opacity * 100), 100, progress -> {
            c.opacity = Math.max(0.10f, progress / 100f);
            View v = views.get(c.id);
            if (v != null) v.setAlpha(c.opacity);
        });
        addEditorSlider("المحور X", Math.round(c.xFrac * 100), 100, progress -> {
            c.xFrac = progress / 100f;
            layoutControls();
            selectionOverlay.invalidate();
        });
        addEditorSlider("المحور Y", Math.round(c.yFrac * 100), 100, progress -> {
            c.yFrac = progress / 100f;
            layoutControls();
            selectionOverlay.invalidate();
        });
    }

    private void reopenEditorPanel() {
        if (editorRoot != null) {
            overlay.removeView(editorRoot);
            editorRoot = null;
        }
        openHudEditor();
    }

    private void closeHudEditor() {
        if (editorRoot != null) {
            overlay.removeView(editorRoot);
            editorRoot = null;
        }
        editorProperties = null;
        editorSelectedTitle = null;
        handler.removeCallbacks(editorLongPress);
        pendingEditorControl = null;
        selectedControlId = null;
        editMode = false;
        if (inventoryFrame != null) { inventoryFrame.setVisibility(View.VISIBLE); inventoryFrame.setAlpha(inventoryOpacity); }
        saveLayout();
        rebuildControls();
        ensureInventoryFrame();
    }

    private void addCompactEditorButton(LinearLayout parent, String text, Runnable action) {
        Button button = new Button(this);
        button.setText(text);
        button.setAllCaps(false);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        lp.setMargins(dp(3), 0, dp(3), 0);
        parent.addView(button, lp);
        button.setOnClickListener(v -> action.run());
    }

    private void showAddControlDialog() {
        final String[] choices = {"زر لوحة مفاتيح", "زر الماوس الأيسر - تكسير", "زر الماوس الأيمن - بناء"};
        new AlertDialog.Builder(this).setTitle("إضافة عنصر").setItems(choices, (d, which) -> {
            recordUndo();
            String id = "k" + System.currentTimeMillis();
            Control added;
            if (which == 1) added = new Control(id, "تكسير", Control.TYPE_MOUSE_LEFT, 0, false, 0.78f, 0.68f, 58);
            else if (which == 2) added = new Control(id, "بناء", Control.TYPE_MOUSE_RIGHT, 0, false, 0.86f, 0.68f, 58);
            else added = new Control(id, "زر جديد", Control.TYPE_KEY, 9, false, 0.72f, 0.52f, 56);
            controls.add(added); selectedControlId = added.id; saveLayout(); rebuildControls(); reopenEditorPanel();
        }).setNegativeButton("إلغاء", null).show();
    }

    private void showInventoryFrameProperties() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(8), dp(18), dp(8));

        TextView widthLabel = editorText("العرض: " + Math.round(inventoryWidth * 100) + "%", 12, 0xFFEAF2FA, false);
        box.addView(widthLabel);
        SeekBar width = new SeekBar(this);
        width.setMax(70);
        width.setProgress(Math.max(0, Math.min(70, Math.round(inventoryWidth * 100) - 10)));
        box.addView(width);

        TextView heightLabel = editorText("الارتفاع: " + Math.round(inventoryHeight * 100) + "%", 12, 0xFFEAF2FA, false);
        box.addView(heightLabel);
        SeekBar height = new SeekBar(this);
        height.setMax(20);
        height.setProgress(Math.max(0, Math.min(20, Math.round(inventoryHeight * 100) - 3)));
        box.addView(height);

        TextView alphaLabel = editorText("الشفافية: " + Math.round(inventoryOpacity * 100) + "%", 12, 0xFFEAF2FA, false);
        box.addView(alphaLabel);
        SeekBar alpha = new SeekBar(this);
        alpha.setMax(100);
        alpha.setProgress(Math.round(inventoryOpacity * 100));
        box.addView(alpha);

        width.setOnSeekBarChangeListener(simpleSeek(value -> {
            inventoryWidth = (value + 10) / 100f;
            widthLabel.setText("العرض: " + (value + 10) + "%");
            updateInventoryFrameLayout();
        }));
        height.setOnSeekBarChangeListener(simpleSeek(value -> {
            inventoryHeight = (value + 3) / 100f;
            heightLabel.setText("الارتفاع: " + (value + 3) + "%");
            updateInventoryFrameLayout();
        }));
        alpha.setOnSeekBarChangeListener(simpleSeek(value -> {
            inventoryOpacity = Math.max(0.05f, value / 100f);
            alphaLabel.setText("الشفافية: " + value + "%");
            if (inventoryFrame != null) inventoryFrame.setAlpha(editMode ? 1f : inventoryOpacity);
        }));

        new AlertDialog.Builder(this).setTitle("شريط الإنفنتوري (9 خانات)")
                .setView(box).setPositiveButton("حفظ", (dialog, which) -> {
                    prefs.edit()
                            .putFloat("hud_inventory_width", inventoryWidth)
                            .putFloat("hud_inventory_height", inventoryHeight)
                            .putFloat("hud_inventory_opacity", inventoryOpacity)
                            .apply();
                    updateInventoryFrameLayout();
                }).setNegativeButton("إلغاء", null).show();
    }

    private void updateInventoryFrameLayout() {
        if (inventoryFrame == null || overlay == null || overlay.getWidth() <= 0) return;
        int width = Math.max(dp(100), Math.round(overlay.getWidth() * inventoryWidth));
        int height = Math.max(dp(24), Math.round(overlay.getHeight() * inventoryHeight));
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) inventoryFrame.getLayoutParams();
        lp.width = width;
        lp.height = height;
        inventoryFrame.setLayoutParams(lp);
        inventoryFrame.setX(Math.max(0, Math.min(inventoryFrame.getX(), overlay.getWidth() - width)));
        inventoryFrame.setY(Math.max(0, Math.min(inventoryFrame.getY(), overlay.getHeight() - height)));
        inventoryFrame.invalidate();
    }

    private interface SeekChanged { void changed(int value); }
    private SeekBar.OnSeekBarChangeListener simpleSeek(SeekChanged changed) {
        return new SeekBar.OnSeekBarChangeListener() { public void onProgressChanged(SeekBar b,int v,boolean f){ if(f) changed.changed(v); } public void onStartTrackingTouch(SeekBar b){} public void onStopTrackingTouch(SeekBar b){} };
    }

    private void selectInventorySlot(int slot) {
        inventorySelectedSlot = (slot + 9) % 9;
        // X11 keycodes 10..18 are the physical number keys 1..9 in KeyTable.
        int keycode = 10 + inventorySelectedSlot;
        setKey(keycode, true);
        setKey(keycode, false);
        if (inventoryFrame != null) inventoryFrame.invalidate();
    }

    private void ensureInventoryFrame() {
        if (inventoryFrame == null) {
            inventoryFrame = new View(this) {
                private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

                @Override protected void onDraw(Canvas canvas) {
                    super.onDraw(canvas);
                    float w = getWidth(), h = getHeight();
                    float cell = w / 9f;
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(0x33080C12);
                    canvas.drawRoundRect(0, 0, w, h, dp(5), dp(5), p);

                    float inset = Math.max(dp(2), Math.min(dp(5), h * 0.10f));
                    if (isHudTouchFeedbackEnabled()) {
                        p.setStyle(Paint.Style.FILL);
                        p.setColor(0x225AA9E6);
                        canvas.drawRoundRect(inventorySelectedSlot * cell + inset, inset,
                                (inventorySelectedSlot + 1) * cell - inset, h - inset,
                                dp(4), dp(4), p);
                    }

                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(dp(2));
                    p.setColor(0xCCFFFFFF);
                    canvas.drawRoundRect(dp(1), dp(1), w - dp(1), h - dp(1), dp(5), dp(5), p);
                    p.setStrokeWidth(dp(1));
                    for (int i = 1; i < 9; i++) {
                        canvas.drawLine(cell * i, dp(3), cell * i, h - dp(3), p);
                    }
                    if (isHudTouchFeedbackEnabled()) {
                        p.setStrokeWidth(dp(2));
                        p.setColor(0xFF5AA9E6);
                        canvas.drawRoundRect(inventorySelectedSlot * cell + inset, inset,
                                (inventorySelectedSlot + 1) * cell - inset, h - inset,
                                dp(4), dp(4), p);
                    }
                }
            };
            overlay.addView(inventoryFrame);
            inventoryX = prefs.getFloat("hud_inventory_x", 0.28f);
            inventoryY = prefs.getFloat("hud_inventory_y", 0.90f);
            inventoryWidth = prefs.getFloat("hud_inventory_width", 0.43f);
            inventoryHeight = prefs.getFloat("hud_inventory_height", 0.075f);
            inventoryOpacity = prefs.getFloat("hud_inventory_opacity", 0.28f);
            inventorySelectedSlot = Math.max(0, Math.min(8, prefs.getInt("hud_inventory_slot", 0)));
            inventoryFrame.post(() -> {
                int width = Math.max(dp(100), Math.round(overlay.getWidth() * inventoryWidth));
                int height = Math.max(dp(24), Math.round(overlay.getHeight() * inventoryHeight));
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(width, height);
                inventoryFrame.setLayoutParams(lp);
                inventoryFrame.setX(inventoryX * Math.max(1, overlay.getWidth() - width));
                inventoryFrame.setY(Math.min(overlay.getHeight() - height,
                        inventoryY * Math.max(1, overlay.getHeight() - height)));
            });
        }

        inventoryFrame.setVisibility(
                editMode || (surfaceReady && isMouseGrabbed())
                        ? View.VISIBLE : View.GONE);
        inventoryFrame.setAlpha(editMode ? 1f : inventoryOpacity);
        inventoryFrame.setOnTouchListener((view, event) -> {
            int action = event.getActionMasked();
            if (editMode) {
                if (action == MotionEvent.ACTION_DOWN) {
                    inventoryDragging = true;
                    inventoryDownX = event.getRawX();
                    inventoryDownY = event.getRawY();
                    inventoryStartX = view.getX();
                    inventoryStartY = view.getY();
                    recordUndo();
                    return true;
                }
                if (action == MotionEvent.ACTION_MOVE && inventoryDragging) {
                    float nx = inventoryStartX + event.getRawX() - inventoryDownX;
                    float ny = inventoryStartY + event.getRawY() - inventoryDownY;
                    view.setX(Math.max(0, Math.min(nx, overlay.getWidth() - view.getWidth())));
                    view.setY(Math.max(0, Math.min(ny, overlay.getHeight() - view.getHeight())));
                    return true;
                }
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    inventoryDragging = false;
                    inventoryX = view.getX() / Math.max(1f, overlay.getWidth() - view.getWidth());
                    inventoryY = view.getY() / Math.max(1f, overlay.getHeight() - view.getHeight());
                    prefs.edit().putFloat("hud_inventory_x", inventoryX)
                            .putFloat("hud_inventory_y", inventoryY).apply();
                    return true;
                }
                return true;
            }

            if (action == MotionEvent.ACTION_DOWN) {
                inventoryTouchX = event.getX();
                return true;
            }
            if (action == MotionEvent.ACTION_UP) {
                float delta = event.getX() - inventoryTouchX;
                float slotWidth = Math.max(1f, view.getWidth() / 9f);
                if (Math.abs(delta) > Math.max(dp(12), slotWidth * 0.35f)) {
                    int steps = Math.max(1, Math.round(Math.abs(delta) / slotWidth));
                    selectInventorySlot(inventorySelectedSlot + (delta < 0 ? steps : -steps));
                } else {
                    int slot = Math.max(0, Math.min(8, (int) (event.getX() / slotWidth)));
                    selectInventorySlot(slot);
                }
                prefs.edit().putInt("hud_inventory_slot", inventorySelectedSlot).apply();
                return true;
            }
            return true;
        });
    }

    private void showHudPresets() {
        new AlertDialog.Builder(this).setTitle("قوالب توزيع الأزرار")
                .setItems(new String[] {"Java / Pojav", "Bedrock Classic"}, (d, which) ->
                        confirmHudPreset(which == 0 ? "java_pojav" : "bedrock_classic",
                                which == 0 ? "Java / Pojav" : "Bedrock Classic"))
                .setNegativeButton("إلغاء", null).show();
    }

    private void confirmHudPreset(String presetId, String title) {
        new AlertDialog.Builder(this)
                .setTitle("تطبيق قالب " + title)
                .setMessage("سيتم استبدال توزيع الأزرار الحالي بهذا القالب. إعداداتك الحالية لن تتغير إلا إذا أكدت التطبيق.")
                .setNegativeButton("إلغاء", null)
                .setPositiveButton("تطبيق القالب", (d, which) -> {
                    try {
                        applyHudPreset(presetId);
                        Toast.makeText(this, "تم تطبيق قالب " + title, Toast.LENGTH_LONG).show();
                    } catch (Exception e) {
                        Toast.makeText(this, "تعذر تطبيق القالب: " + e.getMessage(),
                                Toast.LENGTH_LONG).show();
                    }
                })
                .show();
    }

    private int hudGlfwCode(String keyName) {
        if ("GLFW_KEY_ESCAPE".equals(keyName)) return 256;
        if ("GLFW_KEY_SPACE".equals(keyName)) return 32;
        if ("GLFW_KEY_LEFT_SHIFT".equals(keyName)) return 340;
        if (keyName != null && keyName.matches("GLFW_KEY_F([1-9]|1[0-2])")) {
            int number = Integer.parseInt(keyName.substring("GLFW_KEY_F".length()));
            return 290 + number - 1;
        }
        if (keyName != null && keyName.startsWith("GLFW_KEY_")) {
            String suffix = keyName.substring("GLFW_KEY_".length());
            if (suffix.length() == 1) return (int) suffix.charAt(0);
        }
        return -1;
    }

    private void applyHudPreset(String presetId) throws Exception {
        recordUndo();
        StringBuilder json = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(getAssets().open("hud_layout.json"), "UTF-8"))) {
            String line;
            while ((line = reader.readLine()) != null) json.append(line);
        }
        JSONObject root = new JSONObject(json.toString());
        JSONObject preset = root.getJSONObject("presets").getJSONObject(presetId);
        JSONArray buttons = preset.getJSONArray("buttons");
        List<Control> replacement = new ArrayList<>();
        for (int i = 0; i < buttons.length(); i++) {
            JSONObject item = buttons.getJSONObject(i);
            String id = item.getString("id");
            String keyName = item.getString("keycode");
            int glfw = hudGlfwCode(keyName);
            int keyIndex = KeyTable.indexOfGlfw(glfw);
            if (keyIndex < 0) continue; // Mouse buttons are intentionally not imported as keyboard keys.
            int size = Math.max(10, Math.min(1000, item.optInt("size", 56)));
            float x = (float) item.optDouble("x", 0.5);
            float y = (float) item.optDouble("y", 0.5);
            float freeW = Math.max(1f, screenWdp - size);
            float freeH = Math.max(1f, screenHdp - size);
            float xFrac = (x * screenWdp - size / 2f) / freeW;
            float yFrac = (y * screenHdp - size / 2f) / freeH;
            xFrac = Math.max(0f, Math.min(1f, xFrac));
            yFrac = Math.max(0f, Math.min(1f, yFrac));
            replacement.add(new Control(id, item.optString("label", id),
                    Control.TYPE_KEY, KeyTable.X11[keyIndex], false, xFrac, yFrac, size));
        }
        if (replacement.isEmpty()) throw new IllegalStateException("القالب لا يحتوي مفاتيح مدعومة");
        // HUD presets replace keyboard buttons, but must never remove the movement joystick.
        for (Control current : controls) {
            if (current.type == Control.TYPE_JOYSTICK) {
                replacement.add(current.copy());
            }
        }
        controls.clear();
        controls.addAll(replacement);
        ensureSettingsControl();
        latched.clear();
        selectedControlId = null;
        editMode = editorRoot != null;
        saveLayout();
        rebuildControls();
        if (editorRoot != null) reopenEditorPanel();
    }

    private void addEditorAction(LinearLayout parent, View item) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        parent.addView(item, lp);
    }

    private void startFileIo(int requestCode) {
        Intent intent;
        if (requestCode == REQ_EXPORT) {
            intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("application/json");
            intent.putExtra(Intent.EXTRA_TITLE, "MY_CONTROLS.json");
        } else {
            intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
        }
        startActivityForResult(intent, requestCode);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        try {
            if (requestCode == REQ_EXPORT) {
                try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                    if (out == null) throw new IllegalStateException("تعذر فتح الملف للكتابة");
                    out.write(ControlsIo.toJson(controls, actionsEnabled).getBytes("UTF-8"));
                }
                Toast.makeText(this, "تم حفظ الإعدادات", Toast.LENGTH_LONG).show();
            } else if (requestCode == REQ_IMPORT) {
                StringBuilder text = new StringBuilder();
                try (BufferedReader in = new BufferedReader(
                        new InputStreamReader(getContentResolver().openInputStream(uri), "UTF-8"))) {
                    String line;
                    while ((line = in.readLine()) != null) text.append(line).append('\n');
                }
                ControlsIo.Result r = ControlsIo.fromJson(text.toString(), screenWdp, screenHdp);
                recordUndo();
                controls.clear();
                controls.addAll(r.controls);
                ensureSettingsControl();
                actionsEnabled = r.actionsEnabled;
                saveLayout();
                rebuildControls();
                if (editorRoot != null) reopenEditorPanel();
                Toast.makeText(this, "تم استيراد " + r.controls.size() + " عنصر، وتخطي "
                        + r.skipped + " غير مدعوم", Toast.LENGTH_LONG).show();
            }
        } catch (Exception e) {
            Toast.makeText(this, "فشل: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    /** Unified property editor: identity, key binding, size and opacity. */
    private void openEditor(final Control c, final boolean isNew) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(8), dp(18), dp(2));

        final EditText name = new EditText(this);
        name.setSingleLine(true);
        name.setHint("اسم العنصر");
        name.setText(c.name);
        if (c.type == Control.TYPE_KEY) box.addView(name);

        final Spinner key = new Spinner(this);
        key.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, KeyTable.NAMES));
        int idx = KeyTable.indexOfX11(c.x11);
        if (idx >= 0) key.setSelection(idx);
        if (c.type == Control.TYPE_KEY) box.addView(key);

        final CheckBox toggle = new CheckBox(this);
        toggle.setText("تبديل الضغط: يظل المفتاح نشطًا حتى تضغط مرة أخرى");
        toggle.setChecked(c.toggle);
        if (c.type == Control.TYPE_KEY) box.addView(toggle);

        final CheckBox mouseToggle = new CheckBox(this);
        mouseToggle.setText("تبديل الضغط: يظل زر الماوس مضغوطًا حتى تضغط مرة أخرى");
        mouseToggle.setChecked(c.toggle);
        final CheckBox dragAim = new CheckBox(this);
        dragAim.setText("تحريك التصويب أثناء استمرار الضغط");
        dragAim.setChecked(c.dragAim);
        if (c.type == Control.TYPE_MOUSE_LEFT || c.type == Control.TYPE_MOUSE_RIGHT) {
            box.addView(mouseToggle);
        }
        if (c.type == Control.TYPE_KEY || c.type == Control.TYPE_MOUSE_LEFT
                || c.type == Control.TYPE_MOUSE_RIGHT) {
            box.addView(dragAim);
        }

        final EditText[] dimensionInputs = new EditText[2];
        final SeekBar[] dimensionBars = new SeekBar[2];
        final SeekBar[] joystickSize = new SeekBar[1];

        if (c.type == Control.TYPE_JOYSTICK) {
            TextView sizeLabel = new TextView(this);
            sizeLabel.setText("حجم عصا التحكم: " + c.sizeDp + " dp");
            sizeLabel.setTextColor(0xFFEAF2FC);
            box.addView(sizeLabel);
            joystickSize[0] = new SeekBar(this);
            joystickSize[0].setMax(990);
            joystickSize[0].setProgress(Math.max(0, Math.min(990, c.sizeDp - 10)));
            final TextView label = sizeLabel;
            joystickSize[0].setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                    label.setText("حجم عصا التحكم: " + (value + 10) + " dp");
                }
                @Override public void onStartTrackingTouch(SeekBar bar) { }
                @Override public void onStopTrackingTouch(SeekBar bar) { }
            });
            box.addView(joystickSize[0]);
        } else {
            TextView widthLabel = new TextView(this);
            widthLabel.setText("العرض X: " + c.widthDp + " dp");
            widthLabel.setTextColor(0xFFEAF2FC);
            box.addView(widthLabel);
            dimensionInputs[0] = new EditText(this);
            dimensionInputs[0].setSingleLine(true);
            dimensionInputs[0].setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
            dimensionInputs[0].setText(String.valueOf(c.widthDp));
            box.addView(dimensionInputs[0]);
            dimensionBars[0] = new SeekBar(this);
            dimensionBars[0].setMax(990);
            dimensionBars[0].setProgress(c.widthDp - 10);
            final TextView wl = widthLabel;
            final EditText wi = dimensionInputs[0];
            dimensionBars[0].setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                    wl.setText("العرض X: " + (value + 10) + " dp");
                    wi.setText(String.valueOf(value + 10));
                }
                @Override public void onStartTrackingTouch(SeekBar bar) { }
                @Override public void onStopTrackingTouch(SeekBar bar) { }
            });
            box.addView(dimensionBars[0]);

            TextView heightLabel = new TextView(this);
            heightLabel.setText("الارتفاع Y: " + c.heightDp + " dp");
            heightLabel.setTextColor(0xFFEAF2FC);
            box.addView(heightLabel);
            dimensionInputs[1] = new EditText(this);
            dimensionInputs[1].setSingleLine(true);
            dimensionInputs[1].setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
            dimensionInputs[1].setText(String.valueOf(c.heightDp));
            box.addView(dimensionInputs[1]);
            dimensionBars[1] = new SeekBar(this);
            dimensionBars[1].setMax(990);
            dimensionBars[1].setProgress(c.heightDp - 10);
            final TextView hl = heightLabel;
            final EditText hi = dimensionInputs[1];
            dimensionBars[1].setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                    hl.setText("الارتفاع Y: " + (value + 10) + " dp");
                    hi.setText(String.valueOf(value + 10));
                }
                @Override public void onStartTrackingTouch(SeekBar bar) { }
                @Override public void onStopTrackingTouch(SeekBar bar) { }
            });
            box.addView(dimensionBars[1]);
        }

        TextView opacityLabel = new TextView(this);
        opacityLabel.setText("الشفافية: " + Math.round(c.opacity * 100) + "%");
        opacityLabel.setTextColor(0xFFEAF2FC);
        opacityLabel.setPadding(0, dp(8), 0, 0);
        box.addView(opacityLabel);
        SeekBar opacity = new SeekBar(this);
        opacity.setMax(100);
        opacity.setProgress(Math.round(c.opacity * 100));
        opacity.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                opacityLabel.setText("الشفافية: " + Math.max(10, value) + "%");
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });
        box.addView(opacity);

        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(isNew ? "إضافة عنصر" : "خصائص العنصر")
                .setView(box)
                .setPositiveButton("حفظ", (d, which) -> {
                    recordUndo();
                    if (c.type == Control.TYPE_JOYSTICK) {
                        c.sizeDp = joystickSize[0].getProgress() + 10;
                        c.widthDp = c.heightDp = c.sizeDp;
                    } else {
                        c.widthDp = readDimension(dimensionInputs[0], dimensionBars[0].getProgress() + 10);
                        c.heightDp = readDimension(dimensionInputs[1], dimensionBars[1].getProgress() + 10);
                        c.sizeDp = Math.max(c.widthDp, c.heightDp);
                    }
                    c.opacity = Math.max(0.10f, opacity.getProgress() / 100f);
                    if (c.type == Control.TYPE_KEY) {
                        if (latched.remove(c.id)) {
                            setKey(c.x11, false);
                        }
                        mouseDragPoints.remove(c.id);
                        View controlView = views.get(c.id);
                        if (controlView != null) controlView.setPressed(false);

                        String value = name.getText().toString().trim();
                        if (!value.isEmpty()) c.name = value;
                        c.x11 = KeyTable.X11[key.getSelectedItemPosition()];
                        c.toggle = toggle.isChecked();
                        c.dragAim = dragAim.isChecked();
                    } else if (c.type == Control.TYPE_MOUSE_LEFT || c.type == Control.TYPE_MOUSE_RIGHT) {
                        if (c.toggle != mouseToggle.isChecked()) {
                            View controlView = views.get(c.id);
                            if (latched.remove(c.id) || (controlView != null && controlView.isPressed())) {
                                sendMouseButton(c.type == Control.TYPE_MOUSE_LEFT ? 1 : 3, false);
                            }
                            mouseDragPoints.remove(c.id);
                            if (controlView != null) controlView.setPressed(false);
                        }
                        c.toggle = mouseToggle.isChecked();
                        c.dragAim = dragAim.isChecked();
                    }
                    if (isNew) controls.add(c);
                    saveLayout();
                    rebuildControls();
                })
                .setNegativeButton("إلغاء", null);
        if (!isNew) {
            builder.setNeutralButton("حذف العنصر", (d, which) -> {
                recordUndo();
                latched.remove(c.id);
                if (c.type == Control.TYPE_MOUSE_LEFT || c.type == Control.TYPE_MOUSE_RIGHT) {
                    sendMouseButton(c.type == Control.TYPE_MOUSE_LEFT ? 1 : 3, false);
                }
                mouseDragPoints.remove(c.id);
                controls.remove(c);
                if (c.id.equals(selectedControlId)) selectedControlId = null;
                saveLayout();
                rebuildControls();
            });
        }
        builder.show();
    }

    private int readDimension(EditText input, int fallback) {
        try {
            return Math.max(10, Math.min(1000,
                    Integer.parseInt(input.getText().toString().trim())));
        } catch (Exception e) {
            return Math.max(10, Math.min(1000, fallback));
        }
    }

    // ---------- Joystick: ring with a knob, pushes W/A/S/D ----------

    final class Joystick extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float knobX;
        private float knobY;
        private boolean kw, ka, ks, kd;
        private int activePointerId = MotionEvent.INVALID_POINTER_ID;

        Joystick(Context context) {
            super(context);
        }

        private void apply(boolean w, boolean a, boolean s, boolean d) {
            if (w != kw) { setKey(KEY_W, w); kw = w; }
            if (a != ka) { setKey(KEY_A, a); ka = a; }
            if (s != ks) { setKey(KEY_S, s); ks = s; }
            if (d != kd) { setKey(KEY_D, d); kd = d; }
        }

        private void updateStick(MotionEvent e, int pointerIndex) {
            float cx = getWidth() / 2f;
            float cy = getHeight() / 2f;
            float r = Math.min(cx, cy);
            float dx = e.getX(pointerIndex) - cx;
            float dy = e.getY(pointerIndex) - cy;
            float dead = r * 0.25f;
            apply(dy < -dead, dx < -dead, dy > dead, dx > dead);
            float len = (float) Math.sqrt(dx * dx + dy * dy);
            float max = r * 0.62f;
            if (len > max && len > 0) {
                dx = dx * max / len;
                dy = dy * max / len;
            }
            knobX = dx;
            knobY = dy;
            invalidate();
        }

        private void updateStickAt(float x, float y) {
            float cx = getWidth() / 2f;
            float cy = getHeight() / 2f;
            float r = Math.min(cx, cy);
            float dx = x - cx;
            float dy = y - cy;
            float dead = r * 0.25f;
            apply(dy < -dead, dx < -dead, dy > dead, dx > dead);
            float len = (float) Math.sqrt(dx * dx + dy * dy);
            float max = r * 0.62f;
            if (len > max && len > 0) {
                dx = dx * max / len;
                dy = dy * max / len;
            }
            knobX = dx;
            knobY = dy;
            invalidate();
        }

        void beginCentralTouch(int pointerId, float x, float y) {
            activePointerId = pointerId;
            updateStickAt(x, y);
        }

        void moveCentralTouch(float x, float y) {
            if (activePointerId != MotionEvent.INVALID_POINTER_ID) {
                updateStickAt(x, y);
            }
        }

        void endCentralTouch() {
            releaseStick();
        }

        private void releaseStick() {
            activePointerId = MotionEvent.INVALID_POINTER_ID;
            apply(false, false, false, false);
            knobX = 0;
            knobY = 0;
            invalidate();
        }

        boolean onStickTouch(MotionEvent e) {
            final int action = e.getActionMasked();
            final int index = e.getActionIndex();
            switch (action) {
                case MotionEvent.ACTION_DOWN:
                    activePointerId = e.getPointerId(index);
                    updateStick(e, index);
                    return true;
                case MotionEvent.ACTION_POINTER_DOWN:
                    // A second finger does not steal control from the joystick finger.
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    int activeIndex = e.findPointerIndex(activePointerId);
                    if (activeIndex >= 0) updateStick(e, activeIndex);
                    return true;
                }
                case MotionEvent.ACTION_POINTER_UP:
                    if (e.getPointerId(index) == activePointerId) {
                        // Do not transfer the joystick to another finger (for example,
                        // the camera finger on the right side of the screen).
                        releaseStick();
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    releaseStick();
                    return true;
                default:
                    return true;
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float cx = getWidth() / 2f;
            float cy = getHeight() / 2f;
            float r = Math.min(cx, cy) - dp(2);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x99101418);
            canvas.drawCircle(cx, cy, r, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(2));
            paint.setColor(0x33FFFFFF);
            canvas.drawCircle(cx, cy, r, paint);
            paint.setStyle(Paint.Style.FILL);
            boolean stickActive = knobX != 0 || knobY != 0;
            paint.setColor(isHudTouchFeedbackEnabled() && stickActive
                    ? 0xFF5AA9E6 : 0xFFF2F5F8);
            canvas.drawCircle(cx + knobX, cy + knobY, r * 0.38f, paint);
        }
    }
}
