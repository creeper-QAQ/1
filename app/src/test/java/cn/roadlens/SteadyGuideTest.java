package cn.roadlens;

import org.junit.Test;
import static org.junit.Assert.*;

public class SteadyGuideTest {
    private void continuous(int mode){
        int[] r=new MotionProbe().run(mode);
        assertEquals(1024,r[0]);
        assertEquals("existing central faces toggled",0,r[1]);
        assertEquals("existing central faces absent",0,r[2]);
        if(mode!=1)assertEquals("duplicate triangles",0,r[3]);
        assertEquals("false targets",0,r[4]);
    }
    @Test public void oneThirdSampleCameraShift(){continuous(0);}
    @Test public void movingAndRotatingWithNoisyRange(){continuous(1);}
    @Test public void intermittentMissingDepthAcrossWall(){continuous(2);}
    @Test public void isolatedDropoutHasNoCreditAndForegroundHidesTheWall(){
        MotionProbe p=new MotionProbe();
        for(int i=0;i<3;i++)p.feed(p.view(i,0,0,0,0,false),true);
        int id=2*(20*31+15);
        RoomOverview h=p.guide.history;
        RoomMesh.Scan s=p.view(3,0,0,0,0,false);
        s.depth[20*32+15]=0;
        p.feed(s,false);assertFalse(h.measured(id));assertTrue(contains(h,id));
        RoomMesh.Scan block=p.view(4,0,0,0,0,false);
        block.depth[20*32+15]=.9f;
        p.feed(block,false);
        assertFalse("near occluder must hide old triangle immediately",contains(h,id));
        RoomMesh.Scan missing=p.view(8,0,0,0,0,false);missing.depth[20*32+15]=0;
        p.feed(missing,false);assertFalse(contains(h,id));
        p.feed(p.view(9,0,0,0,0,false),false);assertTrue(contains(h,id));
        assertEquals(3410,p.guide.marked);
    }
    private boolean contains(RoomOverview h,int id){
        for(int i=0;i<h.visible;i++)if(h.live[i]==id)return true;
        return false;
    }
    @Test public void noSingleFrameTargetAndNoJumpToAnotherWall(){
        AimLock l=new AimLock();
        float[] a={-1,.2f,-3},b={.9f,-.6f,-2};
        for(int t=100;t<=1100;t+=100){l.update(t%200==0?a:b,t,false);assertNull(l.point);}
        l.update(a,1300,false);l.update(a,1450,false);assertNull(l.point);
        l.update(a,1570,false);assertNotNull(l.point);
        l.update(new float[]{-.9f,.18f,-3},1680,false);assertEquals(-1f,l.point[0],0);
        l.update(b,1800,false);assertNull(l.point);
        l.update(b,2100,false);assertEquals(.9f,l.point[0],0);
        l.update(null,2200,false);assertNull(l.point);
        l.update(a,2300,true);l.update(a,2430,true);assertNotNull(l.point);
    }
    @Test public void projectionRoundTripWithOffsetCropAndQuarterTurn(){
        float[] pose={0,1,0,0,-1,0,0,0,0,0,1,0,.33f,-.12f,.06f,1};
        float[] p={2.2f,0,0,0,0,1.3f,0,0,.071f,-.033f,-1,-1,0,0,-.1f,0};
        RoomMesh.Scan frame=new RoomMesh.Scan(32,56,pose,100);
        for(int i=0;i<32*56;i++){
            float u=(i%32+.5f)/16-1,v=1-(i/32+.5f)/28,z=.4f+i%65*.1f;
            frame.screenSample(i,z,u,v,p,0x888888,true);
            float x=frame.xyz[3*i+1]-pose[13],y=pose[12]-frame.xyz[3*i];
            assertEquals(u,p[0]*x/z-p[8],.00001f);assertEquals(v,p[5]*y/z-p[9],.00001f);
        }
    }
}
