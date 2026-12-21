package cn.roadlens;

import android.media.*;
import java.io.*;
import org.json.*;
import java.nio.file.Files;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Inspect the actual MP4 after Finalize. CaptureResult timestamps are a separate table. */
final class Movie {
    static final Set<String> active=ConcurrentHashMap.newKeySet();
    static void inspect(File dir,String reason)throws Exception{
        File meta=new File(dir,"session.json"),video=new File(dir,"video.mp4");
        JSONObject j=meta.exists()?Archive.obj(meta):new JSONObject().put("id",dir.getName()).put("name","中断的采集");
        MediaExtractor ex=new MediaExtractor();
        long n=0,start=-1,end=-1;
        boolean readable=false;
        try {
            ex.setDataSource(video.getAbsolutePath());
            int videoIndex=-1;
            for(int i=0;i<ex.getTrackCount();i++){
                MediaFormat f=ex.getTrackFormat(i);String mime=f.getString(MediaFormat.KEY_MIME);
                if(mime==null||!mime.startsWith("video/"))continue;
                videoIndex=i;
                j.put("codec",mime).put("width",f.getInteger(MediaFormat.KEY_WIDTH)).put("height",f.getInteger(MediaFormat.KEY_HEIGHT));
                if(f.containsKey(MediaFormat.KEY_ROTATION))j.put("rotationDeg",f.getInteger(MediaFormat.KEY_ROTATION));
                break;
            }
            if(videoIndex<0)throw new IOException("无视频轨");
            ex.selectTrack(videoIndex);
            try(BufferedWriter out=Files.newBufferedWriter(new File(dir,"video_frames.csv").toPath())){
                out.write("sample_index,pts_us,sync_sample\n");
                while(ex.getSampleTime()>=0){
                    long pts=ex.getSampleTime();if(n==0)start=pts;end=Math.max(end,pts);
                    out.write(n+","+pts+","+((ex.getSampleFlags()&MediaExtractor.SAMPLE_FLAG_SYNC)!=0?1:0)+"\n");
                    n++;if(!ex.advance())break;
                }
            }
            readable=n>=2 && end>start;
            if(readable)j.put("firstPtsUs",start).put("lastPtsUs",end).put("avgFps",(n-1)*1e6/(end-start));
        }catch(Exception e){j.put("inspectError",e.toString());}
        finally{ex.release();}
        if(readable&&j.optDouble("avgFps")<15)reason+=" · 实际帧率偏低，请回放检查或降低画质";
        j.put("frames",n).put("bytes",video.length()).put("readable",readable).put("finalized",true)
          .put("status",readable?reason:"封装或读取异常，保留原文件 · "+reason);
        Archive.save(meta,j);
    }
    static void recover(File road)throws Exception{
        for(File dir:Archive.takes(road)){
            if(active.contains(dir.getName()))continue;
            File meta=new File(dir,"session.json");
            if(!meta.exists()||!Archive.obj(meta).optBoolean("finalized")){
                inspect(dir,"曾中断，已尝试读取，请回放核查");
            }
        }
    }
}
