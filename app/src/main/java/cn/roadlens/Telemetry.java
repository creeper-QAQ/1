package cn.roadlens;

import android.annotation.SuppressLint;
import android.content.Context;
import android.hardware.*;
import android.location.*;
import android.os.*;
import java.util.Locale;
import static java.lang.Math.*;

/** The rear optical axis is -Z, invariant under display roll. Device top is not the optical axis. */
final class Telemetry implements SensorEventListener,LocationListener {
    final SensorManager sensors;
    final LocationManager location;
    final HandlerThread thread=new HandlerThread("road-sensors");
    volatile Take take;
    volatile Route.Fix fix;
    volatile float[] rotation,northMatrix;
    volatile long rotationNs;
    volatile long gyroNs,absoluteNs,gameNs;
    volatile double gyro=Double.NaN,heading=Double.NaN,pitch=Double.NaN,accuracy=Double.NaN;
    volatile double game=Double.NaN,zero=Double.NaN;
    volatile float declination;
    volatile String gps="等待卫星定位",cap="";
    boolean hasGyro,hasAbs,hasGame,hasAccel;
    Telemetry(Context context){
        sensors=(SensorManager)context.getSystemService(Context.SENSOR_SERVICE);
        location=(LocationManager)context.getSystemService(Context.LOCATION_SERVICE);
    }
    boolean start(int type){
        Sensor sensor=sensors.getDefaultSensor(type);
        return sensor!=null&&sensors.registerListener(this,sensor,20000,new Handler(thread.getLooper()));
    }
    @SuppressLint("MissingPermission") void open(boolean fine){
        thread.start();
        hasGyro=start(Sensor.TYPE_GYROSCOPE);hasAccel=start(Sensor.TYPE_ACCELEROMETER);
        hasAbs=start(Sensor.TYPE_ROTATION_VECTOR);hasGame=start(Sensor.TYPE_GAME_ROTATION_VECTOR);
        cap="陀螺仪"+(hasGyro?"✓":"缺失")+"　加速度"+(hasAccel?"✓":"缺失")+"　朝向"+(hasAbs?"可用":"未知");
        if(!fine){gps="无精确定位权限";return;}
        try{
            if(!location.isProviderEnabled(LocationManager.GPS_PROVIDER))gps="请开启系统定位";
            location.requestLocationUpdates(LocationManager.GPS_PROVIDER,500,0,this,thread.getLooper());
        }catch(Exception e){gps="卫星定位不可用";}
    }
    void close(){
        sensors.unregisterListener(this);
        try{location.removeUpdates(this);}catch(Exception ignored){}
        thread.quitSafely();
    }
    public void onProviderDisabled(String name){fix=null;gps="系统定位已关";}
    public void onProviderEnabled(String name){gps="等待卫星定位";}
    @Deprecated public void onStatusChanged(String provider,int status,Bundle extras){}
    @Override public void onLocationChanged(Location l){
        Route.Fix f=new Route.Fix(l.getElapsedRealtimeNanos(),l.getLatitude(),l.getLongitude(),
           l.hasAccuracy()?l.getAccuracy():Double.NaN,l.hasSpeed()?l.getSpeed():Double.NaN);
        if(Build.VERSION.SDK_INT>=31?l.isMock():l.isFromMockProvider()){
            gps="模拟位置不计入道路";fix=null;return;
        }
        declination=new GeomagneticField((float)f.lat,(float)f.lon,(float)(l.hasAltitude()?l.getAltitude():0),l.getTime()).getDeclination();
        fix=f;gps=String.format(Locale.CHINA,"定位 ±%.0f 米",f.accuracy);
        Take a=take;
        if(a!=null&&a.started>0&&f.ns>=a.started)a.line("gps",f.ns+","+l.getTime()+","+f.lat+","+f.lon+","+f.accuracy+","+
            f.speed+",gps,"+(l.hasAltitude()?l.getAltitude():"")+","+(l.hasBearing()?l.getBearing():""));
    }
    public void onAccuracyChanged(Sensor sensor,int acc){}
    public void onSensorChanged(SensorEvent e){
        Take a=take;int type=e.sensor.getType();float[] v=e.values;
        if(type==Sensor.TYPE_GYROSCOPE||type==Sensor.TYPE_ACCELEROMETER){
            if(type==Sensor.TYPE_GYROSCOPE){
                gyro=toDegrees(sqrt(v[0]*v[0]+v[1]*v[1]+v[2]*v[2]));gyroNs=e.timestamp;
            }
            if(a!=null)a.line("imu",e.timestamp+","+(type==Sensor.TYPE_GYROSCOPE?"gyro":"accel")+","+v[0]+","+v[1]+","+v[2]+","+e.accuracy);
            return;
        }
        float[] m=new float[9];SensorManager.getRotationMatrixFromVector(m,v);
        double az=Route.angle(-m[2],-m[5]);
        double tilt=toDegrees(asin(max(-1,min(1,-m[8]))));
        boolean abs=type==Sensor.TYPE_ROTATION_VECTOR;
        if(!abs||!hasGame){rotation=m;rotationNs=e.timestamp;}
        double err=abs&&v.length>=5&&v[4]>=0?toDegrees(v[4]):Double.NaN;
        if(abs){synchronized(this){
            northMatrix=m;heading=az;pitch=tilt;
            accuracy=e.accuracy>=SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM?err:Double.NaN;
            absoluteNs=e.timestamp;}
        }else{game=az;gameNs=e.timestamp;}
        if(a!=null){
            float[] q=new float[4];SensorManager.getQuaternionFromVector(q,v);
            a.line("orientation",e.timestamp+","+type+","+q[1]+","+q[2]+","+q[3]+","+q[0]+","+e.accuracy+","+err+","+
                   az+","+tilt+","+(abs?"magnetic":"relative"));
        }
    }
    boolean calibrate(){
        long t=Take.now();
        if(t-gameNs>500000000L||!Double.isFinite(game))return false;
        zero=game;return true;
    }
    Sample sample(long ns){
        Sample s=new Sample();s.ns=ns;
        Route.Fix f=fix;
        if(f!=null&&ns>=f.ns&&ns-f.ns<=2.5e9)s.fix=f;
        if(Math.abs(ns-gyroNs)<400000000L)s.turn=gyro;
        synchronized(this){if(Math.abs(ns-absoluteNs)<450000000L){
            s.device=northMatrix;s.attitudeNs=absoluteNs;s.declination=declination;
            s.az=s.located()?Route.wrap(heading+declination):Double.NaN;
            s.pitch=pitch;s.headingError=accuracy;}
        }
        if(Math.abs(ns-gameNs)<450000000L&&Double.isFinite(zero))s.relative=Route.wrap(game-zero);
        return s;
    }
    String status(Sample s){
        if(s.fix==null)return fix==null?gps:"定位已过期";
        return gps+(s.located()?"":" · 低可信");
    }
}
