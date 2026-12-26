package cn.roadlens;

import android.graphics.*;
import android.view.*;
import java.util.*;
import static java.lang.Math.*;

/** WGS84 vector overlay; layer changes never transform saved vertices. */
final class FenceMap extends View {
    final FenceActivity owner;
    final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    final float dp;
    final ScaleGestureDetector pinch;
    final List<MapTiles.Tile> tiles=new ArrayList<>();
    int layer,level,drag=-1;
    double cx=MapGrid.x(105),cy=MapGrid.y(35),zoom=4,unit,span;
    float lastX,lastY;
    boolean moved,multi,active;
    MapTiles loader;
    List<double[]> backup;
    FenceMap(FenceActivity a){
        super(a);owner=a;dp=getResources().getDisplayMetrics().density;
        setContentDescription("圈定采集范围，轻触加点，拖动顶点修正，双指缩放");setBackgroundColor(0xffdae6df);
        pinch=new ScaleGestureDetector(a,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            @Override public boolean onScale(ScaleGestureDetector d){
                zoomAt(log(d.getScaleFactor())/log(2),d.getFocusX(),d.getFocusY());return true;
            }
        });
        paint.setStrokeJoin(Paint.Join.ROUND);paint.setStrokeCap(Paint.Cap.ROUND);changed();
    }
    void switchLayer(int type,MapTiles.Source source){
        if(loader!=null)loader.close();layer=type;loader=source==null?null:new MapTiles(source,()->{invalidate();owner.status();});
        changed();owner.status();
    }
    void resumeMap(){active=true;if(loader!=null)loader.paused=false;changed();}
    void pauseMap(){active=false;if(loader!=null)loader.pause();}
    void close(){if(loader!=null)loader.close();}
    void center(double lng,double lat,double z){cx=MapGrid.x(lng);cy=MapGrid.y(lat);zoom=z;changed();}
    void frame(List<double[]> pts){
        if(pts.isEmpty())return;
        if(getWidth()<1||getHeight()<1){post(()->{if(getWidth()>0)frame(pts);});return;}
        double west=1,east=0,north=1,south=0;
        for(double[] p:pts){
            double x=MapGrid.x(p[0]),y=MapGrid.y(p[1]);
            west=min(west,x);east=max(east,x);north=min(north,y);south=max(south,y);
        }
        cx=(west+east)*.5;cy=(north+south)*.5;
        zoom=min(19.5,log(min(getWidth()*.75/max(1e-9,east-west),getHeight()*.72/max(1e-9,south-north))/(256*dp))/log(2));
        changed();
    }
    void zoomAt(double step,float x,float y){
        double old=unit;zoom=min(21,max(3,zoom+step));
        double delta=1/old-1/(256*dp*pow(2,zoom));
        cx+=(x-getWidth()*.5)*delta;cy+=(y-getHeight()*.5)*delta;changed();
    }
    @Override public void onSizeChanged(int w,int h,int oldW,int oldH){changed();}
    void changed(){
        zoom=max(3,min(21,zoom));cx=min(1,max(0,cx));cy=min(1,max(0,cy));
        unit=256*dp*pow(2,zoom);level=min(layer==2?18:19,(int)floor(zoom));int n=1<<level;
        span=unit/n;tiles.clear();
        if(loader!=null&&getWidth()>0&&getHeight()>0&&active){
            int left=max(0,(int)floor(cx*n-getWidth()*.5/span)),top=max(0,(int)floor(cy*n-getHeight()*.5/span));
            int right=min(n-1,(int)ceil(cx*n+getWidth()*.5/span)-1),bottom=min(n-1,(int)ceil(cy*n+getHeight()*.5/span)-1);
            for(int j=top;j<=bottom;j++)for(int i=left;i<=right;i++)tiles.add(new MapTiles.Tile(level,i,j));
            loader.rest(tiles);
        }
        invalidate();
    }
    double lng(){return MapGrid.lon(cx);}
    double lat(){return MapGrid.lat(cy);}
    double[] at(float x,float y){
        return new double[]{MapGrid.lon(cx+(x-getWidth()*.5)/unit),MapGrid.lat(cy+(y-getHeight()*.5)/unit)};
    }
    float x(double[] p){return (float)((MapGrid.x(p[0])-cx)*unit+getWidth()*.5);}
    float y(double[] p){return (float)((MapGrid.y(p[1])-cy)*unit+getHeight()*.5);}
    void style(int color,float width){paint.setColor(color);paint.setStyle(width==0?Paint.Style.FILL:Paint.Style.STROKE);paint.setStrokeWidth(width*dp);}
    void path(Canvas c,List<double[]> points,boolean polygon,int fill,int color,float width){
        if(points.size()<2)return;
        Path p=new Path();int i=0;
        for(double[] pt:points){if(i++==0)p.moveTo(x(pt),y(pt));else p.lineTo(x(pt),y(pt));}
        if(polygon&&points.size()>2){p.close();style(fill,0);c.drawPath(p,paint);}
        style(0xcbffffff,width+1.7f);c.drawPath(p,paint);style(color,width);c.drawPath(p,paint);
    }
    void node(Canvas c,double[] pt,int index,int color){
        style(0xffffffff,0);c.drawCircle(x(pt),y(pt),9*dp,paint);style(color,0);c.drawCircle(x(pt),y(pt),7.6f*dp,paint);
        if(owner.edit().size()<=20){
            style(0xffffffff,0);paint.setTextSize(dp*(index<10?10:8));paint.setTextAlign(Paint.Align.CENTER);
            c.drawText(""+index,x(pt),y(pt)+dp*3,paint);
        }
    }
    int loaded(){
        int n=0;if(loader!=null)for(MapTiles.Tile t:tiles)if(loader.images.get(t.id)!=null)n++;
        return n;
    }
    @Override protected void onDraw(Canvas c){
        int w=getWidth(),h=getHeight();
        style(0x22507e70,1);
        float pitch=40*dp;
        for(float a=(float)((w*.5-cx*unit)%pitch);a<w;a+=pitch)c.drawLine(a,0,a,h,paint);
        for(float a=(float)((h*.5-cy*unit)%pitch);a<h;a+=pitch)c.drawLine(0,a,w,a,paint);
        if(loader!=null)for(MapTiles.Tile tile:tiles){
            Bitmap b=loader.images.get(tile.id);if(b==null)continue;
            float l=(float)(w*.5+(tile.x-cx*(1<<level))*span),t=(float)(h*.5+(tile.y-cy*(1<<level))*span);
            c.drawBitmap(b,null,new RectF(round(l),round(t),round(l+span),round(t+span)),null);
        }
        for(List<double[]> shape:owner.blocks)path(c,shape,true,0x55739991,0xff41665f,1.3f);
        for(List<double[]> road:owner.roads)path(c,road,false,0,0xff2f799d,2.4f);
        for(GeoSheet.Shape shape:owner.extras)path(c,shape.points,!shape.kind.equals("road"),0x66579084,0xff287b95,2.6f);
        if(owner.mode!=0)path(c,owner.outline,true,0x30066850,0xff087158,2);
        List<double[]> points=owner.edit();
        int color=owner.mode==0?0xff00634a:0xff225784;
        path(c,points,owner.mode!=1,0x3d0b966d,color,2.7f);
        for(int i=0;i<points.size();i++)node(c,points.get(i),i+1,color);
        Route.Fix fix=owner.fix;
        double metre=unit/(360*Route.M*cos(toRadians(lat())));
        if(fix!=null){
            double[] p={fix.lon,fix.lat};
            style(0x382f8afe,0);c.drawCircle(x(p),y(p),(float)(fix.accuracy*metre),paint);
            style(Color.WHITE,0);c.drawCircle(x(p),y(p),8*dp,paint);style(0xff156bea,0);c.drawCircle(x(p),y(p),5*dp,paint);
        }
        style(0xe5163934,0);c.drawRoundRect(w-40*dp,10*dp,w-10*dp,40*dp,dp*15,dp*15,paint);
        style(Color.WHITE,0);paint.setTypeface(Typeface.DEFAULT_BOLD);paint.setTextSize(13*dp);paint.setTextAlign(Paint.Align.CENTER);c.drawText("N",w-25*dp,30*dp,paint);
        double spanM=96*dp/metre,step=pow(10,floor(log10(spanM)));
        double m=step*(spanM/step>=5?5:spanM/step>=2?2:1);
        float len=(float)(m*metre);
        style(0xe1163934,0);c.drawRoundRect(10*dp,h-35*dp,79*dp+len,h-8*dp,8*dp,8*dp,paint);
        style(Color.WHITE,2);c.drawLine(18*dp,h-21*dp,18*dp+len,h-21*dp,paint);
        style(Color.WHITE,0);paint.setTextSize(11*dp);paint.setTextAlign(Paint.Align.LEFT);
        c.drawText(m>=1000?round(m/1000)+" km":round(m)+" m",25*dp+len,h-17*dp,paint);
        for(int j=0;j<2;j++){
            style(j==0?Color.WHITE:0xff194f47,j==0?3:1.5f);
            c.drawLine(w*.5f-8*dp,h*.5f,w*.5f+8*dp,h*.5f,paint);c.drawLine(w*.5f,h*.5f-8*dp,w*.5f,h*.5f+8*dp,paint);
        }
    }
    int closest(float x,float y){
        double best=dp*18;int at=-1,i=0;
        for(double[] p:owner.edit()){
            double d=hypot(x(p)-x,y(p)-y);
            if(d<best){best=d;at=i;}i++;
        }
        return at;
    }
    @Override public boolean onTouchEvent(MotionEvent e){
        float x=e.getX(),y=e.getY();pinch.onTouchEvent(e);
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                drag=closest(x,y);lastX=x;lastY=y;moved=false;multi=false;backup=null;break;
            case MotionEvent.ACTION_POINTER_DOWN:
                if(backup!=null){owner.replace(backup);backup=null;}
                moved=multi=true;drag=-1;break;
            case MotionEvent.ACTION_POINTER_UP:
                int k=e.getActionIndex()==0?1:0;lastX=e.getX(k);lastY=e.getY(k);break;
            case MotionEvent.ACTION_MOVE:
                if(e.getPointerCount()==1&&(moved||hypot(x-lastX,y-lastY)>5*dp)){
                    moved=true;
                    if(drag>=0){
                        if(backup==null)backup=owner.copy();
                        owner.edit().set(drag,owner.snap(at(x,y)));invalidate();
                    }else{cx-=(x-lastX)/unit;cy-=(y-lastY)/unit;changed();}
                    lastX=x;lastY=y;
                }break;
            case MotionEvent.ACTION_UP:
                if(backup!=null){owner.remember(backup);backup=null;}
                else if(!moved&&!multi){performClick();if(drag>=0)owner.vertex(drag);else owner.add(at(x,y));}
                owner.status();break;
            case MotionEvent.ACTION_CANCEL:if(backup!=null)owner.replace(backup);backup=null;break;
        }
        return true;
    }
    @Override public boolean performClick(){super.performClick();return true;}
}
