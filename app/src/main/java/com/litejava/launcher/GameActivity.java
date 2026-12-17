package com.litejava.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import com.litejava.launcher.jvm.JvmBridge;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/** Full-screen game: SurfaceView + customizable on-screen controls + touch placing/breaking. */
public class GameActivity extends Activity implements SurfaceHolder.Callback {
    private static final int GAME_WIDTH = 854;
    private static final int GAME_HEIGHT = 480;
    private static final int LONG_PRESS_MS = 350;
    private static final String PREFS = "launcher_prefs";
    private static final String PREF_CONTROLS = "controls_v1";
    private static final String PREF_ACTIONS = "actions_enabled";
    /** Special control: toggles place/break on screen taps. */
    private static final int TYPE_KEY = 0;
    private static final int TYPE_ACTIONS = 1;

    /** Keys the user can pick: label and X11 keycode (evdev + 8). */
    private static final String[] KEY_NAMES = {
        "Esc", "E (حقيبة)", "Q", "F", "R", "T", "G", "C", "Ctrl", "Shift", "Space", "Tab",
        "F1", "F2", "F3", "F4", "F5", "F6", "W", "A", "S", "D",
        "1", "2", "3", "4", "5", "6", "7", "8", "9"
    };
    private static final int[] KEY_CODES = {
        9, 26, 24, 41, 27, 28, 42, 54, 37, 50, 65, 23,
        67, 68, 69, 70, 71, 72, 25, 38, 39, 40,
        10, 11, 12, 13, 14, 15, 16, 17, 18
    };

    /** One customizable button. Position is stored as fractions of the free area (0..1). */
    static final class Control {
        String id;
        String label;
        int type;
        int keycode;
        float xFrac;
        float yFrac;
        int sizeDp;

        Control(String id, String label, int type, int keycode, float xFrac, float yFrac, int sizeDp) {
            this.id = id;
            this.label = label;
            this.type = type;
            this.keycode = keycode;
            this.xFrac = xFrac;
            this.yFrac = yFrac;
            this.sizeDp = sizeDp;
        }

        JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            o.put("id", id).put("label", label).put("type", type).put("keycode", keycode)
                    .put("x", xFrac).put("y", yFrac).put("size", sizeDp);
            return o;
        }

