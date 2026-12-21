package cn.roadlens;

import org.junit.Test;
import org.json.*;
import static org.junit.Assert.*;
public class CampusTest {
    static Campus map()throws Exception{
        return Campus.parse(new JSONObject("""
        {"type":"FeatureCollection","features":[
        {"type":"Feature","geometry":{"type":"LineString","coordinates":[[0,0],[0.0001,0],[0.0002,0]]}},
        {"type":"Feature","geometry":{"type":"LineString","coordinates":[[0.0001,0],[0.0001,-0.0001]]}},
        {"type":"Feature","geometry":{"type":"LineString","coordinates":[[0.0004,0],[0.0005,0]]}},
        {"type":"Feature","properties":{"access":"private"},"geometry":{"type":"LineString","coordinates":[[0.0002,0],[0.0004,0]]}},
        {"id":"a","geometry":{"type":"Polygon","coordinates":[[[0,0.0001],[0.0002,0.0001],[0.0002,0.0002],[0,0.0002],[0,0.0001]]]}},
        {"id":"lampA","properties":{"prototype":"lamp"},"geometry":{"type":"Point","coordinates":[0.0001,0]}}
        ]}
        """));
    }
    @Test public void noStraightShortcut()throws Exception{
        Campus c=map();Campus.Plan p=c.plan(0,false);
        assertEquals(4,c.roads.size());assertEquals(1,p.unreachable);assertEquals(3,p.goals);
        assertEquals(4,p.route.size());assertEquals(44.48,p.metres,.1);
        for(int i=0;i<p.route.size();i++)assertTrue(p.via.get(i).edges.contains(p.route.get(i)));
        assertEquals(1,c.scene().getJSONArray("assets").length());
    }
    static Sample shot(double lon){
        Sample s=new Sample();s.ns=100;s.fix=new Route.Fix(100,0,lon,2,1);
        s.az=0;s.headingError=4;s.pitch=0;return s;
    }
    @Test public void accuracyPerturbationAndOcclusion()throws Exception{
        Campus c=map();Sample s=shot(.0001);
        Campus.Hit h=c.match(s);assertTrue(h.stable);assertEquals("a/F1",h.center.id);
        assertEquals(180,h.center.normal,.001);
        assertFalse(c.match(shot(.000002)).stable);
        s.az=180;assertNull(c.match(s).center);s.az=0;s.pitch=50;assertNull(c.match(s).center);
        s.pitch=0;s.headingError=19;assertNull(c.match(s).center);
    }
    @Test public void walkingIsNotEvidence()throws Exception{
        Campus c=map();Campus.Edge e=c.roads.get(0);
        for(int i=1;i<9;i++){Sample s=shot(i*.00001);c.observe(s,true);}
        assertTrue(e.walked!=0);assertTrue(e.needed());
        for(int i=1;i<9;i++){Sample s=shot(i*.00001);s.linked=true;c.observe(s,true);}
        assertFalse(e.needed());assertEquals(2,c.plan(0,true).goals);
        e.missing=true;assertEquals(3,c.plan(0,true).goals);
    }
    @Test public void noJunctionAtInterpolatedMidpoint()throws Exception{
        Campus c=new Campus();
        c.line(new JSONArray("[[-0.00015,0],[0.00015,0]]"),"1","a",new JSONObject());
        c.line(new JSONArray("[[0,-0.00015],[0,0.00015]]"),"2","b",new JSONObject());
        assertEquals(2,c.plan(0,false).unreachable);
        assertEquals(2,c.plan(0,false).goals);
    }
    @Test(expected=Exception.class) public void rejectUnknownCrs()throws Exception{
        Campus.parse(new JSONObject("{\"crs\":\"xyz\",\"type\":\"FeatureCollection\",\"features\":[]}"));
    }
}
