package cn.roadlens;

import android.app.Instrumentation;
import android.content.*;
import android.graphics.*;
import android.os.*;
import android.util.Log;
import android.view.MotionEvent;
import androidx.test.core.app.*;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import java.util.zip.*;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class FenceFlowTest {
    final Context ctx=ApplicationProvider.getApplicationContext();
    File root,rd;
    @Before public void setup()throws Exception{
        root=Archive.dir(ctx.getCacheDir(),"fence-"+Archive.id());
        File project=Archive.create(root,"project","test");
        rd=Archive.create(new File(project,"roads"),"road","capture");
        Archive.save(new File(rd,"road.json"),Archive.road(rd).put("world",true));
    }
    @After public void cleanup()throws Exception{Archive.remove(root);}
    double[] p(double x,double y){return new double[]{x/Route.M,y/Route.M};}
    Fence fence()throws Exception{return new Fence(Arrays.asList(p(0,0),p(90,0),p(90,70),p(0,70)),"测试范围",true);}
    void save()throws Exception{FenceFile.save(rd,fence(),Collections.emptyList());}
    SurveyMap survey()throws Exception{SurveyMap s=SurveyMap.open(rd,Archive.review(rd,true).c);s.save();return s;}
    @Test public void fenceWithoutBaseThenAddGeometryAndRemove()throws Exception{
        save();
        SurveyMap s=survey();assertTrue(s.ready());assertFalse(s.imported);assertTrue(s.map.anchored);
        assertEquals(4,s.border.size());assertTrue(s.map.walls.isEmpty());
        WorldIndex index=new WorldIndex(s.map,Collections.emptyList());
        File pack=new File(root,"fence.zip");WorldPack.write(pack,s,index);
        try(ZipFile z=new ZipFile(pack)){
            assertNotNull(z.getEntry("fence.geojson"));
            assertEquals(0,new JSONObject(WorldFlowTest.read(z,"campus.geojson")).getJSONArray("features").length());
        }
        GeoSheet.Shape building=new GeoSheet.Shape("building"),road=new GeoSheet.Shape("road");
        building.points.addAll(Arrays.asList(p(20,30),p(50,30),p(50,50),p(20,50)));
        road.points.addAll(Arrays.asList(p(-10,10),p(10,10),p(30,10),p(45,10)));
        FenceFile.save(rd,fence(),Arrays.asList(building,road));
        s=survey();assertTrue(s.imported);assertTrue(s.allowed.size()<s.map.roads.size());
        assertFalse(s.plan.route.isEmpty());for(Campus.Edge e:s.plan.route)assertTrue(s.fence.allows(s.map,e));
        assertEquals(4,s.map.walls.size());assertEquals(1,Archive.obj(SurveyMap.base(rd)).getJSONArray("features").getJSONObject(0).getJSONObject("geometry").getJSONArray("coordinates").length());
        String wall=s.map.walls.get(0).id;byte[] before=java.nio.file.Files.readAllBytes(SurveyMap.base(rd).toPath());
        FenceFile.save(rd,new Fence(fence().ring,"观察区",false),Collections.emptyList());
        s=survey();assertEquals(s.map.roads.size(),s.plan.goals);assertNull(s.allowed);
        FenceFile.remove(rd);s=survey();assertNull(s.fence);assertTrue(s.ready());assertEquals(wall,s.map.walls.get(0).id);
        assertTrue(Arrays.equals(before,java.nio.file.Files.readAllBytes(SurveyMap.base(rd).toPath())));
        Log.i("RoadLensCheck","fence only, add geometry, restrict, relax and remove without changing IDs OK");
    }
    @Test public void currentFenceClassifiesPhotosAndTrajectory()throws Exception{
        save();
        File t=Archive.dir(new File(rd,"sessions"),"fixture"),refs=Archive.dir(t,"references");
        Archive.save(new File(t,"session.json"),new JSONObject().put("readable",true).put("frames",10));
        Archive.write(new File(t,"video.mp4"),"synthetic index fixture");
        Archive.write(new File(t,"gps.csv"),"header\n1000000,0,"+25/Route.M+","+25/Route.M+",2,1,gps\n");
        JSONArray photos=new JSONArray();
        for(int x:new int[]{25,-25,1,400}){
            String name="photo"+x+".jpg";Bitmap b=Bitmap.createBitmap(40,40,Bitmap.Config.ARGB_8888);
            try(FileOutputStream out=new FileOutputStream(new File(refs,name))){b.compress(Bitmap.CompressFormat.JPEG,90,out);}b.recycle();
            JSONObject j=new JSONObject().put("file",name).put("state","pending");
            if(x!=400)j.put("lat",25/Route.M).put("lon",x/Route.M).put("accuracy",3);
            photos.put(j);
        }
        Archive.save(References.index(t),new JSONObject().put("frames",photos));
        SurveyMap s=survey();WorldIndex idx=new WorldIndex(s.map,References.list(rd));
        File pack=new File(ctx.getCacheDir(),"fence-check.zip");WorldPack.write(pack,s,idx);
        try(ZipFile z=new ZipFile(pack)){
            String rows=WorldFlowTest.read(z,"observations.jsonl");Set<String> states=new HashSet<>();
            for(String row:rows.trim().split("\n"))states.add(new JSONObject(row).getString("fenceAtExport"));
            assertEquals(new HashSet<>(Arrays.asList("IN","OUT","EDGE","UNKNOWN")),states);
            assertTrue(WorldFlowTest.read(z,"trajectory.csv").contains(",IN\n"));
            assertEquals(4,idx.included.size());assertEquals(4,Fence.read(new JSONObject(WorldFlowTest.read(z,"fence.geojson"))).ring.size());
        }
        Log.i("RoadLensCheck","fence ZIP synthetic classifications IN OUT EDGE UNKNOWN preserved all references");
    }
    static void touch(FenceMap m,int action,float x,float y){
        long t=SystemClock.uptimeMillis();MotionEvent event=MotionEvent.obtain(t,t,action,x,y,0);
        try{m.onTouchEvent(event);}finally{event.recycle();}
    }
    @Test public void mapEditsAndViewportOnlyLoader()throws Exception{
        save();
        Intent intent=new Intent(ctx,FenceActivity.class).putExtra("road",rd.getAbsolutePath()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try(ActivityScenario<FenceActivity> sc=ActivityScenario.launch(intent)){
            Instrumentation in=InstrumentationRegistry.getInstrumentation();in.waitForIdleSync();
            AtomicInteger fetched=new AtomicInteger(),expected=new AtomicInteger();AtomicBoolean loaded=new AtomicBoolean();
            sc.onActivity(a->{
                FenceMap v=a.map;assertEquals(4,a.outline.size());assertNull(v.loader);
                a.fit();double[] pt=a.outline.get(0);float x=v.x(pt),y=v.y(pt);
                assertEquals(pt[0],v.at(x,y)[0],.0000001);
                touch(v,MotionEvent.ACTION_DOWN,x,y);touch(v,MotionEvent.ACTION_MOVE,x+32*v.dp,y-10*v.dp);touch(v,MotionEvent.ACTION_UP,x+32*v.dp,y-10*v.dp);
                assertNotEquals(pt[0],a.outline.get(0)[0],.00000001);a.undo();assertEquals(pt[0],a.outline.get(0)[0],.0000001);
                a.remember(a.copy());a.outline.clear();
                for(double[] q:Arrays.asList(p(0,0),p(90,0),p(90,70),p(0,70))){
                    touch(v,MotionEvent.ACTION_DOWN,v.x(q),v.y(q));touch(v,MotionEvent.ACTION_UP,v.x(q),v.y(q));
                }
                assertEquals(4,a.outline.size());
                // Test source is in the instrumentation package. No automated access to the public tile service.
                v.switchLayer(1,tile->{fetched.incrementAndGet();Bitmap b=Bitmap.createBitmap(256,256,Bitmap.Config.ARGB_8888);b.eraseColor(0xffe2e8dc);return b;});
                v.zoomAt(.2,v.getWidth()*.5f,v.getHeight()*.5f);
                expected.set(v.tiles.size());assertTrue(expected.get()>0);
            });
            for(int i=0;i<50&&!loaded.get();i++){SystemClock.sleep(100);sc.onActivity(a->loaded.set(a.map.loaded()==expected.get()));}
            assertTrue(loaded.get());assertEquals(expected.get(),fetched.get());
            sc.onActivity(a->{
                assertTrue(a.credit.getText().toString().contains("OpenStreetMap"));
                a.map.changed();
            });
            SystemClock.sleep(450);assertEquals(expected.get(),fetched.get());
            sc.onActivity(a->{
                a.map.switchLayer(0,null);
                GeoSheet.Shape walk=new GeoSheet.Shape("road");walk.points.addAll(Arrays.asList(p(10,10),p(80,10)));a.extras.add(walk);
                GeoSheet.Shape block=new GeoSheet.Shape("building");block.points.addAll(Arrays.asList(p(15,30),p(50,30),p(50,53),p(15,53)));a.extras.add(block);
                a.status();
            });
            SystemClock.sleep(350);
            Bitmap screen=in.getUiAutomation().takeScreenshot();
            if(screen!=null)try(FileOutputStream o=new FileOutputStream(new File(ctx.getCacheDir(),"fence-screen.png"))){screen.compress(Bitmap.CompressFormat.PNG,100,o);screen.recycle();}
            sc.recreate();in.waitForIdleSync();
            sc.onActivity(a->{assertEquals(4,a.outline.size());assertEquals(2,a.extras.size());assertNull(a.map.loader);});
            Log.i("RoadLensCheck","fence activity pan/drag/draw/undo, restore, local tiles="+expected.get()+" no duplicate requests");
        }
    }
}