        static Control fromJson(JSONObject o) {
            return new Control(o.optString("id"), o.optString("label"), o.optInt("type", TYPE_KEY),
                    o.optInt("keycode", 9), (float) o.optDouble("x", 0.5), (float) o.optDouble("y", 0.5),
                    o.optInt("size", 56));
        }
    }

    private final List<Control> controls = new ArrayList<>();
    private final Map<String, Button> buttons = new HashMap<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private FrameLayout overlay;
    private boolean editMode;
    private boolean actionsEnabled = true;
    private boolean jvmStarted;
    private String versionId = "";
    private int javaVersion = 17;
    private int ramMb = 256;
    private float density;

    // Surface touch state (game pixels for pushTouch, screen pixels for slop).
    private boolean longFired;
    private boolean moved;
    private float downX;
    private float downY;
    private final Runnable longPress = () -> {
        if (!JvmBridge.isGrabbed() || !actionsEnabled) return;
        longFired = true;
        JvmBridge.pushMouseButton(1, true);   // hold left button: break
    };

    static void setKey(int keycode, boolean down) {
        JvmBridge.pushKeyCode(keycode, down);
    }

    private int dp(float v) {
        return Math.round(v * density);
    }

    // ---------- Lifecycle ----------

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        density = getResources().getDisplayMetrics().density;
        versionId = getIntent().getStringExtra("version_id");
        javaVersion = getIntent().getIntExtra("java_version", 17);
        ramMb = getIntent().getIntExtra("ram_mb", 256);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        actionsEnabled = prefs.getBoolean(PREF_ACTIONS, true);
        loadControls();

        FrameLayout root = new FrameLayout(this);
        SurfaceView surface = new SurfaceView(this);
        surface.getHolder().setFixedSize(GAME_WIDTH, GAME_HEIGHT);
        surface.getHolder().addCallback(this);
        surface.setOnTouchListener((v, e) -> onSurfaceTouch(v, e));
        root.addView(surface, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        overlay = new FrameLayout(this);
        // Empty areas pass touches to the game; buttons consume their own touches.
        overlay.setOnTouchListener((v, e) -> editMode);
        overlay.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, orr, ob) -> layoutControls());
        root.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Movement stick, bottom-left (fixed).
        Joystick stick = new Joystick(this);
        FrameLayout.LayoutParams stickLp = new FrameLayout.LayoutParams(dp(132), dp(132),
                Gravity.BOTTOM | Gravity.START);
        stickLp.setMargins(dp(20), 0, 0, dp(16));
        root.addView(stick, stickLp);

        // Settings button, top-left (fixed).
        Button settings = makeSmallButton("⚙");
        settings.setOnClickListener(v -> openSettings());
        FrameLayout.LayoutParams setLp = new FrameLayout.LayoutParams(dp(44), dp(40),
                Gravity.TOP | Gravity.START);
        setLp.setMargins(dp(12), dp(10), 0, 0);
        overlay.addView(settings, setLp);

        setContentView(root);
        rebuildButtons();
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

    /** Back button behaves like Esc in the game. */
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

    private boolean onSurfaceTouch(View v, MotionEvent e) {
        int w = Math.max(1, v.getWidth());
        int h = Math.max(1, v.getHeight());
        int x = Math.round(e.getX() * GAME_WIDTH / w);
        int y = Math.round(e.getY() * GAME_HEIGHT / h);
        boolean inGame = JvmBridge.isGrabbed();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                JvmBridge.pushTouch(1, x, y);
                longFired = false;
                moved = false;
                downX = e.getX();
                downY = e.getY();
                if (inGame && actionsEnabled) handler.postDelayed(longPress, LONG_PRESS_MS);
                return true;
            case MotionEvent.ACTION_MOVE:
                JvmBridge.pushTouch(0, x, y);
                if (Math.abs(e.getX() - downX) > dp(10) || Math.abs(e.getY() - downY) > dp(10)) {
                    moved = true;
                    handler.removeCallbacks(longPress);
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                handler.removeCallbacks(longPress);
                JvmBridge.pushTouch(2, x, y);
                if (inGame && actionsEnabled) {
                    if (longFired) {
                        JvmBridge.pushMouseButton(1, false);
                    } else if (!moved && e.getActionMasked() == MotionEvent.ACTION_UP) {
                        JvmBridge.pushMouseButton(3, true);   // tap: place block
                        JvmBridge.pushMouseButton(3, false);
                    }
                }
                longFired = false;
                return true;
            default:
                return true;
        }
    }

    private void releaseAll() {
        handler.removeCallbacks(longPress);
        if (longFired) {
            JvmBridge.pushMouseButton(1, false);
            longFired = false;
        }
    }

    // ---------- Controls ----------

    private void loadControls() {
        controls.clear();
        String raw = prefs.getString(PREF_CONTROLS, null);
        try {
            if (raw != null) {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) controls.add(Control.fromJson(arr.getJSONObject(i)));
                return;
            }
        } catch (Exception ignored) {
            controls.clear();
        }
        controls.addAll(defaultControls());
    }

    private static List<Control> defaultControls() {
        List<Control> d = new ArrayList<>();
        d.add(new Control("esc", "Esc", TYPE_KEY, 9, 0.02f, 0.02f, 46));
        d.add(new Control("f3", "F3", TYPE_KEY, 69, 0.20f, 0.02f, 46));
        d.add(new Control("f5", "F5", TYPE_KEY, 71, 0.38f, 0.02f, 46));
        d.add(new Control("inv", "Inv", TYPE_KEY, 26, 0.56f, 0.02f, 46));
        d.add(new Control("sneak", "Sneak", TYPE_KEY, 50, 0.90f, 0.70f, 60));
        d.add(new Control("jump", "Jump", TYPE_KEY, 65, 0.92f, 0.90f, 66));
        d.add(new Control("actions", "بناء/كسر", TYPE_ACTIONS, 0, 0.74f, 0.90f, 60));
        return d;
    }

    private void saveControls() {
        JSONArray arr = new JSONArray();
        try {
            for (Control c : controls) arr.put(c.toJson());
        } catch (Exception ignored) { }
        prefs.edit().putString(PREF_CONTROLS, arr.toString()).apply();
    }

    private Button makeSmallButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(0xFFF2F5F8);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        b.setPadding(0, 0, 0, 0);
        b.setBackground(surface(false));
        return b;
    }

    /** Rounded or circular surface with pressed state. */
    private StateListDrawable surface(boolean oval) {
        GradientDrawable normal = new GradientDrawable();
        GradientDrawable pressed = new GradientDrawable();
        for (GradientDrawable g : new GradientDrawable[] {normal, pressed}) {
            g.setShape(oval ? GradientDrawable.OVAL : GradientDrawable.RECTANGLE);
            if (!oval) g.setCornerRadius(dp(10));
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

    private String labelFor(Control c) {
        if (c.type == TYPE_ACTIONS) return actionsEnabled ? "بناء/كسر ✓" : "بناء/كسر ✗";
        return c.label;
    }

    private void rebuildButtons() {
        for (Button b : buttons.values()) overlay.removeView(b);
        buttons.clear();
        for (Control c : controls) {
            Button b = new Button(this);
            b.setTag(c.id);
            b.setAllCaps(false);
            b.setTextColor(0xFFF2F5F8);
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, c.type == TYPE_ACTIONS ? 11 : 13);
            b.setPadding(0, 0, 0, 0);
            b.setBackground(surface(c.sizeDp >= 60));
            b.setText(labelFor(c));
            b.setOnTouchListener((v, e) -> onControlTouch(c, v, e));
            overlay.addView(b, new FrameLayout.LayoutParams(dp(c.sizeDp), dp(c.sizeDp)));
            buttons.put(c.id, b);
        }
        layoutControls();
    }

    private void layoutControls() {
        int w = overlay.getWidth();
        int h = overlay.getHeight();
        if (w <= 0 || h <= 0) return;
        for (Control c : controls) {
            Button b = buttons.get(c.id);
            if (b == null) continue;
            int size = dp(c.sizeDp);
            b.setX(c.xFrac * Math.max(0, w - size));
            b.setY(c.yFrac * Math.max(0, h - size));
        }
    }

    private float dragStartRawX, dragStartRawY, dragStartX, dragStartY;
    private boolean dragged;

    private boolean onControlTouch(Control c, View v, MotionEvent e) {
        if (editMode) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    dragStartRawX = e.getRawX();
                    dragStartRawY = e.getRawY();
                    dragStartX = v.getX();
                    dragStartY = v.getY();
                    dragged = false;
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float nx = dragStartX + (e.getRawX() - dragStartRawX);
                    float ny = dragStartY + (e.getRawY() - dragStartRawY);
                    int size = v.getWidth();
                    nx = Math.max(0, Math.min(nx, overlay.getWidth() - size));
                    ny = Math.max(0, Math.min(ny, overlay.getHeight() - size));
                    v.setX(nx);
                    v.setY(ny);
                    if (Math.abs(e.getRawX() - dragStartRawX) > dp(6)
                            || Math.abs(e.getRawY() - dragStartRawY) > dp(6)) dragged = true;
                    return true;
                }
                case MotionEvent.ACTION_UP:
                    if (dragged) {
                        int free = Math.max(1, overlay.getWidth() - v.getWidth());
                        int freeY = Math.max(1, overlay.getHeight() - v.getHeight());
                        c.xFrac = v.getX() / free;
                        c.yFrac = v.getY() / freeY;
                        saveControls();
                    } else {
                        openEditor(c);
                    }
                    return true;
                default:
                    return true;
            }
        }
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (c.type == TYPE_ACTIONS) {
                    actionsEnabled = !actionsEnabled;
                    prefs.edit().putBoolean(PREF_ACTIONS, actionsEnabled).apply();
                    for (Control other : controls) {
                        Button b = buttons.get(other.id);
                        if (b != null) b.setText(labelFor(other));
                    }
                } else {
                    setKey(c.keycode, true);
                }
                v.setPressed(true);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (c.type != TYPE_ACTIONS) setKey(c.keycode, false);
                v.setPressed(false);
                return true;
            default:
                return true;
        }
    }

    // ---------- Settings and editor dialogs ----------

    private void openSettings() {
        String[] items = {
            editMode ? "إنهاء تعديل الأزرار" : "تعديل مكان الأزرار",
            "إضافة زر جديد",
            "إعادة الأزرار للوضع الافتراضي",
            "إغلاق"
        };
        new AlertDialog.Builder(this).setTitle("إعدادات الأزرار")
                .setItems(items, (d, which) -> {
                    if (which == 0) {
                        editMode = !editMode;
                        if (!editMode) saveControls();
                    } else if (which == 1) {
                        Control c = new Control("c" + System.currentTimeMillis(), "زر", TYPE_KEY,
                                9, 0.5f, 0.5f, 56);
                        openEditor(c, true);
                    } else if (which == 2) {
                        controls.clear();
                        controls.addAll(defaultControls());
                        saveControls();
                        rebuildButtons();
                    }
                }).show();
    }

    /** Edit one button: name, key, size, delete. */
    private void openEditor(Control c) {
        openEditor(c, false);
    }

    private void openEditor(final Control c, final boolean isNew) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), 0);

        final EditText name = new EditText(this);
        name.setHint("اسم الزر");
        name.setText(c.label);
        box.addView(name);

        final Spinner key = new Spinner(this);
        key.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, KEY_NAMES));
        for (int i = 0; i < KEY_CODES.length; i++) {
            if (KEY_CODES[i] == c.keycode) key.setSelection(i);
        }
        box.addView(key);

        final TextView sizeLabel = new TextView(this);
        sizeLabel.setText("الحجم: " + c.sizeDp + " dp");
        box.addView(sizeLabel);
        final SeekBar size = new SeekBar(this);
        size.setMax(60);                          // 40..100 dp
        size.setProgress(Math.max(0, Math.min(60, c.sizeDp - 40)));
        size.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                sizeLabel.setText("الحجم: " + (40 + p) + " dp");
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        box.addView(size);

        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle(isNew ? "زر جديد" : "تعديل الزر")
                .setView(box)
                .setPositiveButton("حفظ", (d, w) -> {
                    String text = name.getText().toString().trim();
                    c.label = text.isEmpty() ? c.label : text;
                    c.keycode = KEY_CODES[key.getSelectedItemPosition()];
                    c.sizeDp = 40 + size.getProgress();
                    if (isNew) {
                        controls.add(c);
                    }
                    saveControls();
                    rebuildButtons();
                })
                .setNegativeButton("إلغاء", null);
        if (!isNew) {
            b.setNeutralButton("حذف", (d, w) -> {
                controls.remove(c);
                saveControls();
                rebuildButtons();
            });
        }
        b.show();
    }

    // ---------- Movement stick ----------

    /** Ring with a knob. Pushes W/A/S/D while pushed in that direction. */
    final class Joystick extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float knobX;
        private float knobY;
        private boolean kw, ka, ks, kd;

        Joystick(Context context) {
            super(context);
        }

        private void apply(boolean w, boolean a, boolean s, boolean d) {
            if (w != kw) { setKey(25, w); kw = w; }
            if (a != ka) { setKey(38, a); ka = a; }
            if (s != ks) { setKey(39, s); ks = s; }
            if (d != kd) { setKey(40, d); kd = d; }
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

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                case MotionEvent.ACTION_MOVE: {
                    float cx = getWidth() / 2f;
                    float cy = getHeight() / 2f;
                    float r = Math.min(cx, cy);
                    float dx = e.getX() - cx;
                    float dy = e.getY() - cy;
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
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    apply(false, false, false, false);
                    knobX = 0;
                    knobY = 0;
                    invalidate();
                    return true;
                default:
                    return true;
            }
        }
    }
}
