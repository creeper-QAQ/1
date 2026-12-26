package cn.roadlens;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import org.json.*;
import static java.lang.Math.*;
import static cn.roadlens.Ui.*;

/** A manual planar correspondence. Clockwise image corners start at the outside top left. */
final class FacadePhoto {
    static Bitmap decode(File file,int limit)throws IOException{
        BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;BitmapFactory.decodeFile(file.getPath(),o);
        o.inJustDecodeBounds=false;o.inSampleSize=1;
        while(max(o.outWidth,o.outHeight)/o.inSampleSize>limit)o.inSampleSize*=2;
        Bitmap b=BitmapFactory.decodeFile(file.getPath(),o);if(b==null)throw new IOException("无法读取照片");return b;
    }
    static float[] validate(JSONArray points)throws Exception{
        if(points==null||points.length()!=8)throw new IOException("需要四个角点");
        float[] q=new float[8];
        for(int i=0;i<8;i++){q[i]=(float)points.getDouble(i);if(!(q[i]>=0&&q[i]<=1))throw new IOException("请在图片内选点");}
        for(int k=0;k<8;k+=2){
            int a=(k+2)%8,b=(k+4)%8;
            double cross=(q[a]-q[k])*(q[b+1]-q[k+1])-(q[a+1]-q[k+1])*(q[b]-q[k]);
            if(!(cross>.0008))throw new IOException("请按左上、右上、右下、左下选出清晰完整的墙面");
        }
        return q;
    }
    static Bitmap rectify(Bitmap source,JSONArray points,Campus.Wall wall,int limit)throws Exception{
        float[] q=validate(points);
        for(int k=0;k<8;k+=2){q[k]*=source.getWidth();q[k+1]*=source.getHeight();}
        double scale=limit/max(wall.len,wall.height);
        int w=max(8,(int)round(scale*wall.len)),h=max(8,(int)round(scale*wall.height));
        Matrix mat=new Matrix();
        if(!mat.setPolyToPoly(q,0,new float[]{0,0,w,0,w,h,0,h},0,4))throw new IOException("角点太近，请重新标注");
        Bitmap target=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        new Canvas(target).drawBitmap(source,mat,new Paint(Paint.FILTER_BITMAP_FLAG));return target;
    }
    static Bitmap make(References.Item item,Campus.Wall wall,int size)throws Exception{
        Bitmap src=decode(item.photo,size>512?2560:640);
        try{return rectify(src,item.data.getJSONArray("wallQuadUV"),wall,size);}finally{src.recycle();}
    }
    static void apply(References.Item item,JSONArray q)throws Exception{
        if(q!=null)validate(q);
        JSONObject idx=Archive.obj(References.index(item.take));JSONArray all=idx.getJSONArray("frames");
        for(int i=0;i<all.length();i++){
            JSONObject j=all.getJSONObject(i);
            if(j.getString("file").equals(item.data.getString("file"))&&j.optString("state").equals("confirmed")
                  &&j.optString("face").equals(item.data.optString("face"))){
                if(q==null){j.remove("wallQuadUV");j.remove("quadAt");}
                else j.put("wallQuadUV",q).put("quadAt",System.currentTimeMillis());
                Archive.save(References.index(item.take),idx);return;
            }
        }
        throw new IOException("照片归属变化，请重新确认");
    }
    static final class Corners extends View {
        final Bitmap bitmap;
        final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        final RectF bounds=new RectF();
        int count;
        final float[] uv=new float[8];
        final float dp;
        final TextView label;
        Corners(Context ctx,Bitmap b,TextView tip){
            super(ctx);bitmap=b;label=tip;dp=getResources().getDisplayMetrics().density;
            setBackgroundColor(INK);state();
        }
        void state(){
            label.setText(count==4?"核对四个角点，错误时点撤回。":"请点墙面"+new String[]{"左上角","右上角","右下角","左下角"}[count]+"    "+(count+1)+" / 4");
            invalidate();
        }
        @Override protected void onDraw(Canvas c){
            float s=min(getWidth()/(float)bitmap.getWidth(),getHeight()/(float)bitmap.getHeight());
            float x=(getWidth()-bitmap.getWidth()*s)/2,y=(getHeight()-bitmap.getHeight()*s)/2;
            bounds.set(x,y,getWidth()-x,getHeight()-y);c.drawBitmap(bitmap,null,bounds,pen);
            Path path=new Path();
            for(int i=0;i<count;i++){
                float px=x+uv[i*2]*bounds.width(),py=y+uv[i*2+1]*bounds.height();
                if(i==0)path.moveTo(px,py);else path.lineTo(px,py);
                pen.setStyle(Paint.Style.FILL);pen.setColor(INK);c.drawCircle(px,py,6*dp,pen);
                pen.setColor(LIME);c.drawCircle(px,py,4*dp,pen);
            }
            if(count==4)path.close();pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(2*dp);pen.setColor(LIME);c.drawPath(path,pen);
        }
        @Override public boolean onTouchEvent(MotionEvent e){
            if(e.getActionMasked()==MotionEvent.ACTION_UP&&count<4&&bounds.contains(e.getX(),e.getY())){
                uv[2*count]=(e.getX()-bounds.left)/bounds.width();uv[2*count+1]=(e.getY()-bounds.top)/bounds.height();count++;state();
            }
            return true;
        }
    }
    static void open(MainActivity a,References.Item item){
        Bitmap[] source={null};
        a.async("读取已确认照片",()->source[0]=decode(item.photo,1600),()->{
            Ui u=a.u;Campus.Wall wall=a.survey.map.byId.get(item.data.optString("face"));
            LinearLayout box=a.form();TextView title=u.info(box,"");
            Corners quad=new Corners(a,source[0],title);
            int height=(int)(a.getResources().getDisplayMetrics().heightPixels*.43);
            box.addView(quad,new LinearLayout.LayoutParams(-1,height));
            u.info(box,"仅适合完整平面。保存后将按整面墙的宽高校正。多张标注时使用最近保存的那张。");
            AlertDialog dialog=new AlertDialog.Builder(a).setTitle(wall.label()).setView(box).setNegativeButton("取消",null).create();
            a.row(box,u.light("撤回",()->{if(quad.count>0)quad.count--;quad.state();}),u.primary("预览",()->a.safe(()->{
                if(quad.count<4)throw new IOException("请先选出四角");
                JSONArray uv=new JSONArray(quad.uv);Bitmap rect=rectify(source[0],uv,wall,820);
                ImageView view=new ImageView(a);view.setAdjustViewBounds(true);view.setImageBitmap(rect);view.setMaxHeight(height);
                new AlertDialog.Builder(a).setTitle("校正后的立面").setView(view).setNegativeButton("重选",null)
                    .setPositiveButton("贴到模型",(d,n)->{dialog.dismiss();commit(a,item,uv);}).show();
            })));
            if(item.data.has("wallQuadUV"))u.add(box,u.light("移除此图的贴图标注",()->{dialog.dismiss();commit(a,item,null);}),6);
            dialog.show();
        });
    }
    static void commit(MainActivity a,References.Item item,JSONArray q){
        a.async("更新立面",()->{apply(item,q);a.readRoad();},()->{a.selection=item.data.optString("face");a.roadPage();});
    }
}
