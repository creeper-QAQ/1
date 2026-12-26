package cn.roadlens;

import static java.lang.Math.*;

/** Fractional positions in the Web Mercator XYZ tile grid. */
final class MapGrid {
    static double x(double lon){return (lon+180)/360;}
    static double y(double lat){double p=toRadians(max(-85.05112878,min(85.05112878,lat)));return .5-log(tan(PI/4+p*.5))/(2*PI);}
    static double lon(double x){return x*360-180;}
    static double lat(double y){return toDegrees(atan(sinh((1-2*y)*PI)));}
    static String url(int provider,int z,int x,int y,String key){
        if(z<0||z>19||x<0||y<0||x>=1<<z||y>=1<<z)throw new IllegalArgumentException("瓦片超界");
        if(provider==1)return "https://tile.openstreetmap.org/"+z+"/"+x+"/"+y+".png";
        if(provider!=2||z>18||key==null||!key.matches("[A-Za-z0-9_-]{16,128}"))throw new IllegalArgumentException("请检查天地图服务密钥");
        return "https://t0.tianditu.gov.cn/img_w/wmts?SERVICE=WMTS&REQUEST=GetTile&VERSION=1.0.0&LAYER=img&STYLE=default&TILEMATRIXSET=w&FORMAT=tiles&TILEMATRIX="+z+"&TILEROW="+y+"&TILECOL="+x+"&tk="+key;
    }
}
