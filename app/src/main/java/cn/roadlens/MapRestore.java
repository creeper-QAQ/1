package cn.roadlens;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.zip.*;
import org.json.*;

/** Read the map header only. A ZIP entry can never choose a destination path. */
final class MapRestore {
    JSONObject geometry;
    Fence fence;
    final JSONObject heights=new JSONObject();
    int buildings,roads;
    String summary(){
        return (fence==null?"无围栏":fence.name+" · "+fence.stats())+"\n"+
            buildings+" 栋楼  ·  "+roads+" 段路  ·  "+heights.length()+" 处楼高校正\n\n"+
            "只恢复底图、围栏、高程和楼高校正。照片、视频、拍摄记录与贴图留在原项目。";
    }
    static JSONObject read(InputStream in,int size)throws Exception{
        return new JSONObject(new String(DistrictLoader.read(in,size),StandardCharsets.UTF_8));
    }
    static MapRestore parse(InputStream source)throws Exception{
        if(source==null)throw new IOException("未打开文件");
        BufferedInputStream input=new BufferedInputStream(source);input.mark(4);
        boolean zip=input.read()=='P'&&input.read()=='K';input.reset();
        MapRestore draft=new MapRestore();
        if(!zip){
            draft.fence=Fence.read(read(input,262144));return draft;
        }
        JSONObject scene=null;
        try(ZipInputStream in=new ZipInputStream(input)){
            HashSet<String> seen=new HashSet<>();
            for(int i=0;i<5;i++){
                ZipEntry e=in.getNextEntry();if(e==null)break;
                String name=e.getName();if(!seen.add(name))throw new IOException("重复的地图文件");
                if(name.equals("PROMPT.md")||name.equals("SOURCES.txt"))DistrictLoader.read(in,131072);
                else if(name.equals("campus.geojson"))draft.geometry=read(in,4194304);
                else if(name.equals("fence.geojson"))draft.fence=Fence.read(read(in,262144));
                else if(name.equals("scene.json")){scene=read(in,8388608);break;}
                else throw new IOException("请选择沿途导出的 AI 包");
            }
        }
        if(scene==null||draft.geometry==null||!"east_north_up".equals(scene.optString("axis")))throw new IOException("未找到完整的街区地图");
        JSONObject geo=draft.geometry;
        if(geo.getJSONArray("features").length()==0&&!geo.has("roadlensTerrain")){
            if(draft.fence==null)throw new IOException("这个包没有可恢复的底图或围栏");
            draft.geometry=null;return draft;
        }
        Campus map=Campus.parse(geo);FenceFile.check(map,draft.fence);
        Set<String> ids=new HashSet<>();for(Campus.Wall w:map.walls)ids.add(w.building);
        draft.buildings=ids.size();draft.roads=map.roads.size();
        JSONArray walls=scene.getJSONArray("walls");
        for(int i=0;i<walls.length();i++){
            JSONObject w=walls.getJSONObject(i);
            if(!w.optBoolean("heightEdited"))continue;
            String id=w.getString("building");
            double h=w.getDouble("height");
            if(!ids.contains(id)||!(h>=1&&h<=500))throw new IOException("楼高校正无效");
            draft.heights.put(id,h);
        }
        return draft;
    }
    synchronized void install(File road)throws Exception{
        File base=SurveyMap.base(road),border=FenceFile.path(road),corrections=SurveyMap.heights(road);
        if(base.exists()||border.exists()||corrections.exists()||Archive.takes(road).length>0)
            throw new IOException("请在空白项目里恢复地图，原项目不会被覆盖");
        try{
            if(geometry!=null){
                Archive.write(new File(base.getParentFile(),"SOURCES.txt"),MapCredits.TEXT);
                Archive.write(base,geometry.toString());
            }
            if(fence!=null)Archive.save(border,fence.json());
            if(heights.length()>0)Archive.save(corrections,heights);
        }catch(Exception e){
            for(File path:new File[]{base,border,corrections})Files.deleteIfExists(path.toPath());
            throw e;
        }
    }
}
