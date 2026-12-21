package cn.roadlens;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;

public class VisionTest {
    private static int[] flat(int x){int[] a=new int[320*180];Arrays.fill(a,x);return a;}
    private static int[] texture(){
        Random rand=new Random(19);int[] a=flat(0);
        for(int i=0;i<a.length;i++)a[i]=35+rand.nextInt(180);
        return a;
    }
    @Test public void differentiateRisk(){
        Vision v=new Vision();
        assertTrue(v.measure(flat(15),0,0,0).issue.contains("暗"));
        assertTrue(v.measure(flat(240),400,0,0).issue.contains("高光"));
        assertTrue(v.measure(flat(116),800,0,0).issue.contains("纹理"));
        assertTrue(v.measure(texture(),1200,55,0).issue.contains("转动"));
        assertTrue(v.measure(texture(),1600,0,4).issue.contains("移动"));
        int[] ramp=flat(0);
        for(int i=0;i<ramp.length;i++)ramp[i]=40+(i%320)/2;
        assertTrue(v.measure(ramp,2100,0,0).issue.contains("模糊"));
    }
    @Test public void matchMeasuredDisplacementAndRejectStill(){
        int[] a=texture(),b=a.clone();
        System.arraycopy(a,0,b,6,a.length-6);
        Vision v=new Vision();
        assertFalse(v.measure(a,10,0,0).linked);
        Vision.Result moved=v.measure(b,390,0,0);
        assertTrue(moved.linked);assertEquals(6,moved.motion,.01);
        assertFalse(moved.repeat);
        assertTrue(v.measure(b,820,0,0).repeat);
        assertFalse(v.measure(a,3900,0,0).linked);
    }
    @Test public void unrelatedIsNotOverlap(){
        int[] a=texture(),b=texture();
        for(int i=0;i<b.length;i++)b[i]=255-b[i];
        Vision v=new Vision();v.measure(a,100,0,0);
        assertFalse(v.measure(b,600,0,0).linked);
    }
}
