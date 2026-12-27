package cn.roadlens;

import java.io.IOException;
import java.util.*;
import org.json.*;
import static java.lang.Math.*;

/** Local metric polygon, independent of map tiles. Coordinates in files are WGS84 lon,lat. */
final class Fence {
    static final int LIMIT=128;
    final List<double[]> ring=new ArrayList<>(),xy=new ArrayList<>();
    final double lat,lon,metresLon,area,length;
    final boolean restrict;
    final String name;
    Fence(List<double[]> points,String label,boolean restrict)throws IOException{
        if(points.size()<3||points.size()>LIMIT)throw new IOException("围栏需要 3–128 个顶点");
        this.restrict=restrict;name=label.trim().isEmpty()?"采集范围":label.trim();
        lon=points.get(0)[0];lat=points.get(0)[1];metresLon=Route.M*cos(toRadians(lat));
        for(double[] p:points){
            if(!(abs(p[0])<=180&&abs(p[1])<=85))throw new IOException("请检查经纬度");
            double[] v=local(p[0],p[1]);
            if(hypot(v[0],v[1])>20000)throw new IOException("范围过大，请按街区分开圈选");
            ring.add(p.clone());xy.add(v);
        }
        if(!GeoSheet.simple(xy))throw new IOException("围栏交叉或有重复点，请拖动顶点修正");
        double twice=0,len=0;
        for(int i=0;i<xy.size();i++){
            double[] a=xy.get(i),b=xy.get((i+1)%xy.size());
            double d=hypot(a[0]-b[0],a[1]-b[1]);if(d<1)throw new IOException("相邻围栏点至少相隔 1 米");
            twice+=a[0]*b[1]-a[1]*b[0];len+=d;
        }
        area=abs(twice)/2;length=len;
        if(area<25)throw new IOException("围栏过小，请扩大到至少 25 平方米");
    }
    static List<double[]> circle(double lon,double lat,double radius)throws IOException{
        if(!(radius>=10&&radius<=5000))throw new IOException("半径请输入 10–5000 米");
        List<double[]> p=new ArrayList<>();
        for(int i=0;i<48;i++){
            double a=2*PI*i/48;
            p.add(new double[]{lon+radius*cos(a)/(Route.M*cos(toRadians(lat))),lat+radius*sin(a)/Route.M});
        }
        return p;
    }
    double[] local(double lng,double latitude){return new double[]{(lng-lon)*metresLon,(latitude-lat)*Route.M};}
    String stats(){
        return (area<1000000?round(area)+" ㎡":String.format(Locale.CHINA,"%.2f km²",area/1e6))+" · 周长 "+round(length)+" 米";
    }
    JSONObject json()throws Exception{
        JSONArray coords=new JSONArray();for(double[] p:ring)coords.put(new JSONArray(p));coords.put(new JSONArray(ring.get(0)));
        JSONObject props=new JSONObject().put("name",name).put("restrictRoute",restrict).put("areaM2",area)
            .put("perimeterM",length).put("role","capture_boundary").put("version",1);
        return new JSONObject().put("type","Feature").put("properties",props).put("geometry",new JSONObject()
            .put("type","Polygon").put("coordinates",new JSONArray().put(coords)));
    }
    static Fence read(JSONObject obj)throws Exception{
        JSONObject geom=obj.getJSONObject("geometry"),props=obj.getJSONObject("properties");
        JSONArray rings=geom.getJSONArray("coordinates");
        if(!"Feature".equals(obj.optString("type"))||!"Polygon".equals(geom.optString("type"))||rings.length()!=1)throw new IOException("围栏文件无效");
        JSONArray p=rings.getJSONArray(0);List<double[]> points=new ArrayList<>();
        for(int i=0;i<p.length();i++){JSONArray v=p.getJSONArray(i);points.add(new double[]{v.getDouble(0),v.getDouble(1)});}
        if(points.size()<4||!Arrays.equals(points.get(0),points.remove(points.size()-1)))throw new IOException("围栏未闭合");
        return new Fence(points,props.optString("name"),props.optBoolean("restrictRoute",true));
    }
    // Positive values are inside. The dead band uses distance to the closest edge, not centre.
    double distance(double lng,double latitude){return signed((lng-lon)*metresLon,(latitude-lat)*Route.M);}
    double signed(double x,double y){
        double best=Double.POSITIVE_INFINITY;boolean inside=false;
        for(int i=0,j=xy.size()-1;i<xy.size();j=i++){
            double[] a=xy.get(j),b=xy.get(i);double dx=b[0]-a[0],dy=b[1]-a[1];
            if((a[1]>y)!=(b[1]>y)&&x<a[0]+dx*(y-a[1])/dy)inside=!inside;
            double t=min(1,max(0,((x-a[0])*dx+(y-a[1])*dy)/(dx*dx+dy*dy)));
            double u=x-a[0]-t*dx,v=y-a[1]-t*dy;best=min(best,u*u+v*v);
        }
        return (inside?1:-1)*sqrt(best);
    }
    // Endpoints alone miss concavities. Check an interior point between every pair of crossings.
    boolean segment(double lonA,double latA,double lonB,double latB){
        double[] a=local(lonA,latA),b=local(lonB,latB);double dx=b[0]-a[0],dy=b[1]-a[1];
        if(signed(a[0],a[1])<-.001||signed(b[0],b[1])<-.001)return false;
        ArrayList<Double> cuts=intersections(a,b);
        for(int i=1;i<cuts.size();i++){
            double t=(cuts.get(i)+cuts.get(i-1))*.5;
            if(signed(a[0]+t*dx,a[1]+t*dy)<-.001)return false;
        }
        return true;
    }
    ArrayList<Double> intersections(double[] a,double[] b){
        double dx=b[0]-a[0],dy=b[1]-a[1];
        ArrayList<Double> cuts=new ArrayList<>();cuts.add(0d);cuts.add(1d);
        for(int i=0,j=xy.size()-1;i<xy.size();j=i++){
            double[] c=xy.get(j),d=xy.get(i);double ux=d[0]-c[0],uy=d[1]-c[1],det=dx*uy-dy*ux;
            if(abs(det)<1e-10)continue;
            double rx=c[0]-a[0],ry=c[1]-a[1],t=(rx*uy-ry*ux)/det,v=(rx*dy-ry*dx)/det;
            if(t>0&&t<1&&v>=-1e-9&&v<=1.000000001)cuts.add(t);
        }
        Collections.sort(cuts);return cuts;
    }
    boolean allows(Campus c,Campus.Edge e){
        double east=Route.M*cos(toRadians(c.lat));
        return segment(c.lon+e.a.x/east,c.lat+e.a.y/Route.M,c.lon+e.b.x/east,c.lat+e.b.y/Route.M);
    }
    enum State {
        UNKNOWN("定位待定"), EDGE("边界附近"), IN("围栏内"), OUT("围栏外");
        final String text;State(String text){this.text=text;}
    }
    State classify(double lng,double latitude,double accuracy){
        if(!(accuracy>0&&accuracy<=Route.MAX_ERROR&&abs(latitude)<=90&&abs(lng)<=180))return State.UNKNOWN;
        double d=distance(lng,latitude);
        return abs(d)<=max(2,accuracy)?State.EDGE:d>0?State.IN:State.OUT;
    }
    static final class Watch {
        State stable=State.UNKNOWN,pending=State.UNKNOWN,current=State.UNKNOWN;
        long last,first;
        String event="";
        double metres=Double.NaN;
        void sample(Fence fence,Route.Fix fix,long now){
            event="";
            if(fix==null||!fix.fresh(now)){
                current=pending=State.UNKNOWN;metres=Double.NaN;
                if(now-last>10000000000L)stable=State.UNKNOWN;
                return;
            }
            if(fix.ns<=last)return;
            if(fix.ns-last>10000000000L)stable=pending=State.UNKNOWN;
            if(fix.ns-last>3000000000L)pending=State.UNKNOWN;
            last=fix.ns;metres=fence.distance(fix.lon,fix.lat);
            current=fence.classify(fix.lon,fix.lat,fix.accuracy);
            if(current==State.EDGE||current==State.UNKNOWN){pending=State.UNKNOWN;return;}
            if(pending!=current){pending=current;first=fix.ns;return;}
            if(fix.ns-first>=800000000L&&stable!=current){
                if(stable!=State.UNKNOWN)event=current==State.IN?"enter":"exit";
                stable=current;
            }
        }
        String status(){
            if(current==State.UNKNOWN)return "围栏 · 等待可靠定位";
            if(current==State.EDGE)return "边界附近 · 暂不判定进出";
            return (current==stable?current.text:"正在核对位置")+" · 距边界 "+round(abs(metres))+" 米";
        }
    }
}
