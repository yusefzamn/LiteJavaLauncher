package com.litejava.launcher;

import android.app.Activity;
import android.os.Bundle;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import com.litejava.launcher.jvm.JvmBridge;

/** Full-screen game surface: the JVM draws into this SurfaceView through EGL. */
public class GameActivity extends Activity implements SurfaceHolder.Callback {
    private boolean jvmStarted;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        SurfaceView view = new SurfaceView(this);
        view.getHolder().addCallback(this);
        setContentView(view);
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
