package cn.roadlens;

import org.json.*;
import org.junit.Test;
import java.io.*;
import java.util.*;
import static org.junit.Assert.*;

public class DistrictTest {
    static double[] p(double x,double y){return new double[]{x/Route.M,y/Route.M};}
    static Fence fence()throws Exception{
        return new Fence(Arrays.asList(p(0,0),p(100,0),p(100,100),p(0,100)),"test",true);
    }
    static JSONObject way(int n,JSONObject tags,double... points)throws Exception{
        JSONArray g=new JSONArray();
        for(int i=0;i<points.length;i+=2)g.put(new JSONObject().put("lon",points[i]/Route.M).put("lat",points[i+1]/Route.M));
        return new JSONObject().put("type","way").put("id",n).put("tags",tags).put("geometry",g);
    }
    static JSONObject street(int id,double... points)throws Exception{return way(id,new JSONObject().put("highway","footway"),points);}
    static JSONObject roof(int id,int x,String tag,String value)throws Exception{
        return way(id,new JSONObject().put("building","yes").put(tag,value),x,10,x+12,10,x+12,30,x,30,x,10);
    }
    static JSONObject raw(JSONObject... ways)throws Exception{return new JSONObject().put("elements",new JSONArray(Arrays.asList(ways)));}
    @Test public void importKeepsRoadTopologyAndSkipsRestrictedWays()throws Exception{
        District d=new District(fence(),null);
        JSONObject privateWay=street(3,5,2,6,10);privateWay.getJSONObject("tags").put("access","private");
        d.addOsm(raw(street(1,-50,50,50,50,150,50),street(2,50,50,50,90),privateWay,
            way(4,new JSONObject().put("highway","motorway"),1,2,3,4),street(5,-10,0,-10,150)));
        d.validate();Campus m=Campus.parse(d.base);
        assertEquals(2,d.roads);assertEquals(3,d.skipped);
        assertEquals(3,m.nearest(m.point(50/Route.M,50/Route.M)).edges.size());
        for(Campus.Edge e:m.roads)assertTrue(d.fence.allows(m,e));
        assertEquals(0,m.plan(0,false).unreachable);
    }
    @Test public void concaveCutsNeverProducePhantomBridge()throws Exception{
        Fence f=new Fence(Arrays.asList(p(0,0),p(100,0),p(100,100),p(60,100),p(60,35),p(40,35),p(40,100),p(0,100)),"U",true);
        District d=new District(f,null);
        d.addOsm(raw(street(7,-40,60,120,60)));
        Campus m=Campus.parse(d.base);double length=0;
        for(Campus.Edge e:m.roads){assertTrue(f.allows(m,e));length+=e.len;}
        assertEquals(80,length,.01);assertTrue(m.plan(0,false).unreachable>0);
    }
    @Test public void isolatedTipDoesNotChooseInitialItinerary()throws Exception{
        District d=new District(fence(),null);
        d.addOsm(raw(street(1,5,-5,5,2),street(2,0,25,50,25,100,25)));
        Campus m=Campus.parse(d.base);
        Campus.Plan plan=m.plan(m.largestComponent(null),false);
        assertEquals(1,plan.unreachable);assertEquals(100,plan.metres,.05);
        Set<Campus.Edge> allowed=Collections.singleton(m.roads.get(0));
        assertEquals(0,m.largestComponent(allowed));
    }
    @Test public void stableWayIdsHeightsAndLandClass()throws Exception{
        District d=new District(fence(),null);
        JSONObject ways=raw(roof(10,0,"height","12.6 m"),roof(11,25,"building:levels","5"),
            roof(12,50,"height","invalid"),roof(13,130,"height","12m"),
            way(16,new JSONObject().put("natural","water"),4,65,15,65,15,84,4,84,4,65));
        d.addOsm(ways);d.validate();
        Campus m=Campus.parse(d.base);assertEquals(12,m.walls.size());
        assertEquals("water",m.areas.get(0).cover);
        assertEquals(12.6,m.byId.get("osm-w10/F1").height,.001);
        assertEquals(16,m.byId.get("osm-w11/F1").height,.001);
        assertEquals("levels",m.byId.get("osm-w11/F1").heightSource());
        assertEquals("default",m.byId.get("osm-w12/F2").heightSource());
        District next=new District(fence(),d.base);next.addOsm(ways);
        assertFalse(next.changed());assertEquals(4,next.features.length());
        assertEquals(4,d.features.length());
    }
    @Test public void badShapesAndPartialServiceResultsAreNotCommitted()throws Exception{
        District d=new District(fence(),null);
        d.addOsm(raw(way(1,new JSONObject().put("building","yes"),1,1,20,17,1,17,20,1,1,1)));
        assertFalse(d.changed());
        try{d.addOsm(raw(street(1,1,1,25,1)).put("remark","timeout"));fail("partial");}catch(IOException ok){}
        assertFalse(d.changed());
        assertTrue(District.query(fence()).endsWith("out geom;"));
        try{District.query(new Fence(Fence.circle(0,0,2400),"",false));fail("limits");}catch(IOException ok){}
    }
    static Relief grid(double... elevations)throws Exception{
        return new Relief(0,0,100/Route.M,100/Route.M,2,2,elevations,"local");
    }
    @Test public void interpolationUsesMeshDiagonalAndClampsOutside()throws Exception{
        Relief r=Relief.read(grid(10,15,16,26).json());
        Campus m=new Campus();m.attach(r);
        assertEquals(8,m.ground(0,0),.0001);assertEquals(0,m.ground(-200,-50),.001);
        assertEquals(16,m.ground(50,160),.001);assertEquals(10,r.low,.01);
        assertEquals(26,r.high,.01);assertTrue(r.covers(fence()));
        try{grid(1,2,3,Double.NaN);fail("NaN");}catch(IOException ok){}
    }
    @Test public void terrariumRgbAndSeamFetch()throws Exception{
        assertEquals(15.5,Relief.decode(0xff800f80),.001);
        assertEquals(-.5,Relief.decode(0xff7fff80),.001);
        try{Relief.decode(0xff000000);fail("void");}catch(IOException ok){}
        int[] requests={0};
        Relief.Sampler s=new Relief.Sampler((z,x,y)->{
            requests[0]++;int[] pix=new int[65536];Arrays.fill(pix,0xff800000+((x+y*2)<<8));return pix;
        },1);
        assertEquals(1.5,s.sample(0,0),.001);
        assertEquals(1.5,s.sample(0,0),.001);
        assertEquals(4,requests[0]);
    }
    @Test public void independentTerrainAndCameraGainElevationTogether()throws Exception{
        District d=new District(fence(),null);d.addTerrain(grid(50,60,50,60));d.validate();
        Campus m=Campus.parse(d.base);assertTrue(m.walls.isEmpty());assertTrue(m.anchored);
        JSONObject frame=new JSONObject().put("lat",50/Route.M).put("lon",50/Route.M)
            .put("accuracy",3).put("az",90).put("pitch",0).put("headingError",0);
        WorldLens.Match match=WorldLens.project(m,frame);
        assertEquals(6.55,match.pose.getJSONArray("position").getDouble(2),.001);
        assertEquals("ground",match.center);
        assertEquals(15.5,match.pose.getDouble("rangeM"),.02);
        assertEquals(6.55,match.pose.getJSONArray("centerHit").getDouble(2),.02);
    }
    @Test public void uphillBuildingIsOccludedBelowHorizonAndRoofStaysLevel()throws Exception{
        District d=new District(fence(),null);d.addTerrain(grid(30,50,30,50));
        d.addOsm(raw(roof(22,50,"height","9")));d.validate();Campus m=Campus.parse(d.base);
        Campus.V eye=m.point(20/Route.M,0);
        assertNull(m.ray(eye.x,eye.y,90,0,null));
        assertNotNull(m.ray(eye.x,eye.y,90,15,null));
        for(Campus.Wall w:m.walls)assertEquals(21.4,w.top(),.001);
        assertEquals("map",m.scene().getJSONArray("walls").getJSONObject(0).getString("heightSource"));
    }
    @Test public void roadCandidateSourceSurvivesDraftAndGeojson()throws Exception{
        GeoSheet.Shape shape=new GeoSheet.Shape("road");shape.inferred=true;
        shape.points.add(new double[]{0,0});shape.points.add(new double[]{50,0});
        GeoSheet g=new GeoSheet(0,0,0,0,50,0,50/Route.M,0);
        JSONObject geo=g.build(Collections.singletonList(GeoSheet.Shape.read(shape.json())),3);
        assertEquals("road_candidate_accepted",geo.getJSONArray("features").getJSONObject(0).getJSONObject("properties").getString("source"));
    }
}
