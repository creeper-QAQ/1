package cn.roadlens;

import java.nio.FloatBuffer;
import static android.opengl.GLES20.*;

/** Drawn only onto the restored preview surface, after encoding clean video. */
final class GuidePainter {
    static final int STRIDE=9;
    final FloatBuffer vertices=SpaceGl.buf(56*56*2*3*STRIDE);
    int program,clip,elapsed,focus,count;
    long staged;
    void init(){
        program=SpaceGl.program(
            "attribute vec3 position; attribute vec3 tri; attribute vec3 signalData; uniform mat4 clip;"+
            "varying mediump vec3 b; varying mediump vec3 phase;"+
            "void main(){b=tri; phase=signalData; gl_Position=clip*vec4(position,1.);}",
            "precision mediump float; varying vec3 b; varying vec3 phase; uniform float elapsed; uniform float focus;"+
            "void main(){"+
            "float e=min(b.x,min(b.y,b.z));"+
            "if(phase.z>0.5){"+
            "  float rim=step(1.5,phase.z);"+
            "  float dotMask=smoothstep(.222,.303,e);"+
            "  float a=focus*(.065+.76*dotMask)+rim*(.05+.18*(1.-smoothstep(.004,.035,e)));"+
            "  if(a<.003)discard; gl_FragColor=vec4(1.,.637,.19,a); return;"+
            "}"+
            "if(focus>.5)discard;"+
            "float t=phase.x+elapsed; if(t<0.)discard;"+
            "float glow=1.-smoothstep(.14,.66,t);"+
            "float reach=smoothstep(0.,.21,t);"+
            "if(e<(1.-reach)*.3333)discard;"+
            "float line=1.-smoothstep(.003,.035+glow*.022,e);"+
            "vec3 hue=.755+.235*cos(vec3(.45,2.55,4.65)+phase.y+glow*1.55);"+
            "vec3 rgb=mix(vec3(.965,.99,1.),hue,glow);"+
            "float a=.024+line*.44+glow*(.48-.205*line);"+
            "gl_FragColor=vec4(rgb,a);}");
        clip=glGetUniformLocation(program,"clip");elapsed=glGetUniformLocation(program,"elapsed");
        focus=glGetUniformLocation(program,"focus");count=0;
    }
    void begin(long ms){vertices.clear();staged=ms;count=0;}
    void add(float[] xyz,int[] ids,int face,float age,int mode){
        int k=3*ids[3*face];
        float hue=(1.65f*xyz[k]+2.28f*xyz[k+1]-.97f*xyz[k+2])%6.283185f;
        for(int i=0;i<3;i++){
            int j=3*ids[3*face+i];
            vertices.put(xyz[j]).put(xyz[j+1]).put(xyz[j+2]);
            vertices.put(i==0?1f:0f).put(i==1?1f:0f).put(i==2?1f:0f);
            vertices.put(age).put(hue).put(mode);
        }
        count+=3;
    }
    void stage(RoomMesh.Scan s,RoomMesh.Overlay o,SweepGuide g){
        begin(s.time);
        if(g.marked==0)return;
        RoomOverview h=g.history;
        for(int i=0;i<h.visible;i++){
            int id=h.live[i];
            if(g.born[id]!=0)add(h.xyz,h.indices,id,g.age(id,s.time)*.001f,0);
        }
        for(int j=0;j<o.n;j++)if(!g.seen(j)){
            int k=SweepGuide.base(o,j);
            add(s.xyz,o.ids,j,0,g.nearBoundary(k,s.w,s.h)?2:1);
        }
    }
    void draw(float[] mvp,int width,int height,long ms,boolean gapsOnly){
        glViewport(0,0,width,height);
        if(count==0)return;
        glBindBuffer(GL_ARRAY_BUFFER,0);
        glEnable(GL_BLEND);glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);glUseProgram(program);
        glUniformMatrix4fv(clip,1,false,mvp,0);
        glUniform1f(elapsed,Math.max(0,Math.min(ms-staged,1000))*.001f);
        glUniform1f(focus,gapsOnly?1:0);
        SpaceGl.attr(program,"position",vertices,3,STRIDE,0);
        SpaceGl.attr(program,"tri",vertices,3,STRIDE,3);
        SpaceGl.attr(program,"signalData",vertices,3,STRIDE,6);
        glDrawArrays(GL_TRIANGLES,0,count);
        glDisableVertexAttribArray(glGetAttribLocation(program,"position"));
        glDisableVertexAttribArray(glGetAttribLocation(program,"tri"));
        glDisableVertexAttribArray(glGetAttribLocation(program,"signalData"));
        glDisable(GL_BLEND);
    }
}
