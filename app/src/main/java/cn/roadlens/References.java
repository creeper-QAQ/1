package cn.roadlens;

import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import java.io.*;
import java.util.*;
import java.nio.file.Files;
import org.json.*;
import static java.lang.Math.*;

/** Reviewable candidates, decoded from the movie. Time alignment is approximate. */
final class References {
    static final String[] TYPES={"建筑立面","路面材质","路灯","栏杆","长椅","门窗细节","其他"};
    static final String[] KEYS={"facade","paving","lamp","railing","bench","detail","other"};
    static class Item {
        final File take,photo;final JSONObject data;
        Item(File t,JSONObject j){take=t;data=j;photo=new File(new File(t,"references"),j.optString("file"));}
        String id(){return take.getName()+"/"+data.optString("file");}
    }
    static File index(File take){return new File(take,"references/index.json");}
    static List<Item> list(File road)throws Exception{
        ArrayList<Item> out=new ArrayList<>();
        for(File r:Archive.dirs(road.getParentFile()))for(File t:Archive.takes(r)){
            if(!index(t).isFile())continue;
            JSONArray frames=Archive.obj(index(t)).getJSONArray("frames");
            for(int i=0;i<frames.length();i++){
                Item item=new Item(t,frames.getJSONObject(i));
                if(item.photo.isFile())out.add(item);
            }
        }
        Collections.reverse(out);return out;
    }
    static void tag(Item item,String state,String kind,String face,String group)throws Exception{
        JSONObject idx=Archive.obj(index(item.take));JSONArray frames=idx.getJSONArray("frames");
        for(int i=0;i<frames.length();i++){
            JSONObject j=frames.getJSONObject(i);
            if(!j.getString("file").equals(item.data.getString("file")))continue;
            JSONArray versions=j.optJSONArray("revisions");if(versions==null)versions=new JSONArray();
            versions.put(new JSONObject().put("when",System.currentTimeMillis()).put("state",state).put("kind",kind).put("face",face).put("prototype",group));
            if(!state.equals("confirmed")||!face.equals(j.optString("face"))){j.remove("wallQuadUV");j.remove("quadAt");}
            j.put("revisions",versions).put("state",state).put("kind",kind).put("face",face).put("prototype",group);
            Archive.save(index(item.take),idx);return;
        }
        throw new IOException("图片索引已变更");
    }
    static final class Pick {
        Sample s;double score;Campus.Hit hit;boolean mark;
        String key(){return hit.center==null?"":hit.center.id;}
    }
    static int[] gray(Bitmap b){
        Bitmap small=Bitmap.createScaledBitmap(b,Vision.W,Vision.H,true);
        int[] rgb=new int[Vision.W*Vision.H];small.getPixels(rgb,0,Vision.W,0,0,Vision.W,Vision.H);
        if(b!=small)small.recycle();
        for(int i=0;i<rgb.length;i++){int v=rgb[i];rgb[i]=(77*(v>>16&255)+150*(v>>8&255)+29*(v&255))>>8;}
        return rgb;
    }
    static int extract(File t,Campus m)throws Exception {
        if(index(t).isFile()||!new File(t,"quality_samples.csv").isFile()||!Archive.usable(t,Archive.obj(new File(t,"session.json"))))return 0;
        File dir=Archive.dir(t,"references");
        ArrayList<Pick> pool=new ArrayList<>();ArrayList<Long> marks=new ArrayList<>();
        File notes=new File(t,"marks.csv");
        if(notes.isFile())for(String line:Files.readAllLines(notes.toPath()))try{marks.add(Long.parseLong(line.split(",")[1]));}catch(RuntimeException ignored){}
        Map<Long,String[]> optics=WorldLens.load(t);
        int total=0;
        try(BufferedReader r=Files.newBufferedReader(new File(t,"quality_samples.csv").toPath())){
            r.readLine();String row;
            while((row=r.readLine())!=null){
                Pick p=new Pick();try{p.s=Sample.parse(t.getName(),row);}catch(RuntimeException e){continue;}
                total++;
                for(long mark:marks)if(abs(p.s.ms-mark)<500)p.mark=true;
                if(!p.mark&&(!p.s.issue.isEmpty()||p.s.repeat))continue;
                String[] values=row.split(",",-1);
                p.score=min(55,Sample.d(values,15))-.13*abs(Sample.d(values,11)-120)+(p.s.linked?6:0)+(p.mark?100:0);
                pool.add(p);
            }
        }
        pool.sort(Comparator.comparingDouble((Pick p)->-p.score));
        // Limit decoding work while keeping candidates from different parts of a longer walk.
        ArrayList<Pick> options=new ArrayList<>();HashSet<Long> times=new HashSet<>();
        for(Pick p:pool)if(times.add(p.s.ms/950)){
            p.hit=m.match(p.s);
            options.add(p);if(options.size()==180)break;
        }
        Set<String> taken=new HashSet<>();ArrayList<Pick> used=new ArrayList<>();ArrayList<Long> hashes=new ArrayList<>();
        JSONArray frames=new JSONArray();int rejected=0,dupes=0,tried=0;
        MediaMetadataRetriever mm=new MediaMetadataRetriever();
        try{
            mm.setDataSource(new File(t,"video.mp4").getPath());
            String str=mm.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            long duration=str==null?Long.MAX_VALUE:Long.parseLong(str);
            int limit=m.anchored?(int)min(72,max(10,duration/3500)):10;
            while(!options.isEmpty()&&frames.length()<limit&&tried<limit*2+3){
                Pick pick=null;double best=-Double.MAX_VALUE;
                for(Pick p:options){
                    double score=p.score+(!p.key().isEmpty()&&!taken.contains(p.key())?65:0);
                    for(Pick q:used){
                        if(abs(p.s.ms-q.s.ms)<1300)score-=80;
                        if(p.key().equals(q.key())&&Long.bitCount(p.s.hash^q.s.hash)<8)score-=70;
                        if(p.s.headed()&&q.s.headed()&&abs(Route.wrap(p.s.az-q.s.az+180)-180)<12)score-=6;
                    }
                    if(score>best){best=score;pick=p;}
                }
                if(pick==null)break;
                options.remove(pick);Sample s=pick.s;
                if(s.ms<0||s.ms>=duration)continue;
                tried++;
                Bitmap b=mm.getFrameAtTime(s.ms*1000,MediaMetadataRetriever.OPTION_CLOSEST);
                if(b==null){rejected++;continue;}
                try{
                    int[] y=gray(b);long hash=Vision.fingerprint(y);
                    Vision.Result q=new Vision().measure(y,s.ms,Double.NaN,Double.NaN);
                    if(!q.issue.isEmpty()&&!pick.mark){rejected++;continue;}
                    boolean duplicate=false;for(long v:hashes)if(Long.bitCount(v^hash)<7)duplicate=true;
                    if(duplicate){dupes++;continue;}
                    String file="ref_"+s.ms+".jpg";
                    try(FileOutputStream out=new FileOutputStream(new File(dir,file))){
                        if(!b.compress(Bitmap.CompressFormat.JPEG,95,out))throw new IOException("参考图编码失败");
                    }
                    JSONArray candidates=new JSONArray();
                    for(Campus.Wall w:pick.hit.options)candidates.put(w.id);
                    JSONObject j=s.ref().put("file",file).put("width",b.getWidth()).put("height",b.getHeight()).put("source","movie_closest_approx")
                        .put("state","pending").put("kind","facade").put("face","").put("candidate",pick.key()).put("candidates",candidates)
                        .put("stableUnderPerturbation",pick.hit.stable).put("sharpness",q.edge).put("mean",q.mean).put("issue",q.issue)
                        .put("manualMark",pick.mark).put("fingerprint",Long.toHexString(hash));
                    if(s.located())j.put("lon",s.fix.lon).put("lat",s.fix.lat).put("accuracy",s.fix.accuracy);
                    if(s.headed())j.put("az",s.az).put("pitch",s.pitch).put("headingError",s.headingError);
                    WorldLens.attach(j,s,optics.get(s.ns));
                    frames.put(j);used.add(pick);taken.add(pick.key());hashes.add(hash);
                }finally{b.recycle();}
            }
        }finally{mm.release();}
        Archive.save(index(t),new JSONObject().put("session",t.getName()).put("frames",frames).put("samples",total)
             .put("decodedAttempts",tried).put("rejected",rejected).put("duplicates",dupes).put("timeIsApproximate",true));
        return frames.length();
    }
}
