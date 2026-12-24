package cn.roadlens;

import java.util.Arrays;
import static java.lang.Math.*;

/** Volatile visual memory for a single tracked session. No model is saved.
 * Marks report repeat framing of an estimated surface, never image sharpness. */
final class SweepGuide {
    final Frontier frontier=new Frontier();
    final RoomOverview history=new RoomOverview();
    final long[] first=new long[RoomOverview.MAX_TRI],born=new long[RoomOverview.MAX_TRI];
    int[] cell=new int[0],queue=new int[0],votes=new int[0];
    boolean[] visited=new boolean[0],gaps=new boolean[0];
    int marked,visible,pending,groups,largest,frames;
    float[] target;
    private float best;
    private int selected;
    void trackingLost(){
        // Keep confirmed marks and their anchor. A held depth or an unconfirmed
        // sample from before a tracking break cannot complete a new observation.
        Arrays.fill(history.lastMatch,0,history.vertices,0L);
        Arrays.fill(first,0,history.faces,0L);
        target=null;
    }
    static boolean usable(Vision.Result v,double turn){
        return v.mean>=32&&v.mean<=222&&v.dark<.48&&v.light<.56&&!(turn>38)
            &&!(v.contrast>=Vision.MIN_TEXTURE&&v.edge<v.edgeThreshold*.72);
    }
    private static boolean exposed(int rgb){
        int y=(77*((rgb>>16)&255)+150*((rgb>>8)&255)+29*(rgb&255))>>8;
        return y>=21&&y<238;
    }
    static int base(RoomMesh.Overlay o,int j){
        int a=o.ids[3*j],b=o.ids[3*j+1],c=o.ids[3*j+2],w=o.w;
        return min(a/w,min(b/w,c/w))*w+min(a%w,min(b%w,c%w));
    }
    boolean seen(int j){
        int id=history.owner[j];
        return id>=0&&born[id]!=0;
    }
    private int enqueue(RoomMesh.Scan s,int k,int from,int end){
        if(visited[k]||cell[k]<0||votes[k]>0)return end;
        float a=s.depth[cell[k]],b=s.depth[cell[from]];
        if(abs(a-b)>.12f+.09f*min(a,b))return end;
        visited[k]=true;queue[end++]=k;return end;
    }
    private void component(RoomMesh.Scan s,int root){
        int w=s.w,h=s.h;
        int end=1;queue[0]=root;visited[root]=true;
        float cx=0,cy=0;
        for(int i=0;i<end;i++){
            int k=queue[i];cx+=k%w;cy+=k/w;
            if(k%w>0)end=enqueue(s,k-1,k,end);
            if(k%w<w-1)end=enqueue(s,k+1,k,end);
            if(k>=w)end=enqueue(s,k-w,k,end);
            if(k+w<w*h)end=enqueue(s,k+w,k,end);
        }
        if(end<6)return;
        for(int i=0;i<end;i++)gaps[queue[i]]=true;
        groups++;largest=max(largest,end);cx/=end;cy/=end;
        float size=(float)log1p(end)*.22f;
        for(int i=0;i<end;i++){
            int k=queue[i],p=cell[k];
            float x=(p%w+.5f)/w,y=(p/w+.5f)/h;
            if(x<.075f||x>.925f||y<.125f||y>.775f||(x>.675f&&y<.33f))continue;
            float dx=(k%w-cx)/w,dy=(k/w-cy)/h;
            float score=size-3.5f*(dx*dx+dy*dy)-.35f*((x-.5f)*(x-.5f)+(y-.45f)*(y-.45f));
            if(target!=null){
                float a=s.xyz[p*3]-target[0],b=s.xyz[p*3+1]-target[1],c=s.xyz[p*3+2]-target[2];
                if(a*a+b*b+c*c<.0225f)score+=.45f;
            }
            if(score>best){selected=p;best=score;}
        }
    }
    void update(RoomMesh.Scan s,RoomMesh.Overlay o,float[] projection,boolean record){
        history.update(s,o,projection,record);
        int n=s.w*s.h;
        if(cell.length<n){cell=new int[n];queue=new int[n];visited=new boolean[n];gaps=new boolean[n];votes=new int[n];}
        Arrays.fill(cell,-1);Arrays.fill(votes,0);Arrays.fill(visited,false);Arrays.fill(gaps,false);
        o.framed=new boolean[n];
        visible=pending=groups=largest=0;selected=-1;best=-Float.MAX_VALUE;
        int before=marked;
        if(record&&o.n>0)frames++;
        // A triangle may own multiple centroids. Never count them as multiple exposures.
        if(record)for(int j=0;j<o.n;j++){
            int id=history.owner[j];
            if(id<0||born[id]!=0||!history.measured(id))continue;
            int lit=0;
            for(int k=0;k<3;k++)if(exposed(s.color[o.ids[3*j+k]]))lit++;
            if(lit<2)continue;
            if(first[id]==0){first[id]=max(1L,s.time);continue;}
            if(s.time-first[id]<95)continue;
            born[id]=s.time;
            marked++;
        }
        if(marked>before)frontier.schedule(s,o,this);
        for(int j=0;j<o.n;j++){
            int k=base(o,j);
            if(seen(j)){
                votes[k]++;visible++;
                for(int a=0;a<3;a++)o.framed[o.ids[3*j+a]]=true;
            }else{pending++;cell[k]=o.ids[3*j];}
        }
        for(int k=0;k<n;k++)if(cell[k]>=0&&votes[k]==0&&!visited[k])component(s,k);
        target=selected<0||marked==0?null:Arrays.copyOfRange(s.xyz,3*selected,3*selected+3);
    }
    boolean nearBoundary(int k,int w,int h){
        return (k>=w&&votes[k-w]>0)||(k+w<w*h&&votes[k+w]>0)||
            (k%w>0&&votes[k-1]>0)||(k%w<w-1&&votes[k+1]>0);
    }
    int age(int id,long now){return born[id]==0?-1000:(int)max(-400,min(2000,now-born[id]));}
}
