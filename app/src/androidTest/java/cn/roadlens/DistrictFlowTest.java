package cn.roadlens;

import android.content.*;
import android.graphics.*;
import android.util.Log;
import android.view.*;
import androidx.test.core.app.*;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.*;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class DistrictFlowTest {
    final Context ctx=ApplicationProvider.getApplicationContext();
    File root,rd;
    Fence fence;
    double[] p(double x,double y){return new double[]{x/Route.M,y/Route.M};}
    @Before public void setup()throws Exception{
        root=Archive.dir(ctx.getCacheDir(),"relief-"+Archive.id());
        File project=Archive.create(root,"project","test");
        rd=Archive.create(new File(project,"roads"),"road","capture");
        Archive.save(new File(rd,"road.json"),Archive.road(rd).put("world",true));
        fence=new Fence(Arrays.asList(p(0,0),p(130,0),p(130,110),p(0,110)),"范围",true);
        FenceFile.save(rd,fence,Collections.emptyList());
    }
    @After public void cleanup()throws Exception{Archive.remove(root);}
    JSONObject way(int id,String type,String val,int... xy)throws Exception{
        JSONArray pts=new JSONArray();
        for(int i=0;i<xy.length;i+=2)pts.put(new JSONObject().put("lon",xy[i]/Route.M).put("lat",xy[i+1]/Route.M));
        return new JSONObject().put("id",id).put("type","way").put("geometry",pts)
            .put("tags",new JSONObject().put(type,val).put("building:levels",id+1));
    }
    class Fixture implements DistrictLoader.Data {
        boolean noWays,noTiles;
        @Override public JSONObject ways(Fence f)throws Exception{
            if(noWays)throw new IOException("没有连接");
            return new JSONObject().put("elements",new JSONArray()
                .put(way(1,"building","yes",6,8,44,8,44,32,6,32,6,8))
                .put(way(2,"building","yes",16,64,53,64,53,102,16,102,16,64))
                .put(way(3,"building","yes",78,60,120,60,120,80,96,80,96,100,78,100,78,60))
                .put(way(4,"highway","footway",-20,46,65,46,170,46))
                .put(way(5,"highway","footway",65,-10,65,46,65,130))
                .put(way(6,"natural","water",90,8,121,8,121,35,90,35,90,8)));
        }
        @Override public int[] load(int z,int x,int y)throws Exception{
            if(noTiles)throw new IOException("中断");
            Bitmap tile=Bitmap.createBitmap(256,256,Bitmap.Config.ARGB_8888);
            int mid=128<<z;
            for(int i=0;i<256;i++)for(int j=0;j<256;j++){
                int m=Math.max(1,Math.min(200,28+2*(x*256+i-mid)-(y*256+j-mid)));
                tile.setPixel(i,j,0xff800000|(m<<8));
            }
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            tile.compress(Bitmap.CompressFormat.PNG,100,out);tile.recycle();
            return DistrictLoader.pixels(out.toByteArray());
        }
    }
    void render(SurveyMap s,WorldIndex idx,String prefix)throws Exception{
        AtomicReference<Throwable> failed=new AtomicReference<>();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{
            try{
                WorldView view=new WorldView(ctx,s,idx);CampusMap mini=new CampusMap(ctx,true);
                mini.set(s);mini.position=s.map.point(48/Route.M,68/Route.M);mini.bearing=45;
                for(View v:new View[]{view,mini}){
                    int w=v==mini?440:1040,h=v==mini?440:820;v.layout(0,0,w,h);
                    Bitmap b=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
                    v.draw(new Canvas(b));
                    try(FileOutputStream out=new FileOutputStream(new File(ctx.getCacheDir(),prefix+(v==mini?"-mini":"-model")+".png"))){
                        b.compress(Bitmap.CompressFormat.PNG,100,out);
                    }
                    if(v==mini){
                        assertTrue(mini.oblique);
                        assertEquals(3,mini.city.size());
                        mini.overview=true;mini.draw(new Canvas(b));assertFalse(mini.oblique);
                    }else assertTrue(view.panels.size()>4);
                    b.recycle();
                }
            }catch(Throwable e){failed.set(e);}
        });
        if(failed.get()!=null)throw new AssertionError(failed.get());
    }
    @Test public void terrainAndObjectsRoundTrip()throws Exception{
        District draft=DistrictLoader.fetch(fence,null,new Fixture(),true,true,x->{});
        assertEquals(3,draft.buildings);assertEquals(2,draft.roads);assertEquals(1,draft.areas);
        assertTrue(draft.terrain.high-draft.terrain.low>5);
        assertFalse(SurveyMap.base(rd).exists());
        DistrictLoader.commit(rd,draft,null);
        File t=Archive.dir(new File(rd,"sessions"),"terrain"),refs=Archive.dir(t,"references");
        Archive.save(new File(t,"session.json"),new JSONObject().put("readable",true).put("frames",10));
        Archive.write(new File(t,"video.mp4"),"synthetic index fixture");
        Archive.write(new File(t,"gps.csv"),"header\n1000000,0,"+46/Route.M+","+32/Route.M+",2,1,gps\n");
        Bitmap b=Bitmap.createBitmap(50,40,Bitmap.Config.ARGB_8888);
        try(FileOutputStream out=new FileOutputStream(new File(refs,"view.jpg"))){b.compress(Bitmap.CompressFormat.JPEG,90,out);}b.recycle();
        JSONObject j=new JSONObject().put("file","view.jpg").put("state","pending").put("lat",46/Route.M).put("lon",32/Route.M)
            .put("accuracy",2).put("az",0).put("pitch",8).put("headingError",3);
        Archive.save(References.index(t),new JSONObject().put("frames",new JSONArray().put(j)));
        SurveyMap s=SurveyMap.open(rd,Archive.review(rd,true).c);s.save();
        assertEquals(14,s.map.walls.size());assertTrue(s.map.osm);
        assertEquals(0,s.plan.unreachable);assertEquals(s.map.roads.size(),s.allowed.size());
        WorldIndex idx=new WorldIndex(s.map,References.list(rd));
        assertEquals(1,idx.frames.size());
        WorldLens.Match hit=idx.frames.values().iterator().next();
        assertTrue(hit.center.startsWith("osm-w2/F"));
        render(s,idx,"terrain");
        File pack=new File(ctx.getCacheDir(),"terrain-check.zip");WorldPack.write(pack,s,idx);
        try(ZipFile z=new ZipFile(pack)){
            assertTrue(WorldFlowTest.read(z,"scene.obj").contains("o terrain\n"));
            assertTrue(WorldFlowTest.read(z,"SOURCES.txt").contains("ODbL"));
        }
        try{DistrictLoader.commit(rd,draft,null);fail("stale preview");}catch(IOException ok){}
        Log.i("RoadLensCheck","terrain synthetic 3 buildings, paths, water, model + mini, ZIP, stale preview refused");
    }
    @Test public void independentFailuresAndOfflineJson()throws Exception{
        Fixture data=new Fixture();data.noTiles=true;
        District geo=DistrictLoader.fetch(fence,null,data,true,true,x->{});
        assertNull(geo.terrain);assertEquals(3,geo.buildings);assertEquals(1,geo.warnings.size());
        data.noTiles=false;data.noWays=true;
        District relief=DistrictLoader.fetch(fence,null,data,true,true,x->{});
        assertEquals(0,relief.roads);assertNotNull(relief.terrain);
        data.noTiles=true;
        District none=DistrictLoader.fetch(fence,null,data,true,true,x->{});
        assertFalse(none.changed());assertFalse(SurveyMap.base(rd).exists());
        JSONObject disk=new Fixture().ways(fence).put("roadlensTerrain",relief.terrain.json());
        District d=DistrictLoader.local(fence,null,new ByteArrayInputStream(disk.toString().getBytes("UTF-8")));
        assertEquals(2,d.roads);assertNotNull(d.terrain);
        DistrictLoader.commit(rd,d,null);
        SurveyMap.correct(rd,"osm-w2",21);
        assertEquals(21,SurveyMap.model(rd).byId.get("osm-w2/F1").height,.01);
    }
    @Test public void parallelEdgesProduceOnlyCandidatePaths(){
        Bitmap b=Bitmap.createBitmap(600,380,Bitmap.Config.ARGB_8888);
        b.eraseColor(Color.rgb(40,60,75));
        Canvas c=new Canvas(b);Paint pen=new Paint();pen.setColor(Color.LTGRAY);
        c.drawRect(5,168,595,192,pen);
        List<RoadFinder.Strip> strips=RoadFinder.find(b,Collections.emptyList());b.recycle();
        assertTrue(strips.stream().anyMatch(s->s.length>430&&s.distance(260,180)<4&&s.shape().inferred));
        assertFalse(SurveyMap.base(rd).exists());
    }
    @Test public void restoreOlderMapHeadersAndPreserveManualHeights()throws Exception{
        District d=DistrictLoader.fetch(fence,null,new Fixture(),true,true,x->{});
        DistrictLoader.commit(rd,d,null);SurveyMap.correct(rd,"osm-w2",22.7);
        SurveyMap s=SurveyMap.open(rd,Archive.review(rd,true).c);s.save();
        File pack=new File(root,"map.zip");
        WorldPack.write(pack,s,new WorldIndex(s.map,Collections.emptyList()));
        MapRestore draft;
        try(InputStream in=new FileInputStream(pack)){draft=MapRestore.parse(in);}
        File next=Archive.create(new File(Archive.create(root,"project","new"),"roads"),"road","new");
        draft.install(next);
        assertNotNull(SurveyMap.model(next).terrain);
        assertEquals("范围",FenceFile.load(next).name);
        assertEquals(22.7,SurveyMap.model(next).byId.get("osm-w2/F1").height,.001);
        assertEquals(0,Archive.takes(next).length);
        try{draft.install(next);fail("overwrite");}catch(IOException ok){}
        ByteArrayOutputStream legacy=new ByteArrayOutputStream();
        try(ZipOutputStream out=new ZipOutputStream(legacy)){
            WorldPack.add(out,"PROMPT.md","old");
            WorldPack.add(out,"campus.geojson","{\"type\":\"FeatureCollection\",\"features\":[]}");
            WorldPack.add(out,"fence.geojson",fence.json().toString());
            WorldPack.add(out,"scene.json","{\"axis\":\"east_north_up\"}");
        }
        MapRestore old=MapRestore.parse(new ByteArrayInputStream(legacy.toByteArray()));
        assertNull(old.geometry);assertEquals("范围",old.fence.name);
    }
    @Test public void endpointFallbackIsLimitedAndOptional()throws Exception{
        class Fake extends DistrictLoader.Online {
            int count;
            boolean refused;
            Fake(boolean allow){super(0,allow);}
            @Override byte[] get(String url,String post,int limit)throws Exception{
                count++;
                if(refused)throw new IOException("请求频繁");
                if(count==1)throw new java.net.UnknownHostException();
                assertTrue(url.startsWith("https://overpass-api.de/"));
                return "{\"elements\":[]}".getBytes("UTF-8");
            }
        }
        Fake no=new Fake(false);
        try{no.ways(fence);fail("consent");}catch(java.net.UnknownHostException expected){}
        assertEquals(1,no.count);
        Fake blocked=new Fake(true);blocked.refused=true;
        try{blocked.ways(fence);fail("throttle");}catch(IOException expected){}
        assertEquals(1,blocked.count);
        Fake available=new Fake(true);available.ways(fence);assertEquals(2,available.count);
        assertEquals("overpass-api.de",available.used);
    }
    @Test public void optionalPublicExample()throws Exception{

        // Fixed example in the Overpass manual, never a device fix or a user project.
        Fence sample=new Fence(Arrays.asList(new double[]{-.001,51.477},new double[]{.001,51.477},
            new double[]{.001,51.478},new double[]{-.001,51.478}),"Public example",true);
        String q=District.query(sample);
        assertTrue(q.contains("[out:json]"));assertTrue(q.endsWith("out geom;"));assertFalse(q.contains(sample.name));
        if(!"yes".equals(InstrumentationRegistry.getArguments().getString("testPublicArea")))return;
        District d=DistrictLoader.fetch(sample,null,new DistrictLoader.Online(),true,true,x->{});
        String result="host="+d.base.optString("osmService")+" ways="+d.roads+" buildings="+d.buildings+" areas="+d.areas+" dem="+(d.terrain!=null)+" "+d.summary();
        Archive.write(new File(ctx.getCacheDir(),"public-test.txt"),result);
        Log.i("RoadLensCheck","public sample "+result);
        assertTrue(result,d.roads>0&&d.buildings>0&&d.terrain!=null);
        FenceFile.save(rd,sample,Collections.emptyList());
        DistrictLoader.commit(rd,d,null);
        try(ActivityScenario<MainActivity> sc=ActivityScenario.launch(MainActivity.class)){
            sc.onActivity(a->{
                try{
                    a.road=rd;a.readRoad();a.roadPage();
                    assertNotNull(CameraFlowTest.find(a.getWindow().getDecorView(),"补充路网与地形"));
                }catch(Exception e){throw new RuntimeException(e);}
            });
            android.os.SystemClock.sleep(720);
            Bitmap screen=InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();
            assertNotNull(screen);
            try(FileOutputStream out=new FileOutputStream(new File(ctx.getCacheDir(),"public-screen.png"))){
                screen.compress(Bitmap.CompressFormat.PNG,100,out);
            }finally{screen.recycle();}
        }
    }
}
