package cn.roadlens;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.net.Uri;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.documentfile.provider.DocumentFile;
import org.json.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import static cn.roadlens.Ui.*;

public final class MainActivity extends ComponentActivity {
    static final int RECORD=41,TREE=42,ONE=43,PERMS=44,MAP=45,AR_CHECK=46,ATLAS=47,PACK=48,FENCE=49,DISTRICT=50,RESTORE_MAP=51;
    WorldIndex world;
    String selection="";
    boolean worldMode(){return settings!=null&&settings.optBoolean("world");}
    SurveyMap survey;
    java.util.List<References.Item> refs=new ArrayList<>();
    int refPage=0;String refFilter="";
    String note="";
    boolean projectRefs=false;
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    Ui u;
    File root,road,single;
    JSONObject settings;
    Archive.Review review;
    Coverage c;
    Set<String> waived;
    String page="home",query="";
    LinearLayout body;
    AlertDialog wait;
    ProgressBar progress;
    TextView progressText;
    boolean busy;
    boolean[] options={true,true,true};
    Exporter plan;
    Intent pending;
    interface Work {void run()throws Exception;}
    void safe(Work w){
        try{w.run();}catch(Exception e){error(e);}
    }
    void error(Throwable e){
        android.util.Log.e("RoadLens","failed",e);
        if(isFinishing()||isDestroyed())return;
        new AlertDialog.Builder(this).setTitle("操作未完成").setMessage(e.getMessage()==null?e.toString():e.getMessage())
            .setPositiveButton("知道了",null).show();
    }
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);u=new Ui(this);
        getOnBackPressedDispatcher().addCallback(this,new OnBackPressedCallback(true){
            @Override public void handleOnBackPressed(){
                if(busy)return;
                if(page.equals("home"))finish();
                else if(page.equals("road"))home();
                else show("road");
            }
        });
        safe(()->{
            root=Archive.dir(getFilesDir(),"projects");
            if(state!=null){
                String last=state.getString("last","");
                if(!last.isEmpty()&&new File(last).isDirectory())road=new File(last);
                String file=state.getString("single","");if(!file.isEmpty())single=new File(file);
                projectRefs=state.getBoolean("projectRefs");if(state.getBooleanArray("options")!=null)options=state.getBooleanArray("options");
            }
            if(road!=null)load("road");else home();
        });
    }
    @Override protected void onSaveInstanceState(Bundle b){
        super.onSaveInstanceState(b);if(road!=null)b.putString("last",road.getAbsolutePath());
        if(single!=null)b.putString("single",single.getAbsolutePath());b.putBooleanArray("options",options);b.putBoolean("projectRefs",projectRefs);
    }
    @Override protected void onDestroy(){
        if(wait!=null)wait.dismiss();worker.shutdown();super.onDestroy();
    }
    void async(String title,Work w,Runnable success){
        if(busy)return;busy=true;
        LinearLayout p=u.col();p.setPadding(u.dp(24),u.dp(14),u.dp(24),u.dp(20));
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);progress.setIndeterminate(true);
        u.add(p,progress,6);progressText=u.info(p,"请稍候");
        wait=new AlertDialog.Builder(this).setTitle(title).setView(p).setCancelable(false).show();
        worker.execute(()->{
            try{w.run();runOnUiThread(()->{if(settle())safe(success::run);});}
            catch(Exception e){runOnUiThread(()->{if(settle())error(e);});}
        });
    }
    boolean settle(){busy=false;if(isDestroyed()||isFinishing())return false;if(wait!=null)wait.dismiss();return true;}
    void beginPage(String id,String eyebrow,String heading){
        page=id;
        LinearLayout shell=u.col();shell.setBackgroundColor(INK);
        ScrollView scroll=new ScrollView(this);scroll.setBackgroundColor(PAPER);scroll.setFillViewport(true);
        body=u.col();body.setPadding(u.dp(17),u.dp(16),u.dp(17),u.dp(32));scroll.addView(body);
        shell.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));setContentView(shell);u.inset(shell);
        LinearLayout nav=u.row();u.add(body,nav,0);
        if(!id.equals("home"))nav.addView(u.light("‹ 返回",()->{if(id.equals("road"))home();else show("road");}),
          new LinearLayout.LayoutParams(u.dp(72),u.dp(46)));
        u.flex(nav,u.txt("  "+eyebrow,14,GREEN,true));
        u.add(body,u.txt(heading,29,INK,true),14);
    }
    void row(LinearLayout parent,Button... buttons){LinearLayout r=u.row();for(Button b:buttons)u.flex(r,b);u.add(parent,r,9);}
    LinearLayout form(){LinearLayout p=u.col();p.setPadding(u.dp(20),u.dp(6),u.dp(20),u.dp(16));return p;}
    void dialog(String title,LinearLayout fields,String ok,Work action){
        ScrollView scroll=new ScrollView(this);scroll.addView(fields);
        AlertDialog d=new AlertDialog.Builder(this).setTitle(title).setView(scroll)
            .setPositiveButton(ok,null).setNegativeButton("取消",null).show();
        d.getButton(-1).setOnClickListener(v->safe(()->{action.run();d.dismiss();}));
    }
    void confirm(String label,String message,Work action){
        new AlertDialog.Builder(this).setTitle(label).setMessage(message).setNegativeButton("取消",null)
            .setPositiveButton("确认", (d,w)->safe(action)).show();
    }
    String input(EditText field)throws Exception{
        String value=field.getText().toString().trim();
        if(value.isEmpty())throw new Exception("请填写名称");return value;
    }
    void home(){
        road=null;review=null;c=null;settings=null;selection="";world=null;refs=new ArrayList<>();survey=null;
        beginPage("home","沿途   /   0.5.0   本地工作区","空间采集");
        LinearLayout studio=u.card(body);studio.setBackground(u.box(INK,20));
        u.add(studio,u.txt("街区实景建档",23,WHITE,true),2);
        u.add(studio,u.txt("在线地图　·　电子围栏　·　实拍建模",14,0xffbcded6,false),6);
        u.add(studio,u.button("＋ 新建实景项目",LIME,INK,()->new WorldStudio(this).create()),16);
        u.add(studio,u.txt("手机本地处理，可导出三维粗模和 AI 参考包",12,0xffc0ded7,false),10);
        row(body,u.primary("＋ 路线项目",()->name(null,"project",root)),u.light(query.isEmpty()?"搜索":"清除筛选",()->{
            if(!query.isEmpty()){query="";home();return;}
            LinearLayout box=form();EditText input=u.field(box,"项目或道路","");dialog("查找道路",box,"搜索",()->{query=input.getText().toString().trim();home();});
        }));
        File[] projects=Archive.dirs(root);
        for(int k=projects.length-1;k>=0;k--){
            File project=projects[k];
            try{
                String n=Archive.obj(new File(project,"project.json")).getString("name");
                File[] roads=Archive.dirs(new File(project,"roads"));
                ArrayList<File> chosen=new ArrayList<>();
                for(File rd:roads)if(n.contains(query)||Archive.road(rd).optString("name").contains(query))chosen.add(rd);
                if(chosen.isEmpty()&&!n.contains(query))continue;
                LinearLayout card=u.card(body);u.title(card,n);
                boolean space=roads.length>0&&Archive.road(roads[0]).optBoolean("free");
                boolean district=roads.length>0&&Archive.road(roads[0]).optBoolean("world");
                String group=district?"实景项目":space?"自由空间":roads.length+" 条路线";
                TextView total=u.info(card,group);
                worker.execute(()->{long size=Archive.size(project);runOnUiThread(()->total.setText(group+"  ·  "+Archive.bytes(size)));});
                for(File rd:chosen){
                    JSONObject cfg=Archive.road(rd);
                    File tasks=new File(rd,"reshoot_tasks.json");
                    String status=district?(SurveyMap.base(rd).exists()||FenceFile.path(rd).exists()?"实景建档":"继续建图"):space?"打开空间":tasks.exists()?"待处理 "+Archive.obj(tasks).getJSONArray("open").length():"进入分析";
                    Button b=u.button(cfg.optString("name")+"   ›\n"+Archive.takes(rd).length+" 段录像  ·  "+status,PALE,INK,()->{road=rd;load("road");});
                    b.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);b.setPadding(u.dp(13),u.dp(11),u.dp(13),u.dp(11));u.add(card,b,9);
                }
                if(space||district)row(card,u.light("项目管理",()->manage(project,"project")));
                else row(card,u.primary("＋ 添加道路",()->editRoad(project,null)),u.light("项目管理",()->manage(project,"project")));
            }catch(Exception e){u.info(body,"项目读取异常 · "+e.getMessage());}
        }
        u.add(body,u.txt("更多采集模式",18,INK,true),20);
        LinearLayout quick=u.card(body);quick.setBackground(u.box(INK,19));
        u.add(quick,u.txt("自由空间",21,LIME,true),1);
        u.add(quick,u.txt("贴面网格　·　引导球　·　暂停查漏",14,WHITE,false),9);
        row(quick,u.button("深度扫描",LIME,INK,()->startFree(true)),u.button("普通取景",0xff315850,WHITE,()->startFree(false)));
        u.add(quick,u.txt("无需地图或 GPS。贴面引导需设备支持 AR 深度。",12,0xffc3e1da,false),9);
        u.add(quick,u.button("检查 AR 服务",0xff1d3c38,0xffd9f9ef,
            ()->startActivityForResult(new Intent(this,SpaceActivity.class).putExtra("inspectAR",true),AR_CHECK)),8);
        LinearLayout line=u.card(body);u.title(line,"沿线采集");
        u.info(line,"按步行路线划定两侧虚拟墙，查看分段缺口。");
        row(line,u.primary("从地图开始",()->quick(true)),u.light("先走一遍",()->quick(false)));
        u.info(body,"本机保存 · 卸载会清空应用数据，请先导出原片。拍摄时遵守现场管理要求，留意行人。");
    }
    void startFree(boolean depth){
        safe(()->{
            File project=Archive.create(root,"project","空间 "+Archive.date(System.currentTimeMillis()));
            road=Archive.create(new File(project,"roads"),"road","自由扫描");
            Archive.save(new File(road,"road.json"),Archive.road(road).put("free",true));
            async("准备自由空间",this::readRoad,()->{roadPage();launchFree(depth);});
        });
    }
    boolean free(){return settings!=null&&settings.optBoolean("free");}
    void launchFree(boolean depth){
        if(depth&&!getPreferences(0).getBoolean("arNotice",false)){
            TextView info=u.txt("深度模式使用 Google 提供的 Google Play Services for AR（ARCore），相关数据处理受 Google 隐私政策约束。\nhttps://policies.google.com/privacy\n\n手机可能提示安装或更新 AR 服务。应用将原片和拍摄记录保存在本机。引导白线只显示在取景中。普通取景无需 AR 服务。",15,INK,false);
            info.setPadding(u.dp(20),u.dp(10),u.dp(20),u.dp(8));android.text.util.Linkify.addLinks(info,android.text.util.Linkify.WEB_URLS);
            new AlertDialog.Builder(this).setTitle("启用空间深度").setView(info)
                .setPositiveButton("继续",(d,i)->{getPreferences(0).edit().putBoolean("arNotice",true).apply();launchFree(true);})
                .setNegativeButton("普通取景",(d,i)->launchFree(false)).show();
            return;
        }
        pending=new Intent(this,depth?SpaceActivity.class:CaptureActivity.class).putExtra("road",road.getAbsolutePath()).putExtra("free",true);
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.CAMERA},PERMS);
        else startActivityForResult(pending,RECORD);
    }
    void quick(boolean map){
        safe(()->{
            File project=Archive.create(root,"project","实景 "+Archive.date(System.currentTimeMillis()));
            road=Archive.create(new File(project,"roads"),"road","步行 01");
            if(map)load("map");
            else async("建立采集项目",this::readRoad,()->{roadPage();capture(null,null);});
        });
    }
    void name(File item,String kind,File parent){
        safe(()->{
            boolean create=item==null;
            File f=create?null:new File(item,kind+".json");
            JSONObject obj=create?new JSONObject():Archive.obj(f);
            LinearLayout box=form();EditText e=u.field(box,"名称",obj.optString("name"));
            dialog(create?"新建校园项目":"修改名称",box,"保存",()->{
                String n=input(e);
                if(create)Archive.create(parent,kind,n);
                else Archive.save(f,obj.put("name",n));
                if(kind.equals("project")){query="";home();}else load("takes");
            });
        });
    }
    void manage(File item,String kind){
        boolean session=kind.equals("session");
        new AlertDialog.Builder(this).setTitle("管理").setItems(new String[]{"改名","删除"},(d,i)->{
            if(i==0)name(item,kind,null);else confirm("删除并移除本机文件？",
              session?"该片段的原片、传感器和方向证据将一并删除。已锁定的道路参考线将保留。":"包含的道路、原片和记录将一并删除，无法撤销。",
              ()->async("正在删除",()->Archive.remove(item),()->{if(session)load("takes");else home();}));
        }).show();
    }
    Spinner picker(LinearLayout box,String label,String[] choices,int active){
        u.info(box,label);Spinner s=new Spinner(this);
        ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,choices);
        s.setAdapter(adapter);s.setSelection(Math.max(0,active));s.setMinimumHeight(u.dp(46));u.add(box,s,0);return s;
    }
    CheckBox check(LinearLayout box,String label,boolean on){
        CheckBox cb=new CheckBox(this);cb.setTextColor(INK);cb.setText(label);cb.setChecked(on);cb.setMinHeight(u.dp(42));box.addView(cb);return cb;
    }
    void editRoad(File project,File existing){
        safe(()->{
            JSONObject data=existing==null?new JSONObject():Archive.road(existing);
            LinearLayout box=form();
            EditText name=u.field(box,"道路名称",data.optString("name")),
              start=u.field(box,"起点地标（可选）",data.optString("start")),
              end=u.field(box,"终点地标（可选）",data.optString("end")),
              zone=u.field(box,"可通行范围（可选）",data.optString("zone"));
            u.info(box,"目标相对首遍起点 → 终点，返程也不翻转");
            int mask=data.optInt("mask",Route.DEFAULT_MASK);
            CheckBox[] dirs=new CheckBox[8];
            for(int r=0;r<2;r++){
                LinearLayout row=u.row();box.addView(row);
                for(int d=r*4;d<r*4+4;d++){
                    CheckBox b=new CheckBox(this);b.setText(Route.DIR[d]);b.setTextSize(14);b.setTextColor(INK);
                    b.setChecked((mask&(1<<d))!=0);dirs[d]=b;u.flex(row,b);
                }
            }
            String[] profiles={"FHD","UHD","HD"};
            Spinner profile=picker(box,"目标画质 · 不支持时自动降低",new String[]{"1080p","4K","720p"},
                Arrays.asList(profiles).indexOf(data.optString("quality","FHD")));
            Spinner rate=picker(box,"帧率请求 · 实际以成片为准",new String[]{"30 fps","自动"},data.optInt("fps",30)==0?1:0);
            int[] sizes={8,12,16,24};
            Spinner scale=picker(box,"最小路段 · 重建参考线时生效",new String[]{"8 米","12 米","16 米","24 米"},
                Arrays.binarySearch(sizes,data.optInt("cell",12)));
            CheckBox buzz=check(box,"关键风险短震提示",data.optBoolean("vibrate",true));
            dialog(existing==null?"添加道路":"道路与录制设置",box,"保存",()->{
                String n=input(name);int selected=0;
                for(int i=0;i<8;i++)if(dirs[i].isChecked())selected|=1<<i;
                if(selected==0)throw new Exception("至少选择一个目标方向");
                road=existing==null?Archive.create(Archive.dir(project,"roads"),"road",n):existing;
                JSONObject j=Archive.road(road).put("name",n).put("start",start.getText().toString()).put("end",end.getText().toString())
                    .put("zone",zone.getText().toString()).put("mask",selected).put("quality",profiles[profile.getSelectedItemPosition()])
                    .put("fps",rate.getSelectedItemPosition()==0?30:0).put("cell",sizes[scale.getSelectedItemPosition()])
                    .put("vibrate",buzz.isChecked());
                Archive.save(new File(road,"road.json"),j);load("road");
            });
        });
    }
    void load(String where){
        async("核对录像与方向证据",this::readRoad,()->show(where));
    }
    void readRoad()throws Exception{
        Movie.recover(road);settings=Archive.road(road);waived=Archive.waivers(settings);
        review=Archive.review(road,true);c=review.c;
        survey=SurveyMap.open(road,c);survey.save();refs=References.list(road);
        world=worldMode()&&survey.ready()?new WorldIndex(survey.map,refs):null;
    }
    void show(String where){
        switch(where){case "map":mapPage();break;case "refs":gallery();break;case "tasks":tasks();break;case "matrix":matrix();break;case "takes":takes();break;
            case "export":exportPage();break;default:roadPage();}
    }
    void openOverview(File dir){
        startActivity(new Intent(this,SpaceReviewActivity.class).putExtra("file",new File(dir,"overview.ply").getAbsolutePath()));
    }
    void openModel(File dir){
        startActivity(new Intent(this,SpaceReviewActivity.class).putExtra("file",new File(dir,"room.ply").getAbsolutePath()));
    }
    void spacePage()throws Exception{
        beginPage("road","自由采集   /   无需定位",Archive.obj(new File(road.getParentFile().getParentFile(),"project.json")).optString("name"));
        JSONObject report=Archive.obj(new File(road,"space_report.json"));
        LinearLayout main=u.card(body);main.setBackground(u.box(INK,18));
        u.add(main,u.txt(report.optInt("readable")+" 段原片",20,WHITE,true),2);
        u.add(main,u.txt("画质合格样本 "+report.optInt("clear")+" / "+report.optInt("samples")+"　·　样本数不代表面积",13,0xffc8dfd7,false),7);
        u.add(main,u.txt(report.optString("comparison"),13,LIME,false),4);
        String id=report.optString("lastModel"),sketch=report.optString("lastOverview");
        if(!sketch.isEmpty()){
            File overview=new File(new File(road,"sessions"),sketch);
            u.add(main,u.button("空间速览  ·  估计 "+report.optInt("lastOverviewFaces")+" 面",LIME,INK,()->openOverview(overview)),12);
        }
        if(!id.isEmpty()){
            File last=new File(new File(road,"sessions"),id);
            u.add(main,u.button((sketch.isEmpty()||id.equals(sketch)?"复核网格":"其他片段的复核网格")+"  ·  "+report.optInt("lastFaces")+" 面",PALE,INK,()->openModel(last)),12);
        }
        row(main,u.button("深度扫描",id.isEmpty()&&sketch.isEmpty()?LIME:PALE,INK,()->launchFree(true)),u.button("普通取景",0xff315850,WHITE,()->launchFree(false)));
        u.info(body,"暂停后可以对着实景查漏，再点继续补拍。结束后白线会清空，下次扫描重新开始。普通取景保留录像和局部纹理提示。");
        if(!note.isEmpty()){u.info(body,note);note="";}
        JSONArray a=report.getJSONArray("takes");
        if(a.length()>0){
            JSONObject last=a.getJSONObject(a.length()-1);
            LinearLayout tips=u.card(body);u.title(tips,"补拍建议");u.info(tips,last.optString("suggestion"));
            if(!last.optJSONObject("risks").toString().equals("{}"))u.info(tips,last.optJSONObject("risks").toString());
        }
        row(body,u.primary("原片与记录",this::takes),u.light("参考图库  "+refs.size(),()->{refFilter="";refPage=0;gallery();}));
        row(body,u.primary("导出素材",this::exportPage),u.light("返回项目",this::home));
        u.info(body,"深度扫描使用 Google Play Services for AR（ARCore），由 Google 提供，适用 Google 隐私政策。");
        row(body,u.light("查看 Google 隐私政策",()->safe(()->startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://policies.google.com/privacy"))))));
    }
    void roadPage(){
        if(worldMode()){new WorldStudio(this).page();return;}
        if(free()){safe(this::spacePage);return;}
        beginPage("road","道路任务",settings.optString("name"));
        String a=settings.optString("start"),b=settings.optString("end"),z=settings.optString("zone");
        u.info(body,(a.isEmpty()?"起点":a)+" → "+(b.isEmpty()?"终点":b)+(z.isEmpty()?"":"  ·  "+z));
        LinearLayout main=u.card(body);main.setBackground(u.box(INK,18));
        u.add(main,u.txt(c.route==null?"参考路线待建立":("约 "+Math.round(c.route.length)+" 米　"+c.route.count+" 段　首遍正向固定"),14,LIME,true),1);
        u.add(main,u.txt(c.summary(),19,WHITE,true),12);
        if(!review.comparison.isEmpty())u.add(main,u.txt(review.comparison,14,LIME,false),8);
        String directions="";for(int i=0;i<8;i++)if((c.mask&(1<<i))!=0)directions+=Route.DIR[i]+"　";
        u.add(main,u.txt("目标　"+directions,14,WHITE,false),9);
        u.add(main,u.button(c.route==null?"开始首遍采集":"追加录制",LIME,INK,()->capture(null,null)),16);
        row(body,u.primary("地图与路线",this::mapPage),u.light("参考图库  "+refs.size(),()->{refPage=0;refFilter="";gallery();}));
        row(body,u.light(survey.corridor==null?"＋ 划定两侧虚拟墙":"虚拟墙    "+survey.corridor.summary(),this::corridorPage));
        if(!note.isEmpty()){u.info(body,note);note="";}
        u.info(body,c.route==null?
          "先等卫星定位稳定，再单向走一条约 30–100 米的道路。避免中途折返或在分支换路。定位不足时保留时间与原片。":
          "每格代表一段路的一个方向。满足规则需要清晰、可匹配、来自不同位置的画面。无法据此判断三维表面是否拍全。");
        int manual=0;for(String key:c.notPlaced.keySet())if(!waived.contains("review-"+key))manual++;
        row(body,u.primary("补拍与复核  "+(c.tasks.size()+manual),()->show("tasks")),u.light("方向矩阵",()->show("matrix")));
        row(body,u.light("录像记录  "+Archive.takes(road).length,()->show("takes")),u.light("导出数据",()->show("export")));
        LinearLayout health=u.card(body);u.title(health,"采样与可信度");
        u.info(health,"原片可读 "+review.activeTakes+" 段　异常 "+review.broken+" 段\n画质采样 "+c.total+" 帧　数据行异常 "+c.invalidRows+
            "\n未定位或离路 "+c.offRoad+"　路口歧义 "+c.ambiguous+"　跳点 "+c.jumps+"\n方向存疑 "+c.noHeading+"　重复帧不增加有效位置");
        if(c.route!=null)u.info(health,"参考线只覆盖首遍可靠定位的范围，路外、首尾缺失部分不会自动推算。若方向有误，可从录像记录重新选定参考线。");
        if(review.broken>0)u.add(health,u.button("检查异常录像",RED,WHITE,()->show("takes")),8);
        u.info(body,"录制偏好 "+settings.optString("quality")+" · "+(settings.optInt("fps")==0?"自动帧率":"30 fps")+" · 原始无声 MP4");
        row(body,u.light("道路与录制设置",()->editRoad(null,road)),u.light("删除道路",()->confirm("删除整条道路？","将清除本机该道路的原片与报告，无法撤销。",()->async("清理文件",()->Archive.remove(road),this::home))));
    }
    void extract(String where){
        async("从原片筛选参考图",()->{
            Campus m=SurveyMap.model(road);
            int n=0,failed=0;
            for(File t:Archive.takes(road))if(!References.index(t).exists()){
                if(t.getUsableSpace()<300L*1024*1024){note="空间不足，原片已保留，可稍后补选图";break;}
                try{n+=References.extract(t,m);}catch(Exception|OutOfMemoryError e){android.util.Log.e("RoadLens","decode",e);failed++;}
            }
            if(note.isEmpty())note="新增 "+n+" 张待审图"+(failed>0?" · "+failed+" 段提取异常，原片保留":"");
            readRoad();
        },()->show(where));
    }
    void corridorPage(){
        beginPage("curtains","沿线  /  目标范围","两侧虚拟墙");
        if(survey.map.roads.isEmpty()){
            u.info(body,"先导入步行线，或沿路线单向录制，取得一条有可靠定位的参考轨迹。");
            row(body,u.primary("导入道路",this::mapPage),u.light("先录一遍",()->capture(null,null)));return;
        }
        u.info(body,"按起点走向终点定义左右。点两个路网节点，程序沿最短连通路径划墙。墙只用来分配视角，真实表面与距离仍需实测。");
        CampusMap map=new CampusMap(this,false);map.set(survey);
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-1,u.dp(270));size.topMargin=u.dp(10);body.addView(map,size);
        Corridor current=survey.corridor;JSONObject cfg=current==null?new JSONObject():current.config;
        map.selectedStart=cfg.optInt("start",survey.map.roads.get(0).a.i);
        map.selectedEnd=cfg.optInt("end",survey.map.roads.get(survey.map.roads.size()-1).b.i);
        TextView selection=u.txt("",14,GREEN,true);u.add(body,selection,9);
        boolean[] begin={true};
        Runnable show=()->{
            selection.setText("起点 "+(map.selectedStart+1)+"  →  终点 "+(map.selectedEnd+1)+"　请点选"+(begin[0]?"起点":"终点"));
            map.invalidate();
        };
        map.select=v->{if(begin[0])map.selectedStart=v;else map.selectedEnd=v;begin[0]=!begin[0];show.run();};show.run();
        row(body,u.light("放大",()->{map.zoom=Math.min(64,map.zoom*1.7);map.invalidate();}),u.light("全图",()->{map.zoom=1;map.offX=map.offY=0;map.invalidate();}),
            u.light("反向",()->{int x=map.selectedStart;map.selectedStart=map.selectedEnd;map.selectedEnd=x;show.run();}));
        LinearLayout dims=u.row();u.add(body,dims,2);
        LinearLayout a=u.col(),b=u.col();u.flex(dims,a);u.flex(dims,b);
        EditText l=u.field(a,"左侧距中心线（米）",cfg.optString("left","12")),r=u.field(b,"右侧距中心线（米）",cfg.optString("right","12"));
        EditText height=u.field(a,"虚拟墙高（米）",cfg.optString("height","9")),eye=u.field(b,"相机离地（米）",cfg.optString("eye","1.55"));
        for(EditText v:new EditText[]{l,r,height,eye})v.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        row(body,u.primary("沿路径划墙并复评",()->safe(()->{
            JSONObject j=Corridor.create(survey.map,map.selectedStart,map.selectedEnd,Double.parseDouble(input(l)),Double.parseDouble(input(r)),Double.parseDouble(input(height)),Double.parseDouble(input(eye)));
            async("复核原片的方向证据",()->{
                Archive.save(Corridor.configFile(road),j);
                Archive.save(new File(road,"itinerary.json"),new JSONObject().put("start",j.getInt("start")).put("fill",true));
                readRoad();
            },this::corridorPage);
        })));
        if(!survey.corridorWarning.isEmpty())u.info(body,survey.corridorWarning);
        if(current==null)return;
        u.title(body,"当前目标 · 约 "+Math.round(cfg.optDouble("length"))+" 米");
        u.info(body,current.summary()+"\n珊瑚色线在左，紫色线在右。下方从上到下是墙的上、中、下部，横向看各路段。橙色缺画面，蓝色有清晰画面，绿色有不同角度。");
        for(int side=0;side<2;side++){
            u.add(body,u.txt(side==0?"左侧":"右侧",15,INK,true),8);
            HorizontalScrollView scroll=new HorizontalScrollView(this);LinearLayout line=u.row();scroll.addView(line);
            for(int i=side;i<current.panels.size();i+=2){
                Corridor.Panel p=current.panels.get(i);LinearLayout col=u.col();
                TextView t=u.txt(""+(p.seq+1),12,DIM,true);t.setGravity(Gravity.CENTER);col.addView(t);
                for(int y=2;y>=0;y--){
                    Corridor.Bin bin=p.bins[y];int state=bin.state();int row=y;
                    TextView x=u.txt(new String[]{"·","1","✓"}[state],14,INK,true);x.setGravity(Gravity.CENTER);
                    x.setBackground(u.box(new int[]{0xffffd6a2,0xffa9deff,0xff91efc1}[state],5));
                    x.setOnClickListener(v->{String text=p.label()+Corridor.LEVEL[row]+"　清晰关联样本 "+bin.n;
                        new AlertDialog.Builder(this).setTitle(text).setMessage(bin.varied?"已有多角度方向证据，实物是否遮挡仍需检查。":"对准这部分，从两处不同位置拍摄。")
                        .setPositiveButton("去拍摄",(d,k)->{captureWall(p,row);}).setNegativeButton("关闭",null).show();});
                    LinearLayout.LayoutParams box=new LinearLayout.LayoutParams(u.dp(35),u.dp(31));box.setMargins(2,2,2,2);col.addView(x,box);
                }
                line.addView(col);
            }
            u.add(body,scroll,2);
        }
        row(body,u.primary("进入取景",()->capture(null,null)),u.light("补拍路线",this::mapPage));
        row(body,u.light("关闭本路线的虚拟墙",()->async("更新路线",()->{
            Archive.save(Corridor.configFile(road),new JSONObject().put("enabled",false));readRoad();
        },this::roadPage)));
    }
    void captureWall(Corridor.Panel p,int row){
        Intent i=new Intent(this,CaptureActivity.class).putExtra("road",road.getAbsolutePath())
          .putExtra("goal","补拍虚拟墙 · "+p.label()+Corridor.LEVEL[row]).putExtra("task","wall/"+p.seq+"/"+p.left+"/"+row)
          .putExtra("panel",2*p.seq+(p.left?0:1)).putExtra("band",row);
        openRoute(i);
    }
    void editFence(){
        startActivityForResult(new Intent(this,FenceActivity.class).putExtra("road",road.getAbsolutePath()),FENCE);
    }
    void mapPage(){
        beginPage("map","项目底图  /  北向上","地图与路线");
        row(body,u.light(survey.fence==null?"在线地图与电子围栏":"修改围栏 · "+survey.fence.stats(),this::editFence));
        Campus m=survey.map;
        if(!survey.imported){
            u.info(body,"导入 WGS84 GeoJSON。可步行线共用路口顶点，建筑用带唯一 id 的闭合多边形。只含目标道路和建筑，4 MB 以内。一个项目固定一份底图。");
            row(body,u.primary("选择 GeoJSON 文件",()->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
              .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),MAP)));
        }
        u.info(body,(survey.imported?"已绑定底图":survey.fence!=null?"围栏项目":"首遍轨迹")+" · "+m.roads.size()+" 路段　"+m.walls.size()+" 立面　"+m.assets.length()+" 设施"+(m.skipped>0?"　略过 "+m.skipped+" 项":""));
        CampusMap map=new CampusMap(this,false);map.set(survey);
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-1,u.dp(304));size.topMargin=u.dp(10);body.addView(map,size);
        TextView status=u.txt("",16,GREEN,true),steps=u.txt("",14,DIM,false);
        Runnable update=()->{
            map.invalidate();
            status.setText((survey.fill?"补拍":"首次")+" · "+survey.plan.summary()+(survey.unmatched>0?"\n"+survey.unmatched+" 面未自动规划，可单选立面":""));
            if(survey.fence!=null)status.append("\n"+survey.fenceInfo());
            steps.setText(survey.steps());
            if(!survey.target.isEmpty()&&survey.unmatched>0)status.setText("没有找到能看见所选立面的步道，请核对地图或另选目标");
        };
        map.change=()->async("沿道路重新规划",()->{survey.compute();survey.save();},update);
        row(body,u.light("放大",()->{map.zoom=Math.min(64,map.zoom*1.7);map.invalidate();}),
          u.light("全图",()->{map.zoom=1;map.offX=map.offY=0;map.invalidate();}),
          u.light("缩小",()->{map.zoom=Math.max(1,map.zoom/1.7);map.invalidate();}));
        u.info(body,"轻点道路节点设起点，拖动平移。黄线是计划，蓝点为采集轨迹，绿底路段有分散画质证据。浅绿墙边有确认图。");
        row(body,u.primary("首次遍历",()->{survey.fill=false;survey.target="";map.change.run();}),
                 u.primary("规划补拍",()->{survey.fill=true;survey.target="";map.change.run();}));
        u.add(body,status,10);update.run();
        if(!m.walls.isEmpty()){
            ArrayList<String> opts=new ArrayList<>(),ids=new ArrayList<>();
            opts.add("全部无确认图的立面");ids.add("");
            for(Campus.Wall w:m.walls)if(!survey.confirmed.contains(w.id)||w.id.equals(survey.target)){opts.add(w.label()+" · "+w.id);ids.add(w.id);}
            Spinner target=picker(body,"缺图立面，可单独指定观察目标",opts.toArray(new String[0]),ids.indexOf(survey.target));
            row(body,u.light("纳入补拍",()->{survey.target=ids.get(target.getSelectedItemPosition());survey.fill=true;map.change.run();}),
                    u.light("看参考图",()->{refFilter=ids.get(target.getSelectedItemPosition());refPage=0;gallery();}));
        }
        row(body,u.primary("进入取景",()->capture(null,null)),u.light("两侧虚拟墙",this::corridorPage));
        u.info(body,"仅沿已知路网给出顺序，实际通行请看现场。分支或折返建议分道路录制。清晰度、方向、立面各自复核。");
        u.add(body,steps,3);
    }
    void gallery(){
        beginPage("refs","整个项目  /  原片选帧","建模参考图库");
        if(!note.isEmpty()){u.info(body,note);note="";}
        u.info(body,(survey.imported?"每段随时长最多选 72 张，":"每段最多选 10 张，")+"按清晰度、差异和新角度筛选。拍摄时点「标记路段」可优先留图。位置和方向只生成候选。");
        ArrayList<References.Item> visible=new ArrayList<>();
        for(References.Item it:refs)if(refFilter.isEmpty()||refFilter.equals("pending")&&"pending".equals(it.data.optString("state"))||
            refFilter.equals(it.data.optString("face"))||(world==null?refFilter.equals(it.data.optString("candidate")):world.matches(it.id(),refFilter)))visible.add(it);
        row(body,u.light("全部",()->{refFilter="";refPage=0;gallery();}),u.light("待确认",()->{refFilter="pending";refPage=0;gallery();}),
            u.primary("补选新片",()->extract("refs")));
        u.info(body,"当前 "+visible.size()+" 张 · 已确认 "+survey.confirmed.size()+" 个立面"+(refFilter.isEmpty()?"":" · "+refFilter));
        int first=Math.min(refPage*6,Math.max(0,visible.size()-1));
        for(int i=first;i<Math.min(first+6,visible.size());i++){
            References.Item item=visible.get(i);JSONObject j=item.data;LinearLayout box=u.card(body);
            ImageView v=new ImageView(this);v.setAdjustViewBounds(true);v.setMaxHeight(u.dp(245));v.setBackgroundColor(INK);
            u.add(box,v,0);showPhoto(v,item.photo,760);
            String id=j.optString("candidate");Campus.Wall w=survey.map.byId.get(id);
            String status="confirmed".equals(j.optString("state"))?"已确认 · "+j.optString("face")+" "+j.optString("prototype"):
                "rejected".equals(j.optString("state"))?"已排除":w==null?"待人工归类":"候选 "+w.label()+(j.optBoolean("stableUnderPerturbation")?"":" · 有歧义");
            if(world!=null&&world.frames.containsKey(item.id())){
                WorldLens.Match match=world.frames.get(item.id());
                if("pending".equals(j.optString("state")))status=match.hits.isEmpty()?"待人工归类":"候选 "+String.join("、",match.hits.keySet());
                u.info(box,match.rays>1?"全幅取景估算 · "+match.rays+" 个方向":match.rays==1?"仅有中心视线":"定位或朝向待核对");
            }
            u.add(box,u.txt(status,16,INK,true),9);
            u.info(box,takeName(item.take)+" · 约 "+j.optLong("take_ms")/1000.0+" 秒　"+j.optInt("width")+" × "+j.optInt("height")+
                (j.optString("issue").isEmpty()?"":"\n"+j.optString("issue")));
            if(survey.fence!=null)u.info(box,"按当前围栏 · "+survey.fence.classify(j.optDouble("lon"),j.optDouble("lat"),j.optDouble("accuracy")).text);
            row(box,u.primary("查看与归档",()->reviewPhoto(item)),u.light("回看原片",()->play(item.take,j.optLong("take_ms"))));
            if(world!=null&&"confirmed".equals(j.optString("state"))&&survey.map.byId.containsKey(j.optString("face")))
                u.add(box,u.light(j.has("wallQuadUV")?"重新校正或移除贴图":"点四角贴到这面墙",()->FacadePhoto.open(this,item)),7);
            v.setOnClickListener(e->reviewPhoto(item));
        }
        if(refPage>0)row(body,u.light("上一页",()->{refPage--;gallery();}));
        if(first+6<visible.size())row(body,u.light("下一页",()->{refPage++;gallery();}));
        row(body,free()?u.light("回到空间",this::roadPage):u.light("缺图与路线",this::mapPage),worldMode()?u.primary("导出 AI 包",()->new WorldStudio(this).export()):u.primary("导出",this::exportPage));
    }
    void showPhoto(ImageView v,File file,int limit){
        worker.execute(()->{
            BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;BitmapFactory.decodeFile(file.getPath(),o);
            o.inJustDecodeBounds=false;o.inSampleSize=1;while(Math.max(o.outHeight,o.outWidth)/o.inSampleSize>limit)o.inSampleSize*=2;
            Bitmap b=BitmapFactory.decodeFile(file.getPath(),o);v.post(()->v.setImageBitmap(b));
        });
    }
    void reviewPhoto(References.Item item){
        LinearLayout box=form();JSONObject j=item.data;ImageView v=new ImageView(this);v.setAdjustViewBounds(true);u.add(box,v,0);showPhoto(v,item.photo,1440);
        String initial=j.optString("face");
        WorldLens.Match projected=world==null?null:world.frames.get(item.id());
        if(initial.isEmpty())initial=projected==null?j.optString("candidate"):world.matches(item.id(),refFilter)?refFilter:projected.center;
        u.info(box,"射线候选 "+(projected==null?j.optString("candidates"):projected.hits.keySet().toString())+"　时间是近似值。请核对朝向、遮挡、隐私和可辨认细节。");
        Spinner kind=picker(box,"参考用途",References.TYPES,Arrays.asList(References.KEYS).indexOf(free()&&j.optString("state").equals("pending")?"other":j.optString("kind")));
        ArrayList<String> opts=new ArrayList<>(),ids=new ArrayList<>();ids.add("");opts.add("未绑定立面");
        for(Campus.Wall w:survey.map.walls){ids.add(w.id);opts.add(w.label()+" · "+w.id);}
        if(world!=null)for(WorldIndex.Target t:world.objects.values())if(!t.kind.equals("wall")){ids.add(t.id);opts.add(t.name+" · "+t.id);}
        Spinner wall=picker(box,"关联对象",opts.toArray(new String[0]),ids.indexOf(initial));
        EditText group=u.field(box,"原型编号或备注，例如 lamp 或 paving",j.optString("prototype"));
        Spinner state=picker(box,"处理结果",new String[]{"人工确认","退回待审","排除这张图"},0);
        dialog("核对实拍参考",box,"保存",()->{
            String type=References.KEYS[kind.getSelectedItemPosition()],id=ids.get(wall.getSelectedItemPosition());
            String flag=new String[]{"confirmed","pending","rejected"}[state.getSelectedItemPosition()];
            if(flag.equals("confirmed")&&type.equals("facade")&&id.isEmpty())throw new IOException("请选择对应立面。没有底图可先选其他用途");
            if(world!=null&&type.equals("facade")&&!survey.map.byId.containsKey(id))type="paving";
            final String purpose=type;
            String key=group.getText().toString().trim(),face=world!=null||type.equals("facade")?id:"";
            async("保存归档",()->{References.tag(item,flag,purpose,face,key.isEmpty()?purpose:key);readRoad();},this::gallery);
        });
    }
    void capture(Coverage.Task task,String manual){
        Intent i=new Intent(this,CaptureActivity.class).putExtra("road",road.getAbsolutePath()).putExtra("world",worldMode());
        if(task!=null)i.putExtra("goal","补拍 · "+task.title).putExtra("dir",task.dir).putExtra("first",task.first)
                .putExtra("last",task.last).putExtra("task",task.key());
        if(manual!=null)i.putExtra("goal","复核补录，沿首遍正向行走").putExtra("task",manual);
        openRoute(i);
    }
    void openRoute(Intent i){
        pending=i;
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED||
           checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{Manifest.permission.CAMERA,Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION},PERMS);
        }else startActivityForResult(i,RECORD);
    }
    @Override public void onRequestPermissionsResult(int code,String[] p,int[] grants){
        super.onRequestPermissionsResult(code,p,grants);
        if(code==PERMS&&pending!=null){
            if(checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED)startActivityForResult(pending,RECORD);
            else u.say("相机权限未开启，可在应用权限中允许相机");
        }
    }

    void image(LinearLayout box,Sample ref){
        if(ref==null){u.info(box,"无相邻参考图，请结合地标核对");return;}
        File take=new File(new File(road,"sessions"),ref.session);
        File f=new File(new File(take,"keyframes"),ref.thumb);
        if(f.isFile()){
            ImageView v=new ImageView(this);v.setImageBitmap(BitmapFactory.decodeFile(f.getPath()));
            v.setScaleType(ImageView.ScaleType.FIT_CENTER);v.setBackground(u.box(INK,10));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,u.dp(144));lp.topMargin=u.dp(10);box.addView(v,lp);
            v.setOnClickListener(q->play(take,ref.ms));
        }
        u.info(box,"定位参考 · "+takeName(take)+" 约 "+ref.time()+"\n附近画面仅帮助认路，可能朝向别处。");
        u.add(box,u.light("从附近时间回放",()->play(take,ref.ms)),7);
    }
    String takeName(File dir){
        try{return Archive.obj(new File(dir,"session.json")).optString("name",dir.getName());}
        catch(Exception e){return dir.getName();}
    }
    void waive(Collection<String> ids,boolean on,String next){
        safe(()->{
            if(on)waived.addAll(ids);else waived.removeAll(ids);
            settings.put("waived",new JSONArray(waived));Archive.save(new File(road,"road.json"),settings);load(next);
        });
    }
    void tasks(){
        beginPage("tasks","按缺口与原因合并","补拍与复核");
        u.info(body,"左右始终按道路起点面向终点判断。只在允许通行的范围内移动，遇到遮挡先确认现场。");
        if(!review.comparison.isEmpty())u.info(body,review.comparison);
        int n=0;
        for(Coverage.Task task:c.tasks){
            LinearLayout p=u.card(body);
            u.add(p,u.txt("任务 "+(++n)+"　"+(task.state==Coverage.UNKNOWN?"低可信":"道路级估计"),13,GREEN,true),0);
            u.title(p,task.title);u.info(p,task.why+"。"+Coverage.ACTION[task.state]);
            image(p,task.ref);
            row(p,u.primary("去补拍",()->capture(task,null)),u.light("无需采集",()->confirm("豁免这段方向？",
                "保留现有证据，可在方向矩阵重新打开。",()->waive(task.ids,true,"tasks"))));
        }
        for(Sample s:c.notPlaced.values()){
            String id="review-"+s.session;
            if(waived.contains(id))continue;
            n++;LinearLayout p=u.card(body);u.title(p,"?　时间复核");
            u.info(p,"部分画面缺少可信位置、路径有歧义或没有分析帧，无法判断具体缺口。请回看地标和手工标记。");
            image(p,s);
            row(p,u.primary("重新采集",()->capture(null,id)),u.light("已人工核对",()->waive(Collections.singleton(id),true,"tasks")));
        }
        if(n==0)u.info(body,c.total==0?"先录制一段道路视频。":"当前没有待处理项，请结合原片核对实际覆盖。");
        if(!waived.isEmpty())u.add(body,u.light("重新打开全部豁免项（"+waived.size()+" 格或记录）",()->waive(new HashSet<>(waived),false,"tasks")),12);
    }
    void matrix(){
        beginPage("matrix","按单元查看证据","方向矩阵");
        if(c.route==null){
            u.info(body,"尚无连续可靠的参考轨迹，无法显示空间矩阵。请在录像记录中查看时间标记或选择一条已有轨迹。");
            row(body,u.primary("查看录像记录",()->show("takes")));return;
        }
        u.info(body,"✓ 满足道路规则　△ 位置或视角单一　! 画质不足\n× 未见方向证据　? 未知　— 人工豁免\n点按格子查看原始证据，可横向滑动。");
        HorizontalScrollView scroll=new HorizontalScrollView(this);LinearLayout grid=u.col();
        scroll.addView(grid);u.add(body,scroll,15);
        int[] bg={0xffffe1d7,0xffffdca9,0xffffefc4,0xffdbe1ea,0xffbfebcd,0xffe3e4df};
        for(int i=-1;i<c.cells.length;i++){
            LinearLayout r=u.row();u.add(grid,r,4);
            TextView interval=u.txt(i<0?"起点 → 终点":c.route.interval(i,i),13,INK,true);
            r.addView(interval,new LinearLayout.LayoutParams(u.dp(111),-2));
            for(int d=0;d<8;d++){
                if((c.mask&(1<<d))==0)continue;
                if(i<0){
                    TextView label=u.txt(Route.DIR[d],14,INK,true);label.setGravity(Gravity.CENTER);
                    r.addView(label,new LinearLayout.LayoutParams(u.dp(60),-2));continue;
                }
                Coverage.Cell cell=c.cells[i][d];int state=cell.state();
                Button b=u.button(Coverage.SIGN[state]+" "+cell.effective,bg[state],INK,()->cell(cell));
                b.setContentDescription(c.route.interval(i,i)+" "+Route.DIR[d]+Coverage.LABEL[state]);
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(u.dp(56),u.dp(51));lp.setMargins(u.dp(2),0,u.dp(2),0);r.addView(b,lp);
            }
        }
        u.info(body,"格内数字为筛选后的有效样本数，位置分散程度单独判断。");
        row(body,u.primary("查看补拍建议",this::tasks));
    }
    void cell(Coverage.Cell x){
        LinearLayout box=form();
        u.info(box,x.reason()+"\n观察 "+x.attempts+"　有效 "+x.effective+"　重复 "+x.duplicates+
          "\n画质排除 "+x.bad+"　不确定 "+x.uncertain+"　位置跨度约 "+Math.round(x.span)+" 米");
        u.info(box,Coverage.ACTION[x.state()]);image(box,c.ref(x));
        for(int i=0;i<Math.min(x.keys.size(),6);i++){
            Coverage.Evidence e=x.keys.get(i);
            u.info(box,"有效帧 "+e.image.time()+" · 约 "+Math.round(e.s)+" 米 · 定位 ±"+Math.round(e.image.fix.accuracy)+" 米");
        }
        dialog(c.route.interval(x.i,x.i)+" · "+Route.DIR[x.d],box,x.waived?"重新打开":"人工豁免",
            ()->waive(Collections.singleton(x.id),!x.waived,"matrix"));
    }
    void play(File dir,long time){
        File video=new File(dir,"video.mp4");if(!video.isFile()){u.say("找不到原片");return;}
        VideoView view=new VideoView(this);MediaController ctl=new MediaController(this);
        view.setMediaController(ctl);ctl.setAnchorView(view);
        AlertDialog d=new AlertDialog.Builder(this).setTitle(takeName(dir)).setView(view).setPositiveButton("关闭",null).create();
        d.setOnDismissListener(q->view.stopPlayback());d.show();
        view.setOnPreparedListener(mp->{if(time>0)view.seekTo((int)Math.max(0,time-800));view.start();});
        view.setOnErrorListener((mp,what,extra)->{u.say("无法解码此片段，请导出原文件检查");return true;});
        view.setVideoPath(video.getAbsolutePath());
    }
    void takes(){
        beginPage("takes","原片及传感器记录","录像记录");
        u.info(body,free()?"每段保留原片，白线、光球和小地图只在取景中显示。":"暂停会封装当前片段，继续时创建新批次。请保留原片。参考线一经设定，后续补拍不会自动替换。");
        File[] fs=Archive.takes(road);
        for(int i=fs.length-1;i>=0;i--){
            File take=fs[i];LinearLayout p=u.card(body);
            try{
                JSONObject info=Archive.obj(new File(take,"session.json"));
                u.title(p,takeName(take));
                if(new File(take,"overview.ply").isFile())row(p,u.primary("空间速览 · 估计",()->openOverview(take)));
                if(new File(take,"room.ply").isFile())row(p,u.light("复核网格",()->openModel(take)));
                if(c.route!=null&&c.route.source.equals(take.getName()))u.info(p,"✓ 当前道路的参考首遍");
                u.info(p,info.optString("status")+"  ·  "+Archive.bytes(new File(take,"video.mp4").length()));
                if(info.optBoolean("readable"))u.info(p,info.optInt("width")+" × "+info.optInt("height")+"　"+
                    String.format(Locale.CHINA,"%.1f fps　%d 帧",info.optDouble("avgFps"),info.optLong("frames")));
                File space=new File(take,"space.json"),diag=new File(take,"diagnostics.json");
                JSONObject data=null;
                if(space.isFile())try{data=Archive.obj(space);}catch(Exception e){u.info(p,"引导诊断文件无法读取");}
                if(data!=null&&data.has("previewTrackingMs")){
                    String text=SpaceReport.guideSummary(info,data);
                    u.add(p,u.light("查看引导诊断",()->{
                        new AlertDialog.Builder(this).setTitle("引导诊断").setMessage(text)
                            .setPositiveButton("关闭",null).setNeutralButton("复制摘要",(d,k)->{
                                ClipboardManager clipboard=(ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
                                clipboard.setPrimaryClip(ClipData.newPlainText("沿途 · 引导诊断",text));
                                if(android.os.Build.VERSION.SDK_INT<33)u.say("已复制摘要");
                            }).show();
                    }),6);
                }else if(diag.exists()){
                    JSONObject j=Archive.obj(diag);
                    u.info(p,"分析 "+j.optInt("samples")+" 次　相机回调 "+j.optInt("cameraResults")+" 次"+
                        "\n最长分析耗时 "+j.optInt("maxAnalysisMs")+" ms · 时钟对齐未验证");
                }
                File marks=new File(take,"marks.csv");
                if(marks.isFile())for(String line:Archive.read(marks).split("\n")){
                    if(line.startsWith("elapsed")||line.isEmpty())continue;
                    String[] a=line.split(",");if(a.length<3)continue;
                    long time=Long.parseLong(a[1]);u.add(p,u.light("地标 "+a[2]+"  ·  "+(time/1000)+" 秒　回放",()->play(take,time)),4);
                }
                row(p,u.primary("回放",()->play(take,0)),u.light("另存原片",()->one(take)),u.light("管理",()->manage(take,"session")));
                if(!free()&&Archive.usable(take,info))u.add(p,u.light("以此段重建参考线",()->confirm("按此录像的行进方向重算？",
                    "原片保持不变。道路左右以此段为准，原有豁免将清空。请只选单向、完整覆盖道路的片段。",()->{
                        if(Archive.lock(road,take,settings.optInt("cell",12))==null)throw new IOException("轨迹过短、存在断点、折返或误差大，保留原参考线");
                        settings.put("waived",new JSONArray());Archive.save(new File(road,"road.json"),settings);load("road");
                    })),8);
            }catch(Exception e){u.info(p,"片段数据异常 "+e.getMessage());u.add(p,u.light("另存原片",()->one(take)),6);}
        }
        if(fs.length==0)u.info(body,"暂无录像。");
    }
    void one(File take){
        single=new File(take,"video.mp4");
        if(!single.exists()){u.say("此段缺少原片");return;}
        startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
          .setType("video/mp4").putExtra(Intent.EXTRA_TITLE,"RoadLens-"+take.getName()+".mp4"),ONE);
    }
    void exportPage(){
        beginPage("export","本地文件选择器",free()?"导出素材":"导出这条道路");
        u.info(body,free()?"原片和参考图可能含人脸、车牌及室内隐私。未自动打码。建议保存到可信本地目录。扫描引导不会写进原片。":"默认包含位置、底图和影像，含待审与排除图。人脸和车牌未自动打码。仅导出到可信本地目录。每次新建独立目录，原始 MP4 不会重编码。");
        LinearLayout p=u.card(body);u.title(p,"始终包含可读报告");
        CheckBox data=check(p,free()?"拍摄质量、位姿与引导记录":"轨迹、时间戳、虚拟墙和方向证据",options[0]);
        CheckBox videos=check(p,"全部原始视频",options[1]);
        CheckBox pics=check(p,free()?"从原片选出的参考图 JPG":"本路缩略图和原片提取的建模 JPG",options[2]&&options[0]);
        CheckBox all=check(p,"附带同项目其他道路的参考图与归档位置",projectRefs);
        if(free()){all.setChecked(false);all.setVisibility(View.GONE);}all.setEnabled(pics.isChecked());
        pics.setOnCheckedChangeListener((v,on)->{all.setEnabled(on);if(!on)all.setChecked(false);});
        pics.setEnabled(options[0]);
        data.setOnCheckedChangeListener((v,on)->{pics.setEnabled(on);if(!on)pics.setChecked(false);});
        u.info(body,"不勾选任何项目时只输出报告和清单。单个大视频可以从录像记录另存。导出时请保持应用在前台。");
        row(body,u.primary("计算大小并选择目录",()->{
            options=new boolean[]{data.isChecked(),videos.isChecked(),pics.isChecked()};projectRefs=all.isChecked()&&pics.isChecked();
            async("统计文件",()->{plan=exporter();plan.prepare(road,options[1],options[2],options[0]);if(projectRefs)plan.withProject(road);},()->{
                if(plan.files.isEmpty()){u.say("没有可导出的文件");return;}
                confirm("共 "+plan.files.size()+" 个文件 · "+Archive.bytes(plan.bytes),
                    "写入后逐个回读并校验 SHA-256。若中途失败，请重新选择目录，只有含完整清单的导出才可用于核验。",
                    ()->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE),TREE));
            });
        }));
    }
    Exporter exporter(){
        return new Exporter(getContentResolver(),(file,done,total)->runOnUiThread(()->{
            if(progress==null||isDestroyed())return;
            progress.setIndeterminate(false);progress.setProgress((int)(100.0*done/Math.max(1,total)));
            progressText.setText(file+"\n"+Archive.bytes(done)+" / "+Archive.bytes(total));
        }));
    }
    @Override protected void onActivityResult(int request,int result,Intent intent){
        super.onActivityResult(request,result,intent);
        if(request==FENCE&&road!=null&&result==RESULT_OK&&worldMode()){
            async("读取围栏",this::readRoad,()->{
                roadPage();if(survey.fence!=null&&!survey.imported)new BuildPanel(this).options();
            });return;
        }
        if(request==ATLAS||request==FENCE){if(road!=null)load("road");return;}
        if(request==AR_CHECK){if(result==RESULT_OK)startFree(true);return;}
        if(request==RECORD){
            if(result==RESULT_FIRST_USER&&road!=null){launchFree(false);return;}
            if(road!=null&&result==RESULT_OK)extract("road");
            else if(road!=null)load("road");
            return;
        }
        if(result!=RESULT_OK||intent==null||intent.getData()==null)return;
        Uri dest=intent.getData();String[] receipt={""};
        if(request==RESTORE_MAP){
            MapRestore[] draft={null};
            async("核对旧版街区",()->{
                try(InputStream in=getContentResolver().openInputStream(dest)){draft[0]=MapRestore.parse(in);}
            },()->confirm("恢复地图到空白项目",draft[0].summary(),()->async("恢复底图和围栏",()->{
                draft[0].install(road);readRoad();
            },this::roadPage)));
            return;
        }
        if(request==DISTRICT){new BuildPanel(this).load(dest,false,false);return;}
        if(request==PACK){new WorldStudio(this).save(dest);return;}
        if(request==MAP){
            async("校验并建立道路与立面索引",()->{
                try(InputStream stream=getContentResolver().openInputStream(dest)){SurveyMap.install(road,stream);}
                readRoad();
            },()->{if(worldMode())roadPage();else mapPage();});
            return;
        }
        if(request!=TREE&&request!=ONE)return;
        async("导出与回读校验",()->{
            Exporter job=exporter();
            if(request==TREE){
                job.prepare(road,options[1],options[2],options[0]);if(projectRefs)job.withProject(road);
                receipt[0]=job.run(DocumentFile.fromTreeUri(this,dest))+"\n"+job.files.size()+" 个文件全部通过 SHA-256 校验";
            }else{
                job.bytes=single.length();receipt[0]="原片写入并校验通过\nSHA-256\n"+job.copy(single,dest);
            }
        },()->new AlertDialog.Builder(this).setTitle("导出完成").setMessage(receipt[0]).setPositiveButton("完成",null).show());
    }
}
