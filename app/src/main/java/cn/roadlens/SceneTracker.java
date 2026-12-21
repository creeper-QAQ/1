package cn.roadlens;

import org.opencv.core.*;
import org.opencv.imgproc.Imgproc;
import org.opencv.video.Video;
import java.util.*;
import static java.lang.Math.*;

/** KLT points live only while the same patch survives a two-way correspondence check. */
final class SceneTracker {
    static final class Track {
        double x,y,depth;
        int id,seen; boolean history;
        long epoch=-1;
        double[] anchor;
        Track(int id,Point p){this.id=id;x=p.x;y=p.y;}
        double d(Track t){return hypot(x-t.x,y-t.y);}
        boolean multi(){return epoch>=0;}
        boolean connected(Track t,double max){
            return multi()&&epoch==t.epoch&&d(t)<max&&max(depth,t.depth)<1.32*min(depth,t.depth);
        }
    }
    static final class Frame {
        final int w,h;
        final ArrayList<float[]> dots=new ArrayList<>(),faces=new ArrayList<>();
        int target=-1,verified,clear,tracked,solved;
        float tx,ty;
        boolean pose,good;
        String hint;
        Frame(int w,int h){this.w=w;this.h=h;}
        String row(long ns,long start,double f){
            StringBuilder b=new StringBuilder();
            for(float[] p:dots)b.append((int)p[3]).append(':').append(round(p[0])).append(':').append(round(p[1])).append(':').append((int)p[2]).append(' ');
            return ns+","+(ns-start)/1000000+","+w+","+h+","+f+","+pose+","+good+","+tracked+","+clear+","+verified+","+solved+","+faces.size()+","+target+","+b;
        }
    }
    static final String HEADER="elapsed_ns,take_ms,w,h,est_f_px,pose,frame_clear,tracked,clear_points,multiview_points,new_inliers,triangles,guide_id,local_id:x:y:state";
    int serial,goal=-1;
    long baseline,last;
    Mat previous;
    final ArrayList<Track> tracks=new ArrayList<>();
    void reset(){
        if(previous!=null)previous.release();
        previous=null;tracks.clear();goal=-1;last=baseline=0;
    }
    void flow(Mat gray){
        Point[] pts=new Point[tracks.size()];
        for(int i=0;i<pts.length;i++){Track p=tracks.get(i);pts[i]=new Point(p.x,p.y);}
        MatOfPoint2f a=new MatOfPoint2f(pts),b=new MatOfPoint2f(),c=new MatOfPoint2f();
        MatOfByte st=new MatOfByte(),back=new MatOfByte();
        MatOfFloat err=new MatOfFloat(),e2=new MatOfFloat();
        try{
            Video.calcOpticalFlowPyrLK(previous,gray,a,b,st,err);
            Video.calcOpticalFlowPyrLK(gray,previous,b,c,back,e2);
            Point[] q=b.toArray(),r=c.toArray();byte[] s=st.toArray(),t=back.toArray();float[] errors=err.toArray();
            for(int i=pts.length-1;i>=0;i--){
                Point n=q[i];Track p=tracks.get(i);
                if(s[i]==0||t[i]==0||!(errors[i]<19)||!(hypot(r[i].x-p.x,r[i].y-p.y)<1.3)
                   ||!(n.x>=6&&n.x<gray.cols()-6&&n.y>=6&&n.y<gray.rows()-6)){
                    tracks.remove(i);continue;
                }
                p.x=n.x;p.y=n.y;
            }
            if(tracks.size()<min(10,pts.length*.14)){tracks.clear();baseline=0;}
        }finally{a.release();b.release();c.release();st.release();back.release();err.release();e2.release();}
    }
    void seed(Mat gray){
        if(tracks.size()>=180)return;
        Mat mask=new Mat(gray.size(),CvType.CV_8UC1,new Scalar(255));
        MatOfPoint dots=new MatOfPoint();
        try{
            for(Track p:tracks)Imgproc.circle(mask,new Point(p.x,p.y),12,new Scalar(0),-1);
            Imgproc.goodFeaturesToTrack(gray,dots,240-tracks.size(),.012,13,mask);
            for(Point p:dots.toArray())if(p.x>6&&p.y>6&&p.x<gray.cols()-6&&p.y<gray.rows()-6)tracks.add(new Track(++serial,p));
        }finally{dots.release();mask.release();}
    }
    Frame update(byte[] pixels,int w,int h,long ms,double f,double[] rot,boolean good,boolean recording,int pin){
        if(previous!=null&&(ms-last>550||previous.cols()!=w||previous.rows()!=h||ms<=last))reset();
        last=ms;Frame result=new Frame(w,h);result.good=good;result.pose=rot!=null&&f>=80;
        Mat gray=new Mat(h,w,CvType.CV_8UC1);gray.put(0,0,pixels);
        try{
            if(!tracks.isEmpty()&&previous!=null)flow(gray);
            result.tracked=tracks.size();seed(gray);
        }catch(RuntimeException ex){gray.release();reset();throw ex;}
        if(previous!=null)previous.release();previous=gray;
        boolean active=good&&recording;
        ArrayList<Parallax.Pair> pairs=new ArrayList<>();
        int anchors=0;
        for(int i=0;i<tracks.size();i++){
            Track p=tracks.get(i);
            if(active){
                int lo=255,hi=0,k=(int)p.y*w+(int)p.x;
                for(int j=-4;j<=4;j+=2)for(int u=-4;u<=4;u+=2){int v=pixels[k+j*w+u]&255;lo=min(lo,v);hi=max(hi,v);}
                if(hi-lo>=22&&lo<218&&hi>36)p.seen++;
                else continue;
                if(p.anchor!=null&&result.pose){
                    anchors++;
                    if(ms-baseline>=310&&p.seen>=3)pairs.add(new Parallax.Pair(i,p.anchor,Parallax.ray(p.x,p.y,w,h,f,rot),p.x,p.y));
                }
            }
        }
        if(pairs.size()>=12){
            List<Parallax.Pair> inliers=Parallax.solve(pairs,f,w,h);
            result.solved=inliers.size();
            for(Parallax.Pair a:inliers){Track p=tracks.get(a.index);p.epoch=baseline;p.depth=a.depth;}
        }
        if(active&&result.pose&&(anchors<16||ms-baseline>2200||result.solved>=24)){
            baseline=ms;
            for(Track p:tracks)p.anchor=p.seen>0?Parallax.ray(p.x,p.y,w,h,f,rot):null;
        }
        double best=-1e9,reach=min(w,h)*.19;
        if(pin>0)goal=pin;
        for(Track p:tracks){
            if(p.seen>0)result.clear++;
            if(p.multi())result.verified++;
            result.dots.add(new float[]{(float)p.x,(float)p.y,p.multi()?2:p.history?3:p.seen>0?1:0,p.id});
            if(!p.multi()){
                if(p.history)continue;
                if(p.x<w*.1||p.y<h*.12||p.x>w*.90||p.y>h*.84||p.x>w*.65&&p.y<h*.35)continue;
                double score=(p.id==goal?200:0)+(p.seen==0?8:0)-18*hypot(p.x/w-.5,p.y/h-.5);
                for(Track q:tracks)if(q!=p&&!q.multi()&&q.d(p)<reach)score++;
                if(score>best){best=score;result.target=p.id;result.tx=(float)p.x;result.ty=(float)p.y;}
            }else{
                // Compact one-ring fan. Refuse triangles bridging large depth or texture gaps.
                ArrayList<Track> near=new ArrayList<>();
                for(Track q:tracks)if(q!=p&&p.connected(q,reach))near.add(q);
                near.sort(Comparator.comparingDouble(p::d));
                if(near.size()>6)near.subList(6,near.size()).clear();
                near.sort(Comparator.comparingDouble(q->atan2(q.y-p.y,q.x-p.x)));
                for(int i=0;i<near.size();i++){
                    Track a=near.get(i),b=near.get((i+1)%near.size());
                    if(a.id<p.id||b.id<p.id||!a.connected(b,reach))continue;
                    double cross=(a.x-p.x)*(b.y-p.y)-(a.y-p.y)*(b.x-p.x);
                    if(cross>55&&cross>p.d(a)*p.d(b)*.3)
                        result.faces.add(new float[]{(float)p.x,(float)p.y,(float)a.x,(float)a.y,(float)b.x,(float)b.y});
                }
            }
        }
        goal=result.target;
        result.hint=tracks.size()<8?"纹理不足 · 对准门窗或边缘":!recording?"预览 · 录制后累计":!good?"先稳住镜头，改善光线":
            !result.pose?"姿态或焦距未知 · 仅作参考":goal<0?"稍移镜头，查看相邻区域":
            hypot(result.tx-w*.5,result.ty-h*.5)>min(w,h)*.18?"对准光球，保留周边纹理":"保持对准，沿路换个角度";
        return result;
    }
}
