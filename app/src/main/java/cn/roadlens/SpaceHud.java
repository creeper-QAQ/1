package cn.roadlens;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import static java.lang.Math.*;

/** Top-down observations and a world-projected target in the live view. */
final class SpaceHud extends View {
    final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);final float unit;
    static final int ORIGIN=384,SCALE=16;
    final Bitmap map=Bitmap.createBitmap(2*ORIGIN,2*ORIGIN,Bitmap.Config.ARGB_8888);
    final Rect crop=new Rect();
    final RectF box=new RectF();
    int radius=24;
    void include(float x,float z){
        float span=max(abs(x-ORIGIN),abs(z-ORIGIN));
        if(span<ORIGIN)radius=min(ORIGIN,max(radius,(int)ceil(1.12f*span)+2));
    }
    final Canvas ink=new Canvas(map);
    float cx,cz,dx,dz;
    long stamp;boolean tracking;
    private volatile long aim=-1;
    void aim(float u,float v){
        long next=u>.045f&&v>.08f&&u<.955f&&v<.84f?
            ((long)Math.round(u*65536)<<32)|(Math.round(v*65536)&0xffffffffL):-1L;
        if(next!=aim){aim=next;postInvalidateOnAnimation();}
    }
    SpaceHud(Context ctx){super(ctx);unit=getResources().getDisplayMetrics().density;}
    void clearMap(){map.eraseColor(Color.TRANSPARENT);radius=24;invalidate();}
    void update(float[] pose,RoomMesh.Scan s,RoomMesh.Overlay o,boolean recording){
        stamp=Take.now();
        tracking=pose!=null;
        if(tracking){
            cx=ORIGIN+pose[12]*SCALE;cz=ORIGIN+pose[14]*SCALE;dx=-pose[8];dz=-pose[10];
            include(cx,cz);
            if(recording&&s!=null&&o!=null){
                p.setStyle(Paint.Style.FILL);p.setStrokeWidth(1.35f);
                for(int i=0;i<s.depth.length;i+=2)if(s.depth[i]>0&&o.framed!=null&&o.framed[i]){
                    float mx=ORIGIN+s.xyz[i*3]*SCALE,mz=ORIGIN+s.xyz[i*3+2]*SCALE;
                    include(mx,mz);
                    p.setColor(o.vertexState[i]>=3?0xdb39e7ba:0x67f3ffff);
                    ink.drawPoint(mx,mz,p);
                }
                p.setColor(0xfffbf1a0);ink.drawCircle(cx,cz,.85f,p);
            }
        }
        invalidate();postInvalidateDelayed(480);
    }
    void style(int color,float w){p.setColor(color);p.setStrokeWidth(w*unit);p.setStyle(w>0?Paint.Style.STROKE:Paint.Style.FILL);}
    @Override protected void onDraw(Canvas c){
        float w=getWidth(),h=getHeight(),x=w*.5f,y=h*.5f,d=unit;
        style(0x7c102021,2);c.drawCircle(x,y,9*d,p);style(0xe0ffffff,1);c.drawCircle(x,y,9*d,p);
        long age=Take.now()-stamp;
        if(tracking&&age<475000000L){
            box.set(w-103*d,58*d,w-12*d,149*d);
            style(0xc812292a,0);c.drawRoundRect(box,14*d,14*d,p);
            crop.set(ORIGIN-radius,ORIGIN-radius,ORIGIN+radius,ORIGIN+radius);
            style(Color.WHITE,0);p.setFilterBitmap(true);c.drawBitmap(map,crop,box,p);
            if(cx>=crop.left&&cx<crop.right&&cz>=crop.top&&cz<crop.bottom){
                float a=box.left+(cx-crop.left)*box.width()/crop.width(),b=box.top+(cz-crop.top)*box.height()/crop.height();
                style(0xfffbf1a0,1.8f);c.drawLine(a,b,a+dx*11*d,b+dz*11*d,p);style(Color.WHITE,0);c.drawCircle(a,b,3*d,p);
            }
            long packed=aim;
            if(packed>=0){
                float bx=w*(packed>>32)/65536f,by=h*(packed&0xffffffffL)/65536f;
                float dist=(float)hypot(bx-x,by-y);
                if(dist>52*d){
                    float ux=(bx-x)/dist,uy=(by-y)/dist;
                    style(0xd0ffcf80,1.8f);
                    float ax=x+ux*31*d,ay=y+uy*31*d;
                    c.drawLine(ax,ay,ax-(ux*7+uy*6)*d,ay-(uy*7-ux*6)*d,p);
                    c.drawLine(ax,ay,ax-(ux*7-uy*6)*d,ay-(uy*7+ux*6)*d,p);
                }
                x=bx;y=by;
                style(0x65051e20,3.2f);c.drawCircle(x,y,d*17,p);
                style(0xeaffffff,1.6f);c.drawCircle(x,y,d*17,p);
                style(0xffffffff,0);p.setShader(new RadialGradient(x-4*d,y-4*d,16*d,new int[]{0xfffffff2,0xffffcf73,0xfff9772a},null,Shader.TileMode.CLAMP));
                c.drawCircle(x,y,11*d,p);p.setShader(null);
            }
        }
    }
}
