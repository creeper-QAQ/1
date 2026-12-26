package cn.roadlens;

import java.util.*;
import java.io.*;
import org.json.*;
import java.nio.charset.StandardCharsets;
import static java.lang.Math.*;

final class FenceFile {
    static File path(File road){return new File(SurveyMap.base(road).getParentFile(),"fence.geojson");}
    static Fence load(File road)throws Exception{return path(road).isFile()?Fence.read(Archive.obj(path(road))):null;}
    static void remove(File road)throws IOException{if(path(road).exists()&&!path(road).delete())throw new IOException("围栏删除失败");}
    static double[] geo(Campus m,Campus.V v){
        return new double[]{m.lon+v.x/Route.M/cos(toRadians(m.lat)),m.lat+v.y/Route.M};
    }
    static void check(Campus m,Fence f)throws Exception{
        if(f==null||!m.anchored)return;
        for(double[] p:f.ring){
            Campus.V v=m.point(p[1],p[0]);
            if(abs(v.x)>25000||abs(v.y)>25000)throw new IOException("围栏与项目底图相距太远，请检查位置或新建项目");
        }
    }
    static void save(File road,Fence fence,List<GeoSheet.Shape> shapes)throws Exception{
        File base=SurveyMap.base(road);
        String old=base.isFile()?Archive.read(base):null;
        JSONObject data=old==null?new JSONObject().put("type","FeatureCollection").put("features",new JSONArray()):new JSONObject(old);
        JSONArray list=data.getJSONArray("features");
        Set<String> ids=new HashSet<>();
        for(int i=0;i<list.length();i++){
            JSONObject f=list.getJSONObject(i);ids.add(f.optString("id"));
            JSONObject props=f.optJSONObject("properties");if(props!=null)ids.add(props.optString("id"));
        }
        for(GeoSheet.Shape shape:shapes){
            boolean line=shape.kind.equals("road");
            int n=list.length()+1;String id;
            do{id=(line?"walk-":"building-")+n++;}while(!ids.add(id));
            JSONArray points=new JSONArray();
            for(double[] pt:shape.points)points.put(new JSONArray(pt));
            if(!line){points.put(points.getJSONArray(0));points=new JSONArray().put(points);}
            JSONObject props=new JSONObject().put("name",(line?"步道 ":"建筑 ")+(list.length()+1)).put("source","manual_map");
            if(!line)props.put("building:levels",3);
            list.put(new JSONObject().put("type","Feature").put("id",id).put("properties",props).put("geometry",
                new JSONObject().put("type",line?"LineString":"Polygon").put("coordinates",points)));
        }
        if(list.length()>0)check(Campus.parse(data),fence);
        if(!shapes.isEmpty()){
            String text=data.toString();if(text.getBytes(StandardCharsets.UTF_8).length>4*1024*1024)throw new IOException("请拆分到 4 MB 内");
            Archive.write(base,text);
        }
        try{Archive.save(path(road),fence.json());}
        catch(Exception e){
            if(!shapes.isEmpty()){if(old==null)java.nio.file.Files.deleteIfExists(base.toPath());else Archive.write(base,old);}
            throw e;
        }
    }
}
