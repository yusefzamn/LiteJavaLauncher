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
    private OnStationClickListener stationClickListener;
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

            renderer.rotate(dx, dy, touchStartedOnCharacter);
            renderer.setInertia(filteredVelocityX, filteredVelocityY,
                    touchStartedOnCharacter);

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
            } else {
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
                "uniform mat4 uMvp; attribute vec3 aPosition; attribute vec3 aColor; "
                + "varying vec3 vColor; void main(){vColor=aColor;gl_Position=uMvp*vec4(aPosition,1.0);}";
        private static final String COLOR_FS =
                "precision mediump float; varying vec3 vColor; "
                + "void main(){gl_FragColor=vec4(vColor,1.0);}";
        private volatile Bitmap bitmap;
        private volatile boolean cape;
        private volatile float cameraAzimuth = 0f, cameraElevation = 0.18f;
        private volatile float cameraZoom = 1f, baseCameraDistance = 15f;
        private volatile float playerYaw = 0f, pitch = 0f;
        private volatile boolean effectsEnabled = true, shadowsEnabled = false;
        private volatile Bitmap[] stationBitmaps = new Bitmap[4];
        private volatile boolean stationTexturesDirty = true;
        private Bitmap uploaded;
        private int texture, program, posHandle, uvHandle, mvpHandle, samplerHandle, vertices;
        private final int[] stationTextureIds = new int[4];
        private int colorProgram, colorPosHandle, colorHandle, colorMvpHandle;
        private FloatBuffer buffer, worldBuffer, skyBuffer, panelBuffer, effectsBuffer, shadowBuffer;
        private int worldVertices, skyVertices, panelVertices, effectsVertices, shadowVertices;
        private long lastFrameNs;
        private float cameraVelocityAzimuth, cameraVelocityElevation;
        private float playerInertiaYaw, idleTime;
        private static final float CAMERA_DRAG_X = 0.0048f;
        private static final float CAMERA_DRAG_Y = 0.0036f;
        private static final float CAMERA_MIN_ELEVATION = 0.045f;
        private static final float CAMERA_MAX_ELEVATION = 0.92f;
        private static final float CAMERA_DAMPING = 0.025f;
        private int slowFrameCount;
        private final float[] worldModel=new float[16], worldMvp=new float[16];
        private final float[] projection=new float[16], view=new float[16],
                model=new float[16], panelModel=new float[16], vp=new float[16], mvp=new float[16];
        // Stations are staged to either side of the player, never in front of the pedestal.
        // Positions, yaw and board pitch follow the supplied Three.js lobby coordinates.
        private static final float[][] STATION_POSITIONS = {
            {-7.5f, 2.03f, 1.0f}, {-4.0f, 2.03f, -0.6f},
            { 4.0f, 2.03f, -0.6f}, { 7.5f, 2.03f, 1.0f}
        };
        private static final float[] STATION_YAWS = {21.5f, 11.5f, -11.5f, -21.5f};
        private static final float STATION_PITCH = -17f;

        PreviewRenderer(Bitmap image, boolean isCape) { bitmap=image; cape=isCape; }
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
                playerYaw += dx;
                pitch = Math.max(-10f, Math.min(10f, pitch + dy * 0.18f));
            } else {
                worldYaw += dx;
                worldPitch = Math.max(-2.5f, Math.min(2.5f, worldPitch + dy * 0.07f));
            }
        }
        void setInertia(float velocity, boolean player) {
            if (player) playerInertiaYaw = Math.max(-720f, Math.min(720f, velocity));
            else worldInertiaYaw = Math.max(-720f, Math.min(720f, velocity));
        }
        void zoom(float factor) { zoom = Math.max(0.88f, Math.min(1.15f, zoom * factor)); }

        void rotate(float dx, float dy, boolean player) {
            if (player) {
                playerYaw += dx * 0.75f;
                pitch = Math.max(-10f, Math.min(10f, pitch + dy * 0.16f));
            } else {
                // Orbit the camera around the scene target; do not rotate the world geometry.
                cameraAzimuth -= dx * CAMERA_DRAG_X;
                cameraElevation = clamp(cameraElevation - dy * CAMERA_DRAG_Y,
                        CAMERA_MIN_ELEVATION, CAMERA_MAX_ELEVATION);
            }
        }

        void setInertia(float velocityX, float velocityY, boolean player) {
            if (player) {
                playerInertiaYaw = clamp(velocityX * 0.75f, -180f, 180f);
            } else {
                // Keep release momentum small and bounded to prevent the lobby from spinning away.
                cameraVelocityAzimuth = clamp(-velocityX * CAMERA_DRAG_X, -0.85f, 0.85f);
                cameraVelocityElevation = clamp(-velocityY * CAMERA_DRAG_Y, -0.48f, 0.48f);
            }
        }

        void stopInertia() {
            cameraVelocityAzimuth = 0f;
            cameraVelocityElevation = 0f;
            playerInertiaYaw = 0f;
        }

        void zoom(float factor) {
            if (Float.isNaN(factor) || Float.isInfinite(factor) || factor <= 0f) return;
            // Pinch changes camera distance, not the size of the player model.
            cameraZoom = clamp(cameraZoom * factor, 0.80f, 1.28f);
        }

        private static float clamp(float value, float minimum, float maximum) {
            return Math.max(minimum, Math.min(maximum, value));
        }

        private void updateCameraView() {
            float distance = baseCameraDistance / cameraZoom;
            float horizontal = (float) Math.cos(cameraElevation) * distance;
            float cameraX = horizontal * (float) Math.sin(cameraAzimuth);
            float cameraY = 1.73f + distance * (float) Math.sin(cameraElevation);
            float cameraZ = horizontal * (float) Math.cos(cameraAzimuth);
            Matrix.setLookAtM(view, 0,
                    cameraX, cameraY, cameraZ,
                    0f, 1.73f, 0f,
                    0f, 1f, 0f);
        }

        boolean hitCharacter(float x, float y, int width, int height) {
            if (width <= 0 || height <= 0) return false;
            float[] vpLocal = new float[16], avatarModel = new float[16], wvp = new float[16];
            float[] point = new float[4], clip = new float[4];
            Matrix.multiplyMM(vpLocal, 0, projection, 0, view, 0);

            // Match the avatar's exact model transform so its visible bounds receive the drag.
            Matrix.setIdentityM(avatarModel, 0);
            Matrix.translateM(avatarModel, 0, 0f, 0.97f, 0f);
            Matrix.rotateM(avatarModel, 0, pitch, 1f, 0f, 0f);
            Matrix.rotateM(avatarModel, 0, playerYaw, 0f, 1f, 0f);
            Matrix.scaleM(avatarModel, 0, 1.50f, 1.50f, 1.50f);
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
                final float[] xs = {-1.475f, 1.475f};
                final float[] ys = {-2.19f, 2.19f};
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
            buffer = null; worldBuffer = null; skyBuffer = null; panelBuffer = null;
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
            colorMvpHandle=GLES20.glGetUniformLocation(colorProgram,"uMvp");
            buildWorld();
            buildSky();
            buildEffects();
            buildShadows();
            buildPanelBuffer();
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
            Matrix.perspectiveM(projection, 0, 42f, aspect, 0.1f, 120f);
            // Same perspective framing as the reference: wider devices keep the four outer boards visible.
            baseCameraDistance = Math.max(15f, 24f / Math.max(0.45f, aspect));
            updateCameraView();
        }

        @Override public void onDrawFrame(GL10 gl) {
            long now = android.os.SystemClock.elapsedRealtimeNanos();
            if (lastFrameNs != 0L && now - lastFrameNs < 33_333_333L) return;
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
            float dt = lastFrameNs == 0L ? 0.033f
                    : Math.min(0.08f, (now - lastFrameNs) / 1_000_000_000f);
            lastFrameNs = now;
            idleTime += dt;
            if (dt > 0.048f) slowFrameCount = Math.min(12, slowFrameCount + 1);
            else slowFrameCount = Math.max(0, slowFrameCount - 1);
            cameraAzimuth += cameraVelocityAzimuth * dt;
            cameraElevation = clamp(cameraElevation + cameraVelocityElevation * dt,
                    CAMERA_MIN_ELEVATION, CAMERA_MAX_ELEVATION);
            playerYaw += playerInertiaYaw * dt;

            float damping = (float) Math.pow(CAMERA_DAMPING, dt);
            cameraVelocityAzimuth *= damping;
            cameraVelocityElevation *= damping;
            playerInertiaYaw *= damping;
            if (Math.abs(cameraVelocityAzimuth) < 0.0025f) cameraVelocityAzimuth = 0f;
            if (Math.abs(cameraVelocityElevation) < 0.0025f) cameraVelocityElevation = 0f;
            if (Math.abs(playerInertiaYaw) < 0.45f) playerInertiaYaw = 0f;

            if (cameraAzimuth > Math.PI) cameraAzimuth -= (float) (Math.PI * 2.0);
            else if (cameraAzimuth < -Math.PI) cameraAzimuth += (float) (Math.PI * 2.0);
            updateCameraView();

            Matrix.setIdentityM(worldModel, 0);
            Matrix.multiplyMM(vp, 0, projection, 0, view, 0);
            Matrix.multiplyMM(worldMvp, 0, vp, 0, worldModel, 0);
            drawSky();
            drawWorld();
            if (effectsEnabled && slowFrameCount < 4) drawEffects();
            if (shadowsEnabled && slowFrameCount < 6) drawShadows();
            drawPanels();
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
            Matrix.translateM(model, 0, 0f,
                    0.97f + 0.012f * (float) Math.sin(idleTime * 1.15f), 0f);
            Matrix.rotateM(model, 0, pitch, 1f, 0f, 0f);
            Matrix.rotateM(model, 0, playerYaw, 0f, 1f, 0f);
            Matrix.scaleM(model, 0, 1.50f, 1.50f, 1.50f);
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
            skyVertices = data.size() / 6;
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
            GLES20.glUseProgram(colorProgram);
            float[] identity = new float[16];
            Matrix.setIdentityM(identity, 0);
            GLES20.glUniformMatrix4fv(colorMvpHandle, 1, false, identity, 0);
            skyBuffer.position(0);
            GLES20.glEnableVertexAttribArray(colorPosHandle);
            GLES20.glEnableVertexAttribArray(colorHandle);
            GLES20.glVertexAttribPointer(colorPosHandle, 3, GLES20.GL_FLOAT, false, 24, skyBuffer);
            skyBuffer.position(3);
            GLES20.glVertexAttribPointer(colorHandle, 3, GLES20.GL_FLOAT, false, 24, skyBuffer);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, skyVertices);
            GLES20.glDisableVertexAttribArray(colorPosHandle);
            GLES20.glDisableVertexAttribArray(colorHandle);
            GLES20.glDepthMask(true);
            GLES20.glEnable(GLES20.GL_DEPTH_TEST);
            GLES20.glEnable(GLES20.GL_CULL_FACE);
        }

        private void buildWorld() {
            List<Float> data = new ArrayList<>();

            // Three separate depths of stepped voxel mountains with snow-covered crowns.
            voxelMountain(data,-4.15f,-1.05f,-10.5f,4.0f,8,0.28f,0.20f,0.46f,0.91f,0.91f,0.99f);
            voxelMountain(data, 0.10f,-1.05f,-10.8f,3.5f,8,0.29f,0.19f,0.45f,0.95f,0.92f,1.00f);
            voxelMountain(data, 4.10f,-1.05f,-10.4f,3.8f,8,0.25f,0.18f,0.43f,0.91f,0.92f,0.99f);
            voxelMountain(data,-3.75f,-1.05f,-8.25f,3.5f,7,0.39f,0.22f,0.50f,0.97f,0.93f,1.00f);
            voxelMountain(data, 0.25f,-1.05f,-8.05f,3.9f,7,0.42f,0.20f,0.50f,0.98f,0.94f,1.00f);
            voxelMountain(data, 3.90f,-1.05f,-8.30f,3.4f,7,0.34f,0.20f,0.48f,0.96f,0.94f,1.00f);
            voxelMountain(data,-3.75f,-1.05f,-6.45f,2.8f,6,0.30f,0.20f,0.43f,0.96f,0.94f,1.00f);
            voxelMountain(data, 3.85f,-1.05f,-6.55f,2.8f,6,0.35f,0.20f,0.44f,0.97f,0.95f,1.00f);

            // Square orange sun, kept clear of the central mountain peaks.
            cube(data,0.65f,2.10f,-11.35f,1.02f,1.02f,0.09f,1.00f,0.60f,0.42f);
            cube(data,0.65f,2.10f,-11.28f,0.80f,0.80f,0.06f,1.00f,0.78f,0.53f);

            // Keep a backing ground plane, then tile the visible plaza with individual voxel blocks.
            cube(data,0f,-1.18f,1.5f,30.0f,0.22f,18.0f,0.13f,0.34f,0.17f);
            for (int gx=-14; gx<=14; gx++) {
                for (int gz=-7; gz<=10; gz++) {
                    boolean stonePath = Math.abs(gx)<=2
                            || (gz>-2 && gz<2 && Math.abs(gx)<9);
                    int shade = Math.abs(gx*13 + gz*7) % 3;
                    float gr = stonePath ? 0.39f + shade*0.025f : 0.12f + shade*0.025f;
                    float gg = stonePath ? 0.38f + shade*0.025f : 0.32f + shade*0.035f;
                    float gb = stonePath ? 0.43f + shade*0.025f : 0.16f + shade*0.025f;
                    cube(data,gx,-1.145f,gz,0.98f,0.16f,0.98f,gr,gg,gb);
                }
            }
            cube(data,-3.8f,-1.065f,-1.85f,2.7f,0.28f,2.6f,0.17f,0.39f,0.19f);
            cube(data,3.9f,-1.065f,-2.15f,2.7f,0.28f,2.8f,0.16f,0.38f,0.18f);
            cube(data,2.25f,-0.82f,-2.65f,3.8f,0.12f,2.5f,0.16f,0.53f,0.73f);
            cube(data,2.25f,-0.75f,-2.65f,3.15f,0.035f,2.1f,0.27f,0.72f,0.83f);

            // Waterfall and terraced stone bank.
            cube(data,3.32f,-0.04f,-2.88f,0.30f,1.58f,0.14f,0.34f,0.78f,0.90f);
            cube(data,3.26f,-0.74f,-2.77f,0.44f,0.08f,0.36f,0.57f,0.88f,0.92f);
            cube(data,3.75f,-0.22f,-2.96f,0.95f,0.62f,0.68f,0.31f,0.31f,0.40f);

            // Central luminous pedestal; avatar is raised so feet rest on its surface.
            // Two broad stone steps bring the podium top to 0.6 units above the plaza.
            cube(data,0f,-0.915f,0.12f,4.0f,0.30f,3.0f,0.19f,0.25f,0.34f);
            cube(data,0f,-0.615f,0.12f,3.3f,0.30f,2.45f,0.38f,0.48f,0.56f);
            cube(data,0f,-0.485f,0.12f,2.55f,0.04f,1.90f,0.73f,0.76f,0.62f);

            // Glowing violet portal at the right edge of the distant plaza.
            // Portal posts and energy field begin at the same level as the tiled ground.
            cube(data,9.0f,1.935f,-5.05f,1.0f,6.0f,0.30f,0.29f,0.24f,0.38f);
            cube(data,13.0f,1.935f,-5.05f,1.0f,6.0f,0.30f,0.29f,0.24f,0.38f);
            cube(data,11.0f,4.435f,-5.05f,5.0f,1.0f,0.30f,0.43f,0.36f,0.56f);
            cube(data,11.0f,1.685f,-4.90f,3.0f,5.5f,0.045f,0.68f,0.35f,0.96f);

            // Layered voxel trees alternate natural green and blossom-pink foliage like the reference.
            voxelTree(data,-4.25f,-1.065f,-0.95f,1.05f,0.16f,0.43f,0.20f);
            voxelTree(data,4.35f,-1.065f,-0.95f,1.10f,0.16f,0.43f,0.20f);
            voxelTree(data,-4.65f,-1.065f,-3.05f,0.88f,0.62f,0.27f,0.47f);
            voxelTree(data,4.55f,-1.065f,-3.40f,0.92f,0.62f,0.27f,0.47f);
            voxelTree(data,-1.95f,-1.065f,-4.45f,0.78f,0.20f,0.49f,0.23f);
            voxelTree(data,1.85f,-1.065f,-4.65f,0.86f,0.20f,0.49f,0.23f);
            voxelTree(data,-12.0f,-1.065f,-3.0f,1.35f,0.16f,0.43f,0.20f);
            voxelTree(data,-9.0f,-1.065f,-7.0f,1.05f,0.62f,0.27f,0.47f);
            voxelTree(data,13.0f,-1.065f,4.0f,1.05f,0.62f,0.27f,0.47f);
            voxelTree(data,14.0f,-1.065f,-6.0f,1.15f,0.16f,0.43f,0.20f);
            voxelTree(data,-13.0f,-1.065f,5.0f,1.10f,0.62f,0.27f,0.47f);
            voxelTree(data,-16.0f,-1.065f,-7.0f,1.35f,0.20f,0.49f,0.23f);

            // Weathered stone pillars, flowers and path stones.
            pillar(data,-4.85f,-1.065f,0.50f,0.80f);
            pillar(data,4.88f,-1.065f,0.28f,0.92f);
            pillar(data,-4.15f,-1.065f,-4.05f,0.66f);
            pillar(data,4.18f,-1.065f,-4.20f,0.72f);
            flower(data,-2.65f,-1.065f,0.96f,0.95f,0.34f,0.68f);
            flower(data,2.55f,-1.065f,1.20f,1.00f,0.84f,0.32f);
            flower(data,-4.15f,-1.065f,-1.10f,1.00f,0.88f,0.56f);
            flower(data,4.10f,-1.065f,-1.46f,0.96f,0.46f,0.58f);
            flower(data,-1.95f,-1.065f,-2.25f,0.98f,0.80f,0.38f);
            flower(data,1.85f,-1.065f,-2.02f,0.94f,0.54f,0.76f);

            // Four physical, tilted stone lecterns; the textured face is drawn separately on top.
            for (int i=0;i<4;i++) buildMenuBoard(data,i);

            lantern(data,-4.15f,-1.065f,1.95f);
            lantern(data,4.18f,-1.065f,1.85f);
            lantern(data,-1.05f,-0.94f,-2.05f);
            lantern(data,1.05f,-0.94f,-2.10f);

            worldBuffer=toBuffer(data);
            worldVertices=data.size()/6;
        }

        private void buildMenuBoard(List<Float> out,int index) {
            float x=STATION_POSITIONS[index][0];
            float y=STATION_POSITIONS[index][1];
            float z=STATION_POSITIONS[index][2];
            float yaw=STATION_YAWS[index];
            float[] accentsR={0.95f,0.70f,0.36f,0.22f};
            float[] accentsG={0.57f,0.36f,0.86f,0.66f};
            float[] accentsB={0.18f,0.98f,0.32f,0.96f};

            // Broad stepped stone lectern base, matching the 3.8 x 2 footprint in the reference.
            // The native ground surface is at -1.07, so the plinth sits directly on that surface.
            boardCube(out,x,-1.07f,z,0f,0.18f,0f,3.8f,0.35f,2.0f,yaw,0f,0.36f,0.34f,0.43f);
            boardCube(out,x,-1.07f,z,0f,0.50f,0f,3.3f,0.30f,1.5f,yaw,0f,0.47f,0.44f,0.55f);
            boardCube(out,x,-1.07f,z,0f,0.68f,0f,3.35f,0.08f,1.55f,yaw,0f,
                    accentsR[index],accentsG[index],accentsB[index]);

            // Rear braces rise from the base to the bottom of the tilted board.
            boardCube(out,x,-1.07f,z,-0.50f,0.43f,-0.30f,0.13f,0.92f,0.13f,
                    yaw,0f,0.25f,0.24f,0.32f);
            boardCube(out,x,-1.07f,z, 0.50f,0.43f,-0.30f,0.13f,0.92f,0.13f,
                    yaw,0f,0.25f,0.24f,0.32f);

            // The upright slab is 3.4 x 4.5, like the native 3D menu panels in the HTML.
            boardCube(out,x,y,z,0f,0f,0f,3.4f,4.5f,0.22f,
                    yaw,STATION_PITCH,0.22f,0.23f,0.34f);
            boardCube(out,x,y,z,-1.75f,0f,0.02f,0.36f,4.38f,0.45f,
                    yaw,STATION_PITCH,0.43f,0.42f,0.51f);
            boardCube(out,x,y,z, 1.75f,0f,0.02f,0.36f,4.38f,0.45f,
                    yaw,STATION_PITCH,0.43f,0.42f,0.51f);
            boardCube(out,x,y,z,0f, 2.20f,0.02f,3.5f,0.30f,0.45f,
                    yaw,STATION_PITCH,0.52f,0.49f,0.60f);
            boardCube(out,x,y,z,0f,-2.20f,0.02f,3.5f,0.30f,0.45f,
                    yaw,STATION_PITCH,0.37f,0.35f,0.45f);

            // Colored inset line and stone corner caps frame the live content texture.
            boardCube(out,x,y,z,0f,1.95f,0.205f,2.95f,0.045f,0.035f,
                    yaw,STATION_PITCH,accentsR[index],accentsG[index],accentsB[index]);
            for (int side=-1; side<=1; side+=2) {
                boardCube(out,x,y,z,side*1.72f,2.34f,0.20f,0.42f,0.42f,0.48f,
                        yaw,STATION_PITCH,0.78f,0.76f,0.88f);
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
            for(int i=0;i<14;i++) {
                float x=(float)Math.sin(i*8.17f)*4.1f;
                float y=-0.12f+(i%5)*0.31f;
                float z=-3.9f+(i%4)*0.78f;
                float size=0.045f+(i%3)*0.012f;
                cube(data,x,y,z,size,size,size,0.78f,1.00f,0.34f);
            }
            effectsBuffer=toBuffer(data);
            effectsVertices=data.size()/6;
        }

        private void buildShadows() {
            List<Float> data=new ArrayList<>();
            cube(data,0f,-0.675f,0.12f,1.35f,0.012f,1.35f,0.075f,0.085f,0.12f);
            shadowBuffer=toBuffer(data);
            shadowVertices=data.size()/6;
        }

        private void buildPanelBuffer() {
            // Front texture area follows the 2.95 x ~4.4 faces in the HTML reference.
            float[] v={
                -1.475f,-2.19f,0.145f,0f,1f, 1.475f,-2.19f,0.145f,1f,1f,
                 1.475f, 2.19f,0.145f,1f,0f,-1.475f,-2.19f,0.145f,0f,1f,
                 1.475f, 2.19f,0.145f,1f,0f,-1.475f, 2.19f,0.145f,0f,0f,
                 1.475f,-2.19f,-0.145f,0f,1f,-1.475f,-2.19f,-0.145f,1f,1f,
                -1.475f, 2.19f,-0.145f,1f,0f, 1.475f,-2.19f,-0.145f,0f,1f,
                -1.475f, 2.19f,-0.145f,1f,0f, 1.475f, 2.19f,-0.145f,0f,0f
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
            float layerH = 0.36f;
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
            colorVertex(out,x0,y0,z0,r,g,b);
            colorVertex(out,x1,y1,z1,r,g,b);
            colorVertex(out,x2,y2,z2,r,g,b);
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
            colorVertex(out,x0,y0,z0,r,g,b); colorVertex(out,x1,y1,z1,r,g,b);
            colorVertex(out,x2,y2,z2,r,g,b); colorVertex(out,x0,y0,z0,r,g,b);
            colorVertex(out,x2,y2,z2,r,g,b); colorVertex(out,x3,y3,z3,r,g,b);
        }

        private void colorVertex(List<Float> out,float x,float y,float z,float r,float g,float b) {
            out.add(x);out.add(y);out.add(z);out.add(Math.min(1f,r));out.add(Math.min(1f,g));out.add(Math.min(1f,b));
        }

        private void drawWorld() {
            if (worldBuffer == null || worldVertices <= 0) return;
            GLES20.glDisable(GLES20.GL_CULL_FACE);
            drawColorBufferRaw(worldBuffer, worldVertices);
            GLES20.glEnable(GLES20.GL_CULL_FACE);
        }

        private void drawEffects() { drawColorBufferRaw(effectsBuffer, effectsVertices); }
        private void drawShadows() { drawColorBufferRaw(shadowBuffer, shadowVertices); }

        private void drawColorBufferRaw(FloatBuffer source, int count) {
            if (source == null || count <= 0) return;
            GLES20.glUseProgram(colorProgram);
            GLES20.glUniformMatrix4fv(colorMvpHandle, 1, false, worldMvp, 0);
            source.position(0);
            GLES20.glEnableVertexAttribArray(colorPosHandle);
            GLES20.glEnableVertexAttribArray(colorHandle);
            GLES20.glVertexAttribPointer(colorPosHandle, 3, GLES20.GL_FLOAT, false, 24, source);
            source.position(3);
            GLES20.glVertexAttribPointer(colorHandle, 3, GLES20.GL_FLOAT, false, 24, source);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, count);
            GLES20.glDisableVertexAttribArray(colorPosHandle);
            GLES20.glDisableVertexAttribArray(colorHandle);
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