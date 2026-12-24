package cn.roadlens;

import android.content.*;
import android.graphics.*;
import android.media.MediaMetadataRetriever;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLSurface;
import android.opengl.EGLDisplay;
import android.opengl.EGLContext;
import android.os.SystemClock;
import android.util.Log;
import android.view.*;
import androidx.test.core.app.*;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.*;
import org.junit.runner.RunWith;
import org.json.*;
import java.io.*;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class SpaceFlowTest {
    final Context ctx=ApplicationProvider.getApplicationContext();
    static RoomMesh grid(){
        RoomMesh m=new RoomMesh();
        for(int frame=0;frame<3;frame++){
            float dx=.13f*frame;
            float[] p={1,0,0,0,0,1,0,0,0,0,1,0,dx,0,0,1};
            RoomMesh.Scan s=new RoomMesh.Scan(20,16,p,300*frame+1000);
            for(int i=0;i<320;i++)s.sample(i,2,((i%20-10)*.09f-dx)/2,(i/20-8)*.045f,0x55ddaa,true);
            m.apply(s,true);
        }
        return m;
    }
    @Test public void serviceInspectorIsReadOnlyAndRetryable()throws Exception{
        Intent i=new Intent(ctx,SpaceActivity.class).putExtra("inspectAR",true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try(ActivityScenario<SpaceActivity> sc=ActivityScenario.launch(i)){
            AtomicBoolean ready=new AtomicBoolean();
            for(int pass=0;pass<2;pass++){
                ready.set(false);
                for(int n=0;n<150&&!ready.get();n++){
                    sc.onActivity(a->ready.set(a.startup.done));
                    if(!ready.get())SystemClock.sleep(100);
                }
                assertTrue("availability check must terminate",ready.get());
                final boolean retry=pass==0;
                sc.onActivity(a->{
                    assertTrue(a.startup.inspect);assertFalse(a.startup.waiting);
                    assertNull(a.session);assertNull(a.telemetry);assertNull(a.road);assertNull(a.glView);
                    View root=a.getWindow().getDecorView();
                    assertNotNull(CameraFlowTest.find(root,"复制诊断信息"));
                    View button=CameraFlowTest.find(root,"重新检测");
                    assertNotNull(button);
                    assertTrue("SDK must declare its own runtime minimum",a.startup.minimumCode>0);
                    assertTrue(a.startup.report(a.startup.availability).contains(String.valueOf(a.startup.minimumCode)));
                    if("true".equals(androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("requireAr149"))){
                        assertEquals("SUPPORTED_INSTALLED",a.startup.availability);
                        assertTrue(a.startup.version,a.startup.version.startsWith("1.49."));
                    }
                    if(a.startup.availability.equals("SUPPORTED_INSTALLED")){
                        assertTrue(a.startup.installedCode>=a.startup.minimumCode);
                        assertNotNull(CameraFlowTest.find(root,"进入深度扫描"));
                    }
                    Log.i("RoadLensCheck","AR inspector (test emulator) "+a.startup.availability+" "+a.startup.codes()+" "+a.startup.headline.getText());
                    if(retry)assertTrue(button.performClick());
                });
            }
            if("true".equals(androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("requireAr149"))){
                SystemClock.sleep(550);
                Bitmap status=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();
                if(status!=null){
                    try(OutputStream output=new FileOutputStream(new File(ctx.getCacheDir(),"ar-check.png"))){
                        status.compress(Bitmap.CompressFormat.PNG,100,output);
                    }finally{status.recycle();}
                }
            }
        }
    }
    @Test public void openReviewAndMove()throws Exception{
        File file=File.createTempFile("geometry",".ply",ctx.getCacheDir());grid().save(file);
        Intent i=new Intent(ctx,SpaceReviewActivity.class).putExtra("file",file.getPath()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try(ActivityScenario<SpaceReviewActivity> sc=ActivityScenario.launch(i)){
            AtomicBoolean ready=new AtomicBoolean();
            for(int n=0;n<40&&!ready.get();n++){
                sc.onActivity(a->ready.set(a.screen.model!=null));
                SystemClock.sleep(120);
            }
            assertTrue(ready.get());
            sc.onActivity(a->{
                assertTrue(a.screen.model.n>0);assertTrue(CameraFlowTest.find(a.getWindow().getDecorView(),"第一人称").performClick());
                assertTrue(a.screen.first);a.screen.walk(1);
            });
            SystemClock.sleep(550);
            sc.onActivity(a->{a.screen.walk(0);assertTrue(a.screen.z<0);
                assertTrue(CameraFlowTest.find(a.getWindow().getDecorView(),"观察证据").performClick());assertTrue(a.screen.evidence);});
        }finally{file.delete();}
    }
    @Test public void freePageAndTwoWallControls()throws Exception{
        File project=Archive.create(Archive.dir(ctx.getFilesDir(),"projects"),"project","controls");
        File road=Archive.create(new File(project,"roads"),"road","capture");
        Archive.save(new File(road,"road.json"),Archive.road(road).put("free",true));
        try(ActivityScenario<MainActivity> sc=ActivityScenario.launch(MainActivity.class)){
            sc.onActivity(a->a.safe(()->{a.road=road;a.readRoad();a.roadPage();}));
            sc.onActivity(a->{assertTrue(a.free());assertNotNull(CameraFlowTest.find(a.getWindow().getDecorView(),"深度扫描"));});
            Archive.save(new File(road,"road.json"),Archive.road(road).put("free",false));
            String data="{\"type\":\"FeatureCollection\",\"features\":[{\"type\":\"Feature\",\"geometry\":{\"type\":\"LineString\",\"coordinates\":[[0,0],[0.0003,0]]}}]}";
            SurveyMap.install(road,new ByteArrayInputStream(data.getBytes("UTF-8")));
            sc.onActivity(a->a.safe(()->{a.readRoad();a.corridorPage();}));
            sc.onActivity(a->assertTrue(CameraFlowTest.find(a.getWindow().getDecorView(),"沿路径划墙并复评").performClick()));
            AtomicBoolean ready=new AtomicBoolean();
            for(int n=0;n<60&&!ready.get();n++){sc.onActivity(a->ready.set(!a.busy&&a.survey.corridor!=null));SystemClock.sleep(100);}
            assertTrue(ready.get());assertTrue(Archive.obj(new File(road,"virtual_walls.json")).getJSONArray("panels").length()>=2);
        }finally{Archive.remove(project);}
    }
    static RoomOverview sketch(){
        RoomMesh.Scan frame=new RoomMesh.Scan(32,56,new float[]{1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1},1000);
        for(int i=0;i<32*56;i++)frame.sample(i,2,(i%32+.5f)/16-1,(i/32+.5f)/28-1,0x6bcbae,false);
        RoomOverview sketch=new RoomOverview();
        sketch.update(frame,new RoomMesh().apply(frame,false),new float[]{1,0,0,0,0,1,0,0,0,0,-1,-1,0,0,-.1f,0},true);
        return sketch;
    }
    @Test public void overviewWithoutRawHasNoEvidenceButton()throws Exception{
        File dir=java.nio.file.Files.createTempDirectory(ctx.getCacheDir().toPath(),"estimate").toFile();
        File file=new File(dir,"overview.ply");RoomOverview sketch=sketch();sketch.save(file);
        Intent intent=new Intent(ctx,SpaceReviewActivity.class).putExtra("file",file.getPath()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try(ActivityScenario<SpaceReviewActivity> sc=ActivityScenario.launch(intent)){
            AtomicBoolean ready=new AtomicBoolean();
            for(int n=0;n<40&&!ready.get();n++){
                sc.onActivity(a->ready.set(a.screen.model!=null));SystemClock.sleep(100);
            }
            assertTrue(ready.get());
            sc.onActivity(a->{
                assertEquals(sketch.faces*3,a.screen.model.n);
                View root=a.getWindow().getDecorView();
                assertNull(CameraFlowTest.find(root,"观察证据"));
                assertNull(CameraFlowTest.find(root,"复核网格"));
                assertTrue(CameraFlowTest.find(root,"第一人称").performClick());
            });
        }finally{Archive.remove(dir);}
    }
    // Reuse the real encoded test movie, with test-only geometry, to exercise the
    // MP4 inspector, cumulative/independent review, and the actual export selection.
    private void checkDepthArchive(File movie)throws Exception{
        File project=Archive.create(Archive.dir(ctx.getCacheDir(),"depth-tests"),"project","test");
        try{
            File road=Archive.create(new File(project,"roads"),"road","test");
            Archive.save(new File(road,"road.json"),Archive.road(road).put("free",true));
            File sessions=Archive.dir(road,"sessions");
            RoomOverview sketch=sketch();
            for(int n=1;n<=4;n++){
                File take=Archive.dir(sessions,"t"+n);
                java.nio.file.Files.copy(movie.toPath(),new File(take,"video.mp4").toPath());
                Movie.inspect(take,"fixture");
                RoomMesh mesh=n<4?grid():new RoomMesh();
                if(n<4)mesh.save(new File(take,"room.ply"));
                if(n>1)sketch.save(new File(take,"overview.ply"));
                Archive.save(new File(take,"space.json"),new JSONObject()
                     .put("scanId",n<3?"a":"b"+n).put("faces",mesh.faces.size()).put("multiAngleVertices",mesh.varied)
                     .put("overviewFaces",n==1?0:sketch.faces).put("overviewVerified",false));
                JSONObject report=Archive.obj(SpaceReport.save(road));
                assertEquals(n,report.getInt("readable"));assertEquals(n,report.getInt("models"));
                JSONObject last=report.getJSONArray("takes").getJSONObject(n-1);
                if(n==2)assertEquals(0,last.getInt("newMulti"));else assertFalse(last.has("newMulti"));
                assertEquals(n==1?"":"t"+n,report.getString("lastOverview"));
                assertEquals(n==1?0:sketch.faces,report.getInt("lastOverviewFaces"));
                assertEquals("t"+Math.min(3,n),report.getString("lastModel"));
                if(n==4)assertTrue(last.getString("suggestion").contains("复核证据不足"));
            }
            for(int n=5;n<=6;n++){
                File take=Archive.dir(sessions,"t"+n);
                java.nio.file.Files.copy(movie.toPath(),new File(take,"video.mp4").toPath());
                Movie.inspect(take,"guide");
                Archive.save(new File(take,"space.json"),new JSONObject()
                    .put("scanId","guide").put("guideOnly",true).put("multiAngleVertices",n-5)
                    .put("guideObservations",6).put("newMarks",n==5?12:3).put("cumulativeMarks",n==5?12:15)
                    .put("lastVisibleGroups",n==5?1:0));
                JSONObject report=Archive.obj(SpaceReport.save(road));
                assertEquals(n,report.getInt("readable"));assertEquals(4,report.getInt("models"));
                JSONObject last=report.getJSONArray("takes").getJSONObject(n-1);
                assertTrue(last.getString("suggestion").contains(n==5?"成片橙色区域":"未发现成片"));
                if(n==6)assertEquals(1,last.getInt("newMulti"));
            }
            Exporter export=new Exporter(ctx.getContentResolver(),(a,b,c)->{});
            export.prepare(road,true,true,true);
            int videos=0,models=0,sketches=0;
            for(Exporter.Item item:export.files){
                if(item.name.endsWith("/room.ply"))models++;
                if(item.name.endsWith("/overview.ply"))sketches++;
                if(item.name.endsWith("/video.mp4"))videos++;
            }
            assertEquals(6,videos);assertEquals(3,models);assertEquals(3,sketches);
            Log.i("RoadLensCheck","space archive: 4 legacy + 2 guide-only clips, no added models, reshoot and export selection OK");
        }finally{Archive.remove(project);}
    }
    private static int pixel(int x,int y){
        java.nio.ByteBuffer b=java.nio.ByteBuffer.allocateDirect(4);
        android.opengl.GLES20.glReadPixels(x,y,1,1,0x1908,0x1401,b);
        return Color.rgb(b.get(0)&255,b.get(1)&255,b.get(2)&255);
    }
    private static void preparePlanes(SpaceGl shader){
        CameraPlanes planes=shader.planes;
        planes.init();planes.uv.put(new float[]{0,0,1,0,0,1,1,1});
        android.opengl.GLES20.glPixelStorei(0x0cf5,1);
        for(int k=0;k<3;k++){
            int width=k==0?8:4;java.nio.ByteBuffer p=java.nio.ByteBuffer.allocateDirect(width*width);
            while(p.hasRemaining())p.put((byte)new int[]{110,76,65}[k]);
            p.flip();planes.upload(k,width,width,p);
        }
        android.opengl.GLES20.glPixelStorei(0x0cf5,4);shader.cpu=true;
    }
    @Test public void externalTextureRecorderRoundtrip()throws Exception{
        // This tests the exact output shader / EGL recorder on a controlled SurfaceTexture.
        // It does not impersonate ARCore camera tracking, hardware depth or an actual room.
        File movie=File.createTempFile("surface",".mp4",ctx.getCacheDir());
        EGLDisplay d=EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] n=new int[2];assertTrue(EGL14.eglInitialize(d,n,0,n,1));
        EGLConfig[] config=new EGLConfig[1];
        int[] attrs={0x3024,8,0x3023,8,0x3022,8,0x3040,4,0x3033,5,0x3142,1,0x3038};
        assertTrue(EGL14.eglChooseConfig(d,attrs,0,config,0,1,n,0));assertTrue(n[0]>0);
        EGLContext context=EGL14.eglCreateContext(d,config[0],EGL14.EGL_NO_CONTEXT,new int[]{0x3098,2,0x3038},0);
        EGLSurface surface=EGL14.eglCreatePbufferSurface(d,config[0],new int[]{0x3057,1260,0x3056,2240,0x3038},0);
        assertTrue(EGL14.eglMakeCurrent(d,surface,surface,context));
        SpaceGl shader=new SpaceGl();shader.init();shader.uv.put(new float[]{0,0,1,0,0,1,1,1});
        SurfaceTexture texture=new SurfaceTexture(shader.texture);texture.setDefaultBufferSize(320,180);Surface producer=new Surface(texture);
        SpaceGl.Video video=new SpaceGl.Video();String failure;
        try{
            video.open(movie,true);
            for(int j=0;j<18;j++){
                Canvas c=producer.lockCanvas(null);
                c.drawColor(Color.rgb(12,160+j,24));producer.unlockCanvasAndPost(c);
                texture.updateTexImage();
                if(j==12)preparePlanes(shader);
                shader.present(video,1000000000L+j*50000000L,1260,2240);
                if(j==8||j==15){
                    int[] viewport=new int[4];
                    android.opengl.GLES20.glGetIntegerv(0x0BA2,viewport,0);
                    assertArrayEquals(new int[]{0,0,1260,2240},viewport);
                    for(int x:new int[]{24,630,1230})for(int y:new int[]{24,1120,2210}){
                        int col=pixel(x,y);
                        assertTrue("dark/missing preview "+x+","+y+" "+Integer.toHexString(col),Color.green(col)>95&&Color.red(col)<72);
                    }
                    float[] clip={1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1};
                    float[] vertices={.40f,.6f,0,.98f,.6f,0,.42f,.96f,0};
                    int[] ids={0,1,2};
                    GuidePainter guide=shader.guide;
                    int base=pixel(1008,1926);
                    guide.begin(1000);guide.add(vertices,ids,0,1);
                    guide.draw(clip,1260,2240,1000,false);
                    int faint=pixel(1030,1792);
                    assertTrue("first sample immediately outlines the surface",Color.red(faint)>Color.red(base)+12);
                    guide.begin(1100);guide.add(vertices,ids,0,0);
                    int edge=-1;
                    for(int tick:new int[]{0,35,110,215,250}){
                        shader.camera(1260,2240);guide.draw(clip,1260,2240,1100+tick,false);
                        assertEquals("no flashing fill",base,pixel(1008,1926));
                        int currentEdge=pixel(1030,1792);
                        if(edge!=-1)assertEquals("steady edge",edge,currentEdge);
                        edge=currentEdge;
                    }
                    assertTrue("visible white outline",Color.blue(edge)>75&&Color.red(edge)>Color.red(faint)+15);
                    shader.camera(1260,2240);guide.draw(clip,1260,2240,1600,false);
                    assertEquals("hide timed-out surface",base,pixel(1030,1792));
                    shader.camera(1260,2240);guide.draw(clip,1260,2240,1150,true);
                    assertEquals("white layer hidden in gap mode",base,pixel(1030,1792));
                    guide.begin(2000);guide.add(vertices,ids,0,2);
                    guide.draw(clip,1260,2240,2000,true);
                    assertTrue("amber region visible",Color.red(pixel(1008,1926))>Color.red(base)+32);
                    shader.camera(1260,2240);guide.draw(clip,1260,2240,2000,false);
                    assertEquals("no amber in normal view",base,pixel(1008,1926));
                    // A metric grid line crosses the interior at x=1008.
                    // Check both camera sources and keep the centre of a tile clear.
                    float[] uv=new float[6];
                    for(int k=0;k<3;k++){
                        uv[2*k]=(vertices[3*k]-.60f)*630/48;
                        uv[2*k+1]=.30f+(vertices[3*k+1]-.72f)*1120/48;
                    }
                    guide.begin(3000);guide.add(vertices,ids,0,4,uv,0);
                    shader.camera(1260,2240);guide.draw(clip,1260,2240,3000,false);
                    int line=pixel(1008,1926);
                    assertTrue("metric line",Color.red(line)>Color.red(base)+32);
                    shader.camera(1260,2240);guide.draw(clip,1260,2240,3075,false);
                    assertNotEquals("brief colour on the line",line,pixel(1008,1926));
                    assertEquals("no triangle fill",base,pixel(1022,1926));
                    shader.camera(1260,2240);guide.draw(clip,1260,2240,3080,true);
                    assertEquals(base,pixel(1008,1926));
                    shader.camera(1260,2240);guide.draw(clip,1260,2240,3090,false);
                    assertEquals("no pulse replay on return",line,pixel(1008,1926));
                    assertEquals(0,android.opengl.GLES20.glGetError());
                    Log.i("RoadLensCheck","metric grid, single edge pulse, clear interior, gap return OK, YUV="+shader.cpu);
                    Log.i("RoadLensCheck","immediate faint wire, stable edge x5, transparent center, stale expiry, gap toggle OK, YUV="+shader.cpu);
                    Log.i("RoadLensCheck","preview 1260x2240 + recorder 720x1280, 9 pixels and upper-right line OK, YUV="+shader.cpu);
                }
                SystemClock.sleep(48);
            }
        }finally{
            failure=video.close();producer.release();texture.release();
            EGL14.eglMakeCurrent(d,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_CONTEXT);
            EGL14.eglDestroySurface(d,surface);EGL14.eglDestroyContext(d,context);EGL14.eglTerminate(d);
        }
        assertEquals("",failure);assertTrue(movie.length()>0);
        MediaMetadataRetriever r=new MediaMetadataRetriever();
        try{
            r.setDataSource(movie.getPath());Bitmap b=r.getFrameAtTime(0);
            // Read the encoded frames that had bright overlays on the display.
            for(int frameIndex:new int[]{8,15}){
                Bitmap sample=r.getFrameAtIndex(frameIndex);
                assertNotNull(sample);
                int clean=sample.getPixel(576,179);
                assertTrue("no burned-in guide",Color.green(clean)>95&&Color.red(clean)<75);
                sample.recycle();
            }
            Log.i("RoadLensCheck","clean encoded preview under the guide, frames 8 and 15");
            assertNotNull(b);assertEquals(720,b.getWidth());assertEquals(1280,b.getHeight());
            int color=b.getPixel(360,640);assertTrue(Color.green(color)>100&&Color.red(color)<65);
            Log.i("RoadLensCheck","test-only OES fixture -> AVC decoded "+b.getWidth()+"x"+b.getHeight()+" bytes="+movie.length());
            b.recycle();
            checkDepthArchive(movie);
        }finally{r.release();movie.delete();}
    }
}
