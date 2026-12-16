package com.litejava.launcher;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import com.litejava.launcher.jvm.JvmBridge;

/** Full-screen game surface: the JVM draws into this SurfaceView through EGL. */
public class GameActivity extends Activity implements SurfaceHolder.Callback {
    /** Game resolution the JVM renders at; touch coordinates are mapped into it. */
    private static final int GAME_WIDTH = 854;
    private static final int GAME_HEIGHT = 480;

    private boolean jvmStarted;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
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
        new Handler(Looper.getMainLooper()).postDelayed(() -> JvmBridge.pushKey(false), 75);
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        JvmBridge.clearSurface();
    }
}
