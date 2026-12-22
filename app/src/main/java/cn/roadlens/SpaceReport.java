package cn.roadlens;

import java.io.*;
import java.nio.file.Files;
import java.util.*;
import org.json.*;

final class SpaceReport {
    static File save(File road)throws Exception{
        JSONObject out=new JSONObject();JSONArray parts=new JSONArray();
        int readable=0,scans=0,best=0,sketchFaces=0,samples=0,clear=0;
        String last="",sketch="",change="";
        Map<String,Integer> snapshots=new HashMap<>();
        StringBuilder lines=new StringBuilder("# 自由空间采集\n\n");
        for(File dir:Archive.takes(road)){
            File jf=new File(dir,"session.json");
            if(!jf.exists())continue;
            JSONObject meta=Archive.obj(jf);if(!Archive.usable(dir,meta))continue;
            readable++;
            int n=0,ok=0,bad=0;
            TreeMap<String,Integer> issues=new TreeMap<>();
            File quality=new File(dir,"quality_samples.csv");
            if(quality.exists())try(BufferedReader r=Files.newBufferedReader(quality.toPath())){
                r.readLine();String line;
                while((line=r.readLine())!=null){
                    try{
                        Sample sample=Sample.parse(dir.getName(),line);n++;
                        if(sample.issue.isEmpty())ok++;
                        else issues.put(sample.issue,issues.getOrDefault(sample.issue,0)+1);
                    }catch(RuntimeException e){bad++;}
                }
            }
            samples+=n;clear+=ok;
            JSONObject p=new JSONObject().put("take",dir.getName()).put("samples",n).put("clear",ok)
                .put("badRows",bad).put("risks",new JSONObject(issues));
            String hint=n==0?"没有质量采样，回放检查":ok<n*.6?"画质风险较多，放慢移动并补拍":"从不同方向检查遗漏的细节";
            File stats=new File(dir,"space.json");
            if(stats.exists()){
                JSONObject m=Archive.obj(stats);String id=m.getString("scanId");
                int faces=m.getInt("faces"),multi=m.getInt("multiAngleVertices");
                if(snapshots.containsKey(id)){
                    int delta=multi-snapshots.get(id);
                    change="本次连续扫描新增 "+delta+" 个多角度采样点";p.put("newMulti",delta);
                }else change="独立坐标空间 · 未与其他扫描合并";
                snapshots.put(id,multi);p.put("space",m);
                int quick=m.optInt("overviewFaces");
                boolean overview=quick>0&&new File(dir,"overview.ply").isFile();
                boolean strict=faces>0&&new File(dir,"room.ply").isFile();
                if(strict||overview)scans++;
                if(overview){sketch=dir.getName();sketchFaces=quick;}
                if(strict){
                    best=faces;last=dir.getName();
                    if(multi==0)hint="只有重复观测，保持目标入镜并向侧面移动";
                }else hint=overview?"速览已有轮廓，复核证据不足。靠近有纹理的表面并缓慢侧移":"深度证据不足，请改善光线并缓慢横移";
                if(m.optBoolean("overviewFull")||m.optBoolean("limitReached"))hint="局部网格已到上限，结束后另开一段扫描";
                lines.append("- ").append(dir.getName()).append("　空间速览（估计）").append(overview?quick:0)
                    .append(" 面　复核网格 ").append(strict?faces:0).append(" 面\n");
            }else change="普通相机 · 无米制网格";
            if(meta.optDouble("avgFps",30)<15)hint="成片帧率偏低，先回放再决定补录";
            p.put("suggestion",hint);parts.put(p);
            lines.append("- ").append(dir.getName()).append("　画质合格样本 ").append(ok).append("/").append(n).append("　").append(hint).append("\n");
        }
        out.put("readable",readable).put("models",scans).put("samples",samples).put("clear",clear).put("lastModel",last)
           .put("lastFaces",best).put("lastOverview",sketch).put("lastOverviewFaces",sketchFaces).put("comparison",change).put("takes",parts);
        Archive.save(new File(road,"space_report.json"),out);
        Archive.write(new File(road,"report.md"),lines.append("\n").append(change).append("\n\n局部坐标为米。速览含平滑和插值估计，复核网格要求重复观测。两者均有误差，面数不代表已扫比例。\n").toString());
        return new File(road,"space_report.json");
    }
}
