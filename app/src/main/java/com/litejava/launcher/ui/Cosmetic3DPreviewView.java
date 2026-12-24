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
            GLES20.glClearColor(0.025f,0.075f,0.052f,1f);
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
                // Head
                box(data,0f,0.92f,0f,0.50f,0.50f,0.50f,
                    new Face(8,8,8,8),new Face(24,8,8,8),new Face(0,8,8,8),
                    new Face(16,8,8,8),new Face(8,0,8,8),new Face(16,0,8,8),tw,th);
                // Torso
                box(data,0f,0.12f,0f,0.48f,0.72f,0.24f,
                    new Face(20,20,8,12),new Face(32,20,8,12),new Face(28,20,4,12),
                    new Face(16,20,4,12),new Face(20,16,8,4),new Face(28,16,8,4),tw,th);
                Face raF=new Face(44,20,4,12),raB=new Face(52,20,4,12),
                     raL=new Face(48,20,4,12),raR=new Face(40,20,4,12),
                     raT=new Face(44,16,4,4),raD=new Face(48,16,4,4);
                Face laF=th>=64?new Face(36,52,4,12):raF, laB=th>=64?new Face(44,52,4,12):raB,
                     laL=th>=64?new Face(40,52,4,12):raL, laR=th>=64?new Face(32,52,4,12):raR,
                     laT=th>=64?new Face(36,48,4,4):raT, laD=th>=64?new Face(40,48,4,4):raD;
                box(data,-0.38f,0.12f,0f,0.23f,0.68f,0.24f,
                    raF,raB,raL,raR,raT,raD,tw,th);
                box(data,0.38f,0.12f,0f,0.23f,0.68f,0.24f,
                    laF,laB,laL,laR,laT,laD,tw,th);
                Face rlF=new Face(4,20,4,12),rlB=new Face(12,20,4,12),
                     rlL=new Face(8,20,4,12),rlR=new Face(0,20,4,12),
                     rlT=new Face(4,16,4,4),rlD=new Face(8,16,4,4);
                Face llF=th>=64?new Face(20,52,4,12):rlF, llB=th>=64?new Face(28,52,4,12):rlB,
                     llL=th>=64?new Face(24,52,4,12):rlL, llR=th>=64?new Face(16,52,4,12):rlR,
                     llT=th>=64?new Face(20,48,4,4):rlT, llD=th>=64?new Face(24,48,4,4):rlD;
                box(data,-0.13f,-0.60f,0f,0.23f,0.70f,0.25f,
                    rlF,rlB,rlL,rlR,rlT,rlD,tw,th);
                box(data,0.13f,-0.60f,0f,0.23f,0.70f,0.25f,
                    llF,llB,llL,llR,llT,llD,tw,th);
            }
            float[] values=new float[data.size()];
            for(int i=0;i<data.size();i++) values[i]=data.get(i);
            ByteBuffer bytes=ByteBuffer.allocateDirect(values.length*4).order(ByteOrder.nativeOrder());
            buffer=bytes.asFloatBuffer(); buffer.put(values).position(0); vertices=values.length/5;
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