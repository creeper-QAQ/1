package cn.roadlens;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;
import org.json.*;

public class CoverageTest {
    static Route.Fix fix(double s,double x,long t,double acc,double speed){
        return new Route.Fix(t,31+s/Route.M,117+x/(Route.M*Math.cos(Math.toRadians(31))),acc,speed);
    }
    static Route road(){
        ArrayList<Route.Fix> fixes=new ArrayList<>();
        for(int i=0;i<=36;i++)fixes.add(fix(i,0,(1+i)*1000000000L,2,1));
        return Route.build("walk",fixes,10);
    }
    static Sample a(double s,double az,int index){
        Sample a=new Sample();a.session="walk";a.ms=index*1000L;
        a.ns=1000000000L+a.ms*1000000;
        a.fix=fix(s,0,a.ns,2,1);a.headingError=4;a.az=az;a.pitch=0;
        a.motion=4;a.linked=true;a.hash=new Random(index*601L).nextLong();return a;
    }
    static Coverage start(){return new Coverage(road(),Route.DEFAULT_MASK,Collections.emptySet());}
    @Test public void forwardOnlyKeepsBothSidesMissing(){
        Coverage c=start();for(int i=1;i<36;i++)c.place(a(i,0,i));c.plan();
        assertEquals(9,c.denominator());assertEquals(3,c.counts[Coverage.PASS]);
        assertEquals(2,c.tasks.size());assertEquals(6,c.counts[Coverage.NONE]);
    }
    @Test public void gapReverseAndRealRecheck()throws Exception{
        Coverage c=start();
        for(int i=1;i<36;i++){
            if(i<11||i>25)c.place(a(i,90,i));
            else c.place(a(i,135,i)); // The road itself is observed, just not the target side.
        }
        c.plan();assertEquals(Coverage.NONE,c.cells[1][2].raw());
        String stable=c.cells[1][2].id;
        c.place(a(19,270,55));c.plan();assertEquals(Coverage.NONE,c.cells[1][2].raw());
        for(int i=22;i>13;i--){Sample s=a(i,90,80-i);s.session="return";c.place(s);}
        c.plan();assertEquals(Coverage.PASS,c.cells[1][2].raw());assertEquals(stable,c.cells[1][2].id);
        assertNotEquals(Coverage.PASS,c.cells[1][6].raw());
        assertEquals(9,c.json().getJSONArray("cells").length());
        // One partial LEFT sample changes the reason in the middle, splitting its two gaps.
        assertEquals(4,c.open().length());
        for(Coverage.Task t:c.tasks)assertNotEquals(2,t.dir);
        assertEquals(Coverage.WEAK,c.cells[1][6].raw());
    }
    @Test public void turnInPlaceOrReplayCannotPass(){
        Coverage c=start();
        for(int i=0;i<32;i++)c.place(a(6,45*(i%8),i));
        c.plan();assertEquals(0,c.counts[Coverage.PASS]);
        Coverage b=start();for(int i=0;i<9;i++){Sample f=a(i,0,i);f.hash=1;b.place(f);}
        b.plan();assertEquals(0,b.counts[Coverage.PASS]);
        Coverage d=start();for(int i=0;i<9;i++){Sample f=a(i,0,i);f.fix=fix(i,0,f.ns,2,0);d.place(f);}
        d.plan();assertEquals(0,d.counts[Coverage.PASS]);
    }
    @Test public void degradeAndSeparateRoads(){
        Coverage c=start(); Sample s=a(4,90,3);s.fix=fix(4,0,s.ns,30,1);c.place(s);
        s=a(4,90,4);s.fix=fix(4,20,s.ns,2,1);c.place(s);
        s=a(4,90,5);s.ns+=4_000_000_000L;c.place(s);
        s=a(4,90,6);s.headingError=30;c.place(s);c.plan();
        assertEquals(3,c.offRoad);assertEquals(1,c.noHeading);assertEquals(9,c.counts[Coverage.UNKNOWN]);
        Coverage missing=new Coverage(null,7,Collections.emptySet());missing.place(s);missing.plan();
        assertEquals(0,missing.denominator());assertEquals(1,missing.notPlaced.size());
    }
    @Test public void rejectAlongRoadTeleportEvenWithSmallReportedError(){
        Coverage c=start();c.place(a(1,0,1));c.place(a(28,0,2));c.plan();
        assertEquals(1,c.jumps);assertEquals(Coverage.UNKNOWN,c.cells[2][0].raw());
    }
    @Test public void qualityAndManualExemption(){
        Coverage c=start();Sample s=a(3,90,4);s.issue="过暗";c.place(s);c.plan();
        assertEquals(Coverage.POOR,c.cells[0][2].state());
        Coverage waived=new Coverage(road(),4,Collections.singleton(c.cells[0][2].id));
        waived.place(s);waived.plan();
        assertEquals(1,waived.counts[Coverage.WAIVED]);assertEquals(0,waived.counts[Coverage.PASS]);
        assertEquals(Coverage.POOR,waived.cells[0][2].raw());
    }
    @Test public void curvedRoadAndIntersection()throws Exception{
        ArrayList<Route.Fix> fixes=new ArrayList<>();
        for(int i=0;i<=42;i++)fixes.add(fix(Math.min(i,20),Math.max(0,i-20),(1+i)*1000000000L,2,1));
        Route r=Route.read(Route.build("curve",fixes,10).json());
        assertEquals(2,Route.sector(180,r.project(fix(20,17,100,2,1)).bearing));
        Route x=new Route("x",31,117);x.step=12;x.count=5;
        x.points.add(new Route.Point(0,-10,0));x.points.add(new Route.Point(0,10,20));
        x.points.add(new Route.Point(-10,0,20+Math.sqrt(200)));
        x.points.add(new Route.Point(10,0,40+Math.sqrt(200)));
        assertTrue(x.project(fix(0,0,100,2,1)).ambiguous);
        assertEquals(0,Route.sector(1,359));assertEquals(6,Route.sector(270,0));
    }
    @Test public void refuseBrokenOrStillReference(){
        List<Route.Fix> f=new ArrayList<>();for(int i=0;i<50;i++)f.add(fix(4,0,(1+i)*1000000000L,2,0));
        assertNull(Route.build("still",f,10));f.add(fix(48,0,70_000_000_000L,2,2));
        assertNull(Route.build("broken",f,10));
    }
    @Test public void roundTripSamples(){
        Sample f=a(5,90,2);f.thumb="2000.jpg";String csv=f.csv(new Vision.Result(),0);
        assertEquals(f.hash,Sample.parse("walk",csv).hash);
        f.fix=null;assertNull(Sample.parse("walk",f.csv(new Vision.Result(),0)).fix);
    }
}
