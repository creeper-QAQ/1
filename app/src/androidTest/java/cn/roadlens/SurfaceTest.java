package cn.roadlens;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.*;
import org.junit.runner.RunWith;
import org.opencv.android.OpenCVLoader;
import static org.junit.Assert.*;
import java.util.Random;

@RunWith(AndroidJUnit4.class)
public class SurfaceTest {
    @Test public void historyRequiresVisualSupportAndPosition()throws Exception{
        assertTrue(OpenCVLoader.initLocal());
        SceneTracker t=new SceneTracker();Revisit revisit=new Revisit();
        Sample s=new Sample();s.fix=new Route.Fix(100,0,0,2,1);s.az=0;
        int w=368,h=256;Random random=new Random(3);byte[] bytes=new byte[w*h];random.nextBytes(bytes);
        try{
            SceneTracker.Frame frame=t.update(bytes,w,h,1000,260,null,true,true,0);
            for(float[] point:frame.dots)point[2]=2;
            Revisit.Patch a=revisit.describe(t.previous,frame,s);assertNotNull(a);
            assertTrue(Revisit.align(a,a).size()>=5);
            s.az=90;assertTrue(Double.isInfinite(a.score(s)));
            s.az=0;s.fix=new Route.Fix(200,0,.002,2,1);assertTrue(Double.isInfinite(a.score(s)));
            random.nextBytes(bytes);
            SceneTracker.Frame newFrame=t.update(bytes,w,h,2000,260,null,true,true,0);
            Revisit.Patch b=revisit.describe(t.previous,newFrame,s);assertNotNull(b);
            assertTrue(Revisit.align(a,b).isEmpty());
        }finally{t.reset();}
    }
    @Test public void trackedTextureRequiresRealCorrespondencesAndPose(){
        assertTrue(OpenCVLoader.initLocal());
        SceneTracker t=new SceneTracker();
        int w=360,h=256;
        byte[] source=new byte[(w+60)*h],input=new byte[w*h];new Random(712).nextBytes(source);
        double[] rot={1,0,0,0,1,0,0,0,1};
        int peak=0,cells=0;
        try{
            for(int k=0;k<=12;k++){
                for(int j=0;j<h;j++)System.arraycopy(source,j*(w+60)+k*2,input,w*j,w);
                SceneTracker.Frame frame=t.update(input,w,h,1000+130*k,260,rot,true,true,0);
                if(k==0){assertEquals(0,frame.verified);assertTrue(frame.target>=0);}
                peak=Math.max(peak,frame.verified);cells=Math.max(cells,frame.faces.size());
            }
            android.util.Log.i("RoadLensCheck","synthetic flow points="+peak+" faces="+cells);
            assertTrue(peak>=12);assertTrue(cells>0);
            SceneTracker.Frame blank=t.update(new byte[w*h],w,h,2700,260,rot,false,true,0);
            assertEquals(0,blank.verified);assertEquals(-1,blank.target);
            t.reset();
            for(int k=0;k<7;k++)assertEquals(0,t.update(input,w,h,3000+130*k,260,null,true,true,0).verified);
            assertEquals(0,t.update(input,w,h,5000,260,rot,false,false,0).clear);
        }finally{t.reset();}
    }
}
