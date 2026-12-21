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
    @Test public void launchAndShowProjectHome(){
        try(ActivityScenario<MainActivity> sc=ActivityScenario.launch(MainActivity.class)){
            sc.onActivity(a->assertNotNull(find(a.getWindow().getDecorView(),"道路项目")));
        }
    }
    @Test public void actualCameraApiPauseResumeInspectExport()throws Exception{
        File area=Archive.dir(ctx.getCacheDir(),"androidTest-"+Archive.id());
        File project=Archive.create(area,"project","Device test");
        File road=Archive.create(new File(project,"roads"),"road","Camera");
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
        int successful=0,failed=0;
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
        Archive.Review report=Archive.review(road,true);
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
        Archive.remove(area);
    }
}
