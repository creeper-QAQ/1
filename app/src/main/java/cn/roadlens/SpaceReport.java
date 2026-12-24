package cn.roadlens;

import java.io.*;
import java.nio.file.Files;
import java.util.*;
import org.json.*;

final class SpaceReport {
    private static String delay(JSONObject data,String field){
        long ms=data.optLong(field,-1);
        return ms<0?"未测得":ms+" ms";
    }
    // Only show numeric counters. Keep paths, scan IDs, locations and images out
    // of the text the user can copy from the recording list.
    static String guideSummary(JSONObject session,JSONObject data){
        double fps=session.optDouble("avgFps",-1);
        double avg=data.optDouble("analysisMeanMs",-1),peak=data.optDouble("analysisPeakMs",-1);
        String rate=session.optBoolean("readable")&&fps>0&&Double.isFinite(fps)?
                String.format(Locale.CHINA,"%.1f fps",fps):"未测得";
        String cost=avg>=0&&peak>=0&&Double.isFinite(avg)&&Double.isFinite(peak)?
                String.format(Locale.CHINA,"平均 %.1f ms，最长 %.1f ms",avg,peak):"未测得";
        return "从打开取景起算"+
            "\n首次跟踪　"+delay(data,"previewTrackingMs")+
            "\n首次深度　"+delay(data,"previewDepthMs")+
            "\n首次贴面网格　"+delay(data,"previewPlaneMs")+
            "\n\n从本段开录起算"+
            "\n首次新增淡线　"+delay(data,"firstOutlineMs")+
            "\n首次新增白线　"+delay(data,"firstNewWhiteMs")+
            "\n\n本段成片　"+rate+
            "\n分析耗时　"+cost+
            "\n跟踪中断 "+data.optInt("trackingBreaks")+" 次，深度缺失 "+data.optInt("depthMisses")+" 次"+
            "\n平面匹配 "+data.optInt("planeSampleFrames")+" 帧，读取异常 "+data.optInt("planeReadErrors")+" 次"+
            "\n\n时间按引导数据就绪计算。续拍沿用已有白线，可能没有新增。";
    }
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
                int faces=m.optInt("faces"),multi=m.getInt("multiAngleVertices");
                if(snapshots.containsKey(id)){
                    int delta=multi-snapshots.get(id);
                    change="本次连续扫描新增 "+delta+" 个多角度采样点";p.put("newMulti",delta);
                }else change="独立坐标空间 · 未与其他扫描合并";
                snapshots.put(id,multi);p.put("space",m);
                if(m.optBoolean("guideOnly")){
                    int fresh=m.optInt("newMarks"),gaps=m.optInt("lastVisibleGroups",-1);
                    if(!p.has("newMulti"))change="独立取景 · 白线仅在本次扫描内保留";
                    else change=fresh>0?"补拍中记录到了新表面":"本段没有新增白线";
                    if(m.optBoolean("limitReached"))hint="引导记录已满，下次分区拍摄";
                    else if(m.optInt("guideObservations")==0)hint="本段缺少可用的深度观察。检查光线，缓慢侧移再拍";
                    else if(n>0&&ok<n*.6)hint="画质风险较多，放慢移动并检查对焦";
                    else if(m.optInt("cumulativeMarks")==0)hint="重复取景不足，在目标上停稳片刻再扫向相邻区域";
                    else if(gaps>0)hint="最后取景里还有成片橙色区域，回看片尾，补拍墙角或遮挡边缘";
                    else if(gaps<0)hint="最后取景没有可靠深度，请回看片尾并检查遮挡";
                    else hint="最后取景未发现成片待补处，仍要检查画面外和遮挡处";
                    lines.append("- ").append(dir.getName()).append("　").append(change).append("\n");
                }else{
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
                }
            }else change="普通相机 · 保留画质记录";
            if(meta.optDouble("avgFps",30)<15)hint="成片帧率偏低，先回放再决定补录";
            p.put("suggestion",hint);parts.put(p);
            lines.append("- ").append(dir.getName()).append("　画质合格样本 ").append(ok).append("/").append(n).append("　").append(hint).append("\n");
        }
        out.put("readable",readable).put("models",scans).put("samples",samples).put("clear",clear).put("lastModel",last)
           .put("lastFaces",best).put("lastOverview",sketch).put("lastOverviewFaces",sketchFaces).put("comparison",change).put("takes",parts);
        Archive.save(new File(road,"space_report.json"),out);
        Archive.write(new File(road,"report.md"),lines.append("\n").append(change).append("\n\n白线表示录像期间在相同估计表面上有重复取景。取景与画质分开判断。遮挡处、画面外及深度缺失处仍未知，无法推算完整覆盖率。\n").toString());
        return new File(road,"space_report.json");
    }
}
