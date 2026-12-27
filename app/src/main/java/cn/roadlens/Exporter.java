package cn.roadlens;

import android.content.*;
import android.net.Uri;
import androidx.documentfile.provider.DocumentFile;
import java.io.*;
import java.security.MessageDigest;
import java.util.*;
import org.json.*;

/** Streams from private originals. Never replaces existing exports or creates an intermediate ZIP. */
final class Exporter {
    interface Progress {void update(String file,long done,long total);}
    final ContentResolver resolver;
    final Progress progress;
    final ArrayList<Item> files=new ArrayList<>();
    final Map<String,DocumentFile> folders=new HashMap<>();
    long bytes,done;
    private long last;
    static final class Item {
        final String name;final File f;
        Item(String name,File f){this.name=name;this.f=f;}
    }
    Exporter(ContentResolver resolver,Progress progress){this.resolver=resolver;this.progress=progress;}
    void include(File f,String name){
        if(f.isFile()){files.add(new Item(name,f));bytes+=f.length();}
    }
    void prepare(File road,boolean movies,boolean photos,boolean data)throws IOException{
        if(data){
            include(new File(road.getParentFile().getParentFile(),"project.json"),"project.json");
            include(SurveyMap.base(road),"campus.geojson");
            include(new File(SurveyMap.base(road).getParentFile(),"SOURCES.txt"),"SOURCES.txt");
            include(FenceFile.path(road),"fence.geojson");
            include(SurveyMap.heights(road),"heights.json");
            collect(road,"roads/"+road.getName(),movies,photos);
        }else{
            include(new File(road,"report.md"),"report.md");
            if(movies)for(File take:Archive.takes(road))include(new File(take,"video.mp4"),take.getName()+".mp4");
        }
    }
    void withProject(File road)throws IOException{
        for(File other:Archive.dirs(road.getParentFile()))if(!other.equals(road))for(File take:Archive.takes(other)){
            File dir=new File(take,"references");
            if(dir.isDirectory())collect(dir,"roads/"+other.getName()+"/sessions/"+take.getName()+"/references",false,true);
        }
    }
    private void collect(File dir,String path,boolean movies,boolean photos)throws IOException{
        File[] all=dir.listFiles();if(all==null)throw new IOException("目录不可读 "+path);
        Arrays.sort(all,Comparator.comparing(File::getName));
        for(File f:all){
            String name=f.getName();
            if(name.endsWith(".tmp")||name.startsWith(".")||(!photos&&(name.equals("keyframes")||name.endsWith(".jpg")))||
               (!movies&&name.endsWith(".mp4")))continue;
            if(f.isDirectory())collect(f,path+"/"+name,movies,photos);
            else include(f,path+"/"+name);
        }
    }
    static String hex(byte[] b){
        StringBuilder s=new StringBuilder();for(byte x:b)s.append(String.format(Locale.ROOT,"%02x",x&255));return s.toString();
    }
    private void notify(String label,long more){
        long t=System.currentTimeMillis();
        if(t-last>=250||done+more>=bytes){progress.update(label,done+more,bytes);last=t;}
    }
    private String verify(Uri target)throws Exception{
        MessageDigest md=MessageDigest.getInstance("SHA-256");
        byte[] buf=new byte[131072];
        try(InputStream in=resolver.openInputStream(target)){
            if(in==null)throw new IOException("无法读回导出文件");
            int n;while((n=in.read(buf))!=-1)md.update(buf,0,n);
        }
        return hex(md.digest());
    }
    String copy(File f,Uri target)throws Exception{
        MessageDigest md=MessageDigest.getInstance("SHA-256");long length=f.length(),written=0;
        byte[] buf=new byte[131072];
        try(InputStream in=new BufferedInputStream(new FileInputStream(f));OutputStream out=resolver.openOutputStream(target,"wt")){
            if(out==null)throw new IOException("无法打开目标文件");
            int n;while((n=in.read(buf))!=-1){
                out.write(buf,0,n);md.update(buf,0,n);written+=n;notify("写入 "+f.getName(),written);
            }
        }
        String digest=hex(md.digest());
        notify("回读校验 "+f.getName(),written);
        if(length!=written||!digest.equals(verify(target)))throw new IOException("校验未通过 "+f.getName());
        done+=written;return digest;
    }
    static DocumentFile folder(DocumentFile parent,String name)throws IOException{
        DocumentFile child=parent.createDirectory(name);
        if(child==null)throw new IOException("无法新建目录 "+name);
        return child;
    }
    static DocumentFile document(DocumentFile parent,String name)throws IOException{
        String mime=name.endsWith(".mp4")?"video/mp4":name.endsWith(".jpg")?"image/jpeg":
            name.endsWith(".json")?"application/json":name.endsWith(".csv")?"text/csv":"text/markdown";
        DocumentFile file=parent.createFile(mime,name);
        if(file==null)throw new IOException("无法新建文件 "+name);
        // Some DocumentFile implementations append an extension even when supplied.
        // Work in a new output directory, normalize before writing, and use the new Uri.
        String actual=file.getName();
        if(!name.equals(actual)){
            if(!file.renameTo(name)||!name.equals(file.getName()))
                throw new IOException("目标目录改写文件名 "+name+" → "+actual+"，请改选本机目录");
        }
        return file;
    }
    String run(DocumentFile destination)throws Exception{
        if(destination==null||!destination.canWrite()||files.isEmpty())throw new IOException("目录不可写或没有可导出文件");
        String name="RoadLens-"+Archive.id();
        DocumentFile root=folder(destination,name);
        folders.clear();folders.put("",root);
        JSONArray items=new JSONArray();
        for(Item item:files){
            String[] parts=item.name.split("/");
            String path="";DocumentFile parent=root;
            for(int i=0;i<parts.length-1;i++){
                path+="/"+parts[i];
                if(!folders.containsKey(path))folders.put(path,folder(parent,parts[i]));
                parent=folders.get(path);
            }
            DocumentFile file=document(parent,parts[parts.length-1]);
            String digest=copy(item.f,file.getUri());
            items.put(new JSONObject().put("path",item.name).put("savedName",file.getName()).put("bytes",item.f.length()).put("sha256",digest));
        }
        JSONObject manifest=new JSONObject().put("version",1).put("verifiedByReadback",true)
            .put("completedUtcMs",System.currentTimeMillis()).put("bytes",bytes).put("files",items);
        byte[] b=manifest.toString(2).getBytes("UTF-8");
        Uri uri=document(root,"export_manifest.json").getUri();
        try(OutputStream out=resolver.openOutputStream(uri,"wt")){
            if(out==null)throw new IOException("清单写入失败");out.write(b);
        }
        if(!verify(uri).equals(hex(MessageDigest.getInstance("SHA-256").digest(b))))throw new IOException("清单校验异常");
        return root.getName();
    }
}
