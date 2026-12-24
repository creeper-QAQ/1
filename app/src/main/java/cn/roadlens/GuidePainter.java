package cn.roadlens;

import java.nio.FloatBuffer;
import static android.opengl.GLES20.*;

/** Preview pass only. Mesh edges on irregular objects, a continuous metric
 * triangular pattern on measured planes. Colour is a short, one-shot front. */
final class GuidePainter {
    static final int STRIDE=8;
    final FloatBuffer vertices=SpaceGl.buf((RoomOverview.MAX_LIVE+56*56*4)*3*STRIDE);
    int program,clip,opacity,focus,pixels,count,elapsed,colour,planeFaces;
    long staged,mutedThrough;
    boolean colourEnabled=true,hasNewOutline;
    String vs="attribute vec3 position; attribute vec3 tri; attribute float mode,age; uniform mat4 clip;"+
            "varying mediump vec3 b; varying mediump float kind,clockAt,tone;"+
            "void main(){b=tri;kind=mode;clockAt=age;"+
            "tone=dot(position,vec3(.75,.48,-.56));gl_Position=clip*vec4(position,1.);}";
    String fs(boolean derivatives){
        return (derivatives?"#extension GL_OES_standard_derivatives : enable\n":"")+
            "precision mediump float; varying vec3 b; varying float kind,clockAt,tone;"+
            "uniform float opacity,focus,pixels,elapsed,colour;"+
            "void main(){"+
            // Take derivatives before wrapping at grid boundaries.
            (derivatives?"vec3 fw=max(fwidth(b),vec3(.0001));":"vec3 fw=vec3(.035714);")+
            "bool plane=kind>3.5;"+
            "vec3 edges=plane?abs(fract(b+.5)-.5):b;"+
            "vec3 dist=edges/fw;float d=min(dist.x,min(dist.y,dist.z))/pixels;"+
            "if(kind>1.5&&!plane){"+
            "  if(focus<.5)discard;"+
            "  gl_FragColor=vec4(1.,.65,.20,opacity*(kind>2.5?.34:.215));return;"+
            "}"+
            "if(focus>.5)discard;"+
            "float line=1.-smoothstep(.15,1.28,d);"+
            "float rim=1.-smoothstep(.5,1.94,d);"+
            "float strength=plane?(kind>5.5?.44:(kind>4.5?.5:1.)):(kind<.5?1.:.44);"+
            "if(plane)strength*=1.-smoothstep(.080,.24,max(fw.x,max(fw.y,fw.z)));"+
            "float t=clockAt+elapsed;"+
            "float front=colour*smoothstep(0.,.068,t)*(1.-smoothstep(.080,.31,t));"+
            "float band=front*(1.-smoothstep(1.,3.6,d));"+
            "if(rim<.002&&band<.002)discard;"+
            "vec3 ink=kind>5.5?vec3(.38,.91,1.):vec3(.95,1.,1.);"+
            "vec3 wire=mix(vec3(.055,.15,.17),ink,smoothstep(.04,.47,line));"+
            "float white=strength*(line*.415+rim*.105);"+
            "float hue=.5+.5*sin(3.9*tone);"+
            "vec3 tint=mix(vec3(.19,.99,.86),vec3(.79,.62,1.),smoothstep(0.,.64,hue));"+
            "tint=mix(tint,vec3(1.,.87,.49),smoothstep(.64,1.,hue));"+
            "float accent=.52*band*strength;"+
            "float a=white+accent*(1.-white);"+
            "gl_FragColor=vec4(mix(wire,tint,accent/max(a,.001)),opacity*a);}";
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
        elapsed=glGetUniformLocation(program,"elapsed");colour=glGetUniformLocation(program,"colour");
        focus=glGetUniformLocation(program,"focus");pixels=glGetUniformLocation(program,"pixels");count=0;
    }
    void begin(long ms){vertices.clear();staged=ms;count=planeFaces=0;hasNewOutline=false;}
    void add(float[] xyz,int[] ids,int face,int mode){add(xyz,ids,face,mode,null,1);}
    void add(float[] xyz,int[] ids,int face,int mode,float[] uv,float age){
        // Use small local coordinates to preserve subpixel precision on GLES2.
        int k=2*ids[3*face];
        float x=uv==null?0:(float)Math.floor(uv[k]),y=uv==null?0:(float)Math.floor(uv[k+1]);
        if(uv!=null)planeFaces++;
        for(int i=0;i<3;i++){
            int vertex=ids[3*face+i],j=3*vertex;
            vertices.put(xyz[j]).put(xyz[j+1]).put(xyz[j+2]);
            if(uv!=null){
                float u=uv[2*vertex]-x,v=uv[2*vertex+1]-y;
                vertices.put(u).put(v).put(u+v);
            }else vertices.put(i==0?1f:0f).put(i==1?1f:0f).put(i==2?1f:0f);
            vertices.put(mode).put(age);
        }
        count+=3;
    }
    private void surface(SweepGuide g,int id,long ms){
        RoomOverview h=g.history;
        boolean confirmed=g.born[id]!=0;
        if(!confirmed&&(g.first[id]==0||ms-g.first[id]>=430||!h.measured(id)))return;
        if(!confirmed&&g.first[id]==ms)hasNewOutline=true;
        boolean plane=h.planar(id);
        add(h.xyz,h.indices,id,(plane?4:0)+(confirmed?0:1),plane?h.uv:null,
                g.born[id]>mutedThrough?g.frontier.age(id,ms):1);
    }
    void preview(RoomMesh.Scan s,RoomMesh.Overlay o){
        begin(s.time);
        if(s.surface==null)return;
        for(int j=0;j<o.n;j++){
            int k=3*j;
            SurfaceGrid.Patch p=s.surface[o.ids[k]];
            if(p!=null&&p==s.surface[o.ids[k+1]]&&p==s.surface[o.ids[k+2]])
                add(s.snap,o.ids,j,6,s.uv,1);
        }
    }
    void stage(RoomMesh.Scan s,RoomMesh.Overlay o,SweepGuide g){
        begin(s.time);
        RoomOverview h=g.history;
        for(int i=0;i<h.visible;i++)surface(g,h.live[i],s.time);
        for(int j=h.existing;j<h.faces;j++)surface(g,j,s.time);
        for(int j=0;j<o.n;j++)if(!g.seen(j)){
            int k=SweepGuide.base(o,j);
            if(g.gaps[k])add(s.xyz,o.ids,j,g.nearBoundary(k,s.w,s.h)?3:2);
        }
    }
    void draw(float[] mvp,int width,int height,long ms,boolean gapsOnly){
        glViewport(0,0,width,height);
        // Do not resume an old pulse when returning from a muted or gap view.
        if(!colourEnabled||gapsOnly)mutedThrough=ms;
        if(count==0)return;
        float alpha=Math.min(1f,(470f-(ms-staged))/210f);
        if(alpha<=0)return;
        glBindBuffer(GL_ARRAY_BUFFER,0);
        glEnable(GL_BLEND);glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);glUseProgram(program);
        glUniformMatrix4fv(clip,1,false,mvp,0);
        glUniform1f(elapsed,Math.max(0,ms-staged)*.001f);
        glUniform1f(colour,colourEnabled&&staged>mutedThrough?1:0);
        glUniform1f(opacity,alpha);glUniform1f(focus,gapsOnly?1:0);
        glUniform1f(pixels,Math.max(.75f,Math.min(1.8f,Math.min(width,height)/1050f)));
        SpaceGl.attr(program,"position",vertices,3,STRIDE,0);
        SpaceGl.attr(program,"tri",vertices,3,STRIDE,3);
        SpaceGl.attr(program,"mode",vertices,1,STRIDE,6);
        SpaceGl.attr(program,"age",vertices,1,STRIDE,7);
        glDrawArrays(GL_TRIANGLES,0,count);
        glDisableVertexAttribArray(glGetAttribLocation(program,"position"));
        glDisableVertexAttribArray(glGetAttribLocation(program,"tri"));
        glDisableVertexAttribArray(glGetAttribLocation(program,"mode"));
        glDisableVertexAttribArray(glGetAttribLocation(program,"age"));
        glDisable(GL_BLEND);
    }
}
