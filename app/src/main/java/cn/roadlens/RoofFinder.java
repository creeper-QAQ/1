package cn.roadlens;

import android.graphics.Bitmap;
import java.util.*;
import org.opencv.android.OpenCVLoader;
import org.opencv.android.Utils;
import org.opencv.core.*;
import org.opencv.imgproc.Imgproc;

/** Suggest simple closed contours for local review. No assumption that a contour is a roof. */
final class RoofFinder {
    static List<GeoSheet.Shape> find(Bitmap image) {
        if(!OpenCVLoader.initLocal())throw new IllegalStateException("无法启动轮廓检测");
        ArrayList<MatOfPoint> contours=new ArrayList<>();
        Mat rgba=new Mat(),gray=new Mat(),edges=new Mat(),hierarchy=new Mat();
        Mat kernel=Imgproc.getStructuringElement(Imgproc.MORPH_RECT,new Size(3,3));
        MatOfPoint2f input=new MatOfPoint2f(),out=new MatOfPoint2f();
        try{
            Utils.bitmapToMat(image,rgba);
            Imgproc.cvtColor(rgba,gray,Imgproc.COLOR_RGBA2GRAY);
            Imgproc.GaussianBlur(gray,gray,new Size(5,5),1.1);
            Imgproc.Canny(gray,edges,42,118);
            Imgproc.morphologyEx(edges,edges,Imgproc.MORPH_CLOSE,kernel);
            Imgproc.findContours(edges,contours,hierarchy,Imgproc.RETR_LIST,Imgproc.CHAIN_APPROX_SIMPLE);
            double size=(double)image.getWidth()*image.getHeight();
            Map<GeoSheet.Shape,Rect> bounds=new HashMap<>();
            ArrayList<GeoSheet.Shape> pool=new ArrayList<>(),result=new ArrayList<>();
            for(MatOfPoint c:contours){
                double area=Imgproc.contourArea(c);
                if(area<Math.max(160,size*.00011)||area>size*.4)continue;
                Rect r=Imgproc.boundingRect(c);
                if(Math.min(r.width,r.height)<10||area<r.area()*.33||r.x<=0||r.y<=0||
                    r.x+r.width>=image.getWidth()||r.y+r.height>=image.getHeight())continue;
                c.convertTo(input,CvType.CV_32F);
                double len=Imgproc.arcLength(input,true);
                if(len*len>65*area)continue;
                Imgproc.approxPolyDP(input,out,.024*len,true);
                if(out.total()<4||out.total()>10)continue;
                GeoSheet.Shape s=new GeoSheet.Shape("roof");
                for(Point p:out.toArray())s.points.add(new double[]{p.x,p.y});
                if(GeoSheet.simple(s.points)){pool.add(s);bounds.put(s,r);}
            }
            pool.sort(Comparator.comparingDouble(s->-bounds.get(s).area()));
            for(GeoSheet.Shape s:pool){
                Rect r=bounds.get(s);boolean duplicate=false;
                for(GeoSheet.Shape prev:result){
                    Rect b=bounds.get(prev);
                    int x=Math.min(r.x+r.width,b.x+b.width)-Math.max(r.x,b.x);
                    int y=Math.min(r.y+r.height,b.y+b.height)-Math.max(r.y,b.y);
                    if(x>0&&y>0&&x*y>.7*Math.min(b.area(),r.area())){duplicate=true;break;}
                }
                if(!duplicate)result.add(s);
                if(result.size()>=150)break;
            }
            return result;
        }finally{
            for(Mat c:contours)c.release();
            for(Mat m:new Mat[]{rgba,gray,edges,hierarchy,kernel,input,out})m.release();
        }
    }
}
