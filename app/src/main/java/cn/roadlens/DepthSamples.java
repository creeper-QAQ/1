package cn.roadlens;

import android.media.Image;
import com.google.ar.core.*;
import com.google.ar.core.exceptions.NotYetAvailableException;
import java.nio.*;
import static java.lang.Math.*;

/** Transform the same display grid into both camera images, while the frame is current. */
final class DepthSamples {
    static final class Plane {
        final int row,step,origin;
        final ByteBuffer bytes;
        Plane(Image image,int index){
            Image.Plane p=image.getPlanes()[index];
            row=p.getRowStride();step=p.getPixelStride();bytes=p.getBuffer().duplicate().order(ByteOrder.LITTLE_ENDIAN);origin=bytes.position();
        }
        int byteAt(int x,int y){return bytes.get(origin+row*y+x*step)&255;}
        int mm(int x,int y){return bytes.getShort(origin+row*y+x*step)&65535;}
    }
    final int w,h;
    final float[] ndc,uv,cpu;
    long lastRaw=-1,lastDense=-1;
    boolean denseFresh;
    static int channel(int a){return max(0,min(255,a));}
    DepthSamples(boolean portrait){
        w=portrait?32:56;h=portrait?56:32;
        ndc=new float[w*h*2];cpu=new float[ndc.length];uv=new float[ndc.length];
        for(int i=0;i<w*h;i++){ndc[i*2]=2*(i%w+.5f)/w-1;ndc[2*i+1]=1-2*(i/w+.5f)/h;}
    }
    static int[] luma(Image image){
        Plane y=new Plane(image,0);int[] pixels=new int[Vision.W*Vision.H];
        for(int j=0;j<Vision.H;j++)for(int i=0;i<Vision.W;i++)pixels[j*Vision.W+i]=y.byteAt(i*image.getWidth()/Vision.W,j*image.getHeight()/Vision.H);
        return pixels;
    }
    static boolean support(Plane raw,Plane confidence,int x,int y,int w,int h,int z){
        for(int j=max(0,y-2);j<=min(h-1,y+2);j++)for(int i=max(0,x-2);i<=min(w-1,x+2);i++){
            if(confidence.byteAt(i,j)>=102&&abs(raw.mm(i,j)-z)<65+z*.045)return true;
        }
        return false;
    }
    boolean fresh;
    RoomMesh.Scan depth(Frame f,Image photo,float[] local,long t)throws NotYetAvailableException{
        f.transformCoordinates2d(Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES,ndc,Coordinates2d.TEXTURE_NORMALIZED,uv);
        f.transformCoordinates2d(Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES,ndc,Coordinates2d.IMAGE_PIXELS,cpu);
        CameraIntrinsics in=f.getCamera().getImageIntrinsics();
        float[] center=in.getPrincipalPoint(),focus=in.getFocalLength();
        RoomMesh.Scan out=new RoomMesh.Scan(w,h,local,t);
        fresh=false;denseFresh=false;
        Image raw=null,conf=null;
        try(Image dep=f.acquireDepthImage16Bits()){
            int dw=dep.getWidth(),dh=dep.getHeight();
            denseFresh=dep.getTimestamp()!=lastDense;lastDense=dep.getTimestamp();
            Plane values=new Plane(dep,0),measured=null,certainty=null;
            try{
                raw=f.acquireRawDepthImage16Bits();
                conf=f.acquireRawDepthConfidenceImage();
                if(raw.getWidth()==conf.getWidth()&&raw.getHeight()==conf.getHeight()){
                    measured=new Plane(raw,0);certainty=new Plane(conf,0);
                    fresh=raw.getTimestamp()!=lastRaw;lastRaw=raw.getTimestamp();
                }
            }catch(NotYetAvailableException ignored){/* Estimated shape only. */}
            Plane yp=new Plane(photo,0),up=new Plane(photo,1),vp=new Plane(photo,2);
            for(int i=0;i<w*h;i++){
                int a=i*2,x=(int)(uv[a]*dw),y=(int)(uv[a+1]*dh),u=(int)cpu[a],v=(int)cpu[a+1];
                if(x<0||x>=dw||y<0||y>=dh||u<0||v<0||u>=photo.getWidth()||v>=photo.getHeight())continue;
                int mm=values.mm(x,y);if(mm<240||mm>7500)continue;
                int l=yp.byteAt(u,v),cb=up.byteAt(u/2,v/2)-128,cr=vp.byteAt(u/2,v/2)-128;
                int rgb=(channel(l+(359*cr>>8))<<16)|(channel(l-((88*cb+183*cr)>>8))<<8)|channel(l+(454*cb>>8));
                out.sample(i,mm*.001f,(cpu[a]-center[0])/focus[0],(cpu[a+1]-center[1])/focus[1],rgb,
                    l>18&&l<240&&measured!=null&&support(measured,certainty,
                       (int)(uv[a]*raw.getWidth()),(int)(uv[a+1]*raw.getHeight()),raw.getWidth(),raw.getHeight(),mm));
            }
        }finally{
            if(conf!=null)conf.close();if(raw!=null)raw.close();
        }
        return out;
    }
}
