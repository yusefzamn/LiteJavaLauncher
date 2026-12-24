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
    private float lastX, lastY;

    public Cosmetic3DPreviewView(Context context, Bitmap bitmap, boolean cape) {
        super(context);
        setEGLContextClientVersion(2);
        setEGLConfigChooser(8, 8, 8, 8, 16, 0);
        getHolder().setFormat(android.graphics.PixelFormat.TRANSLUCENT);
        setZOrderOnTop(true);
        setPreserveEGLContextOnPause(true);
        renderer = new PreviewRenderer(bitmap, cape);
        setRenderer(renderer);
        setRenderMode(RENDERMODE_WHEN_DIRTY);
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
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
            return true;
        }
        if (action == MotionEvent.ACTION_MOVE && event.getPointerCount() == 1) {
            float x = event.getX(), y = event.getY();
            renderer.rotate((x - lastX) * 0.65f, (y - lastY) * 0.55f);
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
        private volatile Bitmap bitmap;
        private volatile boolean cape;
        private volatile float yaw = -18f, pitch = -7f, zoom = 1f;
        private Bitmap uploaded;
        private int texture, program, posHandle, uvHandle, mvpHandle, samplerHandle, vertices;
        private FloatBuffer buffer;
        private final float[] projection=new float[16], view=new float[16],
                model=new float[16], vp=new float[16], mvp=new float[16];

        PreviewRenderer(Bitmap image, boolean isCape) { bitmap=image; cape=isCape; }
        void setTexture(Bitmap image, boolean isCape) { bitmap=image; cape=isCape; uploaded=null; }
        void rotate(float dx, float dy) { yaw+=dx; pitch=Math.max(-72f,Math.min(72f,pitch+dy)); }
        void zoom(float factor) { zoom=Math.max(0.7f,Math.min(1.7f,zoom*factor)); }

        @Override public void onSurfaceCreated(GL10 gl, EGLConfig config) {
            GLES20.glClearColor(0f,0f,0f,0f);
            GLES20.glEnable(GLES20.GL_DEPTH_TEST);
            GLES20.glEnable(GLES20.GL_CULL_FACE);
            GLES20.glEnable(GLES20.GL_BLEND);
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
            program=program(VS,FS);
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
            Matrix.perspectiveM(projection,0,36f,width/(float)Math.max(1,height),0.1f,20f);
            Matrix.setLookAtM(view,0,0f,0.05f,4.2f,0f,0f,0f,0f,1f,0f);
        }

        @Override public void onDrawFrame(GL10 gl) {
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT|GLES20.GL_DEPTH_BUFFER_BIT);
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