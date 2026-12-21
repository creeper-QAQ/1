package cn.roadlens;

import java.util.*;
import org.json.*;

/** Evidence, exemptions and follow-up requests are deliberately distinct. */
final class Coverage {
    static final String VERSION="road-v1.1";
    static final int NONE=0, POOR=1, WEAK=2, UNKNOWN=3, PASS=4, WAIVED=5;
    static final String[] LABEL={"未见方向证据","画质不合格","位置或视角单一","需人工复核","满足道路规则","人工豁免"};
    static final String[] SIGN={"×","!","△","?","✓","—"};
    static final String[] ACTION={
        "沿原路慢走，让目标方向持续入镜，带上前后已有画面。",
        "先稳住手机，避开强逆光，等对焦后再沿路拍摄。",
        "沿允许通行的道路换位置拍同一侧，让相邻画面保留共同特征。原地旋转无效。",
        "先看时间标记，核对道路和朝向。等定位稳定后补录，尽量带入静止的建筑边缘。",
        "可以检查原片，是否适合重建还需在电脑验证。","不纳入待拍清单，可重新打开。"
    };
    static final class Evidence {
        final Sample image;
        final double s,offset,relative;
        Evidence(Sample a,Route.Projection p){image=a;s=p.s;offset=p.d;relative=Route.wrap(a.az-p.bearing);}
        JSONObject json()throws JSONException{
            return image.ref().put("s_m",s).put("offset_m",offset).put("direction_deg",relative)
              .put("accuracy_m",image.fix.accuracy).put("heading_error_deg",image.headingError);
        }
    }
    static final class Cell {
        final int i,d;
        final String id;
        int attempts,bad,uncertain,duplicates,effective;
        double span;
        boolean distinct,waived,unobserved;
        String qualityReason="";
        Sample photo;
        final ArrayList<Evidence> keys=new ArrayList<>();
        Cell(String id,int i,int d){this.id=id;this.i=i;this.d=d;}
        void add(Sample a,Route.Projection p){
            attempts++;
            if(photo==null||photo.thumb.isEmpty()&&!a.thumb.isEmpty())photo=a;
            if(!a.issue.isEmpty()){bad++;qualityReason=a.issue;return;}
            if(a.repeat){duplicates++;return;}
            if(!a.linked || !Double.isFinite(a.motion)){uncertain++;return;}
            for(Evidence e:keys){
                Sample b=e.image;
                if(Long.bitCount(a.hash^b.hash)<4 || (b.session.equals(a.session)&&
                      (b.fix.ns==a.fix.ns || Math.abs(b.ms-a.ms)<650))) {duplicates++;return;}
            }
            effective++;
            Evidence fresh=new Evidence(a,p);
            for(Evidence e:keys){
                double ds=Math.abs(e.s-p.s);
                span=Math.max(span,ds);
                double threshold=Math.max(3,Math.max(a.fix.accuracy,e.image.fix.accuracy)*1.4);
                boolean moving=a.fix.speed>=.35||e.image.fix.speed>=.35;
                boolean visual=(a.motion>=1.5||e.image.motion>=1.5);
                if(ds>=threshold && moving && visual)distinct=true;
            }
            if(keys.size()<48)keys.add(fresh);
            else if(!distinct)keys.set(47,fresh);
            else if(keys.size()==48)keys.add(fresh);
        }
        int raw(){
            if(distinct)return PASS;
            if(effective>0||duplicates>0)return WEAK;
            if(uncertain>0||unobserved)return UNKNOWN;
            if(bad>0)return POOR;
            return NONE;
        }
        int state(){return waived?WAIVED:raw();}
        String reason(){
            if(state()==WAIVED)return LABEL[WAIVED]+" · "+LABEL[raw()];
            if(state()==POOR)return qualityReason;
            if(state()==UNKNOWN)return "定位、朝向或画面关联不足";
            return LABEL[state()];
        }
    }
    static final class Task {
        int first,last,dir,state;
        final ArrayList<String> ids=new ArrayList<>();
        String title,why;
        Sample ref;
        String key(){return ids.get(0);}
        int priority(){return (state==NONE?5:state==POOR?4:state==WEAK?3:1)*10+Math.min(9,last-first);}
        JSONObject json()throws JSONException{
            return new JSONObject().put("taskId",key()).put("cellIds",new JSONArray(ids))
              .put("title",title).put("reason",why).put("state",LABEL[state]).put("priority",priority())
              .put("confidence",state==UNKNOWN?"低":"道路级估计").put("action",ACTION[state])
              .put("reference",ref==null?JSONObject.NULL:ref.ref());
        }
    }
    final Route route;
    final int mask;
    final Cell[][] cells;
    final Sample[] nearby;
    final int[] counts=new int[6];
    final Map<String,Sample> notPlaced=new LinkedHashMap<>();
    final ArrayList<Task> tasks=new ArrayList<>();
    int total,offRoad,ambiguous,noHeading,invalidRows,jumps;
    String recentSession="";
    Route.Fix recent;
    private boolean credible(Sample a){
        if(!a.located())return false;
        if(!a.session.equals(recentSession)){recentSession=a.session;recent=null;}
        if(recent!=null){
            double dt=(a.fix.ns-recent.ns)/1e9;
            if(dt<0||dt<=7 && Route.distance(recent,a.fix)>Math.max(6,3*dt+Math.max(a.fix.accuracy,recent.accuracy))){
                jumps++;return false;
            }
        }
        return true;
    }
    Coverage(Route r,int mask,Set<String> waive){
        this.route=r;this.mask=mask;
        int n=r==null?0:r.count;
        cells=new Cell[n][8];nearby=new Sample[n];
        for(int i=0;i<n;i++)for(int d=0;d<8;d++)if((mask&(1<<d))!=0){
            String id=r.source+"_"+i+"_"+d;
            cells[i][d]=new Cell(id,i,d);cells[i][d].waived=waive.contains(id);
        }
    }
    void place(Sample a){
        total++;
        Route.Projection p=route!=null&&credible(a)?route.project(a.fix):null;
        if(p==null||p.ambiguous){
            if(p==null)offRoad++;else ambiguous++;
            Sample prior=notPlaced.get(a.session);
            if(prior==null||prior.thumb.isEmpty()&&!a.thumb.isEmpty())notPlaced.put(a.session,a);
            if(p!=null)unknown(p.index,a);
            return;
        }
        recent=a.fix; // off-route and ambiguous fixes must not poison subsequent valid positions
        int i=p.index;
        if(nearby[i]==null||nearby[i].thumb.isEmpty()&&!a.thumb.isEmpty())nearby[i]=a;
        if(!a.headed()){noHeading++;unknown(i,a);return;}
        int d=Route.sector(a.az,p.bearing);
        // Near a bin edge the sensor uncertainty can change the label.
        double residual=Math.abs(Route.wrap(a.az-p.bearing-d*45+180)-180);
        if(residual+Math.min(a.headingError,12)>22.5){
            noHeading++;if(cells[i][d]!=null)cells[i][d].uncertain++;return;
        }
        if(cells[i][d]!=null)cells[i][d].add(a,p);
    }
    private void unknown(int i,Sample a){
        for(Cell c:cells[i])if(c!=null){c.uncertain++;if(c.photo==null)c.photo=a;}
    }
    Sample ref(Cell c){
        if(c.photo!=null&&!c.photo.thumb.isEmpty())return c.photo;
        for(int delta=0;delta<nearby.length;delta++)for(int i:new int[]{c.i-delta,c.i+delta})
            if(i>=0&&i<nearby.length&&nearby[i]!=null&&!nearby[i].thumb.isEmpty())return nearby[i];
        return c.photo==null?nearby[c.i]:c.photo;
    }
    void plan(){
        tasks.clear();Arrays.fill(counts,0);
        for(int d=0;d<8;d++){
            Task active=null;
            for(Cell[] row:cells){
                Cell c=row[d];if(c==null)continue;
                c.unobserved=nearby[c.i]==null&&c.attempts==0;
                int s=c.state();counts[s]++;
                if(s==PASS||s==WAIVED){active=null;continue;}
                if(active==null||active.state!=s||!active.why.equals(c.reason())){
                    active=new Task();active.dir=d;active.first=c.i;active.state=s;
                    active.why=c.reason();active.ref=ref(c);tasks.add(active);
                }
                active.last=c.i;active.ids.add(c.id);
                active.title=route.interval(active.first,c.i)+" · "+Route.DIR[d];
            }
        }
        tasks.sort((a,b)->Integer.compare(b.priority(),a.priority()));
    }
    int denominator(){return cells.length*Integer.bitCount(mask);}
    String summary(){
        if(route==null)return total==0?"尚无可用样本":"位置未知 · 按时间复核";
        return "满足 "+counts[PASS]+" / "+denominator()+" 格　待复核 "+counts[UNKNOWN]+"　豁免 "+counts[WAIVED];
    }
    String walkHint(int row,int current){
        if(row<0||row>=cells.length)return "";
        for(int d=0;d<8;d++){
            Cell c=cells[row][d];
            if(c!=null&&d!=current&&c.state()!=PASS&&c.state()!=WAIVED)return "本段还需关注"+Route.DIR[d]+"方，安全时再补";
        }
        return "";
    }
    JSONObject json()throws JSONException {
        JSONArray rows=new JSONArray();
        for(Cell[] row:cells)for(Cell c:row)if(c!=null){
            JSONArray evidence=new JSONArray();
            for(Evidence e:c.keys)evidence.put(e.json());
            rows.put(new JSONObject().put("id",c.id).put("s0_m",c.i*route.step).put("s1_m",(c.i+1)*route.step)
              .put("dir",Route.DIR[c.d]).put("observations",c.attempts).put("effective",c.effective)
              .put("duplicates",c.duplicates).put("uncertain",c.uncertain).put("qualityRejected",c.bad)
              .put("span_m",c.span).put("state",LABEL[c.state()]).put("evidenceState",LABEL[c.raw()])
              .put("reason",c.reason()).put("keys",evidence));
        }
        JSONArray review=new JSONArray();for(Sample a:notPlaced.values())review.put(a.ref());
        return new JSONObject().put("algorithm",VERSION).put("targets",mask).put("cells",rows)
          .put("denominator",denominator()).put("passed",counts[PASS]).put("waived",counts[WAIVED])
          .put("unknown",counts[UNKNOWN]).put("unplacedReferences",review).put("samples",total)
          .put("unplaced",offRoad).put("ambiguous",ambiguous).put("badHeading",noHeading)
          .put("positionJumps",jumps).put("corruptRows",invalidRows).put("reference",route==null?JSONObject.NULL:route.json());
    }
    JSONArray open()throws JSONException{
        JSONArray result=new JSONArray();for(Task t:tasks)result.put(t.json());return result;
    }
}
