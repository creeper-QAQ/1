package cn.roadlens;

import org.junit.Test;
import org.json.*;
import java.io.*;
import static org.junit.Assert.*;

public class CorridorTest {
    static Campus line()throws Exception{
        Campus m=new Campus();
        m.line(new JSONArray("[[0,0],[0.00015,0],[0.0003,0]]"),"path","test",new JSONObject());
        return m;
    }
    static Sample frame(double x,double bearing,double pitch){
        Sample s=new Sample();s.session="track";s.ms=(long)x*500;s.ns=100;
        s.fix=new Route.Fix(100,0,x/Route.M,1,1);s.az=bearing;s.pitch=pitch;s.headingError=3;s.linked=true;return s;
    }
    @Test public void virtualWallsAreNotBuildings()throws Exception{
        Campus m=line();Corridor c=new Corridor(m,Corridor.create(m,0,2,10,12,9,1.5));
        assertEquals(4,c.panels.size());assertEquals(0,m.scene().getJSONArray("walls").length());
        assertEquals(0,c.hit(frame(5,0,0),true));assertEquals(3,c.hit(frame(5,180,0),true));
        assertEquals(1,c.hit(frame(5,0,18),true));assertEquals(2,c.hit(frame(5,0,32),true));
        assertEquals(-1,c.hit(frame(5,90,0),true));
        assertEquals(1,c.panels.get(0).bins[0].state());
        c.hit(frame(5,0,0),true);assertEquals(1,c.panels.get(0).bins[0].state());
        c.hit(frame(9,350,0),true);assertEquals(2,c.panels.get(0).bins[0].state());
        assertEquals(0,c.panels.get(1).bins[1].state());
        assertEquals("virtual_target_not_surface",c.json().getString("type"));
    }
    @Test public void orientationFlipAndReject()throws Exception{
        Campus m=line();Corridor c=new Corridor(m,Corridor.create(m,2,0,10,12,9,1.5));
        assertEquals(9,c.hit(frame(5,0,0),true));
        Sample s=frame(5,180,0);s.repeat=true;c.hit(s,true);
        s.repeat=false;s.issue="过暗";c.hit(s,true);assertEquals(0,c.panels.get(2).bins[0].n);
        s.issue="";s.headingError=17;assertEquals(-1,c.hit(s,true));
        s.headingError=5;s.fix=new Route.Fix(100,0,5/Route.M,7,1);assertEquals(-1,c.hit(s,true));
    }
    @Test(expected=IOException.class) public void noFabricatedRoute()throws Exception{
        Campus m=line();m.line(new JSONArray("[[0.001,0],[0.0011,0]]"),"other","test",new JSONObject());
        Corridor.create(m,0,m.nodes.size()-1,10,12,9,1.55);
    }
}
