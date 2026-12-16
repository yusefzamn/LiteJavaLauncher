package com.litejava.launcher;

import android.app.Activity;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import com.litejava.launcher.jvm.JvmBridge;

/** Full-screen game surface: the JVM draws into this SurfaceView through EGL. */
public class GameActivity extends Activity implements SurfaceHolder.Callback {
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
        DisplayMetrics dm = getResources().getDisplayMetrics();
        view.getHolder().setFixedSize(dm.widthPixels, dm.heightPixels);
        view.getHolder().addCallback(this);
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

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        JvmBridge.clearSurface();
    }
}
