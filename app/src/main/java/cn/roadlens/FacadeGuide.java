package cn.roadlens;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import static java.lang.Math.*;

/** The outline is a pointing aid. It never adds evidence. */
final class FacadeGuide extends View {
    final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
    final float dp;
    final Path border=new Path();
    String advice="";
    boolean show;
    float tx,ty;
    FacadeGuide(Context ctx){super(ctx);dp=getResources().getDisplayMetrics().density;setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
    void update(SurveyMap data,Sample s,int rotation,double f){
        show=false;advice="";invalidate();
        if(data==null||!s.located()||!s.headed())return;
        Campus.Wall wall=data.map.byId.get(data.target);if(wall==null)return;
        Campus.V from=data.map.point(s.fix.lat,s.fix.lon);
        double x=(wall.a.x+wall.b.x)*.5-from.x,y=(wall.a.y+wall.b.y)*.5-from.y;
        double az=Route.angle(x,y),distance=hypot(x,y),turn=Route.wrap(az-s.az+180)-180;
        if(distance>150){advice="目标较远，请先沿计划线路靠近";return;}
        if(distance<max(2,s.fix.accuracy)){advice="距墙太近或位置不稳，请核对位置";return;}
        double lift=toDegrees(atan2(wall.height*.5-WorldLens.EYE,distance));
        if(data.map.ray(from.x,from.y,az,lift,null)!=wall){advice="目标可能被遮挡，沿路线换个位置";return;}
        if(abs(turn)>15)advice=(turn<0?"镜头向左转 ":"镜头向右转 ")+round(abs(turn))+"°";
        else if(abs(lift-s.pitch)>13)advice=lift>s.pitch?"稍抬镜头，带入楼顶":"稍压镜头，带入墙脚";
        else advice="目标约 "+round(distance)+" 米，保持入镜并缓慢横移";
        double[] b=WorldLens.basis(s.device,rotation,s.declination);
        if(b==null||f<=0||s.headingError>10||s.fix.accuracy>5||distance<2*s.fix.accuracy||abs(turn)>50)return;
        float[] center=project(x,y,wall.height*.5-WorldLens.EYE,b,f);if(center==null)return;
        tx=center[0];ty=center[1];if(tx<0||ty<0||tx>getWidth()||ty>getHeight())return;
        border.reset();
        for(int i=0;i<4;i++){
            Campus.V v=(i==0||i==3)?wall.a:wall.b;
            float[] uv=project(v.x-from.x,v.y-from.y,(i<2?wall.height:0)-WorldLens.EYE,b,f);
            if(uv==null)return;
            if(i==0)border.moveTo(uv[0],uv[1]);else border.lineTo(uv[0],uv[1]);
        }
        border.close();show=true;
    }
    float[] project(double x,double y,double z,double[] b,double f){
        double depth=x*b[2]+y*b[5]+z*b[8];if(depth<=.5)return null;
        return new float[]{(float)(getWidth()*.5+f*(x*b[0]+y*b[3]+z*b[6])/depth),
            (float)(getHeight()*.5+f*(x*b[1]+y*b[4]+z*b[7])/depth)};
    }
    @Override protected void onDraw(Canvas canvas){
        if(!show)return;
        pen.setColor(0x2630eac1);pen.setStyle(Paint.Style.FILL);canvas.drawPath(border,pen);
        pen.setColor(0xffbaf58e);pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(dp*2);canvas.drawPath(border,pen);
        canvas.drawCircle(tx,ty,7*dp,pen);
        pen.setStyle(Paint.Style.FILL);pen.setColor(0xdb123632);pen.setTextSize(dp*12);pen.setTextAlign(Paint.Align.CENTER);
        float x=max(dp*39,min(getWidth()-dp*39,tx)),y=max(dp*24,ty-20*dp);
        canvas.drawRoundRect(x-36*dp,y-14*dp,x+36*dp,y+5*dp,6*dp,6*dp,pen);
        pen.setColor(0xffbaf58e);canvas.drawText("估计立面",x,y,pen);
    }
}
