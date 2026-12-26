package cn.roadlens;

import android.Manifest;
import android.content.*;
import android.graphics.Bitmap;
import android.media.*;
import android.os.*;
import android.util.Log;
import android.view.*;
import android.widget.*;
import androidx.documentfile.provider.DocumentFile;
import androidx.test.core.app.*;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.rule.GrantPermissionRule;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.*;
import org.junit.runner.RunWith;
import org.json.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class CameraFlowTest {
    @Rule public GrantPermissionRule permission=GrantPermissionRule.grant(Manifest.permission.CAMERA,
      Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION);
    final Context ctx=ApplicationProvider.getApplicationContext();
    static View find(View v,String needle){
        if(v instanceof TextView&&((TextView)v).getText().toString().equals(needle))return v;
        if(v instanceof ViewGroup){
            ViewGroup parent=(ViewGroup)v;
            for(int i=0;i<parent.getChildCount();i++){
                View item=find(parent.getChildAt(i),needle);if(item!=null)return item;
            }
        }
        return null;
    }
    static boolean click(ActivityScenario<CaptureActivity> sc,String label,int seconds){
        AtomicBoolean touched=new AtomicBoolean();
        long finish=SystemClock.elapsedRealtime()+1000L*seconds;
        while(!touched.get()&&SystemClock.elapsedRealtime()<finish){
            sc.onActivity(a->{
                View v=find(a.getWindow().getDecorView(),label);
                if(v!=null&&v.isEnabled())touched.set(v.performClick());
            });
            if(!touched.get())SystemClock.sleep(250);
        }
        return touched.get();
    }
    static void record(ActivityScenario<CaptureActivity> sc,String label) {
        assertTrue("missing "+label,click(sc,label,24));
        // Without a precise fix, the app asks for a second tap. No test location is supplied.
        SystemClock.sleep(350);
        click(sc,label,1);
        assertTrue("no encoded data after retry",click(sc,"标记路段",30));
        SystemClock.sleep(6000);
    }
    private static String fixture(){return "{\"type\":\"FeatureCollection\",\"features\":[{\"id\":\"A\",\"geometry\":{\"type\":\"Polygon\",\"coordinates\":[[[0,0],[0.0002,0],[0.0002,0.0002],[0,0.0002],[0,0]]]}},{\"geometry\":{\"type\":\"LineString\",\"coordinates\":[[0,-0.0001],[0.0002,-0.0001]]}}]}";}
    @Test public void mapToItineraryAndActivity()throws Exception{
        File root=Archive.dir(ctx.getFilesDir(),"projects"),project=Archive.create(root,"project","CI");
        File road=Archive.create(new File(project,"roads"),"road","test");
        String content=fixture();
        try{
            SurveyMap.install(road,new ByteArrayInputStream(content.getBytes("UTF-8")));
            SurveyMap data=SurveyMap.open(road,Archive.review(road,true).c);
            assertNotNull(data.vantage(data.map.walls.get(0)));
            data.save();assertEquals(4,Archive.obj(new File(road,"scene.json")).getJSONArray("walls").length());
            assertTrue(data.plan.metres>20);
            try(ActivityScenario<MainActivity> sc=ActivityScenario.launch(MainActivity.class)){
                sc.onActivity(a->{a.road=road;a.survey=data;a.mapPage();assertNotNull(find(a.getWindow().getDecorView(),"规划补拍"));});
                SystemClock.sleep(600);
                sc.onActivity(a->{a.gallery();assertNotNull(find(a.getWindow().getDecorView(),"建模参考图库"));});
            }
        }finally{Archive.remove(project);}
    }
    @Test public void launchAndShowProjectHome(){
        try(ActivityScenario<MainActivity> sc=ActivityScenario.launch(MainActivity.class)){
            sc.onActivity(a->assertNotNull(find(a.getWindow().getDecorView(),"空间采集")));
        }
    }
    @Test public void worldCaptureKeepsUnlocatedVideo()throws Exception{
        File area=Archive.dir(ctx.getCacheDir(),"world-camera-"+Archive.id());
        File project=Archive.create(area,"project","World camera AVD");
        File road=Archive.create(new File(project,"roads"),"road","World");
        Archive.save(new File(road,"road.json"),Archive.road(road).put("world",true));
        SurveyMap.install(road,new ByteArrayInputStream(fixture().getBytes("UTF-8")));
        FenceFile.save(road,new Fence(Fence.circle(0,0,100),"test",true),Collections.emptyList());
        SurveyMap map=SurveyMap.open(road,Archive.review(road,true).c);
        map.target="A/F1";map.fill=true;map.compute();map.save();
        Intent intent=new Intent(ctx,CaptureActivity.class).putExtra("road",road.getAbsolutePath()).putExtra("world",true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try(ActivityScenario<CaptureActivity> sc=ActivityScenario.launch(intent)){
            record(sc,"开始录制");assertTrue(click(sc,"结束",8));
            for(int i=0;i<140;i++){
                File[] dirs=Archive.takes(road);
                if(dirs.length>0&&Movie.active.isEmpty()&&Archive.obj(new File(dirs[dirs.length-1],"session.json")).optBoolean("finalized"))break;
                SystemClock.sleep(250);
            }
        }
        int frames=0;
        for(File dir:Archive.takes(road)){
            assertTrue(new File(dir,"fence_at_capture.geojson").isFile());
            assertTrue(Archive.read(new File(dir,"fence_samples.csv")).startsWith("elapsed_ns,"));
            frames+=References.extract(dir,map.map);
        }
        WorldIndex idx=new WorldIndex(map.map,References.list(road));
        assertEquals(0,idx.projected);assertEquals(0,idx.located);assertEquals(0,idx.confirmed);
        assertEquals(1,Archive.review(road,true).activeTakes);
        assertEquals(frames,idx.included.size());
        Log.i("RoadLensCheck","world mode recording: usable MP4=1, photos="+frames+" unlocated="+idx.included.size());
        Archive.remove(area);
    }
    @Test public void actualCameraApiPauseResumeInspectExport()throws Exception{
        File area=Archive.dir(ctx.getCacheDir(),"androidTest-"+Archive.id());
        File project=Archive.create(area,"project","Device test");
        File road=Archive.create(new File(project,"roads"),"road","Camera");
        SurveyMap.install(road,new ByteArrayInputStream(fixture().getBytes("UTF-8")));
        Intent intent=new Intent(ctx,CaptureActivity.class).putExtra("road",road.getAbsolutePath()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try(ActivityScenario<CaptureActivity> sc=ActivityScenario.launch(intent)){
            record(sc,"开始录制");
            assertTrue("pause",click(sc,"暂停封段",8));
            record(sc,"继续录制");
            assertTrue("stop",click(sc,"结束",6));
            for(int i=0;i<100;i++){
                File[] dirs=Archive.takes(road);
                if(dirs.length>=2&&Movie.active.isEmpty()&&Archive.obj(new File(dirs[dirs.length-1],"session.json")).optBoolean("finalized"))break;
                SystemClock.sleep(250);
            }
        }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        File[] dirs=Archive.takes(road);assertTrue(dirs.length==2||dirs.length==3);
        int successful=0,failed=0,live=0;
        for(File dir:dirs){
            JSONObject j=Archive.obj(new File(dir,"session.json"));
            JSONObject diagnostics=Archive.obj(new File(dir,"diagnostics.json"));
            Log.i("RoadLensCheck","session="+j+" diagnostics="+diagnostics);
            if(!Archive.usable(dir,j)){
                // An automatic compatibility retry may retain one initial empty diagnostic take.
                assertTrue(j.toString(),successful==0&&++failed==1&&j.optLong("frames")==0);
                continue;
            }
            successful++;
            int rows=Archive.read(new File(dir,"surface.csv")).split("\n").length-1;
            live+=rows;
            int n=References.extract(dir,new Campus());
            assertTrue(References.index(dir).isFile());
            Log.i("RoadLensCheck","preview rows="+rows+" extracted="+n+" index="+Archive.obj(References.index(dir)).optInt("decodedAttempts"));
            if(n>0){
                JSONObject first=Archive.obj(References.index(dir)).getJSONArray("frames").getJSONObject(0);
                References.Item item=new References.Item(dir,first);
                assertTrue(item.photo.length()>100);assertEquals("pending",first.getString("state"));
                References.tag(item,"confirmed","paving","","paving");
                assertEquals("confirmed",Archive.obj(References.index(dir)).getJSONArray("frames").getJSONObject(0).getString("state"));
                assertEquals(0,References.extract(dir,new Campus()));
            }
            assertTrue("no analysis samples",diagnostics.optInt("samples")>=2);
            assertTrue("no camera metadata",diagnostics.optInt("cameraResults")>0);
            assertTrue(Archive.read(new File(dir,"marks.csv")).split("\n").length>=2);
            assertTrue(Archive.read(new File(dir,"video_frames.csv")).split("\n").length>2);
            MediaMetadataRetriever mmr=new MediaMetadataRetriever();
            try{
                mmr.setDataSource(new File(dir,"video.mp4").getPath());
                Bitmap frame=mmr.getFrameAtTime(0);assertNotNull(frame);frame.recycle();
            }finally{mmr.release();}
        }
        assertEquals("require two real decodable MP4 takes",2,successful);
        assertTrue("no actual preview samples",live>0);
        Archive.Review report=Archive.review(road,true);
        SurveyMap world=SurveyMap.open(road,report.c);world.save();
        WorldIndex index=new WorldIndex(world.map,References.list(road));
        File packed=new File(area,"scene.zip");WorldPack.write(packed,world,index);
        try(java.util.zip.ZipFile zip=new java.util.zip.ZipFile(packed)){
            for(References.Item it:index.included)assertNotNull(zip.getEntry("frames/"+it.id()));
            assertNotNull(zip.getEntry("observations.jsonl"));
        }
        Log.i("RoadLensCheck","world camera pack: actual movie references="+index.included.size()+" GPS located="+index.located);
        Exporter none=new Exporter(ctx.getContentResolver(),(f,a,b)->{});
        none.prepare(road,false,false,true);
        for(Exporter.Item x:none.files)assertFalse(x.name.endsWith(".jpg")||x.name.endsWith(".mp4"));
        assertEquals(failed,report.broken);
        assertEquals(2,report.activeTakes);assertTrue(report.c.total>=4);
        assertEquals("no GNSS route injected",0,report.c.denominator());
        File out=Archive.dir(area,"export");Exporter e=new Exporter(ctx.getContentResolver(),(f,a,b)->{});
        e.prepare(road,true,true,true);
        String name=e.run(DocumentFile.fromFile(out));
        JSONObject manifest=Archive.obj(new File(new File(out,name),"export_manifest.json"));
        assertTrue(manifest.getBoolean("verifiedByReadback"));
        assertEquals(manifest.getJSONArray("files").length(),e.files.size());
        int mp4=0;
        for(int i=0;i<e.files.size();i++){
            JSONObject f=manifest.getJSONArray("files").getJSONObject(i);
            File exported=new File(new File(out,name),f.getString("path"));
            assertTrue("wrong exported path "+exported,exported.isFile());
            assertEquals(exported.getName(),f.getString("savedName"));
            assertEquals(exported.length(),f.getLong("bytes"));
            if(f.getString("path").endsWith(".mp4")&&f.optLong("bytes")>0)mp4++;
        }
        assertEquals(2,mp4);
        Log.i("RoadLensCheck","readback OK files="+e.files.size()+" bytes="+e.bytes);
        File demo=new File(ctx.getCacheDir(),"studio-fixture");
        if(demo.isDirectory())Archive.remove(demo);
        assertTrue(new File(out,name).renameTo(demo));
        Archive.remove(area);
    }
}
