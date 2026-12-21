package cn.roadlens;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import static java.lang.Math.*;

/** Top-down observations and a world-projected target in the live view. */
final class SpaceHud extends View {
    final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);final float unit;
    final Bitmap map=Bitmap.createBitmap(220,220,Bitmap.Config.ARGB_8888);
    final Canvas ink=new Canvas(map);
    float tx,ty,cx,cz,dx,dz;
    long stamp;boolean has,tracking;
    SpaceHud(Context ctx){super(ctx);unit=getResources().getDisplayMetrics().density;}
    void update(float[] pose,RoomMesh.Scan s,RoomMesh.Overlay o,float x,float y,boolean recording){
        stamp=Take.now();tx=x;ty=y;has=x>0&&y>0&&x<1&&y<1;
        tracking=pose!=null;
        if(tracking){
            cx=110+pose[12]*13;cz=110+pose[14]*13;dx=-pose[8];dz=-pose[10];
            if(recording&&s!=null){
                p.setStyle(Paint.Style.FILL);p.setStrokeWidth(1);
                for(int i=0;i<s.depth.length;i+=2)if(s.supported[i]){
                    p.setColor(0x7461e1c7);ink.drawPoint(110+s.xyz[i*3]*13,110+s.xyz[i*3+2]*13,p);
                }
                p.setColor(0xfffbf1a0);ink.drawCircle(cx,cz,1.2f,p);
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
            RectF box=new RectF(w-103*d,58*d,w-12*d,149*d);
            style(0xc812292a,0);c.drawRoundRect(box,14*d,14*d,p);c.drawBitmap(map,null,box,p);
            if(cx>=0&&cx<=220&&cz>=0&&cz<=220){
                float a=box.left+cx*box.width()/220,b=box.top+cz*box.height()/220;
                style(0xfffbf1a0,1.8f);c.drawLine(a,b,a+dx*11*d,b+dz*11*d,p);style(Color.WHITE,0);c.drawCircle(a,b,3*d,p);
            }
            if(has){
                x=w*tx;y=h*ty;
                style(0xeaffffff,1.6f);c.drawCircle(x,y,d*17,p);
                style(0xffffffff,0);p.setShader(new RadialGradient(x-4*d,y-4*d,16*d,new int[]{0xfffffff2,0xffffcf73,0xfff9772a},null,Shader.TileMode.CLAMP));
                c.drawCircle(x,y,11*d,p);p.setShader(null);
            }
        }
    }
}
