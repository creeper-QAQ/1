package cn.roadlens;

import java.nio.FloatBuffer;
import static android.opengl.GLES20.*;

/** A quiet, anti-aliased wire drawn only over the camera preview. Each triangle
 * keeps its anchor vertices. Neither screen-space ownership nor age restarts it. */
final class GuidePainter {
    static final int STRIDE=7;
    final FloatBuffer vertices=SpaceGl.buf((RoomOverview.MAX_LIVE+56*56*4)*3*STRIDE);
    int program,clip,opacity,focus,pixels,count;
    long staged;
    String vs="attribute vec3 position; attribute vec3 tri; attribute float mode; uniform mat4 clip;"+
            "varying mediump vec3 b; varying mediump float kind;"+
            "void main(){b=tri;kind=mode;gl_Position=clip*vec4(position,1.);}";
    String fs(boolean derivatives){
        return (derivatives?"#extension GL_OES_standard_derivatives : enable\n":"")+
            "precision mediump float; varying vec3 b; varying float kind;"+
            "uniform float opacity; uniform float focus; uniform float pixels;"+
            "void main(){"+
            (derivatives?"vec3 dist=b/max(fwidth(b),vec3(.0001));":"vec3 dist=b*28.;")+
            "float d=min(dist.x,min(dist.y,dist.z))/pixels;"+
            "if(kind>1.5){"+
            "  if(focus<.5)discard;"+
            "  gl_FragColor=vec4(1.,.65,.20,opacity*(kind>2.5?.34:.215));return;"+
            "}"+
            "if(focus>.5)discard;"+
            "float line=1.-smoothstep(.15,1.28,d);"+
            "float rim=1.-smoothstep(.5,1.94,d);"+
            "if(rim<.002)discard;"+
            "float strength=kind<.5?1.:.44;"+
            "vec3 color=mix(vec3(.055,.15,.17),vec3(.95,1.,1.),smoothstep(.04,.47,line));"+
            "gl_FragColor=vec4(color,opacity*strength*(line*.415+rim*.105));}";
    }
    void init(){
        String ex=glGetString(GL_EXTENSIONS);
        boolean derivative=ex!=null&&ex.contains("GL_OES_standard_derivatives");
        try{program=SpaceGl.program(vs,fs(derivative));}
        catch(IllegalStateException problem){
            if(!derivative)throw problem;
            program=SpaceGl.program(vs,fs(false));
        }
        clip=glGetUniformLocation(program,"clip");opacity=glGetUniformLocation(program,"opacity");
        focus=glGetUniformLocation(program,"focus");pixels=glGetUniformLocation(program,"pixels");count=0;
    }
    void begin(long ms){vertices.clear();staged=ms;count=0;}
    void add(float[] xyz,int[] ids,int face,int mode){
        for(int i=0;i<3;i++){
            int j=3*ids[3*face+i];
            vertices.put(xyz[j]).put(xyz[j+1]).put(xyz[j+2]);
            vertices.put(i==0?1f:0f).put(i==1?1f:0f).put(i==2?1f:0f).put(mode);
        }
        count+=3;
    }
    private void surface(SweepGuide g,int id,long ms){
        RoomOverview h=g.history;
        if(g.born[id]!=0)add(h.xyz,h.indices,id,0);
        else if(g.first[id]!=0&&ms-g.first[id]<430&&h.measured(id))add(h.xyz,h.indices,id,1);
    }
    void stage(RoomMesh.Scan s,RoomMesh.Overlay o,SweepGuide g){
        begin(s.time);
        RoomOverview h=g.history;
        for(int i=0;i<h.visible;i++)surface(g,h.live[i],s.time);
        // Show a faint preview on the first actual observation without granting
        // credit. New faces are not in the reprojected list until next frame.
        for(int j=h.existing;j<h.faces;j++)surface(g,j,s.time);
        for(int j=0;j<o.n;j++)if(!g.seen(j)){
            int k=SweepGuide.base(o,j);
            if(g.gaps[k])add(s.xyz,o.ids,j,g.nearBoundary(k,s.w,s.h)?3:2);
        }
    }
    void draw(float[] mvp,int width,int height,long ms,boolean gapsOnly){
        glViewport(0,0,width,height);
        if(count==0)return;
        // Missing updates fade out while tracking is still valid. Loss of pose
        // and a measured foreground object hide the old pass immediately.
        float alpha=Math.min(1f,(470f-(ms-staged))/210f);
        if(alpha<=0)return;
        glBindBuffer(GL_ARRAY_BUFFER,0);
        glEnable(GL_BLEND);glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);glUseProgram(program);
        glUniformMatrix4fv(clip,1,false,mvp,0);
        glUniform1f(opacity,alpha);glUniform1f(focus,gapsOnly?1:0);
        glUniform1f(pixels,Math.max(.75f,Math.min(1.8f,Math.min(width,height)/1050f)));
        SpaceGl.attr(program,"position",vertices,3,STRIDE,0);
        SpaceGl.attr(program,"tri",vertices,3,STRIDE,3);
        SpaceGl.attr(program,"mode",vertices,1,STRIDE,6);
        glDrawArrays(GL_TRIANGLES,0,count);
        glDisableVertexAttribArray(glGetAttribLocation(program,"position"));
        glDisableVertexAttribArray(glGetAttribLocation(program,"tri"));
        glDisableVertexAttribArray(glGetAttribLocation(program,"mode"));
        glDisable(GL_BLEND);
    }
}
