package cn.roadlens;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import static java.lang.Math.*;

/** Offline north-up view. Touch a road to choose a start. */
final class CampusMap extends View implements ReliefPainter.Project {
    final boolean mini;
    ReliefPainter relief;
    boolean oblique;
    double centerZ;
    final BuildingOrder city=new BuildingOrder();
    static final class BuildingOrder extends java.util.ArrayList<java.util.List<Campus.Wall>> {
        void rebuild(Campus m){
            clear();if(m==null)return;
            java.util.Map<String,java.util.List<Campus.Wall>> b=new java.util.LinkedHashMap<>();
            for(Campus.Wall w:m.walls)b.computeIfAbsent(w.building,k->new java.util.ArrayList<>()).add(w);
            addAll(b.values());sort(java.util.Comparator.comparingDouble(g->-g.get(0).a.y));
        }
    }
    final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    final float d;
    final Path path=new Path();
    SurveyMap data;
    Campus.V position,center;
    Campus.Hit hit;
    double bearing=Double.NaN,scale=1,cx,cy,zoom=1,offX,offY;
    float prevX,prevY; boolean moved,overview;
    int next;
    final java.util.Set<String> visible=new java.util.LinkedHashSet<>();
    float fov=60;
    void viewCone(Sample s,int rotation,int width,int height,double focal){
        visible.clear();fov=60;
        if(position==null||data==null||!s.headed()||focal<=0||width<=0||height<=0)return;
        double[] basis=WorldLens.basis(s.device,rotation,s.declination);
        if(basis==null)return;
        fov=(float)toDegrees(2*atan(.5*width/focal));
        for(int i=-2;i<=2;i++)for(int j=-1;j<=1;j++){
            double[] ray=Parallax.ray(width*(.5+i*.21),height*(.5+j*.32),width,height,focal,basis);
            Campus.Wall w=data.map.ray(position.x,position.y,Route.angle(ray[0],ray[1]),toDegrees(asin(max(-1,min(1,ray[2])))),null);
            if(w!=null)visible.add(w.id);
        }
    }
    Runnable change;
    java.util.function.IntConsumer select;
    int selectedStart=-1,selectedEnd=-1;
    CampusMap(Context c,boolean mini){
        super(c);this.mini=mini;d=getResources().getDisplayMetrics().density;
        p.setStrokeCap(Paint.Cap.ROUND);setClickable(true);
        setContentDescription(mini?"小地图，轻触切换斜视与平面总览":"校园道路和候选立面，点选起点");
    }
    void set(SurveyMap data){
        this.data=data;next=0;
        city.rebuild(data==null?null:data.map);
        relief=mini&&data!=null&&data.map.terrain!=null?new ReliefPainter(data.map.terrain):null;
        invalidate();
    }
    void locate(Sample s,boolean video){
        if(data==null)return;
        Campus m=data.map;
        if(!m.anchored&&s.located()){m.lat=s.fix.lat;m.lon=s.fix.lon;m.anchored=true;m.minX=m.minY=-40;m.maxX=m.maxY=40;}
        position=s.located()&&m.anchored?m.point(s.fix.lat,s.fix.lon):null;
        bearing=s.headed()?s.az:Double.NaN;hit=m.match(s);
        if(position!=null&&video){
            if(data.trace.isEmpty()||position.dist(data.trace.get(data.trace.size()-1))>1)data.trace.add(position);
            if(next<data.plan.route.size()&&position.dist(data.plan.via.get(next+1))<max(3,s.fix.accuracy))next++;
        }
        invalidate();
    }
    String guidance(){
        if(data==null)return "";
        if(hit!=null&&hit.center!=null)return hit.label()+(visible.size()>1?" 等 "+visible.size()+" 面":"");
        if(!visible.isEmpty())return "画面候选 "+visible.size()+" 面";
        if(position!=null&&next<data.plan.route.size()){
            Campus.V v=data.plan.via.get(next+1),a=data.plan.via.get(next);
            if(data.plan.route.get(next).dist(position)>12)return "请核对起点与所在道路";
            return "第 "+(next+1)+" 段 · "+data.plan.route.get(next).name+" 约 "+round(position.dist(v))+" m";
        }
        return "";
    }
    float x(Campus.V v){return (float)(getWidth()*.5+(v.x-cx)*scale);}
    @Override public float sx(Campus.V v){return x(v);}
    @Override public float sy(Campus.V v,double z){
        return (float)(getHeight()*.5-((v.y-cy)*.76+(z-centerZ)*.65)*scale);
    }
    float y(Campus.V v){return oblique?sy(v,data.map.ground(v)):(float)(getHeight()*.5-(v.y-cy)*scale);}
    boolean active(Campus.Wall wall){return hit!=null&&hit.center==wall||visible.contains(wall.id)||wall.id.equals(data.target);}
    void blocks(Canvas c){
        for(java.util.List<Campus.Wall> group:city){
            float l=Float.POSITIVE_INFINITY,r=-l,t=l,b=-l;boolean focus=false;
            for(Campus.Wall wall:group){
                float a=x(wall.a);l=min(l,a);r=max(r,a);
                t=min(t,sy(wall.a,wall.top()));b=max(b,sy(wall.a,wall.baseA));focus|=active(wall);
            }
            if(l>getWidth()||r<0||t>getHeight()||b<0)continue;
            for(Campus.Wall wall:group){
                float a=x(wall.a),dX=x(wall.b);
                if((dX-a)*(wall.ccw?1:-1)<0)continue;
                path.rewind();path.moveTo(a,sy(wall.a,wall.top()));path.lineTo(dX,sy(wall.b,wall.top()));
                path.lineTo(dX,sy(wall.b,wall.baseB));path.lineTo(a,sy(wall.a,wall.baseA));path.close();
                p.setColor(active(wall)?0xfff2b743:data.confirmed.contains(wall.id)?0xff41ac83:wall.a.y<wall.b.y?0xff51706e:0xff74938d);
                c.drawPath(path,p);
            }
            path.rewind();boolean first=true;
            for(Campus.Wall wall:group){
                float a=x(wall.a),ty=sy(wall.a,wall.top());
                if(first){path.moveTo(a,ty);first=false;}else path.lineTo(a,ty);
            }
            path.close();p.setColor(focus?0xffffe899:0xffbdd4c8);c.drawPath(path,p);
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(.5f*d);p.setColor(0xff335753);c.drawPath(path,p);p.setStyle(Paint.Style.FILL);
        }
    }
    void dot(Canvas c,Campus.V v,float r,int color){p.setColor(color);c.drawCircle(x(v),y(v),r*d,p);}
    void line(Canvas c,Campus.V a,Campus.V b,int color,float width){
        p.setColor(color);p.setStrokeWidth(width*d);c.drawLine(x(a),y(a),x(b),y(b),p);
    }
    void label(Canvas c,String s,float x,float y,int color,int size){
        p.setColor(color);p.setTextAlign(Paint.Align.CENTER);p.setTextSize(size*d);p.setTypeface(Typeface.DEFAULT_BOLD);c.drawText(s,x,y,p);
    }
    @Override protected void onDraw(Canvas c){
        float w=getWidth(),h=getHeight();
        p.setColor(0xf21a3535);c.drawRoundRect(0,0,w,h,16*d,16*d,p);
        int saved=c.save();c.clipRect(5*d,5*d,w-5*d,h-5*d);
        if(data==null||!data.map.anchored){
            label(c,mini?"无底图":"导入道路或先录制一条轨迹",w/2,h/2,0xffc2dfdc,mini?11:15);c.restoreToCount(saved);return;
        }
        Campus m=data.map;
        double margin=(mini?22:56)*d;
        scale=min((w-margin)/max(10,m.maxX-m.minX),(h-margin)/max(10,m.maxY-m.minY))*zoom;
        cx=(m.minX+m.maxX)/2+offX;cy=(m.minY+m.maxY)/2+offY;
        if(mini&&position!=null&&!overview){scale=max(scale,w/110);cx=position.x;cy=position.y;}
        oblique=mini&&!overview&&(relief!=null||!city.isEmpty());
        centerZ=m.ground(cx,cy);
        if(oblique&&relief!=null)relief.draw(c,this,true);
        for(Campus.Area a:m.areas){
            path.reset();for(Campus.V v:a.ring)if(v==a.ring.get(0))path.moveTo(x(v),y(v));else path.lineTo(x(v),y(v));
            path.close();p.setColor(ReliefPainter.cover(a,0xff355f56));c.drawPath(path,p);
        }
        if(!oblique)for(Campus.Wall t:m.walls){
            boolean active=hit!=null&&hit.center==t||visible.contains(t.id)||t.id.equals(data.target);
            line(c,t.a,t.b,active?0xffffda67:data.confirmed.contains(t.id)?0xff64e6af:0xff8faaa7,active?4:mini?1:2);
            if(!mini&&t.id.endsWith("/F1"))label(c,t.name,(x(t.a)+x(t.b))*.5f,(y(t.a)+y(t.b))*.5f-6*d,0xffd9eded,11);
        }
        for(Campus.Edge e:m.roads)line(c,e.a,e.b,e.covered()?0xff29c999:e.walked!=0?0xff3b91cc:0xff506b70,mini?4:9);
        if(data.corridor!=null)for(Corridor.Panel panel:data.corridor.panels){
            line(c,panel.a,panel.b,panel.weak()<0?0xff66ffae:panel.left?0xffffac85:0xffbdadff,mini?1.4f:2.8f);
        }
        if(!data.border.isEmpty()){
            path.reset();boolean first=true;
            for(Campus.V v:data.border){if(first){path.moveTo(x(v),y(v));first=false;}else path.lineTo(x(v),y(v));}path.close();
            p.setColor(0x1655f0d9);c.drawPath(path,p);p.setStyle(Paint.Style.STROKE);p.setColor(0xff55f0d9);p.setStrokeWidth(2*d);
            c.drawPath(path,p);p.setStyle(Paint.Style.FILL);
        }
        if(oblique)blocks(c);
        if(!data.trace.isEmpty()){
            p.setColor(0xff8be0fa);
            int stride=1+data.trace.size()/2000;
            for(int j=0;j<data.trace.size();j+=stride)dot(c,data.trace.get(j),mini?1:1.7f,0xff8be0fa);
        }
        Campus.Plan plan=data.plan;
        for(int i=plan.route.size()-1;i>=0;i--){
            Campus.V a=plan.via.get(i),b=plan.via.get(i+1);
            boolean selected=next==i;
            line(c,a,b,selected?0xfffdfbba:0xffefa545,selected?3:1.5f);
            if(!mini&&a.dist(b)*scale>24*d||selected){
                c.save();c.translate((x(a)+x(b))/2,(y(a)+y(b))/2);c.rotate((float)toDegrees(atan2(y(b)-y(a),x(b)-x(a))));
                p.setColor(0xffffde7b);p.setStrokeWidth(1.7f*d);c.drawLine(-4*d,-4*d,2*d,0,p);c.drawLine(-4*d,4*d,2*d,0,p);c.restore();
            }
        }
        if(select!=null){
            if(selectedStart>=0){Campus.V v=m.nodes.get(selectedStart);dot(c,v,10,0xffa3ffbb);label(c,"起",x(v),y(v)+4*d,0xff123122,12);}
            if(selectedEnd>=0){Campus.V v=m.nodes.get(selectedEnd);dot(c,v,10,0xfff6b675);label(c,"终",x(v),y(v)+4*d,0xff123122,12);}
        }else if(!plan.via.isEmpty()){
            Campus.V start=plan.via.get(0);dot(c,start,mini?4:9,0xffffbe5a);
            if(!mini)label(c,"起",x(start),y(start)+4*d,0xff163329,11);
        }
        if(position!=null){
            float x=x(position),y=y(position);
            if(Double.isFinite(bearing)){
                p.setColor(0x6745bbff);float r=d*(mini?20:36);
                c.save();if(oblique)c.scale(1,.76f,x,y);
                c.drawArc(x-r,y-r,x+r,y+r,(float)bearing-90-fov*.5f,fov,true,p);c.restore();
            }
            dot(c,position,6,Color.WHITE);dot(c,position,4,0xff008fef);
        }
        if(oblique&&relief!=null){
            String height=position!=null&&m.terrain.inside(position.x,position.y)?
                "≈"+round(centerZ+m.terrain.low)+" m":"↕ "+round(m.terrain.high-m.terrain.low)+" m";
            p.setColor(0xe0102b28);c.drawRoundRect(6*d,h-23*d,66*d,h-5*d,5*d,5*d,p);
            label(c,height,36*d,h-10*d,0xffd4f2d8,10);
        }
        label(c,"N",w-14*d,19*d,Color.WHITE,11);
        c.restoreToCount(saved);
    }
    @Override public boolean onTouchEvent(MotionEvent e){
        float x=e.getX(),y=e.getY();
        if(e.getAction()==MotionEvent.ACTION_DOWN){prevX=x;prevY=y;moved=false;if(!mini)getParent().requestDisallowInterceptTouchEvent(true);}
        if(!mini&&e.getAction()==MotionEvent.ACTION_MOVE&&(moved||hypot(x-prevX,y-prevY)>6*d)){
            moved=true;offX-=(x-prevX)/scale;offY+=(y-prevY)/scale;prevX=x;prevY=y;invalidate();
        }
        if(e.getAction()==MotionEvent.ACTION_UP&&!moved){
            performClick();
            if(mini){overview=!overview;invalidate();}
            else if(data!=null){
                Campus.V v=data.map.nearest(new Campus.V(-1,cx+(x-getWidth()*.5)/scale,cy-(y-getHeight()*.5)/scale));
                if(v!=null&&hypot(x(v)-x,y(v)-y)<40*d){if(select!=null)select.accept(v.i);else{data.start=v.i;if(change!=null)change.run();}}
            }
        }
        return true;
    }
    @Override public boolean performClick(){super.performClick();return true;}
}
