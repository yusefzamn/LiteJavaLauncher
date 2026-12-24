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
    private final PreviewRenderer renderer;
    private final ScaleGestureDetector scaleDetector;
    private float lastX, lastY, previousX;
    private long previousMoveNs;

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

    @Override public boolean onTouchEvent(MotionEvent event) {
        scaleDetector.onTouchEvent(event);
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            lastX = event.getX(); lastY = event.getY();
            previousX = lastX;
            previousMoveNs = android.os.SystemClock.elapsedRealtimeNanos();
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
            return true;
        }
        if (action == MotionEvent.ACTION_MOVE && event.getPointerCount() == 1) {
            float x = event.getX(), y = event.getY();
            long now = android.os.SystemClock.elapsedRealtimeNanos();
            float dx = x - lastX;
            renderer.rotate(dx * 0.65f, (y - lastY) * 0.55f);
            long elapsed = Math.max(1L, now - previousMoveNs);
            renderer.setInertia((dx * 0.65f) * 1_000_000_000f / elapsed);
            previousMoveNs = now;
            previousX = x;
            lastX = x; lastY = y;
            requestRender();
            return true;
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
            performClick();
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
        private volatile float yaw = -18f, pitch = -7f, zoom = 1f;
        private Bitmap uploaded;
        private int texture, program, posHandle, uvHandle, mvpHandle, samplerHandle, vertices;
        private int colorProgram, colorPosHandle, colorHandle, colorMvpHandle;
        private FloatBuffer buffer, worldBuffer, skyBuffer;
        private int worldVertices;
        private long lastFrameNs;
        private float inertiaYaw, idleTime;
        private final float[] worldModel=new float[16], worldMvp=new float[16];
        private final float[] projection=new float[16], view=new float[16],
                model=new float[16], vp=new float[16], mvp=new float[16];

        PreviewRenderer(Bitmap image, boolean isCape) { bitmap=image; cape=isCape; }
        void setTexture(Bitmap image, boolean isCape) { bitmap=image; cape=isCape; uploaded=null; }
        void rotate(float dx, float dy) { yaw+=dx; pitch=Math.max(-72f,Math.min(72f,pitch+dy)); }
        void setInertia(float velocity) { inertiaYaw=Math.max(-720f,Math.min(720f,velocity)); }
        void zoom(float factor) { zoom=Math.max(0.7f,Math.min(1.7f,zoom*factor)); }

        @Override public void onSurfaceCreated(GL10 gl, EGLConfig config) {
            // Opaque midnight base prevents transparent/black gaps if a GPU drops a frame.
            GLES20.glClearColor(0.006f,0.022f,0.045f,1f);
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
            posHandle=GLES20.glGetAttribLocation(program,"aPosition");
            uvHandle=GLES20.glGetAttribLocation(program,"aUv");
            mvpHandle=GLES20.glGetUniformLocation(program,"uMvp");
            samplerHandle=GLES20.glGetUniformLocation(program,"uTexture");
            int[] ids=new int[1]; GLES20.glGenTextures(1,ids,0); texture=ids[0];
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,texture);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_MIN_FILTER,GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_MAG_FILTER,GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_WRAP_S,GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_WRAP_T,GLES20.GL_CLAMP_TO_EDGE);
            uploaded=null;
        }

        @Override public void onSurfaceChanged(GL10 gl,int width,int height) {
            GLES20.glViewport(0,0,width,height);
            Matrix.perspectiveM(projection,0,34.5f,width/(float)Math.max(1,height),0.1f,24f);
            // Wider, slightly elevated camera: avatar occupies about 55% of a 16:10 landscape view
            // and the complete platform remains visible beneath the feet.
            Matrix.setLookAtM(view,0,0f,1.45f,5.2f,0f,-0.08f,0f,0f,1f,0f);
        }

        @Override public void onDrawFrame(GL10 gl) {
            long now = android.os.SystemClock.elapsedRealtimeNanos();
            if (lastFrameNs != 0L && now - lastFrameNs < 33_333_333L) return;
            // Only clear when drawing a new frame; skipped frames must retain the last complete scene.
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT|GLES20.GL_DEPTH_BUFFER_BIT);
            float dt = lastFrameNs == 0L ? 0.033f : Math.min(0.05f, (now-lastFrameNs)/1_000_000_000f);
            lastFrameNs = now;
            idleTime += dt;
            yaw += inertiaYaw * dt;
            inertiaYaw *= (float)Math.pow(0.10f, dt);
            if (Math.abs(inertiaYaw) < 0.35f) inertiaYaw = 0f;
            Matrix.setIdentityM(worldModel,0);
            Matrix.rotateM(worldModel,0,yaw,0f,1f,0f);
            Matrix.multiplyMM(vp,0,projection,0,view,0);
            Matrix.multiplyMM(worldMvp,0,vp,0,worldModel,0);
            drawSky();
            drawWorld();
            Bitmap image=bitmap;
            if(image==null||image.isRecycled()) return;
            if(uploaded!=image) {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,texture);
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D,0,image,0);
                build(image.getWidth(),image.getHeight(),cape);
                uploaded=image;
            }
            GLES20.glUseProgram(program);
            Matrix.setIdentityM(model,0);
            Matrix.translateM(model,0,0f,0.025f*(float)Math.sin(idleTime*1.2f),0f);
            Matrix.rotateM(model,0,pitch,1f,0f,0f);
            Matrix.rotateM(model,0,yaw,0f,1f,0f);
            Matrix.scaleM(model,0,zoom,zoom,zoom);
            Matrix.multiplyMM(vp,0,projection,0,view,0);
            Matrix.multiplyMM(mvp,0,vp,0,model,0);
            GLES20.glUniformMatrix4fv(mvpHandle,1,false,mvp,0);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,texture);
            GLES20.glUniform1i(samplerHandle,0);
            buffer.position(0);
            GLES20.glEnableVertexAttribArray(posHandle);
            GLES20.glEnableVertexAttribArray(uvHandle);
            GLES20.glVertexAttribPointer(posHandle,3,GLES20.GL_FLOAT,false,20,buffer);
            buffer.position(3);
            GLES20.glVertexAttribPointer(uvHandle,2,GLES20.GL_FLOAT,false,20,buffer);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES,0,vertices);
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
            // Full-screen interpolated sky colors in normalized device coordinates.
            float[] sky = {
                -1f,-1f,0f, 0.018f,0.115f,0.092f,
                 1f,-1f,0f, 0.025f,0.155f,0.118f,
                 1f, 1f,0f, 0.006f,0.020f,0.065f,
                -1f,-1f,0f, 0.018f,0.115f,0.092f,
                 1f, 1f,0f, 0.006f,0.020f,0.065f,
                -1f, 1f,0f, 0.008f,0.032f,0.085f
            };
            ByteBuffer bytes = ByteBuffer.allocateDirect(sky.length * 4)
                    .order(ByteOrder.nativeOrder());
            skyBuffer = bytes.asFloatBuffer();
            skyBuffer.put(sky).position(0);
        }

        private void drawSky() {
            if (skyBuffer == null) return;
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
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6);
            GLES20.glDisableVertexAttribArray(colorPosHandle);
            GLES20.glDisableVertexAttribArray(colorHandle);
            GLES20.glDepthMask(true);
            GLES20.glEnable(GLES20.GL_DEPTH_TEST);
            GLES20.glEnable(GLES20.GL_CULL_FACE);
        }

        private void buildWorld() {
            List<Float> data = new ArrayList<>();
            // Distant low-poly forest silhouettes sit over the generated full-screen sky gradient.
            cube(data,2.45f,1.72f,-4.55f,0.62f,0.62f,0.05f,0.78f,0.82f,0.54f);
            cube(data,2.45f,1.72f,-4.50f,0.43f,0.43f,0.04f,0.92f,0.89f,0.68f);
            cube(data,-2.55f,-0.28f,-4.42f,1.0f,1.7f,0.08f,0.025f,0.13f,0.075f);
            cube(data,2.75f,-0.18f,-4.38f,1.25f,2.0f,0.08f,0.028f,0.17f,0.09f);
            // Open plaza: broad tiled floor and a raised, beveled voxel dais.
            cube(data,0f,-1.22f,0f,5.8f,0.18f,4.8f,0.035f,0.12f,0.075f);
            cube(data,0f,-1.10f,0f,2.25f,0.18f,2.25f,0.16f,0.34f,0.20f);
            cube(data,0f,-0.99f,0f,1.92f,0.08f,1.92f,0.34f,0.52f,0.27f);
            cube(data,0f,-0.94f,0f,1.52f,0.06f,1.52f,0.20f,0.39f,0.22f);
            // Path tiles and small luminous insets.
            for (int i=-2;i<=2;i++) {
                cube(data,i*0.72f,-1.115f,1.68f,0.58f,0.035f,0.46f,
                        (i&1)==0?0.10f:0.14f,0.24f,0.15f);
            }
            cube(data,-1.18f,-1.10f,-0.72f,0.18f,0.04f,0.18f,0.72f,0.58f,0.24f);
            cube(data,1.18f,-1.10f,-0.72f,0.18f,0.04f,0.18f,0.72f,0.58f,0.24f);
            // Framing low-poly pines, kept outside the avatar silhouette.
            pine(data,-2.55f,-0.18f,-1.55f,0.70f);
            pine(data,2.55f,-0.18f,-1.55f,0.70f);
            pine(data,-2.75f,-0.18f,0.85f,0.82f);
            pine(data,2.75f,-0.18f,0.85f,0.82f);
            pine(data,-1.9f,-0.18f,-2.45f,0.62f);
            pine(data,1.9f,-0.18f,-2.45f,0.62f);
            float[] values=new float[data.size()];
            for(int i=0;i<data.size();i++) values[i]=data.get(i);
            ByteBuffer bytes=ByteBuffer.allocateDirect(values.length*4).order(ByteOrder.nativeOrder());
            worldBuffer=bytes.asFloatBuffer(); worldBuffer.put(values).position(0);
            worldVertices=values.length/6;
        }

        private void pine(List<Float> out,float x,float y,float z,float scale) {
            cube(out,x,y+0.32f*scale,z,0.15f*scale,0.85f*scale,0.15f*scale,0.20f,0.13f,0.075f);
            cube(out,x,y+0.48f*scale,z,0.86f*scale,0.36f*scale,0.86f*scale,0.035f,0.19f,0.105f);
            cube(out,x,y+0.76f*scale,z,0.62f*scale,0.34f*scale,0.62f*scale,0.045f,0.29f,0.14f);
            cube(out,x,y+1.02f*scale,z,0.36f*scale,0.30f*scale,0.36f*scale,0.075f,0.39f,0.18f);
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
            if(worldBuffer==null||worldVertices<=0) return;
            GLES20.glUseProgram(colorProgram);
            GLES20.glUniformMatrix4fv(colorMvpHandle,1,false,worldMvp,0);
            worldBuffer.position(0);
            GLES20.glEnableVertexAttribArray(colorPosHandle);
            GLES20.glEnableVertexAttribArray(colorHandle);
            GLES20.glVertexAttribPointer(colorPosHandle,3,GLES20.GL_FLOAT,false,24,worldBuffer);
            worldBuffer.position(3);
            GLES20.glVertexAttribPointer(colorHandle,3,GLES20.GL_FLOAT,false,24,worldBuffer);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES,0,worldVertices);
            GLES20.glDisableVertexAttribArray(colorPosHandle);
            GLES20.glDisableVertexAttribArray(colorHandle);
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