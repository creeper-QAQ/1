package cn.roadlens;

import java.util.Arrays;
import static java.lang.Math.*;

/**
 * Preview-only plane coordinates, in the same local metres as RoomMesh.Scan.
 * A window can move, rotate in its plane or be replaced after ARCore merges
 * two trackables. Never use its bounding box or identity to claim observation.
 */
final class SurfaceGrid {
    static final int MAX_PATCHES=96, MAX_WINDOWS=32;
    static final float STEP=.115f;
    final Patch[] patches=new Patch[MAX_PATCHES];
    final Window[] windows=new Window[MAX_WINDOWS];
    int size,active;

    static final class Patch {
        final float nx,ny,nz,h;
        final float ux,uy,uz,vx,vy,vz;
        Patch(float[] m){
            nx=m[4];ny=m[5];nz=m[6];h=nx*m[12]+ny*m[13]+nz*m[14];
            // Horizontal tangent on walls, projected anchor X on floors.
            float a=nz,b=0,c=-nx;
            if(abs(ny)>.8f){a=1-nx*nx;b=-nx*ny;c=-nx*nz;}
            float inv=1f/(float)sqrt(a*a+b*b+c*c);
            ux=a*inv;uy=b*inv;uz=c*inv;
            vx=ny*uz-nz*uy;vy=nz*ux-nx*uz;vz=nx*uy-ny*ux;
        }
        float error(float x,float y,float z){return nx*x+ny*y+nz*z-h;}
        boolean agrees(float[] m){
            // Normals can be reversed by different observations of one surface.
            return abs(nx*m[4]+ny*m[5]+nz*m[6])>.9986f&&abs(error(m[12],m[13],m[14]))<.047f;
        }
        void grid(float[] xyz,int i,float[] uv,int j){
            float x=xyz[i],y=xyz[i+1],z=xyz[i+2];
            float row=(vx*x+vy*y+vz*z)*(1.15470054f/STEP);
            uv[j]=(ux*x+uy*y+uz*z)/STEP-.5f*row;
            uv[j+1]=row;
        }
    }
    static final class Window {
        final Patch patch;
        final float[] m,poly;
        final float loX,hiX,loZ,hiZ;
        Window(Patch patch,float[] m,float[] poly){
            this.patch=patch;this.m=m;this.poly=poly;
            float x0=Float.MAX_VALUE,x1=-x0,z0=x0,z1=x1;
            for(int i=0;i<poly.length;i+=2){
                x0=min(x0,poly[i]);x1=max(x1,poly[i]);z0=min(z0,poly[i+1]);z1=max(z1,poly[i+1]);
            }
            loX=x0;hiX=x1;loZ=z0;hiZ=z1;
        }
        boolean inside(float x,float y,float z){
            x-=m[12];y-=m[13];z-=m[14];
            float u=x*m[0]+y*m[1]+z*m[2],v=x*m[8]+y*m[9]+z*m[10];
            if(u<loX||u>hiX||v<loZ||v>hiZ)return false;
            boolean pos=false,neg=false;
            for(int j=poly.length-2,i=0;i<poly.length;j=i,i+=2){
                float k=(poly[i]-poly[j])*(v-poly[j+1])-(poly[i+1]-poly[j+1])*(u-poly[j]);
                if(k>.000001f)pos=true;
                if(k<-.000001f)neg=true;
                if(pos&&neg)return false;
            }
            return pos||neg;
        }
    }
    void refresh(){Arrays.fill(windows,0,active,null);active=0;}
    // Caller gives us snapshots, never mutable ARCore buffers. Bounds in local X,Z.
    boolean observe(float[] m,float[] polygon){
        if(active>=MAX_WINDOWS||m.length!=16||polygon.length<6||(polygon.length&1)!=0)return false;
        for(float v:m)if(!Float.isFinite(v))return false;
        float norm=m[4]*m[4]+m[5]*m[5]+m[6]*m[6];
        if(abs(norm-1)>.002f)return false;
        float twiceArea=0;
        for(int j=polygon.length-2,i=0;i<polygon.length;j=i,i+=2){
            twiceArea+=polygon[j]*polygon[i+1]-polygon[i]*polygon[j+1];
        }
        if(!Float.isFinite(twiceArea)||abs(twiceArea)<.025f)return false;
        Patch p=null;
        for(int i=0;i<size;i++)if(patches[i].agrees(m)){p=patches[i];break;}
        if(p==null){
            if(size==MAX_PATCHES)return false;
            patches[size++]=p=new Patch(m);
        }
        windows[active++]=new Window(p,m,polygon);
        return true;
    }
    static float tolerance(float depth){return min(.083f,.024f+.019f*depth);}
    /** Preserve the exact preview ray. Depth, raw confidence, colour, and pose
     * used by the recorder / map / quality checks are never rewritten. */
    int bind(RoomMesh.Scan s){
        if(s.surface!=null)Arrays.fill(s.surface,null);
        if(active==0)return 0;
        int n=s.depth.length,count=0;
        if(s.surface==null){
            s.surface=new Patch[n];s.snap=new float[3*n];s.uv=new float[2*n];
        }
        float a=s.pose[12],b=s.pose[13],c=s.pose[14];
        for(int i=0;i<n;i++){
            float depth=s.depth[i];
            if(depth<=0)continue;
            int k=3*i;
            float x=s.xyz[k],y=s.xyz[k+1],z=s.xyz[k+2],best=tolerance(depth);
            Patch selected=null;
            for(int w=0;w<active;w++){
                Window t=windows[w];Patch p=t.patch;
                float err=p.error(x,y,z);
                if(abs(err)>=best)continue;
                float dot=(x-a)*p.nx+(y-b)*p.ny+(z-c)*p.nz;
                if(abs(dot)<depth*.24f)continue;
                float f=1-err/dot;
                // Exclude grazing rays and avoid pulling foreground clutter onto walls.
                if(abs((1-f)*depth)>best*1.55f)continue;
                float sx=a+(x-a)*f,sy=b+(y-b)*f,sz=c+(z-c)*f;
                if(!t.inside(sx,sy,sz))continue;
                s.snap[k]=sx;s.snap[k+1]=sy;s.snap[k+2]=sz;
                best=abs(err);selected=p;
            }
            if(selected!=null){s.surface[i]=selected;selected.grid(s.snap,k,s.uv,2*i);count++;}
        }
        return count;
    }
}
