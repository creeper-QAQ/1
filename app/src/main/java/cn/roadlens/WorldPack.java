package cn.roadlens;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.zip.*;
import org.json.*;
import static java.lang.Math.*;

/** An offline, inspectable interchange package. The base raster and full movies are intentionally excluded. */
final class WorldPack {
    static final String GUIDE="""
        # 沿途 · 实景建档
        目标是根据粗模和实拍重建此处的可辨认外观。请先把每个对象的实拍依据、冲突、未知区域分别列出，再提出建模方案。
        scene.json 是当前几何，campus.geojson 是原始底图。坐标以 originLonLat 为原点，米制东、北、上。scene.obj 使用相同坐标，Z 向上。
        OBJ 对象按出现顺序编号，对应 scene.json 的 walls、areas、roads 数组，从 1 开始。屋顶按建筑出现顺序排列。高度的 assumedHeight 表示按层数估计，heightEdited 表示人工输入。
        observations.jsonl 每行是一张实拍，按 frameId 对照 targets.json，图片位于 path。时间是从视频近似定位的毫秒数，传感器时间为单调纳秒。
        cameraToENU 为行优先 3×3 矩阵，列依次是画面右、下、镜头前。焦距为像素估计，主点近似画面中心。GPS + 固定 1.55 米视高不等于实测相机位置。
        projection.pose 中 position 为拍摄位置，forward 为单位向量，centerHit 为中心视线与粗模估计交点。没有可信朝向或定位时允许缺项。
        candidates 为画面 9×7 条视线的最近命中，缺少视场时仅试中心。UV 左上原点，sampleBoundsUV 是采样范围，不能当作分割边界。
        wallCellMask 为立面从 a 到 b 四列、从下到上三行的按位并集，bit=列+4×行，仅用于补拍提示。withinSensorLimits 也不能证明真实可见。
        confirmedFrames 只表示人确认过对象归属，不代表整面拍全。candidateFrames 可能包含遮挡、指北偏差和误认，请逐图核实。unseen 表示没有关联照片。
        以确认图为优先，交叉核对多角度拍摄的窗格、入口、层高和材料。保持建筑相对位置，重复构件可按原型复用。缺失细节单列为推断，保留来源图 ID，补全不冒充实测。
        scene.mtl 引用 textures 目录中的人工校正照片。wallQuadUV 是来源照片的左上、右上、右下、左下四角。textureSource 是采用的图像 ID，遮挡和拍摄透视仍需复核。
        有界项目的 fence.geojson 是导出时的电子围栏。fenceAtExport 和轨迹的 fence_at_export 根据当前围栏归类为 IN、OUT、EDGE 或 UNKNOWN。越界和弱定位照片仍保留，请分开审阅。只有围栏而没有底图时，campus.geojson 的要素为空。
        有 terrain 时使用地形网格，meters 为近似海拔，按由南往北的行存储，每行从西向东。减去 datumM 得到场景 Z。xy0 是网格西南角，spacingXY 为东西、南北间距。网格外沿用边缘值。
        墙脚按 baseA、baseB 连接，屋顶在 topZ。heightSource 为 manual 人工、map 地图标注、levels 层数推算或 default 三层占位。道路端点按 zA、zB 起伏，地面和屋顶均为近似，勿推断台阶高度。未含高程时使用平地假设。
        数据来源见 SOURCES.txt。路网未核查可通行性。
        trajectory.csv 的 ground_z_m 和 camera_z_m 仅在有地形时提供，均使用局部 Z。文件按录像分段，步行轨迹不等于有效覆盖。itinerary.json 为计划路径，不能当成实走记录。
        """;
    static void add(ZipOutputStream z,String name,String text)throws Exception{
        z.putNextEntry(new ZipEntry(name));z.write(text.getBytes(StandardCharsets.UTF_8));z.closeEntry();
    }
    static void add(ZipOutputStream z,String name,File f)throws Exception{
        z.putNextEntry(new ZipEntry(name));Files.copy(f.toPath(),z);z.closeEntry();
    }
    static void write(File dest,SurveyMap s,WorldIndex index)throws Exception{
        if(!s.ready())throw new IOException("请先建图或保存围栏");
        File r=s.road;
        try(ZipOutputStream z=new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(dest)))){
            z.setLevel(2);
            add(z,"PROMPT.md",GUIDE);
            add(z,"SOURCES.txt",MapCredits.TEXT);
            if(s.imported)add(z,"campus.geojson",SurveyMap.base(r));
            else add(z,"campus.geojson",new JSONObject().put("type","FeatureCollection").put("features",new JSONArray()).toString());
            if(s.fence!=null)add(z,"fence.geojson",s.fence.json().toString());
            add(z,"scene.json",s.map.scene().put("axis","east_north_up").toString());
            StringBuilder materials=new StringBuilder("newmtl neutral\nKd 0.74 0.78 0.76\n");
            materials.append("newmtl terrain\nKd 0.31 0.49 0.36\nnewmtl road\nKd 0.43 0.49 0.50\nnewmtl water\nKd 0.13 0.38 0.52\nnewmtl grass\nKd 0.36 0.61 0.4\n");
            int number=0;
            for(Campus.Wall wall:s.map.walls){
                number++;References.Item source=index.objects.get(wall.id).texture;
                if(source==null)continue;
                String file="textures/wall_"+number+".jpg";
                android.graphics.Bitmap texture=FacadePhoto.make(source,wall,1536);
                try{
                    z.putNextEntry(new ZipEntry(file));
                    if(!texture.compress(android.graphics.Bitmap.CompressFormat.JPEG,94,z))throw new IOException("无法写入贴图 "+wall.label());
                    z.closeEntry();
                }finally{texture.recycle();}
                materials.append("newmtl photo_").append(number).append("\nKd 1 1 1\nmap_Kd ").append(file).append('\n');
            }
            add(z,"scene.obj",mesh(s.map,index));add(z,"scene.mtl",materials.toString());
            add(z,"itinerary.json",new File(r,"itinerary.json"));
            add(z,"targets.json",index.targets().toString());
            z.putNextEntry(new ZipEntry("observations.jsonl"));
            for(References.Item it:index.included){
                JSONObject j=new JSONObject(it.data.toString());
                j.remove("thumbnail");j.remove("candidates");j.remove("candidate");j.remove("stableUnderPerturbation");
                if(s.fence!=null)j.put("fenceAtExport",s.fence.classify(j.optDouble("lon"),j.optDouble("lat"),j.optDouble("accuracy")).name());
                j.put("path","frames/"+it.id()).put("frameId",it.id()).put("projection",index.frames.get(it.id()).json());
                z.write((j.toString()+"\n").getBytes(StandardCharsets.UTF_8));
            }
            z.closeEntry();
            z.putNextEntry(new ZipEntry("trajectory.csv"));
            z.write(("session,elapsed_ns,lon,lat,east_m,north_m,accuracy_m"+(s.map.terrain==null?"":",ground_z_m,camera_z_m")+(s.fence==null?"":",fence_at_export")+"\n").getBytes(StandardCharsets.UTF_8));
            for(File rd:Archive.dirs(r.getParentFile()))for(File take:Archive.takes(rd)){
                File f=new File(take,"session.json");if(!f.exists()||!Archive.usable(take,Archive.obj(f)))continue;
                Route.Fix last=null;
                for(Route.Fix fix:Archive.track(take)){
                    if(!fix.fresh(fix.ns)||last!=null&&(last.ns>=fix.ns||Route.distance(last,fix)>max(8,(fix.ns-last.ns)/1e9*3+max(last.accuracy,fix.accuracy))))continue;
                    Campus.V p=s.map.point(fix.lat,fix.lon);
                    z.write((take.getName()+","+fix.ns+","+fix.lon+","+fix.lat+","+p.x+","+p.y+","+fix.accuracy+(s.map.terrain==null?"":","+s.map.ground(p)+","+(s.map.ground(p)+WorldLens.EYE))+(s.fence==null?"":","+s.fence.classify(fix.lon,fix.lat,fix.accuracy))+"\n").getBytes(StandardCharsets.UTF_8));
                    last=fix;
                }
            }
            z.closeEntry();
            for(References.Item it:index.included)add(z,"frames/"+it.id(),it.photo);
        }
    }
    static void vertex(StringBuilder txt,Campus.V p,double h){txt.append("v ").append(p.x).append(' ').append(p.y).append(' ').append(h).append('\n');}
    static void face(StringBuilder txt,int n,boolean forward){
        txt.append("f");for(int j=0;j<n;j++)txt.append(" -").append(forward?n-j:j+1);txt.append('\n');
    }
    static String mesh(Campus m,WorldIndex index){
        StringBuilder txt=new StringBuilder("# RoadLens ENU metres, Z up\nmtllib scene.mtl\nvt 0 0\nvt 1 0\nvt 1 1\nvt 0 1\n");
        Map<String,List<Campus.Wall>> buildings=new LinkedHashMap<>();
        int i=0;
        for(Campus.Wall w:m.walls){
            buildings.computeIfAbsent(w.building,k->new ArrayList<>()).add(w);
            txt.append("o wall_").append(++i).append('\n');
            vertex(txt,w.a,w.baseA);vertex(txt,w.b,w.baseB);vertex(txt,w.b,w.top());vertex(txt,w.a,w.top());
            if(index.objects.get(w.id).texture==null){txt.append("usemtl neutral\n");face(txt,4,w.ccw);}
            else{
                txt.append("usemtl photo_").append(i).append('\n');
                txt.append(w.ccw?"f -4/1 -3/2 -2/3 -1/4\n":"f -3/1 -4/2 -1/3 -2/4\n");
            }
        }
        txt.append("usemtl neutral\n");i=0;
        for(List<Campus.Wall> walls:buildings.values()){
            txt.append("o roof_").append(++i).append('\n');
            for(Campus.Wall wall:walls)vertex(txt,wall.a,wall.top());face(txt,walls.size(),walls.get(0).ccw);
            txt.append("o base_").append(i).append('\n');
            for(Campus.Wall wall:walls)vertex(txt,wall.a,wall.baseA);face(txt,walls.size(),!walls.get(0).ccw);
        }
        i=0;
        for(Campus.Area a:m.areas){
            txt.append(a.cover.equals("water")?"usemtl water\n":a.cover.isEmpty()?"usemtl neutral\n":"usemtl grass\n");
            txt.append("o area_").append(++i).append('\n');double cross=0;
            for(int k=1;k<a.ring.size();k++){
                Campus.V u=a.ring.get(k-1),v=a.ring.get(k);vertex(txt,u,m.ground(u)+(m.terrain==null?0:.03));cross+=u.x*v.y-u.y*v.x;
            }
            face(txt,a.ring.size()-1,cross>0);
        }
        i=0;
        txt.append("usemtl road\n");
        for(Campus.Edge e:m.roads){
            txt.append("o road_").append(++i).append('\n');
            double dx=-(e.b.y-e.a.y)*e.width/(2*e.len),dy=(e.b.x-e.a.x)*e.width/(2*e.len);
            for(int j=0;j<4;j++){
                Campus.V v=(j==0||j==3)?e.a:e.b;double k=j<2?-1:1;
                Campus.V pt=new Campus.V(-1,v.x+k*dx,v.y+k*dy);vertex(txt,pt,m.ground(pt)+(m.terrain==null?.02:.08));
            }
            face(txt,4,true);
        }
        Relief r=m.terrain;
        if(r!=null){
            txt.append("o terrain\nusemtl terrain\n");
            int n=r.meters.length;
            for(int k=0;k<n;k++)vertex(txt,r.vertex(k),r.at(k));
            for(int y=0;y<r.rows-1;y++)for(int x=0;x<r.cols-1;x++){
                int a=y*r.cols+x-n,b=a+1,d=a+r.cols,c=d+1;
                txt.append("f ").append(a).append(' ').append(b).append(' ').append(c).append('\n');
                txt.append("f ").append(a).append(' ').append(c).append(' ').append(d).append('\n');
            }
        }
        return txt.toString();
    }
}
