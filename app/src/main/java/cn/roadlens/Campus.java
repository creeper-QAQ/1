package cn.roadlens;

import java.io.*;
import java.util.*;
import org.json.*;
import static java.lang.Math.*;

/** Small, immutable WGS84 survey. One coordinate origin for the map and desktop meshes. */
final class Campus {
    static final class V {
        final int i; final double x,y;
        final ArrayList<Edge> edges=new ArrayList<>();
        V(int i,double x,double y){this.i=i;this.x=x;this.y=y;}
        double dist(V b){return hypot(x-b.x,y-b.y);}
        JSONArray xy(){return new JSONArray().put((Object)x).put((Object)y);}
    }
    static class Edge {
        final V a,b;
        final double len;
        final String id,name;
        double width;
        int walked,clear;
        boolean missing;
        Edge(V a,V b,String id,String name){
            this.a=a;this.b=b;this.id=id;this.name=name;len=a.dist(b);
        }
        V other(V v){return a==v?b:a;}
        double frac(V p){return min(1,max(0,((p.x-a.x)*(b.x-a.x)+(p.y-a.y)*(b.y-a.y))/(len*len)));}
        double dist(V p){double t=frac(p);return hypot(a.x+t*(b.x-a.x)-p.x,a.y+t*(b.y-a.y)-p.y);}
        boolean covered(){return Integer.bitCount(clear)>=3;}
        boolean needed(){return !covered()||missing;}
    }
    static final class Wall extends Edge {
        final String building; double height,baseA,baseB,deck; boolean assumed,edited,levels; final boolean ccw;
        double top(){return deck+height;}
        double base(double u){return baseA+(baseB-baseA)*u;}
        String heightSource(){return edited?"manual":!assumed?"map":levels?"levels":"default";}
        final double normal;
        Wall(V a,V b,String building,String name,int i,double h,boolean guess,boolean ccw){
            super(a,b,building+"/F"+(i+1),name);this.building=building;this.height=h;this.assumed=guess;this.ccw=ccw;
            normal=Route.wrap(Route.angle(b.x-a.x,b.y-a.y)+(ccw?90:-90));
        }
        String label(){return name+" · "+id.substring(id.lastIndexOf('/')+1)+" "+new String[]{"北","东北","东","东南","南","西南","西","西北"}[Route.sector(normal,0)]+"面";}
    }
    static final class Area {
        final String id,name; String cover="";final ArrayList<V> ring;
        Area(String id,String name,ArrayList<V> ring){this.id=id;this.name=name;this.ring=ring;}
        boolean contains(double x,double y){
            boolean hit=false;
            for(int i=1;i<ring.size();i++){
                V a=ring.get(i-1),b=ring.get(i);
                if((a.y>y)!=(b.y>y)&&x<(b.x-a.x)*(y-a.y)/(b.y-a.y)+a.x)hit=!hit;
            }
            return hit;
        }
    }
    final ArrayList<Area> areas=new ArrayList<>();
    static final class Hit {
        Wall center; double distance;
        final LinkedHashSet<Wall> options=new LinkedHashSet<>();
        boolean stable;
        String label(){return center==null?"立面待确认":(stable?"候选 ":"多解 ")+center.label();}
    }
    static final class Plan {
        final ArrayList<V> via=new ArrayList<>();
        final ArrayList<Edge> route=new ArrayList<>();
        double metres;int unreachable,goals;
        void step(Edge e){V last=via.get(via.size()-1);via.add(e.other(last));route.add(e);metres+=e.len;}
        String summary(){return goals+" 段任务 · 沿图约 "+round(metres)+" 米"+(unreachable>0?" · 另有 "+unreachable+" 段不连通，需换起点":"");}
    }
    final ArrayList<V> nodes=new ArrayList<>();
    final ArrayList<Edge> roads=new ArrayList<>();
    final ArrayList<Wall> walls=new ArrayList<>();
    final LinkedHashMap<String,Wall> byId=new LinkedHashMap<>();
    final HashMap<String,V> unique=new HashMap<>();
    final HashSet<String> pairs=new HashSet<>(),objects=new HashSet<>();
    final JSONArray assets=new JSONArray();
    double lat,lon; boolean anchored;int skipped;
    double minX=Double.POSITIVE_INFINITY,minY=minX,maxX=-minX,maxY=-minX;
    Relief terrain;
    boolean osm;
    double ground(double x,double y){return terrain==null?0:terrain.height(x,y);}
    double ground(V v){return ground(v.x,v.y);}
    void attach(Relief relief)throws Exception{
        relief.bind(this);terrain=relief;
        Map<String,Double> highest=new HashMap<>();
        for(Wall w:walls){
            w.baseA=ground(w.a);w.baseB=ground(w.b);
            highest.put(w.building,max(highest.getOrDefault(w.building,0d),max(w.baseA,w.baseB)));
        }
        for(Wall w:walls)w.deck=highest.get(w.building);
    }
    V point(double lat,double lon){
        return new V(-1,(lon-this.lon)*Route.M*cos(toRadians(this.lat)),(lat-this.lat)*Route.M);
    }
    V read(JSONArray p)throws Exception {
        double x=p.getDouble(0),y=p.getDouble(1);
        if(!(abs(y)<86&&abs(x)<=180))throw new IOException("需要 WGS84 经度、纬度");
        if(!anchored){lat=y;lon=x;anchored=true;}
        V v=point(y,x);
        if(abs(v.x)>25000||abs(v.y)>25000)throw new IOException("范围超过 25 千米，请检查坐标或分区");
        minX=min(minX,v.x);minY=min(minY,v.y);maxX=max(maxX,v.x);maxY=max(maxY,v.y);
        return v;
    }
    V node(V p){
        String k=round(p.x*100)+","+round(p.y*100);
        if(!unique.containsKey(k)){V n=new V(nodes.size(),p.x,p.y);nodes.add(n);unique.put(k,n);}
        return unique.get(k);
    }
    static double number(JSONObject p,String key,double d,double low,double high){
        double n=p.optDouble(key,d);return n>=low&&n<=high?n:d;
    }
    private V mid(V a,V b,int j,int n){
        V v=new V(nodes.size(),a.x+(b.x-a.x)*j/n,a.y+(b.y-a.y)*j/n);
        nodes.add(v);return v;
    }
    void line(JSONArray list,String id,String name,JSONObject props)throws Exception{
        V prev=null;int count=0;
        for(int i=0;i<list.length();i++){
            V b=node(read(list.getJSONArray(i)));
            if(prev!=null&&prev!=b){
                V a=prev;int n=(int)ceil(a.dist(b)/20);
                for(int j=1;j<=n;j++){
                    V v=j==n?b:mid(a,b,j,n);
                    String key=min(prev.i,v.i)+":"+max(prev.i,v.i);
                    if(prev!=v&&pairs.add(key)){
                        Edge e=new Edge(prev,v,"road/"+id+"/"+(++count),name);
                        e.width=number(props,"width",3,.4,25);roads.add(e);prev.edges.add(e);v.edges.add(e);
                        if(roads.size()>4500)throw new IOException("请把路网分到 4500 个小段以内");
                    }
                    prev=v;
                }
            }
            prev=b;
        }
    }
    void polygon(JSONArray rings,String id,String name,JSONObject p)throws Exception{
        if(rings.length()!=1)throw new IOException(id+" 有内院，请先拆为无孔多边形");
        JSONArray ring=rings.getJSONArray(0);
        ArrayList<V> vs=new ArrayList<>();double area=0;
        for(int i=0;i<ring.length();i++){
            V v=read(ring.getJSONArray(i));vs.add(v);
            if(i>0){V a=vs.get(i-1);area+=a.x*v.y-a.y*v.x;if(a.dist(v)<.05)throw new IOException("相邻顶点重复 "+id);}
        }
        ArrayList<double[]> planar=new ArrayList<>();
        for(int i=0;i+1<vs.size();i++)planar.add(new double[]{vs.get(i).x,vs.get(i).y});
        if(!GeoSheet.simple(planar))throw new IOException("轮廓交叉、过密或无效 "+id);
        if(vs.size()<4||vs.get(0).dist(vs.get(vs.size()-1))>.01||abs(area)<1)throw new IOException("轮廓无效或未闭合 "+id);
        if("ground".equals(p.optString("surface"))||p.has("leisure")&&!p.has("building")||
            p.has("landuse")&&!p.has("building")||"water".equals(p.optString("natural"))){
            Area areaShape=new Area(id,name,vs);areaShape.cover=p.optString("landCover");areas.add(areaShape);return;
        }
        double h=number(p,"height",-1,1,500);boolean assumed=h<0;
        if(assumed)h=number(p,"building:levels",3,1,120)*3.2;
        for(int i=0;i<vs.size()-1;i++){
            Wall w=new Wall(vs.get(i),vs.get(i+1),id,name,i,h,assumed,area>0);
            w.levels=number(p,"building:levels",0,1,120)>0;
            if(byId.put(w.id,w)!=null)throw new IOException("立面 ID 冲突 "+w.id);
            walls.add(w);if(walls.size()>6000)throw new IOException("请将地图分到 6000 面以内");
        }
    }
    static Campus parse(JSONObject input)throws Exception{
        Campus c=new Campus();
        if(input.has("crs")||!input.optString("type").equals("FeatureCollection"))throw new IOException("请先转换成 WGS84 GeoJSON FeatureCollection，去掉 crs");
        JSONArray fs=input.getJSONArray("features");
        for(int i=0;i<fs.length();i++){
            JSONObject f=fs.getJSONObject(i),p=f.optJSONObject("properties"),g=f.optJSONObject("geometry");
            if(p==null)p=new JSONObject();
            if(g==null){c.skipped++;continue;}
            String kind=g.optString("type");
            String id=f.optString("id",p.optString("id","")).trim();
            String name=p.optString("name",id.isEmpty()?"路段 "+(i+1):id);
            boolean road=kind.endsWith("LineString");
            if(road&&(p.optString("access").matches("no|private")||p.optString("foot").equals("no")||
                p.optString("highway").matches("motorway.*|trunk.*|construction|proposed")||p.optBoolean("oneway:foot",false)||
                p.optString("oneway:foot").matches("yes|1|-1"))){c.skipped++;continue;}
            if(!road&&!kind.endsWith("Polygon")&&!kind.equals("Point")){c.skipped++;continue;}
            if(kind.equals("Point")&&!p.has("prototype")&&!p.optString("highway").equals("street_lamp")){c.skipped++;continue;}
            if(id.isEmpty()&&road)id="_line"+(i+1);
            if(id.isEmpty()||id.contains("/")||id.length()>120||!c.objects.add(id))throw new IOException("请给建筑和设施设置唯一、无 / 的 id。检查第 "+(i+1)+" 个要素");
            JSONArray coords=g.getJSONArray("coordinates");
            if(kind.equals("Point")){
                V v=c.read(coords);
                c.assets.put(new JSONObject().put("id",id).put("xy",v.xy()).put("prototype",p.optString("prototype","lamp"))
                    .put("yaw",number(p,"yaw",0,-360,360)).put("scale",number(p,"scale",1,.01,100)).put("source","map"));
                continue;
            }
            boolean multi=kind.startsWith("Multi");
            for(int k=0;k<(multi?coords.length():1);k++){
                String part=id+(multi?"#"+(k+1):"");JSONArray a=multi?coords.getJSONArray(k):coords;
                if(road)c.line(a,part,name,p);else c.polygon(a,part,name,p);
            }
        }
        c.osm=input.has("osmAttribution");
        if(input.has("roadlensTerrain"))c.attach(Relief.read(input.getJSONObject("roadlensTerrain")));
        if(c.terrain==null&&c.roads.isEmpty()&&c.walls.isEmpty()&&c.areas.isEmpty())throw new IOException("未读到可步行线或建筑多边形");
        return c;
    }
    V nearest(V p){
        V best=null;double d=Double.POSITIVE_INFINITY;
        for(V n:nodes)if(!n.edges.isEmpty()&&p.dist(n)<d){best=n;d=p.dist(n);}
        return best;
    }
    Wall ray(double x,double y,double az,double pitch,double[] dist){
        double dx=sin(toRadians(az)),dy=cos(toRadians(az)),best=160;Wall front=null;
        double eye=ground(x,y)+WorldLens.EYE,slope=tan(toRadians(pitch));
        if(terrain!=null)best=min(best,terrain.range(x,y,dx,dy,slope,best));
        for(Wall w:walls){
            double sx=w.b.x-w.a.x,sy=w.b.y-w.a.y,det=dx*sy-dy*sx;
            if(abs(det)<1e-7||((det<0)!=w.ccw))continue;
            double ax=w.a.x-x,ay=w.a.y-y,t=(ax*sy-ay*sx)/det,u=(ax*dy-ay*dx)/det;
            double z=eye+t*slope;
            if(t>1&&t<best&&u>=0&&u<=1&&z>=w.base(u)&&z<=w.top()){front=w;best=t;}
        }
        if(dist!=null)dist[0]=best;return front;
    }
    Hit match(Sample s){
        Hit h=new Hit();if(!s.located()||!s.headed()||walls.isEmpty())return h;
        V p=point(s.fix.lat,s.fix.lon);double[] d=new double[1];
        h.center=ray(p.x,p.y,s.az,s.pitch,d);h.distance=d[0];
        if(h.center!=null)h.options.add(h.center);
        h.stable=h.center!=null&&s.fix.accuracy<=5&&s.headingError<=10&&d[0]>2*s.fix.accuracy;
        double acc=s.fix.accuracy;
        for(int i=0;i<5;i++)for(int j=-1;j<=1;j++){
            Wall w=ray(p.x+(i==1?acc:i==2?-acc:0),p.y+(i==3?acc:i==4?-acc:0),
                s.az+j*max(2,s.headingError),s.pitch,null);
            if(w!=null)h.options.add(w);
            if(w!=h.center)h.stable=false;
        }
        return h;
    }
    Edge closest(V p,double tol){
        Edge e=null;double best=tol,second=Double.POSITIVE_INFINITY;
        for(Edge x:roads){double d=x.dist(p);if(d<best){second=e==null?second:best;best=d;e=x;}else second=min(d,second);}
        return e!=null&&second-best>min(2,tol*.35)?e:null;
    }
    void observe(Sample s,boolean usable){
        if(!s.located())return;
        V v=point(s.fix.lat,s.fix.lon);Edge e=closest(v,max(3,s.fix.accuracy+1));
        if(e==null)return;
        int bit=1<<min(3,(int)(4*e.frac(v)));e.walked|=bit;
        if(usable&&s.linked&&!s.repeat&&s.issue.isEmpty())e.clear|=bit;
    }
    // A clipped street can leave an isolated tip first in the OSM response.
    int largestComponent(Set<Edge> allowed){
        boolean[] seen=new boolean[nodes.size()];int start=0;double longest=0;
        ArrayDeque<V> queue=new ArrayDeque<>();
        for(V initial:nodes){
            if(seen[initial.i])continue;
            double length=0;seen[initial.i]=true;queue.add(initial);
            while(!queue.isEmpty()){
                V v=queue.remove();
                for(Edge e:v.edges){
                    if(allowed!=null&&!allowed.contains(e))continue;
                    if(v==e.a)length+=e.len;
                    V other=e.other(v);
                    if(!seen[other.i]){queue.add(other);seen[other.i]=true;}
                }
            }
            if(length>longest){longest=length;start=initial.i;}
        }
        return start;
    }
    // Greedy edge service. Travel to the nearest unfinished edge only via the graph.
    Plan plan(int from,boolean fill){return plan(from,fill,null);}
    Plan plan(int from,boolean fill,Set<Edge> only){return plan(from,fill,only,null);}
    Plan plan(int from,boolean fill,Set<Edge> only,Set<Edge> allowed){
        Plan p=new Plan();if(roads.isEmpty())return p;
        V start=from>=0&&from<nodes.size()&&!nodes.get(from).edges.isEmpty()?nodes.get(from):roads.get(0).a;
        if(allowed!=null){
            if(allowed.isEmpty())return p;
            V target=start;double shortest=Double.POSITIVE_INFINITY;
            for(Edge e:roads)if(allowed.contains(e)){
                if(e.a.dist(target)<shortest){start=e.a;shortest=e.a.dist(target);}
                if(e.b.dist(target)<shortest){start=e.b;shortest=e.b.dist(target);}
            }
        }
        p.via.add(start);
        HashSet<Edge> todo=new HashSet<>();for(Edge e:roads)if((allowed==null||allowed.contains(e))&&(only==null?(!fill||e.needed()):only.contains(e)))todo.add(e);
        while(!todo.isEmpty()){
            V here=p.via.get(p.via.size()-1);
            Edge next=null;
            for(Edge e:here.edges)if(todo.contains(e)){next=e;break;}
            if(next==null){
                double[] dist=new double[nodes.size()];Arrays.fill(dist,Double.POSITIVE_INFINITY);
                Edge[] prev=new Edge[nodes.size()];dist[here.i]=0;
                PriorityQueue<double[]> q=new PriorityQueue<>(Comparator.comparingDouble(a->a[0]));
                q.add(new double[]{0,here.i});V goal=null;
                while(!q.isEmpty()&&goal==null){
                    double[] x=q.remove();V v=nodes.get((int)x[1]);if(x[0]>dist[v.i])continue;
                    for(Edge e:v.edges){
                        if(allowed!=null&&!allowed.contains(e))continue;
                        if(todo.contains(e)){next=e;goal=v;break;}
                        V b=e.other(v);double d=x[0]+e.len;
                        if(d<dist[b.i]){dist[b.i]=d;prev[b.i]=e;q.add(new double[]{d,b.i});}
                    }
                }
                if(goal==null)break;
                ArrayDeque<Edge> link=new ArrayDeque<>();
                while(goal!=here){Edge e=prev[goal.i];link.addFirst(e);goal=e.other(goal);}
                for(Edge e:link)p.step(e);
            }
            p.step(next);todo.remove(next);p.goals++;
        }
        p.unreachable=todo.size();return p;
    }
    JSONObject scene()throws Exception {
        JSONArray wallsOut=new JSONArray(),lines=new JSONArray();
        for(Wall w:walls)wallsOut.put(new JSONObject().put("id",w.id).put("building",w.building).put("name",w.name)
            .put("a",w.a.xy()).put("b",w.b.xy()).put("height",w.height).put("assumedHeight",w.assumed).put("heightEdited",w.edited)
            .put("baseA",w.baseA).put("baseB",w.baseB).put("topZ",w.top()).put("heightSource",w.heightSource())
            .put("outward",w.normal).put("ccw",w.ccw));
        for(Edge e:roads)lines.put(new JSONObject().put("id",e.id).put("name",e.name).put("a",e.a.xy()).put("b",e.b.xy()).put("width",e.width).put("zA",ground(e.a)).put("zB",ground(e.b)));
        JSONArray regions=new JSONArray();
        for(Area area:areas){
            JSONArray r=new JSONArray(),z=new JSONArray();for(V pt:area.ring){r.put(pt.xy());z.put(ground(pt));}
            regions.put(new JSONObject().put("id",area.id).put("name",area.name).put("ring",r).put("groundZ",z).put("cover",area.cover));
        }
        JSONObject result=new JSONObject().put("version",terrain==null?1:2).put("areas",regions).put("originLonLat",new JSONArray().put(lon).put(lat)).put("units","east_north_m")
            .put("walls",wallsOut).put("roads",lines).put("assets",assets);
        if(osm)result.put("osmAttribution",District.CREDIT);
        if(terrain!=null)result.put("terrain",terrain.json().put("xy0",new JSONArray(new double[]{terrain.left,terrain.bottom}))
            .put("spacingXY",new JSONArray(new double[]{terrain.dx,terrain.dy})));
        return result;
    }
}
