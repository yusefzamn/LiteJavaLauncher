package com.litejava.launcher;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import com.litejava.launcher.jvm.JvmBridge;

/** Full-screen game surface: the JVM draws into this SurfaceView through EGL. */
public class GameActivity extends Activity implements SurfaceHolder.Callback {
    /** Game resolution the JVM renders at; touch coordinates are mapped into it. */
    private static final int GAME_WIDTH = 854;
    private static final int GAME_HEIGHT = 480;

    /** X11 keycodes (evdev + 8) that the LWJGL bridge translates. */
    static final int KEY_ESC = 9;
    static final int KEY_Q = 24;
    static final int KEY_W = 25;
    static final int KEY_E = 26;
    static final int KEY_A = 38;
    static final int KEY_S = 39;
    static final int KEY_D = 40;
    static final int KEY_SHIFT = 50;
    static final int KEY_SPACE = 65;
    static final int KEY_F3 = 69;
    static final int KEY_F5 = 71;

    private boolean jvmStarted;
    private String versionId = "";
    private int javaVersion = 17;
    private int ramMb = 256;

    static void setKey(int keycode, boolean down) {
        JvmBridge.pushKeyCode(keycode, down);
    }

    /** Left stick: pushes W/A/S/D while the knob is pushed in that direction. */
    static final class Joystick extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float knobX;
        private float knobY;
        private boolean kw, ka, ks, kd;

        Joystick(Context context) {
            super(context);
        }

        private void apply(boolean w, boolean a, boolean s, boolean d) {
            if (w != kw) { setKey(KEY_W, w); kw = w; }
            if (a != ka) { setKey(KEY_A, a); ka = a; }
            if (s != ks) { setKey(KEY_S, s); ks = s; }
            if (d != kd) { setKey(KEY_D, d); kd = d; }
        }

        void release() {
            apply(false, false, false, false);
            knobX = 0;
            knobY = 0;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float cx = getWidth() / 2f;
            float cy = getHeight() / 2f;
            float r = Math.min(cx, cy);
            paint.setColor(0x55000000);
            canvas.drawCircle(cx, cy, r, paint);
            paint.setColor(0x88FFFFFF);
            canvas.drawCircle(cx + knobX, cy + knobY, r * 0.35f, paint);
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
                    float max = r * 0.65f;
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
                    release();
                    return true;
                default:
                    return true;
            }
        }
    }

    private Button makeKeyButton(String label, final int keycode) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    setKey(keycode, true);
                    v.setPressed(true);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    setKey(keycode, false);
                    v.setPressed(false);
                    return true;
                default:
                    return true;
            }
        });
        return b;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        float density = getResources().getDisplayMetrics().density;
        versionId = getIntent().getStringExtra("version_id");
        javaVersion = getIntent().getIntExtra("java_version", 17);
        ramMb = getIntent().getIntExtra("ram_mb", 256);

        FrameLayout root = new FrameLayout(this);
        SurfaceView view = new SurfaceView(this);
        view.getHolder().setFixedSize(GAME_WIDTH, GAME_HEIGHT);
        view.getHolder().addCallback(this);
        view.setOnTouchListener((v, e) -> {
            int kind;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    kind = 1;
                    break;
                case MotionEvent.ACTION_MOVE:
                    kind = 0;
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    kind = 2;
                    break;
                default:
                    return false;
            }
            int w = Math.max(1, v.getWidth());
            int h = Math.max(1, v.getHeight());
            int x = Math.round(e.getX() * GAME_WIDTH / w);
            int y = Math.round(e.getY() * GAME_HEIGHT / h);
            JvmBridge.pushTouch(kind, x, y);
            return true;
        });
        root.addView(view, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Left: movement stick (only its own area consumes touches).
        Joystick stick = new Joystick(this);
        int stickSize = (int) (150 * density);
        FrameLayout.LayoutParams stickLp = new FrameLayout.LayoutParams(stickSize, stickSize,
                Gravity.BOTTOM | Gravity.START);
        stickLp.setMargins((int) (16 * density), 0, 0, (int) (12 * density));
        root.addView(stick, stickLp);

        // Right: action buttons in two columns.
        LinearLayout column1 = new LinearLayout(this);
        column1.setOrientation(LinearLayout.VERTICAL);
        column1.addView(makeKeyButton("Esc", KEY_ESC));
        column1.addView(makeKeyButton("F3", KEY_F3));
        column1.addView(makeKeyButton("F5", KEY_F5));
        column1.addView(makeKeyButton("Inv", KEY_E));

        LinearLayout column2 = new LinearLayout(this);
        column2.setOrientation(LinearLayout.VERTICAL);
        column2.addView(makeKeyButton("Sneak", KEY_SHIFT));
        column2.addView(makeKeyButton("Jump", KEY_SPACE));

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.addView(column1);
        buttons.addView(column2);
        FrameLayout.LayoutParams buttonsLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.END);
        buttonsLp.setMargins(0, 0, (int) (12 * density), (int) (12 * density));
        root.addView(buttons, buttonsLp);

        setContentView(root);
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        Surface surface = holder.getSurface();
        JvmBridge.setSurface(surface);
        if (!jvmStarted) {
            jvmStarted = true;
            final android.content.Context app = getApplicationContext();
            final String v = versionId == null ? "" : versionId;
            final int j = javaVersion;
            final int r = ramMb;
            new Thread(() -> JvmBridge.startFromRuntime(app, j, v, r)).start();
        }
    }

    /** Back button behaves like Esc in the game: it toggles the in-game menu. */
    @Override
    public void onBackPressed() {
        JvmBridge.pushKey(true);
        JvmBridge.pushKey(false);
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        JvmBridge.clearSurface();
    }
}
