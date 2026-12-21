package cn.roadlens;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import static java.lang.Math.*;

final class SurfaceOverlay extends View {
    final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    final Path path=new Path();
    final float d;
    SceneTracker.Frame frame;
    int pin;
    long last;
    String status="等待画面";
    SurfaceOverlay(Context c){super(c);d=getResources().getDisplayMetrics().density;setClickable(true);setContentDescription("实景证据与光球。轻触纹理点锁定目标");}
    void accept(SceneTracker.Frame f,long ns){
        frame=f;last=ns;invalidate();postInvalidateDelayed(510);
    }
    void offline(String msg){status=msg;frame=null;invalidate();}
    @Override public boolean onTouchEvent(MotionEvent e){
        if(e.getAction()==MotionEvent.ACTION_UP&&frame!=null){
            double best=55*d;
            for(float[] a:frame.dots){
                double gap=hypot(a[0]*getWidth()/frame.w-e.getX(),a[1]*getHeight()/frame.h-e.getY());
                if(a[2]<2&&gap<best){pin=(int)a[3];best=gap;}
            }
            performClick();
        }
        return true;
    }
    @Override public boolean performClick(){super.performClick();return true;}
    void style(int color,float width){p.setColor(color);p.setStyle(width==0?Paint.Style.FILL:Paint.Style.STROKE);p.setStrokeWidth(width*d);}
    void message(Canvas c,String s){
        p.setTextSize(13*d);p.setTypeface(Typeface.DEFAULT_BOLD);
        while(p.measureText(s)>getWidth()-24*d&&p.getTextSize()>9*d)p.setTextSize(p.getTextSize()-1);
        float x=getWidth()*.5f,y=getHeight()-24*d,r=p.measureText(s)/2+9*d;
        style(0xdc0b211e,0);c.drawRoundRect(x-r,y-14*d,x+r,y+14*d,14*d,14*d,p);
        p.setTextAlign(Paint.Align.CENTER);style(Color.WHITE,0);c.drawText(s,x,y+4*d,p);
    }
    @Override protected void onDraw(Canvas c){
        SceneTracker.Frame r=frame;long t=Take.now();
        if(r==null||t-last>500000000L){message(c,r==null?status:"画面延迟 · 跟踪暂停");return;}
        float sx=getWidth()/(float)r.w,sy=getHeight()/(float)r.h;
        for(float[] a:r.faces){
            path.rewind();path.moveTo(a[0]*sx,a[1]*sy);path.lineTo(a[2]*sx,a[3]*sy);path.lineTo(a[4]*sx,a[5]*sy);path.close();
            style(0x4024ff9c,0);c.drawPath(path,p);style(0x9735ffab,.85f);c.drawPath(path,p);
        }
        for(float[] a:r.dots){
            float x=a[0]*sx,y=a[1]*sy;
            if(a[2]==3){style(0xffe0a6ff,1.6f);c.drawCircle(x,y,4.1f*d,p);}
            else if(a[2]==2){style(0xff5affac,0);c.drawCircle(x,y,2*d,p);}
            else{
                style(a[2]==0?0x38ff8c2a:0x2730cfff,0);c.drawCircle(x,y,6*d,p);
                style(a[2]==0?0xfffeb24d:0xff85ebff,1.2f);c.drawCircle(x,y,2.4f*d,p);
            }
        }
        float x=getWidth()*.5f,y=getHeight()*.5f;
        style(0xb310302f,2.6f);c.drawCircle(x,y,10*d,p);style(0xeaffffff,1.3f);c.drawCircle(x,y,10*d,p);
        if(r.target>=0){
            float tx=r.tx*sx,ty=r.ty*sy;
            if(hypot(x-tx,y-ty)>52*d){
                c.save();c.translate(x,y);c.rotate((float)toDegrees(atan2(ty-y,tx-x)));
                style(0xfffff7d3,2);c.drawLine(18*d,-5*d,24*d,0,p);c.drawLine(24*d,0,18*d,5*d,p);c.restore();
            }
            style(0xb2ffffff,1.6f);c.drawCircle(tx,ty,(18+2*(float)sin(t/2.3e8))*d,p);
            style(0xffffa32d,0);p.setShader(new RadialGradient(tx-4*d,ty-5*d,18*d,new int[]{0xffffffe5,0xffffc857,0xffff772c},null,Shader.TileMode.CLAMP));
            c.drawCircle(tx,ty,12*d,p);p.setShader(null);
            postInvalidateDelayed(70);
        }
        message(c,r.hint);
    }
}
