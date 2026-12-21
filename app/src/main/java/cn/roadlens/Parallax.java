package cn.roadlens;

import java.util.*;
import static java.lang.Math.*;

/** Local two-ray stereo. Scale is one baseline, never metres. */
final class Parallax {
    static final double MIN_DEG=2.2;
    static final class Pair {
        final int index;
        final double[] u,v,normal;
        final double x,y,angle;
        double depth,err;
        Pair(int index,double[] u,double[] v,double x,double y){
            this.index=index;this.u=u;this.v=v;this.x=x;this.y=y;
            angle=toDegrees(acos(max(-1,min(1,dot(u,v)))));
            normal=unit(cross(u,v));
        }
    }
    static double[] cross(double[] a,double[] b){return new double[]{
        a[1]*b[2]-a[2]*b[1],a[2]*b[0]-a[0]*b[2],a[0]*b[1]-a[1]*b[0]};}
    static double dot(double[] a,double[] b){return a[0]*b[0]+a[1]*b[1]+a[2]*b[2];}
    static double[] unit(double[] v){
        double d=sqrt(dot(v,v));if(!(d>1e-8))return null;
        return new double[]{v[0]/d,v[1]/d,v[2]/d};
    }
    // From camera axes (screen right, down, forward) to the sensor's world frame.
    static double[] basis(float[] m,int rotation){
        if(m==null)return null;
        double[] b=new double[9];
        for(int i=0;i<9;i+=3){
            double x=m[i],y=m[i+1];b[i+2]=-m[i+2];
            switch(rotation){
                case 1:b[i]=y;b[i+1]=x;break;
                case 2:b[i]=-x;b[i+1]=y;break;
                case 3:b[i]=-y;b[i+1]=-x;break;
                default:b[i]=x;b[i+1]=-y;
            }
        }
        return b;
    }
    static double[] ray(double x,double y,int w,int h,double focal,double[] r){
        if(!(focal>0)||r==null)return null;
        x=(x-w*.5)/focal;y=(y-h*.5)/focal;
        return unit(new double[]{x*r[0]+y*r[1]+r[2],x*r[3]+y*r[4]+r[5],x*r[6]+y*r[7]+r[8]});
    }
    // For rays in a common frame: depth0*u - depth1*v = translation.
    // Reject negative depth, nearly parallel rays and high residuals in pixels.
    static boolean intersect(Pair a,double[] translation,double f){
        double c=dot(a.u,a.v),denom=1-c*c;
        if(denom<1e-6)return false;
        double su=dot(translation,a.u),sv=dot(translation,a.v);
        double z0=(su-c*sv)/denom,z1=(c*su-sv)/denom;
        if(z0<.6||z1<.6||z0>40||z1>40)return false;
        double err=0;
        for(int k=0;k<3;k++){
            double d=z0*a.u[k]-z1*a.v[k]-translation[k];err+=d*d;
        }
        double px=f*sqrt(err)/min(z0,z1);
        if(!Double.isFinite(px)||px>2.35)return false;
        a.depth=z1;a.err=px;return true;
    }
    // Estimate direction of translation from pairs of epipolar planes. Both signs
    // are tested. Require distributed support so a small moving object cannot win.
    static List<Pair> solve(List<Pair> all,double focal,int w,int h){
        ArrayList<Pair> usable=new ArrayList<>(),result=new ArrayList<>();
        for(Pair p:all)if(p.normal!=null&&p.angle>=MIN_DEG&&p.angle<24)usable.add(p);
        int n=usable.size();if(n<12||n<all.size()*.24||!Double.isFinite(focal)||focal<80)return result;
        Random rng=new Random(1337+n);int best=0;double[] bestT=null;
        for(int k=0;k<110;k++){
            Pair a=usable.get(rng.nextInt(n)),b=usable.get(rng.nextInt(n));
            double[] t=cross(a.normal,b.normal);if(dot(t,t)<.0025)continue;
            t=unit(t);if(t==null)continue;
            for(int sign=0;sign<2;sign++){
                int count=0,mask=0;
                for(Pair p:usable)if(intersect(p,t,focal)){
                    count++;mask|=1<<((p.x<w*.5?0:1)+(p.y<h*.5?0:2));
                }
                if(count>best&&Integer.bitCount(mask)>=3){best=count;bestT=t.clone();}
                for(int j=0;j<3;j++)t[j]=-t[j];
            }
        }
        if(bestT==null||best<max(12,n*.57)||best<all.size()*.18)return result;
        for(Pair p:usable)if(intersect(p,bestT,focal))result.add(p);
        return result;
    }
}
