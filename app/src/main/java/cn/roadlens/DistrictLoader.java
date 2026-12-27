package cn.roadlens;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.HttpsURLConnection;
import android.graphics.*;
import org.json.*;
import java.util.function.Consumer;

/** Only user-initiated, small, one-shot imports. No service is contacted during preview or capture. */
final class DistrictLoader {
    interface Data extends Relief.Tiles {JSONObject ways(Fence fence)throws Exception;}
    static final int MAX=6*1024*1024;
    static class Online implements Data {
        static final String[] HOSTS={"overpass.private.coffee","overpass-api.de"};
        final int primary;
        final boolean allowSecondary;
        String used="";
        volatile boolean cancelled;
        Online(){this(0,true);}
        Online(int primary,boolean allowSecondary){
            this.primary=primary==1?1:0;this.allowSecondary=allowSecondary;
        }
        static final class Offline extends IOException {
            Offline(){super("服务暂时不可用");}
        }
        volatile HttpsURLConnection running;
        final long deadline=android.os.SystemClock.elapsedRealtime()+58000;
        void cancel(){
            cancelled=true;
            HttpsURLConnection connection=running;
            if(connection!=null)new Thread(connection::disconnect,"cancel-import").start();
        }
        byte[] get(String url,String post,int limit)throws Exception{
            if(cancelled||android.os.SystemClock.elapsedRealtime()>deadline)throw new IOException("导入超时");
            HttpsURLConnection c=(HttpsURLConnection)new URL(url).openConnection();
            running=c;
            try{
                c.setUseCaches(false);c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(6500);c.setReadTimeout(post==null?9000:24500);
                c.setRequestProperty("User-Agent",MapTiles.PRODUCT);
                if(post!=null){
                    byte[] data=("data="+URLEncoder.encode(post,"UTF-8")).getBytes(StandardCharsets.UTF_8);
                    c.setRequestMethod("POST");c.setDoOutput(true);c.setFixedLengthStreamingMode(data.length);
                    c.setRequestProperty("Content-Type","application/x-www-form-urlencoded; charset=UTF-8");
                    try(OutputStream out=c.getOutputStream()){out.write(data);}
                }
                int code=c.getResponseCode();
                if(code==502||code==503||code==504)throw new Offline();
                if(code!=200)throw new IOException(code==429?"请求频繁，请稍后再试":"服务响应 "+code);
                if(c.getContentLength()>limit)throw new IOException("数据过大，请缩小范围");
                try(InputStream in=c.getInputStream()){return read(in,limit);}
            }finally{running=null;c.disconnect();}
        }
        @Override public JSONObject ways(Fence f)throws Exception{
            String query=District.query(f);
            for(int i=0;i<2;i++){
                if(cancelled)throw new IOException("已取消");
                String host=HOSTS[i==0?primary:1-primary];
                try{
                    byte[] data=get("https://"+host+"/api/interpreter",query,MAX);
                    JSONObject out=new JSONObject(new String(data,StandardCharsets.UTF_8));
                    used=host;return out;
                }catch(UnknownHostException|SocketException|SocketTimeoutException|Offline e){
                    if(i>0||!allowSecondary||cancelled)throw e;
                }
            }
            throw new Offline();
        }
        @Override public int[] load(int z,int x,int y)throws Exception{
            byte[] data=get("https://elevation-tiles-prod.s3.amazonaws.com/terrarium/"+z+"/"+x+"/"+y+".png",null,524288);
            return pixels(data);
        }
    }
    static int[] pixels(byte[] data)throws IOException{
        BitmapFactory.Options opts=new BitmapFactory.Options();opts.inJustDecodeBounds=true;
        BitmapFactory.decodeByteArray(data,0,data.length,opts);
        if(opts.outWidth!=256||opts.outHeight!=256)throw new IOException("高程响应不是 256 像素网格");
        opts.inJustDecodeBounds=false;opts.inScaled=false;opts.inPreferredConfig=Bitmap.Config.ARGB_8888;
        Bitmap bitmap=BitmapFactory.decodeByteArray(data,0,data.length,opts);
        if(bitmap==null)throw new IOException("无法解码高程");
        int[] pixels=new int[65536];
        try{bitmap.getPixels(pixels,0,256,0,0,256,256);}finally{bitmap.recycle();}
        return pixels;
    }
    static byte[] read(InputStream stream,int limit)throws Exception{
        if(stream==null)throw new IOException("文件无法读取");
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] buf=new byte[16384];int n;
        while((n=stream.read(buf))!=-1){
            if(n+out.size()>limit)throw new IOException("数据过大，请拆分街区");
            out.write(buf,0,n);
        }
        return out.toByteArray();
    }
    static String issue(Exception e){
        if(e instanceof UnknownHostException||e instanceof ConnectException)return "网络不可达";
        if(e instanceof SocketTimeoutException)return "请求超时";
        if(e instanceof IOException&&e.getMessage()!=null&&!e.getMessage().matches(".*[A-Za-z]{3,}.*"))return e.getMessage();
        return "连接或数据格式异常";
    }
    static District fetch(Fence f,JSONObject current,Data source,boolean ways,boolean terrain,Consumer<String> progress)throws Exception{
        District.bounds(f,0);
        District result=new District(f,current);
        if(ways){
            progress.accept("读取道路、建筑和场地");
            try{
                result.addOsm(source.ways(f));
                if(source instanceof Online){
                    Online web=(Online)source;
                    if(result.changed())result.base.put("osmService",web.used);
                    if(!web.used.equals(Online.HOSTS[web.primary]))result.warnings.add("已改用备用服务 "+web.used);
                }
                result.validate();
            }catch(Exception e){
                result=new District(f,current);
                result.warnings.add("路网与建筑未加入 · "+issue(e));
            }
        }
        if(terrain){
            progress.accept("读取高程，生成起伏地面");
            try{result.addTerrain(Relief.download(f,source));}
            catch(Exception e){result.warnings.add("地形未更新 · "+issue(e));}
        }
        result.validate();return result;
    }
    static District local(Fence f,JSONObject current,InputStream input)throws Exception{
        JSONObject data=new JSONObject(new String(read(input,MAX),StandardCharsets.UTF_8));
        District result=new District(f,current);
        if(data.has("elements"))result.addOsm(data);
        if(data.has("roadlensTerrain"))result.addTerrain(Relief.read(data.getJSONObject("roadlensTerrain")));
        if(!data.has("elements")&&!data.has("roadlensTerrain"))throw new IOException("需要带 geometry 的 Overpass JSON 或 roadlensTerrain 高程网格");
        result.validate();return result;
    }
    static synchronized void commit(File road,District draft,String before)throws Exception{
        File base=SurveyMap.base(road);
        Fence saved=FenceFile.load(road);
        if(!java.util.Objects.equals(before,base.isFile()?Archive.read(base):null)||saved==null||
            !saved.json().toString().equals(draft.fence.json().toString()))
            throw new IOException("底图或围栏已变化，请重新生成");
        if(!draft.changed())throw new IOException("没有可保存的新数据");
        draft.validate();
        Archive.write(new File(base.getParentFile(),"SOURCES.txt"),MapCredits.TEXT);
        Archive.write(base,draft.base.toString());
    }
}
