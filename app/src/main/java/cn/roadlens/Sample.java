package cn.roadlens;

import java.util.Locale;
import org.json.*;

/** Time in a take is measured from the Start callback. It is not a decoder PTS. */
final class Sample {
    static final String HEADER="elapsed_ns,take_ms,fix_ns,lat_deg,lon_deg,accuracy_m,speed_mps,azimuth_true_deg,pitch_deg,heading_error_deg,turn_dps,mean_y,dark,light,contrast,lap_rms,adaptive_min,patches,inliers,zones,flow_px,delta_y,repeat,linked,issue,hash64,thumbnail,source,image_ns,relative_deg,latency_ms";
    long ns,ms,hash,frameNs,attitudeNs;
    float[] device;float declination;
    String session="",thumb="",issue="",source="";
    Route.Fix fix;
    double az=Double.NaN, pitch=Double.NaN, headingError=Double.NaN, turn=Double.NaN, relative=Double.NaN;
    boolean repeat,linked;
    double motion=Double.NaN;
    String csv(Vision.Result r,long latency){
        return ns+","+ms+","+(fix==null?",,,,":fix.ns+","+fix.lat+","+fix.lon+","+fix.accuracy+","+fix.speed)+","+
                az+","+pitch+","+headingError+","+turn+","+r.mean+","+r.dark+","+r.light+","+r.contrast+","+
                r.edge+","+r.edgeThreshold+","+r.candidates+","+r.inliers+","+r.zones+","+r.motion+","+r.diff+","+
                (repeat?1:0)+","+(linked?1:0)+","+issue+","+hash+","+thumb+","+source+","+frameNs+","+relative+","+latency;
    }
    static Sample parse(String session,String row){
        String[] f=row.split(",",-1); if(f.length!=31)throw new IllegalArgumentException("损坏的采样行");
        Sample s=new Sample();s.session=session;s.ns=Long.parseLong(f[0]);s.ms=Long.parseLong(f[1]);
        if(!f[2].isEmpty())s.fix=new Route.Fix(Long.parseLong(f[2]),d(f,3),d(f,4),d(f,5),d(f,6));
        s.az=d(f,7);s.pitch=d(f,8);s.headingError=d(f,9);s.turn=d(f,10);
        s.motion=d(f,20);s.repeat=f[22].equals("1");s.linked=f[23].equals("1");s.issue=f[24];
        s.hash=Long.parseLong(f[25]);s.thumb=f[26];s.source=f[27];s.frameNs=Long.parseLong(f[28]);s.relative=d(f,29);
        return s;
    }
    static double d(String[] f,int i){return Double.parseDouble(f[i]);}
    String time(){return String.format(Locale.ROOT,"%02d:%02d",ms/60000,ms/1000%60);}
    boolean located(){return fix!=null&&fix.fresh(ns);}
    boolean headed(){return Double.isFinite(az)&&Math.abs(pitch)<62&&headingError>=0&&headingError<=Route.MAX_HEADING_ERROR;}
    JSONObject ref()throws JSONException {
        return new JSONObject().put("session",session).put("take_ms",ms).put("elapsed_ns",ns)
          .put("image_ns",frameNs).put("thumbnail",thumb).put("source",source);
    }
}
