package com.litejava.launcher.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.opengl.GLUtils;
import android.opengl.Matrix;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.List;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * Lightweight, lit OpenGL ES 2.0 3D preview dedicated to Minecraft skins and capes
 * (used inside cosmetic library cards and the preview dialog).
 */
public final class Cosmetic3DPreviewView extends GLSurfaceView {
    private final PreviewRenderer renderer;
    private final ScaleGestureDetector scaleDetector;
    private float lastX, lastY;
    private long previousMoveNs;

    public Cosmetic3DPreviewView(Context context, Bitmap bitmap, boolean cape) {
        super(context);
        setEGLContextClientVersion(2);
        setEGLConfigChooser(8, 8, 8, 8, 16, 0);
        getHolder().setFormat(PixelFormat.TRANSLUCENT);
        setZOrderOnTop(false);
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
                        return true;
                    }
                });
    }

    public void setTexture(Bitmap bitmap, boolean cape) {
        renderer.setTexture(bitmap, cape);
    }

    public void releaseRendererResources() {
        queueEvent(renderer::releaseGlResources);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        scaleDetector.onTouchEvent(event);
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            lastX = event.getX();
            lastY = event.getY();
            previousMoveNs = SystemClock.elapsedRealtimeNanos();
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
            return true;
        }
        if (action == MotionEvent.ACTION_MOVE && event.getPointerCount() == 1) {
            float x = event.getX();
            float y = event.getY();
            long now = SystemClock.elapsedRealtimeNanos();
            float dx = x - lastX;
            renderer.rotate(dx * 0.65f, (y - lastY) * 0.42f);
            long elapsed = Math.max(1L, now - previousMoveNs);
            renderer.setInertia((dx * 0.65f) * 1_000_000_000f / elapsed);
            previousMoveNs = now;
            lastX = x;
            lastY = y;
            return true;
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
            performClick();
            return true;
        }
        return true;
    }

    @Override public boolean performClick() {
        super.performClick();
        return true;
    }

    @Override public void onResume() {
        super.onResume();
        requestRender();
    }

    private static final class Face {
        final float x, y, w, h;
        Face(float x, float y, float w, float h) { this.x = x; this.y = y; this.w = w; this.h = h; }
    }

    private static final class PreviewRenderer implements GLSurfaceView.Renderer {
        private static final String VS =
                "uniform mat4 uMvp;"
                + "uniform mat4 uModel;"
                + "attribute vec3 aPosition;"
                + "attribute vec3 aNormal;"
                + "attribute vec2 aUv;"
                + "varying vec2 vUv;"
                + "varying vec3 vNormal;"
                + "void main() {"
                + "  vUv = aUv;"
                + "  vNormal = normalize(mat3(uModel[0].xyz, uModel[1].xyz, uModel[2].xyz) * aNormal);"
                + "  gl_Position = uMvp * vec4(aPosition, 1.0);"
                + "}";

        private static final String FS =
                "precision mediump float;"
                + "uniform sampler2D uTexture;"
                + "varying vec2 vUv;"
                + "varying vec3 vNormal;"
                + "void main() {"
                + "  vec4 tex = texture2D(uTexture, vUv);"
                + "  if (tex.a < 0.12) discard;"
                + "  vec3 n = normalize(vNormal);"
                + "  float key = max(dot(n, normalize(vec3(0.45, 0.72, 0.55))), 0.0);"
                + "  float hemi = n.y * 0.5 + 0.5;"
                + "  vec3 ambient = mix(vec3(0.42, 0.44, 0.48), vec3(0.68, 0.74, 0.80), hemi);"
                + "  vec3 lit = tex.rgb * (ambient + vec3(1.0, 0.96, 0.90) * key * 0.48);"
                + "  gl_FragColor = vec4(lit, tex.a);"
                + "}";

        private volatile Bitmap bitmap;
        private volatile boolean cape;
        private volatile float yaw = -18f, pitch = -6f, zoom = 1f;
        private Bitmap uploaded;
        private int texture, program, posH, normH, uvH, mvpH, modelH, samplerH;
        private FloatBuffer baseBuffer, overlayBuffer;
        private int baseVertices, overlayVertices;
        private long lastFrameNs;
        private float inertiaYaw;
        private final float[] projection = new float[16];
        private final float[] view = new float[16];
        private final float[] model = new float[16];
        private final float[] vp = new float[16];
        private final float[] mvp = new float[16];

        PreviewRenderer(Bitmap image, boolean isCape) {
            bitmap = image;
            cape = isCape;
        }

        void setTexture(Bitmap image, boolean isCape) {
            bitmap = image;
            cape = isCape;
            uploaded = null;
        }

        void rotate(float dx, float dy) {
            yaw += dx;
            pitch = Math.max(-35f, Math.min(35f, pitch + dy * 0.45f));
        }

        void setInertia(float velocity) {
            inertiaYaw = Math.max(-480f, Math.min(480f, velocity));
        }

        void zoom(float factor) {
            zoom = Math.max(0.75f, Math.min(1.45f, zoom * factor));
        }

        void releaseGlResources() {
            if (texture != 0) { GLES20.glDeleteTextures(1, new int[]{texture}, 0); texture = 0; }
            if (program != 0) { GLES20.glDeleteProgram(program); program = 0; }
            baseBuffer = null;
            overlayBuffer = null;
            uploaded = null;
        }

        @Override public void onSurfaceCreated(GL10 gl, EGLConfig config) {
            GLES20.glClearColor(0f, 0f, 0f, 0f);
            GLES20.glEnable(GLES20.GL_DEPTH_TEST);
            GLES20.glEnable(GLES20.GL_BLEND);
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);

            program = createProgram(VS, FS);
            posH = GLES20.glGetAttribLocation(program, "aPosition");
            normH = GLES20.glGetAttribLocation(program, "aNormal");
            uvH = GLES20.glGetAttribLocation(program, "aUv");
            mvpH = GLES20.glGetUniformLocation(program, "uMvp");
            modelH = GLES20.glGetUniformLocation(program, "uModel");
            samplerH = GLES20.glGetUniformLocation(program, "uTexture");

            int[] ids = new int[1];
            GLES20.glGenTextures(1, ids, 0);
            texture = ids[0];
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            uploaded = null;
        }

        @Override public void onSurfaceChanged(GL10 gl, int width, int height) {
            GLES20.glViewport(0, 0, width, height);
            Matrix.perspectiveM(projection, 0, 32f, width / (float) Math.max(1, height), 0.1f, 20f);
            Matrix.setLookAtM(view, 0, 0f, 0.12f, 4.15f, 0f, 0.0f, 0f, 0f, 1f, 0f);
        }

        @Override public void onDrawFrame(GL10 gl) {
            long now = SystemClock.elapsedRealtimeNanos();
            if (lastFrameNs != 0L && now - lastFrameNs < 33_333_333L) return;
            float dt = lastFrameNs == 0L ? 0.033f
                    : Math.min(0.08f, (now - lastFrameNs) / 1_000_000_000f);
            lastFrameNs = now;

            yaw += inertiaYaw * dt;
            if (Math.abs(inertiaYaw) < 5f) yaw += 12f * dt;
            inertiaYaw *= (float) Math.pow(0.08f, dt);
            if (Math.abs(inertiaYaw) < 0.2f) inertiaYaw = 0f;

            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
            Bitmap image = bitmap;
            if (image == null || image.isRecycled()) return;
            if (uploaded != image) {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, image, 0);
                build(image, image.getWidth(), image.getHeight(), cape);
                uploaded = image;
            }
            if (baseBuffer == null || baseVertices <= 0) return;

            Matrix.setIdentityM(model, 0);
            Matrix.rotateM(model, 0, pitch, 1f, 0f, 0f);
            Matrix.rotateM(model, 0, yaw, 0f, 1f, 0f);
            Matrix.scaleM(model, 0, zoom, zoom, zoom);
            Matrix.multiplyMM(vp, 0, projection, 0, view, 0);
            Matrix.multiplyMM(mvp, 0, vp, 0, model, 0);

            GLES20.glUseProgram(program);
            GLES20.glUniformMatrix4fv(modelH, 1, false, model, 0);
            GLES20.glUniformMatrix4fv(mvpH, 1, false, mvp, 0);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
            GLES20.glUniform1i(samplerH, 0);

            GLES20.glEnable(GLES20.GL_CULL_FACE);
            drawMesh(baseBuffer, baseVertices);
            if (overlayBuffer != null && overlayVertices > 0) {
                GLES20.glDisable(GLES20.GL_CULL_FACE);
                drawMesh(overlayBuffer, overlayVertices);
                GLES20.glEnable(GLES20.GL_CULL_FACE);
            }
        }

        private void drawMesh(FloatBuffer buf, int count) {
            buf.position(0);
            GLES20.glEnableVertexAttribArray(posH);
            GLES20.glVertexAttribPointer(posH, 3, GLES20.GL_FLOAT, false, 32, buf);
            buf.position(3);
            GLES20.glEnableVertexAttribArray(normH);
            GLES20.glVertexAttribPointer(normH, 3, GLES20.GL_FLOAT, false, 32, buf);
            buf.position(6);
            GLES20.glEnableVertexAttribArray(uvH);
            GLES20.glVertexAttribPointer(uvH, 2, GLES20.GL_FLOAT, false, 32, buf);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, count);
            GLES20.glDisableVertexAttribArray(posH);
            GLES20.glDisableVertexAttribArray(normH);
            GLES20.glDisableVertexAttribArray(uvH);
        }

        private void build(Bitmap skin, int tw, int th, boolean isCape) {
            List<Float> base = new ArrayList<>();
            List<Float> overlay = new ArrayList<>();
            if (isCape) {
                Face f = new Face(0, 0, tw, th);
                box(base, 0f, 0f, 0f, 0.78f, 1.25f, 0.06f, f, f, f, f, f, f, tw, th);
            } else {
                boolean classic64 = tw >= 64 && th >= 64;
                boolean slimRight = classic64 && hasTransparentColumn(skin, 54, 20, 12);
                boolean slimLeft = classic64 && hasTransparentColumn(skin, 46, 52, 12);
                float armW = slimRight ? 0.18f : 0.24f;
                float leftArmW = slimLeft ? 0.18f : 0.24f;

                box(base, 0f, 0.72f, 0f, 0.48f, 0.48f, 0.48f,
                        new Face(8, 8, 8, 8), new Face(24, 8, 8, 8), new Face(0, 8, 8, 8),
                        new Face(16, 8, 8, 8), new Face(8, 0, 8, 8), new Face(16, 0, 8, 8), tw, th);
                box(base, 0f, 0.12f, 0f, 0.48f, 0.72f, 0.24f,
                        new Face(20, 20, 8, 12), new Face(32, 20, 8, 12), new Face(28, 20, 4, 12),
                        new Face(16, 20, 4, 12), new Face(20, 16, 8, 4), new Face(28, 16, 8, 4), tw, th);

                Face[] rightArm = armFaces(false, slimRight, false);
                Face[] leftArm = classic64 ? armFaces(true, slimLeft, false) : rightArm;
                box(base, -(0.24f + armW * 0.5f), 0.12f, 0f, armW, 0.72f, 0.24f,
                        rightArm[0], rightArm[1], rightArm[2], rightArm[3], rightArm[4], rightArm[5], tw, th);
                box(base, 0.24f + leftArmW * 0.5f, 0.12f, 0f, leftArmW, 0.72f, 0.24f,
                        leftArm[0], leftArm[1], leftArm[2], leftArm[3], leftArm[4], leftArm[5], tw, th);

                Face[] rightLeg = {
                    new Face(4, 20, 4, 12), new Face(12, 20, 4, 12), new Face(8, 20, 4, 12),
                    new Face(0, 20, 4, 12), new Face(4, 16, 4, 4), new Face(8, 16, 4, 4)
                };
                Face[] leftLeg = classic64 ? new Face[]{
                    new Face(20, 52, 4, 12), new Face(28, 52, 4, 12), new Face(24, 52, 4, 12),
                    new Face(16, 52, 4, 12), new Face(20, 48, 4, 4), new Face(24, 48, 4, 4)
                } : rightLeg;
                box(base, -0.12f, -0.60f, 0f, 0.24f, 0.72f, 0.24f,
                        rightLeg[0], rightLeg[1], rightLeg[2], rightLeg[3], rightLeg[4], rightLeg[5], tw, th);
                box(base, 0.12f, -0.60f, 0f, 0.24f, 0.72f, 0.24f,
                        leftLeg[0], leftLeg[1], leftLeg[2], leftLeg[3], leftLeg[4], leftLeg[5], tw, th);

                if (classic64) {
                    box(overlay, 0f, 0.72f, 0f, 0.515f, 0.515f, 0.515f,
                            new Face(40, 8, 8, 8), new Face(56, 8, 8, 8), new Face(32, 8, 8, 8),
                            new Face(48, 8, 8, 8), new Face(40, 0, 8, 8), new Face(48, 0, 8, 8), tw, th);
                    box(overlay, 0f, 0.12f, 0f, 0.51f, 0.75f, 0.27f,
                            new Face(20, 36, 8, 12), new Face(32, 36, 8, 12), new Face(28, 36, 4, 12),
                            new Face(16, 36, 4, 12), new Face(20, 32, 8, 4), new Face(28, 32, 8, 4), tw, th);
                    Face[] rs = armFaces(false, slimRight, true);
                    Face[] ls = armFaces(true, slimLeft, true);
                    box(overlay, -(0.24f + armW * 0.5f), 0.12f, 0f, armW + 0.03f, 0.75f, 0.27f,
                            rs[0], rs[1], rs[2], rs[3], rs[4], rs[5], tw, th);
                    box(overlay, 0.24f + leftArmW * 0.5f, 0.12f, 0f, leftArmW + 0.03f, 0.75f, 0.27f,
                            ls[0], ls[1], ls[2], ls[3], ls[4], ls[5], tw, th);
                    box(overlay, -0.12f, -0.60f, 0f, 0.27f, 0.75f, 0.27f,
                            new Face(4, 36, 4, 12), new Face(12, 36, 4, 12), new Face(8, 36, 4, 12),
                            new Face(0, 36, 4, 12), new Face(4, 32, 4, 4), new Face(8, 32, 4, 4), tw, th);
                    box(overlay, 0.12f, -0.60f, 0f, 0.27f, 0.75f, 0.27f,
                            new Face(4, 52, 4, 12), new Face(12, 52, 4, 12), new Face(8, 52, 4, 12),
                            new Face(0, 52, 4, 12), new Face(4, 48, 4, 4), new Face(8, 48, 4, 4), tw, th);
                }
            }
            baseBuffer = toBuffer(base);
            baseVertices = base.size() / 8;
            overlayBuffer = overlay.isEmpty() ? null : toBuffer(overlay);
            overlayVertices = overlay.size() / 8;
        }

        private boolean hasTransparentColumn(Bitmap image, int x, int y, int height) {
            if (image == null || image.isRecycled() || x < 0 || x >= image.getWidth()
                    || y < 0 || y + height > image.getHeight()) return false;
            for (int row = y; row < y + height; row++) {
                if (((image.getPixel(x, row) >>> 24) & 0xFF) != 0) return false;
            }
            return true;
        }

        private Face[] armFaces(boolean left, boolean slim, boolean overlay) {
            if (!left) {
                int y = overlay ? 36 : 20, top = overlay ? 32 : 16;
                if (slim) return new Face[]{
                    new Face(44, y, 3, 12), new Face(51, y, 3, 12), new Face(47, y, 4, 12),
                    new Face(40, y, 4, 12), new Face(44, top, 3, 4), new Face(47, top, 3, 4)
                };
                return new Face[]{
                    new Face(44, y, 4, 12), new Face(52, y, 4, 12), new Face(48, y, 4, 12),
                    new Face(40, y, 4, 12), new Face(44, top, 4, 4), new Face(48, top, 4, 4)
                };
            }
            int xBase = overlay ? 48 : 32;
            int y = 52, top = 48;
            if (slim) return new Face[]{
                new Face(xBase + 4, y, 3, 12), new Face(xBase + 11, y, 3, 12), new Face(xBase + 7, y, 4, 12),
                new Face(xBase, y, 4, 12), new Face(xBase + 4, top, 3, 4), new Face(xBase + 7, top, 3, 4)
            };
            return new Face[]{
                new Face(xBase + 4, y, 4, 12), new Face(xBase + 12, y, 4, 12), new Face(xBase + 8, y, 4, 12),
                new Face(xBase, y, 4, 12), new Face(xBase + 4, top, 4, 4), new Face(xBase + 8, top, 4, 4)
            };
        }

        private void box(List<Float> out, float cx, float cy, float cz, float w, float h, float d,
                         Face front, Face back, Face left, Face right, Face top, Face bottom, int tw, int th) {
            float x0 = cx - w / 2f, x1 = cx + w / 2f;
            float y0 = cy - h / 2f, y1 = cy + h / 2f;
            float z0 = cz - d / 2f, z1 = cz + d / 2f;
            quad(out, x0,y0,z1, x1,y0,z1, x1,y1,z1, x0,y1,z1, 0f,0f,1f, front, tw, th);
            quad(out, x1,y0,z0, x0,y0,z0, x0,y1,z0, x1,y1,z0, 0f,0f,-1f, back, tw, th);
            quad(out, x0,y0,z0, x0,y0,z1, x0,y1,z1, x0,y1,z0, -1f,0f,0f, left, tw, th);
            quad(out, x1,y0,z1, x1,y0,z0, x1,y1,z0, x1,y1,z1, 1f,0f,0f, right, tw, th);
            quad(out, x0,y1,z1, x1,y1,z1, x1,y1,z0, x0,y1,z0, 0f,1f,0f, top, tw, th);
            quad(out, x0,y0,z0, x1,y0,z0, x1,y0,z1, x0,y0,z1, 0f,-1f,0f, bottom, tw, th);
        }

        private void quad(List<Float> out, float x0, float y0, float z0, float x1, float y1, float z1,
                          float x2, float y2, float z2, float x3, float y3, float z3,
                          float nx, float ny, float nz, Face f, int tw, int th) {
            float u0 = f.x / tw, u1 = (f.x + f.w) / tw;
            float v0 = f.y / th, v1 = (f.y + f.h) / th;
            vert(out, x0, y0, z0, nx, ny, nz, u0, v1);
            vert(out, x1, y1, z1, nx, ny, nz, u1, v1);
            vert(out, x2, y2, z2, nx, ny, nz, u1, v0);
            vert(out, x0, y0, z0, nx, ny, nz, u0, v1);
            vert(out, x2, y2, z2, nx, ny, nz, u1, v0);
            vert(out, x3, y3, z3, nx, ny, nz, u0, v0);
        }

        private void vert(List<Float> out, float x, float y, float z,
                          float nx, float ny, float nz, float u, float v) {
            out.add(x); out.add(y); out.add(z);
            out.add(nx); out.add(ny); out.add(nz);
            out.add(u); out.add(v);
        }

        private FloatBuffer toBuffer(List<Float> data) {
            float[] arr = new float[data.size()];
            for (int i = 0; i < arr.length; i++) arr[i] = data.get(i);
            ByteBuffer bb = ByteBuffer.allocateDirect(arr.length * 4).order(ByteOrder.nativeOrder());
            FloatBuffer fb = bb.asFloatBuffer();
            fb.put(arr).position(0);
            return fb;
        }

        private int compileShader(int type, String source) {
            int id = GLES20.glCreateShader(type);
            GLES20.glShaderSource(id, source);
            GLES20.glCompileShader(id);
            int[] status = new int[1];
            GLES20.glGetShaderiv(id, GLES20.GL_COMPILE_STATUS, status, 0);
            if (status[0] == 0) {
                String log = GLES20.glGetShaderInfoLog(id);
                GLES20.glDeleteShader(id);
                throw new IllegalStateException(log);
            }
            return id;
        }

        private int createProgram(String vsSrc, String fsSrc) {
            int vs = compileShader(GLES20.GL_VERTEX_SHADER, vsSrc);
            int fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fsSrc);
            int id = GLES20.glCreateProgram();
            GLES20.glAttachShader(id, vs);
            GLES20.glAttachShader(id, fs);
            GLES20.glLinkProgram(id);
            int[] status = new int[1];
            GLES20.glGetProgramiv(id, GLES20.GL_LINK_STATUS, status, 0);
            if (status[0] == 0) {
                String log = GLES20.glGetProgramInfoLog(id);
                GLES20.glDeleteProgram(id);
                throw new IllegalStateException(log);
            }
            GLES20.glDeleteShader(vs);
            GLES20.glDeleteShader(fs);
            return id;
        }
    }
}