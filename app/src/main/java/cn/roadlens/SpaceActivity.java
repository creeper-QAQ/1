package cn.roadlens;

import android.Manifest;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.hardware.camera2.CameraManager;
import android.media.Image;
import android.opengl.GLSurfaceView;
import android.opengl.Matrix;
import android.os.*;
import android.util.Log;
import android.view.*;
import android.widget.*;
import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import com.google.ar.core.*;
import com.google.ar.core.exceptions.NotYetAvailableException;
import org.json.*;
import java.io.*;
import java.util.Locale;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;
import static cn.roadlens.Ui.*;

/** Depth capture with one AR camera owner. All EGL, frame, recording and anchor
 * operations run on the renderer thread until it has been paused. */
public final class SpaceActivity extends ComponentActivity implements GLSurfaceView.Renderer {
    File road;
    Session session;
    Telemetry telemetry;
    Ui ui;GLSurfaceView glView;SpaceHud hud;
    TextView title,tip,detail;
    Button shutter,exit,mark,source;
    volatile boolean compatibility;
    int blackChecks,checksLeft=6,cpuFrames;
    long lastCheck,missingCpuAt;
    void chooseSource(boolean useCpu){
        compatibility=useCpu;
        runOnUiThread(()->{if(!isDestroyed()){
            source.setText(useCpu?"画面 · 兼容":"画面 · 标准");
            ui.say(useCpu?"已切换到相机 YUV 画面，细节和帧率可能降低":"已切换到标准相机纹理");
        }});
    }
    volatile File pausedMesh;
    volatile boolean betweenClips;
    int variedAtStart;
    volatile boolean active;
    boolean warning,finishing;
    ArPreflight startup;
    volatile boolean ready,changing;
    volatile Take take;
    String scanId;
    final SpaceGl painter=new SpaceGl();
    final RoomMesh mesh=new RoomMesh();
    final RoomOverview overview=new RoomOverview();
    boolean allowOverview;
    int sketchStart;
    final AtomicBoolean failed=new AtomicBoolean();
    Anchor anchor;
    SpaceGl.Video video;
    SpaceFrames photos;
    DepthSamples sampler;
    int w,h,rotation;
    long stamp,analysisAt,lastHud,geometryAt;
    final float[] proj=new float[16],view=new float[16],world=new float[16],mv=new float[16],clip=new float[16],point=new float[4];
    boolean textureSet,haveFrame;
    String warningText="缓慢横移，让相机识别空间";
    RoomMesh.Overlay current;
    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);ui=new Ui(this);
        boolean inspect=getIntent().getBooleanExtra("inspectAR",false);
        if(!inspect){road=new File(getIntent().getStringExtra("road"));scanId=Archive.id();}
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        startup=new ArPreflight(this,inspect,saved!=null&&saved.getBoolean("installInProgress",false));
        getOnBackPressedDispatcher().addCallback(this,new OnBackPressedCallback(true){
            @Override public void handleOnBackPressed(){if(!changing)stop(true);}
        });
    }
    void build(){
        FrameLayout root=new FrameLayout(this);root.setBackgroundColor(0xff071d1c);
        FrameLayout scene=new FrameLayout(this);
        glView=new GLSurfaceView(this);glView.setEGLContextClientVersion(2);
        glView.setEGLConfigChooser((egl,display)->{
            int[] n=new int[1];EGLConfig[] choices=new EGLConfig[1];
            for(int rec:new int[]{1,-1}){
                int[] a={0x3024,8,0x3023,8,0x3022,8,0x3040,4,0x3033,4,rec==1?0x3142:0x3038,1,0x3038};
                if(egl.eglChooseConfig(display,a,choices,1,n)&&n[0]>0)return choices[0];
            }
            throw new IllegalStateException("缺少 GLES 2 配置");
        });
        glView.setPreserveEGLContextOnPause(true);glView.setRenderer(this);
        glView.setRenderMode(GLSurfaceView.RENDERMODE_WHEN_DIRTY);
        scene.addView(glView,new FrameLayout.LayoutParams(-1,-1));
        hud=new SpaceHud(this);scene.addView(hud,new FrameLayout.LayoutParams(-1,-1));
        root.addView(scene,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
        root.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            int width=r-l-v.getPaddingLeft()-v.getPaddingRight(),height=b-t-v.getPaddingBottom()-v.getPaddingTop();
            int ratio=width>height?16:9,other=25-ratio;
            int k=Math.min(width/ratio,height/other);
            if(k>0&&(scene.getWidth()!=ratio*k||scene.getHeight()!=other*k))
                scene.setLayoutParams(new FrameLayout.LayoutParams(k*ratio,k*other,Gravity.CENTER));
        });
        title=ui.txt("自由空间   ·   正在检查深度",14,WHITE,true);title.setBackground(ui.box(0xe0173232,22));
        title.setMaxWidth(Math.max(ui.dp(135),getResources().getDisplayMetrics().widthPixels-ui.dp(142)));
        title.setPadding(ui.dp(10),ui.dp(9),ui.dp(10),ui.dp(9));
        FrameLayout.LayoutParams top=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.START);
        top.setMargins(ui.dp(12),ui.dp(10),0,0);root.addView(title,top);
        source=ui.button("画面 · 标准",0xe0173232,WHITE,()->chooseSource(!compatibility));
        source.setTextSize(13);source.setPadding(ui.dp(12),ui.dp(8),ui.dp(12),ui.dp(8));
        FrameLayout.LayoutParams sourceLp=new FrameLayout.LayoutParams(-2,-2,Gravity.END|Gravity.TOP);
        sourceLp.setMargins(0,ui.dp(6),ui.dp(10),0);root.addView(source,sourceLp);
        LinearLayout panel=ui.col();panel.setPadding(ui.dp(13),ui.dp(10),ui.dp(13),ui.dp(12));panel.setBackground(ui.box(0xe5102929,18));
        tip=ui.txt(warningText,16,WHITE,true);panel.addView(tip);
        detail=ui.txt("白线 空间估计   蓝 采样   青绿 多角度",12,0xffc5dfdc,false);ui.add(panel,detail,5);
        LinearLayout row=ui.row();ui.add(panel,row,9);
        mark=ui.button("留图",0xff264945,WHITE,()->{
            if(changing)return;
            Take a=take;
            if(a!=null){a.mark();ui.say("已标记，结束时优先选图");return;}
            File model=pausedMesh;
            if(model!=null&&model.isFile()){
                startActivity(new Intent(this,SpaceReviewActivity.class).putExtra("file",model.getAbsolutePath()));
            }else ui.say("还没有能回看的三角面，请缓慢横移后再暂停");
        });
        mark.setEnabled(false);
        shutter=ui.button("开始扫描",LIME,INK,()->{if(!changing){if(take==null)start();else stop(false);}});
        shutter.setEnabled(false);exit=ui.button("返回",0xff264945,WHITE,()->{if(!changing)stop(true);});
        ui.flex(row,mark);ui.flex(row,shutter);ui.flex(row,exit);
        FrameLayout.LayoutParams area=new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM);
        area.setMargins(ui.dp(10),0,ui.dp(10),ui.dp(10));root.addView(panel,area);setContentView(root);ui.inset(root);
    }
    @Override protected void onSaveInstanceState(Bundle out){
        out.putBoolean("installInProgress",startup.waiting);
        super.onSaveInstanceState(out);
    }
    @Override protected void onResume(){
        super.onResume();
        if(warning||finishing||isFinishing())return;
        if(session==null){
            if(!startup.inspect&&checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){
                startup.visible=true;startup.show("NO_CAMERA");return;
            }
            startup.resume();
            return;
        }
        try{
            rotation=getWindowManager().getDefaultDisplay().getRotation();
            session.resume();startRenderer();
        }catch(Exception|LinkageError ex){
            Log.e("Space","resume",ex);problem("无法恢复追踪，请先关闭其他使用相机的应用再试");
        }
    }
    boolean startSession()throws Exception{
        if(startup.inspect||checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)
            throw new SecurityException("Camera permission missing");
        Session candidate=new Session(this);
        try{
            startup.stage="深度能力检查";
            if(!candidate.isDepthModeSupported(Config.DepthMode.AUTOMATIC))return false;
            Config c=new Config(candidate);c.setDepthMode(Config.DepthMode.AUTOMATIC);
            c.setFocusMode(Config.FocusMode.AUTO);c.setLightEstimationMode(Config.LightEstimationMode.DISABLED);
            c.setPlaneFindingMode(Config.PlaneFindingMode.DISABLED);
            c.setUpdateMode(Config.UpdateMode.BLOCKING);candidate.configure(c);
            startup.stage="打开相机";
            rotation=getWindowManager().getDefaultDisplay().getRotation();
            candidate.resume();
            if(telemetry==null){telemetry=new Telemetry(this);telemetry.open(false);}
            build();
            session=candidate;
            startRenderer();
            return true;
        }finally{
            if(session!=candidate)candidate.close();
        }
    }
    void startRenderer(){
        checksLeft=6;lastCheck=0;blackChecks=0;
        textureSet=false;geometryAt=0;active=true;
        glView.onResume();glView.setRenderMode(GLSurfaceView.RENDERMODE_CONTINUOUSLY);
    }
    void problem(String why){
        if(!failed.compareAndSet(false,true))return;
        runOnUiThread(()->{
            if(isFinishing()||isDestroyed())return;
            warning=true;ready=false;shutter.setEnabled(false);tip.setText(why);
            if(take!=null){stop(true);ui.say(why+"，已请求保存");return;}
            new AlertDialog.Builder(this).setTitle("深度扫描无法启动").setMessage(why+"\n可改用普通相机采集。普通模式保留录像、跟踪和选图，不生成米制空间网格。")
                .setPositiveButton("普通采集",(dlg,i)->{setResult(RESULT_FIRST_USER);finish();})
                .setNegativeButton("返回",(dlg,i)->finish()).setOnCancelListener(dlg->finish()).show();
        });
    }
    void start(){
        if(!ready||road.getUsableSpace()<300L*1024*1024){ui.say("请检查跟踪与存储空间，至少预留 300 MB");return;}
        changing=true;shutter.setEnabled(false);
        glView.queueEvent(()->{
            try{
                String id=session.getCameraConfig().getCameraId();
                Take a=new Take(road,"space","AR-HD",30,((CameraManager)getSystemService(CAMERA_SERVICE)).getCameraCharacteristics(id),id,false);
                take=a;a.spaceLogs();
                a.meta.put("type","depth").put("scanId",scanId).put("cumulativeAnchor",true);
                File cfg=new File(a.dir,"camera.json");
                Archive.save(cfg,Archive.obj(cfg).put("analysis","ARCore camera Y + depth, approximate time").put("mode","depth"));
                photos=new SpaceFrames();video=new SpaceGl.Video();video.open(a.video,h>=w);a.begin();telemetry.take=a;
                stamp=0;analysisAt=0;variedAtStart=mesh.varied;betweenClips=false;
                checksLeft=6;blackChecks=0;lastCheck=0;cpuFrames=0;sketchStart=overview.faces;
                runOnUiThread(()->{changing=false;mark.setText("留图");mark.setEnabled(true);shutter.setText("暂停");shutter.setEnabled(true);exit.setText("结束");});
            }catch(Exception ex){
                Log.e("Space","record",ex);if(take!=null)seal("启动失败");
                changing=false;problem("深度录像启动失败 · "+ex.getClass().getSimpleName());
            }
        });
    }
    void stop(boolean leave){
        if(take==null){if(leave)finish();return;}
        changing=true;finishing=leave;shutter.setEnabled(false);tip.setText("正在保存视频和局部网格…");
        glView.queueEvent(()->{
            Take part=take;
            boolean ok=seal(leave?"结束扫描":"暂停封段");
            if(!leave&&part!=null){
                File ply=new File(part.dir,"overview.ply");
                if(!ply.isFile())ply=new File(part.dir,"room.ply");
                pausedMesh=ok&&ply.isFile()?ply:null;
                betweenClips=true;
            }
            runOnUiThread(()->{
                if(isDestroyed())return;
                changing=false;setResult(RESULT_OK);
                if(!ok)ui.say("本段封装或网格保存异常，返回后请检查");
                if(leave)finish();else{
                    mark.setText("三维回看");mark.setEnabled(pausedMesh!=null);
                    shutter.setText("继续");shutter.setEnabled(true);exit.setText("完成");
                }
            });
        });
    }
    boolean seal(String why){
        Take a=take;if(a==null)return true;telemetry.take=null;
        String err="";
        try{
            if(video!=null)err=video.close();
            if(photos!=null){photos.finish();err+=photos.error;}
            mesh.save(new File(a.dir,"room.ply"));
            overview.save(new File(a.dir,"overview.ply"));
            Archive.save(new File(a.dir,"space.json"),new JSONObject().put("scanId",scanId).put("anchor","local_m")
              .put("photoError",photos==null?"":photos.error).put("acceptedDepthFrames",mesh.frames).put("vertices",mesh.nodes.size()).put("multiAngleVertices",mesh.varied)
              .put("overviewFaces",overview.faces).put("overviewFrames",overview.updates).put("overviewVertices",overview.vertices)
              .put("overviewFull",overview.full).put("overviewVerified",false)
              .put("faces",mesh.faces.size()).put("limitReached",mesh.full).put("cumulative",true).put("submittedFrames",video==null?0:video.frames).put("yuvFrames",cpuFrames));
        }catch(Exception ex){err+=" "+ex;Log.e("Space","save",ex);}
        try{
            a.finish(err.isEmpty()?why:"本段需检查",err,false,12);
            return err.isEmpty()&&Archive.usable(a.dir,Archive.obj(new File(a.dir,"session.json")));
        }catch(Exception ex){Log.e("Space","finalize",ex);return false;}
        finally{take=null;video=null;}
    }
    @Override protected void onPause(){
        startup.pause();
        if(active){
            glView.setRenderMode(GLSurfaceView.RENDERMODE_WHEN_DIRTY);
            boolean save=take!=null||changing;
            if(save)glView.queueEvent(()->seal("离开取景"));
            glView.onPause();session.pause();active=false;
            if(save&&!isFinishing()){setResult(RESULT_OK);finish();}
        }
        super.onPause();
    }
    @Override protected void onDestroy(){
        if(take!=null)seal("退出扫描");
        if(anchor!=null)anchor.detach();
        if(session!=null)session.close();
        if(telemetry!=null)telemetry.close();
        super.onDestroy();
    }
    @Override public void onSurfaceCreated(javax.microedition.khronos.opengles.GL10 ignored,EGLConfig cfg){
        try{painter.init();textureSet=false;}catch(Exception e){problem("图形初始化失败");}
    }
    @Override public void onSurfaceChanged(GL10 ignored,int width,int height){
        w=width;h=height;sampler=new DepthSamples(h>=w);textureSet=false;
    }
    @Override public void onDrawFrame(GL10 ignored){
        if(session==null||!active||failed.get()||w<1||h<1)return;
        try{
            if(!textureSet){
                session.setCameraTextureName(painter.texture);
                session.setDisplayGeometry(rotation,w,h);textureSet=true;
            }
            Frame f=session.update();
            if(f.getTimestamp()==0)return;
            painter.sync(f);
            long now=Take.now();boolean next=f.getTimestamp()!=stamp;
            boolean send=next&&take!=null;
            boolean probe=next&&!compatibility&&checksLeft>0&&now-lastCheck>350000000L;
            if(!compatibility)painter.cpu=false;
            stamp=f.getTimestamp();
            if(!haveFrame){haveFrame=true;ready=true;runOnUiThread(()->shutter.setEnabled(true));}
            com.google.ar.core.Camera camera=f.getCamera();
            if(anchor==null&&camera.getTrackingState()==TrackingState.TRACKING){
                // Preserve gravity even when the first image is portrait or tilted.
                Pose start=camera.getPose();float[] z=start.getZAxis();
                double yaw=Math.atan2(z[0],z[2])*.5;
                anchor=session.createAnchor(new Pose(start.getTranslation(),new float[]{0,(float)Math.sin(yaw),0,(float)Math.cos(yaw)}));
            }
            boolean tracked=anchor!=null&&camera.getTrackingState()==TrackingState.TRACKING&&anchor.getTrackingState()==TrackingState.TRACKING;
            Pose pose=tracked?anchor.getPose().inverse().compose(camera.getPose()):null;
            float[] local=tracked?new float[16]:null;
            if(tracked){
                pose.toMatrix(local,0);camera.getProjectionMatrix(proj,0,.05f,30);
                camera.getViewMatrix(view,0);anchor.getPose().toMatrix(world,0);
                Matrix.multiplyMM(mv,0,view,0,world,0);Matrix.multiplyMM(clip,0,proj,0,mv,0);
            }
            RoomMesh.Scan scan=null;boolean addToMap=false;
            boolean analyze=next&&now-analysisAt>104000000L;
            boolean cpuReady=false;
            if(next&&(analyze||compatibility||probe)){
                try(Image photo=f.acquireCameraImage()){
                    if(probe){
                        lastCheck=now;checksLeft--;
                        painter.cpu=false;painter.camera(w,h);
                        boolean mismatch=painter.planes.mismatch(f,photo,painter,w,h);
                        blackChecks=mismatch?blackChecks+1:0;
                        if(blackChecks>=2)chooseSource(true);
                    }
                    if(compatibility){
                        painter.planes.receive(f,photo,painter);
                        painter.cpu=true;cpuReady=true;
                    }
                    if(analyze){
                        analysisAt=now;
                        boolean good=quality(f,photo,now,pose);
                        if(tracked){
                            scan=sampler.depth(f,photo,local,now/1000000L);
                            boolean accepted=take!=null&&good&&sampler.fresh;
                            addToMap=take!=null&&allowOverview&&sampler.denseFresh;
                            current=mesh.apply(scan,accepted);
                            overview.update(scan,current,clip,addToMap);
                            painter.stage(scan,current,overview,addToMap);
                            geometryAt=now;
                            if(accepted&&current.raw>=15&&photos!=null)photos.consider(take,scan,photo,camera.getImageIntrinsics(),clip,now);
                            if(take!=null)take.line("depth",now+","+(now-take.started)/1000000+","+current.seen+","+current.raw+","+
                                current.confirmed+","+mesh.nodes.size()+","+mesh.faces.size()+","+accepted);
                        }
                    }
                }catch(NotYetAvailableException waiting){warningText="缓慢平移，等待深度";}
            }
            if(compatibility&&next&&!cpuReady){
                send=false;
                if(missingCpuAt==0)missingCpuAt=now;
                if(now-missingCpuAt>1800000000L){
                    painter.cpu=false;chooseSource(false);checksLeft=0;missingCpuAt=0;
                }
            }else if(cpuReady||!compatibility)missingCpuAt=0;
            painter.present(send?video:null,f.getTimestamp(),w,h);
            if(send){take.cameraCount++;if(painter.cpu)cpuFrames++;}
            if(tracked&&geometryAt>0&&now-geometryAt<360000000L)painter.draw(clip,w,h);
            if(addToMap||now-lastHud>=110000000L){
                lastHud=now;
                float x=-1,y=-1;
                if(tracked&&now-geometryAt<360000000L&&current!=null&&current.goal3!=null){
                    float[] p=current.goal3;
                    Matrix.multiplyMV(point,0,clip,0,new float[]{p[0],p[1],p[2],1},0);
                    if(point[3]>0){x=.5f+.5f*point[0]/point[3];y=.5f-.5f*point[1]/point[3];}
                }
                Take a=take;
                boolean rec=a!=null;
                long seconds=rec?(now-a.started)/1000000000L:0;
                String headline=rec?String.format(Locale.CHINA,"● %02d:%02d   速览 %,d 面",seconds/60,seconds%60,overview.faces):"自由空间  ·  "+(tracked?"已定位":"等待跟踪");
                String hint=mesh.full||overview.full?"已到局部网格上限，请结束分区":!tracked?"跟踪暂停，回到有纹理的区域":
                    now-geometryAt>600000000?"缓慢横移，等待深度":!rec?(betweenClips?(pausedMesh==null?"还缺稳定三角面，点继续并缓慢横移":"可先三维回看，再点继续补扫缺口"):"对准有纹理的表面，点开始扫描"):
                    !warningText.isEmpty()?warningText:current==null||current.raw<10?"白线是估计轮廓，移近有纹理的地方":x<0?"转向相邻区域，检查边界":"沿墙缓慢扫过，再侧移补足光球处";
                String info=betweenClips?"本段速览新增 "+(overview.faces-sketchStart)+" 面 · 多角度新增 "+(mesh.varied-variedAtStart)+" 点":
                    "白 估计   蓝 采样   青绿 多角度   ·   复核 "+mesh.faces.size()+" 面";
                boolean plot=addToMap;
                float ux=x,uy=y;RoomMesh.Scan shown=scan;RoomMesh.Overlay o=current;
                runOnUiThread(()->{
                    if(isDestroyed())return;
                    title.setText(headline);if(!changing)tip.setText(hint);detail.setText(info);
                    hud.update(local,shown,o,ux,uy,plot&&shown!=null);
                });
                if(rec&&seconds%3==0&&now-a.started>3000000000L){
                    if(!a.failure.isEmpty())problem("传感器日志异常");
                    if(road.getUsableSpace()<175L*1024*1024)problem("存储空间不足");
                    if(Build.VERSION.SDK_INT>=29&&((PowerManager)getSystemService(POWER_SERVICE)).getCurrentThermalStatus()>=4)problem("设备过热");
                }
            }
        }catch(Exception|LinkageError|OutOfMemoryError e){Log.e("Space","draw",e);problem("AR 取景中断 · "+e.getClass().getSimpleName());}
    }
    boolean quality(Frame f,Image photo,long now,Pose pose){
        allowOverview=false;
        Take a=take;if(a==null)return false;
        Sample s=telemetry.sample(now);s.ms=(now-a.started)/1000000;s.source="ar_y";s.frameNs=photo.getTimestamp();s.session=a.dir.getName();
        int[] pixels=DepthSamples.luma(photo);
        Vision.Result result=a.vision.measure(pixels,s.ms,s.turn,Double.NaN);
        s.hash=Vision.fingerprint(pixels);s.motion=result.motion;s.issue=result.issue;s.linked=result.linked;s.repeat=result.repeat;
        // A smooth wall can have estimated shape without being a usable texture.
        allowOverview=result.mean>=28&&result.mean<=229&&result.dark<.56&&result.light<.65&&!(s.turn>48);
        warningText=s.issue;
        long ms=(Take.now()-now)/1000000;a.latencyMax=Math.max(ms,a.latencyMax);
        a.line("quality_samples",s.csv(result,ms));a.count++;
        if(pose!=null){
            CameraIntrinsics intr=f.getCamera().getImageIntrinsics();
            float[] p=pose.getTranslation(),q=pose.getRotationQuaternion(),fl=intr.getFocalLength(),c=intr.getPrincipalPoint();
            a.line("poses",s.frameNs+","+now+","+s.ms+","+p[0]+","+p[1]+","+p[2]+","+q[0]+","+q[1]+","+q[2]+","+q[3]+","+
              fl[0]+","+fl[1]+","+c[0]+","+c[1]+","+photo.getWidth()+","+photo.getHeight());
        }
        if(a.count%14==0)a.flush();
        return s.issue.isEmpty()&&!(s.turn>25);
    }
}
