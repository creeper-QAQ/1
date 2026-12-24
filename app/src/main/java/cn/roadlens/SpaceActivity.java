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
    volatile boolean gapsOnly;
    Button filter;
    void showGaps(boolean only){
        gapsOnly=only;
        filter.setText(only?"看白线":"只看待补");
        filter.setTextColor(only?0xff201907:WHITE);
        filter.setBackground(ui.box(only?0xffffd792:0xff264945,13));
    }
    volatile boolean betweenClips;
    int markedAtStart,framesAtStart,finalGaps=-1;
    long lastValidView;
    volatile boolean active;
    boolean warning,finishing;
    ArPreflight startup;
    volatile boolean ready,changing;
    volatile Take take;
    String scanId;
    final SpaceGl painter=new SpaceGl();
    RoomMesh mesh=new RoomMesh(false);
    SweepGuide guide=new SweepGuide();
    final AimLock lock=new AimLock();
    int depthMisses,trackedSamples,trackingBreaks;
    boolean lastTracked;
    final PlaneFeed planes=new PlaneFeed();
    volatile boolean colourEnabled=true;
    Button colourToggle;
    long previewOrigin,trackingDelay=-1,depthDelay=-1,planeDelay=-1;
    long firstOutline,firstWhite,totalAnalysis,peakAnalysis;
    int sampleCount,planeSamples,planePeak,burstsAtStart,failuresAtStart;
    long cadence=62000000L;
    void pace(long cost){
        if(take!=null){sampleCount++;totalAnalysis+=cost;peakAnalysis=Math.max(peakAnalysis,cost);}
        // Avoid a permanent backlog on devices with slow CPU image readback.
        if(cost>23500000L)cadence=Math.min(130000000L,cadence+16000000L);
        else if(cost<15000000L)cadence=Math.max(62000000L,cadence-4000000L);
    }
    String shownHint="",nextHint="";
    long nextSince;
    String stableHint(String proposed,long now,boolean direct){
        if(!proposed.equals(nextHint)){nextHint=proposed;nextSince=now;}
        if(direct||shownHint.isEmpty()||now-nextSince>=280000000L)shownHint=proposed;
        return shownHint;
    }
    boolean allowSweep;
    final AtomicBoolean failed=new AtomicBoolean();
    Anchor anchor;
    SpaceGl.Video video;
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
        LinearLayout header=ui.row();header.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout.LayoutParams top=new FrameLayout.LayoutParams(-1,-2,Gravity.TOP);
        top.setMargins(ui.dp(9),ui.dp(6),ui.dp(9),0);root.addView(header,top);
        title=ui.txt("等待定位",14,WHITE,true);title.setBackground(ui.box(0xd0173232,22));
        title.setGravity(Gravity.CENTER);title.setPadding(ui.dp(5),ui.dp(10),ui.dp(5),ui.dp(10));ui.flex(header,title);
        colourToggle=ui.button("彩边开",0xd0173232,LIME,()->{
            colourEnabled=!colourEnabled;
            colourToggle.setText(colourEnabled?"彩边开":"彩边关");
            colourToggle.setTextColor(colourEnabled?LIME:WHITE);
        });
        colourToggle.setTextSize(13);colourToggle.setPadding(ui.dp(7),ui.dp(8),ui.dp(7),ui.dp(8));
        header.addView(colourToggle);
        mark=ui.button("留图",0xd0173232,WHITE,()->{
            if(changing)return;
            Take a=take;
            if(a!=null){a.mark();ui.say("已标记，结束时优先选图");}
        });
        mark.setTextSize(13);mark.setVisibility(View.GONE);
        LinearLayout.LayoutParams small=new LinearLayout.LayoutParams(ui.dp(51),-2);
        small.setMargins(ui.dp(5),0,ui.dp(5),0);header.addView(mark,small);
        source=ui.button("画面 · 标准",0xd0173232,WHITE,()->chooseSource(!compatibility));
        source.setTextSize(13);source.setPadding(ui.dp(8),ui.dp(8),ui.dp(8),ui.dp(8));header.addView(source);
        LinearLayout panel=ui.col();panel.setPadding(ui.dp(10),ui.dp(10),ui.dp(10),ui.dp(10));
        panel.setBackground(ui.box(0xdd0b2424,20));
        tip=ui.txt(warningText,15,WHITE,true);tip.setGravity(Gravity.CENTER);panel.addView(tip);
        detail=ui.txt("浅蓝  识别到的平面     预览不计入取景",12,0xffc5dfdc,false);
        detail.setGravity(Gravity.CENTER);ui.add(panel,detail,5);
        LinearLayout row=ui.row();ui.add(panel,row,9);
        filter=ui.button("只看待补",0xff264945,WHITE,()->{if(!changing)showGaps(!gapsOnly);});
        filter.setTextSize(14);filter.setEnabled(false);filter.setAlpha(.52f);
        shutter=ui.button("开始扫描",LIME,INK,()->{if(!changing){if(take==null)start();else stop(false);}});
        shutter.setEnabled(false);exit=ui.button("返回",0xff264945,WHITE,()->{if(!changing)stop(true);});
        ui.flex(row,filter);ui.flex(row,shutter);ui.flex(row,exit);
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
        previewOrigin=Take.now();
        Session candidate=new Session(this);
        try{
            startup.stage="深度能力检查";
            if(!candidate.isDepthModeSupported(Config.DepthMode.AUTOMATIC))return false;
            Config c=new Config(candidate);c.setDepthMode(Config.DepthMode.AUTOMATIC);
            c.setFocusMode(Config.FocusMode.AUTO);c.setLightEstimationMode(Config.LightEstimationMode.DISABLED);
            c.setPlaneFindingMode(Config.PlaneFindingMode.HORIZONTAL_AND_VERTICAL);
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
            new AlertDialog.Builder(this).setTitle("深度扫描无法启动").setMessage(why+"\n可改用普通相机采集。普通模式保留录像、纹理跟踪和选图，无法显示贴面白线。")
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
                video=new SpaceGl.Video();video.open(a.video,h>=w);a.begin();telemetry.take=a;
                // Retain preview plane coordinates but never carry its pixels or marks into a take.
                analysisAt=0;markedAtStart=guide.marked;framesAtStart=guide.frames;
                firstOutline=firstWhite=-1;totalAnalysis=peakAnalysis=0;
                sampleCount=planeSamples=planePeak=0;
                burstsAtStart=guide.frontier.launches;failuresAtStart=planes.failures;
                geometryAt=0;painter.guide.count=0;painter.guide.mutedThrough=a.started/1000000L;
                finalGaps=-1;lastValidView=0;betweenClips=false;
                depthMisses=trackedSamples=trackingBreaks=0;shownHint="";
                checksLeft=6;blackChecks=0;lastCheck=0;cpuFrames=0;
                runOnUiThread(()->{
                    changing=false;mark.setVisibility(View.VISIBLE);showGaps(false);
                    filter.setEnabled(true);filter.setAlpha(1f);
                    shutter.setText("暂停");shutter.setEnabled(true);exit.setText("结束");
                });
            }catch(Exception ex){
                Log.e("Space","record",ex);if(take!=null)seal("启动失败");
                changing=false;problem("深度录像启动失败 · "+ex.getClass().getSimpleName());
            }
        });
    }
    void stop(boolean leave){
        if(take==null){if(leave)finish();return;}
        changing=true;finishing=leave;shutter.setEnabled(false);tip.setText("正在保存原片和拍摄记录…");
        glView.queueEvent(()->{
            boolean ok=seal(leave?"结束扫描":"暂停封段");
            if(!leave){
                if(!ok){
                    guide=new SweepGuide();mesh=new RoomMesh(false);geometryAt=0;
                    scanId=Archive.id();painter.guide.count=0;lock.clear();
                }
                betweenClips=true;
            }
            runOnUiThread(()->{
                if(isDestroyed())return;
                changing=false;setResult(RESULT_OK);
                if(!ok)ui.say("本段保存异常，请检查原片。后续引导重新开始");
                if(leave)finish();else{
                    if(!ok)hud.clearMap();
                    mark.setVisibility(View.GONE);showGaps(true);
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
            int gaps=lastValidView==0||Take.now()-lastValidView>1800000000L?-1:finalGaps;
            Archive.save(new File(a.dir,"space.json"),new JSONObject().put("scanId",scanId).put("anchor","local_m")
              .put("guideOnly",true).put("coverageMetric","framing_evidence_only")
              .put("guideObservations",guide.frames-framesAtStart).put("newMarks",guide.marked-markedAtStart)
              .put("cumulativeMarks",guide.marked).put("lastVisibleGroups",gaps)
              .put("acceptedDepthFrames",mesh.frames).put("multiAngleVertices",mesh.varied)
              .put("limitReached",guide.history.full).put("cumulative",true)
              .put("trackedSamples",trackedSamples).put("depthMisses",depthMisses).put("trackingBreaks",trackingBreaks)
              .put("previewTrackingMs",trackingDelay).put("previewDepthMs",depthDelay).put("previewPlaneMs",planeDelay)
              .put("firstOutlineMs",firstOutline).put("firstNewWhiteMs",firstWhite)
              .put("planeSampleFrames",planeSamples).put("peakPlaneSamples",planePeak)
              .put("planeReadErrors",planes.failures-failuresAtStart).put("frontScheduled",guide.frontier.launches-burstsAtStart)
              .put("analysisAttempts",sampleCount).put("analysisMeanMs",sampleCount==0?-1:totalAnalysis/1e6/sampleCount)
              .put("analysisPeakMs",sampleCount==0?-1:peakAnalysis/1e6)
              .put("submittedFrames",video==null?0:video.frames).put("yuvFrames",cpuFrames));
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
                if(trackingDelay<0)trackingDelay=(now-previewOrigin)/1000000L;
                pose.toMatrix(local,0);camera.getProjectionMatrix(proj,0,.05f,30);
                camera.getViewMatrix(view,0);anchor.getPose().toMatrix(world,0);
                Matrix.multiplyMM(mv,0,view,0,world,0);Matrix.multiplyMM(clip,0,proj,0,mv,0);
            }
            RoomMesh.Scan scan=null;boolean addToMap=false;
            boolean analyze=next&&now-analysisAt>=cadence;
            if(analyze){
                analysisAt=now;
                if(tracked)planes.update(session,anchor.getPose(),now);
            }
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
                        boolean good=quality(f,photo,now,pose);
                        float[] displayPose=new float[16];
                        if(tracked&&Matrix.invertM(displayPose,0,mv,0)){
                            if(send)trackedSamples++;
                            scan=sampler.depth(f,photo,displayPose,proj,now/1000000L);
                            int planeHits=planes.grid.bind(scan);
                            boolean accepted=send&&good&&sampler.fresh;
                            addToMap=send&&allowSweep&&sampler.denseFresh;
                            current=mesh.apply(scan,accepted);
                            guide.update(scan,current,clip,addToMap);
                            if(current.seen>0){
                                if(depthDelay<0)depthDelay=(Take.now()-previewOrigin)/1000000L;
                                if(take==null&&!betweenClips)painter.guide.preview(scan,current);
                                else painter.guide.stage(scan,current,guide);
                                if(painter.guide.planeFaces>0&&planeDelay<0)
                                    planeDelay=(Take.now()-previewOrigin)/1000000L;
                                if(send){
                                    long ms=(Take.now()-take.started)/1000000L;
                                    if(planeHits>0){planeSamples++;planePeak=Math.max(planePeak,planeHits);}
                                    if(firstOutline<0&&addToMap&&painter.guide.hasNewOutline)
                                        firstOutline=ms;
                                    if(firstWhite<0&&guide.marked>markedAtStart)firstWhite=ms;
                                }
                                geometryAt=now;
                            }else if(send)depthMisses++;
                            lock.update(guide.target,scan.time,gapsOnly||betweenClips);
                            if(send){
                                finalGaps=current.n>0&&guide.marked>0?guide.groups:-1;
                                lastValidView=finalGaps<0?0:now;
                                take.line("depth",now+","+(now-take.started)/1000000+","+current.seen+","+current.raw+","+
                                    current.confirmed+","+guide.visible+","+guide.pending+","+guide.groups+","+addToMap+","+accepted);
                            }
                        }
                    }
                }catch(NotYetAvailableException waiting){
                    if(send&&analyze&&tracked)depthMisses++;
                    warningText="缓慢平移，等待深度";
                }
            }
            if(analyze)pace(Take.now()-now);
            if(compatibility&&next&&!cpuReady){
                send=false;
                if(missingCpuAt==0)missingCpuAt=now;
                if(now-missingCpuAt>1800000000L){
                    painter.cpu=false;chooseSource(false);checksLeft=0;missingCpuAt=0;
                }
            }else if(cpuReady||!compatibility)missingCpuAt=0;
            painter.present(send?video:null,f.getTimestamp(),w,h);
            if(send){take.cameraCount++;if(painter.cpu)cpuFrames++;}
            if(!tracked){
                geometryAt=0;lastValidView=0;lock.clear();planes.invalidate();
                if(lastTracked){
                    guide.trackingLost();painter.guide.mutedThrough=now/1000000L;
                    if(take!=null)trackingBreaks++;
                }
            }
            lastTracked=tracked;
            boolean live=tracked&&geometryAt>0&&now-geometryAt<470000000L;
            painter.guide.colourEnabled=colourEnabled&&take!=null;
            if(live)painter.guide.draw(clip,w,h,Take.now()/1000000L,gapsOnly);
            float x=-1,y=-1;
            if(live&&lock.point!=null&&now-geometryAt<290000000L){
                Matrix.multiplyMV(point,0,clip,0,lock.point,0);
                if(point[3]>.05f){x=.5f+.5f*point[0]/point[3];y=.5f-.5f*point[1]/point[3];}
            }
            hud.aim(x,y);
            if(addToMap||now-lastHud>=110000000L){
                lastHud=now;
                Take a=take;
                boolean rec=a!=null;
                long seconds=rec?(now-a.started)/1000000000L:0;
                String headline=rec?String.format(Locale.CHINA,"●  %02d:%02d",seconds/60,seconds%60):
                    betweenClips?"已暂停":tracked?"已定位":"等待定位";
                String proposed=!tracked?"缓慢横移，让相机找到纹理":
                    !live||current==null||current.n==0?"缓慢横移，等待可靠深度":
                    guide.history.full?"引导记录已满，请结束后另开一段":
                    !rec&&!betweenClips?(painter.guide.planeFaces>0?"已识别平面，可以开始扫描":"已有局部深度，可以开始扫描"):
                    !rec?(guide.marked==0?"还没有白线，点继续并缓慢横移":
                        guide.groups>0?"对准橙色区域，点继续补拍":"慢慢转动查看别处，暂停时不会新增"):
                    !warningText.isEmpty()?warningText:
                    guide.marked==0?"先稳一下，等第一片白线出现":
                    x>0&&x<1&&y>0&&y<1?"把光球移到准星附近，稍停片刻":
                    guide.groups>0&&gapsOnly?"对准橙色区域，稍停片刻":"扫向相邻表面，保留一些重叠";
                String hint=stableHint(proposed,now,!tracked||!rec);
                String info=!rec&&!betweenClips?"浅蓝  识别到的平面     预览不计入取景":
                    gapsOnly?"橙色  待补     白线已隐藏     无深度  未知":
                    (live&&painter.guide.planeFaces>0?"贴面网格":"局部深度")+
                    (rec&&colourEnabled?"   彩边  新增":"   淡线  初见")+"   白线  已取景";
                boolean plot=addToMap;
                RoomMesh.Scan shown=scan;RoomMesh.Overlay o=current;
                runOnUiThread(()->{
                    if(isDestroyed())return;
                    title.setText(headline);if(!changing)tip.setText(hint);detail.setText(info);
                    hud.update(local,shown,o,plot&&shown!=null);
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
        allowSweep=false;
        Take a=take;if(a==null)return false;
        Sample s=telemetry.sample(now);s.ms=(now-a.started)/1000000;s.source="ar_y";s.frameNs=photo.getTimestamp();s.session=a.dir.getName();
        int[] pixels=DepthSamples.luma(photo);
        Vision.Result result=a.vision.measure(pixels,s.ms,s.turn,Double.NaN);
        s.hash=Vision.fingerprint(pixels);s.motion=result.motion;s.issue=result.issue;s.linked=result.linked;s.repeat=result.repeat;
        // A smooth wall can have estimated shape without being a usable texture.
        allowSweep=SweepGuide.usable(result,s.turn);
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
