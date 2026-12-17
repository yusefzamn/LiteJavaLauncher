package com.litejava.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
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
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import com.litejava.launcher.jvm.JvmBridge;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Full-screen game: SurfaceView, customizable controls (keys, toggle keys, joystick), and settings. */
public class GameActivity extends Activity implements SurfaceHolder.Callback {
    private static final int GAME_WIDTH = 854;
    private static final int GAME_HEIGHT = 480;
    private static final int LONG_PRESS_MS = 350;
    private static final String PREFS = "launcher_prefs";
    private static final String PREF_LAYOUT = "layout_v2";
    private static final int REQ_EXPORT = 301;
    private static final int REQ_IMPORT = 302;

    private static final int KEY_W = 25, KEY_A = 38, KEY_S = 39, KEY_D = 40;

    private final List<Control> controls = new ArrayList<>();
    private final Map<String, View> views = new HashMap<>();
    private final Set<String> latched = new HashSet<>();   // toggle keys currently held
    private final Handler handler = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private FrameLayout overlay;
    private EditorOverlay editorOverlay;
    private Control selectedControl;
    private boolean editMode;
    private boolean actionsEnabled = true;
    private boolean jvmStarted;
    private String versionId = "";
    private int javaVersion = 17;
    private int ramMb = 256;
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
    private final Runnable longPress = () -> {
        if (!JvmBridge.isGrabbed() || !actionsEnabled) return;
        longFired = true;
        JvmBridge.pushMouseButton(1, true);   // hold left button: break
    };

    private static void setKey(int x11, boolean down) {
        JvmBridge.pushKeyCode(x11, down);
    }

    private int dp(float v) {
        return Math.round(v * density);
    }

    // ---------- Central multitouch routing ----------

    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        boolean cameraHandled = false;

        if (overlay != null && !editMode) {
            int[] decorLocation = new int[2];
            int[] overlayLocation = new int[2];

            getWindow().getDecorView().getLocationOnScreen(decorLocation);
            overlay.getLocationOnScreen(overlayLocation);

            MotionEvent adjusted = MotionEvent.obtain(e);
            adjusted.offsetLocation(
                    decorLocation[0] - overlayLocation[0],
                    decorLocation[1] - overlayLocation[1]);

            try {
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

        Rect rect = new Rect();
        for (int i = 0; i < overlay.getChildCount(); i++) {
            View child = overlay.getChildAt(i);
            if (child.getVisibility() != View.VISIBLE) continue;
            child.getHitRect(rect);
            if (rect.contains((int) x, (int) y)) return true;
        }
        return false;
    }

    // ---------- Lifecycle ----------

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        density = getResources().getDisplayMetrics().density;
        screenWdp = getResources().getDisplayMetrics().widthPixels / density;
        screenHdp = getResources().getDisplayMetrics().heightPixels / density;
        versionId = getIntent().getStringExtra("version_id");
        javaVersion = getIntent().getIntExtra("java_version", 17);
        ramMb = getIntent().getIntExtra("ram_mb", 256);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        loadLayout();

        FrameLayout root = new FrameLayout(this);
        root.setMotionEventSplittingEnabled(true);
        SurfaceView surface = new SurfaceView(this);
        surface.getHolder().setFixedSize(GAME_WIDTH, GAME_HEIGHT);
        surface.getHolder().addCallback(this);
        // Camera input is handled centrally by Activity.dispatchTouchEvent().
        root.addView(surface, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        overlay = new FrameLayout(this);
        overlay.setMotionEventSplittingEnabled(true);
        // Keep empty play areas as touch targets so later fingers can reach controls.
        overlay.setOnTouchListener((v, e) -> true);
        overlay.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, orr, ob) -> layoutControls());
        root.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        editorOverlay = new EditorOverlay(this);
        editorOverlay.setClickable(false);
        editorOverlay.setFocusable(false);
        overlay.addView(editorOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        Button settings = new Button(this);
        settings.setText("⚙");
        settings.setAllCaps(false);
        settings.setTextColor(0xFFF2F5F8);
        settings.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        settings.setPadding(0, 0, 0, 0);
        settings.setBackground(surface(false, 10));
        settings.setOnClickListener(v -> openSettings());
        FrameLayout.LayoutParams setLp = new FrameLayout.LayoutParams(dp(44), dp(40),
                Gravity.TOP | Gravity.START);
        setLp.setMargins(dp(12), dp(10), 0, 0);
        overlay.addView(settings, setLp);

        setContentView(root);
        rebuildControls();
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        JvmBridge.setSurface(holder.getSurface());
        if (!jvmStarted) {
            jvmStarted = true;
            final android.content.Context app = getApplicationContext();
            final String v = versionId == null ? "" : versionId;
            final int j = javaVersion;
            final int r = ramMb;
            new Thread(() -> JvmBridge.startFromRuntime(app, j, v, r)).start();
        }
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        JvmBridge.clearSurface();
    }

