package cn.roadlens;

import java.io.*;
import java.util.*;
import org.json.*;
import static java.lang.Math.*;

/** Two synthetic curtains aligned to a user-selected walk. These only measure aiming evidence. */
final class Corridor {
    static final int ROWS=3;
    static final class Bin {
        int n;double x,y,bearing;boolean varied;
        String first="",second="";
        void add(Campus.V v,Sample s){
            String id=s.session+"@"+s.ms;
            if(n++==0){x=v.x;y=v.y;bearing=s.az;first=id;}
            else if(!varied&&hypot(v.x-x,v.y-y)>=max(2.5,1.6*s.fix.accuracy)&&abs(Route.wrap(s.az-bearing+180)-180)>5){varied=true;second=id;}
        }
        int state(){return varied?2:n>0?1:0;}
    }
    static final class Panel {
        final Campus.Edge section;
        final boolean left;
        final Campus.V a,b;
        final int seq;
        final double offset;
        final Bin[] bins={new Bin(),new Bin(),new Bin()};
        Panel(Campus.Edge e,Campus.V from,boolean left,double offset,int index){
            section=e;this.left=left;this.offset=offset;seq=index;Campus.V to=e.other(from);
            double sign=(left?1:-1)*offset/e.len,dx=-(to.y-from.y)*sign,dy=(to.x-from.x)*sign;
            a=new Campus.V(-1,from.x+dx,from.y+dy);b=new Campus.V(-1,to.x+dx,to.y+dy);
        }
        String label(){return "第 "+(seq+1)+" 段"+(left?"左":"右")+"侧";}
        int weak(){for(int i:new int[]{1,0,2})if(!bins[i].varied)return i;return -1;}
    }
    final Campus map;
    final JSONObject config;
    final double height,eye;
    final ArrayList<Panel> panels=new ArrayList<>();
    int unknown;
    static final String[] LEVEL={"下部","中部","上部"};
    static JSONObject create(Campus m,int start,int end,double left,double right,double h,double eye)throws Exception{
        if(start<0||end<0||start==end||start>=m.nodes.size()||end>=m.nodes.size())throw new IOException("请点选不同的起点和终点");
        if(!(left>=3&&left<=80&&right>=3&&right<=80&&h>=3&&h<=65&&eye>=.5&&eye<=2.5))throw new IOException("侧距 3–80 米，高度 3–65 米，相机高 0.5–2.5 米");
        Campus.V a=m.nodes.get(start),b=m.nodes.get(end);
        double[] dist=new double[m.nodes.size()];Arrays.fill(dist,Double.POSITIVE_INFINITY);dist[start]=0;
        Campus.Edge[] prev=new Campus.Edge[dist.length];
        PriorityQueue<double[]> q=new PriorityQueue<>(Comparator.comparingDouble(x->x[0]));q.add(new double[]{0,start});
        while(!q.isEmpty()){
            double[] it=q.poll();Campus.V p=m.nodes.get((int)it[1]);
            if(p==b)break;
            if(it[0]>dist[p.i])continue;
            for(Campus.Edge e:p.edges){
                Campus.V v=e.other(p);double d=it[0]+e.len;
                if(d<dist[v.i]){dist[v.i]=d;prev[v.i]=e;q.add(new double[]{d,v.i});}
            }
        }
        if(prev[end]==null)throw new IOException("起终点不连通，未跨越图外区域");
        ArrayDeque<Campus.Edge> list=new ArrayDeque<>();Campus.V p=b;
        while(p!=a){Campus.Edge e=prev[p.i];list.addFirst(e);p=e.other(p);}
        if(list.size()>300)throw new IOException("请选择不超过 300 段的路线");
        JSONArray ids=new JSONArray();for(Campus.Edge e:list)ids.put(e.id);
        return new JSONObject().put("enabled",true).put("start",start).put("end",end).put("edges",ids)
          .put("originLat",m.lat).put("originLon",m.lon).put("ax",a.x).put("ay",a.y).put("bx",b.x).put("by",b.y)
          .put("length",dist[end]).put("left",left).put("right",right).put("height",h).put("eye",eye);
    }
    Corridor(Campus m,JSONObject cfg)throws Exception{
        map=m;config=cfg;height=cfg.getDouble("height");eye=cfg.getDouble("eye");
        Campus.V from=m.nodes.get(cfg.getInt("start"));
        if(abs(cfg.getDouble("originLat")-m.lat)>1e-7||abs(cfg.getDouble("originLon")-m.lon)>1e-7||
           hypot(from.x-cfg.getDouble("ax"),from.y-cfg.getDouble("ay"))>.2)throw new IOException("参考线已变化，请重新划定两侧");
        JSONArray keys=cfg.getJSONArray("edges");
        for(int i=0;i<keys.length();i++){
            Campus.Edge chosen=null;
            for(Campus.Edge e:from.edges)if(e.id.equals(keys.getString(i))){chosen=e;break;}
            if(chosen==null)throw new IOException("路径已变化");
            panels.add(new Panel(chosen,from,true,cfg.getDouble("left"),i));
            panels.add(new Panel(chosen,from,false,cfg.getDouble("right"),i));from=chosen.other(from);
        }
        if(hypot(from.x-cfg.getDouble("bx"),from.y-cfg.getDouble("by"))>.2)throw new IOException("终点发生变化");
    }
    static File configFile(File road){return new File(road,"corridor.json");}
    static Corridor read(File road,Campus m)throws Exception{
        File file=configFile(road);if(!file.isFile())return null;
        JSONObject j=Archive.obj(file);return j.optBoolean("enabled")?new Corridor(m,j):null;
    }
    boolean reliable(Sample s){
        return s.located()&&s.headed()&&s.headingError<=14&&s.fix.accuracy<.65*min(panels.get(0).offset,panels.get(1).offset);
    }
    int hit(Sample s,boolean save){
        if(!reliable(s)){if(save)unknown++;return -1;}
        Campus.V v=map.point(s.fix.lat,s.fix.lon);
        double dx=sin(toRadians(s.az)),dy=cos(toRadians(s.az)),best=130;
        int index=-1;
        for(int i=0;i<panels.size();i++){
            Panel p=panels.get(i);
            if(p.section.dist(v)>max(10,p.offset*1.65))continue;
            double sx=p.b.x-p.a.x,sy=p.b.y-p.a.y,det=dx*sy-dy*sx;
            if(abs(det)<p.section.len*.45||(det<0)!=p.left)continue;
            double ax=p.a.x-v.x,ay=p.a.y-v.y,t=(ax*sy-ay*sx)/det,u=(ax*dy-ay*dx)/det;
            if(t<=s.fix.accuracy||t>=best||u<0||u>1)continue;
            double z=eye+t*tan(toRadians(s.pitch));if(z<0||z>=height)continue;
            index=i*ROWS+(int)(z*ROWS/height);best=t;
        }
        if(save&&index>=0&&s.issue.isEmpty()&&!s.repeat&&s.linked)panels.get(index/ROWS).bins[index%ROWS].add(v,s);
        return index;
    }
    String guide(Sample s){
        if(!reliable(s))return "虚拟墙 · 等待可信定位与朝向";
        int id=hit(s,false);
        if(id>=0){
            Panel p=panels.get(id/ROWS);Bin b=p.bins[id%ROWS];
            return p.label()+LEVEL[id%ROWS]+" · "+(b.varied?"已有多角度":b.n>0?"换位置补拍":"保持清晰，沿路慢走");
        }
        Campus.V v=map.point(s.fix.lat,s.fix.lon);Panel nearest=null;double best=40;
        for(Panel p:panels)if(p.weak()>=0&&p.section.dist(v)<best){nearest=p;best=p.section.dist(v);}
        return nearest==null?"虚拟墙 · 未对准":nearest.label()+LEVEL[nearest.weak()]+"待补";
    }
    String summary(){
        int clear=0,more=0;
        for(Panel p:panels)for(Bin b:p.bins){if(b.n>0)clear++;if(b.varied)more++;}
        return panels.size()*3+" 个目标格 · "+clear+" 格有画面 · "+more+" 格多角度";
    }
    JSONObject json()throws Exception{
        JSONArray rows=new JSONArray();
        for(Panel p:panels){
            JSONArray cells=new JSONArray();
            for(Bin b:p.bins)cells.put(new JSONObject().put("samples",b.n).put("state",b.state()).put("first",b.first).put("other",b.second));
            rows.put(new JSONObject().put("edge",p.section.id).put("index",p.seq).put("side",p.left?"left":"right")
             .put("a",p.a.xy()).put("b",p.b.xy()).put("lowToHigh",cells));
        }
        return new JSONObject().put("type","virtual_target_not_surface").put("layout",config).put("panels",rows).put("uncertainSamples",unknown);
    }
}
