package cn.roadlens;

import java.io.*;
import java.nio.file.Files;
import java.util.*;
import org.json.*;
import static java.lang.Math.*;

/** Approximate optical geometry in east, north, up metres. Every match is a hypothesis. */
final class WorldLens {
    static final double EYE=1.55;
    static final int NX=9,NY=7;
    static final String HEADER="elapsed_ns,attitude_ns,fx_over_width,fy_over_height,r00,r01,r02,r10,r11,r12,r20,r21,r22";
    static double[] basis(float[] matrix,int rotation,double declination){
        double[] r=Parallax.basis(matrix,rotation);
        if(r==null)return null;
        double s=sin(toRadians(declination)),c=cos(toRadians(declination));
        for(int i=0;i<3;i++){
            double e=r[i],n=r[i+3];r[i]=e*c+n*s;r[i+3]=n*c-e*s;
        }
        return r;
    }
    static String row(Sample s,int rotation,double fx,double fy){
        double[] r=basis(s.device,rotation,s.declination);
        if(r==null||s.attitudeNs<=0)return null;
        StringBuilder txt=new StringBuilder().append(s.ns).append(',').append(s.attitudeNs)
            .append(',').append(fx).append(',').append(fy);
        for(double a:r)txt.append(',').append(a);
        return txt.toString();
    }
    static Map<Long,String[]> load(File t)throws IOException{
        Map<Long,String[]> rows=new HashMap<>();File f=new File(t,"optics.csv");
        if(f.isFile())try(BufferedReader in=Files.newBufferedReader(f.toPath())){
            in.readLine();String line;
            while((line=in.readLine())!=null){
                String[] a=line.split(",",-1);
                if(a.length==13)try{rows.put(Long.parseLong(a[0]),a);}catch(NumberFormatException ignored){}
            }
        }
        return rows;
    }
    static void attach(JSONObject j,Sample s,String[] row)throws Exception{
        j.put("fixValid",s.located()).put("headingValid",s.headed()).put("linked",s.linked).put("repeat",s.repeat);
        if(s.fix!=null)j.put("fixNs",s.fix.ns);
        if(Double.isFinite(s.turn))j.put("turnDps",s.turn);
        if(Double.isFinite(s.az))j.put("az",s.az);
        if(Double.isFinite(s.pitch))j.put("pitch",s.pitch);
        if(Double.isFinite(s.headingError))j.put("headingError",s.headingError);
        if(!s.located()||row==null)return;
        try{
            long t=Long.parseLong(row[1]);double fx=Double.parseDouble(row[2]),fy=Double.parseDouble(row[3]);
            if(abs(s.ns-t)>450000000L)return;
            double[] r=new double[9];
            for(int i=0;i<9;i++){r[i]=Double.parseDouble(row[4+i]);if(!Double.isFinite(r[i]))return;}
            j.put("cameraToENU",new JSONArray(r)).put("attitudeNs",t);
            if(fx>.15&&fy>.15&&fx<50&&fy<50){
                // Estimation was made for a 16:9 crop. Keep the major axis and
                // account for a different decoded aspect ratio without guessing roll.
                double w=j.optInt("width"),h=j.optInt("height");
                if(w>0&&h>0&&(fx<fy)==(w>h)){
                    double f=min(fx,fy)*max(w,h);
                    j.put("focalPxEstimate",f).put("hfovDeg",toDegrees(2*atan(w/(2*f))))
                        .put("vfovDeg",toDegrees(2*atan(h/(2*f))));
                }
            }
        }catch(NumberFormatException ignored){}
    }
    static double[] direction(JSONObject frame,double u,double v)throws Exception{
        JSONArray a=frame.optJSONArray("cameraToENU");double f=frame.optDouble("focalPxEstimate",0);
        if(a!=null&&a.length()==9&&(f>0||u==.5&&v==.5)){
            double[] m=new double[9];for(int k=0;k<9;k++)m[k]=a.getDouble(k);
            int w=frame.optInt("width"),h=frame.optInt("height");
            return Parallax.ray(w*u,h*v,w,h,f>0?f:1,m);
        }
        if(u!=.5||v!=.5)return null;
        double az=toRadians(frame.optDouble("az",Double.NaN)),p=toRadians(frame.optDouble("pitch",Double.NaN));
        if(!Double.isFinite(az+p))return null;
        return new double[]{sin(az)*cos(p),cos(az)*cos(p),sin(p)};
    }
    static String ground(Campus m,double x,double y){
        for(Campus.Area t:m.areas)if(t.contains(x,y))return "area/"+t.id;
        Campus.V point=new Campus.V(-1,x,y);Campus.Edge edge=null;double best=Double.POSITIVE_INFINITY;
        for(Campus.Edge e:m.roads){
            double d=e.dist(point);if(d<best&&d<=e.width*.5){edge=e;best=d;}
        }
        return edge==null?"ground":edge.id;
    }
    static final class Patch {
        int n,mask;double x=1,y=1,r=0,b=0,d=Double.POSITIVE_INFINITY;
        void add(double u,double v,double distance,int cell){
            n++;x=min(x,u);y=min(y,v);r=max(r,u);b=max(b,v);d=min(d,distance);
            if(cell>=0)mask|=1<<cell;
        }
        JSONObject json(String id)throws Exception{
            return new JSONObject().put("id",id).put("rays",n).put("minRangeM",d)
                .put("sampleBoundsUV",new JSONArray(new double[]{x,y,r,b})).put("wallCellMask",mask);
        }
    }
    static final class Match {
        final Map<String,Patch> hits=new LinkedHashMap<>();
        String center="";
        boolean trustedPose;
        JSONObject pose=new JSONObject();
        int rays;
        JSONObject json()throws Exception{
            JSONArray items=new JSONArray();
            for(Map.Entry<String,Patch> e:hits.entrySet())items.put(e.getValue().json(e.getKey()));
            return new JSONObject().put("pose",pose).put("center",center).put("rayCount",rays)
                .put("withinSensorLimits",trustedPose).put("candidates",items);
        }
    }
    static Match project(Campus m,JSONObject frame)throws Exception{
        Match match=new Match();
        if(!m.anchored||!frame.has("lat")||!frame.has("lon")||!frame.optBoolean("fixValid",true))return match;
        double acc=frame.optDouble("accuracy",-1);
        if(!(acc>0&&acc<=Route.MAX_ERROR))return match;
        Campus.V p=m.point(frame.getDouble("lat"),frame.getDouble("lon"));
        double eye=m.ground(p)+EYE;
        match.pose.put("position",new JSONArray(new double[]{p.x,p.y,eye})).put("gpsAccuracyM",acc);
        match.pose.put("groundModel",m.terrain==null?"flat":m.terrain.inside(p.x,p.y)?"terrain":"clamped_edge");
        double[] axis=direction(frame,.5,.5);
        if(axis==null)return match;
        match.pose.put("forward",new JSONArray(axis));
        double err=frame.optDouble("headingError",-1);
        if(!(err>=0&&err<=Route.MAX_HEADING_ERROR&&frame.optBoolean("headingValid",true)))return match;
        boolean cone=frame.has("cameraToENU")&&frame.optDouble("focalPxEstimate",0)>0;
        match.trustedPose=cone&&acc<=5&&err<=10&&frame.optDouble("turnDps",999)<=22;
        double[] range=new double[1];
        for(int j=0;j<(cone?NY:1);j++)for(int i=0;i<(cone?NX:1);i++){
            double u=cone?(i+.5)/NX:.5,v=cone?(j+.5)/NY:.5;
            double[] ray=direction(frame,u,v);if(ray==null)continue;
            match.rays++;
            double h=hypot(ray[0],ray[1]);
            Campus.Wall w=m.ray(p.x,p.y,Route.angle(ray[0],ray[1]),toDegrees(atan2(ray[2],h)),range);
            double t=w==null?Double.POSITIVE_INFINITY:range[0]/max(1e-8,h);
            double floor=m.terrain==null?(ray[2]<0?-EYE/ray[2]:Double.POSITIVE_INFINITY):
                m.terrain.range(p.x,p.y,ray[0],ray[1],ray[2],min(160,t));
            if(floor<t){w=null;t=floor;}
            if(t>160)continue;
            double x=p.x+ray[0]*t,y=p.y+ray[1]*t,z=w==null?m.ground(x,y):eye+ray[2]*t;
            String id=w==null?ground(m,x,y):w.id;
            int cell=-1;
            if(w!=null){
                double uWall=w.frac(new Campus.V(-1,x,y)),base=w.base(uWall);
                cell=min(3,(int)(uWall*4))+4*max(0,min(2,(int)(3*(z-base)/(w.top()-base))));
            }
            match.hits.computeIfAbsent(id,k->new Patch()).add(u,v,t,cell);
            if(u==.5&&v==.5){
                match.center=id;
                match.pose.put("centerHit",new JSONArray(new double[]{x,y,z})).put("rangeM",t);
            }
        }
        return match;
    }
}
