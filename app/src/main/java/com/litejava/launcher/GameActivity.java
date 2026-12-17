package com.litejava.launcher;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.util.TypedValue;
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

    /** Visual palette: one accent color, dark translucent surfaces, white labels. */
    static final int SURFACE = 0x99101418;
    static final int SURFACE_PRESSED = 0xCC2E3A46;
    static final int STROKE = 0x33FFFFFF;
    static final int ACCENT = 0xFF5AA9E6;
    static final int LABEL = 0xFFF2F5F8;

    private boolean jvmStarted;
    private float density;

    static void setKey(int keycode, boolean down) {
        JvmBridge.pushKeyCode(keycode, down);
    }

    private int dp(float value) {
        return Math.round(value * density);
    }

    /** Rounded or circular surface with a pressed state. */
    private Drawable surface(boolean oval, float radiusDp) {
        GradientDrawable normal = new GradientDrawable();
        GradientDrawable pressed = new GradientDrawable();
        for (GradientDrawable g : new GradientDrawable[] {normal, pressed}) {
            g.setShape(oval ? GradientDrawable.OVAL : GradientDrawable.RECTANGLE);
            if (!oval) g.setCornerRadius(dp(radiusDp));
            g.setStroke(dp(1), STROKE);
        }
        normal.setColor(SURFACE);
        pressed.setColor(SURFACE_PRESSED);
        pressed.setStroke(dp(2), ACCENT);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[] {android.R.attr.state_pressed}, pressed);
        states.addState(new int[] {}, normal);
        return states;
    }

    /** Joystick: a ring with a knob. The ring fills the view; touches here never reach the game. */
    final class Joystick extends View {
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
            float r = Math.min(cx, cy) - dp(2);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(SURFACE);
            canvas.drawCircle(cx, cy, r, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(2));
            paint.setColor(STROKE);
            canvas.drawCircle(cx, cy, r, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(knobX != 0 || knobY != 0 ? ACCENT : LABEL);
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
                    release();
                    return true;
                default:
                    return true;
            }
        }
    }

    /** Action button: label + key. Round for primary actions, rounded rectangle for utilities. */
    private Button makeButton(String label, final int keycode, boolean primary) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(LABEL);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, primary ? 14 : 12);
        b.setPadding(0, 0, 0, 0);
        b.setBackground(surface(primary, 10));
        int size = primary ? dp(72) : dp(46);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                primary ? size : dp(56), primary ? size : dp(40));
        lp.setMargins(dp(4), dp(4), dp(4), dp(4));
        b.setLayoutParams(lp);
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
        density = getResources().getDisplayMetrics().density;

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

        // Bottom-left: movement stick.
        Joystick stick = new Joystick(this);
        FrameLayout.LayoutParams stickLp = new FrameLayout.LayoutParams(dp(132), dp(132),
                Gravity.BOTTOM | Gravity.START);
        stickLp.setMargins(dp(20), 0, 0, dp(16));
        root.addView(stick, stickLp);

        // Top-right: utility keys in one row.
        LinearLayout utilities = new LinearLayout(this);
        utilities.setOrientation(LinearLayout.HORIZONTAL);
        utilities.addView(makeButton("Esc", KEY_ESC, false));
        utilities.addView(makeButton("F3", KEY_F3, false));
        utilities.addView(makeButton("F5", KEY_F5, false));
        utilities.addView(makeButton("Inv", KEY_E, false));
        FrameLayout.LayoutParams utilLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.END);
        utilLp.setMargins(0, dp(10), dp(12), 0);
        root.addView(utilities, utilLp);

        // Bottom-right: primary actions, larger and round.
        LinearLayout primary = new LinearLayout(this);
        primary.setOrientation(LinearLayout.HORIZONTAL);
        primary.setGravity(Gravity.CENTER_VERTICAL);
        primary.addView(makeButton("Sneak", KEY_SHIFT, true));
        primary.addView(makeButton("Jump", KEY_SPACE, true));
        FrameLayout.LayoutParams primaryLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.END);
        primaryLp.setMargins(0, 0, dp(16), dp(12));
        root.addView(primary, primaryLp);

        setContentView(root);
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        Surface surface = holder.getSurface();
        JvmBridge.setSurface(surface);
        if (!jvmStarted) {
            jvmStarted = true;
            final android.content.Context app = getApplicationContext();
            new Thread(() -> JvmBridge.startFromRuntime(app, 17)).start();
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
