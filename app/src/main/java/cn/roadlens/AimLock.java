package cn.roadlens;

/** Converts region suggestions to a single stable target in the local AR frame.
 * The same point is projected by every camera frame, not just the analysis frames. */
final class AimLock {
    float[] point,trial;
    long since,last;
    int samples;
    static boolean near(float[] a,float[] b,float radius){
        if(a==null||b==null)return false;
        float x=a[0]-b[0],y=a[1]-b[1],z=a[2]-b[2];
        return x*x+y*y+z*z<=radius*radius;
    }
    void clear(){point=trial=null;samples=0;since=last=0;}
    void update(float[] candidate,long now,boolean checking){
        if(now-last>420||now<last)clear();
        last=now;
        if(candidate==null){clear();return;}
        if(near(point,candidate,.19f)){
            trial=null;samples=0;return;
        }
        // Never tween through space to a different wall. Retire the old target and
        // only acquire the next one after consecutive nearby gap observations.
        point=null;
        if(!near(trial,candidate,.235f)){trial=candidate.clone();since=now;samples=1;return;}
        if(++samples>=2&&now-since>=(checking?90:245)){
            point=new float[]{candidate[0],candidate[1],candidate[2],1};
            trial=null;samples=0;
        }
    }
}
