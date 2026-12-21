package cn.roadlens;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class ParallaxTest {
    static double[] basis={1,0,0,0,1,0,0,0,1};
    static double[] ray(double x,double y){return Parallax.ray(x,y,400,300,330,basis);}
    private List<Parallax.Pair> scene(double baseline,boolean movingSubset){
        List<Parallax.Pair> all=new ArrayList<>();
        for(int y=20;y<300;y+=22)for(int x=50;x<400;x+=25){
            double v=x-330*baseline/(4+(x%30)/10.);
            if(movingSubset&&(x>186||y>132))v=x;
            all.add(new Parallax.Pair(all.size(),ray(x,y),ray(v,y),v,y));
        }
        return all;
    }
    @Test public void lateralBaselineHasCheiralityAndLowRayError(){
        List<Parallax.Pair> s=scene(.48,false),yes=Parallax.solve(s,330,400,300);
        assertTrue(yes.size()>120);
        for(Parallax.Pair a:yes){assertTrue(a.depth>1);assertTrue(a.err<.01);}
    }
    @Test public void noDepthFromCopiesOrTinyBaselines(){
        assertTrue(Parallax.solve(scene(0,false),330,400,300).isEmpty());
        assertTrue(Parallax.solve(scene(.015,false),330,400,300).isEmpty());
    }
    @Test public void localizedMovingForegroundCannotDefineCameraTranslation(){
        assertTrue(Parallax.solve(scene(.5,true),330,400,300).isEmpty());
    }
    @Test public void rotatedCameraWithSameOpticalCentreGivesNoParallax(){
        double a=.18,c=Math.cos(a),s=Math.sin(a);
        double[] rot={c,0,s,0,1,0,-s,0,c};List<Parallax.Pair> all=new ArrayList<>();
        for(int i=30;i<380;i+=15)for(int j=30;j<285;j+=35){
            double[] u=ray(i,j);double z=s*u[0]+c*u[2];
            double x=200+330*(c*u[0]-s*u[2])/z,y=150+330*u[1]/z;
            double[] v=Parallax.ray(x,y,400,300,330,rot);
            all.add(new Parallax.Pair(all.size(),u,v,x,y));
        }
        assertTrue(Parallax.solve(all,330,400,300).isEmpty());
    }
    @Test public void displayRollPreservesBackAxis(){
        for(int i=0;i<4;i++){
            double[] r=Parallax.basis(new float[]{1,0,0,0,1,0,0,0,1},i);
            assertArrayEquals(new double[]{0,0,-1},Parallax.ray(200,150,400,300,330,r),1e-6);
        }
    }
}
