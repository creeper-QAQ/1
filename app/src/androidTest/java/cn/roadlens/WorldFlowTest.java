package cn.roadlens;

import android.content.*;
import android.graphics.*;
import android.os.SystemClock;
import android.util.Log;
import androidx.test.core.app.*;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class WorldFlowTest {
    final Context ctx=ApplicationProvider.getApplicationContext();
    static GeoSheet.Shape shape(String kind,int... points){
        GeoSheet.Shape s=new GeoSheet.Shape(kind);
        for(int i=0;i<points.length;i+=2)s.points.add(new double[]{points[i],points[i+1]});
        return s;
    }
    static String read(ZipFile z,String name)throws Exception{
        try(BufferedReader reader=new BufferedReader(new InputStreamReader(z.getInputStream(z.getEntry(name)),"UTF-8"))){
            StringBuilder s=new StringBuilder();String row;while((row=reader.readLine())!=null)s.append(row).append('\n');return s.toString();
        }
    }
    @Test public void rasterDraftAndReview()throws Exception{
        File root=Archive.dir(ctx.getCacheDir(),"atlas-"+Archive.id()),project=Archive.create(root,"project","CI");
        File rd=Archive.create(new File(project,"roads"),"road","registration");
        try{
            Bitmap fixture=Bitmap.createBitmap(640,480,Bitmap.Config.ARGB_8888);
            Canvas canvas=new Canvas(fixture);canvas.drawColor(Color.DKGRAY);Paint p=new Paint();p.setColor(Color.WHITE);
            canvas.drawRect(60,40,230,135,p);canvas.drawRect(320,125,490,240,p);
            java.util.List<GeoSheet.Shape> hints=RoofFinder.find(fixture);
            assertEquals(2,hints.size());
            try(FileOutputStream out=new FileOutputStream(new File(project,"satellite.png"))){fixture.compress(Bitmap.CompressFormat.PNG,100,out);}
            fixture.recycle();
            Intent i=new Intent(ctx,AtlasActivity.class).putExtra("road",rd.getAbsolutePath()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try(ActivityScenario<AtlasActivity> sc=ActivityScenario.launch(i)){
                AtomicBoolean ready=new AtomicBoolean();
                for(int j=0;j<80&&!ready.get();j++){
                    SystemClock.sleep(100);sc.onActivity(a->ready.set(a.bitmap!=null&&!a.busy));
                }
                assertTrue(ready.get());
                sc.onActivity(a->{
                    a.first=new double[]{0,0,0,0};a.second=new double[]{600,0,120/Route.M,0};
                    a.tap(120,100);a.tap(350,170);assertEquals(2,a.saved.size());
                    a.current=new GeoSheet.Shape("road");a.tap(45,285);a.tap(300,285);a.tap(560,285);a.complete();assertEquals(3,a.saved.size());
                });
                assertEquals(3,Archive.obj(new File(project,"drawing.json")).getJSONArray("saved").length());
            }
            Log.i("RoadLensCheck","world synthetic raster: 2 accepted roofs + traced road persisted");
        }finally{Archive.remove(root);}
    }
    @Test public void calibratedWorldToOfflineZip()throws Exception{
        File root=Archive.dir(ctx.getCacheDir(),"world-"+Archive.id()),project=Archive.create(root,"project","world");
        File rd=Archive.create(new File(project,"roads"),"road","街区测试 · 合成底图");
        Archive.save(new File(rd,"road.json"),Archive.road(rd).put("world",true));
        try{
            GeoSheet g=new GeoSheet(0,0,0,0,100,0,100/Route.M,0);
            Archive.save(SurveyMap.base(rd),g.build(Arrays.asList(
                shape("building",-9,-12,1,-12,1,-24,-9,-24),
                shape("roof",2,-12,12,-12,12,-22,2,-22),
                shape("area",-7,-2,7,-2,7,-8,-7,-8),
                shape("road",-14,0,0,0,14,0),
                shape("lamp",0,-1)),3));
            SurveyMap.correct(rd,"B1",12.5);
            SurveyMap survey=SurveyMap.open(rd,Archive.review(rd,true).c);
            assertTrue(survey.map.walls.get(0).edited);assertEquals(12.5,survey.map.walls.get(2).height,.001);
            survey.fill=true;survey.target="B1/F1";survey.compute();assertEquals(1,survey.plan.goals);survey.save();
            // Isolated format fixture. The camera integration test separately exercises actual MP4 decoding.
            File t=Archive.dir(new File(rd,"sessions"),"fixture");
            Archive.save(new File(t,"session.json"),new JSONObject().put("readable",true).put("frames",1));
            Archive.write(new File(t,"video.mp4"),"test metadata only");
            Archive.write(new File(t,"gps.csv"),"header\n1000000,0,0,0,2,1,gps\n2000000,0,0,0,50,1,gps\n");
            File photos=Archive.dir(t,"references");
            Bitmap image=Bitmap.createBitmap(400,300,Bitmap.Config.ARGB_8888);
            Canvas facade=new Canvas(image);facade.drawColor(0xffd0a987);
            Paint window=new Paint();window.setColor(0xff335269);
            for(int r=0;r<3;r++)for(int c=0;c<3;c++)facade.drawRect(76+98*c,61+68*r,126+98*c,103+68*r,window);
            window.setColor(0xffb33c25);facade.drawRect(48,42,84,78,window);
            try(FileOutputStream out=new FileOutputStream(new File(photos,"ref_0.jpg"))){image.compress(Bitmap.CompressFormat.JPEG,92,out);}
            image.recycle();
            JSONObject j=new JSONObject().put("width",400).put("height",300).put("file","ref_0.jpg")
                .put("cameraToENU",new JSONArray(new double[]{1,0,0,0,0,1,0,-1,0})).put("focalPxEstimate",310)
                .put("lat",0).put("lon",0).put("accuracy",3).put("headingError",4).put("state","confirmed").put("face","B1/F1");
            Archive.save(References.index(t),new JSONObject().put("frames",new JSONArray().put(j)));
            References.Item source=References.list(rd).get(0);
            try{FacadePhoto.validate(new JSONArray(new double[]{0,0,0,1,1,1,1,0}));fail("reversed");}catch(IOException expected){}
            FacadePhoto.apply(source,new JSONArray(new double[]{.08,.1,.88,.16,.9,.84,.12,.9}));
            WorldIndex idx=new WorldIndex(survey.map,References.list(rd));
            assertEquals(1,idx.confirmed);assertTrue(idx.waiting>=1);assertEquals(1,idx.projected);
            File out=new File(root,"world.zip");WorldPack.write(out,survey,idx);
            try(ZipFile z=new ZipFile(out)){
                assertTrue(read(z,"scene.obj").contains("o roof_2"));assertEquals(2,read(z,"trajectory.csv").split("\n").length);
                JSONObject obs=new JSONObject(read(z,"observations.jsonl").trim());
                assertEquals(63,obs.getJSONObject("projection").getInt("rayCount"));assertNotNull(z.getEntry(obs.getString("path")));
                assertTrue(read(z,"scene.obj").contains("usemtl photo_1"));
                assertTrue(read(z,"scene.mtl").contains("map_Kd textures/wall_1.jpg"));
                try(InputStream in=z.getInputStream(z.getEntry("textures/wall_1.jpg"))){
                    Bitmap restored=BitmapFactory.decodeStream(in);assertNotNull(restored);assertEquals(1536,restored.getHeight());assertEquals(1229,restored.getWidth());
                    int pixel=restored.getPixel(121,180);
                    assertTrue("outside top left",Color.red(pixel)>Color.green(pixel)+50);restored.recycle();
                }
                assertNull(z.getEntry("satellite.png"));assertNull(z.getEntry("video.mp4"));
                assertEquals("confirmed",new JSONObject(read(z,"targets.json")).getJSONArray("targets").getJSONObject(0).getString("state"));
            }
            java.nio.file.Files.copy(out.toPath(),new File(ctx.getCacheDir(),"world-fixture.zip").toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            try(ActivityScenario<MainActivity> sc=ActivityScenario.launch(MainActivity.class)){
                sc.onActivity(a->{
                    FacadeGuide aim=new FacadeGuide(a);aim.layout(0,0,800,600);
                    Sample sample=new Sample();sample.ns=200;sample.fix=new Route.Fix(200,0,0,2,0);
                    sample.az=sample.pitch=0;sample.headingError=3;sample.device=new float[]{1,0,0,0,0,-1,0,1,0};
                    aim.update(survey,sample,0,500);assertTrue(aim.show);
                    sample.headingError=30;aim.update(survey,sample,0,500);assertFalse(aim.show);
                    a.road=rd;a.survey=survey;a.world=idx;a.refs=idx.included;
                    try{a.settings=Archive.road(rd);a.review=Archive.review(rd,false);}catch(Exception ex){throw new RuntimeException(ex);}
                    a.roadPage();assertNotNull(CameraFlowTest.find(a.getWindow().getDecorView(),"导出 AI 包"));
                });
                SystemClock.sleep(650);
                Bitmap snap=InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();
                if(snap!=null)try(FileOutputStream o=new FileOutputStream(new File(ctx.getCacheDir(),"world-check.png"))){snap.compress(Bitmap.CompressFormat.PNG,100,o);snap.recycle();}
            }
            References.tag(idx.included.get(0),"confirmed","facade","B2/F1","facade");
            assertFalse(References.list(rd).get(0).data.has("wallQuadUV"));
            References.tag(idx.included.get(0),"rejected","facade","","");
            assertEquals(0,new WorldIndex(survey.map,References.list(rd)).included.size());
            Log.i("RoadLensCheck","world synthetic fixture: height, targeted path, camera rays, rectified JPG + MTL + OBJ, ZIP links and rejection OK");
        }finally{Archive.remove(root);}
    }
}
