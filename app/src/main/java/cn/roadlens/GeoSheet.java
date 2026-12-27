package cn.roadlens;

import org.json.*;
import java.io.IOException;
import java.util.*;
import static java.lang.Math.*;

/** A 2-point similarity fit. Pixel y grows down, world north grows up. */
final class GeoSheet {
    final double px,py,lat,lon,a,b,metresPerPixel;
    GeoSheet(double x,double y,double lng,double latitude,double x2,double y2,double lng2,double lat2)throws IOException {
        px=x;py=y;lat=latitude;lon=lng;
        if(!(abs(lng)<=180&&abs(lng2)<=180&&abs(lat)<85&&abs(lat2)<85))throw new IOException("请核对 WGS84 经纬度");
        double dx=x2-x,dy=y-y2,den=dx*dx+dy*dy;
        double east=(lng2-lng)*Route.M*cos(toRadians(lat)),north=(lat2-lat)*Route.M;
        if(den<225||hypot(east,north)<12)throw new IOException("两点太近，请选择相隔更远的两个地标");
        a=(east*dx+north*dy)/den;b=(north*dx-east*dy)/den;
        metresPerPixel=hypot(a,b);
        if(!(metresPerPixel>=.015&&metresPerPixel<=35))throw new IOException("图像比例异常，请核对点位与坐标");
    }
    JSONArray geo(double x,double y)throws Exception{
        double dx=x-px,dy=py-y;
        return new JSONArray().put(lon+(a*dx-b*dy)/(Route.M*cos(toRadians(lat)))).put(lat+(b*dx+a*dy)/Route.M);
    }
    static double side(double[] a,double[] b,double[] c){
        return (b[0]-a[0])*(c[1]-a[1])-(b[1]-a[1])*(c[0]-a[0]);
    }
    static boolean simple(List<double[]> p){
        int n=p.size();if(n<3||n>512)return false;
        double area=0;
        for(int i=0;i<n;i++){
            double[] a=p.get(i),b=p.get((i+1)%n);
            if(hypot(b[0]-a[0],b[1]-a[1])<.001)return false;
            area+=a[0]*b[1]-a[1]*b[0];
            for(int j=i+2;j<n;j++){
                if(i==0&&j==n-1)continue;
                double[] c=p.get(j),d=p.get((j+1)%n);
                if(max(a[0],b[0])<min(c[0],d[0])||max(c[0],d[0])<min(a[0],b[0])||
                   max(a[1],b[1])<min(c[1],d[1])||max(c[1],d[1])<min(a[1],b[1]))continue;
                if(side(a,b,c)*side(a,b,d)<=0&&side(c,d,a)*side(c,d,b)<=0)return false;
            }
        }
        return abs(area)>1e-8;
    }
    static final class Shape {
        final String kind; boolean inferred;
        final ArrayList<double[]> points=new ArrayList<>();
        Shape(String kind){this.kind=kind;}
        boolean inside(double x,double y){
            boolean in=false;
            for(int i=0,j=points.size()-1;i<points.size();j=i++){
                double[] a=points.get(i),b=points.get(j);
                if((a[1]>y)!=(b[1]>y)&&x<(b[0]-a[0])*(y-a[1])/(b[1]-a[1])+a[0])in=!in;
            }
            return in;
        }
        JSONObject json()throws Exception{
            JSONArray pts=new JSONArray();for(double[] t:points)pts.put(new JSONArray(t));
            return new JSONObject().put("kind",kind).put("points",pts).put("inferred",inferred);
        }
        static Shape read(JSONObject o)throws Exception{
            Shape s=new Shape(o.getString("kind"));s.inferred=o.optBoolean("inferred");JSONArray p=o.getJSONArray("points");
            for(int i=0;i<p.length();i++)s.points.add(new double[]{p.getJSONArray(i).getDouble(0),p.getJSONArray(i).getDouble(1)});
            return s;
        }
    }
    JSONObject build(List<Shape> shapes,int levels)throws Exception{
        JSONArray features=new JSONArray();int k=0;
        for(Shape s:shapes){
            boolean line=s.kind.equals("road"),asset=s.kind.equals("lamp"),area=s.kind.equals("area");
            if(line?s.points.size()<2:asset?s.points.size()!=1:!simple(s.points))throw new IOException("请检查轮廓是否闭合、交叉或有重复点");
            String id=(asset?"L":line?"R":area?"P":"B")+(++k);
            JSONArray p=new JSONArray();for(double[] t:s.points)p.put(geo(t[0],t[1]));
            JSONObject prop=new JSONObject().put("name",(asset?"路灯 ":line?"步道 ":area?"场地 ":"建筑 ")+id)
                .put("source",s.inferred?"road_candidate_accepted":s.kind.equals("roof")?"roof_candidate_accepted":"manual_trace");
            if(!asset&&!line){p.put(p.get(0));p=new JSONArray().put(p);}
            if(area)prop.put("surface","ground");
            else if(asset){prop.put("prototype","lamp");p=p.getJSONArray(0);}
            else if(!line)prop.put("building:levels",levels);
            features.put(new JSONObject().put("type","Feature").put("id",id).put("properties",prop)
                .put("geometry",new JSONObject().put("type",asset?"Point":line?"LineString":"Polygon").put("coordinates",p)));
        }
        JSONObject obj=new JSONObject().put("type","FeatureCollection").put("features",features)
            .put("registration",new JSONObject().put("method","two_point_similarity").put("metresPerPixel",metresPerPixel)
                .put("pixelOrigin",new JSONArray().put(px).put(py)).put("anchorLonLat",geo(px,py)).put("a",a).put("b",b));
        Campus.parse(obj);
        return obj;
    }
}
