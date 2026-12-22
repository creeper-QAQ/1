package cn.roadlens;

import android.opengl.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import androidx.activity.ComponentActivity;
import android.content.Context;
import java.io.*;
import java.util.concurrent.*;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;
import static android.opengl.GLES20.*;
import static java.lang.Math.*;
import static cn.roadlens.Ui.*;

/** Orbit and first-person inspection of the captured triangles. No invented back faces or room fill. */
public final class SpaceReviewActivity extends ComponentActivity {
    Viewer screen;Ui ui;
    final ExecutorService io=Executors.newSingleThreadExecutor();
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);ui=new Ui(this);
        File input=new File(getIntent().getStringExtra("file"));
        boolean overview=input.getName().equals("overview.ply");
        LinearLayout root=ui.col();root.setBackgroundColor(INK);
        LinearLayout top=ui.row();ui.add(root,top,5);
        ui.flex(top,ui.button("‹  返回",INK,LIME,this::finish));
        TextView title=ui.txt("读取网格…",14,WHITE,true);ui.flex(top,title);
        screen=new Viewer(this);root.addView(screen,new LinearLayout.LayoutParams(-1,0,1));
        TextView tip=ui.txt("单指旋转 · 双指缩放 · 空白处缺少几何",13,WHITE,false);tip.setGravity(Gravity.CENTER);ui.add(root,tip,9);
        LinearLayout row=ui.row();ui.add(root,row,6);
        Button mode=ui.button("第一人称",LIME,INK,()->{});
        mode.setOnClickListener(v->{
            screen.first=!screen.first;screen.reset();
            mode.setText(screen.first?"绕物查看":"第一人称");
            tip.setText(screen.first?"拖动转向 · 按住前进或后退 · 仅虚拟查看":"单指旋转 · 双指缩放 · 空白处缺少几何");
        });
        ui.flex(row,mode);
        File strict=new File(input.getParentFile(),"room.ply");
        if(overview&&strict.isFile()){
            ui.flex(row,ui.light("复核网格",()->startActivity(new android.content.Intent(this,SpaceReviewActivity.class)
                .putExtra("file",strict.getAbsolutePath()))));
        }else if(!overview)ui.flex(row,ui.light("观察证据",()->{screen.evidence=!screen.evidence;screen.requestRender();
            tip.setText(screen.evidence?"青绿为不同视角 · 蓝色为重复观察":"采样颜色 · 空白处缺少几何");}));
        ui.flex(row,ui.button("复位",0xff28504a,WHITE,screen::reset));
        LinearLayout walk=ui.row();ui.add(root,walk,6);
        for(int sign:new int[]{1,-1}){
            Button move=ui.button(sign==1?"前进  /  拉近":"后退  /  拉远",0xff214841,WHITE,()->{});
            ui.flex(walk,move);move.setOnTouchListener((v,e)->{
                if(e.getAction()==MotionEvent.ACTION_DOWN)screen.walk(sign);
                if(e.getAction()==MotionEvent.ACTION_UP||e.getAction()==MotionEvent.ACTION_CANCEL)screen.walk(0);
                return true;
            });
        }
        setContentView(root);ui.inset(root);
        io.execute(()->{
            try{
                RoomMesh.Model model=RoomMesh.Model.read(input);
                runOnUiThread(()->{if(isDestroyed())return;screen.model=model;screen.reset();title.setText((overview?"速览估计 · ":"复核 · ")+model.n/3+" 面");});
            }catch(Exception|OutOfMemoryError ex){runOnUiThread(()->{ui.say("网格无法读取");finish();});}
        });
    }
    @Override protected void onPause(){screen.walk(0);screen.onPause();super.onPause();}
    @Override protected void onResume(){super.onResume();screen.onResume();}
    @Override protected void onDestroy(){io.shutdown();super.onDestroy();}
    static final class Viewer extends GLSurfaceView implements GLSurfaceView.Renderer {
        volatile RoomMesh.Model model;
        volatile float yaw,pitch,range,x,y,z;
        volatile boolean first,evidence;
        float lastX,lastY,pinch;
        final float[] view=new float[16],project=new float[16],mvp=new float[16];
        int program,sign;
        Viewer(Context ctx){super(ctx);setEGLContextClientVersion(2);setRenderer(this);setRenderMode(RENDERMODE_WHEN_DIRTY);}
        void reset(){
            x=y=z=yaw=pitch=0;
            range=model==null?4:max(.4f,model.radius*3.3f);requestRender();
        }
        void walk(int dir){sign=dir;removeCallbacks(advance);if(dir!=0)post(advance);}
        final Runnable advance=new Runnable(){public void run(){
            if(sign==0)return;
            if(first){x+=.05f*sign*sin(yaw)*cos(pitch);y+=.05f*sign*sin(pitch);z-=.05f*sign*cos(yaw)*cos(pitch);}
            else range=max(.1f,min(100,range*(sign>0?.96f:1.04f)));
            requestRender();postDelayed(this,32);
        }};
        @Override public boolean onTouchEvent(MotionEvent e){
            int what=e.getActionMasked();float a=e.getX(),b=e.getY();
            if(e.getPointerCount()>=2){
                float l=(float)hypot(a-e.getX(1),b-e.getY(1));
                if(what==MotionEvent.ACTION_MOVE&&pinch>0&&l>1&&!first)range=max(.1f,min(100,range*pinch/l));pinch=l;
            }else{
                if(what==MotionEvent.ACTION_MOVE&&pinch==0){
                    yaw+=(a-lastX)*3/getWidth()*(first?1:-1);pitch=max(-1.52f,min(1.52f,pitch-(b-lastY)*3/getWidth()));
                }
                pinch=0;
            }
            lastX=a;lastY=b;requestRender();return true;
        }
        @Override public void onSurfaceCreated(GL10 unused,EGLConfig cfg){
            glClearColor(.04f,.097f,.098f,1);glEnable(GL_DEPTH_TEST);glDisable(GL_CULL_FACE);
            program=SpaceGl.program("uniform mat4 clip; attribute vec3 xyz; attribute vec4 data; varying vec4 value; void main(){gl_Position=clip*vec4(xyz,1.);value=data;}",
              "precision mediump float; varying vec4 value; uniform float mode; void main(){vec3 t=mix(vec3(.24,.59,.9),vec3(.22,1.,.59),clamp(value.w-1.,0.,1.));gl_FragColor=vec4(mix(value.rgb,t,mode),1.);}");
        }
        @Override public void onSurfaceChanged(GL10 u,int w,int h){
            glViewport(0,0,w,h);Matrix.perspectiveM(project,0,65,w/(float)max(1,h),.028f,240f);
        }
        @Override public void onDrawFrame(GL10 u){
            glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
            RoomMesh.Model m=model;if(m==null)return;
            float dx=(float)(sin(yaw)*cos(pitch)),dy=(float)sin(pitch),dz=(float)(-cos(yaw)*cos(pitch));
            float px=first?x:m.center[0]-range*dx,py=first?y:m.center[1]-range*dy,pz=first?z:m.center[2]-range*dz;
            Matrix.setLookAtM(view,0,px,py,pz,px+dx,py+dy,pz+dz,0,1,0);
            Matrix.multiplyMM(mvp,0,project,0,view,0);glUseProgram(program);
            glUniformMatrix4fv(glGetUniformLocation(program,"clip"),1,false,mvp,0);glUniform1f(glGetUniformLocation(program,"mode"),evidence?1:0);
            SpaceGl.attr(program,"xyz",m.vertices,3,7,0);SpaceGl.attr(program,"data",m.vertices,4,7,3);
            glDrawArrays(GL_TRIANGLES,0,m.n);
        }
    }
}