    @Override
    public void onBackPressed() {
        JvmBridge.pushKey(true);
        JvmBridge.pushKey(false);
    }

    @Override
    protected void onPause() {
        super.onPause();
        releaseAll();
    }

    // ---------- Surface touch: tap = place, long press = break, drag = camera ----------

    private int gameX(View v, float x) {
        return Math.max(0, Math.min(GAME_WIDTH - 1,
                Math.round(x * GAME_WIDTH / Math.max(1, v.getWidth()))));
    }

    private int gameY(View v, float y) {
        return Math.max(0, Math.min(GAME_HEIGHT - 1,
                Math.round(y * GAME_HEIGHT / Math.max(1, v.getHeight()))));
    }

    private boolean isCameraSide(View v, float x, float y) {
        // Never capture touches intended for on-screen controls.
        if (isControlAt(x, y)) return false;

        // In-world camera control is reserved for the right half.
        return !JvmBridge.isGrabbed() || x >= v.getWidth() * 0.50f;
    }

    private void beginCameraPointer(View v, MotionEvent e, int pointerIndex) {
        cameraPointerId = e.getPointerId(pointerIndex);
        cameraGestureInGame = JvmBridge.isGrabbed();
        float x = e.getX(pointerIndex);
        float y = e.getY(pointerIndex);
        int gx = gameX(v, x);
        int gy = gameY(v, y);
        JvmBridge.pushTouch(1, gx, gy);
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
        JvmBridge.pushTouch(2, gameX(v, x), gameY(v, y));
        if (cameraGestureInGame && actionsEnabled) {
            if (longFired) {
                JvmBridge.pushMouseButton(1, false);
            } else if (allowTap && !moved) {
                JvmBridge.pushMouseButton(3, true);
                JvmBridge.pushMouseButton(3, false);
            }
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
                    JvmBridge.pushTouch(0, gameX(v, x), gameY(v, y));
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
                    JvmBridge.pushMouseButton(1, false);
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
            JvmBridge.pushMouseButton(1, false);
            longFired = false;
        }
        cameraPointerId = MotionEvent.INVALID_POINTER_ID;
        joystickPointerId = MotionEvent.INVALID_POINTER_ID;
        for (Control c : controls) {
            if (latched.remove(c.id) && c.type == Control.TYPE_KEY) setKey(c.x11, false);
            View controlView = views.get(c.id);
            if (c.type == Control.TYPE_JOYSTICK && controlView instanceof Joystick) {
                ((Joystick) controlView).releaseStick();
            }
        }
        latched.clear();
    }

    // ---------- Layout persistence ----------

    private void loadLayout() {
        controls.clear();
        String raw = prefs.getString(PREF_LAYOUT, null);
        if (raw != null) {
            try {
                ControlsIo.Result r = ControlsIo.fromJson(raw, screenWdp, screenHdp);
                controls.addAll(r.controls);
                actionsEnabled = r.actionsEnabled;
                return;
            } catch (Exception ignored) {
                controls.clear();
            }
        }
        applyDefaults();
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

    // ---------- Building the controls ----------

    private StateListDrawable surface(boolean oval, float radiusDp) {
        GradientDrawable normal = new GradientDrawable();
        GradientDrawable pressed = new GradientDrawable();
        for (GradientDrawable g : new GradientDrawable[] {normal, pressed}) {
            g.setShape(oval ? GradientDrawable.OVAL : GradientDrawable.RECTANGLE);
            if (!oval) g.setCornerRadius(dp(radiusDp));
            g.setStroke(dp(1), 0x33FFFFFF);
        }
        normal.setColor(0x99101418);
        pressed.setColor(0xCC2E3A46);
        pressed.setStroke(dp(2), 0xFF5AA9E6);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[] {android.R.attr.state_pressed}, pressed);
        states.addState(new int[] {}, normal);
        return states;
    }

