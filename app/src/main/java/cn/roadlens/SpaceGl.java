package cn.roadlens;

import android.opengl.*;
import android.media.MediaRecorder;
import android.view.Surface;
import com.google.ar.core.*;
import java.io.*;
import java.nio.*;
import static android.opengl.GLES20.*;

/** Only the camera texture is drawn to the recorder. Guidance is a separate preview pass. */
final class SpaceGl {
    static FloatBuffer buf(int n){return ByteBuffer.allocateDirect(4*n).order(ByteOrder.nativeOrder()).asFloatBuffer();}
    static int shader(int type,String src){
        int id=glCreateShader(type);glShaderSource(id,src);glCompileShader(id);
        int[] ok=new int[1];glGetShaderiv(id,GL_COMPILE_STATUS,ok,0);
        if(ok[0]==0)throw new IllegalStateException(glGetShaderInfoLog(id));return id;
    }
    static int program(String vs,String fs){
        int prog=glCreateProgram(),v=shader(GL_VERTEX_SHADER,vs),f=shader(GL_FRAGMENT_SHADER,fs);
        glAttachShader(prog,v);glAttachShader(prog,f);glLinkProgram(prog);glDeleteShader(v);glDeleteShader(f);
        int[] ok=new int[1];glGetProgramiv(prog,GL_LINK_STATUS,ok,0);
        if(ok[0]==0)throw new IllegalStateException(glGetProgramInfoLog(prog));return prog;
    }
    static void attr(int program,String name,FloatBuffer data,int size,int stride,int offset){
        int loc=glGetAttribLocation(program,name);data.position(offset);glEnableVertexAttribArray(loc);
        glVertexAttribPointer(loc,size,GL_FLOAT,false,stride*4,data);
    }
    static final int OES=GLES11Ext.GL_TEXTURE_EXTERNAL_OES;
    int texture,background,wire;
    CameraPlanes planes=new CameraPlanes();
    boolean cpu;
    void present(Video video,long time,int w,int h)throws IOException{
        // The two drawables share GL state. Finish encoding first and always redraw
        // the preview at its native size after switching back from the encoder.
        if(video!=null)video.write(this,time);
        camera(w,h);
    }
    final float[] corners={-1,-1,1,-1,-1,1,1,1},coords=new float[8];
    final FloatBuffer quad=buf(8),uv=buf(8),segments=buf(56*56*2*6*4);
    int count;
    void init(){
        int[] t={0};glGenTextures(1,t,0);texture=t[0];
        glBindTexture(OES,texture);
        glTexParameteri(OES,GL_TEXTURE_MIN_FILTER,GL_LINEAR);glTexParameteri(OES,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
        glTexParameteri(OES,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);glTexParameteri(OES,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
        cpu=false;planes=new CameraPlanes();count=0;
        quad.clear();quad.put(corners);
        background=program("attribute vec2 p,tex; varying vec2 uv; void main(){gl_Position=vec4(p,0.,1.);uv=tex;}",
          "#extension GL_OES_EGL_image_external : require\nprecision mediump float; varying vec2 uv; uniform samplerExternalOES scene; void main(){gl_FragColor=texture2D(scene,uv);}");
        wire=program("attribute vec4 vertex; uniform mat4 clip; varying float state; void main(){gl_Position=clip*vec4(vertex.xyz,1.);state=vertex.w;}",
          "precision mediump float; varying float state; void main(){gl_FragColor=state>2.5?vec4(.28,1.,.79,.94):state>1.5?vec4(.62,.88,1.,.76):state>.5?vec4(.68,.87,1.,.62):state>-.5?vec4(.97,1.,1.,.38):vec4(1.,.7,.27,.22);}");
    }
    void sync(Frame f){
        f.transformCoordinates2d(Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES,corners,Coordinates2d.TEXTURE_NORMALIZED,coords);
        uv.clear();uv.put(coords);
    }
    void camera(int w,int h){
        glBindFramebuffer(GL_FRAMEBUFFER,0);glBindBuffer(GL_ARRAY_BUFFER,0);
        glViewport(0,0,w,h);glDisable(GL_SCISSOR_TEST);glDisable(GL_CULL_FACE);
        glDisable(GL_DEPTH_TEST);glDisable(GL_BLEND);glColorMask(true,true,true,true);
        glClear(GL_COLOR_BUFFER_BIT);glActiveTexture(GL_TEXTURE0);
        if(cpu){planes.draw(quad);return;}
        glUseProgram(background);glBindTexture(OES,texture);
        glUniform1i(glGetUniformLocation(background,"scene"),0);
        attr(background,"p",quad,2,0,0);attr(background,"tex",uv,2,0,0);glDrawArrays(GL_TRIANGLE_STRIP,0,4);
        glDisableVertexAttribArray(glGetAttribLocation(background,"p"));glDisableVertexAttribArray(glGetAttribLocation(background,"tex"));
    }
    void edges(float[] xyz,int[] ids,int i,int state){
        for(int j=0;j<3;j++)for(int t=0;t<2;t++){
            int q=ids[3*i+(j+t)%3]*3;
            segments.put(xyz[q]).put(xyz[q+1]).put(xyz[q+2]).put(state);
        }
    }
    void stage(RoomMesh.Scan s,RoomMesh.Overlay o,RoomOverview overview,boolean collected){
        segments.clear();
        for(int i=0;i<overview.visible;i++)edges(overview.xyz,overview.indices,overview.live[i],overview.level[i]);
        for(int i=0;i<o.n;i++)if(!overview.covered[i]){
            int state=o.states[i];
            edges(s.xyz,o.ids,i,state==0&&!collected?-1:state);
        }
        count=segments.position()/4;
    }
    void draw(float[] mvp,int width,int height){
        glViewport(0,0,width,height);
        if(count==0)return;
        glBindBuffer(GL_ARRAY_BUFFER,0);glEnable(GL_BLEND);glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);glUseProgram(wire);
        glUniformMatrix4fv(glGetUniformLocation(wire,"clip"),1,false,mvp,0);
        attr(wire,"vertex",segments,4,0,0);glLineWidth(width>=1000?2f:1.35f);glDrawArrays(GL_LINES,0,count);
        glDisableVertexAttribArray(glGetAttribLocation(wire,"vertex"));glDisable(GL_BLEND);
    }
    static final class Video {
        MediaRecorder rec;
        EGLDisplay display;
        EGLSurface movie;
        Surface sink;
        int w,h,frames;
        long base,encoderOrigin,lastPresentation;
        boolean running;
        void open(File target,boolean portrait)throws Exception{
            w=portrait?720:1280;h=portrait?1280:720;
            rec=new MediaRecorder();rec.setVideoSource(MediaRecorder.VideoSource.SURFACE);
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);rec.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
            rec.setVideoSize(w,h);rec.setVideoFrameRate(30);rec.setVideoEncodingBitRate(8500000);
            rec.setOutputFile(target.getAbsolutePath());rec.prepare();sink=rec.getSurface();
            display=EGL14.eglGetCurrentDisplay();
            int[] id=new int[1],n=new int[1];
            EGL14.eglQueryContext(display,EGL14.eglGetCurrentContext(),EGL14.EGL_CONFIG_ID,id,0);
            EGLConfig[] cfg=new EGLConfig[1];
            if(!EGL14.eglChooseConfig(display,new int[]{EGL14.EGL_CONFIG_ID,id[0],EGL14.EGL_NONE},0,cfg,0,1,n,0)||n[0]==0)
                throw new IOException("录像 EGL 配置不可用");
            movie=EGL14.eglCreateWindowSurface(display,cfg[0],sink,new int[]{EGL14.EGL_NONE},0);
            if(movie==null||movie==EGL14.EGL_NO_SURFACE)throw new IOException("录像表面无法建立");
            rec.start();running=true;
        }
        void write(SpaceGl shader,long timestamp)throws IOException{
            EGLSurface back=EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW);
            EGLSurface read=EGL14.eglGetCurrentSurface(EGL14.EGL_READ);
            EGLContext ctx=EGL14.eglGetCurrentContext();
            if(!EGL14.eglMakeCurrent(display,movie,movie,ctx))throw new IOException("无法切换到编码器");
            try{
                shader.camera(w,h);
                // Stagefright can discard samples older than MediaRecorder.start().
                // Anchor camera deltas to the running monotonic clock, not zero.
                if(frames==0){base=timestamp;encoderOrigin=System.nanoTime();}
                long pts=Math.max(lastPresentation+1000L,encoderOrigin+(timestamp-base));
                if(!EGLExt.eglPresentationTimeANDROID(display,movie,pts)||!EGL14.eglSwapBuffers(display,movie))
                    throw new IOException("编码表面写入失败");
                lastPresentation=pts;frames++;
            }finally{
                if(!EGL14.eglMakeCurrent(display,back,read,ctx))throw new IOException("无法恢复取景");
            }
        }
        String close(){
            String failure="";
            try{if(rec!=null&&running)rec.stop();}catch(Exception e){failure=e.toString();}
            running=false;
            if(movie!=null&&movie!=EGL14.EGL_NO_SURFACE)EGL14.eglDestroySurface(display,movie);
            if(sink!=null)sink.release();
            if(rec!=null)rec.release();
            return failure;
        }
    }
}
