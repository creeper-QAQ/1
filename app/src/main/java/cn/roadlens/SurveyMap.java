package cn.roadlens;

import org.json.*;
import java.io.*;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static java.lang.Math.*;

/** The imported base stays fixed so a changed vertex order cannot silently re-label old photos. */
final class SurveyMap {
    final Campus map;
    final File road;
    final boolean imported;
    Fence fence;
    final ArrayList<Campus.V> border=new ArrayList<>();
    Set<Campus.Edge> allowed;
    boolean ready(){return imported||fence!=null;}
    String fenceInfo(){
        if(fence==null)return "";
        if(allowed==null)return fence.name+" · 进出提醒";
        if(map.roads.isEmpty())return fence.name+" · 尚无步道";
        if(allowed.isEmpty())return "围栏内没有完整路段，建议补画步道";
        return "围栏内可规划 "+allowed.size()+" / "+map.roads.size()+" 段"+
            (plan!=null&&!plan.via.isEmpty()&&plan.via.get(0).i!=start?" · 起点已移至围栏内":"");
    }
    void boundary(Fence f)throws Exception{
        fence=f;allowed=null;border.clear();if(f==null)return;
        for(double[] p:f.ring){
            if(!map.anchored){map.lon=p[0];map.lat=p[1];map.anchored=true;}
            Campus.V pt=map.point(p[1],p[0]);border.add(pt);
            map.minX=min(map.minX,pt.x);map.maxX=max(map.maxX,pt.x);
            map.minY=min(map.minY,pt.y);map.maxY=max(map.maxY,pt.y);
        }
        if(f.restrict){
            allowed=new HashSet<>();
            for(Campus.Edge e:map.roads)if(f.allows(map,e))allowed.add(e);
        }
    }
    final Set<String> confirmed=new HashSet<>();
    final Map<Campus.Edge,LinkedHashSet<String>> tasks=new HashMap<>();
    final ArrayList<Campus.V> trace=new ArrayList<>();
    Corridor corridor;
    String corridorWarning="";
    Campus.Plan plan;
    boolean fill;
    int start;
    int unmatched;
    String target="";
    SurveyMap(File road,Campus m,boolean imported){this.road=road;map=m;this.imported=imported;}
    static File base(File road){return new File(road.getParentFile().getParentFile(),"campus.geojson");}
    static void install(File road,InputStream stream)throws Exception{
        if(base(road).exists())throw new IOException("当前项目已绑定底图。为保留立面编号，更换底图请新建项目");
        if(stream==null)throw new IOException("无法打开文件");
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] buf=new byte[16384];int n;
        while((n=stream.read(buf))!=-1){if(out.size()+n>4*1024*1024)throw new IOException("地图请拆分到 4 MB 内");out.write(buf,0,n);}
        String data=new String(out.toByteArray(),StandardCharsets.UTF_8).trim();
        if(data.startsWith("\ufeff"))data=data.substring(1);
        FenceFile.check(Campus.parse(new JSONObject(data)),FenceFile.load(road));
        Archive.write(base(road),data);
        File f=new File(road,"itinerary.json");
        if(f.exists())Archive.write(f,"{}");
    }
    static File heights(File road){return new File(base(road).getParentFile(),"heights.json");}
    static Campus model(File road)throws Exception{
        if(!base(road).exists())return new Campus();
        Campus m=Campus.parse(Archive.obj(base(road)));
        if(heights(road).isFile()){
            JSONObject cfg=Archive.obj(heights(road));
            for(Campus.Wall w:m.walls){
                double h=Campus.number(cfg,w.building,0,1,500);
                if(h>0){w.height=h;w.assumed=false;w.edited=true;}
            }
        }
        return m;
    }
    static void correct(File road,String id,double metres)throws Exception{
        File path=heights(road);JSONObject cfg=path.isFile()?Archive.obj(path):new JSONObject();
        if(metres==0)cfg.remove(id);
        else if(metres>=1&&metres<=500)cfg.put(id,metres);
        else throw new IOException("请输入 1–500 米或用 0 还原");
        Archive.save(path,cfg);
    }
    static SurveyMap open(File road,Coverage c)throws Exception{
        boolean imported=base(road).exists();
        Campus m=model(road);
        if(m.roads.isEmpty()&&c.route!=null){
            Route r=c.route;
            JSONArray line=new JSONArray();
            for(Route.Point pt:r.points)line.put(new JSONArray().put(r.lon+pt.x/Route.M/cos(toRadians(r.lat))).put(r.lat+pt.y/Route.M));
            m.line(line,"reference","首遍轨迹",new JSONObject());
        }
        SurveyMap data=new SurveyMap(road,m,imported);
        data.boundary(FenceFile.load(road));
        try{data.corridor=Corridor.read(road,m);}catch(Exception e){data.corridorWarning="虚拟墙路径变化，请重划";}
        File settings=new File(road,"itinerary.json");
        JSONObject cfg=settings.isFile()?Archive.obj(settings):new JSONObject();
        data.start=cfg.optInt("start",0);
        JSONArray previous=cfg.optJSONArray("steps");
        if(m.osm&&(previous==null||previous.length()==0)&&!cfg.optBoolean("osmStart",false))
            data.start=m.largestComponent(data.allowed);
        data.fill=cfg.optBoolean("fill",c.route!=null)||Archive.takes(road).length>cfg.optInt("takeCount",0);
        data.target=cfg.optString("target","");
        for(File other:Archive.dirs(road.getParentFile())){
            boolean here=other.equals(road);
            if(!here&&!imported)continue;
            for(File take:Archive.takes(other)){
                File meta=new File(take,"session.json"),samples=new File(take,"quality_samples.csv");
                if(!meta.exists()||!Archive.usable(take,Archive.obj(meta)))continue;
                File idx=new File(take,"references/index.json");
                if(idx.isFile()){
                    JSONArray j=Archive.obj(idx).optJSONArray("frames");
                    for(int i=0;j!=null&&i<j.length();i++){
                        JSONObject item=j.getJSONObject(i);
                        if(item.optString("state").equals("confirmed")&&m.byId.containsKey(item.optString("face"))
                            &&new File(idx.getParentFile(),item.optString("file")).isFile())data.confirmed.add(item.optString("face"));
                    }
                }
                if(!samples.isFile()||!m.anchored)continue;
                try(BufferedReader r=Files.newBufferedReader(samples.toPath())){
                    r.readLine();String line;Route.Fix last=null;
                    while((line=r.readLine())!=null){
                        Sample s;
                        try{s=Sample.parse(take.getName(),line);}catch(Exception ignore){continue;}
                        if(!s.located())continue;
                        if(last!=null&&Route.distance(last,s.fix)>max(8,(s.fix.ns-last.ns)/1e9*3+max(last.accuracy,s.fix.accuracy)))continue;
                        if(last==null||s.fix.ns>last.ns){
                            if(here)data.trace.add(m.point(s.fix.lat,s.fix.lon));
                            last=s.fix;
                        }
                        m.observe(s,true);
                        if(here&&data.corridor!=null)data.corridor.hit(s,true);
                    }
                }
            }
            Coverage cov=here?c:Archive.review(other,false).c;
            if(cov.route!=null)for(Campus.Edge e:m.roads){
                for(double t:new double[]{.18,.5,.82}){
                    Route.Projection p=cov.route.project(new Route.Fix(1,m.lat+(e.a.y+(e.b.y-e.a.y)*t)/Route.M,
                        m.lon+(e.a.x+(e.b.x-e.a.x)*t)/Route.M/cos(toRadians(m.lat)),1,1));
                    if(p==null||p.ambiguous)continue;
                    for(Coverage.Task task:cov.tasks)if(task.first<=p.index&&task.last>=p.index){
                        e.missing=true;
                        data.tasks.computeIfAbsent(e,k->new LinkedHashSet<>()).add(task.title);
                    }
                }
            }
        }
        if(data.corridor!=null){
            for(Corridor.Panel p:data.corridor.panels){
                int row=p.weak();
                if(row>=0)data.tasks.computeIfAbsent(p.section,k->new LinkedHashSet<>()).add("虚拟墙 "+p.label()+Corridor.LEVEL[row]);
            }
        }
        data.compute();return data;
    }
    Campus.Edge vantage(Campus.Wall w){
        double best=Double.POSITIVE_INFINITY;Campus.Edge choice=null;
        double x=(w.a.x+w.b.x)/2,y=(w.a.y+w.b.y)/2;
        for(Campus.Edge e:map.roads){
            if(allowed!=null&&!allowed.contains(e))continue;
            double a=(e.a.x+e.b.x)/2,b=(e.a.y+e.b.y)/2,d=hypot(a-x,b-y);
            if(d<4||d>110)continue;
            double az=Route.angle(x-a,y-b);
            double cosView=cos(toRadians(az+180-w.normal));if(cosView<.45)continue;
            double score=abs(d-max(12,w.len))+(1-cosView)*25;
            double pitch=toDegrees(atan2((w.base(.5)+w.top())*.5-map.ground(a,b)-WorldLens.EYE,d));
            if(score<best&&map.ray(a,b,az,map.terrain==null?0:pitch,null)==w){choice=e;best=score;}
        }
        return choice;
    }
    void compute(){
        for(Campus.Edge e:map.roads)e.missing=tasks.containsKey(e);
        unmatched=0;
        Set<Campus.Edge> only=fill&&!target.isEmpty()?new HashSet<>():null;
        if(fill)for(Campus.Wall w:map.walls){
            if(confirmed.contains(w.id)&&only==null||!target.isEmpty()&&!target.equals(w.id))continue;
            if(target.isEmpty()&&map.walls.size()*(long)map.roads.size()>150000){unmatched++;continue;}
            Campus.Edge e=vantage(w);
            if(e!=null){e.missing=true;if(only!=null)only.add(e);}else unmatched++;
        }
        plan=map.plan(start,fill,only,allowed);
    }
    void save()throws Exception{
        JSONArray stops=new JSONArray();
        for(int i=0;i<plan.route.size();i++){
            Campus.Edge e=plan.route.get(i);stops.put(new JSONObject().put("edge",e.id).put("from",plan.via.get(i).xy())
                .put("to",plan.via.get(i+1).xy()).put("observedBins",Integer.bitCount(e.clear)).put("walkedBins",Integer.bitCount(e.walked))
                .put("directionTasks",new JSONArray(tasks.getOrDefault(e,new LinkedHashSet<>()))));
        }
        Archive.save(new File(road,"itinerary.json"),new JSONObject().put("start",start).put("fill",fill)
            .put("osmStart",map.osm).put("fenceRestricted",allowed!=null).put("eligibleSegments",allowed==null?map.roads.size():allowed.size())
            .put("target",target).put("takeCount",Archive.takes(road).length).put("unreachable",plan.unreachable).put("steps",stops).put("metres",plan.metres));
        Archive.save(new File(road,"virtual_walls.json"),corridor==null?new JSONObject().put("enabled",false):corridor.json());
        if(map.anchored)Archive.save(new File(road,"scene.json"),map.scene().put("confirmedReferenceFaces",new JSONArray(confirmed))
           .put("roadSource",imported&&map.roads.stream().noneMatch(e->e.id.startsWith("road/reference/"))?"map":"firstWalk"));
    }
    String steps(){
        StringBuilder b=new StringBuilder();String previous="";
        for(int i=0;i<plan.route.size();i++){
            Campus.Edge e=plan.route.get(i);Campus.V a=plan.via.get(i),v=plan.via.get(i+1);
            String d=new String[]{"北","东北","东","东南","南","西南","西","西北"}[Route.sector(Route.angle(v.x-a.x,v.y-a.y),0)];
            String text=e.name+" 向"+d;
            if(!previous.equals(text)||tasks.containsKey(e))b.append("\n").append(i+1).append("  ").append(text);
            if(tasks.containsKey(e))b.append(" · ").append(String.join(" / ",tasks.get(e)));
            previous=text;
        }
        return b.toString();
    }
}
