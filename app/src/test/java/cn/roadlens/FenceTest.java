package cn.roadlens;

import java.io.IOException;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class FenceTest {
    static double[] pt(double x,double y){return new double[]{x/Route.M,y/Route.M};}
    static Fence square()throws Exception{return new Fence(Arrays.asList(pt(0,0),pt(100,0),pt(100,100),pt(0,100)),"区域",true);}
    static Route.Fix fix(double t,double x){return new Route.Fix((long)(t*1e9),50/Route.M,x/Route.M,2,1);}
    static void emit(Fence.Watch w,Fence f,double t,double x){w.sample(f,fix(t,x),(long)(t*1e9));}
    @Test public void areaDistanceAndRoundtrip()throws Exception{
        Fence f=Fence.read(new JSONObject(square().json().toString()));
        assertTrue(f.restrict);assertEquals(4,f.ring.size());assertEquals(10000,f.area,.01);assertEquals(400,f.length,.01);
        assertEquals(50,f.distance(50/Route.M,50/Route.M),.001);
        assertEquals(-5,f.distance(-3/Route.M,-4/Route.M),.001);
        assertEquals(Fence.State.IN,f.classify(50/Route.M,50/Route.M,4));
        assertEquals(Fence.State.EDGE,f.classify(-4/Route.M,50/Route.M,5));
        assertEquals(Fence.State.UNKNOWN,f.classify(0,0,12));
        assertEquals(Fence.State.UNKNOWN,f.classify(Double.NaN,0,2));
    }
    @Test public void circularFenceAtNonzeroLatitude()throws Exception{
        Fence f=new Fence(Fence.circle(115,35,100),"circle",false);
        assertEquals(48,f.ring.size());assertEquals(31416,f.area,110);assertEquals(100,f.distance(115,35),.3);
        assertFalse(Fence.read(f.json()).restrict);
    }
    @Test public void rejectsSelfIntersectionsAndTinyRings()throws Exception{
        try{new Fence(Arrays.asList(pt(0,0),pt(7,8),pt(0,9),pt(13,0)),"",false);fail("crossing");}catch(IOException ok){}
        try{new Fence(Arrays.asList(pt(0,0),pt(2,0),pt(0,3)),"",false);fail("tiny");}catch(IOException ok){}
        try{Fence.circle(0,0,-1);fail("radius");}catch(IOException ok){}
    }
    @Test public void concaveNotchAndBoundaryTravel()throws Exception{
        Fence f=new Fence(Arrays.asList(pt(0,0),pt(20,0),pt(20,20),pt(14,20),pt(14,7),pt(12,7),pt(12,20),pt(0,20)),"",true);
        assertFalse(f.segment(1/Route.M,10/Route.M,19/Route.M,10/Route.M));
        assertTrue(f.segment(1/Route.M,6/Route.M,19/Route.M,6/Route.M));
        assertTrue(f.segment(1/Route.M,7/Route.M,19/Route.M,7/Route.M));
        assertFalse(f.segment(1/Route.M,1/Route.M,-1/Route.M,-1/Route.M));
    }
    @Test public void outsideShortcutsAreNeverConnectors()throws Exception{
        Campus m=new Campus();JSONArray line=new JSONArray();
        for(double[] p:Arrays.asList(pt(1,4),pt(5,4),pt(10,-1),pt(15,4),pt(18,4)))line.put(new JSONArray(p));
        m.line(line,"test","walk",new JSONObject());Set<Campus.Edge> allowed=new HashSet<>();
        Fence f=square();for(Campus.Edge e:m.roads)if(f.allows(m,e))allowed.add(e);
        assertEquals(2,allowed.size());assertEquals(4,m.plan(0,false).goals);
        Campus.Plan p=m.plan(0,false,null,allowed);
        assertEquals(1,p.route.size());assertEquals(1,p.unreachable);
        Campus.Plan target=m.plan(0,true,Collections.singleton(m.roads.get(3)),allowed);
        assertEquals(0,target.route.size());assertEquals(1,target.unreachable);
        assertTrue(m.plan(2,false,null,Collections.emptySet()).route.isEmpty());
    }
    @Test public void distinctFixesHysteresisAndSignalLoss()throws Exception{
        Fence f=square();Fence.Watch w=new Fence.Watch();
        emit(w,f,1,50);emit(w,f,2,50);assertEquals("",w.event);assertEquals(Fence.State.IN,w.stable);
        emit(w,f,3,-1);assertEquals(Fence.State.EDGE,w.current);
        emit(w,f,4,-4);w.sample(f,fix(4,-4),5000000000L);assertEquals("",w.event);assertEquals(Fence.State.IN,w.stable);
        emit(w,f,5,-1);emit(w,f,6,-5);assertEquals("",w.event);
        emit(w,f,7,-6);assertEquals("exit",w.event);
        emit(w,f,8,-7);assertEquals("",w.event);
        emit(w,f,9,5);emit(w,f,10,6);assertEquals("enter",w.event);
        w.sample(f,fix(10,6),25000000000L);assertEquals(Fence.State.UNKNOWN,w.current);
        emit(w,f,26,-9);emit(w,f,27,-8);assertEquals("",w.event);assertEquals(Fence.State.OUT,w.stable);
    }
    @Test public void webMercatorAndFixedHosts(){
        for(double x:new double[]{-80,-30,0,31.8,80})assertEquals(x,MapGrid.lat(MapGrid.y(x)),1e-8);
        assertEquals(117.29,MapGrid.lon(MapGrid.x(117.29)),1e-8);
        assertEquals(.5,MapGrid.y(0),1e-12);
        assertEquals("https://tile.openstreetmap.org/3/4/5.png",MapGrid.url(1,3,4,5,""));
        String url=MapGrid.url(2,4,8,9,"test-placeholder-for-unit-tests");
        assertTrue(url.startsWith("https://t0.tianditu.gov.cn/img_w/wmts?"));assertTrue(url.contains("TILEROW=9&TILECOL=8"));
        try{MapGrid.url(2,4,8,9,"abc&target=http://bad");fail("input");}catch(IllegalArgumentException ok){}
    }
}
