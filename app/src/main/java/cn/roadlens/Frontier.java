package cn.roadlens;

import java.util.Arrays;
import static java.lang.Math.*;

/** Schedule a single, continuous wave on newly confirmed neighbourhoods only.
 * Called after scoring. This class cannot change evidence or create geometry. */
final class Frontier {
    private static final int MAX=1<<18;
    // Every historical face contributes at most one key. No eviction/replay.
    private final long[] touched=new long[MAX];
    final long[] start=new long[RoomOverview.MAX_TRI];
    private int[] wave={},component={},step={},label={},representative={};
    private boolean[] previous={};
    int launches;
    private boolean already(long key,boolean remember){
        key++; // Packed cell coordinates use 63 bits.
        int i=(int)((key*0x9e3779b97f4a7c15L)>>>46);
        while(touched[i]!=0&&touched[i]!=key)i=(i+1)&(MAX-1);
        if(touched[i]!=0)return true;
        if(remember)touched[i]=key;
        return false;
    }
    private long location(RoomOverview h,int id){
        int a=3*h.indices[3*id],b=3*h.indices[3*id+1],c=3*h.indices[3*id+2];
        float[] v=h.xyz;
        return RoomMesh.key((v[a]+v[b]+v[c])/3,(v[a+1]+v[b+1]+v[c+1])/3,
                (v[a+2]+v[b+2]+v[c+2])/3,SurfaceGrid.STEP);
    }
    private void buffers(int n){
        if(label.length<n){
            label=new int[n];step=new int[n];representative=new int[n];previous=new boolean[n];
            wave=new int[n];component=new int[n];
        }
        Arrays.fill(label,0);Arrays.fill(representative,-1);Arrays.fill(previous,false);
        Arrays.fill(step,-1);
    }
    private static int neighbour(int k,int side,int w,int n){
        switch(side){
            case 0:return k%w==0?-1:k-1;
            case 1:return k%w==w-1?-1:k+1;
            case 2:return k<w?-1:k-w;
            default:return k+w>=n?-1:k+w;
        }
    }
    private boolean connected(RoomMesh.Scan s,int a,int b){
        if(b<0||representative[b]<0)return false;
        float x=s.depth[representative[a]],y=s.depth[representative[b]];
        return abs(x-y)<.064f+.07f*min(x,y);
    }
    private void propagate(RoomMesh.Scan s,int root){
        int w=s.w,n=w*s.h,size=1,tail=0,seed=root;
        float best=Float.MAX_VALUE;
        component[0]=root;label[root]=2;
        for(int j=0;j<size;j++){
            int k=component[j];
            float x=(k%w+1f)/w-.5f,y=(k/w+1f)/s.h-.46f;
            if(x*x+y*y<best){best=x*x+y*y;seed=k;}
            for(int side=0;side<4;side++){
                int b=neighbour(k,side,w,n);
                if(!connected(s,k,b))continue;
                if(previous[b]&&step[k]<0){wave[tail++]=k;step[k]=0;}
                if(label[b]==1){label[b]=2;component[size++]=b;}
            }
        }
        // Do not colour single triangles left by a disocclusion or re-sampling.
        if(size<6){
            for(int i=0;i<size;i++)step[component[i]]=-1;
            return;
        }
        // First view of a separate surface grows from the closest visible seed.
        if(tail==0){wave[tail++]=seed;step[seed]=0;}
        for(int j=0;j<tail;j++){
            int k=wave[j];
            for(int side=0;side<4;side++){
                int b=neighbour(k,side,w,n);
                if(b>=0&&label[b]==2&&step[b]<0&&connected(s,k,b)){
                    wave[tail++]=b;step[b]=step[k]+1;
                }
            }
        }
        for(int i=0;i<size;i++)label[component[i]]=3;
    }
    void schedule(RoomMesh.Scan s,RoomMesh.Overlay o,SweepGuide g){
        long now=s.time;
        int n=s.w*s.h;
        buffers(n);
        RoomOverview h=g.history;
        for(int j=0;j<o.n;j++){
            int id=h.owner[j];
            if(id<0||g.born[id]==0)continue;
            int k=SweepGuide.base(o,j);
            representative[k]=o.ids[3*j];
            if(g.born[id]<now||start[id]!=0||already(location(h,id),false))previous[k]=true;
            else label[k]=1;
        }
        for(int i=0;i<n;i++)if(previous[i])label[i]=0;
        for(int i=0;i<n;i++)if(label[i]==1)propagate(s,i);
        // Make the decision for all faces before remembering this generation.
        for(int j=0;j<o.n;j++){
            int id=h.owner[j];
            if(id<0||g.born[id]!=now||start[id]!=0)continue;
            int d=step[SweepGuide.base(o,j)];
            if(d>=0){start[id]=now+min(580,d*13);launches++;}
            else start[id]=-1;
            already(location(h,id),true);
        }
    }
    float age(int id,long ms){
        return start[id]>0?min(1f,(ms-start[id])*.001f):1f;
    }
}
