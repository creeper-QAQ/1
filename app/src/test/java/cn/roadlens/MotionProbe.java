package cn.roadlens;

import java.util.Random;
import java.util.Arrays;
import java.util.Locale;

/** Test sources only. Count real IDs still being drawn, not screen pixels or area. */
public final class MotionProbe {
    static final int W=32,H=56;
    static final float FX=1.8f,FY=1.03f,Z=2.4f;
    final SweepGuide guide=new SweepGuide();
    final RoomMesh mesh=new RoomMesh(false);
    final Random noise=new Random(306);
    float[] m;
    RoomMesh.Scan view(int step,float tx,float tz,float yaw,float amplitude,boolean pinholes){
        float c=(float)Math.cos(yaw),s=(float)Math.sin(yaw);
        float[] pose={c,0,-s,0,0,1,0,0,s,0,c,0,tx,0,tz,1};
        float offset=s*tx+c*tz;
        m=new float[]{FX*c,0,-s,-s,0,FY,0,0,-FX*s,0,-c,-c,FX*(s*tz-c*tx),0,offset-.1f,offset};
        RoomMesh.Scan v=new RoomMesh.Scan(W,H,pose,100+120L*step);
        for(int i=0;i<W*H;i++){
            float x=(2*(i%W+.5f)/W-1)/FX,y=(2*(i/W+.5f)/H-1)/FY;
            float d=(Z+tz)/(c+x*s)+amplitude*(noise.nextFloat()*2-1);
            if(pinholes&&(i*61+step*37)%47==0)continue;
            v.sample(i,d,x,y,0x998877,false);
        }
        return v;
    }
    void feed(RoomMesh.Scan scan,boolean record){
        guide.update(scan,mesh.apply(scan,record),m,record);
    }
    int[] run(int mode){
        for(int i=0;i<3;i++)feed(view(i,0,0,0,0,false),true);
        RoomOverview h=guide.history;
        int start=h.faces;
        boolean[] tracked=new boolean[start],shown=new boolean[start],last=new boolean[start];
        int count=0,missing=0,changes=0,targets=0;
        for(int i=0;i<start;i++){
            int k=3*h.indices[i*3];
            if(guide.born[i]!=0&&Math.abs(h.xyz[k])<.68f&&Math.abs(h.xyz[k+1])<1.29f){
                last[i]=tracked[i]=true;count++;
            }
        }
        for(int i=1;i<=90;i++){
            float dx=(float)Math.sin(i*.135)*.16f;
            float dz=(float)Math.sin(i*.083)*.18f;
            float angle=(float)Math.sin(i*.08)*.068f;
            if(mode==0){dx=Z*2/(3*W*FX)*(i%2);dz=angle=0;}
            if(mode==2)dx=dz=angle=0;
            feed(view(i+2,dx,dz,angle,mode==0?0:.027f,mode==2),true);
            Arrays.fill(shown,false);
            for(int j=0;j<h.visible;j++){
                int id=h.live[j];if(id<start&&guide.born[id]!=0)shown[id]=true;
            }
            for(int j=0;j<start;j++)if(tracked[j]){
                if(!shown[j])missing++;
                if(last[j]!=shown[j])changes++;
                last[j]=shown[j];
            }
            if(guide.target!=null)targets++;
        }
        int[] result={count,changes,missing,h.faces-start,targets};
        System.out.printf(Locale.ROOT,"motion_%d: central=%d changed=%d missing=%d added=%d targetFrames=%d%n",
                mode,count,changes,missing,h.faces-start,targets);
        return result;
    }
    public static void main(String[] args){
        for(int mode=0;mode<3;mode++)new MotionProbe().run(mode);
    }
}
