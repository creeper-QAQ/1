package cn.roadlens;

import static java.lang.Math.*;
import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class SurfaceGridTest {
    final SurfaceGrid grid=new SurfaceGrid();
    final MotionProbe p=new MotionProbe();
    final float[] wall={1,0,0,0,0,0,1,0,0,-1,0,0,0,0,-2.4f,1};
    final float[] bounds={-4,-4,4,-4,4,4,-4,4};
    static final int N=32*56,F=31*55*2;
    void update(int t,float x,float z,float yaw,boolean holes,boolean record){
        RoomMesh.Scan s=p.view(t,x,z,yaw,.018f,holes);
        grid.bind(s);p.feed(s,record);
    }
    @Test public void oppositeDepthNoiseKeepsBothOwnersBeforeAndAfterPlaneDetection(){
        // Both centroids of a flipped split land on the old shared edge.
        // Alternate the shorter diagonal, without moving the camera or adding raw support.
        int[] first=null;
        for(int t=0;t<5;t++){
            if(t==2)assertTrue(grid.observe(wall,bounds));
            RoomMesh.Scan s=p.view(t,0,0,0,0,false);
            for(int i=0;i<N;i++){
                int x=i%32,y=i/32;
                float offset=((x+y+t)&1)==0?(x%2==0?.018f:-.018f):0;
                s.sample(i,2.4f+offset,s.xyz[3*i]/2.4f,-s.xyz[3*i+1]/2.4f,0x998877,false);
            }
            grid.bind(s);p.feed(s,true);
            RoomOverview h=p.guide.history;
            assertEquals(F,h.faces);
            if(t==0){first=Arrays.copyOf(h.owner,F);continue;}
            for(int j=0;j<F;j+=2){
                assertNotEquals(h.owner[j],h.owner[j+1]);
                assertEquals(first[j],h.owner[j]);assertEquals(first[j+1],h.owner[j+1]);
            }
            assertEquals(F,p.guide.marked);assertEquals(0,p.guide.pending);
            assertEquals(F,p.guide.frontier.launches);assertTrue(p.mesh.nodes.isEmpty());
        }
    }
    @Test public void previewPreservesMeasuredDepthAndCannotMark(){
        assertTrue(grid.observe(wall,bounds));
        RoomMesh.Scan s=p.view(0,0,0,0,.04f,false);
        float[] original=s.xyz.clone(),depth=s.depth.clone();
        assertEquals(N,grid.bind(s));
        for(int k=0;k<N;k++){
            assertEquals(-2.4f,s.snap[k*3+2],.00001f);
            assertEquals(s.xyz[k*3]/s.depth[k],s.snap[k*3]/2.4f,.00001f);
            assertFalse(s.supported[k]);
        }
        assertArrayEquals(original,s.xyz,0);assertArrayEquals(depth,s.depth,0);
        p.feed(s,false);update(1,.1f,0,0,false,false);
        assertEquals(0,p.guide.history.faces);assertEquals(0,p.guide.marked);
        assertEquals(0,p.guide.frontier.launches);assertTrue(p.mesh.nodes.isEmpty());
    }
    @Test public void trackingBreakDropsTransientDepthButKeepsConfirmedHistory(){
        grid.observe(wall,bounds);
        update(0,0,0,0,false,true);
        p.guide.trackingLost();grid.refresh();
        update(1,0,0,0,false,true);
        assertEquals(0,p.guide.marked);
        update(2,0,0,0,false,true);
        assertEquals(F,p.guide.marked);assertEquals(F,p.guide.frontier.launches);
        p.guide.trackingLost();
        RoomMesh.Scan missing=p.view(3,0,0,0,0,false);
        missing.depth[0]=0;p.feed(missing,false);
        RoomOverview history=p.guide.history;
        for(int i=0;i<history.visible;i++)assertNotEquals(0,history.live[i]);
        grid.observe(wall,bounds);
        update(4,0,0,0,false,false);update(5,0,0,0,false,true);
        assertEquals(F,history.visible);assertEquals(F,p.guide.marked);
        assertEquals(F,p.guide.frontier.launches);assertEquals(0,p.guide.groups);
    }
    @Test public void planeRecenteringAndParentMergeRetainAnchor(){
        assertTrue(grid.observe(wall,bounds));
        update(0,0,0,0,false,true);update(1,0,0,0,false,true);
        RoomOverview history=p.guide.history;
        float[] u=Arrays.copyOf(history.uv,2*N);
        SurfaceGrid.Patch original=history.binding[0];
        grid.refresh();
        float[] parent={0,1,0,0,0,0,1,0,1,0,0,0,.35f,.15f,-2.38f,1};
        assertTrue(grid.observe(parent,bounds));assertEquals(1,grid.size);
        for(int i=2;i<20;i++)update(i,0,0,0,false,true);
        assertEquals(F,history.faces);assertEquals(F,history.visible);
        assertEquals(F,p.guide.frontier.launches);
        assertSame(original,grid.windows[0].patch);
        assertArrayEquals(u,Arrays.copyOf(history.uv,u.length),0);
        grid.refresh();update(20,0,0,0,false,false);
        assertTrue(history.planar(150));assertSame(original,history.binding[0]);
    }
    @Test public void aLatePlaneDoesNotReplayTheReveal(){
        update(0,0,0,0,false,true);update(1,0,0,0,false,true);
        assertFalse(p.guide.history.planar(5));
        grid.observe(wall,bounds);
        update(2,0,0,0,false,false);
        assertTrue(p.guide.history.planar(5));
        for(int t=3;t<=15;t++)update(t,0,0,0,true,true);
        assertEquals(F,p.guide.frontier.launches);assertEquals(F,p.guide.marked);
        for(int i=0;i<F;i++)assertEquals(1f,p.guide.frontier.age(i,3000),0);
    }
    @Test public void silhouetteClippingHolesAndBookOcclusion(){
        assertTrue(grid.observe(wall,new float[]{-3,-3,3,-3,-3,3}));
        RoomMesh.Scan region=p.view(0,0,0,0,0,false);
        int matches=grid.bind(region);
        assertTrue(matches>500&&matches<1200);
        assertNull(region.surface[N-1]);assertNotNull(region.surface[0]);
        grid.refresh();grid.observe(wall,bounds);
        update(1,0,0,0,false,true);update(2,0,0,0,false,true);
        RoomMesh.Scan book=p.view(3,0,0,0,0,false);
        for(int j=20;j<36;j++)for(int i=8;i<24;i++){
            int k=j*32+i;book.sample(k,1.4f,book.xyz[3*k]/2.4f,-book.xyz[3*k+1]/2.4f,0x888888,false);
        }
        int centre=28*32+16;
        book.depth[0]=0;
        assertEquals(N-257,grid.bind(book));
        assertNull(book.surface[0]);assertNull(book.surface[centre]);
        p.feed(book,false);
        assertTrue(p.guide.groups>0);
        int hidden=2*(28*31+16);
        RoomOverview h=p.guide.history;
        for(int i=0;i<h.visible;i++)assertNotEquals(hidden,h.live[i]);
        update(4,0,0,0,false,true);
        assertEquals(F,h.visible);assertEquals(F,p.guide.frontier.launches);
        assertEquals(0,p.guide.pending);
    }
    @Test public void floorAndWallAreDistinctAndBounded(){
        float[] floor={1,0,0,0,0,1,0,0,0,0,1,0,0,-1.5f,0,1};
        grid.observe(wall,bounds);grid.observe(floor,bounds);
        RoomMesh.Scan s=p.view(0,0,0,0,0,false);
        int k=51*32+15;
        s.sample(k,1.9f,0,1.5f/1.9f,0x666666,false);
        assertEquals(N,grid.bind(s));
        assertNotSame(s.surface[0],s.surface[k]);
        assertEquals(-1.5f,s.snap[3*k+1],.00001f);
        assertFalse(grid.observe(floor,new float[]{0,0,0,0,1,1}));
        float[] broken=floor.clone();broken[3]=Float.NaN;
        assertFalse(grid.observe(broken,bounds));
        for(int i=0;i<130;i++){
            grid.refresh();float[] v=wall.clone();v[14]=-i;
            grid.observe(v,bounds);
        }
        assertEquals(SurfaceGrid.MAX_PATCHES,grid.size);
        assertEquals(0,grid.active);
    }
    @Test public void oneShotWaveAcrossNewNeighbourhoodAndNotNoise(){
        grid.observe(wall,bounds);
        update(0,0,0,0,false,true);assertEquals(0,p.guide.frontier.launches);
        update(1,0,0,0,false,true);
        Frontier wave=p.guide.frontier;
        int mid=2*(25*31+15);
        assertEquals(F,wave.launches);assertTrue(wave.start[mid]<wave.start[0]);
        long first=wave.start[mid];
        update(2,.75f,0,0,false,false);
        assertEquals(F,p.guide.marked);assertTrue(p.guide.groups>0);
        update(3,.75f,0,0,false,true);update(4,.75f,0,0,false,true);
        assertTrue(wave.launches>F);
        int total=wave.launches;
        for(int i=5;i<18;i++)update(i,i%2==0?.75f:0,0,0,false,true);
        assertEquals(first,wave.start[mid]);assertEquals(total,wave.launches);
        assertEquals(0,p.mesh.varied);
    }
    @Test public void isolatedQuadMayBeFramedButDoesNotFlash(){
        for(int i=0;i<2;i++){
            RoomMesh.Scan v=p.view(i,0,0,0,0,false);
            for(int k=0;k<N;k++)if(k%32>1||k>=64)v.depth[k]=0;
            p.feed(v,true);
        }
        assertEquals(2,p.guide.marked);assertEquals(0,p.guide.frontier.launches);
    }
    @Test public void obliquePlaneNoiseAndPureRotation(){
        float angle=.39f,c=(float)cos(angle),s=(float)sin(angle);
        float[] tilted={c,0,-s,0,s,0,c,0,0,-1,0,0,0,0,-2.4f,1};
        grid.observe(tilted,bounds);
        int switched=0,missing=0;float[] uv=null;
        for(int i=0;i<65;i++){
            RoomMesh.Scan frame=p.view(i,0,0,(float)sin(i*.1)*.064f,0,false);
            for(int k=0;k<N;k++){
                float distance=(-2.4f*c)/(s*frame.xyz[3*k]+c*frame.xyz[3*k+2]);
                float z=frame.depth[k]*distance+.02f*(float)cos(k*27+i);
                float x=(2*(k%32+.5f)/32-1)/1.8f,y=(2*(k/32+.5f)/56-1)/1.03f;
                frame.sample(k,z,x,y,0x7a8894,true);
            }
            assertEquals(N,grid.bind(frame));p.feed(frame,true);
            RoomOverview h=p.guide.history;
            if(i==1){assertTrue(h.planar(224));uv=Arrays.copyOf(h.uv,2*h.vertices);}
            if(i>1){
                boolean[] visible=new boolean[F];
                for(int j=0;j<h.visible;j++)if(h.live[j]<F)visible[h.live[j]]=true;
                for(int j=0;j<F;j++){
                    int a=h.indices[3*j];
                    if(abs(h.xyz[3*a])>.55||abs(h.xyz[3*a+1])>1)continue;
                    if(!visible[j])missing++;
                    if(uv[2*a]!=h.uv[2*a]||uv[2*a+1]!=h.uv[2*a+1])switched++;
                }
            }
        }
        assertEquals(0,switched);assertEquals(0,missing);
        assertEquals(0,p.mesh.varied);
    }
}
