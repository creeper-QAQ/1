package cn.roadlens;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import java.util.*;
import java.util.function.Consumer;
import static java.lang.Math.*;

/** Lightweight oblique preview. Use a separate north-up map for planning. */
final class WorldView extends View implements ReliefPainter.Project {
    final ReliefPainter terrain;
    final SurveyMap survey;
    final Campus m;
    final WorldIndex index;
    final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
    final float dp;
    final Map<String,List<Campus.Wall>> buildings=new LinkedHashMap<>();
    final ArrayList<Panel> panels=new ArrayList<>();
    final ScaleGestureDetector pinch;
    double angle=-.49,scale,zoom=1,ox,oy,cx,cy,cs,sn,maxH;
    float x0,y0;
    boolean moved;
    String selected="";
    Consumer<String> choose;
    static final class Panel {
        final String id;final Path path;
        Panel(String id,Path path){this.id=id;this.path=path;}
    }
    WorldView(Context ctx,SurveyMap survey,WorldIndex idx){
        super(ctx);this.survey=survey;m=survey.map;index=idx;
        dp=getResources().getDisplayMetrics().density;pen.setStrokeCap(Paint.Cap.ROUND);
        cx=(m.minX+m.maxX)/2;cy=(m.minY+m.maxY)/2;
        for(Campus.Wall w:m.walls){
            buildings.computeIfAbsent(w.building,k->new ArrayList<>()).add(w);maxH=max(w.height,maxH);
        }
        terrain=m.terrain==null?null:new ReliefPainter(m.terrain);
        if(terrain!=null)maxH+=m.terrain.high-m.terrain.low;
        setContentDescription("三维街区，点立面查看照片，双指缩放");
        pinch=new ScaleGestureDetector(ctx,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            @Override public boolean onScale(ScaleGestureDetector d){
                double old=zoom;zoom=min(64,max(.65,zoom*d.getScaleFactor()));
                double x=d.getFocusX()-getWidth()*.5,y=d.getFocusY()-getHeight()*.5;
                ox=x+(ox-x)*zoom/old;oy=y+(oy-y)*zoom/old;invalidate();return true;
            }
        });
    }
    void reset(){zoom=1;ox=oy=0;angle=-.49;invalidate();}
    double depth(Campus.V v){return (v.x-cx)*sn+(v.y-cy)*cs;}
    @Override public float sx(Campus.V v){return x(v);}
    @Override public float sy(Campus.V v,double z){return y(v,z);}
    float ground(Campus.V v){return y(v,m.ground(v));}
    float x(Campus.V v){return (float)(getWidth()*.5+ox+((v.x-cx)*cs-(v.y-cy)*sn)*scale);}
    float y(Campus.V v,double z){return (float)(getHeight()*.5+oy-(depth(v)*.59+(z-maxH*.5)*.8074)*scale);}
    void poly(Canvas c,Path p,int fill,int stroke,float width){
        p.close();pen.setColor(fill);pen.setStyle(Paint.Style.FILL);c.drawPath(p,pen);
        pen.setColor(stroke);pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(width*dp);c.drawPath(p,pen);pen.setStyle(Paint.Style.FILL);
    }
    void edge(Canvas c,Campus.Edge e,int color,float w){
        pen.setColor(color);pen.setStrokeWidth(w);c.drawLine(x(e.a),ground(e.a),x(e.b),ground(e.b),pen);
    }
    int tint(String id){
        WorldIndex.Target t=index.objects.get(id);
        return t==null?0xff54736f:!t.accepted.isEmpty()?0xff4ac796:!t.candidates.isEmpty()?0xffffb85e:0xff638783;
    }
    void building(Canvas c,List<Campus.Wall> group){
        Path roof=new Path();boolean first=true;
        for(Campus.Wall w:group){
            float x=x(w.a),r=x(w.b),y=y(w.a,w.top()),b=y(w.b,w.top());
            if(first){roof.moveTo(x,y);first=false;}else roof.lineTo(x,y);
            if((r-x)*(w.ccw?1:-1)<0)continue;
            Path face=new Path();face.moveTo(x,y);face.lineTo(r,b);face.lineTo(r,y(w.b,w.baseB));face.lineTo(x,y(w.a,w.baseA));
            boolean focus=w.id.equals(selected);
            int color=tint(w.id);if(color==0xff638783&&depth(w.b)<depth(w.a))color=0xff50736f;
            poly(c,face,color,focus?Color.WHITE:0xff254846,focus?2.1f:.6f);
            Bitmap bmap=index.objects.get(w.id).preview;
            if(bmap!=null&&abs(x-r)>2*dp){
                float width=bmap.getWidth(),height=bmap.getHeight();
                float[] dst=w.ccw?new float[]{x,y,r,b,r,y(w.b,w.baseB),x,y(w.a,w.baseA)}:new float[]{r,b,x,y,x,y(w.a,w.baseA),r,y(w.b,w.baseB)};
                Matrix mat=new Matrix();
                if(mat.setPolyToPoly(new float[]{0,0,width,0,width,height,0,height},0,dst,0,4)){
                    c.drawBitmap(bmap,mat,new Paint(Paint.FILTER_BITMAP_FLAG));
                    poly(c,face,Color.TRANSPARENT,focus?Color.WHITE:0xff59e2a9,focus?2:1);
                }
            }
            panels.add(new Panel(w.id,face));
        }
        boolean focus=selected.startsWith(group.get(0).building+"/");
        poly(c,roof,focus?0xffdbf3cb:0xffb3ccc3,focus?0xffefffe5:0xffddede5,.7f);
        panels.add(new Panel(group.get(0).id,roof));
    }
    @Override protected void onDraw(Canvas c){
        float w=getWidth(),h=getHeight();pen.setColor(0xff123532);c.drawRoundRect(0,0,w,h,14*dp,14*dp,pen);
        c.save();c.clipRect(4*dp,4*dp,w-4*dp,h-4*dp);panels.clear();
        cs=cos(angle);sn=sin(angle);double sx=max(10,m.maxX-m.minX),sy=max(10,m.maxY-m.minY);
        scale=zoom*min((w-32*dp)/(sx*abs(cs)+sy*abs(sn)),(h-38*dp)/((sx*abs(sn)+sy*abs(cs))*.59+maxH*.8074));
        if(terrain!=null)terrain.draw(c,this,false);
        if(!survey.border.isEmpty()){
            Path ring=new Path();boolean begin=true;
            for(Campus.V v:survey.border){if(begin){ring.moveTo(x(v),ground(v));begin=false;}else ring.lineTo(x(v),ground(v));}
            poly(c,ring,0x1855f0d9,0xff55f0d9,2);
        }
        for(Campus.Area a:m.areas){
            Path p=new Path();for(Campus.V v:a.ring)if(v==a.ring.get(0))p.moveTo(x(v),ground(v));else p.lineTo(x(v),ground(v));
            String id="area/"+a.id;poly(c,p,ReliefPainter.cover(a,tint(id)),id.equals(selected)?Color.WHITE:0xff85bda7,1.2f);panels.add(new Panel(id,p));
        }
        for(Campus.Edge e:m.roads)edge(c,e,e.walked!=0?0xff4695b6:0xff78968d,max(3*dp,(float)(scale*e.width)));
        for(Campus.Edge e:survey.plan.route)edge(c,e,0xffe1a24f,1.8f*dp);
        pen.setColor(0xff73dafd);
        for(int k=0;k<survey.trace.size();k+=1+survey.trace.size()/2000){
            Campus.V v=survey.trace.get(k);c.drawCircle(x(v),ground(v),dp*1.6f,pen);
        }
        for(int i=0;i<m.assets.length();i++){
            org.json.JSONArray a=m.assets.optJSONObject(i).optJSONArray("xy");
            Campus.V v=new Campus.V(-1,a.optDouble(0),a.optDouble(1));pen.setColor(0xffefdb8c);pen.setStrokeWidth(dp);
            c.drawLine(x(v),ground(v),x(v),y(v,m.ground(v)+4),pen);c.drawCircle(x(v),y(v,m.ground(v)+4),1.7f*dp,pen);
        }
        ArrayList<List<Campus.Wall>> order=new ArrayList<>(buildings.values());
        order.sort(Comparator.comparingDouble(g->{
            double total=0;for(Campus.Wall wall:g)total+=depth(wall.a);return -total/g.size();
        }));
        for(List<Campus.Wall> g:order)building(c,g);
        c.restore();
        pen.setColor(0xffc6e2d9);pen.setTextSize(dp*12);pen.setTypeface(Typeface.DEFAULT_BOLD);
        if(terrain!=null){
            String label=String.format(Locale.CHINA,"等高距 %.0f m",terrain.step);
            float width=pen.measureText(label);
            pen.setColor(0xe0102b28);c.drawRoundRect(8*dp,7*dp,width+24*dp,29*dp,8*dp,8*dp,pen);
            pen.setColor(0xffd6ecc5);c.drawText(label,16*dp,22*dp,pen);
        }
        c.drawText("N",w-26*dp,21*dp,pen);pen.setStrokeWidth(2*dp);
        c.drawLine(w-21*dp,34*dp,w-(21+(float)sn*12)*dp,(34-(float)cs*12)*dp,pen);
        double metres=pow(10,floor(log10(max(.001,95*dp/scale))));
        float len=(float)(metres*scale);
        c.drawLine(14*dp,h-16*dp,14*dp+len,h-16*dp,pen);c.drawText((metres>=1?""+round(metres):""+metres)+" m",20*dp+len,h-12*dp,pen);
    }
    @Override public boolean onTouchEvent(MotionEvent e){
        pinch.onTouchEvent(e);float x=e.getX(),y=e.getY();
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN:getParent().requestDisallowInterceptTouchEvent(true);moved=false;x0=x;y0=y;break;
            case MotionEvent.ACTION_POINTER_DOWN:moved=true;break;
            case MotionEvent.ACTION_POINTER_UP:int k=e.getActionIndex()==0?1:0;x0=e.getX(k);y0=e.getY(k);break;
            case MotionEvent.ACTION_MOVE:
                if(e.getPointerCount()==1&&(moved||hypot(x-x0,y-y0)>dp*5)){ox+=x-x0;oy+=y-y0;x0=x;y0=y;moved=true;invalidate();}break;
            case MotionEvent.ACTION_CANCEL:case MotionEvent.ACTION_UP:
                getParent().requestDisallowInterceptTouchEvent(false);
                if(e.getActionMasked()==MotionEvent.ACTION_UP&&!moved&&choose!=null){
                    Region clip=new Region(0,0,getWidth(),getHeight()),region=new Region();
                    for(int i=panels.size()-1;i>=0;i--){
                        Panel p=panels.get(i);region.setPath(p.path,clip);
                        if(region.contains((int)x,(int)y)){choose.accept(p.id);break;}
                    }
                }break;
        }
        return true;
    }
}
