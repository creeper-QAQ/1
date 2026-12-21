package cn.roadlens;

import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.YuvImage;
import android.media.Image;
import com.google.ar.core.CameraIntrinsics;
import org.json.*;
import java.io.*;
import java.util.concurrent.*;
import static java.lang.Math.*;

/** Matched photos for offline texture projection. Pose, image intrinsics, display-depth grid
 * and JPEG are captured together. Never try to infer pixel correspondence from an MP4 index. */
final class SpaceFrames {
    final ExecutorService encoder=Executors.newSingleThreadExecutor();
    Future<?> pending;
    long last;
    int saved;
    volatile String error="";
    float[] previous;
    static byte[] pack(Image src){
        int w=src.getWidth(),h=src.getHeight(),n=w*h;
        byte[] data=new byte[n*3/2];
        for(int i=0;i<3;i++){
            DepthSamples.Plane p=new DepthSamples.Plane(src,i);
            int cols=i==0?w:w/2,rows=i==0?h:h/2;
            for(int y=0;y<rows;y++){
                if(i==0&&p.step==1){p.bytes.position(p.origin+y*p.row);p.bytes.get(data,y*w,w);continue;}
                for(int x=0;x<cols;x++)data[i==0?y*w+x:n+y*w+2*x+2-i]=(byte)p.byteAt(x,y);
            }
        }
        return data;
    }
    void consider(Take a,RoomMesh.Scan scan,Image image,CameraIntrinsics in,float[] matrix,long now){
        if(saved>=48||now-last<800000000L||pending!=null&&!pending.isDone())return;
        float[] p=scan.pose;
        if(previous!=null&&RoomMesh.sq(p[12]-previous[12])+RoomMesh.sq(p[13]-previous[13])+RoomMesh.sq(p[14]-previous[14])<.0324
           &&p[8]*previous[8]+p[9]*previous[9]+p[10]*previous[10]>.9848)return;
        int w=image.getWidth(),h=image.getHeight();
        if((w&1)!=0||(h&1)!=0||w*h>3200000)return;
        long stamp=image.getTimestamp();byte[] data=pack(image);
        float[] clip=matrix.clone(),fl=in.getFocalLength(),cp=in.getPrincipalPoint();
        previous=p;last=now;saved++;
        pending=encoder.submit(()->{
            try{
                String id="depth_"+stamp;
                File target=new File(a.thumbs,id+".jpg");
                try(OutputStream out=new BufferedOutputStream(new FileOutputStream(target))){
                    if(!new YuvImage(data,ImageFormat.NV21,w,h,null).compressToJpeg(new Rect(0,0,w,h),94,out))
                        throw new IOException("相机图像编码失败");
                }
                JSONArray depth=new JSONArray();
                for(int k=0;k<scan.depth.length;k++)depth.put(scan.supported[k]?round(1000*scan.depth[k]):0);
                JSONObject meta=new JSONObject().put("frameNs",stamp).put("width",w).put("height",h)
                  .put("cameraToAnchor",new JSONArray(p)).put("anchorToClip",new JSONArray(clip))
                  .put("fx",fl[0]).put("fy",fl[1]).put("cx",cp[0]).put("cy",cp[1])
                  .put("cols",scan.w).put("rows",scan.h).put("depthMM",depth);
                Archive.write(new File(a.thumbs,id+".json"),meta.toString());
            }catch(Exception e){error=e.toString();}
        });
    }
    void finish(){
        encoder.shutdown();
        try{if(pending!=null)pending.get(4,TimeUnit.SECONDS);}catch(Exception e){error=e.toString();}
    }
}
