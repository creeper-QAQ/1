package cn.roadlens;

import java.util.*;
import org.junit.Test;
import org.json.*;
import static org.junit.Assert.*;

public class WorldTest {
    static GeoSheet.Shape shape(String kind,double... p){
        GeoSheet.Shape s=new GeoSheet.Shape(kind);
        for(int i=0;i<p.length;i+=2)s.points.add(new double[]{p[i],p[i+1]});
        return s;
    }
    static GeoSheet grid()throws Exception{return new GeoSheet(0,0,0,0,100,0,100/Route.M,0);}
    static Campus scene()throws Exception{
        return Campus.parse(grid().build(Arrays.asList(
            shape("building",-8,-12,1,-12,1,-16,-8,-16),
            shape("roof",2,-12,9,-12,9,-16,2,-16),
            shape("roof",-8,-24,1,-24,1,-28,-8,-28),
            shape("area",-7,-2,7,-2,7,-8,-7,-8),
            shape("road",-7,0,0,0,7,0)),3));
    }
    static JSONObject frame()throws Exception{
        return new JSONObject().put("width",1000).put("height",800).put("lat",0).put("lon",0).put("accuracy",2)
            .put("headingError",3).put("turnDps",5).put("focalPxEstimate",800)
            .put("cameraToENU",new JSONArray(new double[]{1,0,0,0,0,1,0,-1,0}));
    }
    @Test public void rotationAndScale()throws Exception{
        GeoSheet g=new GeoSheet(0,0,0,0,100,0,0,200/Route.M);
        assertEquals(2,g.metresPerPixel,.0001);
        assertEquals(-20,g.geo(0,-10).getDouble(0)*Route.M,.00001);
        assertEquals(20,g.geo(10,0).getDouble(1)*Route.M,.00001);
    }
    @Test public void rejectCollapsedRegistrationAndCrossing()throws Exception{
        try{new GeoSheet(1,2,0,0,2,3,1,1);fail("tiny baseline");}catch(java.io.IOException ok){}
        assertFalse(GeoSheet.simple(shape("building",0,0,4,7,0,9,9,0).points));
    }
    @Test public void twoBuildingsGroundAndOcclusion()throws Exception{
        WorldLens.Match match=WorldLens.project(scene(),frame());
        assertEquals("B1/F1",match.center);assertEquals(63,match.rays);
        assertTrue(match.trustedPose);assertTrue(match.hits.containsKey("B2/F1"));
        assertTrue(match.hits.containsKey("area/P4"));
        assertFalse(match.hits.containsKey("B3/F1"));
        assertTrue(Integer.bitCount(match.hits.get(match.center).mask)>1);
        assertEquals(12,match.pose.getDouble("rangeM"),.01);
        assertTrue(match.json().getJSONArray("candidates").length()>=3);
    }
    @Test public void missingDataCannotProduceCoverage()throws Exception{
        Campus c=scene();
        assertTrue(WorldLens.project(c,frame().put("accuracy",35)).hits.isEmpty());
        assertTrue(WorldLens.project(c,frame().put("headingValid",false)).hits.isEmpty());
        assertTrue(WorldLens.project(c,frame().put("headingError",28)).hits.isEmpty());
        JSONObject j=frame();j.remove("focalPxEstimate");
        assertEquals(1,WorldLens.project(c,j).rays);
        assertEquals(0,WorldLens.project(c,new JSONObject()).rays);
    }
    @Test public void filterTasksAndRetainConnectors()throws Exception{
        Campus m=scene();Campus.Plan p=m.plan(0,true,Collections.singleton(m.roads.get(1)));
        assertEquals(1,p.goals);assertEquals(2,p.route.size());assertEquals(14,p.metres,.01);
        assertEquals(0,m.plan(0,true,Collections.emptySet()).route.size());
    }
    @Test public void opticalOrientationAndTimestamp()throws Exception{
        Sample s=new Sample();s.device=new float[]{1,0,0,0,0,-1,0,1,0};s.declination=10;
        s.ns=1000000000;s.attitudeNs=s.ns;s.fix=new Route.Fix(s.ns,0,0,2,1);s.az=10;s.pitch=0;s.headingError=3;
        JSONObject f=new JSONObject().put("width",900).put("height",1600);
        WorldLens.attach(f,s,WorldLens.row(s,0,1.6,.9).split(","));
        double[] v=WorldLens.direction(f,.5,.5);assertEquals(10,Route.angle(v[0],v[1]),1e-6);
        assertEquals(1440,f.getDouble("focalPxEstimate"),.01);
        s.attitudeNs=1;JSONObject stale=new JSONObject();
        WorldLens.attach(stale,s,WorldLens.row(s,0,1.6,.9).split(","));
        assertFalse(stale.has("cameraToENU"));
    }
}
