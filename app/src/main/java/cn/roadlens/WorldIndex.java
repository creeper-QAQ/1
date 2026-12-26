package cn.roadlens;

import java.io.*;
import java.util.*;
import org.json.*;

/** Recompute every projection against this revision of the world. Never promote it to a human observation. */
final class WorldIndex {
    final Map<String,WorldLens.Match> frames=new LinkedHashMap<>();
    final LinkedHashMap<String,Target> objects=new LinkedHashMap<>();
    final List<References.Item> included=new ArrayList<>();
    int located,projected,unknown,waiting,confirmed;
    static final class Target {
        final String id,name,kind;
        final Set<String> candidates=new LinkedHashSet<>(),accepted=new LinkedHashSet<>();
        int mask;
        References.Item texture;
        android.graphics.Bitmap preview;
        Target(String id,String name,String kind){this.id=id;this.name=name;this.kind=kind;}
        String state(){return !accepted.isEmpty()?"confirmed":!candidates.isEmpty()?"candidate":"unseen";}
        JSONObject json()throws Exception{
            return new JSONObject().put("id",id).put("textureSource",texture==null?"":texture.id()).put("name",name).put("kind",kind).put("state",state())
                .put("wallCellMask",mask).put("candidateFrames",new JSONArray(candidates)).put("confirmedFrames",new JSONArray(accepted));
        }
    }
    WorldIndex(Campus m,List<References.Item> items)throws Exception{
        for(Campus.Wall w:m.walls)objects.put(w.id,new Target(w.id,w.label(),"wall"));
        for(Campus.Area area:m.areas)objects.put("area/"+area.id,new Target("area/"+area.id,area.name,"area"));
        for(Campus.Edge e:m.roads)objects.put(e.id,new Target(e.id,e.name,"road"));
        objects.put("ground",new Target("ground","未划区地面","ground"));
        Map<File,Boolean> valid=new HashMap<>();
        for(References.Item it:items){
            if("rejected".equals(it.data.optString("state"))||!it.photo.isFile())continue;
            if(!valid.containsKey(it.take)){
                File file=new File(it.take,"session.json");
                valid.put(it.take,file.isFile()&&Archive.usable(it.take,Archive.obj(file)));
            }
            if(!valid.get(it.take))continue;
            WorldLens.Match match=WorldLens.project(m,it.data);
            String id=it.id();
            frames.put(id,match);included.add(it);
            if(match.pose.has("position"))located++;
            if(match.rays>1)projected++;
            for(Map.Entry<String,WorldLens.Patch> hit:match.hits.entrySet()){
                Target target=objects.get(hit.getKey());if(target==null)continue;
                target.mask|=hit.getValue().mask;target.candidates.add(id);
            }
            if("confirmed".equals(it.data.optString("state"))){
                Target ref=objects.get(it.data.optString("face"));
                if(ref!=null){
                    ref.accepted.add(id);
                    if(ref.kind.equals("wall")&&it.data.has("wallQuadUV")&&(ref.texture==null||ref.texture.data.optLong("quadAt")<it.data.optLong("quadAt")))ref.texture=it;
                }
            }
        }
        int previews=0;
        for(Campus.Wall w:m.walls){
            Target t=objects.get(w.id);
            if(t.texture!=null&&previews++<64){
                try{t.preview=FacadePhoto.make(t.texture,w,192);}catch(Exception ignored){}
            }
            if(!t.accepted.isEmpty())confirmed++;else if(!t.candidates.isEmpty())waiting++;else unknown++;
        }
    }
    boolean matches(String frame,String object){
        Target t=objects.get(object);return t!=null&&(t.candidates.contains(frame)||t.accepted.contains(frame));
    }
    JSONObject targets()throws Exception{
        JSONArray data=new JSONArray();for(Target t:objects.values())data.put(t.json());
        return new JSONObject().put("schema","roadlens.targets/1").put("targets",data);
    }
}
