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
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import org.json.*;
import static java.lang.Math.*;
import static cn.roadlens.Ui.*;

/** All satellite pixels and draft control points remain inside the app. */
public final class AtlasActivity extends Activity {
    Ui u;
    File road,image,draft;
    Bitmap bitmap;
    Paper paper;
    Telemetry telemetry;
    TextView status;
    LinearLayout bar;
    boolean busy;
    double[] first,second;
    int floors=3;
    java.util.List<RoadFinder.Strip> strips=Collections.emptyList();
    boolean chooseRoad;
    double metresPerPixel;
    boolean eligible(RoadFinder.Strip s){return s.width*metresPerPixel>=1.2&&s.width*metresPerPixel<=16&&s.length*metresPerPixel>=10;}
    ArrayList<GeoSheet.Shape> saved=new ArrayList<>(),hints=new ArrayList<>();
    GeoSheet.Shape current=new GeoSheet.Shape("roof");
    static final String[] tools={"选屋顶","描楼","场地","道路","路灯"};
    static final String[] kinds={"roof","building","area","road","lamp"};
    @Override public void onCreate(Bundle b){
        super.onCreate(b);u=new Ui(this);
        road=new File(getIntent().getStringExtra("road"));
        File folder=SurveyMap.base(road).getParentFile();
        image=new File(folder,"satellite.png");draft=new File(folder,"drawing.json");
        LinearLayout root=u.col();root.setBackgroundColor(PAPER);setContentView(root);u.inset(root);
        LinearLayout head=u.row();head.setPadding(u.dp(12),u.dp(7),u.dp(12),u.dp(5));u.add(root,head,0);
        head.addView(u.light("‹ 草稿",this::finish));u.flex(head,u.txt("  卫星图制图",18,INK,true));head.addView(u.light("选图",this::choose));
        status=u.txt("",14,GREEN,true);status.setPadding(u.dp(14),u.dp(4),u.dp(14),u.dp(10));u.add(root,status,0);
        paper=new Paper();root.addView(paper,new LinearLayout.LayoutParams(-1,0,1));
        ScrollView scroll=new ScrollView(this);bar=u.col();bar.setPadding(u.dp(8),0,u.dp(8),u.dp(10));scroll.addView(bar);u.add(root,scroll,0);
        if(image.isFile())load(null);else{refresh();if(b==null)choose();}
    }
    @Override public void onResume(){super.onResume();if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED)startGps();}
    void startGps(){if(telemetry==null){telemetry=new Telemetry(this);telemetry.open(true);}}
    @Override public void onPause(){if(telemetry!=null){telemetry.close();telemetry=null;}super.onPause();}
    @Override public void onRequestPermissionsResult(int n,String[] p,int[] g){
        super.onRequestPermissionsResult(n,p,g);
        if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED){startGps();u.say("正在定位，稍后再次点「读取当前位置」");}
        else u.say("可直接输入两个地标的 WGS84 坐标");
    }
    void choose(){
        if(busy)return;
        Runnable pick=()->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"),1);
        if(bitmap==null)pick.run();
        else new AlertDialog.Builder(this).setTitle("换图后清除当前图上的标注？").setNegativeButton("取消",null)
            .setPositiveButton("选择新图",(d,n)->pick.run()).show();
    }
    @Override protected void onActivityResult(int req,int res,Intent data){
        super.onActivityResult(req,res,data);
        if(res==RESULT_OK&&data!=null&&data.getData()!=null)load(data.getData());
    }
    Bitmap decode(Uri uri)throws Exception{
        BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;
        try(InputStream stream=getContentResolver().openInputStream(uri)){BitmapFactory.decodeStream(stream,null,o);}
        o.inSampleSize=1;while(max(o.outWidth,o.outHeight)/o.inSampleSize>2048)o.inSampleSize*=2;
        o.inJustDecodeBounds=false;
        Bitmap b;try(InputStream stream=getContentResolver().openInputStream(uri)){b=BitmapFactory.decodeStream(stream,null,o);}
        if(b==null||min(b.getWidth(),b.getHeight())<64)throw new IOException("请选择清晰的卫星俯视图");
        File temp=new File(image.getPath()+".tmp");
        try(OutputStream out=new FileOutputStream(temp)){if(!b.compress(Bitmap.CompressFormat.PNG,100,out))throw new IOException("底图写入失败");}
        if(draft.exists()&&!draft.delete())throw new IOException("旧草稿无法更新");
        Files.move(temp.toPath(),image.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        return b;
    }
    void load(Uri uri){
        busy=true;status.setText("正在本机查找屋顶轮廓…");
        new Thread(()->{
            try{
                Bitmap b=uri==null?BitmapFactory.decodeFile(image.getPath()):decode(uri);
                if(b==null)throw new IOException("图片不可读，请重新选图");
                JSONObject j=uri==null&&draft.isFile()?Archive.obj(draft):new JSONObject();
                ArrayList<GeoSheet.Shape> suggestions=new ArrayList<>();
                try{suggestions.addAll(RoofFinder.find(b));}catch(Exception|LinkageError ignored){}
                ArrayList<RoadFinder.Strip> lines=new ArrayList<>();
                try{lines.addAll(RoadFinder.find(b,suggestions));}catch(Exception|LinkageError ignored){}
                runOnUiThread(()->{
                    if(isDestroyed())return;
                    strips=lines;chooseRoad=false;
                    busy=false;bitmap=b;hints=suggestions;saved.clear();paper.reset();current=new GeoSheet.Shape("roof");
                    first=second=null;floors=j.optInt("floors",3);
                    try{
                        first=point(j.optJSONArray("a"));second=point(j.optJSONArray("b"));
                        JSONArray s=j.optJSONArray("saved");
                        for(int i=0;s!=null&&i<s.length();i++)saved.add(GeoSheet.Shape.read(s.getJSONObject(i)));
                        if(j.has("active"))current=GeoSheet.Shape.read(j.getJSONObject("active"));
                    }catch(Exception e){u.say("部分草稿无法恢复");}
                    refresh();
                });
            }catch(Exception|OutOfMemoryError e){runOnUiThread(()->{busy=false;refresh();u.say("加载失败 "+e.getMessage());});}
        },"satellite").start();
    }
    double[] point(JSONArray a)throws Exception{return a==null?null:new double[]{a.getDouble(0),a.getDouble(1),a.getDouble(2),a.getDouble(3)};}
    GeoSheet fit(double[] b)throws Exception{return new GeoSheet(first[0],first[1],first[2],first[3],b[0],b[1],b[2],b[3]);}
    void store(){
        try{
            JSONArray shapes=new JSONArray();for(GeoSheet.Shape s:saved)shapes.put(s.json());
            JSONObject j=new JSONObject().put("saved",shapes).put("active",current.json()).put("floors",floors);
            if(first!=null)j.put("a",new JSONArray(first));if(second!=null)j.put("b",new JSONArray(second));
            Archive.save(draft,j);
        }catch(Exception e){u.say("草稿写入失败 "+e.getMessage());}
        refresh();
    }
    void anchor(double x,double y){
        LinearLayout form=u.col();form.setPadding(u.dp(20),0,u.dp(20),0);
        u.info(form,"输入所点地标的 WGS84 坐标，或站在该地标上读 GPS。两点尽量相距 100 米以上。");
        EditText lng=u.field(form,"经度（东经为正）",""),lat=u.field(form,"纬度（北纬为正）","");
        TextView tip=u.info(form,"请核对坐标系，避免直接填入 GCJ-02 坐标。");
        u.add(form,u.light("读取当前位置",()->{
            if(telemetry==null){requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION},2);return;}
            Sample s=telemetry.sample(Take.now());if(!s.located()){tip.setText(telemetry.gps+"，请在开阔处稍后重试");return;}
            lng.setText(String.valueOf(s.fix.lon));lat.setText(String.valueOf(s.fix.lat));tip.setText(telemetry.gps+"，误差会影响整张图");
        }),6);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(first==null?"地标 A":"地标 B").setView(form)
            .setPositiveButton("确定",null).setNegativeButton("取消",null).show();
        dialog.getButton(-1).setOnClickListener(v->{
            try{
                double[] p={x,y,Double.parseDouble(lng.getText().toString().trim()),Double.parseDouble(lat.getText().toString().trim())};
                if(!(abs(p[2])<=180&&abs(p[3])<85))throw new IOException("经纬度超出范围");
                if(first==null)first=p;else{fit(p);second=p;}
                store();dialog.dismiss();
            }catch(Exception e){tip.setText(e instanceof NumberFormatException?"经纬度需填写十进制数字":e.getMessage());}
        });
    }
    void line(Button... buttons){LinearLayout row=u.row();for(Button b:buttons){b.setTextSize(13);u.flex(row,b);}u.add(bar,row,5);}
    void refresh(){
        paper.invalidate();bar.removeAllViews();
        if(bitmap==null){status.setText("选择一张清晰的卫星俯视图，保留少量周边地标。");line(u.primary("从相册或文件选图",this::choose));return;}
        if(first==null||second==null){
            status.setText(first==null?"1 / 2　点图上一个能确定位置的地标 A":"2 / 2　点另一个较远的地标 B");
            u.info(bar,"双指缩放，单指平移。用两个地标将图像和手机 GPS 对齐。");
            line(u.light("重新定点",()->{first=second=null;store();}),u.light("回到全图",paper::reset));return;
        }
        try{metresPerPixel=fit(second).metresPerPixel;}catch(Exception e){metresPerPixel=0;}
        int mode=Arrays.asList(kinds).indexOf(current.kind);
        String hint=mode==0?"黄框为候选，点框内选取或取消。可手描补漏。":mode==3?"点出可走线路，每个路口都点一下，共用顶点自动吸附。":mode==4?"点图添加路灯位置。":"沿轮廓依次点角，完成后自动闭合。";
        if(mode==3&&chooseRoad)hint="点黄线收录或取消。平行边缘可能误判，请先核对是否可走。";
        status.setText(tools[mode]+"   ·   已收录 "+saved.size()+" 项   ·   当前 "+current.points.size()+" 点\n"+hint);
        Button[] modes=new Button[kinds.length];
        for(int i=0;i<modes.length;i++){int k=i;modes[i]=u.button(tools[i],k==mode?GREEN:PALE,k==mode?WHITE:INK,()->{
            if(!current.points.isEmpty()){u.say("先完成当前轮廓或撤回顶点");return;}
            chooseRoad=false;current=new GeoSheet.Shape(kinds[k]);store();
        });}
        line(modes);
        line(u.light("撤回",this::undo),u.light("重新校准",()->{first=second=null;store();}),u.light("全图",paper::reset),
            mode==0?u.light("全选 "+hints.size(),()->{
                for(GeoSheet.Shape s:hints)if(find(s)<0)saved.add(s);store();
            }):u.primary("完成绘制",this::complete));
        if(mode==3&&current.points.isEmpty()){
            long count=strips.stream().filter(this::eligible).count();
            line(u.light(chooseRoad?"切回手绘":"查看 "+count+" 条候选道路",()->{chooseRoad=!chooseRoad;refresh();}),
                u.primary("生成三维街区",this::install));
        }else line(u.primary("生成三维街区",this::install));
    }
    int find(GeoSheet.Shape s){
        for(int i=0;i<saved.size();i++){
            GeoSheet.Shape prev=saved.get(i);
            if(prev.kind.equals("roof")&&prev.points.size()==s.points.size()&&Arrays.equals(prev.points.get(0),s.points.get(0)))return i;
        }
        return -1;
    }
    void undo(){
        if(!current.points.isEmpty())current.points.remove(current.points.size()-1);else if(!saved.isEmpty())saved.remove(saved.size()-1);store();
    }
    void tap(double x,double y){
        if(busy||bitmap==null||x<0||y<0||x>bitmap.getWidth()||y>bitmap.getHeight())return;
        if(second==null){anchor(x,y);return;}
        if(current.kind.equals("roof")){
            for(GeoSheet.Shape s:hints)if(s.inside(x,y)){int i=find(s);if(i<0)saved.add(s);else saved.remove(i);store();return;}
            u.say("此处没有候选，可切到「描楼」");return;
        }
        if(chooseRoad&&current.kind.equals("road")){
            RoadFinder.Strip match=null;double closest=u.dp(12)/paper.scale;
            for(RoadFinder.Strip line:strips)if(eligible(line)&&line.distance(x,y)<closest){match=line;closest=line.distance(x,y);}
            if(match==null){u.say("点黄线收录，或切回手绘");return;}
            GeoSheet.Shape next=match.shape();
            for(int i=0;i<saved.size();i++){
                GeoSheet.Shape old=saved.get(i);
                if(old.inferred&&old.points.size()==2&&Arrays.equals(old.points.get(0),next.points.get(0))&&Arrays.equals(old.points.get(1),next.points.get(1))){
                    saved.remove(i);store();return;
                }
            }
            saved.add(next);store();return;
        }
        double[] p=new double[]{x,y};
        if(current.kind.equals("road")){
            double best=u.dp(13)/paper.scale;
            for(GeoSheet.Shape sh:saved)if(sh.kind.equals("road"))for(double[] pt:sh.points){
                double d=hypot(pt[0]-x,pt[1]-y);if(d<best){p=pt;best=d;}
            }
        }
        current.points.add(p);
        if(current.kind.equals("lamp"))complete();else store();
    }
    void complete(){
        if(current.kind.equals("road")?current.points.size()<2:current.kind.equals("lamp")?current.points.size()!=1:!GeoSheet.simple(current.points)){
            u.say("道路至少两点，轮廓至少三点，请检查重复或交叉");return;}
        saved.add(current);current=new GeoSheet.Shape(current.kind);store();
    }
    void install(){
        if(busy)return;
        if(!current.points.isEmpty()){u.say("请先完成正在绘制的轮廓");return;}
        if(saved.isEmpty()){u.say("请先选取建筑、场地或道路");return;}
        LinearLayout box=u.col();box.setPadding(u.dp(20),0,u.dp(20),0);
        EditText field=u.field(box,"缺少楼高时的假定层数，每层 3.2 米",""+floors);
        boolean roadDrawn=saved.stream().anyMatch(s->s.kind.equals("road"));
        u.info(box,(roadDrawn||SurveyMap.base(road).exists()?"":"未绘步道，首次自动规划将不可用。\n")+"请核对重叠轮廓和路口。新对象会追加到底图，保存后轮廓固定。");
        AlertDialog d=new AlertDialog.Builder(this).setTitle("生成 "+saved.size()+" 个对象").setView(box)
            .setPositiveButton("生成",null).setNegativeButton("返回编辑",null).show();
        d.getButton(-1).setOnClickListener(v->{
            try{
                floors=Integer.parseInt(field.getText().toString().trim());if(floors<1||floors>120)throw new NumberFormatException();
                File base=SurveyMap.base(road);
                JSONObject geo=fit(second).build(saved,floors);
                if(base.isFile()){
                    JSONObject existing=Archive.obj(base);
                    JSONArray features=existing.getJSONArray("features"),incoming=geo.getJSONArray("features");
                    Set<String> ids=new HashSet<>();
                    for(int j=0;j<features.length();j++)ids.add(features.getJSONObject(j).optString("id"));
                    int added=0;
                    for(int j=0;j<incoming.length();j++){
                        JSONObject feature=incoming.getJSONObject(j);
                        String tag="aerial-"+UUID.nameUUIDFromBytes(feature.getJSONObject("geometry").toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                        if(!ids.add(tag))continue;
                        feature.put("id",tag);features.put(feature);added++;
                    }
                    if(added==0)throw new IOException("本次没有新增轮廓");
                    geo=existing;
                }
                FenceFile.check(Campus.parse(geo),FenceFile.load(road));
                String payload=geo.toString();
                if(payload.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>4194304)throw new IOException("请拆分为更小的街区");
                Archive.write(base,payload);
                d.dismiss();setResult(RESULT_OK);finish();
            }catch(NumberFormatException e){u.say("楼层请填 1–120 的整数");}catch(Exception e){u.say("请检查底图 "+e.getMessage());}
        });
    }
    class Paper extends View {
        Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        ScaleGestureDetector pinch;
        float scale=1,dx,dy,lastX,lastY;boolean dragging;
        Paper(){
            super(AtlasActivity.this);setBackgroundColor(INK);
            pinch=new ScaleGestureDetector(getContext(),new ScaleGestureDetector.SimpleOnScaleGestureListener(){
                @Override public boolean onScale(ScaleGestureDetector d){
                    float old=scale;scale=max(fitScale()*.7f,min(fitScale()*30,scale*d.getScaleFactor()));
                    dx=d.getFocusX()+(dx-d.getFocusX())*scale/old;dy=d.getFocusY()+(dy-d.getFocusY())*scale/old;invalidate();return true;
                }
            });
        }
        float fitScale(){return bitmap==null?1:min(getWidth()/(float)bitmap.getWidth(),getHeight()/(float)bitmap.getHeight());}
        @Override protected void onSizeChanged(int w,int h,int ow,int oh){reset();}
        void reset(){if(bitmap!=null&&getWidth()>0&&getHeight()>0){scale=fitScale();dx=(getWidth()-bitmap.getWidth()*scale)/2;dy=(getHeight()-bitmap.getHeight()*scale)/2;invalidate();}}
        @Override public boolean onTouchEvent(MotionEvent e){
            if(bitmap==null||busy)return true;
            pinch.onTouchEvent(e);float x=e.getX(),y=e.getY();
            switch(e.getActionMasked()){
                case MotionEvent.ACTION_DOWN:lastX=x;lastY=y;dragging=false;break;
                case MotionEvent.ACTION_POINTER_DOWN:dragging=true;break;
                case MotionEvent.ACTION_POINTER_UP:int n=e.getActionIndex()==0?1:0;lastX=e.getX(n);lastY=e.getY(n);break;
                case MotionEvent.ACTION_MOVE:
                    if(e.getPointerCount()==1&&(dragging||hypot(x-lastX,y-lastY)>u.dp(5))){dragging=true;dx+=x-lastX;dy+=y-lastY;lastX=x;lastY=y;invalidate();}break;
                case MotionEvent.ACTION_UP:if(!dragging)tap((x-dx)/scale,(y-dy)/scale);break;
            }
            return true;
        }
        void drawShape(Canvas c,GeoSheet.Shape s,int color,boolean draft){
            boolean line=s.kind.equals("road");Path p=new Path();int i=0;
            for(double[] a:s.points){
                float x=(float)a[0],y=(float)a[1];if(i++==0)p.moveTo(x,y);else p.lineTo(x,y);
                if(line||draft||s.kind.equals("lamp")){paint.setStyle(Paint.Style.FILL);paint.setColor(color);c.drawCircle(x,y,u.dp(4)/scale,paint);}
            }
            if(!draft&&!line){p.close();if(color!=AMBER){paint.setStyle(Paint.Style.FILL);paint.setColor((color&0xffffff)|0x66000000);c.drawPath(p,paint);}}
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(u.dp(line?3:2)/scale);paint.setColor(color);c.drawPath(p,paint);
        }
        @Override protected void onDraw(Canvas c){
            if(bitmap==null)return;c.translate(dx,dy);c.scale(scale,scale);c.drawBitmap(bitmap,0,0,null);
            if(second!=null&&current.kind.equals("roof"))for(GeoSheet.Shape s:hints)drawShape(c,s,AMBER,false);
            if(second!=null&&chooseRoad&&current.kind.equals("road")){
                paint.setColor(AMBER);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(u.dp(3)/scale);
                for(RoadFinder.Strip s:strips)if(eligible(s))c.drawLine((float)s.x1,(float)s.y1,(float)s.x2,(float)s.y2,paint);
            }
            for(GeoSheet.Shape s:saved)drawShape(c,s,s.kind.equals("road")?0xff71d6ff:s.kind.equals("area")?0xffdfa4ff:LIME,false);
            drawShape(c,current,WHITE,true);
            for(double[] p:new double[][]{first,second})if(p!=null){
                paint.setStyle(Paint.Style.FILL);paint.setColor(INK);float x=(float)p[0],y=(float)p[1];
                c.drawCircle(x,y,u.dp(10)/scale,paint);paint.setColor(WHITE);paint.setTextSize(u.dp(14)/scale);
                c.drawText(p==first?"A":"B",x-u.dp(5)/scale,y+u.dp(5)/scale,paint);
            }
        }
    }
}
