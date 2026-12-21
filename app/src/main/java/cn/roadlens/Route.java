package cn.roadlens;

import org.json.*;
import java.util.*;
import static java.lang.Math.*;

/** A road has one locked reference, always in the direction of its first accepted walk. */
final class Route {
    static final String[] DIR={"前","右前","右","右后","后","左后","左","左前"};
    static final int DEFAULT_MASK=1|4|64;
    static final double MAX_ERROR=8.0, MAX_AGE=2.5, MAX_HEADING_ERROR=18;
    static final double M=6371008.8*PI/180;
    static double wrap(double a){return ((a%360)+360)%360;}
    static int sector(double az,double bearing){return !Double.isFinite(az+bearing)?-1:(int)(wrap(az-bearing+22.5)/45);}
    static double angle(double x,double y){return wrap(toDegrees(atan2(x,y)));}
    static double distance(Fix a,Fix b){
        return hypot((b.lon-a.lon)*M*cos(toRadians(a.lat)),(b.lat-a.lat)*M);
    }

    static final class Fix {
        final long ns;
        final double lat,lon,accuracy,speed;
        Fix(long t,double y,double x,double acc,double velocity){ns=t;lat=y;lon=x;accuracy=acc;speed=velocity;}
        boolean good(){
            return abs(lat)<=90 && abs(lon)<=180 && accuracy>0 && accuracy<=MAX_ERROR
                && !(speed>4.5) && ns>0;
        }
        boolean fresh(long now){return good()&&now>=ns&&now-ns<=MAX_AGE*1e9;}
    }
    static final class Point {
        double x,y,s;
        Point(double x,double y,double s){this.x=x;this.y=y;this.s=s;}
    }
    static final class Projection {
        double s,d,bearing;
        int index;
        boolean ambiguous;
    }
    final List<Point> points=new ArrayList<>();
    final String source;
    final double lat,lon;
    double length,step;
    int count;
    Route(String id,double lat,double lon){source=id;this.lat=lat;this.lon=lon;}
    double east(double x){return (x-lon)*M*cos(toRadians(lat));}
    double north(double y){return (y-lat)*M;}

    // Reject gaps instead of joining distant sections across an unknown path.
    static Route build(String id,List<Fix> fixes,int preferred){
        ArrayList<Fix> good=new ArrayList<>();
        int moving=0;
        double worst=0;
        for(Fix f:fixes){
            if(!f.good())continue;
            if(!good.isEmpty()){
                Fix last=good.get(good.size()-1);
                double dt=(f.ns-last.ns)/1e9;
                if(dt<=0)continue;
                if(dt>8)return null;
                if(distance(last,f)>max(6,dt*3+max(f.accuracy,last.accuracy)))continue;
            }
            if(f.speed>=.35&&f.speed<=3.5)moving++;
            worst=max(worst,f.accuracy); good.add(f);
        }
        if(good.size()<5)return null;
        Fix start=good.get(0), end=good.get(good.size()-1);
        if((end.ns-start.ns)<7e9 || moving<3 && distance(start,end)<max(22,worst*4))return null;
        Route route=new Route(id,start.lat,start.lon);
        route.points.add(new Point(0,0,0));
        double minSpan=max(9,worst*2.1);
        for(int i=1;i<good.size();i++){
            Fix f=good.get(i);
            double x=route.east(f.lon),y=route.north(f.lat);
            Point p=route.points.get(route.points.size()-1);
            double len=hypot(x-p.x,y-p.y);
            if(len<minSpan && i<good.size()-1)continue;
            if(len<minSpan*.55){
                if(route.points.size()==1)continue;
                route.points.remove(route.points.size()-1);
                p=route.points.get(route.points.size()-1);
                len=hypot(x-p.x,y-p.y);
            }
            if(len<minSpan*.5)return null;
            if(route.points.size()>=2){
                Point a=route.points.get(route.points.size()-2);
                double turn=abs(wrap(angle(x-p.x,y-p.y)-angle(p.x-a.x,p.y-a.y)+180)-180);
                if(turn>112)return null;
            }
            route.points.add(new Point(x,y,p.s+len));
        }
        route.length=route.points.get(route.points.size()-1).s;
        if(route.points.size()<3 || route.length<max(18,worst*3) || distance(start,end)<.50*route.length)return null;
        // Equal intervals avoid a very short trailing cell.
        route.count=max(1,(int)floor(route.length/max(max(preferred,8),2*worst)));
        route.step=route.length/route.count;
        return route;
    }
    Projection project(Fix f){
        if(f==null||!f.good()||2*f.accuracy>step)return null;
        double x=east(f.lon),y=north(f.lat);
        double best=Double.POSITIVE_INFINITY, other=Double.POSITIVE_INFINITY;
        int chosen=-1;
        Projection q=new Projection();
        for(int i=1;i<points.size();i++){
            Point a=points.get(i-1),b=points.get(i);
            double dx=b.x-a.x,dy=b.y-a.y,len=b.s-a.s;
            double t=max(0,min(1,((x-a.x)*dx+(y-a.y)*dy)/(len*len)));
            double d=hypot(x-a.x-t*dx,y-a.y-t*dy);
            if(d<best){
                if(chosen>=0 && i-chosen>1)other=min(other,best);
                chosen=i;best=d;q.s=a.s+t*len;
                q.d=copySign(d,(x-a.x)*dy-(y-a.y)*dx);
                q.bearing=angle(dx,dy);
            } else if(abs(i-chosen)>1)other=min(other,d);
        }
        if(chosen<0 || best>min(10,4+f.accuracy))return null;
        // Explicitly recheck all non-neighbouring legs and corners near the fix.
        other=Double.POSITIVE_INFINITY;
        for(int i=1;i<points.size();i++){
            if(i==chosen)continue;
            Point a=points.get(i-1),b=points.get(i);
            double dx=b.x-a.x,dy=b.y-a.y,len=b.s-a.s;
            double t=max(0,min(1,((x-a.x)*dx+(y-a.y)*dy)/(len*len)));
            double d=hypot(x-a.x-t*dx,y-a.y-t*dy);
            if(abs(i-chosen)>1)other=min(other,d);
            else if(d<=best+f.accuracy && abs(wrap(angle(dx,dy)-q.bearing+180)-180)>46)
                q.ambiguous=true;
        }
        if(other<=best+max(2,f.accuracy))q.ambiguous=true;
        q.index=min(count-1,(int)(q.s/step));
        return q;
    }
    String interval(int begin,int end){
        return "约 "+round(begin*step)+"–"+round((end+1)*step)+" 米";
    }
    JSONObject json()throws JSONException {
        JSONArray ps=new JSONArray();
        for(Point p:points)ps.put(new JSONArray().put(p.x).put(p.y).put(p.s));
        return new JSONObject().put("sourceSession",source).put("originLat",lat).put("originLon",lon)
          .put("east_north_s_m",ps).put("count",count).put("step_m",step).put("length_m",length);
    }
    static Route read(JSONObject obj)throws JSONException{
        Route r=new Route(obj.getString("sourceSession"),obj.getDouble("originLat"),obj.getDouble("originLon"));
        r.step=obj.getDouble("step_m");r.count=obj.getInt("count");r.length=obj.getDouble("length_m");
        JSONArray p=obj.getJSONArray("east_north_s_m");
        for(int i=0;i<p.length();i++){
            JSONArray row=p.getJSONArray(i);r.points.add(new Point(row.getDouble(0),row.getDouble(1),row.getDouble(2)));
        }
        return r;
    }
}
