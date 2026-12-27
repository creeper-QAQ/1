package cn.roadlens;

import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import org.json.*;
import static cn.roadlens.Ui.*;

final class WorldStudio {
    final MainActivity a;
    final Ui u;
    WorldStudio(MainActivity owner){a=owner;u=a.u;}
    void create(){
        LinearLayout box=a.form();
        EditText title=u.field(box,"场地名称","街区 "+Archive.date(System.currentTimeMillis()));
        u.info(box,"可以直接在地图上画围栏，或导入卫星俯视图、WGS84 GeoJSON。");
        a.dialog("新建实景项目",box,"开始建图",()->{
            String name=a.input(title);
            File project=Archive.create(a.root,"project",name);
            a.road=Archive.create(new File(project,"roads"),"road",name);
            Archive.save(new File(a.road,"road.json"),Archive.road(a.road).put("world",true));
            a.load("road");
        });
    }
    void page(){
        a.beginPage("road","实景建档    /    "+(a.survey.ready()?"场景总览":"建立底图"),a.settings.optString("name"));
        LinearLayout root=a.body;
        if(!a.survey.ready()){
            LinearLayout online=u.card(root);online.setBackground(u.box(INK,18));
            u.add(online,u.txt("在地图上划定采集范围",20,WHITE,true),1);
            u.add(online,u.txt("画出采集范围，自动读取街区道路、楼体和地形。",14,0xffbde2d9,false),7);
            u.add(online,u.button("在线地图与电子围栏",LIME,INK,a::editFence),13);
            LinearLayout p=u.card(root);
            boolean saved=new File(SurveyMap.base(a.road).getParentFile(),"satellite.png").exists();
            u.title(p,"从卫星图建立街区");
            u.info(p,"选择俯视图，标定两个地标。点选屋顶、描出步道和场地，即可生成带坐标的三维粗模。");
            u.add(p,u.primary(saved?"继续上次的制图草稿":"选择卫星图",()->a.startActivityForResult(new Intent(a,AtlasActivity.class)
                .putExtra("road",a.road.getAbsolutePath()),MainActivity.ATLAS)),12);
            LinearLayout g=u.card(root);u.title(g,"已有地图或旧项目");
            u.info(g,"使用 WGS84 GeoJSON，建筑须有唯一编号。步行线在路口共用顶点，场地多边形加 surface=ground。文件上限 4 MB。");
            u.add(g,u.light("导入 GeoJSON",()->a.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),MainActivity.MAP)),10);
            u.add(g,u.light("从旧版 AI 包或围栏文件恢复地图",()->a.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),MainActivity.RESTORE_MAP)),10);
            u.info(root,"旧版 AI 包只恢复地图信息。原始素材、拍摄记录和贴图请保留在旧版。");return;
        }
        WorldIndex idx=a.world;
        SurveyMap s=a.survey;Campus m=s.map;
        if(!a.note.isEmpty()){u.info(root,a.note);a.note="";}
        if(s.fence!=null)u.info(root,s.fence.name+" · "+s.fence.stats());
        if(s.fence!=null){
            u.add(root,u.primary(m.osm||m.terrain!=null?"补充路网与地形":"一键生成街区",()->new BuildPanel(a).options()),10);
            if(m.terrain!=null&&!m.terrain.covers(s.fence))u.info(root,"当前地形未覆盖新围栏，请重新获取高程。");
        }
        java.util.Set<String> blocks=new java.util.HashSet<>();
        for(Campus.Wall wall:m.walls)blocks.add(wall.building);
        if(s.imported)u.info(root,blocks.size()+" 栋楼  ·  "+m.roads.size()+" 段路  ·  "+m.areas.size()+" 片场地");
        if(m.terrain!=null)u.info(root,m.terrain.summary()+"（近似）");
        else if(s.imported)u.info(root,"没有高程数据，按平地显示。");
        if(!m.walls.isEmpty())u.info(root,"立面　"+idx.unknown+" 待拍　 /　"+idx.waiting+" 有候选　 /　"+idx.confirmed+" 已确认");
        else u.info(root,"暂无建筑，可导入卫星图补充屋顶。");
        WorldView panel=new WorldView(a,s,idx);
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-1,u.dp(269));size.topMargin=u.dp(10);root.addView(panel,size);
        BuildPanel.credits(a,root,m);
        a.row(root,u.light("向左转",()->{panel.angle-=Math.PI/6;panel.invalidate();}),u.light("全景",panel::reset),
            u.light("向右转",()->{panel.angle+=Math.PI/6;panel.invalidate();}));
        u.info(root,(s.fence==null?"":"青色边线为围栏。")+"蓝点为轨迹，黄线为计划。"+(m.walls.isEmpty()?"":"灰墙待拍，橙色有候选，绿色有确认图。"));
        a.row(root,u.light(s.fence==null?"在线地图与电子围栏":"修改围栏 · 补画道路和建筑",a::editFence));
        if(s.fence!=null)u.info(root,s.fenceInfo());
        a.row(root,u.primary("开始实拍",()->a.capture(null,null)),u.light("规划路线",a::mapPage));
        a.row(root,u.light("实拍图库  "+a.refs.size(),()->gallery("")),u.primary("导出 AI 包",this::export));
        if(s.imported)a.row(root,u.light("用本机卫星图补充楼体和道路",()->a.startActivityForResult(new Intent(a,AtlasActivity.class)
            .putExtra("road",a.road.getAbsolutePath()),MainActivity.ATLAS)));
        if(!s.imported){
            LinearLayout add=u.card(root);u.title(add,"补充底图");
            a.row(add,u.light("导入卫星图",()->a.startActivityForResult(new Intent(a,AtlasActivity.class)
                .putExtra("road",a.road.getAbsolutePath()),MainActivity.ATLAS)),
                u.light("导入 GeoJSON",()->a.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),MainActivity.MAP)));
        }
        LinearLayout box=u.card(root);
        u.title(box,"按对象查漏");
        ArrayList<String> ids=new ArrayList<>(),labels=new ArrayList<>();
        for(WorldIndex.Target t:idx.objects.values()){
            if(t.kind.equals("ground")&&t.candidates.isEmpty())continue;
            ids.add(t.id);labels.add(t.name+"  ·  "+t.id);
        }
        if(ids.isEmpty())box.setVisibility(View.GONE);
        if(!ids.isEmpty()){
            Spinner objects=a.picker(box,"选立面、场地或路段",labels.toArray(new String[0]),ids.indexOf(a.selection));
            TextView desc=u.info(box,"");
            Button height=u.light("修正楼高",()->adjust(m.byId.get(a.selection)));
            Button route=u.light("去补这面",()->{
                s.target=a.selection;s.fill=true;a.async("沿步道找观察点",()->{s.compute();s.save();},a::mapPage);
            });
            a.row(box,u.primary("查看照片",()->gallery(a.selection)),route,height);
            panel.choose=id->{objects.setSelection(ids.indexOf(id));panel.selected=id;panel.invalidate();};
            objects.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
                @Override public void onNothingSelected(AdapterView<?> p){}
                @Override public void onItemSelected(AdapterView<?> p,View v,int n,long id){
                    a.selection=ids.get(n);panel.selected=a.selection;panel.invalidate();
                    WorldIndex.Target obj=idx.objects.get(a.selection);Campus.Wall wall=m.byId.get(a.selection);
                    height.setVisibility(wall==null?View.GONE:View.VISIBLE);route.setVisibility(wall==null?View.GONE:View.VISIBLE);route.setText(m.roads.isEmpty()?"瞄准这面":"去补这面");
                    desc.setText(obj.candidates.size()+" 张候选　"+obj.accepted.size()+" 张已确认"+(wall==null?"":
                        "\n楼高 "+String.format(Locale.CHINA,"%.1f",wall.height)+" 米"+(wall.edited?" · 人工输入":wall.assumed?(wall.levels?" · 按层数估算":" · 默认三层"):" · 地图标注")+
                        "　预测取景 "+Integer.bitCount(obj.mask)+" / 12 格"));
                }
            });
        }
        u.info(box,"墙面均分为 4 列 3 行。格数来自取景范围估算，树木、遮挡与定位漂移都可能影响结果。");
        LinearLayout files=u.card(root);u.title(files,"采集记录");
        u.info(files,"可用原片 "+a.review.activeTakes+" 段　入包 "+idx.included.size()+" 张\n有定位 "+idx.located+" 张　有完整视场 "+idx.projected+" 张");
        if(m.roads.isEmpty())u.info(files,"地图未含步道，可在录得有效轨迹后查看首遍路线。");
        else u.info(files,s.plan.summary());
        a.row(files,u.light("录像与回看",a::takes),u.light("导出原始数据",a::exportPage));
        a.row(files,u.light("采集设置",()->a.editRoad(null,a.road)),u.light("方向覆盖",a::matrix));
    }
    void gallery(String id){a.refFilter=id;a.refPage=0;a.gallery();}
    void adjust(Campus.Wall w){
        if(w==null)return;LinearLayout form=a.form();
        EditText h=u.field(form,"整栋高度（米），填 0 还原底图",String.format(Locale.ROOT,"%.2f",w.height));
        u.info(form,"请按现场资料校正。保存后将重新推算取景范围，已人工确认的归属保留。");
        a.dialog(w.name,form,"重新计算",()->{
            double value=Double.parseDouble(a.input(h));
            a.async("更新粗模和候选图",()->{SurveyMap.correct(a.road,w.building,value);a.readRoad();},a::roadPage);
        });
    }
    void export(){
        a.confirm("导出实景资料包","包含粗模 OBJ、照片、GPS 轨迹、围栏和相机方向。越界素材也会保留。已排除的照片、卫星原图和原始视频不打包。分享前请核对隐私。",()->
            a.startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/zip").putExtra(Intent.EXTRA_TITLE,"RoadLens-"+a.road.getName()+".zip"),MainActivity.PACK));
    }
    void save(Uri dest){
        String[] result={""};
        a.async("整理照片、粗模与坐标",()->{
            a.readRoad();
            File tmp=File.createTempFile("world",".zip",a.getCacheDir());
            try{
                WorldPack.write(tmp,a.survey,a.world);
                Exporter out=a.exporter();out.bytes=tmp.length();
                result[0]=a.world.included.size()+" 张照片　"+Archive.bytes(tmp.length())+"\n回读校验通过\nSHA-256\n"+out.copy(tmp,dest);
            }finally{tmp.delete();}
        },()->new AlertDialog.Builder(a).setTitle("实景包已保存").setMessage(result[0]).setPositiveButton("完成",null).show());
    }
}
