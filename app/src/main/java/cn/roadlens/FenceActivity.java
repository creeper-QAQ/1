package cn.roadlens;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import org.json.*;
import static java.lang.Math.*;
import static cn.roadlens.Ui.*;

/** A single editable working boundary for each project. No background location or web view. */
public final class FenceActivity extends Activity {
    Ui u;FenceMap map;File road;
    int mode;
    final ArrayList<double[]> outline=new ArrayList<>(),draft=new ArrayList<>();
    final ArrayList<List<double[]>> roads=new ArrayList<>(),blocks=new ArrayList<>();
    final ArrayList<GeoSheet.Shape> extras=new ArrayList<>();
    final ArrayDeque<List<double[]>> history=new ArrayDeque<>();
    final Handler main=new Handler(Looper.getMainLooper());
    TextView summary,credit,hint;
    Button tools,addShape,layers;
    Fence original;
    Route.Fix fix;Telemetry gps;
    boolean dirty,locating,busy;
    long deadline;
    String title="采集范围";
    boolean restrict=true;
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);u=new Ui(this);road=new File(getIntent().getStringExtra("road"));
        LinearLayout root=u.col();root.setBackgroundColor(PAPER);setContentView(root);u.inset(root);
        LinearLayout top=u.row();top.setPadding(u.dp(10),u.dp(7),u.dp(10),u.dp(5));u.add(root,top,0);
        top.addView(small("‹ 返回",this::onBackPressed));u.flex(top,u.txt("  电子围栏",20,INK,true));
        layers=small("切换底图",this::chooseLayer);top.addView(layers);
        summary=u.txt("",14,GREEN,true);summary.setPadding(u.dp(14),u.dp(4),u.dp(12),u.dp(8));u.add(root,summary,0);
        FrameLayout frame=new FrameLayout(this);root.addView(frame,new LinearLayout.LayoutParams(-1,0,1));
        map=new FenceMap(this);frame.addView(map,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout zoom=u.col();zoom.setBackground(u.box(0xebffffff,13));zoom.setPadding(3,4,3,4);
        zoom.addView(small("＋",()->map.zoomAt(1,map.getWidth()/2f,map.getHeight()/2f)));
        zoom.addView(small("－",()->map.zoomAt(-1,map.getWidth()/2f,map.getHeight()/2f)));
        FrameLayout.LayoutParams pad=new FrameLayout.LayoutParams(u.dp(47),-2,Gravity.END|Gravity.CENTER_VERTICAL);pad.rightMargin=u.dp(9);frame.addView(zoom,pad);
        credit=u.txt("",12,INK,true);credit.setGravity(Gravity.END);credit.setPadding(u.dp(6),u.dp(5),u.dp(10),u.dp(5));
        credit.setBackgroundColor(0xffeff5ee);u.add(root,credit,0);
        credit.setOnClickListener(v->{
            if(map.layer==0)return;
            try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(map.layer==1?"https://www.openstreetmap.org/copyright":"https://www.tianditu.gov.cn/")));}
            catch(Exception e){u.say("当前无法打开来源网站");}
        });
        LinearLayout bottom=u.col();bottom.setPadding(u.dp(9),0,u.dp(9),u.dp(9));u.add(root,bottom,0);
        hint=u.txt("",13,DIM,false);hint.setPadding(u.dp(4),u.dp(3),u.dp(4),u.dp(2));u.add(bottom,hint,0);
        row(bottom,small("定位",this::locate),small("坐标",this::coordinates),small("全图",this::fit),small("撤回",this::undo));
        tools=small("绘制工具",this::tools);
        addShape=small("中心加点",()->add(new double[]{map.lng(),map.lat()}));
        row(bottom,tools,addShape,u.primary("保存围栏",this::saveDialog));
        try{
            original=FenceFile.load(road);
            if(original!=null){outline.addAll(original.ring);restrict=original.restrict;title=original.name;}
            Campus c=SurveyMap.model(road);
            for(Campus.Edge e:c.roads)roads.add(Arrays.asList(FenceFile.geo(c,e.a),FenceFile.geo(c,e.b)));
            String prev="";
            for(Campus.Wall w:c.walls){
                if(!prev.equals(w.building)){blocks.add(new ArrayList<>());prev=w.building;}
                blocks.get(blocks.size()-1).add(FenceFile.geo(c,w.a));
            }
            for(Campus.Area area:c.areas){
                List<double[]> ring=new ArrayList<>();for(Campus.V v:area.ring)ring.add(FenceFile.geo(c,v));blocks.add(ring);
            }
            boolean fresh=state==null;
            if(!fresh)restore(state);
            status();map.post(()->{
                if(fresh){
                    fit();
                    if(original==null&&blocks.isEmpty()&&roads.isEmpty())chooseLayer();
                }
            });
        }catch(Exception e){u.say("项目读取失败 "+e.getMessage());finish();}
    }
    Button small(String text,Runnable action){Button b=u.light(text,action);b.setTextSize(14);return b;}
    void row(LinearLayout parent,Button... buttons){LinearLayout row=u.row();for(Button b:buttons)u.flex(row,b);u.add(parent,row,6);}
    LinearLayout form(){LinearLayout f=u.col();f.setPadding(u.dp(19),u.dp(5),u.dp(19),u.dp(6));return f;}
    interface Task {void run()throws Exception;}
    void modal(String label,LinearLayout content,String yes,Task task){
        ScrollView scroll=new ScrollView(this);scroll.addView(content);
        AlertDialog d=new AlertDialog.Builder(this).setTitle(label).setView(scroll).setNegativeButton("取消",null).setPositiveButton(yes,null).show();
        d.getButton(-1).setOnClickListener(v->{try{task.run();d.dismiss();}catch(Exception e){u.say(e instanceof NumberFormatException?"请输入有效数字":e.getMessage());}});
    }
    void confirm(String text,Runnable work){
        new AlertDialog.Builder(this).setMessage(text).setNegativeButton("取消",null).setPositiveButton("确定",(d,w)->work.run()).show();
    }
    void chooseLayer(){
        LinearLayout box=form();
        u.info(box,"仅在打开在线底图时向图商请求当前可见区域。服务方可推知浏览范围。圈选、照片和录像留在本机。");
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("选择底图").setView(box).setNegativeButton("取消",null).create();
        u.add(box,u.primary("在线街道 · OpenStreetMap",()->{dialog.dismiss();online(1,"");}),13);
        u.info(box,"无需密钥。可用定位或输入地图中心经纬度。");
        u.add(box,u.light("卫星影像 · 天地图",()->{
            dialog.dismiss();LinearLayout f=form();
            EditText key=u.field(f,"输入你已获授权的天地图服务密钥 tk","");
            key.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
            key.setSaveEnabled(false);key.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
            u.info(f,"仅用于当前编辑页访问天地图，通过 HTTPS 发给该服务。本机不保存密钥。");
            modal("天地图影像",f,"加载",()->{
                String k=key.getText().toString().trim();MapGrid.url(2,4,8,8,k);
                key.setText("");online(2,k);
            });
        }),10);
        u.add(box,u.light("本机项目图 · 关闭在线底图",()->{dialog.dismiss();map.switchLayer(0,null);}),10);
        u.info(box,"项目图只显示你已有的轮廓、步道和边界。");dialog.show();
    }
    void online(int layer,String key){
        map.switchLayer(layer,new MapTiles.Network(this,layer,key));
        if(outline.isEmpty()&&blocks.isEmpty()&&roads.isEmpty()&&map.zoom<=5)u.say("点「定位」移到现场，或点「坐标」输入中心经纬度");
    }
    List<double[]> edit(){return mode==0?outline:draft;}
    List<double[]> copy(){return new ArrayList<>(edit());}
    void replace(List<double[]> pts){edit().clear();edit().addAll(pts);status();}
    void remember(List<double[]> before){if(history.size()>=80)history.removeFirst();history.addLast(before);dirty=true;}
    double[] snap(double[] p){
        if(mode!=1)return p;
        double[] best=p;double close=u.dp(13);
        for(List<double[]> road:roads)for(double[] q:road){
            double d=hypot(map.x(q)-map.x(p),map.y(q)-map.y(p));if(d<close){best=q;close=d;}
        }
        for(GeoSheet.Shape s:extras)if(s.kind.equals("road"))for(double[] q:s.points){
            double d=hypot(map.x(q)-map.x(p),map.y(q)-map.y(p));if(d<close){best=q;close=d;}
        }
        return best;
    }
    void add(double[] p){
        if(busy)return;
        if(map.zoom<10){u.say("请先放大到街区，或点「定位」");return;}
        if(edit().size()>=Fence.LIMIT){u.say("最多 128 个顶点");return;}
        if(abs(p[0])>180||abs(p[1])>85){u.say("超出地图范围");return;}
        remember(copy());edit().add(snap(p));status();
    }
    void vertex(int i){
        String[] options=edit().size()>=2&&(mode!=1||i<edit().size()-1)&&edit().size()<Fence.LIMIT?
            new String[]{"删除这个点","在下一条边插点"}:new String[]{"删除这个点"};
        new AlertDialog.Builder(this).setTitle("顶点 "+(i+1)).setItems(options,(d,n)->{
            remember(copy());
            if(n==0)edit().remove(i);
            else{
                double[] a=edit().get(i),b=edit().get((i+1)%edit().size());
                edit().add(i+1,new double[]{(a[0]+b[0])*.5,(a[1]+b[1])*.5});
            }
            status();
        }).show();
    }
    void undo(){
        if(!history.isEmpty())replace(history.removeLast());
        else if(mode!=0){mode=0;draft.clear();status();}
        else if(!extras.isEmpty()){extras.remove(extras.size()-1);status();}
        else u.say("没有可撤回的操作");
    }
    void fit(){
        ArrayList<double[]> points=new ArrayList<>(outline);
        if(points.isEmpty()){for(List<double[]> b:blocks)points.addAll(b);for(List<double[]> line:roads)points.addAll(line);}
        for(GeoSheet.Shape s:extras)points.addAll(s.points);points.addAll(draft);
        if(!points.isEmpty())map.frame(points);
        else if(fix!=null)map.center(fix.lon,fix.lat,17);
        else map.center(105,35,4);
    }
    void coordinates(){
        LinearLayout box=form();EditText lng=u.field(box,"WGS84 经度",String.format(Locale.ROOT,"%.7f",map.lng()));
        EditText lat=u.field(box,"WGS84 纬度",String.format(Locale.ROOT,"%.7f",map.lat()));
        u.info(box,"把地图中心移到指定位置。可用「中心加点」精确落点。");
        modal("定位到坐标",box,"前往",()->{
            double x=Double.parseDouble(lng.getText().toString().trim()),y=Double.parseDouble(lat.getText().toString().trim());
            if(!(abs(x)<=180&&abs(y)<=85))throw new IOException("请核对经纬顺序");
            locating=false;map.center(x,y,max(17,map.zoom));status();
        });
    }
    void tools(){
        if(mode!=0){finishShape();return;}
        ArrayList<String> items=new ArrayList<>(Arrays.asList("以地图中心画圆","清空后重新圈选","补画步道","补画建筑"));
        if(original!=null)items.add("删除已保存围栏");
        new AlertDialog.Builder(this).setTitle("绘制工具").setItems(items.toArray(new String[0]),(d,i)->{
            if(i==0){
                LinearLayout form=form();EditText input=u.field(form,"半径（米），圆心是地图十字","100");
                u.info(form,"以 48 个可拖动顶点近似圆形，将替换当前轮廓。可撤回。");
                modal("圆形围栏",form,"画圆",()->{
                    List<double[]> pts=Fence.circle(map.lng(),map.lat(),Double.parseDouble(input.getText().toString()));
                    new Fence(pts,title,restrict);remember(copy());replace(pts);fit();
                });
            }else if(i==1){remember(copy());outline.clear();status();}
            else if(i==2||i==3){
                try{new Fence(outline,title,restrict);}catch(Exception e){u.say("请先完成围栏");return;}
                mode=i-1;history.clear();draft.clear();status();
            }else confirm("移除围栏和路线限制？原片、底图和历史录制记录保留，本次未保存的编辑会丢弃。",()->{
                try{FenceFile.remove(road);setResult(RESULT_OK);finish();}catch(Exception ex){u.say(ex.getMessage());}
            });
        }).show();
    }
    void finishShape(){
        if(draft.isEmpty()){mode=0;history.clear();status();return;}
        if(mode==1&&draft.size()<2||mode==2&&!simpleBuilding()){
            u.say("步道至少两点，建筑至少三点且不能自交");return;
        }
        for(int i=1;i<draft.size();i++)if(Arrays.equals(draft.get(i-1),draft.get(i))){u.say("相邻顶点重复");return;}
        GeoSheet.Shape s=new GeoSheet.Shape(mode==1?"road":"building");s.points.addAll(draft);
        extras.add(s);mode=0;draft.clear();history.clear();dirty=true;status();
    }
    boolean simpleBuilding(){
        ArrayList<double[]> p=new ArrayList<>();
        for(double[] q:draft)p.add(new double[]{(q[0]-draft.get(0)[0])*Route.M,(q[1]-draft.get(0)[1])*Route.M});
        return GeoSheet.simple(p);
    }
    void status(){
        if(map==null||tools==null)return;
        String label="已选 "+outline.size()+" 点";
        try{label=new Fence(outline,title,restrict).stats();}catch(Exception e){if(outline.size()>=3)label=e.getMessage();}
        if(mode!=0)label=(mode==1?"绘制步道":"绘制建筑")+" · "+draft.size()+" 点";
        else if(!extras.isEmpty())label+=" · 新增 "+extras.size()+" 项";
        summary.setText(label);
        credit.setText(map.layer==1?"© OpenStreetMap contributors  ↗":map.layer==2?"© 天地图 · 国家地理信息公共服务平台  ↗":"本机项目图 · WGS84");
        String message=mode==0?"轻点加点，拖顶点调整。轻点顶点可插入或删除。":mode==1?"点出可步行路段。路口要共用顶点。":"按顺序点出楼角，结束时自动闭合。";
        if(map.layer==0&&blocks.isEmpty()&&outline.isEmpty()&&roads.isEmpty())message="点「切换底图」打开在线地图，或用定位画圆。";
        if(map.loader!=null){
            if(!map.loader.failed.isEmpty()||map.loader.denied)message=map.loader.problem+"，可切换底图或检查网络"+(map.layer==2?"与密钥":"");
            else if(map.loaded()<map.tiles.size())message="正在加载当前区域 · "+map.loaded()+" / "+map.tiles.size();
        }
        if(locating)message="等待 GPS 精确定位，建议到开阔处";
        hint.setText(message);
        tools.setText(mode==0?"绘制工具":draft.isEmpty()?"取消绘制":"完成绘制");
        map.invalidate();
    }
    void saveDialog(){
        if(mode!=0){u.say("请先完成绘制");return;}
        Fence ready;try{ready=new Fence(outline,title,restrict);}catch(Exception e){u.say(e.getMessage());return;}
        LinearLayout box=form();EditText name=u.field(box,"围栏名称",title);
        u.info(box,ready.stats()+"\n保存后可生成街区。越界会提醒并继续录像。");
        CheckBox check=new CheckBox(this);check.setText("仅在围栏内规划步行路线");check.setTextColor(INK);check.setChecked(restrict);u.add(box,check,10);
        u.info(box,"启用后，跨越边界的整小段道路会跳过。仅保留沿途可见的步道才能规划。");
        if(!extras.isEmpty())u.info(box,"将追加 "+extras.size()+" 个对象到底图。保存后固定其编号和轮廓。");
        modal("保存电子围栏",box,"保存",()->{
            Fence f=new Fence(outline,name.getText().toString(),check.isChecked());
            if(busy)return;busy=true;
            ProgressDialog wait=ProgressDialog.show(this,null,"保存项目范围…",true,false);
            new Thread(()->{
                try{
                    FenceFile.save(road,f,extras);
                    runOnUiThread(()->{if(!isDestroyed()){wait.dismiss();setResult(RESULT_OK);finish();}});
                }catch(Exception e){runOnUiThread(()->{busy=false;if(!isDestroyed()){wait.dismiss();u.say(e.getMessage());}});}
            },"fence-save").start();
        });
    }
    void locate(){
        if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION},41);return;
        }
        if(gps==null){gps=new Telemetry(this);gps.open(true);}
        locating=true;deadline=Take.now()+30000000000L;main.removeCallbacks(tracking);tracking.run();
    }
    final Runnable tracking=new Runnable(){
        @Override public void run(){
            if(gps==null)return;
            long now=Take.now();Sample sample=gps.sample(now);fix=sample.located()?sample.fix:null;
            if(locating&&fix!=null){locating=false;map.center(fix.lon,fix.lat,max(map.zoom,17));u.say("定位误差约 "+round(fix.accuracy)+" 米");}
            if(locating&&now>=deadline){locating=false;u.say(gps.gps+"，也可直接输入坐标");}
            status();main.postDelayed(this,1000);
        }
    };
    @Override public void onRequestPermissionsResult(int code,String[] p,int[] g){
        super.onRequestPermissionsResult(code,p,g);
        if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED)locate();
        else u.say("未开启精确定位，仍可手动圈选");
    }
    @Override protected void onPause(){
        main.removeCallbacks(tracking);if(gps!=null)gps.close();gps=null;fix=null;locating=false;
        if(map!=null)map.pauseMap();super.onPause();
    }
    @Override protected void onResume(){super.onResume();if(map!=null)map.resumeMap();}
    @Override protected void onDestroy(){if(map!=null)map.close();super.onDestroy();}
    @Override public void onBackPressed(){
        if(busy)return;
        if(dirty)confirm("放弃本次未保存的圈选？",this::finish);else finish();
    }
    @Override protected void onSaveInstanceState(Bundle b){
        super.onSaveInstanceState(b);
        try{
            GeoSheet.Shape boundary=new GeoSheet.Shape("fence");boundary.points.addAll(outline);
            GeoSheet.Shape shape=new GeoSheet.Shape("draft");shape.points.addAll(draft);
            JSONArray a=new JSONArray();for(GeoSheet.Shape s:extras)a.put(s.json());
            b.putString("outline",boundary.json().toString());b.putString("shape",shape.json().toString());b.putString("extras",a.toString());
            b.putInt("mode",mode);b.putBoolean("dirty",dirty);b.putDouble("x",map.lng());b.putDouble("y",map.lat());b.putDouble("zoom",map.zoom);
        }catch(Exception ignored){}
    }
    void restore(Bundle b)throws Exception{
        if(!b.containsKey("outline"))return;
        outline.clear();outline.addAll(GeoSheet.Shape.read(new JSONObject(b.getString("outline"))).points);
        draft.addAll(GeoSheet.Shape.read(new JSONObject(b.getString("shape"))).points);
        JSONArray all=new JSONArray(b.getString("extras"));for(int i=0;i<all.length();i++)extras.add(GeoSheet.Shape.read(all.getJSONObject(i)));
        mode=b.getInt("mode");dirty=b.getBoolean("dirty");map.center(b.getDouble("x"),b.getDouble("y"),b.getDouble("zoom"));
    }
}
