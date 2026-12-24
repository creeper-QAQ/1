package cn.roadlens;

import org.junit.Test;
import static org.junit.Assert.*;

public class SweepGuideTest {
    final RoomMesh surface=new RoomMesh(false);
    final SweepGuide guide=new SweepGuide();
    static final int W=32,H=56,ALL=(W-1)*(H-1)*2;
    static RoomMesh.Scan view(long ms,float tx,float z,int rgb){
        float[] pose={1,0,0,0,0,1,0,0,0,0,1,0,tx,0,0,1};
        RoomMesh.Scan s=new RoomMesh.Scan(W,H,pose,ms);
        for(int i=0;i<W*H;i++)s.sample(i,z,(i%W+.5f)*2/W-1,(i/W+.5f)*2/H-1,rgb,true);
        return s;
    }
    void feed(RoomMesh.Scan s,boolean record){
        float[] projection={1,0,0,0,0,1,0,0,0,0,-1,-1,-s.pose[12],0,-.1f,0};
        guide.update(s,surface.apply(s,record),projection,record);
    }
    void wall(long ms,boolean record){feed(view(ms,0,2,0x668877),record);}
    @Test public void noTimeBasedProgressAndNoPausedCredit(){
        wall(100,false);wall(300,false);assertEquals(0,guide.history.faces);
        wall(500,true);wall(500,true);wall(550,true);wall(900,false);
        assertEquals(0,guide.marked);assertEquals(0,guide.visible);
        assertNull(guide.target);wall(1020,true);assertEquals(ALL,guide.marked);
        assertTrue(guide.age(0,1020)<=0);assertTrue(guide.age(0,2050)>660);
        wall(4000,false);assertEquals(ALL,guide.visible);assertEquals(0,guide.groups);
        assertEquals(0,surface.faces.size());assertEquals(0,surface.varied);
    }
    @Test public void pauseIdentifiesUnseenSideThenTwoNewFramesCloseIt(){
        wall(100,true);wall(250,true);
        feed(view(500,1f,2,0x778899),false);
        assertEquals(ALL,guide.marked);assertEquals(8*2*(H-1),guide.pending);
        assertEquals(1,guide.groups);assertNotNull(guide.target);assertTrue(guide.target[0]>1.92f);
        feed(view(650,1f,2,0x778899),true);assertTrue(guide.pending>0);
        feed(view(800,1f,2,0x778899),true);
        assertNull(guide.target);assertEquals(0,guide.pending);
        assertEquals(ALL+8*2*(H-1),guide.marked);
        wall(1000,false);assertEquals(ALL,guide.visible);assertEquals(0,guide.pending);
    }
    @Test public void foregroundDoesNotInheritWallsAndHolesAreUnknown(){
        wall(100,true);wall(260,true);
        feed(view(520,0,1,0x888888),false);assertEquals(0,guide.visible);assertNotNull(guide.target);
        feed(view(720,0,0,0x888888),true);
        assertEquals(0,guide.visible);assertEquals(0,guide.pending);assertNull(guide.target);
        wall(850,false);assertEquals(ALL,guide.visible);
    }
    @Test public void clippedPixelsAndBadMotionCannotEarnAMark(){
        feed(view(100,0,2,0xffffff),true);feed(view(300,0,2,0),true);
        wall(600,true);assertEquals(0,guide.marked);
        Vision.Result v=new Vision.Result();v.mean=105;v.contrast=20;v.edgeThreshold=30;v.edge=35;
        assertFalse(SweepGuide.usable(v,65));assertTrue(SweepGuide.usable(v,4));
        v.edge=7;assertFalse(SweepGuide.usable(v,4));
        v.edge=35;v.mean=14;assertFalse(SweepGuide.usable(v,4));
    }
    @Test public void interiorGapRequiresTargetedRevisit(){
        for(long t:new long[]{100,240}){
            RoomMesh.Scan s=view(t,0,2,0xc79080);
            for(int y=18;y<27;y++)for(int x=8;x<18;x++)s.depth[y*W+x]=0;
            feed(s,true);if(t==240)assertEquals(0,guide.groups);
        }
        wall(400,false);assertEquals(1,guide.groups);assertNotNull(guide.target);
        // A 10 x 9 missing vertex patch touches 11 x 10 quads. None
        // of the four corners may be claimed by a prior half-cell.
        assertEquals(11*10*2,guide.pending);
        assertTrue(guide.target[0]<.3f&&guide.target[0]>-1.2f);
        wall(600,true);assertNotNull(guide.target);wall(800,true);
        assertNull(guide.target);assertEquals(0,guide.groups);assertEquals(ALL,guide.marked);
    }
}
