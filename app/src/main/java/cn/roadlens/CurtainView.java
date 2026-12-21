package cn.roadlens;

import android.view.View;
import android.content.Context;
import android.graphics.*;
import java.util.*;
import static java.lang.Math.*;

/** Perspective guide only. Synthetic cells are never written into a depth mesh. */
final class CurtainView extends View {
    final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    final float d;final Path path=new Path();
    final DashPathEffect dash;
    double[] basis;double f,cs,sn;
    Campus.V eye;
    Corridor walls;
    long last;
    CurtainView(Context c){
        super(c);d=getResources().getDisplayMetrics().density;dash=new DashPathEffect(new float[]{6*d,4*d},0);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    void update(Corridor walls,Telemetry tel,long now,int roll,double focal){
        if(walls==null&&this.walls==null)return;
        this.walls=walls;basis=null;
        Sample s=tel.sample(now);
        if(walls!=null&&walls.reliable(s)&&abs(now-tel.absoluteNs)<250000000L&&focal>50){
            f=focal;eye=walls.map.point(s.fix.lat,s.fix.lon);
            basis=Parallax.basis(tel.northMatrix,roll);last=now;
            cs=cos(toRadians(tel.declination));sn=sin(toRadians(tel.declination));
        }
        invalidate();
    }
    double[] camera(Campus.V p,double z){
        double x=p.x-eye.x,y=p.y-eye.y,u=x*cs-y*sn,v=x*sn+y*cs;z-=walls.eye;
        return new double[]{u*basis[0]+v*basis[3]+z*basis[6],u*basis[1]+v*basis[4]+z*basis[7],
                         u*basis[2]+v*basis[5]+z*basis[8]};
    }
    void cell(Corridor.Panel panel,int row){
        double low=walls.height*row/3,high=walls.height*(row+1)/3;
        double[][] q={camera(panel.a,low),camera(panel.b,low),camera(panel.b,high),camera(panel.a,high)};
        path.rewind();int n=0;
        for(int i=0;i<4;i++){
            double[] a=q[(i+3)%4],b=q[i];
            if((a[2]>.35)!=(b[2]>.35)){
                double t=(.35-a[2])/(b[2]-a[2]);vertex(n++,a[0]+t*(b[0]-a[0]),a[1]+t*(b[1]-a[1]),.35);
            }
            if(b[2]>.35)vertex(n++,b[0],b[1],b[2]);
        }
        if(n<3)return;
        path.close();int state=panel.bins[row].state();
        int color=state==0?0xffffc365:state==1?0xff75ddff:0xff6effbb;
        paint.setStyle(Paint.Style.FILL);paint.setColor(color);paint.setAlpha(state==0?31:19);paint.setPathEffect(null);c.drawPath(path,paint);
        paint.setColor(color);paint.setAlpha(195);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(d*1.1f);paint.setPathEffect(state==0?dash:null);
        c.drawPath(path,paint);
    }
    Canvas c;
    void vertex(int index,double x,double y,double z){
        float a=(float)(getWidth()*.5+f*x/z),b=(float)(getHeight()*.5+f*y/z);
        if(index==0)path.moveTo(a,b);else path.lineTo(a,b);
    }
    @Override protected void onDraw(Canvas canvas){
        if(basis==null||walls==null||Take.now()-last>380000000)return;
        c=canvas;
        for(Corridor.Panel p:walls.panels){
            if(p.section.dist(eye)>max(12,p.offset*1.65))continue;
            for(int r=0;r<3;r++)cell(p,r);
        }
        c=null;
    }
}
