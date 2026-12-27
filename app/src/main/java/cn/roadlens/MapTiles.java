package cn.roadlens;

import android.content.Context;
import android.graphics.*;
import android.net.http.HttpResponseCache;
import android.os.*;
import android.util.LruCache;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.HttpsURLConnection;

/** Start HTTPS only after the user selects an online layer. Request the resting viewport only. */
final class MapTiles {
    static final String PRODUCT="RoadLens/0.5.0 (Android; +https://github.com/creeper-QAQ/1)";
    static final int OSM=1,IMAGE=2;
    static final class Tile {
        final int z,x,y;
        final String id;
        Tile(int z,int x,int y){this.z=z;this.x=x;this.y=y;id=z+"/"+x+"/"+y;}
    }
    interface Source { Bitmap fetch(Tile tile)throws Exception; }
    static final class Network implements Source {
        final int layer;
        final String key;
        final File cache;
        Network(Context c,int layer,String key){this.layer=layer;this.key=key;cache=new File(c.getCacheDir(),"street-http");}
        private static synchronized void ensureCache(File dir)throws IOException{
            if(HttpResponseCache.getInstalled()==null)HttpResponseCache.install(dir,64L*1024*1024);
        }
        @Override public Bitmap fetch(Tile tile)throws Exception{
            if(layer==OSM)ensureCache(cache);
            URL url=new URL(MapGrid.url(layer,tile.z,tile.x,tile.y,key));
            HttpsURLConnection h=(HttpsURLConnection)url.openConnection();
            h.setConnectTimeout(6500);h.setReadTimeout(8500);
            h.setRequestProperty("User-Agent",PRODUCT);
            h.setRequestProperty("Accept","image/png,image/jpeg");
            h.setUseCaches(layer==OSM);h.setInstanceFollowRedirects(false);
            try{
                int status=h.getResponseCode();
                if(status!=200)throw new Refused(status);
                if(h.getContentLength()>2097152)throw new IOException();
                try(InputStream in=new BufferedInputStream(h.getInputStream());ByteArrayOutputStream out=new ByteArrayOutputStream()){
                    byte[] buf=new byte[8192];int n;
                    while((n=in.read(buf))!=-1){if(n+out.size()>2097152)throw new IOException();out.write(buf,0,n);}
                    byte[] bytes=out.toByteArray();
                    BitmapFactory.Options opts=new BitmapFactory.Options();opts.inJustDecodeBounds=true;
                    BitmapFactory.decodeByteArray(bytes,0,bytes.length,opts);
                    if(opts.outWidth!=256||opts.outHeight!=256)throw new IOException();
                    Bitmap bitmap=BitmapFactory.decodeByteArray(bytes,0,bytes.length);
                    if(bitmap==null)throw new IOException();return bitmap;
                }
            }finally{h.disconnect();}
        }
    }
    static final class Refused extends IOException {final int code;Refused(int status){code=status;}}
    final Handler main=new Handler(Looper.getMainLooper());
    final ExecutorService pool=Executors.newFixedThreadPool(2);
    final LruCache<String,Bitmap> images=new LruCache<>(56);
    final Set<String> failed=new HashSet<>(),pending=new HashSet<>();
    final Map<String,Tile> visible=new LinkedHashMap<>();
    final Runnable redraw;
    final Source source;
    boolean closed,paused,denied;
    String problem="";
    int running;
    MapTiles(Source source,Runnable redraw){this.source=source;this.redraw=redraw;}
    final Runnable fetch=this::pump;
    void rest(Collection<Tile> tiles){
        if(closed||paused)return;
        visible.clear();
        for(Tile t:tiles)visible.put(t.id,t);
        failed.retainAll(visible.keySet());
        main.removeCallbacks(fetch);
        main.postDelayed(fetch,260);
    }
    void cancelViewport(){main.removeCallbacks(fetch);visible.clear();}
    void pump(){
        if(closed||paused||denied)return;
        for(Tile t:visible.values()){
            if(running>=2)break;
            if(images.get(t.id)!=null||failed.contains(t.id)||!pending.add(t.id))continue;
            running++;
            pool.execute(()->{
                Bitmap loaded=null;int code=0;
                try{loaded=source.fetch(t);}catch(Refused e){code=e.code;}catch(Exception ignored){}
                Bitmap b=loaded;int status=code;
                main.post(()->{
                    running--;pending.remove(t.id);
                    if(closed)return;
                    if(b!=null)images.put(t.id,b);
                    else{
                        failed.add(t.id);
                        if(status==401||status==403||status==429)denied=true;
                        problem=status>0?"底图服务返回 "+status:"底图加载失败";
                    }
                    if(!paused){redraw.run();pump();}
                });
            });
        }
    }
    void pause(){paused=true;cancelViewport();}
    void close(){closed=true;pause();pool.shutdownNow();images.evictAll();}
}
