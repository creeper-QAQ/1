package cn.roadlens;

import android.graphics.*;
import static java.lang.Math.*;

/** Shaded height mesh and metre contours, shared by the orbit view and the compact field map. */
final class ReliefPainter {
    interface Project {
        float sx(Campus.V point);
        float sy(Campus.V point,double z);
    }
    final Relief grid;
    final Campus.V[] nodes;
    final float[] x,y;
    final int[] color;
    final Path path=new Path();
    final Paint pen=new Paint();
    final double step;
    ReliefPainter(Relief g){
        grid=g;nodes=new Campus.V[g.meters.length];x=new float[nodes.length];y=new float[nodes.length];
        color=new int[nodes.length];step=max(1,ceil((g.high-g.low)/9));
        for(int k=0;k<nodes.length;k++){
            nodes[k]=g.vertex(k);
            if(k%g.cols==g.cols-1||k+g.cols>=nodes.length)continue;
            double u=g.at(k+1)-g.at(k),v=g.at(k+g.cols)-g.at(k);
            double t=(g.at(k)+g.at(k+1)+g.at(k+g.cols)+g.at(k+g.cols+1))*.25/max(2,g.high-g.low);
            int s=(int)max(-20,min(20,45*(u/g.dx-v/g.dy)));
            color[k]=Color.rgb(31+(int)(56*t)+s,69+(int)(36*t)+s,70+(int)(6*t)+s);
        }
    }
    void draw(Canvas c,Project proj,boolean small){
        int w=c.getWidth(),h=c.getHeight(),cols=grid.cols;
        int stride=small?max(1,max(grid.rows,cols)/28):1;
        for(int j=0;;j=min(grid.rows-1,j+stride)){
            for(int i=0;;i=min(cols-1,i+stride)){
                int k=j*cols+i;
                x[k]=proj.sx(nodes[k]);y[k]=proj.sy(nodes[k],grid.at(k));
                if(i==cols-1)break;
            }
            if(j==grid.rows-1)break;
        }
        pen.setStyle(Paint.Style.FILL_AND_STROKE);pen.setStrokeWidth(1);
        for(int j=0;j<grid.rows-1;j+=stride)for(int i=0;i<cols-1;i+=stride){
            int a=j*cols+i,b=j*cols+min(i+stride,cols-1),d=min(grid.rows-1,j+stride)*cols+i,e=d+(b-a);
            if((max(max(x[a],x[b]),max(x[d],x[e]))<0)||(min(min(x[a],x[b]),min(x[d],x[e]))>w)||
               (max(max(y[a],y[b]),max(y[d],y[e]))<0)||(min(min(y[a],y[b]),min(y[d],y[e]))>h))continue;
            path.rewind();path.moveTo(x[a],y[a]);path.lineTo(x[b],y[b]);path.lineTo(x[e],y[e]);path.lineTo(x[d],y[d]);path.close();
            pen.setColor(color[a]);c.drawPath(path,pen);
        }
        if(small||grid.high-grid.low<1)return;
        pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(1.25f);pen.setColor(0x72b6d4ad);
        path.rewind();
        for(int j=0;j<grid.rows-1;j++)for(int i=0;i<cols-1;i++){
            int k=j*cols+i;
            contour(k,k+1,k+cols+1);contour(k,k+cols+1,k+cols);
        }
        c.drawPath(path,pen);
    }
    void contour(int a,int b,int c){
        if(grid.meters[a]>grid.meters[b]){int t=a;a=b;b=t;}
        if(grid.meters[b]>grid.meters[c]){int t=b;b=c;c=t;}
        if(grid.meters[a]>grid.meters[b]){int t=a;a=b;b=t;}
        double lo=grid.meters[a],mid=grid.meters[b],hi=grid.meters[c];
        for(double z=(floor(lo/step)+1)*step;z<hi;z+=step){
            float t=(float)((z-lo)/(hi-lo));path.moveTo(x[a]+t*(x[c]-x[a]),y[a]+t*(y[c]-y[a]));
            int from=z<=mid?a:b,to=z<=mid?b:c;
            t=(float)((z-grid.meters[from])/(grid.meters[to]-grid.meters[from]));
            path.lineTo(x[from]+t*(x[to]-x[from]),y[from]+t*(y[to]-y[from]));
        }
    }
    static int cover(Campus.Area a,int fallback){
        switch(a.cover){
            case "water":return 0xff3383a3;
            case "pitch":case "playground":return 0xffaa855c;
            case "":return fallback;
            default:return 0xff3f875c;
        }
    }
}
