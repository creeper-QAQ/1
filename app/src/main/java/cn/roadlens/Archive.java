package cn.roadlens;

import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.text.SimpleDateFormat;
import java.util.*;

/** Directory names never depend on display names. Only finalized, readable takes count. */
final class Archive {
    static final String UTF="UTF-8";
    static String id(){return System.currentTimeMillis()+"-"+UUID.randomUUID().toString().substring(0,8);}
    static File dir(File parent,String name)throws IOException{
        File f=new File(parent,name);if(!f.isDirectory()&&!f.mkdirs())throw new IOException("无法创建目录 "+name);return f;
    }
    static void write(File f,String value)throws IOException{
        File tmp=new File(f.getParentFile(),f.getName()+".tmp");
        try(FileOutputStream out=new FileOutputStream(tmp)){
            out.write(value.getBytes(StandardCharsets.UTF_8));out.getFD().sync();
        }
        Files.move(tmp.toPath(),f.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
    }
    static String read(File f)throws IOException{return new String(Files.readAllBytes(f.toPath()),StandardCharsets.UTF_8);}
    static JSONObject obj(File f)throws Exception{return new JSONObject(read(f));}
    static void save(File f,JSONObject data)throws Exception{write(f,data.toString(2));}
    static File[] dirs(File root){
        File[] fs=root.listFiles(File::isDirectory);if(fs==null)return new File[0];
        Arrays.sort(fs,Comparator.comparing(File::getName));return fs;
    }
    static long size(File f){
        if(!f.isDirectory())return f.length();long n=0;File[] fs=f.listFiles();
        if(fs!=null)for(File child:fs)n+=size(child);return n;
    }
    static String bytes(long n){return String.format(Locale.US,"%.1f MB",n/1048576.0);}
    static String date(long t){return new SimpleDateFormat("MM-dd HH:mm:ss",Locale.CHINA).format(new Date(t));}
    static void remove(File f)throws IOException{
        if(f.isDirectory()){File[] fs=f.listFiles();if(fs==null)throw new IOException("目录不可读");for(File child:fs)remove(child);}
        Files.deleteIfExists(f.toPath());
    }
    static File create(File root,String kind,String name)throws Exception{
        File f=dir(root,id());
        JSONObject meta=new JSONObject().put("id",f.getName()).put("name",name).put("created",System.currentTimeMillis());
        if(kind.equals("road")){
            meta.put("projectId",root.getParentFile().getName()).put("mask",Route.DEFAULT_MASK).put("cell",12)
              .put("quality","FHD").put("fps",30).put("vibrate",true).put("waived",new JSONArray());
            dir(f,"sessions");
        }else dir(f,"roads");
        save(new File(f,kind+".json"),meta);return f;
    }
    static JSONObject road(File road)throws Exception{return obj(new File(road,"road.json"));}
    static File[] takes(File road){return dirs(new File(road,"sessions"));}
    static Set<String> waivers(JSONObject settings){
        Set<String> out=new HashSet<>();JSONArray a=settings.optJSONArray("waived");
        if(a!=null)for(int i=0;i<a.length();i++)out.add(a.optString(i));return out;
    }
    static Route route(File road)throws Exception{
        File f=new File(road,"reference.json");return f.exists()?Route.read(obj(f)):null;
    }
    static ArrayList<Route.Fix> track(File take)throws IOException {
        ArrayList<Route.Fix> fixes=new ArrayList<>();File gps=new File(take,"gps.csv");
        if(gps.isFile())try(BufferedReader in=Files.newBufferedReader(gps.toPath())){
            in.readLine();String line;
            while((line=in.readLine())!=null){
                try{
                    String[] p=line.split(",",-1);
                    if(p.length>=7&&p[6].equals("gps"))fixes.add(new Route.Fix(Long.parseLong(p[0]),
                       Sample.d(p,2),Sample.d(p,3),Sample.d(p,4),Sample.d(p,5)));
                }catch(RuntimeException ignored){/* an interrupted last row cannot create a location */}
            }
        }
        return fixes;
    }
    static Route lock(File road,File take,int step)throws Exception{
        Route r=Route.build(take.getName(),track(take),step);
        if(r!=null)save(new File(road,"reference.json"),r.json());
        return r;
    }
    static final class Review {
        Coverage c;
        int previous,solved,lost,activeTakes,broken;
        String comparison="";
        JSONArray history=new JSONArray();
    }
    static boolean usable(File take,JSONObject j){
        return j.optBoolean("readable") && new File(take,"video.mp4").length()>0 && j.optLong("frames")>0;
    }
    static Set<String> passed(Coverage c){
        Set<String> set=new HashSet<>();
        for(Coverage.Cell[] row:c.cells)for(Coverage.Cell cell:row)
            if(cell!=null&&cell.state()==Coverage.PASS)set.add(cell.id);
        return set;
    }
    static Review review(File road,boolean persist)throws Exception{
        Review data=new Review();JSONObject j=road(road);
        Route route=route(road);Set<String> waived=waivers(j);
        Coverage c=new Coverage(route,j.getInt("mask"),waived);data.c=c;
        Set<String> before=new HashSet<>();StringBuilder timeline=new StringBuilder();
        for(File take:takes(road)){
            File meta=new File(take,"session.json");if(!meta.isFile()){data.broken++;continue;}
            JSONObject session=obj(meta);
            String name=session.optString("name",take.getName());
            timeline.append("\n- ").append(name).append(" · ").append(session.optString("status")).append(" · ").append(take.getName());
            if(!usable(take,session)){data.broken++;continue;}
            data.activeTakes++;before=passed(c);
            File samples=new File(take,"quality_samples.csv");
            int startCount=c.total;
            if(samples.isFile())try(BufferedReader reader=Files.newBufferedReader(samples.toPath())){
                reader.readLine();String row;
                while((row=reader.readLine())!=null){
                    try{c.place(Sample.parse(take.getName(),row));}catch(RuntimeException e){c.invalidRows++;}
                }
            }
            if(c.total==startCount){
                Sample unknown=new Sample();unknown.session=take.getName();c.notPlaced.put(unknown.session,unknown);
            }
            Set<String> after=passed(c),added=new TreeSet<>(after),lost=new TreeSet<>(before);
            added.removeAll(before);lost.removeAll(after);
            data.previous=before.size();data.solved=added.size();data.lost=lost.size();
            data.history.put(new JSONObject().put("session",take.getName()).put("previous",before.size())
                .put("now",after.size()).put("added",new JSONArray(added)).put("lost",new JSONArray(lost))
                .put("target",session.optString("target")).put("samplesAdded",c.total-startCount));
        }
        c.plan();
        if(data.activeTakes>1)data.comparison="最近一段有效录像前后　"+data.previous+" → "+c.counts[Coverage.PASS]+
            " 格　新增 "+data.solved+" 格";
        if(!persist)return data;
        if(j.optBoolean("free")){SpaceReport.save(road);return data;}
        StringBuilder md=new StringBuilder("# "+j.optString("name")+" · 沿途采集\n\n").append(c.summary())
          .append("\n\n").append(data.comparison).append("\n\n固定方向为参考首遍起点至终点。仅统计有质量和位移证据的道路方向格，无法推断物体表面可见性或重建成功率。")
          .append("\n\n取样 ").append(c.total).append("，未定位或偏离 ").append(c.offRoad)
          .append("，路口歧义 ").append(c.ambiguous).append("，朝向不确定 ").append(c.noHeading)
          .append("，无效数据行 ").append(c.invalidRows).append("，不可用批次 ").append(data.broken)
          .append("。\n\n## 补拍\n");
        for(Coverage.Task t:c.tasks)md.append("\n- ").append(t.title).append("　").append(t.why).append("。")
             .append(Coverage.ACTION[t.state]).append(t.ref==null?"":" 参考 "+t.ref.session+" 约 "+t.ref.time());
        JSONArray requests=c.open();
        for(Sample s:c.notPlaced.values()){
            String id="review-"+s.session;
            if(waived.contains(id))continue;
            md.append("\n- 核对 ").append(s.session).append(" 约 ").append(s.time()).append(" 起的定位、路口与手工标记。");
            requests.put(new JSONObject().put("taskId",id).put("state","时间复核").put("reference",s.ref())
              .put("reason","未能可靠定位，或该片段无画质采样").put("action",Coverage.ACTION[Coverage.UNKNOWN]));
        }
        md.append("\n\n## 采集记录\n").append(timeline).append("\n\n## 各方向证据\n");
        if(route!=null)for(Coverage.Cell[] row:c.cells)for(Coverage.Cell cell:row)if(cell!=null)
            md.append("\n- ").append(route.interval(cell.i,cell.i)).append(" ").append(Route.DIR[cell.d])
              .append(" · ").append(cell.reason()).append(" · 有效 ").append(cell.effective).append(" 帧");
        save(new File(road,"coverage.json"),c.json().put("history",data.history).put("roadId",road.getName()));
        save(new File(road,"reshoot_tasks.json"),new JSONObject().put("roadId",road.getName()).put("open",requests)
            .put("waived",new JSONArray(waived)).put("algorithm",Coverage.VERSION));
        write(new File(road,"report.md"),md.toString()+"\n");
        write(new File(road,"rules.json"),rules().toString(2));
        return data;
    }
    static JSONObject rules()throws JSONException{
        return new JSONObject().put("algorithm",Coverage.VERSION).put("maxAccuracyM",Route.MAX_ERROR)
           .put("maxAgeS",Route.MAX_AGE).put("maxHeadingErrorDeg",Route.MAX_HEADING_ERROR)
           .put("maxSpeedMps",Vision.MAX_SPEED).put("maxTurnDps",Vision.MAX_TURN)
           .put("darkFractionMax",Vision.CLIP_DARK).put("lightFractionMax",Vision.CLIP_LIGHT)
           .put("minContrast",Vision.MIN_TEXTURE).put("laplacian","max(min(15,6+.18*contrast),min(30,.43*recent))")
           .put("minMatches",Vision.MIN_MATCH).put("minZones",Vision.MIN_ZONES)
           .put("distinct","ds >= max(3m,1.4*max(error)), speed >= 0.35 m/s, motion >=1.5 px; dHash delta >=4")
           .put("time","elapsed_ns=elapsedRealtimeNanos, take_ms from Start callback, image_ns separate, PTS in video_frames.csv, no proven offset")
           .put("coordinates","WGS84 degrees, local spherical east/north m, clockwise from true north; sensor XYZ Android; quaternion xyzw; gyro rad/s; accel m/s^2")
           .put("missing","NaN/empty = unknown. Preview JPEGs are not decoded video frames.");
    }
}
