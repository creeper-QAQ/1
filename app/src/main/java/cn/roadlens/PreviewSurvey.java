package cn.roadlens;

import android.graphics.*;
import java.io.File;
import android.util.*;
import android.hardware.camera2.*;
import android.view.*;
import androidx.camera.view.PreviewView;
import org.opencv.android.OpenCVLoader;
import java.util.concurrent.*;
import static java.lang.Math.*;

/** Preview and movie have different crops. Work in displayed preview pixels, never burn the HUD into the original. */
final class PreviewSurvey {
    final SurfaceOverlay overlay;
    final PreviewView view;
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    volatile boolean busy,disabled;
    SceneTracker tracker;
    final Revisit history=new Revisit();
    boolean loadedHistory,historyDisabled;
    int mode;
    File road;
    Take previous;
    long sampled,lastStamp;
    volatile float focal;
    volatile Rect crop;
    PreviewSurvey(PreviewView preview,SurfaceOverlay hud){view=preview;overlay=hud;}
    void close(){worker.execute(()->{if(tracker!=null)tracker.reset();});worker.shutdown();}
    void camera(TotalCaptureResult r){
        Float f=r.get(CaptureResult.LENS_FOCAL_LENGTH);if(f!=null)focal=f;
        crop=r.get(CaptureResult.SCALER_CROP_REGION);
    }
    double estimate(CameraCharacteristics cc,int w,int h,int rotation){
        SizeF size=cc.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
        Integer angle=cc.get(CameraCharacteristics.SENSOR_ORIENTATION);
        Rect sensor=cc.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE),box=crop;
        if(focal<=0||size==null||angle==null||size.getWidth()<=0||size.getHeight()<=0)return 0;
        double x=size.getWidth(),y=size.getHeight();
        if(sensor!=null&&box!=null&&box.width()>0&&box.height()>0){x*=box.width()/(double)sensor.width();y*=box.height()/(double)sensor.height();}
        if((angle/90+rotation)%2!=0){double t=x;x=y;y=t;}
        return max(w/x,h/y)*focal;
    }
    void poll(long now,int temp,Telemetry tel,CameraCharacteristics cc,Take take,int rotation){
        if(disabled||busy||mode==2||cc==null||view.getWidth()<10||now-sampled<(mode==1?420:temp>=2?340:170)*1000000L)return;
        if(temp>=3){overlay.offline("高温 · 暂停实景分析");return;}
        if(view.getPreviewStreamState().getValue()!=PreviewView.StreamState.STREAMING)return;
        sampled=now;
        try{
            long stamp=0;
            for(int i=0;i<view.getChildCount();i++)if(view.getChildAt(i) instanceof TextureView){
                SurfaceTexture texture=((TextureView)view.getChildAt(i)).getSurfaceTexture();
                if(texture!=null)stamp=texture.getTimestamp();
            }
            if(stamp!=0&&stamp==lastStamp)return;
            lastStamp=stamp;
            Sample s=tel.sample(now);
            boolean stale=stamp>0&&min(abs(stamp-now),abs(stamp-System.nanoTime()))>190000000L;
            double[] rot=stale||abs(tel.rotationNs-now)>130000000L||s.turn>19?null:Parallax.basis(tel.rotation,rotation);
            Bitmap b=view.getBitmap();if(b==null)return;
            int pin=overlay.pin;overlay.pin=-1;
            float ratio=min(1f,512f/max(b.getWidth(),b.getHeight()));
            int w=max(1,round(b.getWidth()*ratio)),h=max(1,round(b.getHeight()*ratio));
            double f=estimate(cc,w,h,rotation);
            busy=true;
            worker.execute(()->{
                try{
                    if(tracker==null){
                        if(!OpenCVLoader.initLocal())throw new IllegalStateException("OpenCV");
                        tracker=new SceneTracker();
                    }
                    if(previous!=take){tracker.reset();previous=take;}
                    Bitmap small=Bitmap.createScaledBitmap(b,w,h,true);int[] rgb=new int[w*h];
                    small.getPixels(rgb,0,w,0,0,w,h);if(small!=b)small.recycle();
                    byte[] gray=new byte[w*h];
                    for(int i=0;i<gray.length;i++){
                        int v=rgb[i];gray[i]=(byte)((77*(v>>16&255)+150*(v>>8&255)+29*(v&255))>>8);
                    }
                    int[] y=new int[Vision.W*Vision.H];
                    for(int i=0;i<y.length;i++)y[i]=gray[(i/Vision.W*h/Vision.H)*w+i%Vision.W*w/Vision.W]&255;
                    boolean good=new Vision().measure(y,0,s.turn,s.located()?s.fix.speed:Double.NaN).issue.isEmpty();
                    SceneTracker.Frame frame=tracker.update(gray,w,h,now/1000000,f,rot,good,take!=null,pin);
                    if(!historyDisabled&&temp<2&&road!=null){
                        try{
                            if(!loadedHistory){history.load(road);loadedHistory=true;}
                            history.update(tracker,frame,s,take);
                        }catch(Exception|LinkageError err){Log.w("Surfaces","history",err);historyDisabled=true;}
                    }
                    if(take!=null&&!take.closed)take.line("surface",frame.row(now,take.started,f));
                    view.post(()->{if(mode!=2&&(take==null||!take.closed))overlay.accept(frame,now);});
                }catch(RuntimeException|LinkageError|OutOfMemoryError e){failed(e);}
                finally{b.recycle();busy=false;}
            });
        }catch(RuntimeException|OutOfMemoryError ex){failed(ex);}
    }
    void failed(Throwable e){
        disabled=true;Log.e("Surfaces","unavailable",e);
        overlay.post(()->overlay.offline("实景跟踪不可用 · 仍可录像"));
    }
}
