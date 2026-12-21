package cn.roadlens;

import java.util.Arrays;

/** Pure Java. One instance per take, in capture order. No time- or frame-count scores. */
public final class Vision {
    public static final int W=320, H=180;
    public static final double MAX_TURN=38, MAX_SPEED=2.4, MIN_TEXTURE=11, 
            CLIP_DARK=.48, CLIP_LIGHT=.56, MIN_EDGE=15, DETAIL_RATIO=.43;
    public static final int MIN_MATCH=4, MIN_ZONES=3;
    private int[] previous;
    private long previousTime;
    private double recentEdge;
    public static final class Result {
        public double mean, dark, light, contrast, edge, edgeThreshold, motion=Double.NaN, diff=Double.NaN;
        public int candidates, inliers, zones;
        public boolean repeat, linked;
        public String issue="";
        public String warning() {
            if (!issue.isEmpty()) return issue;
            if (repeat) return "画面重复，请沿路缓慢移动";
            if (!linked) return "相邻画面关联不足，放慢移动并带入纹理";
            return "";
        }
    }

    public Result measure(int[] y, long ms, double turn, double speed) {
        if(y.length!=W*H) throw new IllegalArgumentException("Expected 320 x 180 luminance");
        Result r=new Result();
        long sum=0, sq=0, lap=0, change=0;
        int n=0;
        boolean pair=previous!=null && ms>previousTime && ms-previousTime<=1500;
        for(int j=2;j<H-2;j+=2) for(int i=2;i<W-2;i+=2) {
            int k=j*W+i,v=y[k];
            sum+=v; sq+=v*v;
            if(v<=21)r.dark++; if(v>=233)r.light++;
            int a=4*v-y[k-1]-y[k+1]-y[k-W]-y[k+W];
            lap+=a*a; n++;
            if(pair)change+=Math.abs(v-previous[k]);
        }
        r.mean=sum/(double)n; r.dark/=n; r.light/=n;
        r.contrast=Math.sqrt(Math.max(0,sq/(double)n-r.mean*r.mean));
        r.edge=Math.sqrt(lap/(double)n);
        r.edgeThreshold=Math.max(Math.min(MIN_EDGE,6+.18*r.contrast),Math.min(30,recentEdge*DETAIL_RATIO));
        if(turn>MAX_TURN)r.issue="转动过快，请放缓转身";
        else if(speed>MAX_SPEED)r.issue="移动过快，请慢走";
        else if(r.dark>CLIP_DARK||r.mean<32)r.issue="画面过暗";
        else if(r.light>CLIP_LIGHT||r.mean>222)r.issue="大面积高光，调整取景";
        else if(r.contrast<MIN_TEXTURE)r.issue="纹理太少，清晰度未知";
        else if(r.edge<r.edgeThreshold)r.issue="疑似模糊，停稳并检查对焦";
        if(r.contrast>=MIN_TEXTURE&&r.dark<CLIP_DARK&&r.light<CLIP_LIGHT) {
            recentEdge=recentEdge==0?r.edge:.91*recentEdge+.09*r.edge;
        }
        if(pair) {
            r.diff=change/(double)n;
            if(r.issue.isEmpty())match(previous,y,r);
            r.repeat=r.diff<2.4 || (r.linked && r.motion<1.5 && r.diff<6.0);
        }
        previous=y; previousTime=ms;
        return r;
    }

    // In each grid cell select the strongest two-axis texture. Search small blocks,
    // reject non-unique matches and keep the largest coherent translation cluster.
    private static void match(int[] a,int[] b, Result r) {
        int[] dx=new int[24],dy=new int[24],zone=new int[24];
        int count=0;
        for(int row=0;row<4;row++)for(int col=0;col<6;col++){
            int best=0,k=0;
            for(int yy=26+row*32;yy<56+row*32;yy+=3)
                for(int xx=28+col*44;xx<70+col*44;xx+=3){
                    int p=yy*W+xx;
                    int gx=a[p+1]-a[p-1],gy=a[p+W]-a[p-W];
                    int hx=a[p+2*W+3]-a[p+2*W+1],hy=a[p+3*W+2]-a[p+W+2];
                    int texture=Math.abs(gx*hy-hx*gy);
                    if(texture>best){k=p;best=texture;}
                }
            if(best<290)continue;
            r.candidates++;
            int s1=100000,s2=100000,bx=0,by=0;
            for(int v=-18;v<=18;v+=2)for(int u=-22;u<=22;u+=2){
                int err=distance(a,b,k,u,v,s2);
                if(err<s1){s2=s1;s1=err;bx=u;by=v;}
                else if(err<s2)s2=err;
            }
            int cx=bx,cy=by;
            for(int v=cy-1;v<=cy+1;v++)for(int u=cx-1;u<=cx+1;u++){
                int err=distance(a,b,k,u,v,s1);
                if(err<s1){s1=err;bx=u;by=v;}
            }
            if(s1>25*26||s1+12>=.91*s2)continue;
            dx[count]=bx;dy[count]=by;zone[count++]=1<<(row/2*3+col/2);
        }
        double[] shifts=new double[count];
        for(int i=0;i<count;i++){
            int n=0,mask=0;
            for(int j=0;j<count;j++)if(Math.abs(dx[i]-dx[j])<=4&&Math.abs(dy[i]-dy[j])<=4){
                shifts[n++]=Math.hypot(dx[j],dy[j]); mask|=zone[j];
            }
            if(n>r.inliers||(n==r.inliers&&Integer.bitCount(mask)>r.zones)){
                Arrays.sort(shifts,0,n);r.inliers=n;r.zones=Integer.bitCount(mask);r.motion=shifts[n/2];
            }
        }
        r.linked=r.inliers>=MIN_MATCH && r.zones>=MIN_ZONES;
    }
    private static int distance(int[] a,int[] b,int p,int u,int v,int limit){
        int d=0,q=p+v*W+u;
        for(int y=-4*W;y<=4*W;y+=2*W)for(int x=-4;x<=4;x+=2) {
            d+=Math.abs(a[p+y+x]-b[q+y+x]); if(d>limit)return d;
        }
        return d;
    }

    public static long fingerprint(int[] y){
        long h=0;
        for(int j=0;j<8;j++)for(int i=0;i<8;i++){
            int k=(10+22*j)*W+10+i*37;
            int delta=0;
            for(int a=0;a<8;a+=2)for(int b=0;b<8;b+=2)
                delta+=y[k+a*W+b]-y[k+a*W+b+18];
            h=(h<<1)|(delta>0?1:0);
        }
        return h;
    }
}
