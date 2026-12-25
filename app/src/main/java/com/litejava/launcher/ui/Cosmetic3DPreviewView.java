package com.litejava.launcher.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.opengl.GLUtils;
import android.opengl.Matrix;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.List;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/** Touch-rotatable OpenGL ES 2.0 preview for Minecraft skin and cape textures. */
public final class Cosmetic3DPreviewView extends GLSurfaceView {
    public interface OnStationClickListener { void onStationClick(int stationIndex); }
    public interface OnSceneLoadListener { void onSceneProgress(int progress, String detail); }
    private OnStationClickListener stationClickListener;
    private OnSceneLoadListener sceneLoadListener;
    private float touchDownX, touchDownY;
    private boolean touchStartedOnCharacter;
    private final PreviewRenderer renderer;
    private final ScaleGestureDetector scaleDetector;
    private float lastX, lastY;
    private float filteredVelocityX, filteredVelocityY;
    private long previousMoveNs;
    private boolean multiTouchGesture;

    public Cosmetic3DPreviewView(Context context, Bitmap bitmap, boolean cape) {
        super(context);
        setEGLContextClientVersion(2);
        setEGLConfigChooser(8, 8, 8, 8, 16, 0);
        getHolder().setFormat(android.graphics.PixelFormat.TRANSLUCENT);
        // Keep the GL surface beneath Android overlay controls while it fills the home scene.
        setZOrderMediaOverlay(true);
        // Release GPU textures/buffers when the launcher is backgrounded for Minecraft.
        setPreserveEGLContextOnPause(false);
        renderer = new PreviewRenderer(bitmap, cape);
        setRenderer(renderer);
        setRenderMode(RENDERMODE_CONTINUOUSLY);
        setClickable(true);
        setFocusable(true);
        setKeepScreenOn(false);
        scaleDetector = new ScaleGestureDetector(context,
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override public boolean onScale(ScaleGestureDetector detector) {
                        renderer.zoom(detector.getScaleFactor());
                        requestRender();
                        return true;
                    }
                });
        setClickable(true);
    }

    public void setTexture(Bitmap bitmap, boolean cape) {
        renderer.setTexture(bitmap, cape);
        requestRender();
    }

    public void setStationBitmaps(Bitmap[] bitmaps) {
        Bitmap[] snapshot = bitmaps == null ? new Bitmap[4] : bitmaps.clone();
        queueEvent(() -> renderer.setStationBitmaps(snapshot));
        requestRender();
    }

    public void setOnStationClickListener(OnStationClickListener listener) {
        stationClickListener = listener;
    }

    public void setSceneLoadListener(OnSceneLoadListener listener) {
        sceneLoadListener = listener;
        renderer.setSceneLoadListener(listener);
    }

    public void setEffectsEnabled(boolean enabled) { renderer.setEffectsEnabled(enabled); requestRender(); }
    public void setShadowsEnabled(boolean enabled) { renderer.setShadowsEnabled(enabled); requestRender(); }
    public void releaseRendererResources() { queueEvent(renderer::releaseGlResources); }

    @Override public boolean onTouchEvent(MotionEvent event) {
        scaleDetector.onTouchEvent(event);
        int action = event.getActionMasked();

        if (action == MotionEvent.ACTION_DOWN) {
            lastX = event.getX();
            lastY = event.getY();
            touchDownX = lastX;
            touchDownY = lastY;
            filteredVelocityX = 0f;
            filteredVelocityY = 0f;
            multiTouchGesture = false;
            touchStartedOnCharacter = renderer.hitCharacter(
                    lastX, lastY, getWidth(), getHeight());
            previousMoveNs = android.os.SystemClock.elapsedRealtimeNanos();
            renderer.stopInertia();
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
            return true;
        }

        if (action == MotionEvent.ACTION_POINTER_DOWN) {
            // A pinch is a camera gesture, never a character/world rotation gesture.
            multiTouchGesture = true;
            filteredVelocityX = 0f;
            filteredVelocityY = 0f;
            renderer.stopInertia();
            return true;
        }

        if (action == MotionEvent.ACTION_MOVE
                && event.getPointerCount() == 1 && !multiTouchGesture) {
            float x = event.getX();
            float y = event.getY();
            long now = android.os.SystemClock.elapsedRealtimeNanos();
            float dx = x - lastX;
            float dy = y - lastY;
            float elapsedSeconds = Math.max(0.008f,
                    Math.min(0.060f, (now - previousMoveNs) / 1_000_000_000f));

            // Smooth the measured finger velocity so a single delayed MotionEvent cannot fling the view.
            float instantVelocityX = dx / elapsedSeconds;
            float instantVelocityY = dy / elapsedSeconds;
            filteredVelocityX = filteredVelocityX * 0.58f + instantVelocityX * 0.42f;
            filteredVelocityY = filteredVelocityY * 0.58f + instantVelocityY * 0.42f;

            // Apply only the finger delta while the finger is down; fling is applied on release.
            renderer.rotate(dx, dy, touchStartedOnCharacter);

            previousMoveNs = now;
            lastX = x;
            lastY = y;
            requestRender();
            return true;
        }

        if (action == MotionEvent.ACTION_POINTER_UP) {
            return true;
        }

        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
            float travel = (float) Math.hypot(
                    event.getX() - touchDownX, event.getY() - touchDownY);
            if (action == MotionEvent.ACTION_CANCEL) {
                renderer.stopInertia();
            } else if (!multiTouchGesture && travel < 22f) {
                renderer.stopInertia();
                int station = renderer.hitStation(
                        event.getX(), event.getY(), getWidth(), getHeight());
                if (station >= 0 && stationClickListener != null) {
                    stationClickListener.onStationClick(station);
                } else {
                    performClick();
                }
            } else if (!multiTouchGesture) {
                renderer.setInertia(filteredVelocityX, filteredVelocityY,
                        touchStartedOnCharacter);
                requestRender();
                performClick();
            } else {
                renderer.stopInertia();
                performClick();
            }
            multiTouchGesture = false;
            return true;
        }
        return true;
    }

    @Override public boolean performClick() { super.performClick(); return true; }

    @Override public void onResume() {
        super.onResume();
        requestRender();
    }

    private static final class Face {
        final float x, y, w, h;
        Face(float x, float y, float w, float h) { this.x=x; this.y=y; this.w=w; this.h=h; }
    }

    private static final class PreviewRenderer implements GLSurfaceView.Renderer {
        private static final String VS =
                "uniform mat4 uMvp; attribute vec3 aPosition; attribute vec2 aUv; "
                + "varying vec2 vUv; void main(){vUv=aUv;gl_Position=uMvp*vec4(aPosition,1.0);}";
        private static final String FS =
                "precision mediump float; uniform sampler2D uTexture; varying vec2 vUv; "
                + "void main(){gl_FragColor=texture2D(uTexture,vUv);}";
        private static final String COLOR_VS =
                "uniform mat4 uMvp; attribute vec3 aPosition; attribute vec4 aColor; "
                + "attribute vec3 aNormal; varying vec4 vColor; varying vec3 vNormal; "
                + "varying float vFogFactor; "
                + "void main(){vColor=aColor;vNormal=aNormal;"
                + "vFogFactor=smoothstep(17.0,56.0,length(aPosition));"
                + "gl_Position=uMvp*vec4(aPosition,1.0);}";
        private static final String COLOR_FS =
                "precision mediump float; uniform float uLightEnabled; "
                + "varying vec4 vColor; varying vec3 vNormal; varying float vFogFactor; "
                + "void main(){vec3 n=normalize(vNormal); "
                + "vec3 sun=normalize(vec3(-0.24,0.30,-0.93)); "
                + "float diffuse=max(dot(n,sun),0.0); "
                + "float hemi=0.5+0.5*max(n.y,0.0); "
                + "float light=0.56+0.38*diffuse+0.12*hemi; "
                + "vec3 lit=vColor.rgb*light+vec3(0.075,0.040,0.012)*diffuse; "
                + "float fog=vFogFactor*uLightEnabled*0.62; "
                + "vec3 haze=vec3(0.56,0.42,0.49); "
                + "vec3 finalColor=mix(lit,haze,fog); "
                + "gl_FragColor=vec4(mix(vColor.rgb,finalColor,uLightEnabled),vColor.a);}";
        private volatile Bitmap bitmap;
        private volatile boolean cape;
        // The GL thread owns the rendered camera; touch input only updates these targets.
        private float cameraAzimuth = 0f, cameraElevation = 0.16f, cameraZoom = 1f;
        private volatile float targetCameraAzimuth = 0f, targetCameraElevation = 0.16f;
        private volatile float targetCameraZoom = 1f;
        private float baseCameraDistance = 15f;
        private volatile float playerYaw = 0f, pitch = 0f;
        private volatile boolean effectsEnabled = true, shadowsEnabled = true;
        private volatile Bitmap[] stationBitmaps = new Bitmap[4];
        private volatile boolean stationTexturesDirty = true;
        private Bitmap uploaded;
        private int texture, program, posHandle, uvHandle, mvpHandle, samplerHandle, vertices;
        private final int[] stationTextureIds = new int[4];
        private int colorProgram, colorPosHandle, colorHandle, colorNormalHandle;
        private int colorMvpHandle, colorLightHandle;
        private FloatBuffer buffer, worldBuffer, skyBuffer, sunBuffer, panelBuffer, effectsBuffer, shadowBuffer;
        private int worldVertices, skyVertices, sunVertices, panelVertices, effectsVertices, shadowVertices;
        private volatile OnSceneLoadListener sceneLoadListener;
        private volatile int sceneLoadProgress;
        private volatile String sceneLoadDetail = "بنجهّز عالم LiteJava...";
        private volatile boolean sceneReady;
        private long lastFrameNs;
        private float playerInertiaYaw;
        private static final float CAMERA_DRAG_X = 0.0048f;
        private static final float CAMERA_DRAG_Y = 0.0036f;
        private static final float CAMERA_MIN_ELEVATION = 0.10f;
        private static final float CAMERA_MAX_ELEVATION = 0.48f;
        private static final float CAMERA_MIN_AZIMUTH = -0.82f;
        private static final float CAMERA_MAX_AZIMUTH = 0.82f;
        private static final float CAMERA_SMOOTHING = 28f;
        private static final float PLAYER_DAMPING = 0.025f;
        private int slowFrameCount;
        private final float[] worldModel=new float[16], worldMvp=new float[16];
        private final float[] projection=new float[16], view=new float[16],
                model=new float[16], panelModel=new float[16], vp=new float[16], mvp=new float[16];
        // Stations are staged to either side of the player, never in front of the pedestal.
        // Positions, yaw and board pitch follow the supplied Three.js lobby coordinates.
        private static final float[][] STATION_POSITIONS = {
            {-6.6f, 2.28f, 0.55f}, {-3.35f, 2.28f, -0.70f},
            { 3.35f, 2.28f, -0.70f}, { 6.6f, 2.28f, 0.55f}
        };
        private static final float[] STATION_YAWS = {17f, 7f, -7f, -17f};
        private static final float STATION_PITCH = -7f;

        PreviewRenderer(Bitmap image, boolean isCape) { bitmap=image; cape=isCape; }

        void setSceneLoadListener(OnSceneLoadListener listener) {
            sceneLoadListener = listener;
            if (listener != null) listener.onSceneProgress(sceneReady ? 100 : sceneLoadProgress,
                    sceneReady ? "العالم جاهز" : sceneLoadDetail);
        }

        private void reportSceneProgress(int progress, String detail) {
            sceneLoadProgress = Math.max(0, Math.min(100, progress));
            sceneLoadDetail = detail;
            OnSceneLoadListener listener = sceneLoadListener;
            if (listener != null) listener.onSceneProgress(sceneLoadProgress, sceneLoadDetail);
        }
        void setTexture(Bitmap image, boolean isCape) {
            bitmap=image; cape=isCape; uploaded=null;
        }
        void setStationBitmaps(Bitmap[] images) {
            Bitmap[] next = new Bitmap[4];
            if (images != null) for (int i = 0; i < Math.min(4, images.length); i++) next[i] = images[i];
            stationBitmaps = next;
            stationTexturesDirty = true;
        }
        void setEffectsEnabled(boolean enabled) { effectsEnabled = enabled; }
        void setShadowsEnabled(boolean enabled) { shadowsEnabled = enabled; }
        void rotate(float dx, float dy, boolean player) {
            if (player) {
                playerYaw += dx * 0.75f;
                pitch = Math.max(-10f, Math.min(10f, pitch + dy * 0.16f));
            } else {
                // Orbit the camera around the scene target; do not rotate the world geometry.
                targetCameraAzimuth = clamp(targetCameraAzimuth - dx * CAMERA_DRAG_X,
                        CAMERA_MIN_AZIMUTH, CAMERA_MAX_AZIMUTH);
                targetCameraElevation = clamp(targetCameraElevation - dy * CAMERA_DRAG_Y,
                        CAMERA_MIN_ELEVATION, CAMERA_MAX_ELEVATION);
            }
        }

        void setInertia(float velocityX, float velocityY, boolean player) {
            if (player) {
                playerInertiaYaw = clamp(velocityX * 0.75f, -180f, 180f);
            } else {
                // Deliberately do not fling the scene: it settles exactly where the finger leaves it.
            }
        }

        void stopInertia() {
            playerInertiaYaw = 0f;
        }

        void zoom(float factor) {
            if (Float.isNaN(factor) || Float.isInfinite(factor) || factor <= 0f) return;
            // Pinch changes camera distance, not the size of the player model.
            targetCameraZoom = clamp(targetCameraZoom * factor, 0.90f, 1.12f);
        }

        private static float clamp(float value, float minimum, float maximum) {
            return Math.max(minimum, Math.min(maximum, value));
        }

        private static float wrapAngle(float angle) {
            final float fullTurn = (float) (Math.PI * 2.0);
            angle %= fullTurn;
            if (angle > Math.PI) angle -= fullTurn;
            else if (angle < -Math.PI) angle += fullTurn;
            return angle;
        }

        private void updateCameraView() {
            float distance = baseCameraDistance / cameraZoom;
            float horizontal = (float) Math.cos(cameraElevation) * distance;
            float cameraX = horizontal * (float) Math.sin(cameraAzimuth);
            float cameraY = 2.00f + distance * (float) Math.sin(cameraElevation);
            float cameraZ = horizontal * (float) Math.cos(cameraAzimuth);
            Matrix.setLookAtM(view, 0,
                    cameraX, cameraY, cameraZ,
                    0f, 2.00f, 0f,
                    0f, 1f, 0f);
        }

        boolean hitCharacter(float x, float y, int width, int height) {
            if (width <= 0 || height <= 0) return false;
            float[] vpLocal = new float[16], avatarModel = new float[16], wvp = new float[16];
            float[] point = new float[4], clip = new float[4];
            Matrix.multiplyMM(vpLocal, 0, projection, 0, view, 0);

            // Match the avatar's exact model transform so its visible bounds receive the drag.
            Matrix.setIdentityM(avatarModel, 0);
            Matrix.translateM(avatarModel, 0, -3.2f, terrainHeight(-3.2f, 0f) + 1.862f, 0f);
            Matrix.rotateM(avatarModel, 0, pitch, 1f, 0f, 0f);
            Matrix.rotateM(avatarModel, 0, playerYaw, 0f, 1f, 0f);
            Matrix.scaleM(avatarModel, 0, 1.90f, 1.90f, 1.90f);
            Matrix.multiplyMM(wvp, 0, vpLocal, 0, avatarModel, 0);

            float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE;
            float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
            final float[] xs = {-0.52f, 0.52f};
            final float[] ys = {-0.98f, 0.98f};
            final float[] zs = {-0.28f, 0.28f};
            for (float bx : xs) for (float by : ys) for (float bz : zs) {
                point[0] = bx; point[1] = by; point[2] = bz; point[3] = 1f;
                Matrix.multiplyMV(clip, 0, wvp, 0, point, 0);
                if (clip[3] <= 0.01f) continue;
                float sx = (clip[0] / clip[3] + 1f) * 0.5f * width;
                float sy = (1f - clip[1] / clip[3]) * 0.5f * height;
                minX = Math.min(minX, sx); maxX = Math.max(maxX, sx);
                minY = Math.min(minY, sy); maxY = Math.max(maxY, sy);
            }
            if (minX == Float.MAX_VALUE) return false;
            float padX = width * 0.012f, padY = height * 0.012f;
            return x >= minX - padX && x <= maxX + padX
                    && y >= minY - padY && y <= maxY + padY;
        }

        int hitStation(float x, float y, int width, int height) {
            if (width <= 0 || height <= 0) return -1;
            float[] vpLocal = new float[16], stationModel = new float[16], wvp = new float[16];
            float[] point = new float[4], clip = new float[4];
            Matrix.multiplyMM(vpLocal, 0, projection, 0, view, 0);

            int best = -1;
            float bestDistance = Float.MAX_VALUE;
            for (int i = 0; i < 4; i++) {
                Matrix.setIdentityM(stationModel, 0);
                Matrix.translateM(stationModel, 0, STATION_POSITIONS[i][0],
                        STATION_POSITIONS[i][1], STATION_POSITIONS[i][2]);
                Matrix.rotateM(stationModel, 0, STATION_YAWS[i], 0f, 1f, 0f);
                Matrix.rotateM(stationModel, 0, STATION_PITCH, 1f, 0f, 0f);
                Matrix.translateM(stationModel, 0, 0f, 0f, 0.145f);
                Matrix.multiplyMM(wvp, 0, vpLocal, 0, stationModel, 0);

                float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE;
                float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
                final float[] xs = {-1.27f, 1.27f};
                final float[] ys = {-0.70f, 0.70f};
                for (float bx : xs) for (float by : ys) {
                    point[0] = bx; point[1] = by; point[2] = 0f; point[3] = 1f;
                    Matrix.multiplyMV(clip, 0, wvp, 0, point, 0);
                    if (clip[3] <= 0.01f) continue;
                    float sx = (clip[0] / clip[3] + 1f) * 0.5f * width;
                    float sy = (1f - clip[1] / clip[3]) * 0.5f * height;
                    minX = Math.min(minX, sx); maxX = Math.max(maxX, sx);
                    minY = Math.min(minY, sy); maxY = Math.max(maxY, sy);
                }
                if (minX == Float.MAX_VALUE) continue;
                float padX = width * 0.008f, padY = height * 0.008f;
                if (x < minX - padX || x > maxX + padX
                        || y < minY - padY || y > maxY + padY) continue;
                float cx = (minX + maxX) * 0.5f, cy = (minY + maxY) * 0.5f;
                float dx = (x - cx) / Math.max(1f, maxX - minX);
                float dy = (y - cy) / Math.max(1f, maxY - minY);
                float distance = dx * dx + dy * dy;
                if (distance < bestDistance) {
                    bestDistance = distance;
                    best = i;
                }
            }
            return best;
        }

        void releaseGlResources() {
            if (texture != 0) { GLES20.glDeleteTextures(1, new int[] {texture}, 0); texture = 0; }
            if (stationTextureIds[0] != 0) {
                GLES20.glDeleteTextures(4, stationTextureIds, 0);
                for (int i = 0; i < 4; i++) stationTextureIds[i] = 0;
            }
            if (program != 0) { GLES20.glDeleteProgram(program); program = 0; }
            if (colorProgram != 0) { GLES20.glDeleteProgram(colorProgram); colorProgram = 0; }
            buffer = null; worldBuffer = null; skyBuffer = null; sunBuffer = null; panelBuffer = null;
            effectsBuffer = null; shadowBuffer = null; uploaded = null;
            stationTexturesDirty = true;
        }

        @Override public void onSurfaceCreated(GL10 gl, EGLConfig config) {
            // Opaque midnight base prevents transparent/black gaps if a GPU drops a frame.
            GLES20.glClearColor(0.055f,0.025f,0.13f,1f);
            GLES20.glEnable(GLES20.GL_DEPTH_TEST);
            GLES20.glEnable(GLES20.GL_CULL_FACE);
            GLES20.glEnable(GLES20.GL_BLEND);
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
            program=program(VS,FS);
            colorProgram=program(COLOR_VS,COLOR_FS);
            colorPosHandle=GLES20.glGetAttribLocation(colorProgram,"aPosition");
            colorHandle=GLES20.glGetAttribLocation(colorProgram,"aColor");
            colorNormalHandle=GLES20.glGetAttribLocation(colorProgram,"aNormal");
            colorMvpHandle=GLES20.glGetUniformLocation(colorProgram,"uMvp");
            colorLightHandle=GLES20.glGetUniformLocation(colorProgram,"uLightEnabled");
            reportSceneProgress(8, "بنجهّز الإضاءة والخامات...");
            buildSky();
            buildSun();
            reportSceneProgress(18, "بنرسم الجبال والسماء...");
            buildWorld();
            reportSceneProgress(70, "بنضيف تفاصيل الطبيعة والمياه...");
            buildEffects();
            buildShadows();
            reportSceneProgress(94, "بنجهّز آخر تفاصيل المشهد...");
            posHandle=GLES20.glGetAttribLocation(program,"aPosition");
            uvHandle=GLES20.glGetAttribLocation(program,"aUv");
            mvpHandle=GLES20.glGetUniformLocation(program,"uMvp");
            samplerHandle=GLES20.glGetUniformLocation(program,"uTexture");
            int[] ids=new int[1]; GLES20.glGenTextures(1,ids,0); texture=ids[0];
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,texture);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_MIN_FILTER,GLES20.GL_NEAREST);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_MAG_FILTER,GLES20.GL_NEAREST);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_WRAP_S,GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_WRAP_T,GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glGenTextures(4, stationTextureIds, 0);
            for (int i = 0; i < 4; i++) {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, stationTextureIds[i]);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
                stationTexturesDirty = true;
            }
            uploaded=null;
        }

        @Override public void onSurfaceChanged(GL10 gl,int width,int height) {
            GLES20.glViewport(0,0,width,height);
            float aspect = width / (float) Math.max(1, height);
            Matrix.perspectiveM(projection, 0, aspect < 1f ? 54f : 47f, aspect, 0.1f, 160f);
            // Avoid the excessive portrait pull-back that made the avatar tiny and the mountains loom as black walls.
            baseCameraDistance = aspect < 1f ? 18.0f : 14.2f;
            updateCameraView();
        }

        @Override public void onDrawFrame(GL10 gl) {
            long now = android.os.SystemClock.elapsedRealtimeNanos();
            // Let EGL/GLSurfaceView pace swaps to the display refresh rate. Manual 30 FPS
            // frame skipping caused uneven motion on 60 Hz screens during camera drags.
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
            float dt = lastFrameNs == 0L ? 0.033f
                    : Math.min(0.08f, (now - lastFrameNs) / 1_000_000_000f);
            lastFrameNs = now;
            if (dt > 0.048f) slowFrameCount = Math.min(12, slowFrameCount + 1);
            else slowFrameCount = Math.max(0, slowFrameCount - 1);
            // Smooth camera input on the render thread, independent of MotionEvent frequency.
            // This avoids visible stepping when touch samples arrive faster than rendered frames.
            float cameraBlend = 1f - (float) Math.exp(-CAMERA_SMOOTHING * dt);
            float azimuthDelta = wrapAngle(targetCameraAzimuth - cameraAzimuth);
            cameraAzimuth = wrapAngle(cameraAzimuth + azimuthDelta * cameraBlend);
            cameraElevation += (targetCameraElevation - cameraElevation) * cameraBlend;
            cameraZoom += (targetCameraZoom - cameraZoom) * cameraBlend;
            playerYaw += playerInertiaYaw * dt;

            playerInertiaYaw *= (float) Math.pow(PLAYER_DAMPING, dt);
            if (Math.abs(playerInertiaYaw) < 0.45f) playerInertiaYaw = 0f;

            updateCameraView();

            Matrix.setIdentityM(worldModel, 0);
            Matrix.multiplyMM(vp, 0, projection, 0, view, 0);
            Matrix.multiplyMM(worldMvp, 0, vp, 0, worldModel, 0);
            drawSky();
            drawWorld();
            // Render the sun against the completed depth buffer: foreground ridges occlude it,
            // while open sky remains visible and the soft halo blends over the scene.
            drawSun();
            if (effectsEnabled) drawEffects();
            if (shadowsEnabled) drawShadows();
            Bitmap image = bitmap;
            if (image == null || image.isRecycled()) return;
            if (uploaded != image) {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, image, 0);
                build(image.getWidth(), image.getHeight(), cape);
                uploaded = image;
            }
            if (buffer == null || vertices <= 0) return;
            GLES20.glUseProgram(program);
            Matrix.setIdentityM(model, 0);
            // Keep the avatar rigid and still while the camera moves around it.
            Matrix.translateM(model, 0, -3.2f, terrainHeight(-3.2f, 0f) + 1.862f, 0f);
            Matrix.rotateM(model, 0, pitch, 1f, 0f, 0f);
            Matrix.rotateM(model, 0, playerYaw, 0f, 1f, 0f);
            Matrix.scaleM(model, 0, 1.90f, 1.90f, 1.90f);
            Matrix.multiplyMM(panelModel, 0, worldModel, 0, model, 0);
            Matrix.multiplyMM(mvp, 0, vp, 0, panelModel, 0);
            GLES20.glUniformMatrix4fv(mvpHandle, 1, false, mvp, 0);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
            GLES20.glUniform1i(samplerHandle, 0);
            buffer.position(0);
            GLES20.glEnableVertexAttribArray(posHandle);
            GLES20.glEnableVertexAttribArray(uvHandle);
            GLES20.glVertexAttribPointer(posHandle, 3, GLES20.GL_FLOAT, false, 20, buffer);
            buffer.position(3);
            GLES20.glVertexAttribPointer(uvHandle, 2, GLES20.GL_FLOAT, false, 20, buffer);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, vertices);
            GLES20.glDisableVertexAttribArray(posHandle);
            GLES20.glDisableVertexAttribArray(uvHandle);
            if (!sceneReady) {
                sceneReady = true;
                reportSceneProgress(100, "العالم جاهز، استمتع باللعب!");
            }
        }

        private void build(int tw,int th,boolean isCape) {
            List<Float> data=new ArrayList<>();
            if(isCape) {
                Face f=new Face(0,0,tw,th);
                box(data,0f,0f,-0.34f,0.78f,1.25f,0.035f,f,f,f,f,f,f,tw,th);
            } else {
                Bitmap skin = bitmap;
                boolean classic64 = tw >= 64 && th >= 64;
                boolean slimRight = classic64 && hasTransparentColumn(skin, 54, 20, 12);
                boolean slimLeft = classic64 && hasTransparentColumn(skin, 46, 52, 12);

                // Head bottom and torso top both meet at Y 0.48.
                box(data,0f,0.72f,0f,0.48f,0.48f,0.48f,
                    new Face(8,8,8,8),new Face(24,8,8,8),new Face(0,8,8,8),
                    new Face(16,8,8,8),new Face(8,0,8,8),new Face(16,0,8,8),tw,th);
                box(data,0f,0.12f,0f,0.48f,0.72f,0.24f,
                    new Face(20,20,8,12),new Face(32,20,8,12),new Face(28,20,4,12),
                    new Face(16,20,4,12),new Face(20,16,8,4),new Face(28,16,8,4),tw,th);

                Face[] rightArm = armFaces(false, slimRight, false);
                Face[] leftArm = classic64 ? armFaces(true, slimLeft, false) : rightArm;
                box(data,-0.36f,0.12f,0f,0.24f,0.72f,0.24f,
                    rightArm[0],rightArm[1],rightArm[2],rightArm[3],rightArm[4],rightArm[5],tw,th);
                box(data,0.36f,0.12f,0f,0.24f,0.72f,0.24f,
                    leftArm[0],leftArm[1],leftArm[2],leftArm[3],leftArm[4],leftArm[5],tw,th);

                Face[] rightLeg = {
                    new Face(4,20,4,12),new Face(12,20,4,12),new Face(8,20,4,12),
                    new Face(0,20,4,12),new Face(4,16,4,4),new Face(8,16,4,4)
                };
                Face[] leftLeg = classic64 ? new Face[] {
                    new Face(20,52,4,12),new Face(28,52,4,12),new Face(24,52,4,12),
                    new Face(16,52,4,12),new Face(20,48,4,4),new Face(24,48,4,4)
                } : rightLeg;
                box(data,-0.12f,-0.60f,0f,0.24f,0.72f,0.24f,
                    rightLeg[0],rightLeg[1],rightLeg[2],rightLeg[3],rightLeg[4],rightLeg[5],tw,th);
                box(data,0.12f,-0.60f,0f,0.24f,0.72f,0.24f,
                    leftLeg[0],leftLeg[1],leftLeg[2],leftLeg[3],leftLeg[4],leftLeg[5],tw,th);

                if (classic64) {
                    box(data,0f,0.72f,0f,0.505f,0.505f,0.505f,
                        new Face(40,8,8,8),new Face(56,8,8,8),new Face(32,8,8,8),
                        new Face(48,8,8,8),new Face(40,0,8,8),new Face(48,0,8,8),tw,th);
                    box(data,0f,0.12f,0f,0.505f,0.745f,0.265f,
                        new Face(20,36,8,12),new Face(32,36,8,12),new Face(28,36,4,12),
                        new Face(16,36,4,12),new Face(20,32,8,4),new Face(28,32,8,4),tw,th);

                    Face[] rightSleeve = armFaces(false, slimRight, true);
                    Face[] leftSleeve = leftArmOverlayFaces(slimLeft);
                    box(data,-0.36f,0.12f,0f,0.265f,0.745f,0.265f,
                        rightSleeve[0],rightSleeve[1],rightSleeve[2],rightSleeve[3],
                        rightSleeve[4],rightSleeve[5],tw,th);
                    box(data,0.36f,0.12f,0f,0.265f,0.745f,0.265f,
                        leftSleeve[0],leftSleeve[1],leftSleeve[2],leftSleeve[3],
                        leftSleeve[4],leftSleeve[5],tw,th);

                    Face[] rightPants = {
                        new Face(4,36,4,12),new Face(12,36,4,12),new Face(8,36,4,12),
                        new Face(0,36,4,12),new Face(4,32,4,4),new Face(8,32,4,4)
                    };
                    Face[] leftPants = {
                        new Face(4,52,4,12),new Face(12,52,4,12),new Face(8,52,4,12),
                        new Face(0,52,4,12),new Face(4,48,4,4),new Face(8,48,4,4)
                    };
                    box(data,-0.12f,-0.60f,0f,0.265f,0.745f,0.265f,
                        rightPants[0],rightPants[1],rightPants[2],rightPants[3],
                        rightPants[4],rightPants[5],tw,th);
                    box(data,0.12f,-0.60f,0f,0.265f,0.745f,0.265f,
                        leftPants[0],leftPants[1],leftPants[2],leftPants[3],
                        leftPants[4],leftPants[5],tw,th);
                }
            }
            float[] values=new float[data.size()];
            for(int i=0;i<data.size();i++) values[i]=data.get(i);
            ByteBuffer bytes=ByteBuffer.allocateDirect(values.length*4).order(ByteOrder.nativeOrder());
            buffer=bytes.asFloatBuffer(); buffer.put(values).position(0); vertices=values.length/5;
        }


        private void buildSky() {
            List<Float> data = new ArrayList<>();
            // A real interpolated sunset gradient, not three flat colour bands.
            final int bands = 28;
            for (int i = 0; i < bands; i++) {
                float y0 = -1f + 2f * i / bands;
                float y1 = -1f + 2f * (i + 1) / bands;
                float[] bottom = sunsetColor((y0 + 1f) * 0.5f);
                float[] top = sunsetColor((y1 + 1f) * 0.5f);
                colorVertex(data, -1f, y0, 0f, bottom[0], bottom[1], bottom[2]);
                colorVertex(data,  1f, y0, 0f, bottom[0], bottom[1], bottom[2]);
                colorVertex(data,  1f, y1, 0f, top[0], top[1], top[2]);
                colorVertex(data, -1f, y0, 0f, bottom[0], bottom[1], bottom[2]);
                colorVertex(data,  1f, y1, 0f, top[0], top[1], top[2]);
                colorVertex(data, -1f, y1, 0f, top[0], top[1], top[2]);
            }
            skyBuffer = toBuffer(data);
            skyVertices = data.size() / 10;
        }

        private float[] sunsetColor(float t) {
            final float[][] stops = {
                {1.00f, 0.75f, 0.46f}, // warm golden horizon from the reference
                {0.90f, 0.31f, 0.62f}, // vivid rose-pink
                {0.67f, 0.23f, 0.62f}, // saturated magenta violet
                {0.36f, 0.21f, 0.58f}, // twilight violet
                {0.17f, 0.10f, 0.44f}  // deep purple zenith
            };
            float scaled = Math.max(0f, Math.min(0.9999f, t)) * (stops.length - 1);
            int index = (int) scaled;
            float fraction = scaled - index;
            float[] a = stops[index], b = stops[index + 1];
            return new float[] {
                a[0] + (b[0] - a[0]) * fraction,
                a[1] + (b[1] - a[1]) * fraction,
                a[2] + (b[2] - a[2]) * fraction
            };
        }

        private void drawSky() {
            if (skyBuffer == null || skyVertices <= 0) return;
            GLES20.glDisable(GLES20.GL_DEPTH_TEST);
            GLES20.glDepthMask(false);
            GLES20.glDisable(GLES20.GL_CULL_FACE);
            float[] identity = new float[16];
            Matrix.setIdentityM(identity, 0);
            drawColorBufferRaw(skyBuffer, skyVertices, 0f, identity);
            GLES20.glDepthMask(true);
            GLES20.glEnable(GLES20.GL_DEPTH_TEST);
            GLES20.glEnable(GLES20.GL_CULL_FACE);
        }

        private void drawSun() {
            if (sunBuffer == null || sunVertices <= 0) return;
            GLES20.glDepthMask(false);
            GLES20.glDisable(GLES20.GL_CULL_FACE);
            drawColorBufferRaw(sunBuffer, sunVertices, 0f);
            GLES20.glEnable(GLES20.GL_CULL_FACE);
            GLES20.glDepthMask(true);
        }

        private void buildWorld() {
            List<Float> data = new ArrayList<>();

            // Layered mountain wall: broad overlapping ranges leave a clear valley opening
            // around the player instead of one continuous dark silhouette.
            mountain(data,-28f,-1.38f,-46f,25f,18f,11.8f,13);
            mountain(data,-16f,-1.38f,-49f,22f,18f,10.4f,29);
            mountain(data,-4f,-1.38f,-52f,23f,20f,12.2f,43);
            mountain(data,10f,-1.38f,-49f,23f,18f,10.8f,57);
            mountain(data,24f,-1.38f,-45f,24f,18f,11.6f,71);
            mountain(data,-38f,-1.38f,-38f,18f,15f,8.8f,83);
            mountain(data,37f,-1.38f,-37f,19f,15f,9.2f,97);
            mountain(data,-20f,-1.38f,-30f,17f,12f,7.4f,109);
            mountain(data,19f,-1.38f,-30f,18f,13f,7.8f,127);

            // Soft block clouds sit well above the ridgeline.
            for(int cloud=0;cloud<7;cloud++) {
                float x=-19f+cloud*6.2f, y=10.5f+(cloud%3)*0.65f, z=-39f-(cloud%4)*1.7f;
                cube(data,x,y,z,3.2f,0.34f,1.10f,0.88f,0.67f,0.82f);
                cube(data,x-0.82f,y+0.20f,z,1.45f,0.30f,0.90f,0.96f,0.83f,0.91f);
                cube(data,x+0.92f,y+0.13f,z,1.55f,0.27f,0.94f,0.86f,0.67f,0.84f);
            }

            buildTerrain(data);

            // Waterfalls replace the oversized portal/castle props. They fall from rock
            // ledges into pools at the sides of the valley, keeping the player unobstructed.
            waterfall(data,-8.7f,2.45f,-13.0f,1.65f);
            waterfall(data,8.6f,1.95f,-17.0f,1.45f);

            voxelTree(data,-5.7f,terrainHeight(-5.7f,-1.3f),-1.3f,1.05f,0.13f,0.38f,0.19f);
            voxelTree(data,5.1f,terrainHeight(5.1f,-2f),-2f,1.12f,0.13f,0.40f,0.19f);
            voxelTree(data,-8.8f,terrainHeight(-8.8f,-5.5f),-5.5f,1.18f,0.54f,0.25f,0.45f);
            voxelTree(data,9f,terrainHeight(9f,-6f),-6f,1.14f,0.54f,0.25f,0.45f);
            voxelTree(data,-14f,terrainHeight(-14f,2.2f),2.2f,1.26f,0.12f,0.40f,0.18f);
            voxelTree(data,14.5f,terrainHeight(14.5f,2.8f),2.8f,1.20f,0.60f,0.28f,0.47f);
            voxelTree(data,-16.5f,terrainHeight(-16.5f,-9f),-9f,1.35f,0.16f,0.42f,0.20f);
            voxelTree(data,16.5f,terrainHeight(16.5f,-10f),-10f,1.38f,0.16f,0.42f,0.20f);
            voxelTree(data,-12f,terrainHeight(-12f,-17f),-17f,1.18f,0.60f,0.27f,0.47f);
            voxelTree(data,11.5f,terrainHeight(11.5f,-18f),-18f,1.20f,0.60f,0.27f,0.47f);
            voxelTree(data,-22f,terrainHeight(-22f,-15f),-15f,1.55f,0.14f,0.42f,0.20f);
            voxelTree(data,23f,terrainHeight(23f,-14f),-14f,1.55f,0.14f,0.42f,0.20f);

            for(int i=0;i<48;i++) {
                int x=((i*17)%35)-17,z=((i*11)%20)-8,variant=i%4;
                if(Math.abs(x)<3&&z>-1&&z<3)continue;
                float y=terrainHeight(x,z)+0.02f;
                flower(data,x,y,z,
                        variant==0?0.96f:(variant==1?0.55f:0.98f),
                        variant==1?0.88f:0.72f,variant==1?0.36f:0.82f);
            }
            worldBuffer=toBuffer(data);
            worldVertices=data.size()/10;
        }

                private float terrainHeight(float x,float z) {
            float broad=(float)Math.sin(x*0.16f+z*0.12f)*0.17f;
            float rolling=(float)Math.cos(z*0.23f-x*0.08f)*0.12f;
            float detail=(float)Math.sin((x+z)*0.39f)*0.045f
                    +(float)Math.cos((x*0.31f-z*0.27f))*0.035f;
            return -1.28f+broad+rolling+detail;
        }

        private void buildTerrain(List<Float> out) {
            for(int x=-19;x<19;x++)for(int z=-11;z<13;z++){
                float x0=x,x1=x+1f,z0=z,z1=z+1f;
                float y00=terrainHeight(x0,z0),y10=terrainHeight(x1,z0);
                float y11=terrainHeight(x1,z1),y01=terrainHeight(x0,z1);
                boolean path=Math.abs(x-(float)Math.sin(z*0.17f)*1.15f)<1.75f
                        ||(z>-2&&z<1&&Math.abs(x)<7);
                int hash=(x*73856093)^(z*19349663);
                float variation=((hash&255)/255f-0.5f)*0.055f;
                float red=path?0.34f+variation:0.10f+variation;
                float green=path?0.25f+variation:0.34f+variation*1.35f;
                float blue=path?0.17f+variation:0.13f+variation;
                // Winding is counter-clockwise when viewed from above so the terrain normals
                // receive the warm directional light instead of the unlit/back-face treatment.
                colorTriangle(out,x0,y00,z0,x0,y01,z1,x1,y11,z1,red,green,blue);
                colorTriangle(out,x0,y00,z0,x1,y11,z1,x1,y10,z0,
                        red+0.008f,green+0.014f,blue+0.006f);
            }
        }

        private void waterfall(List<Float> out,float x,float topY,float z,float width) {
            // Dark stone shelf and cliff face frame the water instead of looking like a pillar.
            cube(out,x,topY+0.10f,z-0.42f,width+1.20f,0.42f,1.42f,0.31f,0.30f,0.34f);
            cube(out,x,topY-1.40f,z-0.34f,width+0.42f,2.55f,0.38f,0.25f,0.26f,0.30f);
            for(int step=0;step<13;step++) {
                float t=step/12f;
                float y=topY-0.18f-t*3.05f;
                float drift=(float)Math.sin(step*1.31f)*0.065f;
                float w=width*(0.91f+0.08f*(float)Math.sin(step*0.77f));
                float shade=0.84f+(step%4)*0.045f;
                cube(out,x+drift,y,z+0.02f,w,0.265f,0.13f,
                        0.075f*shade,0.43f*shade,0.70f*shade);
                // Broken pale streaks suggest the water catching the sunset.
                cube(out,x+drift-w*0.25f,y+0.015f,z+0.105f,w*0.12f,0.20f,0.045f,
                        0.48f,0.76f,0.91f);
                cube(out,x+drift+w*0.23f,y-0.025f,z+0.105f,w*0.085f,0.16f,0.045f,
                        0.34f,0.65f,0.84f);
            }
            float poolY=terrainHeight(x,z+0.75f)+0.085f;
            cube(out,x,poolY,z+0.66f,width*2.05f,0.13f,1.95f,0.065f,0.34f,0.52f);
            cube(out,x-0.20f,poolY+0.045f,z+0.66f,width*1.18f,0.025f,1.58f,
                    0.18f,0.58f,0.70f);
        }

        private void mountain(List<Float> out,float x,float baseY,float z,
                              float width,float depth,float height,int seed) {
            final int columns=18,rows=14;
            float[][] heights=new float[rows+1][columns+1];
            for(int row=0;row<=rows;row++) {
                float nz=-1f+2f*row/rows;
                for(int col=0;col<=columns;col++) {
                    float nx=-1f+2f*col/columns;
                    float radius=(float)Math.sqrt(nx*nx+nz*nz*1.08f);
                    float edge=Math.max(0f,1f-radius);
                    float peakA=(float)Math.exp(-((nx+0.28f)*(nx+0.28f)*9f
                            +(nz+0.10f)*(nz+0.10f)*5f));
                    float peakB=0.78f*(float)Math.exp(-((nx-0.30f)*(nx-0.30f)*11f
                            +(nz-0.18f)*(nz-0.18f)*6f));
                    float ridgeNoise=(float)Math.abs(Math.sin(nx*7.5f+nz*4.3f+seed*0.07f));
                    float profile=(float)Math.pow(edge,0.82f)
                            *(0.39f+0.76f*Math.max(peakA,peakB)+0.055f*ridgeNoise);
                    heights[row][col]=baseY+height*Math.max(0f,profile);
                }
            }
            for(int row=0;row<rows;row++)for(int col=0;col<columns;col++) {
                float x0=x-width*0.5f+width*col/columns;
                float x1=x-width*0.5f+width*(col+1)/columns;
                float z0=z-depth*0.5f+depth*row/rows;
                float z1=z-depth*0.5f+depth*(row+1)/rows;
                float h00=heights[row][col],h10=heights[row][col+1];
                float h11=heights[row+1][col+1],h01=heights[row+1][col];
                float shade=0.84f+((col*3+row*5+seed)%7)*0.035f;
                float avg=(h00+h01+h11)/3f;
                float rel=Math.max(0f,Math.min(1f,(avg-baseY)/height));
                float snow=(float)Math.max(0f,Math.min(1f,(rel-0.61f)/0.23f));
                float rockR=0.20f+rel*0.055f,rockG=0.20f+rel*0.075f,rockB=0.28f+rel*0.11f;
                float r=(rockR*(1f-snow)+0.78f*snow)*shade;
                float g=(rockG*(1f-snow)+0.82f*snow)*shade;
                float b=(rockB*(1f-snow)+0.94f*snow)*shade;
                colorTriangle(out,x0,h00,z0,x0,h01,z1,x1,h11,z1,r,g,b);
                avg=(h00+h11+h10)/3f;
                rel=Math.max(0f,Math.min(1f,(avg-baseY)/height));
                snow=(float)Math.max(0f,Math.min(1f,(rel-0.61f)/0.23f));
                shade=0.80f+((col*7+row*2+seed)%7)*0.036f;
                r=(rockR*(1f-snow)+0.80f*snow)*shade;
                g=(rockG*(1f-snow)+0.84f*snow)*shade;
                b=(rockB*(1f-snow)+0.96f*snow)*shade;
                colorTriangle(out,x0,h00,z0,x1,h11,z1,x1,h10,z0,r,g,b);
            }
        }

                private void mountain(List<Float> out,float x,float baseY,float z,
                              float width,float depth,float height,int seed) {
            final int sides=9,rings=4;
            float[][] px=new float[rings][sides],py=new float[rings][sides],pz=new float[rings][sides];
            float[] radius={1f,0.78f,0.53f,0.25f},rise={0f,0.27f,0.57f,0.84f};
            for(int ring=0;ring<rings;ring++)for(int i=0;i<sides;i++){
                float angle=(float)(Math.PI*2.0*i/sides);
                float jag=(float)Math.sin((seed+i*19+ring*7)*0.73f)*0.085f;
                px[ring][i]=x+(float)Math.cos(angle)*width*0.5f*radius[ring]*(1f+jag);
                pz[ring][i]=z+(float)Math.sin(angle)*depth*0.5f*radius[ring]*(1f-jag*0.72f);
                py[ring][i]=baseY+height*rise[ring]+(float)Math.sin(angle*2f+seed)*0.18f*rise[ring];
            }
            for(int ring=0;ring<rings-1;ring++)for(int i=0;i<sides;i++){
                int j=(i+1)%sides;
                float[][] q={{px[ring][i],py[ring][i],pz[ring][i]},
                        {px[ring][j],py[ring][j],pz[ring][j]},
                        {px[ring+1][j],py[ring+1][j],pz[ring+1][j]},
                        {px[ring+1][i],py[ring+1][i],pz[ring+1][i]}};
                float shade=0.84f+((i+seed)%5)*0.045f;
                float red=ring>=2?0.75f:0.23f+ring*0.055f;
                float green=ring>=2?0.78f:0.20f+ring*0.055f;
                float blue=ring>=2?0.89f:0.36f+ring*0.06f;
                colorTriangle(out,q[0][0],q[0][1],q[0][2],q[2][0],q[2][1],q[2][2],q[1][0],q[1][1],q[1][2],red*shade,green*shade,blue*shade);
                colorTriangle(out,q[0][0],q[0][1],q[0][2],q[3][0],q[3][1],q[3][2],q[2][0],q[2][1],q[2][2],red*shade*0.96f,green*shade*0.97f,blue*shade*1.02f);
            }
            float ax=x+(float)Math.sin(seed*0.37f)*width*0.025f;
            float az=z+(float)Math.cos(seed*0.29f)*depth*0.025f;
            for(int i=0;i<sides;i++){
                int j=(i+1)%sides;
                colorTriangle(out,px[rings-1][i],py[rings-1][i],pz[rings-1][i],
                        ax,baseY+height,az,px[rings-1][j],py[rings-1][j],pz[rings-1][j],0.90f,0.92f,0.98f);
            }
        }

        private void buildSun() {
            List<Float> data=new ArrayList<>();
            // Put the sun in front of the distant ridge line and add two translucent
            // atmospheric halos, so it reads as a glowing sun rather than a flat disc.
            float cx=-10.2f,cy=10.1f,cz=-38.5f;
            final int segments=72;
            float[] radii={8.4f,5.3f};
            float[] centers={0.12f,0.22f};
            float[] edges={0f,0.035f};
            for(int layer=0;layer<radii.length;layer++) {
                float radius=radii[layer];
                for(int i=0;i<segments;i++) {
                    float a0=(float)(Math.PI*2.0*i/segments);
                    float a1=(float)(Math.PI*2.0*(i+1)/segments);
                    float x0=cx+(float)Math.cos(a0)*radius;
                    float y0=cy+(float)Math.sin(a0)*radius;
                    float x1=cx+(float)Math.cos(a1)*radius;
                    float y1=cy+(float)Math.sin(a1)*radius;
                    colorTriangle(data,cx,cy,cz,x0,y0,cz,x1,y1,cz,
                            1f,0.55f,0.27f,centers[layer],
                            1f,0.46f,0.23f,edges[layer],
                            1f,0.46f,0.23f,edges[layer]);
                }
            }
            float radius=3.05f;
            for(int i=0;i<segments;i++) {
                float a0=(float)(Math.PI*2.0*i/segments);
                float a1=(float)(Math.PI*2.0*(i+1)/segments);
                float x0=cx+(float)Math.cos(a0)*radius;
                float y0=cy+(float)Math.sin(a0)*radius;
                float x1=cx+(float)Math.cos(a1)*radius;
                float y1=cy+(float)Math.sin(a1)*radius;
                colorTriangle(data,cx,cy,cz,x0,y0,cz,x1,y1,cz,
                        1f,0.88f,0.66f,1f,
                        1f,0.58f,0.32f,1f,
                        1f,0.58f,0.32f,1f);
            }
            sunBuffer=toBuffer(data);
            sunVertices=data.size()/10;
        }

                private void buildMenuBoard(List<Float> out,int index) {
            float x=STATION_POSITIONS[index][0];
            float y=STATION_POSITIONS[index][1];
            float z=STATION_POSITIONS[index][2];
            float yaw=STATION_YAWS[index];
            float[] accentsR={0.95f,0.70f,0.36f,0.22f};
            float[] accentsG={0.57f,0.36f,0.86f,0.66f};
            float[] accentsB={0.18f,0.98f,0.32f,0.96f};

            // Low, broad pedestal with layered stone and a thin colored light strip.
            boardCube(out,x,-1.07f,z,0f,0.16f,0f,3.05f,0.34f,1.82f,
                    yaw,0f,0.27f,0.28f,0.39f);
            boardCube(out,x,-1.07f,z,0f,0.43f,0f,2.72f,0.24f,1.58f,
                    yaw,0f,0.47f,0.45f,0.58f);
            boardCube(out,x,-1.07f,z,0f,0.57f,0.02f,2.78f,0.055f,1.62f,
                    yaw,0f,accentsR[index],accentsG[index],accentsB[index]);

            // Short stone uprights connect the small sign to the pedestal.
            for(int side=-1;side<=1;side+=2) {
                boardCube(out,x,-1.07f,z,side*0.92f,1.27f,-0.12f,0.20f,2.22f,0.26f,
                        yaw,0f,0.31f,0.30f,0.40f);
                boardCube(out,x,-1.07f,z,side*0.92f,2.38f,-0.12f,0.29f,0.20f,0.34f,
                        yaw,0f,0.70f,0.68f,0.78f);
            }

            // Wide landscape plaque: readable title, no oversized wall of list rows.
            boardCube(out,x,y,z,0f,0f,0f,2.78f,1.68f,0.26f,
                    yaw,STATION_PITCH,0.24f,0.25f,0.37f);
            boardCube(out,x,y,z,-1.34f,0f,0.02f,0.14f,1.62f,0.38f,
                    yaw,STATION_PITCH,0.48f,0.47f,0.58f);
            boardCube(out,x,y,z, 1.34f,0f,0.02f,0.14f,1.62f,0.38f,
                    yaw,STATION_PITCH,0.48f,0.47f,0.58f);
            boardCube(out,x,y,z,0f, 0.80f,0.02f,2.82f,0.14f,0.38f,
                    yaw,STATION_PITCH,0.60f,0.58f,0.70f);
            boardCube(out,x,y,z,0f,-0.80f,0.02f,2.82f,0.14f,0.38f,
                    yaw,STATION_PITCH,0.40f,0.39f,0.51f);
            boardCube(out,x,y,z,0f,-0.62f,0.205f,2.35f,0.045f,0.035f,
                    yaw,STATION_PITCH,accentsR[index],accentsG[index],accentsB[index]);

            // Small raised corner studs make the sign feel like a physical game object.
            for(int side=-1;side<=1;side+=2) {
                for(int top=-1;top<=1;top+=2) {
                    boardCube(out,x,y,z,side*1.28f,top*0.70f,0.23f,0.18f,0.18f,0.16f,
                            yaw,STATION_PITCH,0.82f,0.80f,0.91f);
                }
            }
            buildStationIcon(out,index);
        }

        private void buildStationIcon(List<Float> out,int index) {
            float x=STATION_POSITIONS[index][0];
            float y=STATION_POSITIONS[index][1];
            float z=STATION_POSITIONS[index][2];
            float yaw=STATION_YAWS[index];
            if(index==0) {
                // Mod station: a small iron anvil and a raised hammer.
                boardCube(out,x,y,z,0f,1.55f,0f,1.05f,0.20f,0.68f,yaw,0f,0.48f,0.50f,0.60f);
                boardCube(out,x,y,z,0f,1.83f,0f,0.48f,0.38f,0.42f,yaw,0f,0.66f,0.68f,0.77f);
                boardCube(out,x,y,z,0.38f,1.92f,0.02f,0.17f,0.62f,0.17f,yaw,0f,0.67f,0.45f,0.29f);
                boardCube(out,x,y,z,0.38f,2.25f,0.02f,0.58f,0.22f,0.32f,yaw,0f,0.72f,0.75f,0.83f);
            } else if(index==1) {
                // Shaders station: a faceted purple crystal cluster.
                boardCube(out,x,y,z,0f,1.83f,0f,0.66f,0.95f,0.66f,yaw,0f,0.55f,0.18f,0.92f);
                boardCube(out,x,y,z,-0.42f,1.62f,0.02f,0.30f,0.55f,0.30f,yaw,0f,0.77f,0.36f,1.00f);
                boardCube(out,x,y,z,0.40f,1.66f,-0.02f,0.30f,0.60f,0.30f,yaw,0f,0.42f,0.19f,0.77f);
                boardCube(out,x,y,z,0f,2.34f,0f,0.24f,0.32f,0.24f,yaw,0f,0.90f,0.71f,1.00f);
            } else if(index==2) {
                // Resource packs station: a grass-topped dirt cube.
                boardCube(out,x,y,z,0f,1.82f,0f,0.92f,0.88f,0.92f,yaw,0f,0.48f,0.29f,0.16f);
                boardCube(out,x,y,z,0f,2.27f,0f,0.96f,0.18f,0.96f,yaw,0f,0.25f,0.70f,0.25f);
                boardCube(out,x,y,z,-0.20f,2.39f,0.08f,0.35f,0.10f,0.30f,yaw,0f,0.38f,0.82f,0.31f);
            } else {
                // Worlds station: blue globe with blocky green land masses.
                boardCube(out,x,y,z,0f,1.85f,0f,0.96f,0.96f,0.96f,yaw,0f,0.12f,0.48f,0.88f);
                boardCube(out,x,y,z,-0.18f,2.10f,0.50f,0.36f,0.24f,0.08f,yaw,0f,0.27f,0.73f,0.30f);
                boardCube(out,x,y,z,0.25f,1.76f,0.50f,0.40f,0.30f,0.08f,yaw,0f,0.34f,0.80f,0.32f);
                boardCube(out,x,y,z,0.48f,1.98f,-0.12f,0.12f,0.28f,0.36f,yaw,0f,0.24f,0.68f,0.29f);
            }
        }

        /** Adds a cube in a tilted board's local coordinate system into the shared world VBO. */
        private void boardCube(List<Float> out,float anchorX,float anchorY,float anchorZ,
                               float localX,float localY,float localZ,float w,float h,float d,
                               float yawDegrees,float pitchDegrees,float r,float g,float b) {
            int start=out.size();
            cube(out,0f,0f,0f,w,h,d,r,g,b);
            double yaw=Math.toRadians(yawDegrees), pitch=Math.toRadians(pitchDegrees);
            float cy=(float)Math.cos(yaw), sy=(float)Math.sin(yaw);
            float cp=(float)Math.cos(pitch), sp=(float)Math.sin(pitch);
            for(int i=start;i<out.size();i+=6) {
                float lx=out.get(i)+localX;
                float ly=out.get(i+1)+localY;
                float lz=out.get(i+2)+localZ;
                float ry=ly*cp-lz*sp;
                float rz=ly*sp+lz*cp;
                float wx=lx*cy+rz*sy;
                float wz=-lx*sy+rz*cy;
                out.set(i,anchorX+wx);
                out.set(i+1,anchorY+ry);
                out.set(i+2,anchorZ+wz);
            }
        }

        private void buildEffects() {
            List<Float> data=new ArrayList<>();
            for(int i=0;i<64;i++) {
                float x=(float)Math.sin(i*8.17f)*6.8f;
                float y=-0.08f+(i%9)*0.24f;
                float z=-6.5f+(i%11)*0.62f;
                float size=0.035f+(i%4)*0.016f;
                cube(data,x,y,z,size,size,size,0.88f,0.97f,0.50f);
            }
            effectsBuffer=toBuffer(data);
            effectsVertices=data.size()/10;
        }

        private void buildShadows() {
            List<Float> data=new ArrayList<>();
            softShadow(data,-3.2f,terrainHeight(-3.2f,0.08f)+0.014f,0.08f,1.02f,0.68f);
            softShadow(data,-2.35f,terrainHeight(-2.35f,1.05f)+0.016f,1.05f,1.28f,0.48f);
            softShadow(data,0.62f,terrainHeight(0.62f,1.15f)+0.012f,1.15f,0.72f,1.65f);
            float[][] trees={{-5.7f,-1.09f,-1.3f},{5.1f,-1.09f,-2f},
                    {-8.8f,-1.09f,-5.5f},{9f,-1.09f,-6f},
                    {-14f,-1.09f,2.2f},{14.5f,-1.09f,2.8f},
                    {-16.5f,-1.09f,-9f},{16.5f,-1.09f,-10f}};
            for(float[] tree:trees) {
                float castX=tree[0]+1.12f,castZ=tree[2]+1.72f;
                softShadow(data,castX,terrainHeight(castX,castZ)+0.020f,
                        castZ,1.28f,2.35f);
                float trunkX=tree[0]+0.48f,trunkZ=tree[2]+0.72f;
                softShadow(data,trunkX,terrainHeight(trunkX,trunkZ)+0.018f,
                        trunkZ,0.34f,1.35f);
            }
            shadowBuffer=toBuffer(data);
            shadowVertices=data.size()/10;
        }

        private void softShadow(List<Float> out,float cx,float y,float cz,float rx,float rz) {
            final int segments=48;
            float centerY=Math.max(y,terrainHeight(cx,cz)+0.018f);
            for(int i=0;i<segments;i++){
                float a0=(float)(Math.PI*2.0*i/segments),a1=(float)(Math.PI*2.0*(i+1)/segments);
                float x0=cx+(float)Math.cos(a0)*rx,z0=cz+(float)Math.sin(a0)*rz;
                float x1=cx+(float)Math.cos(a1)*rx,z1=cz+(float)Math.sin(a1)*rz;
                // Conform every rim vertex to the actual terrain height. This prevents
                // the shadow from sinking into slopes or hovering above the valley floor.
                float y0=terrainHeight(x0,z0)+0.018f;
                float y1=terrainHeight(x1,z1)+0.018f;
                colorTriangle(out,cx,centerY,cz,x0,y0,z0,x1,y1,z1,
                        0.018f,0.022f,0.040f,0.29f,
                        0.018f,0.022f,0.040f,0f,
                        0.018f,0.022f,0.040f,0f);
            }
        }

        private void buildPanelBuffer() {
            // Compact two-sided title plaque: its back remains readable during a limited orbit.
            float[] v={
                -1.22f,-0.62f,0.145f,0f,1f, 1.22f,-0.62f,0.145f,1f,1f,
                 1.22f, 0.62f,0.145f,1f,0f,-1.22f,-0.62f,0.145f,0f,1f,
                 1.22f, 0.62f,0.145f,1f,0f,-1.22f, 0.62f,0.145f,0f,0f,
                 1.22f,-0.62f,-0.145f,0f,1f,-1.22f,-0.62f,-0.145f,1f,1f,
                -1.22f, 0.62f,-0.145f,1f,0f, 1.22f,-0.62f,-0.145f,0f,1f,
                -1.22f, 0.62f,-0.145f,1f,0f, 1.22f, 0.62f,-0.145f,0f,0f
            };
            ByteBuffer bytes=ByteBuffer.allocateDirect(v.length*4).order(ByteOrder.nativeOrder());
            panelBuffer=bytes.asFloatBuffer();
            panelBuffer.put(v).position(0);
            panelVertices=v.length/5;
        }

        private FloatBuffer toBuffer(List<Float> data) {
            float[] values=new float[data.size()];
            for(int i=0;i<data.size();i++) values[i]=data.get(i);
            ByteBuffer bytes=ByteBuffer.allocateDirect(values.length*4).order(ByteOrder.nativeOrder());
            FloatBuffer result=bytes.asFloatBuffer();
            result.put(values).position(0);
            return result;
        }

        private void voxelTree(List<Float> out,float x,float y,float z,float s,
                               float leafR,float leafG,float leafB) {
            // Square trunk and short branches remain visible through the block canopy.
            cube(out,x,y+0.52f*s,z,0.20f*s,1.04f*s,0.20f*s,0.34f,0.22f,0.13f);
            cube(out,x-0.28f*s,y+0.82f*s,z,0.62f*s,0.16f*s,0.18f*s,0.34f,0.22f,0.13f);
            cube(out,x+0.24f*s,y+1.02f*s,z+0.12f*s,0.18f*s,0.16f*s,0.58f*s,0.34f,0.22f,0.13f);

            // Three stepped, irregular voxel layers create a dense rounded crown like the reference.
            final int[] radii = {2, 3, 2};
            final float[] heights = {0.86f, 1.18f, 1.50f};
            final float spacing = 0.48f * s;
            final float block = 0.53f * s;
            for (int layer=0; layer<3; layer++) {
                int radius = radii[layer];
                for (int ix=-radius; ix<=radius; ix++) {
                    for (int iz=-radius; iz<=radius; iz++) {
                        float ellipse = ix*ix + iz*iz*1.10f;
                        if (ellipse > radius*radius + 0.75f) continue;
                        // Leave a few gaps to make the foliage silhouette less like one solid cube.
                        int hash = Math.abs(ix*17 + iz*11 + layer*7);
                        if (hash % 13 == 0) continue;
                        float shade = 0.86f + (hash % 5) * 0.045f;
                        float px = x + ix*spacing + ((layer + iz) % 2) * 0.08f*s;
                        float pz = z + iz*spacing;
                        cube(out,px,y+heights[layer]*s,pz,block,block,block,
                                Math.min(1f,leafR*shade),Math.min(1f,leafG*shade),
                                Math.min(1f,leafB*shade));
                    }
                }
            }
            // A small crown block breaks the top silhouette into a natural voxel shape.
            cube(out,x+0.12f*s,y+1.83f*s,z-0.05f*s,0.62f*s,0.48f*s,0.62f*s,
                    Math.min(1f,leafR*1.16f),Math.min(1f,leafG*1.12f),
                    Math.min(1f,leafB*1.16f));
        }

        private void pillar(List<Float> out,float x,float y,float z,float s) {
            cube(out,x,y+0.58f*s,z,0.34f*s,1.18f*s,0.34f*s,0.36f,0.34f,0.42f);
            cube(out,x,y+1.22f*s,z,0.58f*s,0.16f*s,0.58f*s,0.49f,0.44f,0.49f);
            cube(out,x,y+0.08f*s,z,0.55f*s,0.16f*s,0.55f*s,0.46f,0.43f,0.47f);
        }

        private void flower(List<Float> out,float x,float y,float z,float r,float g,float b) {
            cube(out,x,y+0.13f,z,0.035f,0.23f,0.035f,0.16f,0.56f,0.19f);
            cube(out,x,y+0.26f,z,0.13f,0.10f,0.13f,r,g,b);
        }

        private void lantern(List<Float> out,float x,float y,float z) {
            cube(out,x,y+0.34f,z,0.09f,0.70f,0.09f,0.30f,0.24f,0.16f);
            cube(out,x,y+0.76f,z,0.28f,0.24f,0.28f,1.00f,0.60f,0.22f);
            cube(out,x,y+0.91f,z,0.34f,0.07f,0.34f,0.46f,0.31f,0.20f);
        }

        private void voxelMountain(List<Float> out,float x,float baseY,float z,
                                   float width,int levels,float r,float g,float b,
                                   float snowR,float snowG,float snowB) {
            float layerH = 0.48f;
            float stepW = width / (levels * 2.0f + 1.0f);
            for (int row = 0; row < levels; row++) {
                int columns = levels * 2 + 1 - row * 2;
                float y = baseY + row * layerH + layerH * 0.5f;
                for (int col = 0; col < columns; col++) {
                    float px = x + (col - (columns - 1) * 0.5f) * stepW;
                    float shade = 0.92f + (col % 3) * 0.035f;
                    cube(out,px,y,z,stepW * 1.04f,layerH * 1.05f,0.72f,
                            Math.min(1f,r*shade),Math.min(1f,g*shade),Math.min(1f,b*shade));
                    if (row >= levels - 2) {
                        float capH = row == levels - 1 ? 0.10f : 0.07f;
                        cube(out,px,y + layerH * 0.49f,z + 0.015f,
                                stepW * 1.01f,capH,0.73f,snowR,snowG,snowB);
                    }
                }
            }
        }

        private void colorTriangle(List<Float> out,float x0,float y0,float z0,
                                   float x1,float y1,float z1,float x2,float y2,float z2,
                                   float r,float g,float b) {
            colorTriangle(out,x0,y0,z0,x1,y1,z1,x2,y2,z2,
                    r,g,b,1f,r,g,b,1f,r,g,b,1f);
        }

        private void colorTriangle(List<Float> out,float x0,float y0,float z0,
                                   float x1,float y1,float z1,float x2,float y2,float z2,
                                   float r0,float g0,float b0,float a0,
                                   float r1,float g1,float b1,float a1,
                                   float r2,float g2,float b2,float a2) {
            float ux=x1-x0,uy=y1-y0,uz=z1-z0,vx=x2-x0,vy=y2-y0,vz=z2-z0;
            float nx=uy*vz-uz*vy,ny=uz*vx-ux*vz,nz=ux*vy-uy*vx;
            float length=(float)Math.sqrt(nx*nx+ny*ny+nz*nz);
            if(length>0.00001f){nx/=length;ny/=length;nz/=length;}else{nx=0f;ny=1f;nz=0f;}
            colorVertex(out,x0,y0,z0,r0,g0,b0,a0,nx,ny,nz);
            colorVertex(out,x1,y1,z1,r1,g1,b1,a1,nx,ny,nz);
            colorVertex(out,x2,y2,z2,r2,g2,b2,a2,nx,ny,nz);
        }

        private void cube(List<Float> out,float cx,float cy,float cz,float w,float h,float d,
                          float r,float g,float b) {
            float x0=cx-w/2f,x1=cx+w/2f,y0=cy-h/2f,y1=cy+h/2f,z0=cz-d/2f,z1=cz+d/2f;
            colorQuad(out,x0,y0,z1,x1,y0,z1,x1,y1,z1,x0,y1,z1,r*1.08f,g*1.08f,b*1.08f);
            colorQuad(out,x1,y0,z0,x0,y0,z0,x0,y1,z0,x1,y1,z0,r*0.55f,g*0.55f,b*0.55f);
            colorQuad(out,x0,y0,z0,x0,y0,z1,x0,y1,z1,x0,y1,z0,r*0.72f,g*0.72f,b*0.72f);
            colorQuad(out,x1,y0,z1,x1,y0,z0,x1,y1,z0,x1,y1,z1,r*0.82f,g*0.82f,b*0.82f);
            colorQuad(out,x0,y1,z1,x1,y1,z1,x1,y1,z0,x0,y1,z0,r*1.28f,g*1.28f,b*1.28f);
            colorQuad(out,x0,y0,z0,x1,y0,z0,x1,y0,z1,x0,y0,z1,r*0.42f,g*0.42f,b*0.42f);
        }

        private void colorQuad(List<Float> out,float x0,float y0,float z0,float x1,float y1,float z1,
                               float x2,float y2,float z2,float x3,float y3,float z3,
                               float r,float g,float b) {
            colorTriangle(out,x0,y0,z0,x1,y1,z1,x2,y2,z2,r,g,b);
            colorTriangle(out,x0,y0,z0,x2,y2,z2,x3,y3,z3,r,g,b);
        }

        private void colorVertex(List<Float> out,float x,float y,float z,float r,float g,float b) {
            colorVertex(out,x,y,z,r,g,b,1f,0f,1f,0f);
        }

        private void colorVertex(List<Float> out,float x,float y,float z,
                                 float r,float g,float b,float alpha,float nx,float ny,float nz) {
            out.add(x);out.add(y);out.add(z);
            out.add(Math.max(0f,Math.min(1f,r)));
            out.add(Math.max(0f,Math.min(1f,g)));
            out.add(Math.max(0f,Math.min(1f,b)));
            out.add(Math.max(0f,Math.min(1f,alpha)));
            out.add(nx);out.add(ny);out.add(nz);
        }

        private void drawWorld() {
            if(worldBuffer==null||worldVertices<=0)return;
            GLES20.glDisable(GLES20.GL_CULL_FACE);
            drawColorBufferRaw(worldBuffer,worldVertices,1f);
            GLES20.glEnable(GLES20.GL_CULL_FACE);
        }
        private void drawEffects(){drawColorBufferRaw(effectsBuffer,effectsVertices,0f);}
        private void drawShadows(){
            if(shadowBuffer==null||shadowVertices<=0)return;
            GLES20.glDepthMask(false);
            GLES20.glDisable(GLES20.GL_CULL_FACE);
            drawColorBufferRaw(shadowBuffer,shadowVertices,0f);
            GLES20.glEnable(GLES20.GL_CULL_FACE);
            GLES20.glDepthMask(true);
        }
        private void drawColorBufferRaw(FloatBuffer source,int count,float lightEnabled){
            drawColorBufferRaw(source,count,lightEnabled,worldMvp);
        }

        private void drawColorBufferRaw(FloatBuffer source,int count,float lightEnabled,float[] transform){
            if(source==null||count<=0)return;
            GLES20.glUseProgram(colorProgram);
            GLES20.glUniformMatrix4fv(colorMvpHandle,1,false,transform,0);
            GLES20.glUniform1f(colorLightHandle,lightEnabled);
            source.position(0);
            GLES20.glEnableVertexAttribArray(colorPosHandle);
            GLES20.glEnableVertexAttribArray(colorHandle);
            GLES20.glEnableVertexAttribArray(colorNormalHandle);
            GLES20.glVertexAttribPointer(colorPosHandle,3,GLES20.GL_FLOAT,false,40,source);
            source.position(3);
            GLES20.glVertexAttribPointer(colorHandle,4,GLES20.GL_FLOAT,false,40,source);
            source.position(7);
            GLES20.glVertexAttribPointer(colorNormalHandle,3,GLES20.GL_FLOAT,false,40,source);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES,0,count);
            GLES20.glDisableVertexAttribArray(colorPosHandle);
            GLES20.glDisableVertexAttribArray(colorHandle);
            GLES20.glDisableVertexAttribArray(colorNormalHandle);
        }

        private void drawPanels() {
            if (panelBuffer == null || panelVertices <= 0) return;
            Bitmap[] images = stationBitmaps;
            boolean uploadTextures = stationTexturesDirty;
            for (int i = 0; i < 4; i++) {
                Bitmap image = images != null ? images[i] : null;
                if (image != null && !image.isRecycled() && uploadTextures) {
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, stationTextureIds[i]);
                    GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, image, 0);
                }
                if (image == null || image.isRecycled() || stationTextureIds[i] == 0) continue;
                Matrix.setIdentityM(model, 0);
                Matrix.translateM(model, 0, STATION_POSITIONS[i][0],
                        STATION_POSITIONS[i][1], STATION_POSITIONS[i][2]);
                Matrix.rotateM(model, 0, STATION_YAWS[i], 0f, 1f, 0f);
                Matrix.rotateM(model, 0, STATION_PITCH, 1f, 0f, 0f);
                Matrix.translateM(model, 0, 0f, 0f, 0.145f);
                Matrix.multiplyMM(panelModel, 0, worldModel, 0, model, 0);
                Matrix.multiplyMM(mvp, 0, vp, 0, panelModel, 0);
                GLES20.glUseProgram(program);
                GLES20.glUniformMatrix4fv(mvpHandle, 1, false, mvp, 0);
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, stationTextureIds[i]);
                GLES20.glUniform1i(samplerHandle, 0);
                panelBuffer.position(0);
                GLES20.glEnableVertexAttribArray(posHandle);
                GLES20.glEnableVertexAttribArray(uvHandle);
                GLES20.glVertexAttribPointer(posHandle, 3, GLES20.GL_FLOAT, false, 20, panelBuffer);
                panelBuffer.position(3);
                GLES20.glVertexAttribPointer(uvHandle, 2, GLES20.GL_FLOAT, false, 20, panelBuffer);
                // Front and reverse-facing back are both in this mesh.
                GLES20.glDisable(GLES20.GL_CULL_FACE);
                GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, panelVertices);
                GLES20.glEnable(GLES20.GL_CULL_FACE);
                GLES20.glDisableVertexAttribArray(posHandle);
                GLES20.glDisableVertexAttribArray(uvHandle);
            }
            if (uploadTextures) stationTexturesDirty = false;
        }

        private boolean hasTransparentColumn(Bitmap image, int x, int y, int height) {
            if (image == null || image.isRecycled() || x < 0 || x >= image.getWidth()
                    || y < 0 || y + height > image.getHeight()) return false;
            for (int row = y; row < y + height; row++) {
                if (((image.getPixel(x, row) >>> 24) & 0xff) != 0) return false;
            }
            return true;
        }

        private Face[] armFaces(boolean left, boolean slim, boolean overlay) {
            if (!left) {
                int y = overlay ? 36 : 20;
                int top = overlay ? 32 : 16;
                if (slim) return new Face[] {
                    new Face(44,y,3,12),new Face(51,y,3,12),new Face(47,y,4,12),
                    new Face(40,y,4,12),new Face(44,top,3,4),new Face(47,top,3,4)
                };
                return new Face[] {
                    new Face(44,y,4,12),new Face(52,y,4,12),new Face(48,y,4,12),
                    new Face(40,y,4,12),new Face(44,top,4,4),new Face(48,top,4,4)
                };
            }
            if (overlay) return leftArmOverlayFaces(slim);
            if (slim) return new Face[] {
                new Face(36,52,3,12),new Face(43,52,3,12),new Face(39,52,4,12),
                new Face(32,52,4,12),new Face(36,48,3,4),new Face(39,48,3,4)
            };
            return new Face[] {
                new Face(36,52,4,12),new Face(44,52,4,12),new Face(40,52,4,12),
                new Face(32,52,4,12),new Face(36,48,4,4),new Face(40,48,4,4)
            };
        }

        private Face[] leftArmOverlayFaces(boolean slim) {
            if (slim) return new Face[] {
                new Face(52,52,3,12),new Face(59,52,3,12),new Face(55,52,4,12),
                new Face(48,52,4,12),new Face(52,48,3,4),new Face(55,48,3,4)
            };
            return new Face[] {
                new Face(52,52,4,12),new Face(60,52,4,12),new Face(56,52,4,12),
                new Face(48,52,4,12),new Face(52,48,4,4),new Face(56,48,4,4)
            };
        }

        private void box(List<Float> out,float cx,float cy,float cz,float w,float h,float d,
                         Face front,Face back,Face left,Face right,Face top,Face bottom,int tw,int th) {
            float x0=cx-w/2f,x1=cx+w/2f,y0=cy-h/2f,y1=cy+h/2f,z0=cz-d/2f,z1=cz+d/2f;
            quad(out,new float[][]{{x0,y0,z1},{x1,y0,z1},{x1,y1,z1},{x0,y1,z1}},front,tw,th);
            quad(out,new float[][]{{x1,y0,z0},{x0,y0,z0},{x0,y1,z0},{x1,y1,z0}},back,tw,th);
            quad(out,new float[][]{{x0,y0,z0},{x0,y0,z1},{x0,y1,z1},{x0,y1,z0}},left,tw,th);
            quad(out,new float[][]{{x1,y0,z1},{x1,y0,z0},{x1,y1,z0},{x1,y1,z1}},right,tw,th);
            quad(out,new float[][]{{x0,y1,z1},{x1,y1,z1},{x1,y1,z0},{x0,y1,z0}},top,tw,th);
            quad(out,new float[][]{{x0,y0,z0},{x1,y0,z0},{x1,y0,z1},{x0,y0,z1}},bottom,tw,th);
        }

        private void quad(List<Float> out,float[][] p,Face f,int tw,int th) {
            float u0=f.x/tw,u1=(f.x+f.w)/tw,v0=f.y/th,v1=(f.y+f.h)/th;
            vertex(out,p[0],u0,v1); vertex(out,p[1],u1,v1); vertex(out,p[2],u1,v0);
            vertex(out,p[0],u0,v1); vertex(out,p[2],u1,v0); vertex(out,p[3],u0,v0);
        }
        private void vertex(List<Float> out,float[] p,float u,float v) {
            out.add(p[0]);out.add(p[1]);out.add(p[2]);out.add(u);out.add(v);
        }
        private int shader(int type,String source) {
            int id=GLES20.glCreateShader(type); GLES20.glShaderSource(id,source); GLES20.glCompileShader(id);
            int[] status=new int[1]; GLES20.glGetShaderiv(id,GLES20.GL_COMPILE_STATUS,status,0);
            if(status[0]==0){String log=GLES20.glGetShaderInfoLog(id);GLES20.glDeleteShader(id);throw new IllegalStateException(log);}
            return id;
        }
        private int program(String vertex,String fragment) {
            int vs=shader(GLES20.GL_VERTEX_SHADER,vertex),fs=shader(GLES20.GL_FRAGMENT_SHADER,fragment);
            int id=GLES20.glCreateProgram();GLES20.glAttachShader(id,vs);GLES20.glAttachShader(id,fs);GLES20.glLinkProgram(id);
            int[] status=new int[1];GLES20.glGetProgramiv(id,GLES20.GL_LINK_STATUS,status,0);
            if(status[0]==0){String log=GLES20.glGetProgramInfoLog(id);GLES20.glDeleteProgram(id);throw new IllegalStateException(log);}
            GLES20.glDeleteShader(vs);GLES20.glDeleteShader(fs);return id;
        }
    }
}