package cn.roadlens;

import org.opencv.core.*;
import org.opencv.features2d.*;
import org.opencv.calib3d.Calib3d;
import java.io.*;
import java.util.*;
import static java.lang.Math.*;

/** Binary ORB descriptors are private cache entries. Never count a historical hit as a new observation. */
final class Revisit {
    static final class Patch {
        String id;
        double lat,lon,az;
        Point[] pts;
        boolean[] strong;
        byte[] desc;
        int w,h;
        void write(File file)throws IOException{
            try(DataOutputStream o=new DataOutputStream(new BufferedOutputStream(new FileOutputStream(file)))){
                o.writeDouble(lat);o.writeDouble(lon);o.writeDouble(az);
                o.writeInt(w);o.writeInt(h);o.writeInt(pts.length);
                for(int i=0;i<pts.length;i++){o.writeFloat((float)pts[i].x);o.writeFloat((float)pts[i].y);o.writeBoolean(strong[i]);}
                o.write(desc);
            }
        }
        static Patch load(File file)throws IOException{
            try(DataInputStream in=new DataInputStream(new BufferedInputStream(new FileInputStream(file)))){
                Patch p=new Patch();p.id=file.getParentFile().getParentFile().getName()+"/"+file.getName();
                p.lat=in.readDouble();p.lon=in.readDouble();p.az=in.readDouble();
                p.w=in.readInt();p.h=in.readInt();int n=in.readInt();
                if(n<18||n>600)throw new IOException("bad count");
                p.pts=new Point[n];p.strong=new boolean[n];
                for(int i=0;i<n;i++){p.pts[i]=new Point(in.readFloat(),in.readFloat());p.strong[i]=in.readBoolean();}
                p.desc=new byte[32*n];in.readFully(p.desc);return p;
            }
        }
        double score(Sample s){
            double d=hypot((s.fix.lon-lon)*Route.M*cos(toRadians(lat)),(s.fix.lat-lat)*Route.M);
            double yaw=abs(Route.wrap(s.az-az+180)-180);
            return d>17||yaw>26?Double.POSITIVE_INFINITY:d+.33*yaw;
        }
    }
    final ArrayList<Patch> cache=new ArrayList<>();
    long saved,tested;
    int written;
    String session="";
    ORB orb;
    void load(File road){
        File[] takes=Archive.takes(road);
        for(int i=takes.length-1;i>=0&&cache.size()<80;i--){
            try{
                if(!Archive.usable(takes[i],Archive.obj(new File(takes[i],"session.json"))))continue;
                File[] files=new File(takes[i],".anchors").listFiles();
                if(files!=null)for(File file:files){
                    if(cache.size()>=80)break;
                    try{cache.add(Patch.load(file));}catch(IOException ignored){}
                }
            }catch(Exception ignored){}
        }
    }
    Patch describe(Mat gray,SceneTracker.Frame frame,Sample s){
        if(orb==null)orb=ORB.create(420);
        MatOfKeyPoint points=new MatOfKeyPoint();Mat desc=new Mat(),mask=new Mat();
        try{
            orb.detectAndCompute(gray,mask,points,desc);
            if(desc.rows()<18||desc.cols()!=32)return null;
            KeyPoint[] keys=points.toArray();Patch p=new Patch();int n=keys.length;
            p.w=frame.w;p.h=frame.h;p.lat=s.fix.lat;p.lon=s.fix.lon;p.az=s.az;
            p.desc=new byte[n*32];desc.get(0,0,p.desc);p.pts=new Point[n];p.strong=new boolean[n];
            for(int i=0;i<n;i++){
                Point a=keys[i].pt;p.pts[i]=a;
                for(float[] dot:frame.dots)if(dot[2]==2&&hypot(dot[0]-a.x,dot[1]-a.y)<7){p.strong[i]=true;break;}
            }
            return p;
        }finally{mask.release();points.release();desc.release();}
    }
    static List<Point> align(Patch old,Patch now){
        ArrayList<Point> found=new ArrayList<>();
        if(abs(old.w*(double)now.h/(old.h*now.w)-1)>.1)return found;
        Mat a=new Mat(old.pts.length,32,CvType.CV_8UC1),b=new Mat(now.pts.length,32,CvType.CV_8UC1);
        a.put(0,0,old.desc);b.put(0,0,now.desc);
        BFMatcher matcher=BFMatcher.create(Core.NORM_HAMMING,false);
        ArrayList<MatOfDMatch> pairs=new ArrayList<>();
        MatOfPoint2f x=new MatOfPoint2f(),y=new MatOfPoint2f();Mat in=new Mat(),H=null;
        try{
            matcher.knnMatch(a,b,pairs,2);
            ArrayList<Point> src=new ArrayList<>(),dst=new ArrayList<>();ArrayList<Boolean> strong=new ArrayList<>();
            boolean[] used=new boolean[now.pts.length];
            for(MatOfDMatch pair:pairs){
                DMatch[] m=pair.toArray();
                if(m.length!=2||m[0].distance>45||m[0].distance>=m[1].distance*.68||used[m[0].trainIdx])continue;
                int i=m[0].queryIdx,j=m[0].trainIdx;used[j]=true;
                src.add(old.pts[i]);dst.add(now.pts[j]);strong.add(old.strong[i]);
            }
            if(src.size()<18)return found;
            x.fromList(src);y.fromList(dst);
            H=Calib3d.findHomography(x,y,Calib3d.RANSAC,2.5,in);
            if(H.empty()||in.empty())return found;
            byte[] valid=new byte[src.size()];in.get(0,0,valid);
            int n=0,zones=0;
            for(int j=0;j<valid.length;j++)if(valid[j]!=0){
                n++;Point v=dst.get(j);
                zones|=1<<((v.x<now.w*.5?0:1)+(v.y<now.h*.5?0:2));
                if(strong.get(j))found.add(v);
            }
            if(n<16||n<.68*src.size()||found.size()<5||Integer.bitCount(zones)<3)found.clear();
            return found;
        }finally{
            for(MatOfDMatch pair:pairs)pair.release();
            matcher.clear();a.release();b.release();x.release();y.release();in.release();if(H!=null)H.release();
        }
    }
    void update(SceneTracker tracker,SceneTracker.Frame frame,Sample s,Take t)throws IOException{
        if(!s.located()||!s.headed()||!frame.good||s.ns-tested<1100000000L)return;
        tested=s.ns;
        if(t!=null&&!session.equals(t.dir.getName())){session=t.dir.getName();written=0;}
        boolean want=t!=null&&frame.verified>=22&&frame.faces.size()>=3&&s.ns-saved>5000000000L&&written<16;
        ArrayList<Patch> eligible=new ArrayList<>();
        for(Patch p:cache)if(Double.isFinite(p.score(s)))eligible.add(p);
        if(!want&&eligible.isEmpty())return;
        Patch current=describe(tracker.previous,frame,s);
        if(current==null)return;
        eligible.sort(Comparator.comparingDouble(p->p.score(s)));
        for(int i=0;i<min(4,eligible.size());i++){
            Patch old=eligible.get(i);List<Point> found=align(old,current);
            if(found.isEmpty())continue;
            for(Point p:found)for(SceneTracker.Track q:tracker.tracks)if(hypot(q.x-p.x,q.y-p.y)<7)q.history=true;
            if(t!=null)t.line("revisit",s.ns+","+old.id+","+found.size());
            break;
        }
        if(want&&!t.closed){
            int n=0;for(boolean b:current.strong)if(b)n++;
            if(n>=10){
                String name=(s.ns-t.started)/1000000+".orb";
                current.write(new File(Archive.dir(t.dir,".anchors"),name));
                current.id=session+"/"+name;saved=s.ns;written++;
                cache.add(0,current);if(cache.size()>80)cache.remove(cache.size()-1);
            }
        }
    }
}
