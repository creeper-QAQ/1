package cn.roadlens;

import java.io.*;
import java.util.*;
import org.json.*;
import static java.lang.Math.*;

/** One explicit OSM import. No tile scraping. Preserve existing IDs, split ways against the real ring. */
final class District {
    static final String CREDIT="© OpenStreetMap contributors · ODbL 1.0 · https://www.openstreetmap.org/copyright";
    final Fence fence;
    final JSONObject base;
    final JSONArray features;
    final Set<String> ids=new HashSet<>();
    int roads,buildings,areas,skipped,byHeight,byLevels;
    final List<String> warnings=new ArrayList<>();
    Relief terrain;
    boolean changed(){return roads+buildings+areas>0||terrain!=null;}
    District(Fence fence,JSONObject current)throws Exception{
        this.fence=fence;
        this.base=current==null?new JSONObject().put("type","FeatureCollection").put("features",new JSONArray()):new JSONObject(current.toString());
        features=base.getJSONArray("features");
        for(int i=0;i<features.length();i++){
            JSONObject f=features.getJSONObject(i),p=f.optJSONObject("properties");
            ids.add(f.optString("id"));if(p!=null)ids.add(p.optString("id"));
        }
    }
    static double[] bounds(Fence fence,double margin)throws IOException{
        double w=180,e=-180,s=90,n=-90;
        for(double[] pt:fence.ring){w=min(w,pt[0]);e=max(e,pt[0]);s=min(s,pt[1]);n=max(n,pt[1]);}
        if((e-w)*fence.metresLon>2400||(n-s)*Route.M>2400||fence.area>4000000)
            throw new IOException("请分区圈选，单边最多 2.4 km，面积最多 4 km²");
        return new double[]{w-margin/fence.metresLon,s-margin/Route.M,e+margin/fence.metresLon,n+margin/Route.M};
    }
    static String query(Fence f)throws IOException{
        double[] box=bounds(f,45);
        String bbox=String.format(Locale.ROOT,"(%.7f,%.7f,%.7f,%.7f);",box[1],box[0],box[3],box[2]);
        return "[out:json][timeout:20];(way[\"building\"]"+bbox+
            "way[\"highway\"~\"^(footway|path|pedestrian|steps|living_street|residential|service|unclassified|track|cycleway|tertiary|secondary|primary)$\"]"+bbox+
            "way[\"natural\"~\"^(water|wood|grassland)$\"]"+bbox+
            "way[\"landuse\"~\"^(grass|forest|meadow|recreation_ground)$\"]"+bbox+
            "way[\"leisure\"~\"^(park|garden|pitch|playground)$\"]"+bbox+");out geom;";
    }
    static double metric(String raw){
        String s=raw.trim().toLowerCase(Locale.ROOT).replaceFirst("\\s*(?:米|metres|meters|m)$","");
        if(!s.matches("[0-9]{1,4}(?:\\.[0-9]+)?"))return -1;
        return Double.parseDouble(s);
    }
    static boolean walk(JSONObject p){
        String highway=p.optString("highway"),foot=p.optString("foot");
        if(p.optString("area").equals("yes")||p.optString("indoor").equals("yes")||
            p.optString("access").matches("no|private|customers|agricultural|delivery")||
            foot.matches("no|private|use_sidepath")||p.optString("oneway:foot").matches("yes|1|-1|true")||
            p.optString("tunnel").matches("yes|building_passage")||p.optString("service").equals("driveway"))return false;
        if(highway.matches("cycleway|tertiary|secondary|primary"))
            return foot.matches("yes|designated|permissive")||p.optString("sidewalk").matches("yes|both|left|right");
        return highway.matches("footway|path|pedestrian|steps|living_street|residential|service|unclassified|track");
    }
    // Keep crossing points shared by neighbouring roads. Never close an outside gap in a concave fence.
    JSONArray clip(List<double[]> points)throws Exception{
        JSONArray parts=new JSONArray(),line=null;
        double lastX=Double.NaN,lastY=Double.NaN;
        for(int i=1;i<points.size();i++){
            double[] a=points.get(i-1),b=points.get(i);
            double dx=b[0]-a[0],dy=b[1]-a[1];
            ArrayList<Double> cuts=fence.intersections(a,b);
            for(int k=1;k<cuts.size();k++){
                double t=cuts.get(k-1),u=cuts.get(k),v=(t+u)*.5;
                if((u-t)*hypot(dx,dy)<.05)continue;
                if(fence.signed(a[0]+v*dx,a[1]+v*dy)<-.0001){line=null;continue;}
                double x=a[0]+t*dx,y=a[1]+t*dy;
                if(line==null||hypot(x-lastX,y-lastY)>.001){
                    line=new JSONArray().put(point(x,y));parts.put(line);
                }
                lastX=a[0]+u*dx;lastY=a[1]+u*dy;
                line.put(point(lastX,lastY));
            }
        }
        return parts;
    }
    JSONArray point(double x,double y)throws Exception{
        return new JSONArray().put(fence.lon+x/fence.metresLon).put(fence.lat+y/Route.M);
    }
    boolean intersects(List<double[]> ring){
        GeoSheet.Shape footprint=new GeoSheet.Shape("area");
        footprint.points.addAll(ring);
        if(footprint.inside(0,0))return true;
        for(int i=0;i<ring.size();i++){
            double[] a=ring.get(i),b=ring.get((i+1)%ring.size());
            if(fence.signed(a[0],a[1])>=0||fence.intersections(a,b).size()>2)return true;
        }
        return false;
    }
    void addOsm(JSONObject raw)throws Exception{
        if(raw.has("remark"))throw new IOException("地图服务未完整返回，请稍后重试或缩小范围");
        JSONArray ways=raw.getJSONArray("elements");
        if(ways.length()>12000)throw new IOException("要素过多，请缩小围栏");
        for(int i=0;i<ways.length();i++){
            JSONObject w=ways.optJSONObject(i);
            if(w==null||!"way".equals(w.optString("type")))continue;
            try{if(!way(w))skipped++;}catch(JSONException|NumberFormatException bad){skipped++;}
        }
        if(roads+buildings+areas>0){
            base.put("osmAttribution",CREDIT).put("osmLicense","https://opendatacommons.org/licenses/odbl/1-0/");
            JSONObject meta=raw.optJSONObject("osm3s");
            if(meta!=null)base.put("osmSnapshot",meta.optString("timestamp_osm_base"));
        }else warnings.add("围栏内没有可新增的道路、楼体或场地，可用本机卫星图补充");
    }
    private boolean way(JSONObject w)throws Exception{
        long key=w.optLong("id",-1);
        if(key<=0)return false;
        String id="osm-w"+key;
        if(ids.contains(id))return false;
        JSONObject p=w.getJSONObject("tags");
        boolean building=p.has("building")&&!p.optString("building").matches("no|construction|demolished|ruins|roof");
        boolean line=!building&&p.has("highway");
        String land=p.optString("natural",p.optString("landuse",p.optString("leisure","")));
        if(line&&!walk(p)||!building&&!line&&!land.matches("water|wood|grassland|grass|forest|meadow|park|garden|pitch|playground|recreation_ground"))return false;
        JSONArray geom=w.getJSONArray("geometry");
        if(geom.length()<2||geom.length()>(line?6000:513))return false;
        List<double[]> pts=new ArrayList<>();
        for(int k=0;k<geom.length();k++){
            JSONObject v=geom.getJSONObject(k);
            double x=v.getDouble("lon"),y=v.getDouble("lat");
            if(!(abs(x)<=180&&abs(y)<=85))return false;
            double[] q=fence.local(x,y);
            if(!pts.isEmpty()){
                double[] a=pts.get(pts.size()-1);if(hypot(a[0]-q[0],a[1]-q[1])<.06)continue;
            }
            pts.add(q);
        }
        String fallback=building?"建筑 "+(buildings+1):line?"步行路 "+(roads+1):land.equals("water")?"水域":land.equals("pitch")?"运动场":"绿地";
        JSONObject props=new JSONObject().put("source","OpenStreetMap").put("osmWay",key)
            .put("name",p.optString("name:zh",p.optString("name",fallback)));
        String type;
        JSONArray coords;
        if(line){
            coords=clip(pts);if(coords.length()==0)return false;
            type="MultiLineString";
            props.put("highway",p.optString("highway"));
            double width=metric(p.optString("width"));
            if(width>=.4&&width<=25)props.put("width",width);
            roads++;
        }else{
            if(pts.size()<4)return false;
            double[] first=pts.get(0),last=pts.remove(pts.size()-1);
            if(hypot(first[0]-last[0],first[1]-last[1])>.05||!GeoSheet.simple(pts))return false;
            double square=0;
            for(int i=0;i<pts.size();i++){
                double[] a=pts.get(i),b=pts.get((i+1)%pts.size());
                square+=a[0]*b[1]-a[1]*b[0];
                if(fence.signed(a[0],a[1])<-(building?140:95))return false;
            }
            if(abs(square)<2||!intersects(pts))return false;
            JSONArray ring=new JSONArray();
            for(double[] q:pts)ring.put(point(q[0],q[1]));
            ring.put(ring.get(0));coords=new JSONArray().put(ring);type="Polygon";
            if(building){
                props.put("building",p.optString("building"));
                double height=metric(p.optString("height")),levels=metric(p.optString("building:levels"));
                if(height>=1&&height<=500){props.put("height",height);byHeight++;}
                else if(levels>=1&&levels<=120){props.put("building:levels",levels);byLevels++;}
                buildings++;
            }else{props.put("surface","ground").put("landCover",land);areas++;}
        }
        ids.add(id);
        features.put(new JSONObject().put("type","Feature").put("id",id).put("properties",props)
            .put("geometry",new JSONObject().put("type",type).put("coordinates",coords)));
        return true;
    }
    void addTerrain(Relief r)throws Exception{
        if(!r.covers(fence))throw new IOException("高程网格未覆盖围栏");
        base.put("roadlensTerrain",r.json());terrain=r;
    }
    void validate()throws Exception{
        if(!changed())return;
        if(base.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length>4194304)throw new IOException("底图过大，请缩小围栏");
        Campus m=Campus.parse(base);
        for(double[] v:fence.ring){Campus.V q=m.point(v[1],v[0]);if(hypot(q.x,q.y)>25000)throw new IOException("底图距离围栏太远");}
    }
    String summary(){
        return "新增 "+buildings+" 栋楼、"+roads+" 条路、"+areas+" 片场地"+
            (buildings>0?"\n楼高标注 "+byHeight+" · 层数估算 "+byLevels+" · 默认三层 "+(buildings-byHeight-byLevels):"")+
            (terrain==null?"":"\n"+terrain.summary())+(skipped==0?"":"\n跳过 "+skipped+" 条圈外、重复或不适用的要素")+
            (warnings.isEmpty()?"":"\n\n"+String.join("\n",warnings));
    }
}
