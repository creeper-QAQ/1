package cn.roadlens;

import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.widget.*;
import java.io.*;
import java.util.*;
import org.json.*;
import static cn.roadlens.Ui.*;

/** Two-phase import. The existing world stays untouched until a candidate is accepted. */
final class BuildPanel {
    final MainActivity a;
    final Ui u;
    final File road;
    final Fence fence;
    DistrictLoader.Online online;
    int preferred;
    boolean backup;
    String before;
    District proposed;
    SurveyMap preview;
    WorldIndex index;
    BuildPanel(MainActivity a){this.a=a;u=a.u;road=a.road;fence=a.survey.fence;}
    CheckBox choice(LinearLayout form,String label,boolean checked){
        CheckBox b=new CheckBox(a);b.setTextColor(INK);b.setTextSize(15);b.setText(label);b.setChecked(checked);
        u.add(form,b,8);return b;
    }
    void options(){
        if(fence==null){a.editFence();return;}
        LinearLayout form=a.form();
        u.add(form,u.txt(fence.name+"    "+fence.stats(),16,GREEN,true),6);
        Campus current=a.survey.map;
        CheckBox osm=choice(form,"道路、建筑与水域绿地",!current.osm);
        CheckBox dem=choice(form,"地形高差",current.terrain==null||!current.terrain.covers(fence));
        if(!osm.isChecked()&&!dem.isChecked())osm.setChecked(true);
        LinearLayout sources=u.col();u.add(form,sources,0);
        Spinner provider=a.picker(sources,"路网服务 · 点选切换",DistrictLoader.Online.HOSTS,0);
        CheckBox failover=choice(sources,"连接失败时允许改用另一个路网服务",true);
        u.info(sources,"两个可选服务为 Private.coffee 和 overpass-api.de，仅在连接失败、超时或服务不可用时切换一次。");
        sources.setVisibility(osm.isChecked()?android.view.View.VISIBLE:android.view.View.GONE);
        osm.setOnCheckedChangeListener((v,on)->sources.setVisibility(on?android.view.View.VISIBLE:android.view.View.GONE));
        u.info(form,"点「生成预览」会向所选服务发送附近的矩形范围或瓦片编号。不会发送轨迹、照片或视频。");
        u.info(form,"路网来自 OpenStreetMap，使用 Overpass 单次查询。高程来自 Mapzen，适合查看街区坡势，无法分辨台阶。每边最多 2.4 公里，面积最多 4 平方公里。");
        u.info(form,"确认后追加新编号的对象并保存所选地形。手绘和导入的轮廓可能与新数据重叠。步行权限与现场通行情况仍需核对。");
        u.add(form,u.light("读取本地路网或高程 JSON",()->{
            if(dialog!=null)dialog.dismiss();
            a.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*"),MainActivity.DISTRICT);
        }),12);
        ScrollView scroll=new ScrollView(a);scroll.addView(form);
        dialog=new AlertDialog.Builder(a).setTitle("生成围栏内的街区").setView(scroll)
            .setNegativeButton("暂不生成",null).setPositiveButton("生成预览",null).show();
        dialog.getButton(-1).setOnClickListener(v->{
            if(!osm.isChecked()&&!dem.isChecked()){u.say("至少选一项");return;}
            preferred=provider.getSelectedItemPosition();backup=failover.isChecked();
            dialog.dismiss();load(null,osm.isChecked(),dem.isChecked());
        });
    }
    AlertDialog dialog;
    void load(Uri file,boolean ways,boolean relief){
        if(fence==null){u.say("请先保存围栏");return;}
        online=new DistrictLoader.Online(preferred,backup);
        a.async("生成街区预览",()->{
            File base=SurveyMap.base(road);before=base.isFile()?Archive.read(base):null;
            JSONObject current=before==null?null:new JSONObject(before);
            if(file==null){
                proposed=DistrictLoader.fetch(fence,current,online,ways,relief,
                    msg->a.runOnUiThread(()->{if(!a.isDestroyed()&&!online.cancelled)a.progressText.setText(msg);}));
            }else try(InputStream in=a.getContentResolver().openInputStream(file)){
                proposed=DistrictLoader.local(fence,current,in);
            }
            if(online.cancelled||!proposed.changed())return;
            Campus m=Campus.parse(proposed.base);
            preview=new SurveyMap(road,m,true);preview.boundary(fence);preview.plan=new Campus.Plan();
            index=new WorldIndex(m,Collections.emptyList());
        },this::show);
        if(file==null){
            Button cancel=u.light("取消请求",()->{online.cancel();a.progressText.setText("正在停止…");});
            ((LinearLayout)a.progressText.getParent()).addView(cancel);
        }
    }
    void show(){
        if(online.cancelled){u.say("已取消，原项目未改动");return;}
        if(!proposed.changed()){
            new AlertDialog.Builder(a).setTitle("未生成新内容").setMessage(proposed.summary()+"\n已保留当前项目。")
                .setPositiveButton("知道了",null).show();return;
        }
        LinearLayout form=a.form();
        u.info(form,proposed.summary());
        WorldView view=new WorldView(a,preview,index);
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,u.dp(224));params.topMargin=u.dp(10);form.addView(view,params);
        u.info(form,"双指放大查看。确认后楼体轮廓和道路编号固定，楼高仍可调整。已保存的立面和照片编号保留。");
        credits(a,form,preview.map);
        a.dialog("核对街区",form,"使用此街区",()->a.async("建立地形和实拍索引",()->{
            DistrictLoader.commit(road,proposed,before);
            a.readRoad();
        },a::roadPage));
    }
    static void credits(MainActivity a,LinearLayout form,Campus m){
        if(!m.osm&&m.terrain==null)return;
        String text=(m.osm?"© OpenStreetMap contributors · ODbL":"")+
            (m.osm&&m.terrain!=null?"   /   ":"")+(m.terrain!=null?m.terrain.source:"")+"   ›";
        TextView link=a.u.txt(text,12,GREEN,true);
        link.setOnClickListener(v->new AlertDialog.Builder(a).setTitle("数据来源与许可")
            .setMessage(MapCredits.TEXT).setPositiveButton("关闭",null).show());
        a.u.add(form,link,9);
    }
}
