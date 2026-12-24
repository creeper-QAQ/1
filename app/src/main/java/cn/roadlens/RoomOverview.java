package cn.roadlens;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import static java.lang.Math.*;

/** Fast local surface sketch. The smoothed depth layer is deliberately independent
 * of the raw-confidence / repeated-view model. It can never promote a verified point.
 * Reproject previous triangles against today's depth samples, so revisiting a surface
 * retains its world-space edges instead of stamping a new screen grid on every frame. */
final class RoomOverview {
    static final int MAX_VERTS=104000, MAX_TRI=145000, MAX_LIVE=12288;
    // A bounded, display-only grace period for a depth sample dropping out.
    // Measured occlusion always wins. A held point cannot create evidence.
    static final int HOLD_MS=260;
    final long[] lastMatch=new long[MAX_VERTS];
    private final byte[] validity=new byte[MAX_VERTS];
    boolean measured(int id){
        int j=3*id;
        return validity[indices[j]]==2&&validity[indices[j+1]]==2&&validity[indices[j+2]]==2;
    }
    boolean limited;
    final float[] xyz=new float[MAX_VERTS*3];
    final int[] rgb=new int[MAX_VERTS],indices=new int[MAX_TRI*3];
    private final float[] px=new float[MAX_VERTS],py=new float[MAX_VERTS];
    private final int[] nearest=new int[MAX_VERTS];
    int vertices,faces,visible,updates,existing;
    boolean full;
    int[] live=new int[0],level=new int[0];
    boolean[] covered=new boolean[0];
    // Maps each current sample to a depth-matched world triangle, or -1 for a gap.
    int[] owner=new int[0];
    private int[] vertex,first,second;
    private float[] centerX,centerY;
    private void buffers(int n){
        if(covered.length>=2*n)return;
        covered=new boolean[2*n];owner=new int[2*n];
        live=new int[MAX_LIVE];level=new int[MAX_LIVE];
        centerX=new float[2*n];centerY=new float[2*n];
        vertex=new int[n];first=new int[n];second=new int[n];
    }
    private int emit(RoomMesh.Scan s,int k){
        if(vertex[k]>=0)return vertex[k];
        int id=vertices++;
        vertex[k]=id;rgb[id]=s.color[k];validity[id]=2;lastMatch[id]=s.time;
        System.arraycopy(s.xyz,3*k,xyz,3*id,3);
        return id;
    }
    private void project(RoomMesh.Scan s,float[] m){
        int w=s.w,h=s.h;
        for(int i=0;i<vertices;i++){
            nearest[i]=-1;validity[i]=0;
            float x=xyz[3*i],y=xyz[3*i+1],z=xyz[3*i+2];
            float d=m[3]*x+m[7]*y+m[11]*z+m[15];
            if(!(d>=.22f&&d<7.7f))continue;
            float u=m[0]*x+m[4]*y+m[8]*z+m[12];
            if(abs(u)>d*(1+2f/w))continue;
            float v=m[1]*x+m[5]*y+m[9]*z+m[13];
            if(abs(v)>d*(1+2f/h))continue;
            float a=(1+u/d)*(.5f*w),b=(1-v/d)*(.5f*h);
            int k=min(h-1,max(0,(int)b))*w+min(w-1,max(0,(int)a));
            float observed=s.depth[k],err=observed-d;
            boolean recent=lastMatch[i]>0&&s.time>=lastMatch[i]&&s.time-lastMatch[i]<=HOLD_MS;
            float bound=.066f+.044f*d;
            if(observed>0&&abs(err)<=bound){
                validity[i]=2;lastMatch[i]=s.time;
            }else if(recent&&(observed<=0||(err>bound&&err<bound*1.30f))){
                validity[i]=1;
            }else continue;
            nearest[i]=k;px[i]=a-.5f;py[i]=b-.5f;
        }
    }
    private boolean cover(int face,int id,float ax,float ay,float bx,float by,float cx,float cy,float area){
        if(id<0||covered[id])return false;
        float x=centerX[id]-ax,y=centerY[id]-ay;
        float b=(x*cy-y*cx)/area,c=(bx*y-by*x)/area;
        // Accept shared edges once. Rejecting both neighbours made a one-third
        // cell movement invalidate a whole wall. Emission already requires all
        // four corners, so missing depth cannot be filled by half a new quad.
        if(!(b>=-.0002f&&c>=-.0002f&&b+c<=1.0002f))return false;
        covered[id]=true;owner[id]=face;return true;
    }
    void update(RoomMesh.Scan s,RoomMesh.Overlay o,float[] projection,boolean collect){
        int w=s.w,h=s.h;
        visible=0;limited=false;existing=faces;
        buffers(w*h);
        Arrays.fill(owner,-1);Arrays.fill(covered,false);Arrays.fill(first,-1);Arrays.fill(second,-1);Arrays.fill(vertex,-1);
        if(o.n==0)return;
        for(int j=0;j<o.n;j++){
            int a=o.ids[j*3],b=o.ids[j*3+1],c=o.ids[j*3+2];
            int base=min(a/w,min(b/w,c/w))*w+min(a%w,min(b%w,c%w));
            if(first[base]<0)first[base]=j;else second[base]=j;
            centerX[j]=(a%w+b%w+c%w)/3f;centerY[j]=(a/w+b/w+c/w)/3f;
        }
        project(s,projection);
        // Only draw old geometry where the current frame still has a matching,
        // continuous surface. A new foreground surface hides the old one.
        for(int j=0;j<faces;j++){
            int a=indices[3*j],b=indices[3*j+1],c=indices[3*j+2];
            if(nearest[a]<0||nearest[b]<0||nearest[c]<0)continue;
            float ax=px[a],ay=py[a],bx=px[b]-ax,by=py[b]-ay,cx=px[c]-ax,cy=py[c]-ay;
            float area=bx*cy-cx*by;
            if(abs(area)<.09f||max(max(abs(bx),abs(by)),max(abs(cx),abs(cy)))>4.5f)continue;
            int x0=max(0,(int)min(ax,min(px[b],px[c]))),x1=min(w-2,(int)max(ax,max(px[b],px[c])));
            int y0=max(0,(int)min(ay,min(py[b],py[c]))),y1=min(h-2,(int)max(ay,max(py[b],py[c])));
            if(x0>x1||y0>y1||max(ax,max(px[b],px[c]))<=.0001f||max(ay,max(py[b],py[c]))<=.0001f
                    ||min(ax,min(px[b],px[c]))>=w-1.0001f||min(ay,min(py[b],py[c]))>=h-1.0001f)continue;
            // Drawing an existing world triangle is independent from claiming
            // (or not claiming) a centroid of this frame's moving sample grid.
            if(visible<MAX_LIVE){
                live[visible]=j;
                level[visible++]=min(o.vertexState[nearest[a]],min(o.vertexState[nearest[b]],o.vertexState[nearest[c]]));
            }else limited=true;
            for(int y=y0;y<=y1;y++)for(int x=x0;x<=x1;x++){
                int k=y*w+x;
                cover(j,first[k],ax,ay,bx,by,cx,cy,area);
                cover(j,second[k],ax,ay,bx,by,cx,cy,area);
            }
        }
        if(!collect)return;
        updates++;
        for(int j=0;j<o.n;j++){
            if(covered[j])continue;
            if(faces>=MAX_TRI||vertices+3>MAX_VERTS){full=true;break;}
            owner[j]=faces;
            for(int k=0;k<3;k++)indices[3*faces+k]=emit(s,o.ids[3*j+k]);
            faces++;
        }
    }
    void save(File file)throws IOException{
        if(faces==0)return;
        File tmp=new File(file.getParentFile(),file.getName()+".tmp");
        String header="ply\nformat binary_little_endian 1.0\ncomment overview from filtered depth in metres, unverified, local Y up\n"+
            "element vertex "+vertices+"\nproperty float x\nproperty float y\nproperty float z\nproperty uchar red\nproperty uchar green\nproperty uchar blue\nproperty uchar state\n"+
            "element face "+faces+"\nproperty list uchar int vertex_indices\nend_header\n";
        try(DataOutputStream out=new DataOutputStream(new BufferedOutputStream(new FileOutputStream(tmp)))){
            out.write(header.getBytes(StandardCharsets.US_ASCII));
            for(int i=0;i<vertices;i++){
                for(int a=0;a<3;a++)out.writeInt(Integer.reverseBytes(Float.floatToIntBits(xyz[3*i+a])));
                out.writeByte(rgb[i]>>16);out.writeByte(rgb[i]>>8);out.writeByte(rgb[i]);out.writeByte(0);
            }
            for(int i=0;i<faces;i++){
                out.writeByte(3);
                for(int j=0;j<3;j++)out.writeInt(Integer.reverseBytes(indices[i*3+j]));
            }
        }
        if(!tmp.renameTo(file))throw new IOException("空间速览保存失败");
    }
}
