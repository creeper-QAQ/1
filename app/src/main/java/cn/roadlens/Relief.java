package cn.roadlens;

import java.io.*;
import java.util.*;
import org.json.*;
import static java.lang.Math.*;

/** Local height field. Row zero is south, columns point east. The lowest sample is local Z=0. */
final class Relief {
    final int cols,rows;
    final double[] meters;
    final double west,south,east,north,low,high;
    final String source;
    double left,bottom,dx,dy;
    Relief(double w,double s,double e,double n,int cols,int rows,double[] data,String source)throws IOException{
        if(!(w>=-180&&w<e&&e<=180&&s>=-85&&s<n&&n<=85)||cols<2||rows<2||cols>101||rows>101||
            cols*rows!=data.length||e-w>1||n-s>.25)throw new IOException("高程网格范围或尺寸错误");
        west=w;south=s;east=e;north=n;this.cols=cols;this.rows=rows;
        this.source=source.length()>80?"local":source;meters=data.clone();
        double a=Double.POSITIVE_INFINITY,b=-a;
        for(double z:data){
            if(!(z>=-1000&&z<=9500))throw new IOException("高程数据有空洞，保留原地形");
            a=min(a,z);b=max(b,z);
        }
        low=a;high=b;
    }
    static Relief read(JSONObject j)throws Exception{
        JSONArray box=j.getJSONArray("bbox"),data=j.getJSONArray("meters");
        if(data.length()>10201)throw new IOException("网格过大");
        double[] z=new double[data.length()];for(int i=0;i<z.length;i++)z[i]=data.getDouble(i);
        return new Relief(box.getDouble(0),box.getDouble(1),box.getDouble(2),box.getDouble(3),
            j.getInt("columns"),j.getInt("rows"),z,j.optString("source","local"));
    }
    JSONObject json()throws Exception{
        return new JSONObject().put("bbox",new JSONArray(new double[]{west,south,east,north}))
            .put("columns",cols).put("rows",rows).put("meters",new JSONArray(meters)).put("datumM",low)
            .put("order","south_to_north_west_to_east").put("source",source);
    }
    void bind(Campus m)throws Exception{
        if(!m.anchored){m.lon=(west+east)*.5;m.lat=(north+south)*.5;m.anchored=true;}
        Campus.V a=m.point(south,west),b=m.point(north,east);
        left=a.x;bottom=a.y;dx=(b.x-a.x)/(cols-1);dy=(b.y-a.y)/(rows-1);
        if(!(dx>=.1&&dy>=.1&&max(max(abs(a.x),abs(a.y)),max(abs(b.x),abs(b.y)))<=25000))
            throw new IOException("高程与街区范围不符");
        m.minX=min(m.minX,a.x);m.minY=min(m.minY,a.y);m.maxX=max(m.maxX,b.x);m.maxY=max(m.maxY,b.y);
    }
    boolean covers(Fence f){
        for(double[] p:f.ring)if(p[0]<west||p[0]>east||p[1]<south||p[1]>north)return false;
        return true;
    }
    boolean inside(double x,double y){return x>=left&&y>=bottom&&x<=left+(cols-1)*dx&&y<=bottom+(rows-1)*dy;}
    Campus.V vertex(int k){return new Campus.V(-1,left+(k%cols)*dx,bottom+(k/cols)*dy);}
    double at(int k){return meters[k]-low;}
    // Same SW–NE diagonal as in the OBJ. Outside use the edge, never extrapolate a slope.
    double height(double x,double y){
        double a=min(cols-1,max(0,(x-left)/dx)),b=min(rows-1,max(0,(y-bottom)/dy));
        int i=min(cols-2,(int)a),j=min(rows-2,(int)b),k=j*cols+i;
        a-=i;b-=j;
        return (1-max(a,b))*at(k)+min(a,b)*at(k+cols+1)+(a>b?(a-b)*at(k+1):(b-a)*at(k+cols));
    }
    double range(double x,double y,double ux,double uy,double uz,double limit){
        double eye=height(x,y)+WorldLens.EYE;
        double step=max(.5,min(4,min(dx,dy)*.33)),prev=0;
        while(prev<limit){
            double t=min(limit,prev+step);
            if(eye+t*uz<=height(x+ux*t,y+uy*t)){
                for(int i=0;i<12;i++){
                    double mid=(t+prev)*.5;
                    if(eye+mid*uz<=height(x+ux*mid,y+uy*mid))t=mid;else prev=mid;
                }
                return t;
            }
            prev=t;
        }
        return Double.POSITIVE_INFINITY;
    }
    String summary(){return String.format(Locale.CHINA,"地势 %.1f–%.1f m  ·  高差 %.1f m",low,high,high-low);}

    // Sample a bounded set of 256×256 Terrarium tiles at pixel centres, including across tile seams.
    interface Tiles {int[] load(int z,int x,int y)throws Exception;}
    static double decode(int rgb)throws IOException{
        double value=((rgb>>16)&255)*256+((rgb>>8)&255)+(rgb&255)/256.0-32768;
        if((rgb>>>24)!=255||value < -1000||value>9500)throw new IOException("高程图有缺测值");
        return value;
    }
    static final class Sampler {
        final Tiles src;
        final Map<Long,int[]> cache=new HashMap<>();
        final int level;
        Sampler(Tiles src,int level){this.src=src;this.level=level;}
        double pixel(int x,int y)throws Exception{
            int a=x>>8,b=y>>8;
            if(a<0||b<0||a>=1<<level||b>=1<<level)throw new IOException("高程图超界");
            long k=((long)a<<32)|b;
            int[] data=cache.get(k);
            if(data==null){
                if(cache.size()>=9)throw new IOException("范围过大，请缩小围栏");
                data=src.load(level,a,b);
                if(data==null||data.length!=65536)throw new IOException("高程图尺寸错误");
                cache.put(k,data);
            }
            return decode(data[(y&255)*256+(x&255)]);
        }
        double sample(double lon,double lat)throws Exception{
            int span=256<<level;
            double a=MapGrid.x(lon)*span-.5,b=MapGrid.y(lat)*span-.5;
            int i=(int)floor(a),j=(int)floor(b);a-=i;b-=j;
            return (1-b)*((1-a)*pixel(i,j)+a*pixel(i+1,j))+b*((1-a)*pixel(i,j+1)+a*pixel(i+1,j+1));
        }
    }
    static Relief download(Fence f,Tiles src)throws Exception{
        double[] box=District.bounds(f,32);
        double width=(box[2]-box[0])*f.metresLon,height=(box[3]-box[1])*Route.M;
        int cols=min(89,1+(int)ceil(width/24)),rows=min(89,1+(int)ceil(height/24));
        int level=13;
        while(level>8&&max(MapGrid.x(box[2])-MapGrid.x(box[0]),MapGrid.y(box[1])-MapGrid.y(box[3]))*(1<<level)>1.8)level--;
        Sampler fetch=new Sampler(src,level);
        double[] z=new double[cols*rows];
        for(int j=0;j<rows;j++)for(int i=0;i<cols;i++){
            double lon=box[0]+(box[2]-box[0])*i/(cols-1),lat=box[1]+(box[3]-box[1])*j/(rows-1);
            z[j*cols+i]=round(fetch.sample(lon,lat)*100)/100d;
        }
        return new Relief(box[0],box[1],box[2],box[3],cols,rows,z,"Mapzen Terrain Tiles / Terrarium z"+level);
    }
}
