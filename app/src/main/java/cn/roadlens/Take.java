package cn.roadlens;

import android.graphics.Bitmap;
import android.hardware.camera2.*;
import android.os.*;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import org.json.*;

/** Separate camera, sensor and decoded-video clocks, with a wall-time anchor for each take. */
final class Take {
    final File dir,video,thumbs;
    final JSONObject meta;
    final Vision vision=new Vision();
    final HashMap<String,BufferedWriter> logs=new HashMap<>();
    volatile long started, cameraCount, count, latencyMax, lastThumb=-5000;
    volatile String failure="";
    volatile boolean closed;
    volatile int marks;
    boolean realtime;
    boolean fallback;
    int rotation;
    static long now(){return SystemClock.elapsedRealtimeNanos();}
    static String value(Object o){return o==null?"":o.toString().replace(',',' ');}
    Take(File road,String target,String mode,int rate,CameraCharacteristics cc,String cameraId,boolean fallback)throws Exception{
        dir=Archive.dir(new File(road,"sessions"),Archive.id());Movie.active.add(dir.getName());
        this.fallback=fallback;
        try{
            video=new File(dir,"video.mp4");thumbs=Archive.dir(dir,"keyframes");
            long time=System.currentTimeMillis();
            meta=new JSONObject().put("id",dir.getName()).put("roadId",road.getName())
                .put("created",time).put("name","采集 "+Archive.date(time)).put("target",target)
                .put("status","录制未封装").put("finalized",false).put("readable",false);
            Archive.save(new File(dir,"session.json"),meta);
            Integer ts=cc.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE);
            realtime=ts!=null && ts==CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME;
            JSONObject cam=new JSONObject().put("cameraId",cameraId).put("lens","back")
                .put("model",Build.MODEL).put("sdk",Build.VERSION.SDK_INT)
                .put("requestedQuality",mode).put("requestedFps",rate)
                .put("timestampSource",realtime?"REALTIME":"UNKNOWN").put("verifiedPtsOffsetUs",JSONObject.NULL)
                .put("analysis",fallback?"PreviewView bitmap, approximate time":"ImageAnalysis Y crop 320x180")
                .put("rotation",cc.get(CameraCharacteristics.SENSOR_ORIENTATION))
                .put("sensorMm",value(cc.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)))
                .put("activeArray",value(cc.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)))
                .put("hardwareLevel",cc.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL));
            float[] fl=cc.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
            if(fl!=null)cam.put("availableFocalMm",new JSONArray(fl));
            float[] intr=cc.get(CameraCharacteristics.LENS_INTRINSIC_CALIBRATION);
            if(intr!=null)cam.put("factoryIntrinsic_uncorrected",new JSONArray(intr));
            Archive.save(new File(dir,"camera.json"),cam);
            log("quality_samples",Sample.HEADER);
            log("optics",WorldLens.HEADER);
            log("surface",SceneTracker.HEADER);
            log("revisit","elapsed_ns,source_anchor,matched_orb_points");
            log("gps","elapsed_ns,utc_ms,lat_deg,lon_deg,accuracy_m,speed_mps,provider,altitude_m,bearing_deg");
            log("imu","elapsed_ns,type,x,y,z,accuracy");
            log("orientation","elapsed_ns,type,qx,qy,qz,qw,accuracy,heading_error_deg,back_az_deg,pitch_deg,reference");
            log("camera_frames","callback_ns,frame_no,camera_ns,exposure_ns,iso,focal_mm,focus_diopters,crop,video_stab,optical_stab,physical_camera_id");
            log("marks","elapsed_ns,take_ms,mark");
            if(FenceFile.path(road).isFile()){
                Archive.write(new File(dir,"fence_at_capture.geojson"),Archive.read(FenceFile.path(road)));
                log("fence_samples","elapsed_ns,fix_ns,signed_distance_m,reading,stable,event");
            }
        }catch(Exception e){close();Movie.active.remove(dir.getName());throw e;}
    }
    void spaceLogs()throws IOException{
        log("poses","frame_ns,elapsed_ns,take_ms,tx,ty,tz,qx,qy,qz,qw,fx,fy,cx,cy,image_w,image_h");
        log("depth","elapsed_ns,take_ms,valid_samples,supported_samples,varied_visible,framed_visible,pending_visible,pending_groups,guide_eligible,raw_eligible");
    }
    private void log(String key,String header)throws IOException{
        BufferedWriter w=Files.newBufferedWriter(new File(dir,key+".csv").toPath());logs.put(key,w);w.write(header+"\n");w.flush();
    }
    void begin()throws Exception {
        started=now();
        meta.put("startElapsedNs",started).put("startWallUtcMs",System.currentTimeMillis());
        Archive.save(new File(dir,"session.json"),meta);
    }
    synchronized void line(String name,String s){
        if(closed||started==0)return;
        try{logs.get(name).write(s+"\n");}catch(Exception e){failure=e.toString();}
    }
    synchronized void flush(){
        if(closed)return;
        for(BufferedWriter w:logs.values())try{w.flush();}catch(IOException e){failure=e.toString();}
    }
    synchronized void close(){
        if(closed)return;
        closed=true;
        for(BufferedWriter w:logs.values())try{w.close();}catch(IOException e){failure=e.toString();}
    }
    void camera(TotalCaptureResult result){
        long ts=now();
        if(started==0||closed)return;
        String physical=Build.VERSION.SDK_INT>=29?value(result.get(CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID)):"";
        line("camera_frames",ts+","+result.getFrameNumber()+","+value(result.get(CaptureResult.SENSOR_TIMESTAMP))+","+
             value(result.get(CaptureResult.SENSOR_EXPOSURE_TIME))+","+value(result.get(CaptureResult.SENSOR_SENSITIVITY))+","+
             value(result.get(CaptureResult.LENS_FOCAL_LENGTH))+","+value(result.get(CaptureResult.LENS_FOCUS_DISTANCE))+","+
             value(result.get(CaptureResult.SCALER_CROP_REGION))+","+value(result.get(CaptureResult.CONTROL_VIDEO_STABILIZATION_MODE))+","+
             value(result.get(CaptureResult.LENS_OPTICAL_STABILIZATION_MODE))+","+physical);
        cameraCount++;
    }
    void mark(){long t=now();line("marks",t+","+(t-started)/1000000+","+(++marks));lastThumb=-5000;}
    void thumb(int[] y,Sample a,int degrees){
        if(a.ms-lastThumb<2400)return;
        if(!a.issue.isEmpty() && lastThumb>=0 && a.ms-lastThumb<6000)return;
        Bitmap original=null,rotated=null;
        try{
            int[] pixels=new int[y.length];
            for(int i=0;i<y.length;i++)pixels[i]=0xff000000|(y[i]*0x010101);
            original=Bitmap.createBitmap(pixels,Vision.W,Vision.H,Bitmap.Config.ARGB_8888);
            android.graphics.Matrix m=new android.graphics.Matrix();m.postRotate(degrees);
            rotated=Bitmap.createBitmap(original,0,0,Vision.W,Vision.H,m,true);
            String file=a.ms+".jpg";
            try(FileOutputStream out=new FileOutputStream(new File(thumbs,file))){
                if(rotated.compress(Bitmap.CompressFormat.JPEG,79,out)){a.thumb=file;lastThumb=a.ms;}
            }
        }catch(Exception e){failure="缩略图写入异常 "+e;}
        finally{if(rotated!=null&&rotated!=original)rotated.recycle();if(original!=null)original.recycle();}
    }
    void finish(String reason,String detail,boolean buildReference,int step)throws Exception{
        close();
        try{
            JSONObject diagnostic=new JSONObject().put("samples",count).put("cameraResults",cameraCount)
              .put("maxAnalysisMs",latencyMax).put("events",detail).put("writeError",failure)
              .put("endElapsedNs",now()).put("verifiedSync",false);
            Archive.save(new File(dir,"diagnostics.json"),diagnostic);
            Movie.inspect(dir,reason+(failure.isEmpty()?"":" · 数据写入异常"));
            File road=dir.getParentFile().getParentFile();
            if(buildReference&&Archive.route(road)==null&&Archive.usable(dir,Archive.obj(new File(dir,"session.json"))))
                Archive.lock(road,dir,step);
        }finally{Movie.active.remove(dir.getName());}
    }
}