    private void rebuildControls() {
        selectedControl = null;
        if (editorOverlay != null) editorOverlay.invalidate();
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
                b.setBackground(surface(c.sizeDp >= 60, 10));
                b.setText(labelFor(c));
                v = b;
            }
            v.setOnTouchListener((vv, e) -> onControlTouch(c, vv, e));
            overlay.addView(v, new FrameLayout.LayoutParams(dp(c.sizeDp), dp(c.sizeDp)));
            views.put(c.id, v);
        }
        layoutControls();
        if (editorOverlay != null) editorOverlay.bringToFront();
    }

    private String labelFor(Control c) {
        return latched.contains(c.id) ? c.name + " ●" : c.name;
    }

    private void layoutControls() {
        int w = overlay.getWidth();
        int h = overlay.getHeight();
        if (w <= 0 || h <= 0) return;
        for (Control c : controls) {
            View v = views.get(c.id);
            if (v == null) continue;
            int size = dp(c.sizeDp);
            if (c.type == Control.TYPE_JOYSTICK) {
                // Keep movement on the far-left side, opposite the right-side camera zone.
                c.xFrac = 0f;
                v.setX(0f);
            } else {
                v.setX(c.xFrac * Math.max(0, w - size));
            }
            v.setY(c.yFrac * Math.max(0, h - size));
        }
    }

    private float dragRawX;
    private float dragRawY;
    private float dragX;
    private float dragY;
    private boolean dragged;

    private boolean onControlTouch(Control c, View v, MotionEvent e) {
        if (editMode) return onEditTouch(c, v, e);
        if (c.type == Control.TYPE_JOYSTICK) return true;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (c.toggle) {
                    if (latched.remove(c.id)) {
                        setKey(c.x11, false);
                    } else {
                        latched.add(c.id);
                        setKey(c.x11, true);
                    }
                    ((Button) v).setText(labelFor(c));
                } else {
                    setKey(c.x11, true);
                }
                v.setPressed(true);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (!c.toggle) setKey(c.x11, false);
                v.setPressed(false);
                return true;
            default:
                return true;
        }
    }

    private boolean onEditTouch(Control c, View v, MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                selectedControl = c;
                if (editorOverlay != null) editorOverlay.invalidate();
                dragRawX = e.getRawX();
                dragRawY = e.getRawY();
                dragX = v.getX();
                dragY = v.getY();
                dragged = false;
                return true;
            case MotionEvent.ACTION_MOVE: {
                float nx = c.type == Control.TYPE_JOYSTICK ? 0f
                        : dragX + (e.getRawX() - dragRawX);
                float ny = dragY + (e.getRawY() - dragRawY);
                nx = Math.max(0, Math.min(nx, overlay.getWidth() - v.getWidth()));
                ny = Math.max(0, Math.min(ny, overlay.getHeight() - v.getHeight()));
                v.setX(nx);
                v.setY(ny);
                if (editorOverlay != null) editorOverlay.invalidate();
                if (Math.abs(e.getRawX() - dragRawX) > dp(6) || Math.abs(e.getRawY() - dragRawY) > dp(6)) {
                    dragged = true;
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
                if (dragged) {
                    int free = Math.max(1, overlay.getWidth() - v.getWidth());
                    int freeY = Math.max(1, overlay.getHeight() - v.getHeight());
                    c.xFrac = c.type == Control.TYPE_JOYSTICK ? 0f : v.getX() / free;
                    c.yFrac = v.getY() / freeY;
                    saveLayout();
                } else {
                    openEditor(c, false);
                }
                if (editorOverlay != null) editorOverlay.invalidate();
                return true;
            case MotionEvent.ACTION_CANCEL:
                if (editorOverlay != null) editorOverlay.invalidate();
                return true;
            default:
                return true;
        }
    }

    // ---------- Settings ----------

    private void openSettings() {
        boolean stickExists = false;
        for (Control c : controls) if (c.type == Control.TYPE_JOYSTICK) stickExists = true;
        final boolean hasStick = stickExists;
        String[] items = {
            "البناء والتكسير بالشاشة: " + (actionsEnabled ? "تشغيل ✓" : "إيقاف ✗"),
            editMode ? "إنهاء تعديل مكان الأزرار" : "تعديل مكان الأزرار وحجمها",
            "إضافة زر مفتاح",
            hasStick ? "عصا التحكم موجودة" : "إضافة عصا التحكم",
            "حفظ الإعدادات في ملف",
            "استيراد إعدادات من ملف",
            "إعادة الضبط الافتراضي",
            "إغلاق"
        };
        new AlertDialog.Builder(this).setTitle("الإعدادات")
                .setItems(items, (d, which) -> {
                    switch (which) {
                        case 0:
                            actionsEnabled = !actionsEnabled;
                            saveLayout();
                            break;
                        case 1:
                            editMode = !editMode;
                            if (!editMode) saveLayout();
                            break;
                        case 2:
                            openEditor(new Control("k" + System.currentTimeMillis(), "زر", Control.TYPE_KEY,
                                    9, false, 0.5f, 0.5f, 56), true);
                            break;
                        case 3:
                            if (!hasStick) {
                                controls.add(new Control("stick" + System.currentTimeMillis(), "عصا التحكم",
                                        Control.TYPE_JOYSTICK, 0, false, 0.5f, 0.5f, 132));
                                saveLayout();
                                rebuildControls();
                            }
                            break;
                        case 4:
                            startFileIo(REQ_EXPORT);
                            break;
                        case 5:
                            startFileIo(REQ_IMPORT);
                            break;
                        case 6:
                            applyDefaults();
                            saveLayout();
                            rebuildControls();
                            break;
                        default:
                            break;
                    }
                    if (which != 4 && which != 5) rebuildControls();
                }).show();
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
                controls.clear();
                controls.addAll(r.controls);
                actionsEnabled = r.actionsEnabled;
                saveLayout();
                rebuildControls();
                Toast.makeText(this, "تم استيراد " + r.controls.size() + " عنصر، وتخطي "
                        + r.skipped + " غير مدعوم", Toast.LENGTH_LONG).show();
            }
        } catch (Exception e) {
            Toast.makeText(this, "فشل: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    /** Edit one key or joystick: name, key, toggle, size, delete. */
    private void openEditor(final Control c, final boolean isNew) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), 0);

        final EditText name = new EditText(this);
        name.setHint("اسم الزر");
        name.setText(c.name);
        if (c.type == Control.TYPE_KEY) box.addView(name);

        final Spinner key = new Spinner(this);
        key.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, KeyTable.NAMES));
        int idx = KeyTable.indexOfX11(c.x11);
        if (idx >= 0) key.setSelection(idx);
        if (c.type == Control.TYPE_KEY) box.addView(key);

        final CheckBox toggle = new CheckBox(this);
        toggle.setText("شافعي: يبقى مضغوطاً حتى تضغطه مرة أخرى");
        toggle.setChecked(c.toggle);
        if (c.type == Control.TYPE_KEY) box.addView(toggle);

        final TextView sizeLabel = new TextView(this);
        sizeLabel.setText("الحجم: " + c.sizeDp + " dp");
        box.addView(sizeLabel);
        final SeekBar size = new SeekBar(this);
        size.setMax(80);                          // 40..120 dp
        size.setProgress(Math.max(0, Math.min(80, c.sizeDp - 40)));
        size.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                sizeLabel.setText("الحجم: " + (40 + p) + " dp");
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        box.addView(size);

        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle(isNew ? "زر جديد" : "تعديل " + c.name)
                .setView(box)
                .setPositiveButton("حفظ", (d, w) -> {
                    if (c.type == Control.TYPE_KEY) {
                        String text = name.getText().toString().trim();
                        if (!text.isEmpty()) c.name = text;
                        c.x11 = KeyTable.X11[key.getSelectedItemPosition()];
                        c.toggle = toggle.isChecked();
                    }
                    c.sizeDp = 40 + size.getProgress();
                    if (isNew) controls.add(c);
                    saveLayout();
                    rebuildControls();
                })
                .setNegativeButton("إلغاء", null);
        if (!isNew) {
            b.setNeutralButton("حذف", (d, w) -> {
                controls.remove(c);
                latched.remove(c.id);
                saveLayout();
                rebuildControls();
            });
        }
        b.show();
    }

    // ---------- HUD editor selection overlay ----------

    final class EditorOverlay extends View {
        private final Paint framePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint handlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        EditorOverlay(Context context) {
            super(context);
            setWillNotDraw(false);

            framePaint.setStyle(Paint.Style.STROKE);
            framePaint.setStrokeWidth(dp(2));
            framePaint.setColor(0xFF42A5F5);

            handlePaint.setStyle(Paint.Style.FILL);
            handlePaint.setColor(0xFFFFFFFF);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);

            if (!editMode || selectedControl == null) return;

            View target = views.get(selectedControl.id);
            if (target == null || target.getVisibility() != View.VISIBLE) return;

            float left = target.getX();
            float top = target.getY();
            float right = left + target.getWidth();
            float bottom = top + target.getHeight();
            float half = dp(6);

            canvas.drawRect(left, top, right, bottom, framePaint);

            canvas.drawRect(left - half, top - half,
                    left + half, top + half, framePaint);
            canvas.drawRect(right - half, top - half,
                    right + half, top + half, framePaint);
            canvas.drawRect(left - half, bottom - half,
                    left + half, bottom + half, framePaint);
            canvas.drawRect(right - half, bottom - half,
                    right + half, bottom + half, framePaint);

            canvas.drawRect(left - half / 2, top - half / 2,
                    left + half / 2, top + half / 2, handlePaint);
            canvas.drawRect(right - half / 2, top - half / 2,
                    right + half / 2, top + half / 2, handlePaint);
            canvas.drawRect(left - half / 2, bottom - half / 2,
                    left + half / 2, bottom + half / 2, handlePaint);
            canvas.drawRect(right - half / 2, bottom - half / 2,
                    right + half / 2, bottom + half / 2, handlePaint);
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
            paint.setColor(knobX != 0 || knobY != 0 ? 0xFF5AA9E6 : 0xFFF2F5F8);
            canvas.drawCircle(cx + knobX, cy + knobY, r * 0.38f, paint);
        }
    }
}
