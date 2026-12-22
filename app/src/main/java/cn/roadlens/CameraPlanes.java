package cn.roadlens;

import android.media.Image;
import com.google.ar.core.Coordinates2d;
import com.google.ar.core.Frame;
import java.nio.*;
import static android.opengl.GLES20.*;

/** Fallback for external textures that read as black on some camera/GL combinations.
 * Use the same AR camera's current CPU planes, with ARCore's actual display crop. */
final class CameraPlanes {
    final int[] ids=new int[3];
    final int[] width=new int[3],height=new int[3];
    final int[] units=new int[3];
    final FloatBuffer uv=SpaceGl.buf(8);
    final float[] coords=new float[8];
    final ByteBuffer pixel=ByteBuffer.allocateDirect(4);
    int program;
    ByteBuffer copy;
    static final float[] PROBES={.5f,.5f,.25f,.25f,.75f,.75f,.75f,.25f,.25f,.75f};
    void init(){
        String vs="attribute vec2 p,tex; varying vec2 uv; void main(){gl_Position=vec4(p,0.,1.);uv=tex;}";
        String fs="precision mediump float; varying vec2 uv; uniform sampler2D ly,lu,lv;"+
            "void main(){float y=1.16438*(texture2D(ly,uv).r-.062745);"+
            "float u=texture2D(lu,uv).r-.50196; float v=texture2D(lv,uv).r-.50196;"+
            "gl_FragColor=vec4(y+1.59603*v,y-.39176*u-.81297*v,y+2.01723*u,1.);}";
        program=SpaceGl.program(vs,fs);
        glGenTextures(3,ids,0);
        for(int j=0;j<3;j++){
            units[j]=glGetUniformLocation(program,new String[]{"ly","lu","lv"}[j]);
            glBindTexture(GL_TEXTURE_2D,ids[j]);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
        }
    }
    void transform(Frame f,SpaceGl gl){
        f.transformCoordinates2d(Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES,gl.corners,Coordinates2d.IMAGE_NORMALIZED,coords);
        uv.clear();uv.put(coords);
    }
    void receive(Frame f,Image image,SpaceGl gl){
        if(program==0)init();
        transform(f,gl);
        glPixelStorei(GL_UNPACK_ALIGNMENT,1);
        for(int k=0;k<3;k++){
            DepthSamples.Plane plane=new DepthSamples.Plane(image,k);
            int w=k==0?image.getWidth():(image.getWidth()+1)/2;
            int h=k==0?image.getHeight():(image.getHeight()+1)/2;
            ByteBuffer src=plane.bytes;
            if(plane.row==w&&plane.step==1&&src.isDirect()&&src.remaining()>=w*h){
                upload(k,w,h,src);
            }else{
                if(copy==null||copy.capacity()<w*h)copy=ByteBuffer.allocateDirect(w*h);
                copy.clear();
                for(int y=0;y<h;y++){
                    int start=plane.origin+plane.row*y;
                    if(plane.step==1){
                        src.limit(start+w);src.position(start);copy.put(src);
                    }else for(int x=0;x<w;x++)copy.put(src.get(start+x*plane.step));
                }
                copy.flip();upload(k,w,h,copy);
            }
        }
        glPixelStorei(GL_UNPACK_ALIGNMENT,4);
    }
    void upload(int k,int w,int h,ByteBuffer raw){
        glBindTexture(GL_TEXTURE_2D,ids[k]);
        if(width[k]!=w||height[k]!=h){
            glTexImage2D(GL_TEXTURE_2D,0,GL_LUMINANCE,w,h,0,GL_LUMINANCE,GL_UNSIGNED_BYTE,raw);
            width[k]=w;height[k]=h;
        }else glTexSubImage2D(GL_TEXTURE_2D,0,0,0,w,h,GL_LUMINANCE,GL_UNSIGNED_BYTE,raw);
    }
    void draw(FloatBuffer quad){
        glUseProgram(program);
        for(int j=0;j<3;j++){
            glActiveTexture(GL_TEXTURE0+j);glBindTexture(GL_TEXTURE_2D,ids[j]);glUniform1i(units[j],j);
        }
        glActiveTexture(GL_TEXTURE0);
        SpaceGl.attr(program,"p",quad,2,0,0);SpaceGl.attr(program,"tex",uv,2,0,0);
        glDrawArrays(GL_TRIANGLE_STRIP,0,4);
        glDisableVertexAttribArray(glGetAttribLocation(program,"p"));glDisableVertexAttribArray(glGetAttribLocation(program,"tex"));
    }
    // Read the undecorated preview only during startup or a short post-start check.
    // Darkness in both camera sources is not an external texture failure.
    boolean mismatch(Frame frame,Image image,SpaceGl gl,int w,int h){
        transform(frame,gl);int hits=0;
        DepthSamples.Plane y=new DepthSamples.Plane(image,0);
        for(int k=0;k<PROBES.length;k+=2){
            float x=PROBES[k],t=PROBES[k+1];
            int ix=(int)((coords[0]+(coords[2]-coords[0])*x+(coords[4]-coords[0])*t)*image.getWidth());
            int iy=(int)((coords[1]+(coords[3]-coords[1])*x+(coords[5]-coords[1])*t)*image.getHeight());
            if(ix<0||iy<0||ix>=image.getWidth()||iy>=image.getHeight()||y.byteAt(ix,iy)<52)continue;
            pixel.clear();
            glReadPixels((int)(x*w),(int)(t*h),1,1,GL_RGBA,GL_UNSIGNED_BYTE,pixel);
            if(((pixel.get(0)|pixel.get(1)|pixel.get(2))&255)>7)return false;
            hits++;
        }
        return hits>=3;
    }
}
