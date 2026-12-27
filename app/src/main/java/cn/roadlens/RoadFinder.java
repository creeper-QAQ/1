package cn.roadlens;

import android.graphics.Bitmap;
import java.util.*;
import org.opencv.android.OpenCVLoader;
import org.opencv.android.Utils;
import org.opencv.core.*;
import org.opencv.imgproc.Imgproc;
import static java.lang.Math.*;

/** Straight, parallel image edges are only proposals. No route can use one until the user selects it. */
final class RoadFinder {
    static final class Strip {
        final double x1,y1,x2,y2,width,length;
        Strip(double x,double y,double u,double v,double width){
            x1=x;y1=y;x2=u;y2=v;this.width=width;length=hypot(u-x,v-y);
        }
        double distance(double x,double y){
            double dx=x2-x1,dy=y2-y1,t=max(0,min(1,((x-x1)*dx+(y-y1)*dy)/(length*length)));
            return hypot(x-x1-t*dx,y-y1-t*dy);
        }
        GeoSheet.Shape shape(){
            GeoSheet.Shape line=new GeoSheet.Shape("road");line.inferred=true;
            line.points.add(new double[]{x1,y1});line.points.add(new double[]{x2,y2});return line;
        }
    }
    static List<Strip> find(Bitmap b,List<GeoSheet.Shape> roofs){
        if(!OpenCVLoader.initLocal())return Collections.emptyList();
        Mat src=new Mat(),gray=new Mat(),edges=new Mat(),lines=new Mat();
        try{
            Utils.bitmapToMat(b,src);Imgproc.cvtColor(src,gray,Imgproc.COLOR_RGBA2GRAY);
            Imgproc.GaussianBlur(gray,gray,new Size(5,5),1.4);
            Imgproc.Canny(gray,edges,30,92);
            double minLength=max(36,max(b.getWidth(),b.getHeight())*.045);
            Imgproc.HoughLinesP(edges,lines,1,PI/180,32,minLength,10);
            ArrayList<Strip> segs=new ArrayList<>(),pool=new ArrayList<>(),result=new ArrayList<>();
            for(int i=0;i<min(420,lines.rows());i++){
                double[] p=lines.get(i,0);
                if(p!=null&&p.length==4)segs.add(new Strip(p[0],p[1],p[2],p[3],0));
            }
            for(int i=0;i<segs.size();i++){
                Strip a=segs.get(i);
                double ux=(a.x2-a.x1)/a.length,uy=(a.y2-a.y1)/a.length;
                for(int j=i+1;j<segs.size();j++){
                    Strip d=segs.get(j);
                    double x=d.x1-a.x1,y=d.y1-a.y1,v=d.x2-a.x1,w=d.y2-a.y1;
                    double p=y*ux-x*uy,q=w*ux-v*uy,gap=(p+q)*.5,width=abs(gap);
                    if(width<5||width>115||abs(p-q)>min(.07*d.length,.33*width))continue;
                    double first=x*ux+y*uy,last=v*ux+w*uy;
                    double t=max(0,min(first,last)),r=min(a.length,max(first,last));
                    if(r-t<max(minLength*.85,4.3*width))continue;
                    double cx=a.x1-uy*gap*.5,cy=a.y1+ux*gap*.5;
                    boolean roof=false;
                    for(GeoSheet.Shape s:roofs)if(s.inside(cx+ux*(r+t)*.5,cy+uy*(r+t)*.5)){roof=true;break;}
                    if(!roof)pool.add(new Strip(cx+t*ux,cy+t*uy,cx+r*ux,cy+r*uy,width));
                }
            }
            pool.sort(Comparator.comparingDouble(a->-a.length));
            for(Strip a:pool){
                boolean duplicate=false;
                for(Strip d:result)if(d.distance((a.x1+a.x2)*.5,(a.y1+a.y2)*.5)<max(6,a.width*.55)
                    &&abs((a.x2-a.x1)*(d.y2-d.y1)-(a.y2-a.y1)*(d.x2-d.x1))<.15*a.length*d.length){
                    duplicate=true;break;
                }
                if(!duplicate)result.add(a);
                if(result.size()==100)break;
            }
            return result;
        }finally{src.release();gray.release();edges.release();lines.release();}
    }
}
