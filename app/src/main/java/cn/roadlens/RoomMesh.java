package cn.roadlens;

import java.io.*;
import java.util.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import static java.lang.Math.*;

/** Coordinates in metres relative to a single tracked AR anchor. A depth frame is never
 * replaced by a plane. Empty pixels and discontinuities always stay open. */
final class RoomMesh {
    final boolean persistFaces;
    RoomMesh(){this(true);}
    RoomMesh(boolean persistFaces){this.persistFaces=persistFaces;}
    static final float GRID=.048f;
    static final int LIMIT=180000,MAX_FACES=305000;
    static final class Node {
        float x,y,z,rx,ry,rz;
        int rgb,views=1,index;
        long first,last;
        boolean varied;
        Node(float x,float y,float z,int color,float[] pose,int i,long t){
            this.x=x;this.y=y;this.z=z;rgb=color;index=i;first=last=t;
            rx=pose[12];ry=pose[13];rz=pose[14];
        }
        void observe(float[] m,long t){
            if(t-last<115)return;
            views++;last=t;
            if(varied)return;
            double ax=rx-x,ay=ry-y,az=rz-z,bx=m[12]-x,by=m[13]-y,bz=m[14]-z;
            double dot=(ax*bx+ay*by+az*bz)/sqrt((ax*ax+ay*ay+az*az)*(bx*bx+by*by+bz*bz));
            varied=t-first>=220&&sq(ax-bx)+sq(ay-by)+sq(az-bz)>.0121&&dot<.99863&&dot>.25;
        }
    }
    static double sq(double a){return a*a;}
    static final class Face {
        final Node a,b,c;
        Face(Node a,Node b,Node c){this.a=a;this.b=b;this.c=c;}
    }
    static final class Scan {
        final int w,h;
        final float[] xyz,depth;
        final int[] color;
        final boolean[] supported;
        // Optional display-only coordinates. Raw observations above stay untouched.
        SurfaceGrid.Patch[] surface;
        float[] snap,uv;
        final float[] pose;
        final long time;
        Scan(int w,int h,float[] p,long t){
            this.w=w;this.h=h;pose=p;time=t;int n=w*h;xyz=new float[n*3];depth=new float[n];color=new int[n];supported=new boolean[n];
        }
        // The inverse display view is used as pose here. Reconstruct the
        // exact ray that the preview projection will use, including crop and
        // principal-point offset. The CPU image is only for colour and quality.
        void screenSample(int i,float z,float u,float v,float[] p,int rgb,boolean raw){
            float det=p[0]*p[5]-p[4]*p[1];
            if(!Float.isFinite(det)||abs(det)<1e-7f)return;
            float a=u+p[8],b=v+p[9];
            sample(i,z,(a*p[5]-p[4]*b)/det,(p[1]*a-p[0]*b)/det,rgb,raw);
        }
        void sample(int i,float z,float nx,float ny,int rgb,boolean raw){
            if(!(z>=.24f&&z<=7.5f&&Float.isFinite(nx)&&Float.isFinite(ny)))return;
            float x=z*nx,y=-z*ny;depth[i]=z;color[i]=rgb;supported[i]=raw;
            for(int j=0;j<3;j++)xyz[i*3+j]=pose[j]*x+pose[4+j]*y-pose[8+j]*z+pose[12+j];
        }
    }
    static final class Overlay {
        final int w,h;
        final int[] ids,states,vertexState;
        boolean[] framed;
        int n,seen,raw,confirmed,goal=-1;
        float[] goal3;
        Overlay(int w,int h){
            this.w=w;this.h=h;ids=new int[w*h*6];states=new int[w*h*2];vertexState=new int[w*h];
        }
        float u(int k){return (k%w+.5f)/w;}
        float v(int k){return (k/w+.5f)/h;}
    }
    static long key(float x,float y,float z,float grid){
        return (((long)floor(x/grid)&0x1fffffL)<<42)|(((long)floor(y/grid)&0x1fffffL)<<21)|((long)floor(z/grid)&0x1fffffL);
    }
    final HashMap<Long,Node> nodes=new HashMap<>();
    final LinkedHashMap<Long,Face> faces=new LinkedHashMap<>();
    int varied,frames;boolean full;
    private float[] goal;
    static float dist2(float[] xy,int i,int j){
        float x=xy[3*i]-xy[3*j],y=xy[3*i+1]-xy[3*j+1],z=xy[3*i+2]-xy[3*j+2];return x*x+y*y+z*z;
    }
    Overlay apply(Scan s,boolean eligible){
        int w=s.w,h=s.h;
        Overlay o=new Overlay(w,h);
        Node[] view=new Node[w*h];float best=Float.NEGATIVE_INFINITY;
        if(eligible)frames++;
        for(int i=0;i<w*h;i++){
            if(s.depth[i]==0)continue;
            o.seen++;
            int k=3*i;float x=s.xyz[k],y=s.xyz[k+1],z=s.xyz[k+2];
            long id=key(x,y,z,GRID);
            Node v=nodes.get(id);
            if(s.supported[i]){
                o.raw++;
                if(eligible){
                    if(v==null){
                        if(nodes.size()<LIMIT){v=new Node(x,y,z,s.color[i],s.pose,nodes.size(),s.time);nodes.put(id,v);}
                        else full=true;
                    }else{
                        boolean old=v.varied;v.observe(s.pose,s.time);if(!old&&v.varied)varied++;
                    }
                }
            }
            view[i]=v;o.vertexState[i]=v==null?0:v.varied?3:v.views>1?2:1;
            if(v!=null&&v.varied){o.confirmed++;continue;}
            if(!persistFaces)continue;
            float u=o.u(i),t=o.v(i);
            if(u<.1||u>.9||t<.18||t>.76||u>.67&&t<.35)continue;
            float weight=(float)(-sq(u-.5)-sq(t-.48))+(s.supported[i]?.12f:0)+(v!=null?.06f:0);
            if(goal!=null&&sq(x-goal[0])+sq(y-goal[1])+sq(z-goal[2])<.008)weight+=.55f;
            if(weight>best){best=weight;o.goal=i;}
        }
        if(o.goal>=0){int k=3*o.goal;goal=new float[]{s.xyz[k],s.xyz[k+1],s.xyz[k+2]};o.goal3=goal;}else goal=null;
        for(int y=0;y<h-1;y++)for(int x=0;x<w-1;x++){
            int a=y*w+x,b=a+1,c=a+w,d=c+1;
            boolean splitAD;
            if(persistFaces){
                splitAD=abs(s.depth[a]-s.depth[d])<=abs(s.depth[b]-s.depth[c]);
            }else{
                float lo=min(min(s.depth[a],s.depth[b]),min(s.depth[c],s.depth[d]));
                float hi=max(max(s.depth[a],s.depth[b]),max(s.depth[c],s.depth[d]));
                if(lo<=0||hi-lo>.058f+lo*.055f)continue;
                // Keep both guide centroids off the previous shared edge. Even
                // small depth noise can reverse which diagonal has less Z change.
                // Use the other diagonal only if this one fails the length gate.
                float cap=.066f+.077f*lo;
                splitAD=dist2(s.xyz,a,d)<=cap*cap;
                if(!splitAD&&dist2(s.xyz,b,c)>cap*cap)continue;
            }
            if(splitAD){
                triangle(s,view,o,a,c,d,eligible);triangle(s,view,o,a,d,b,eligible);
            }else{triangle(s,view,o,a,c,b,eligible);triangle(s,view,o,b,c,d,eligible);}
        }
        return o;
    }
    void triangle(Scan s,Node[] view,Overlay o,int i,int j,int k,boolean active){
        float z=min(s.depth[i],min(s.depth[j],s.depth[k]));
        if(z<=0||max(s.depth[i],max(s.depth[j],s.depth[k]))-z>.058f+z*.055f)return;
        float cap=.066f+.077f*z;
        if(max(dist2(s.xyz,i,j),max(dist2(s.xyz,i,k),dist2(s.xyz,j,k)))>cap*cap)return;
        Node a=view[i],b=view[j],c=view[k];
        int state=0;
        if(a!=null&&b!=null&&c!=null){
            state=(a.varied&&b.varied&&c.varied)?3:(min(a.views,min(b.views,c.views))>=2?2:1);
        }
        o.ids[o.n*3]=i;o.ids[o.n*3+1]=j;o.ids[o.n*3+2]=k;o.states[o.n++]=state;
        if(!persistFaces||!active||state<2||a==b||a==c||b==c)return;
        if(faces.size()>=MAX_FACES){full=true;return;}
        long id=key((a.x+b.x+c.x)/3,(a.y+b.y+c.y)/3,(a.z+b.z+c.z)/3,.023f);
        if(!faces.containsKey(id))faces.put(id,new Face(a,b,c));
    }
    static void writeVertex(DataOutputStream out,Node v)throws IOException{
        for(float f:new float[]{v.x,v.y,v.z})out.writeInt(Integer.reverseBytes(Float.floatToIntBits(f)));
        out.writeByte(v.rgb>>16);out.writeByte(v.rgb>>8);out.writeByte(v.rgb);out.writeByte(v.varied?2:v.views>=2?1:0);
    }
    void save(File file)throws IOException{
        if(faces.isEmpty())return;
        File tmp=new File(file.getParentFile(),file.getName()+".tmp");
        String header="ply\nformat binary_little_endian 1.0\ncomment local AR anchor in metres; state 0 single, 1 repeated, 2 varied\n"+
            "element vertex "+nodes.size()+"\nproperty float x\nproperty float y\nproperty float z\nproperty uchar red\nproperty uchar green\nproperty uchar blue\nproperty uchar state\n"+
            "element face "+faces.size()+"\nproperty list uchar int vertex_indices\nend_header\n";
        try(DataOutputStream out=new DataOutputStream(new BufferedOutputStream(new FileOutputStream(tmp)))){
            out.write(header.getBytes(StandardCharsets.US_ASCII));
            Node[] ordered=new Node[nodes.size()];for(Node v:nodes.values())ordered[v.index]=v;
            for(Node v:ordered)writeVertex(out,v);
            for(Face f:faces.values()){out.writeByte(3);out.writeInt(Integer.reverseBytes(f.a.index));out.writeInt(Integer.reverseBytes(f.b.index));out.writeInt(Integer.reverseBytes(f.c.index));}
        }
        if(!tmp.renameTo(file))throw new IOException("写入局部网格失败");
    }
    static final class Model {
        FloatBuffer vertices;
        int n;
        final float[] center=new float[3];float radius;
        static Model read(File source)throws IOException{
            Model model=new Model();
            try(RandomAccessFile in=new RandomAccessFile(source,"r")){
                if(!"ply".equals(in.readLine())||!"format binary_little_endian 1.0".equals(in.readLine()))throw new IOException("不支持的网格文件");
                int count=0,fn=0;
                while(true){
                    String line=in.readLine();
                    if(line==null||in.getFilePointer()>2048)throw new IOException("网格头错误");
                    if(line.startsWith("element vertex "))count=Integer.parseInt(line.substring(15));
                    if(line.startsWith("element face "))fn=Integer.parseInt(line.substring(13));
                    if("end_header".equals(line))break;
                }
                if(count<3||fn<1||count>LIMIT||fn>MAX_FACES||in.length()-in.getFilePointer()!=count*16L+fn*13L)throw new IOException("网格长度异常");
                byte[] raw=new byte[(int)(in.length()-in.getFilePointer())];in.readFully(raw);
                ByteBuffer b=ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
                model.n=fn*3;model.vertices=ByteBuffer.allocateDirect(model.n*28).order(ByteOrder.nativeOrder()).asFloatBuffer();
                float[] lo={Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY},hi={-lo[0],-lo[1],-lo[2]};
                b.position(count*16);
                for(int i=0;i<fn;i++){
                    if(b.get()!=3)throw new IOException("非三角网格");
                    for(int j=0;j<3;j++){
                        int p=b.getInt();if(p<0||p>=count)throw new IOException("网格索引越界");int at=p*16;
                        for(int k=0;k<3;k++){
                            float v=b.getFloat(at+4*k);if(!Float.isFinite(v))throw new IOException("无效顶点");
                            lo[k]=min(lo[k],v);hi[k]=max(hi[k],v);model.vertices.put(v);
                        }
                        for(int k=0;k<3;k++)model.vertices.put((b.get(at+12+k)&255)/255f);
                        model.vertices.put(b.get(at+15));
                    }
                }
                for(int k=0;k<3;k++){model.center[k]=(hi[k]+lo[k])/2;model.radius=max(model.radius,(hi[k]-lo[k])*.5f);}
                model.vertices.position(0);
            }
            return model;
        }
    }
}
