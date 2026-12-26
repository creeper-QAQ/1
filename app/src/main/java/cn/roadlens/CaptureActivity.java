package cn.roadlens;

import android.Manifest;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.hardware.camera2.*;
import android.os.*;
import android.util.*;
import android.view.*;
import android.widget.*;
import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.camera.core.*;
import androidx.camera.camera2.interop.Camera2CameraInfo;
import androidx.camera.camera2.interop.Camera2Interop;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.video.*;
import androidx.camera.video.VideoCapture;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;
import com.google.common.util.concurrent.ListenableFuture;
import org.json.JSONObject;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.*;
import static cn.roadlens.Ui.*;

@androidx.camera.camera2.interop.ExperimentalCamera2Interop
public final class CaptureActivity extends ComponentActivity {
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService analysis=Executors.newSingleThreadExecutor();
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private Ui ui;
    private TextView timer,status,quality,hint,label,fenceHint;
    private final Fence.Watch watch=new Fence.Watch();
    private long lastFenceFix,transitionUntil;
    private String transitionText="";
    private Button shutter,done,marker,calibrate;
    private PreviewView preview;
    private PreviewSurvey survey;
    private SurfaceOverlay overlay;
    private CurtainView walls;
    private boolean free,district;
    private FacadeGuide aim;
    private CampusMap mini;
    private SurveyMap surveyMap;
    private ProcessCameraProvider provider;
    private CameraCharacteristics cameraInfo;
    private String cameraId,mode,goal="",taskId="",extra="",reason="";
    private int fps,step;
    private boolean vibrate,fallback,ready,leaving,stopping,started,shouldPause,recorded,preparing;
    private volatile boolean copying;
    private volatile long lastRead,lastResult;
    private long inactiveSince;
    private int observedMask;
    private long lastBuzz,lastTip,startedRequest,confirmTime,lastCheck;
    private String lastWarning="",candidate="";
    private int repeatWarning,level;
    private volatile int samplePeriod=350;
    private File road;
    private Coverage baseline;
    private Telemetry telemetry;
    private VideoCapture<Recorder> video;
    private Recording recording;
    private volatile Take take;
    private Route.Fix initial;
    private double approxBearing=Double.NaN;
    private String currentMode="";
    private int wanted=-1,first=-1,last=-1;
    private long encodedBytes, lastWrite;
    private boolean retryPending, compatible, autoRestart, background;

    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        ui=new Ui(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){
            ui.say("请先允许相机权限");finish();return;
        }
        district=getIntent().getBooleanExtra("world",false);
        road=new File(getIntent().getStringExtra("road"));free=getIntent().getBooleanExtra("free",false);
        goal=getIntent().getStringExtra("goal");if(goal==null)goal="";
        taskId=getIntent().getStringExtra("task");if(taskId==null)taskId="";
        wanted=getIntent().getIntExtra("dir",-1);first=getIntent().getIntExtra("first",-1);last=getIntent().getIntExtra("last",-1);
        layout();
        getOnBackPressedDispatcher().addCallback(this,new OnBackPressedCallback(true){
            @Override public void handleOnBackPressed(){end(false,"手动结束");}
        });
        telemetry=new Telemetry(this);
        telemetry.open(!free&&checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED);
        main.post(tick);main.post(new Runnable(){
            public void run(){
                if(isFinishing()||isDestroyed()||background)return;
                main.postDelayed(this,80);
                if(ready){
                    int roll=getWindowManager().getDefaultDisplay().getRotation();long now=Take.now();
                    if(district&&surveyMap!=null&&!surveyMap.target.isEmpty()&&cameraInfo!=null)
                        aim.update(surveyMap,telemetry.sample(now),roll,survey.estimate(cameraInfo,preview.getWidth(),preview.getHeight(),roll));
                    survey.poll(now,level,telemetry,cameraInfo,started&&encodedBytes>0&&!stopping?take:null,roll);
                    if(!free&&surveyMap!=null&&surveyMap.corridor!=null)walls.update(surveyMap.corridor,telemetry,now,roll,survey.estimate(cameraInfo,preview.getWidth(),preview.getHeight(),roll));
                }
            }
        });
        io.execute(()->{
            try{
                JSONObject cfg=Archive.road(road);
                baseline=Archive.review(road,false).c;
                try{surveyMap=SurveyMap.open(road,baseline);}catch(Exception error){Log.e("RoadLens","map",error);}
                mode=cfg.getString("quality");fps=cfg.getInt("fps");step=cfg.getInt("cell");vibrate=cfg.getBoolean("vibrate");
                runOnUiThread(()->{if(!isFinishing()&&!isDestroyed()){mini.set(surveyMap);if(surveyMap==null)ui.say("底图读取异常，仅记录相机和方向");openCamera();}});
            }catch(Exception e){fail("道路数据无法读取",e);}
        });
    }
    void layout(){
        boolean wide=getResources().getConfiguration().orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        LinearLayout root=wide?ui.row():ui.col();root.setBackgroundColor(INK);
        preview=new PreviewView(this);preview.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);
        preview.setScaleType(PreviewView.ScaleType.FILL_CENTER);preview.setBackgroundColor(Color.BLACK);
        FrameLayout frame=new FrameLayout(this);frame.addView(preview,new FrameLayout.LayoutParams(-1,-1));
        walls=new CurtainView(this);frame.addView(walls,new FrameLayout.LayoutParams(-1,-1));
        overlay=new SurfaceOverlay(this);frame.addView(overlay,new FrameLayout.LayoutParams(-1,-1));
        survey=new PreviewSurvey(preview,overlay);survey.road=road;
        if(district){
            survey.mode=2;overlay.setVisibility(View.GONE);
            aim=new FacadeGuide(this);frame.addView(aim,new FrameLayout.LayoutParams(-1,-1));
        }
        mini=new CampusMap(this,true);
        FrameLayout.LayoutParams box=new FrameLayout.LayoutParams(ui.dp(district?132:wide?102:108),ui.dp(district?132:wide?102:108),Gravity.TOP|Gravity.END);
        box.setMargins(0,ui.dp(9),ui.dp(9),0);frame.addView(mini,box);if(free)mini.setVisibility(View.GONE);
        timer=ui.txt("准备中",12,WHITE,true);timer.setBackground(ui.box(0xdd102b28,10));
        timer.setMaxWidth(ui.dp(202));timer.setPadding(ui.dp(10),ui.dp(5),ui.dp(10),ui.dp(5));
        FrameLayout.LayoutParams pos=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.START);
        pos.setMargins(ui.dp(10),ui.dp(10),0,0);frame.addView(timer,pos);
        root.addView(frame,new LinearLayout.LayoutParams(wide?0:-1,wide?-1:0,1));
        LinearLayout panel=ui.col();panel.setPadding(ui.dp(13),ui.dp(9),ui.dp(13),ui.dp(12));
        label=ui.txt(goal.isEmpty()?"现场采集":goal,16,LIME,true);panel.addView(label);
        status=ui.txt("正在检查设备",13,WHITE,false);ui.add(panel,status,5);
        quality=ui.txt("等待采样",13,0xffc2d9d2,false);ui.add(panel,quality,4);
        hint=ui.txt("请在允许通行的路面操作",17,AMBER,true);ui.add(panel,hint,8);
        hint.setMinLines(1);
        fenceHint=ui.txt("",14,LIME,true);ui.add(panel,fenceHint,5);fenceHint.setVisibility(View.GONE);
        TextView legend=ui.txt("橙 待采  蓝 清晰  绿 多角度  紫 历史  空白 未知",12,0xffc3e9d4,false);
        if(district)legend.setText("黄线 计划与候选　蓝点 轨迹　绿边 已确认");
        ui.add(panel,legend,4);
        TextView toggle=ui.txt(district?"局部跟踪 · 关":"实景 · 标准",12,LIME,true);toggle.setPadding(ui.dp(9),ui.dp(9),ui.dp(9),ui.dp(9));
        toggle.setBackground(ui.box(0xd9123029,12));
        FrameLayout.LayoutParams opt=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.START);
        opt.setMargins(ui.dp(10),ui.dp(52),0,0);frame.addView(toggle,opt);
        toggle.setOnClickListener(v->{
            survey.mode=(survey.mode+1)%3;
            if(district)overlay.setVisibility(survey.mode==2?View.GONE:View.VISIBLE);
            toggle.setText(new String[]{"实景 · 标准","实景 · 省电","实景 · 关闭"}[survey.mode]);
            overlay.offline(survey.mode==2?"实景暂停 · 保留画质检测":"重新跟踪");
        });
        LinearLayout extras=ui.row();ui.add(panel,extras,4);
        calibrate=ui.button("沿路校准相对方向",0xff284d45,WHITE,()->{
            if(telemetry.calibrate())ui.say("已将当前镜头方向记为前方，仅当次相对提示");
            else ui.say("相对旋转向量不可用");
        });ui.flex(extras,calibrate);if(free)calibrate.setVisibility(View.GONE);
        marker=ui.button(free?"标记画面":"标记路段",0xff284d45,WHITE,()->{
            Take a=take;if(started&&a!=null){a.mark();marker.setText("已标记 "+a.marks+" 处");}else ui.say(free?"开始录制后，可标记重要画面":"开始录制后，可标记路口和地标");
        });ui.flex(extras,marker);
        LinearLayout buttons=ui.row();ui.add(panel,buttons,8);
        shutter=ui.button("准备中",LIME,INK,()->{
            if(started)end(true,"暂停封段");else if(ready&&!preparing&&!stopping)begin();
        });ui.flex(buttons,shutter);enable(false);
        done=ui.button("返回",0xff335a50,WHITE,()->end(false,"手动结束"));ui.flex(buttons,done);
        ScrollView scroll=new ScrollView(this);scroll.addView(panel);
        root.addView(scroll,new LinearLayout.LayoutParams(wide?ui.dp(322):-1,wide?-1:-2));
        setContentView(root);ui.inset(root);
    }
    void enable(boolean enabled){shutter.setEnabled(enabled);shutter.setAlpha(enabled?1f:.52f);}
    void fail(String title,Throwable e){
        Log.e("RoadLens",title,e);
        runOnUiThread(()->{
            if(isDestroyed())return;
            hint.setText(title+" · "+e.getMessage());ui.say(title+"，请返回检查权限或调整画质");enable(false);
        });
    }
    void openCamera(){
        ListenableFuture<ProcessCameraProvider> future=ProcessCameraProvider.getInstance(this);
        future.addListener(()->{
            try{
                if(isDestroyed()||isFinishing())return;
                provider=future.get();
                Exception lastError=null;
                // Preserve real recording. If a third stream fails, explicitly sample the preview.
                for(String choice:new String[]{mode,"FHD","HD","SD"}){
                    if((mode.equals("HD")&&choice.equals("FHD")))continue;
                    for(boolean two:new boolean[]{false,true})try{bind(choice,two);return;}
                    catch(Exception e){lastError=e;provider.unbindAll();}
                }
                throw new IOException("相机流组合不兼容",lastError);
            }catch(Exception e){fail("后置相机无法启动",e);}
        },ContextCompat.getMainExecutor(this));
    }
    private void bind(String name,boolean two)throws Exception{
        Quality q=name.equals("UHD")?Quality.UHD:name.equals("FHD")?Quality.FHD:name.equals("HD")?Quality.HD:Quality.SD;
        Recorder recorder=new Recorder.Builder().setQualitySelector(QualitySelector.from(q)).build();
        VideoCapture.Builder<Recorder> b=new VideoCapture.Builder<>(recorder);
        if(fps>0)b.setTargetFrameRate(new Range<>(fps,fps));
        video=b.build();
        Preview.Builder p=new Preview.Builder();
        new Camera2Interop.Extender<>(p).setSessionCaptureCallback(new CameraCaptureSession.CaptureCallback(){
            @Override public void onCaptureCompleted(CameraCaptureSession session,CaptureRequest request,TotalCaptureResult result){
                survey.camera(result);Take a=take;if(a!=null)a.camera(result);
            }
        });
        Preview use=p.build();use.setSurfaceProvider(preview.getSurfaceProvider());
        ImageAnalysis images=new ImageAnalysis.Builder().setTargetResolution(new Size(640,360))
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build();
        images.setAnalyzer(analysis,this::onFrame);
        androidx.camera.core.Camera camera=two?
            provider.bindToLifecycle(this,CameraSelector.DEFAULT_BACK_CAMERA,use,video):
            provider.bindToLifecycle(this,CameraSelector.DEFAULT_BACK_CAMERA,use,video,images);
        cameraId=Camera2CameraInfo.from(camera.getCameraInfo()).getCameraId();
        cameraInfo=((CameraManager)getSystemService(CAMERA_SERVICE)).getCameraCharacteristics(cameraId);
        fallback=two;currentMode=name;ready=true;
        extra=two?"预览取样":"相机帧取样";
        camera.getCameraInfo().getCameraState().observe(this,st->{
            if(st.getError()!=null&&!stopping){
                if(recording!=null)end(false,"相机中断 "+st.getError().getCode());
                else {hint.setText("相机异常 "+st.getError().getCode()+"，可返回改用 720p 或自动帧率");enable(false);}
            }else if(st.getType()==CameraState.Type.OPEN&&!started&&!preparing&&!stopping)enable(true);
        });
        quality.setText(telemetry.cap+"  ·  "+extra);
        label.setText(free?"自由取景 · "+name:(goal.isEmpty()?(baseline.route==null?"首遍请从起点单向走至终点":"按首遍起点 → 终点判断左右"):goal)+"  ·  "+name);
        shutter.setText("开始录制");enable(true);
    }
    @SuppressWarnings("MissingPermission") void begin(){
        if(recording!=null||take!=null||!ready||stopping||preparing)return;
        if(road.getUsableSpace()<270L*1024*1024){ui.say("可用空间不足 270 MB，请先清理");return;}
        if(level>=4){ui.say("系统报告温度过高，请先降温");return;}
        if(!free&&!autoRestart&&!telemetry.sample(Take.now()).located()&&(confirmTime==0||Take.now()-confirmTime>5000000000L)){
            confirmTime=Take.now();hint.setText("定位不稳，5 秒内再点一次可仅按时间记录");return;
        }
        if(background)return;
        autoRestart=false;retryPending=false;encodedBytes=0;lastWrite=0;
        preparing=true;enable(false);marker.setEnabled(false);shutter.setText("正在启动");done.setText("结束");
        leaving=false;shouldPause=false;initial=null;approxBearing=Double.NaN;lastRead=0;lastResult=0;
        lastWarning="";candidate="";repeatWarning=0;reason="";observedMask=0;inactiveSince=0;startedRequest=Take.now();
        try {
            Take a=new Take(road,taskId,currentMode,fps,cameraInfo,cameraId,fallback);
            a.rotation=getWindowManager().getDefaultDisplay().getRotation();take=a;lastFenceFix=0;
            FileOutputOptions opts=new FileOutputOptions.Builder(a.video).build();
            recording=video.getOutput().prepareRecording(this,opts).start(ContextCompat.getMainExecutor(this),event->{
                if(event instanceof VideoRecordEvent.Start){
                    try{
                        a.begin();started=true;preparing=false;telemetry.take=a;
                        shutter.setText("等待编码");marker.setText(free?"标记画面":"标记路段");enable(false);
                        hint.setText(free?"确认视频写入前请保持稳定":"确认视频写入前请停留在起点");
                    }catch(Exception e){end(false,"时间记录写入失败");}
                }else if(event instanceof VideoRecordEvent.Status){
                    long bytes=event.getRecordingStats().getNumBytesRecorded();
                    if(bytes>encodedBytes&&!stopping){
                        lastWrite=Take.now();
                        if(encodedBytes==0){
                            shutter.setText("暂停封段");marker.setEnabled(true);enable(true);
                            hint.setText(free?"视频已写入，慢慢改变视角":"视频已开始写入，沿路慢走");
                        }
                        encodedBytes=bytes;
                    }
                }else if(event instanceof VideoRecordEvent.Finalize){
                    VideoRecordEvent.Finalize fin=(VideoRecordEvent.Finalize)event;
                    String error=fin.hasError()?"录制异常 "+fin.getError():"";
                    if(!error.isEmpty())reason=error;
                    if(fin.getError()==VideoRecordEvent.Finalize.ERROR_NO_VALID_DATA&&!stopping&&!compatible&&!background){
                        retryPending=true;shouldPause=true;
                    }
                    Log.i("RoadLens","Finalize "+fin.getError()+" "+currentMode+" fallback="+fallback+
                        " bytes="+fin.getRecordingStats().getNumBytesRecorded());
                    seal(a,fin.getCause()==null?"":fin.getCause().toString());
                }
            });
        }catch(Exception e){
            if(take!=null){reason="启动失败";seal(take,e.toString());}
            else {preparing=false;shutter.setText("重试");enable(true);}
            ui.say("录制启动异常 "+e.getMessage());
        }
    }
    void end(boolean pause,String why){
        if(stopping){if(!pause){leaving=true;retryPending=false;}return;}
        if(recording==null){finish();return;}
        stopping=true;shouldPause=pause;leaving=!pause;reason=why;
        enable(false);shutter.setText("正在保存");hint.setText("正在封装原片，请稍候");
        try{recording.stop();}catch(Exception e){Log.w("RoadLens","stop",e);}
    }
    void seal(Take a,String desc){
        started=false;preparing=false;stopping=true;telemetry.take=null;recording=null;take=null;enable(false);
        String message=reason.isEmpty()?"自动结束，请检查原片":reason;
        boolean reference=!free&&baseline.route==null;
        analysis.execute(()->{
            try{
                a.finish(message,desc,reference,step);
                Coverage revised=Archive.review(road,true).c;
                boolean readable=Archive.obj(new File(a.dir,"session.json")).optBoolean("readable");
                if(readable)try{surveyMap=SurveyMap.open(road,revised);}catch(Exception e){Log.w("RoadLens","map refresh",e);}
                runOnUiThread(()->{
                    if(isDestroyed())return;
                    mini.set(surveyMap);recorded=true;baseline=revised;setResult(RESULT_OK);stopping=false;
                    if(retryPending&&!readable&&!leaving&&!background&&!compatible){
                        // Keep the failed take, with no coverage credit. Retry once using two streams.
                        compatible=true;ready=false;retryPending=false;
                        try{
                            provider.unbindAll();fps=0;
                            try{bind("HD",true);}catch(Exception ex){provider.unbindAll();bind("SD",true);}
                            ui.say("上一段没有视频数据，已保留诊断。正在兼容模式重试，请返回起点。");
                            hint.setText("兼容模式重试 · 请重新拍摄刚才的片段");
                            autoRestart=true;begin();return;
                        }catch(Exception e){fail("兼容模式启动失败",e);return;}
                    }
                    if(!readable||message.contains("异常"))ui.say("录像需检查 · "+message);
                    if(leaving||!shouldPause){finish();return;}
                    shutter.setText("继续录制");done.setText("完成");enable(true);
                    hint.setText(readable?"上一段已保存，继续将追加新片段":"上一段无可读视频，已保留诊断，请重拍");quality.setText(revised.summary());
                });
            }catch(Exception e){
                Log.e("RoadLens","finalize",e);
                runOnUiThread(()->{ui.say("保存待复核，重新进入道路可扫描中断片段");finish();});
            }
        });
    }
    private void onFrame(ImageProxy image){
        try{
            Take a=take;long now=Take.now();
            if(a==null||a.started==0||a.closed||now-lastRead<samplePeriod*1000000L)return;
            lastRead=now;long stamp=image.getImageInfo().getTimestamp();
            if(a.realtime&&stamp>0&&stamp<a.started)return;
            Sample sample=telemetry.sample(now);
            if(a.realtime&&stamp>0&&Math.abs(now-stamp)>450000000L)sample.headingError=Double.NaN;
            sample.frameNs=stamp;sample.source="Y";
            Rect crop=image.getCropRect();ImageProxy.PlaneProxy plane=image.getPlanes()[0];
            ByteBuffer data=plane.getBuffer();int stride=plane.getRowStride(),step=plane.getPixelStride(),offset=data.position();
            int[] pixels=new int[Vision.W*Vision.H];
            for(int j=0;j<Vision.H;j++){
                int at=offset+(crop.top+j*crop.height()/Vision.H)*stride;
                for(int i=0;i<Vision.W;i++)pixels[j*Vision.W+i]=data.get(at+(crop.left+i*crop.width()/Vision.W)*step)&255;
            }
            analyze(a,pixels,sample,image.getImageInfo().getRotationDegrees());
        }catch(Exception e){Log.w("RoadLens","analysis",e);}
        finally{image.close();}
    }
    void previewSample(Take a,long t){
        if(copying||t-lastRead<Math.max(samplePeriod,650)*1000000L)return;
        lastRead=t;Bitmap previewImage=preview.getBitmap();if(previewImage==null)return;
        copying=true;Sample sample=telemetry.sample(t);sample.source="preview";
        analysis.execute(()->{
            try{
                boolean portrait=previewImage.getHeight()>previewImage.getWidth();
                Bitmap b=Bitmap.createScaledBitmap(previewImage,portrait?180:320,portrait?320:180,true);
                int[] rgb=new int[320*180],gray=new int[rgb.length];
                b.getPixels(rgb,0,b.getWidth(),0,0,b.getWidth(),b.getHeight());
                for(int y=0;y<180;y++)for(int x=0;x<320;x++){
                    int v=rgb[portrait?x*180+(179-y):y*320+x];
                    gray[y*320+x]=(77*((v>>16)&255)+150*((v>>8)&255)+29*(v&255))>>8;
                }
                if(b!=previewImage)b.recycle();analyze(a,gray,sample,portrait?-90:0);
            }catch(Exception e){Log.w("RoadLens","preview",e);}
            finally{previewImage.recycle();copying=false;}
        });
    }
    void analyze(Take a,int[] y,Sample s,int degrees){
        if(a.closed||s.ns<a.started)return;
        s.session=a.dir.getName();s.ms=(s.ns-a.started)/1000000;
        Vision.Result r=a.vision.measure(y,s.ms,s.turn,s.located()?s.fix.speed:Double.NaN);
        s.hash=Vision.fingerprint(y);s.linked=r.linked;s.repeat=r.repeat;s.issue=r.issue;s.motion=r.motion;
        a.thumb(y,s,degrees);
        long latency=(Take.now()-s.ns)/1000000;
        if(!free&&s.located()&&s.device!=null&&cameraInfo!=null){
            boolean vertical=a.rotation%2==0;
            int width=vertical?900:1600,height=vertical?1600:900;
            double f=survey.estimate(cameraInfo,width,height,a.rotation);
            String optics=WorldLens.row(s,a.rotation,f/width,f/height);
            if(optics!=null)a.line("optics",optics);
        }
        a.line("quality_samples",s.csv(r,latency));a.count++;a.latencyMax=Math.max(a.latencyMax,latency);
        lastResult=Take.now();
        runOnUiThread(()->{
            if(take!=a||!started||stopping)return;
            String match=r.candidates==0?"关联未知":("匹配 "+r.inliers+"/"+r.candidates+" 点");
            quality.setText(String.format(Locale.CHINA,"亮度 %.0f　细节 %.0f　%s　%s",r.mean,r.edge,match,
                Double.isFinite(s.turn)?Math.round(s.turn)+"°/s":"转速未知"));
            String warning=free&&r.repeat&&r.issue.isEmpty()?"画面重复，请缓慢改变视角":r.warning();
            if(warning.isEmpty())warning=guide(s);
            if(encodedBytes>0){
                if(surveyMap!=null&&surveyMap.corridor!=null)surveyMap.corridor.hit(s,true);
                suggest(warning);
            }
        });
    }
    String guide(Sample s){
        if(free)return "留住相邻画面的共同纹理，慢慢绕拍";
        if(surveyMap!=null&&surveyMap.corridor!=null){
            Corridor map=surveyMap.corridor;int panel=getIntent().getIntExtra("panel",-1);
            if(panel>=0&&panel<map.panels.size()&&map.reliable(s)){
                Corridor.Panel p=map.panels.get(panel);int band=getIntent().getIntExtra("band",0);
                if(map.hit(s,false)==panel*3+band)return "目标方向已对准，保持入镜并换位置";
                Campus.V v=map.map.point(s.fix.lat,s.fix.lon);
                if(p.section.dist(v)>15)return "距目标路段约 "+Math.round(p.section.dist(v))+" 米，请沿路靠近";
                double dx=(p.a.x+p.b.x)/2-v.x,dy=(p.a.y+p.b.y)/2-v.y;
                double turn=Route.wrap(Route.angle(dx,dy)-s.az+180)-180;
                if(Math.abs(turn)>12)return (turn<0?"向左转 ":"向右转 ")+Math.round(Math.abs(turn))+"° 对准虚拟目标";
                double pitch=Math.toDegrees(Math.atan2(map.height*(band+.5)/3-map.eye,Math.hypot(dx,dy)));
                return pitch>s.pitch?"稍抬镜头对准目标":"稍压低镜头对准目标";
            }
            return map.guide(s);
        }
        if(!s.located())return "位置不确定，可用「标记路段」留时间点";
        if(!s.headed())return "朝向不确定，请平视并远离磁干扰";
        if(district){
            if(!aim.advice.isEmpty())return aim.advice;
            if(mini.position!=null&&mini.data!=null&&mini.next<mini.data.plan.route.size()){
                Campus.V step=mini.data.plan.via.get(mini.next+1);
                if(mini.data.plan.route.get(mini.next).dist(mini.position)>12)return "请核对步道起点或调整计划";
                return "下一节点约 "+Math.round(mini.position.dist(step))+" 米 · 缓慢横移";
            }
            return "缓慢换角度，重点拍清门窗和墙角";
        }
        Route r=baseline.route;
        if(r==null){
            if(!Double.isFinite(approxBearing))return "首遍沿路单向走，避免原地转圈";
            long t=Take.now();
            if(inactiveSince==0)inactiveSince=t;
            observedMask|=1<<Route.sector(s.az,approxBearing);
            if(t-inactiveSince>7000000000L){
                int missing=baseline.mask&~observedMask;
                if(t-inactiveSince>12000000000L){inactiveSince=t;observedMask=0;}
                if(missing!=0)return "近期暂未见"+Route.DIR[Integer.numberOfTrailingZeros(missing)]+"方，首遍结束后复核";
            }
            return "首遍单向慢走，方向仅为暂估";
        }
        Route.Projection p=r.project(s.fix);
        if(p==null||p.ambiguous)return "道路归属不清，检查路口或定位";
        int current=Route.sector(s.az,p.bearing);
        if(wanted>=0){
            if(p.index<first||p.index>last)return "尚未靠近目标路段，按参考图核对位置";
            if(current!=wanted)return "参照原路正向，带入"+Route.DIR[wanted]+"方画面";
            return "方向已对准，请沿路换位置持续拍摄";
        }
        String next=baseline.walkHint(p.index,current);
        return next.isEmpty()?"沿路慢走，注意周围通行":next;
    }
    void suggest(String text){
        if(!text.equals(candidate)){candidate=text;repeatWarning=1;}else repeatWarning++;
        long now=Take.now();
        if(repeatWarning<2||now-lastTip<1500000000L||text.equals(lastWarning))return;
        lastTip=now;lastWarning=text;hint.setText(text);
        if(vibrate&&now-lastBuzz>9000000000L&&(text.contains("过快")||text.contains("过暗")||text.contains("模糊"))){
            Vibrator v=(Vibrator)getSystemService(VIBRATOR_SERVICE);
            if(v!=null&&v.hasVibrator())v.vibrate(VibrationEffect.createOneShot(75,VibrationEffect.DEFAULT_AMPLITUDE));
            lastBuzz=now;
        }
    }
    void checkFence(Sample s,long t){
        Fence fence=surveyMap==null?null:surveyMap.fence;
        if(free||fence==null){fenceHint.setVisibility(View.GONE);return;}
        watch.sample(fence,s.fix,t);
        if(!watch.event.isEmpty()){
            boolean entered="enter".equals(watch.event);
            transitionText=entered?"已进入采集范围":"已离开采集范围";
            transitionUntil=t+3000000000L;
            if(vibrate){
                Vibrator buzz=(Vibrator)getSystemService(VIBRATOR_SERVICE);
                if(buzz!=null&&buzz.hasVibrator())buzz.vibrate(VibrationEffect.createWaveform(
                    entered?new long[]{0,85}:new long[]{0,100,90,160},-1));
            }
        }
        fenceHint.setVisibility(View.VISIBLE);
        fenceHint.setTextColor(watch.current==Fence.State.IN&&watch.stable==Fence.State.IN?LIME:AMBER);
        fenceHint.setText(t<transitionUntil&&watch.current==watch.stable?transitionText+" · "+watch.status():watch.status());
        Take a=take;
        if(started&&!stopping&&a!=null&&s.located()&&s.fix.ns>lastFenceFix&&s.fix.ns>=a.started){
            lastFenceFix=s.fix.ns;
            a.line("fence_samples",t+","+s.fix.ns+","+watch.metres+","+watch.current+","+watch.stable+","+watch.event);
        }
    }
    private final Runnable tick=new Runnable(){
        public void run(){
            if(isDestroyed()||isFinishing())return;
            main.postDelayed(this,350);
            long t=Take.now();Sample s=telemetry.sample(t);
            mini.locate(s,started&&!stopping&&encodedBytes>0);
            checkFence(s,t);
            if(!free&&cameraInfo!=null&&survey!=null){
                int rotation=getWindowManager().getDefaultDisplay().getRotation(),w=preview.getWidth(),h=preview.getHeight();
                mini.viewCone(s,rotation,w,h,survey.estimate(cameraInfo,w,h,rotation));
            }
            if(ready){
                String focus=free?"自由取景 · 普通相机":mini.guidance();
                if(!free&&surveyMap!=null&&surveyMap.corridor!=null)focus="虚拟墙 · "+surveyMap.corridor.summary();
                label.setText((goal.isEmpty()?focus.isEmpty()?"现场采集":focus:goal+(focus.isEmpty()?"":" · "+focus))+"  ·  "+currentMode);
            }
            if(s.located()){
                if(initial==null)initial=s.fix;
                if(Double.isNaN(approxBearing)&&Route.distance(initial,s.fix)>Math.max(10,2*s.fix.accuracy))
                    approxBearing=Route.angle((s.fix.lon-initial.lon)*Math.cos(Math.toRadians(initial.lat)),s.fix.lat-initial.lat);
            }
            String dir="朝向未知";
            if(baseline!=null&&baseline.route!=null&&s.located()){
                Route.Projection p=baseline.route.project(s.fix);
                if(p!=null&&!p.ambiguous&&s.headed())dir="约 "+Math.round(p.s)+" m · "+Route.DIR[Route.sector(s.az,p.bearing)];
                else if(p==null||p.ambiguous)dir="路段未知";
            }else if(s.headed()){
                dir=Double.isFinite(approxBearing)?"暂估"+Route.DIR[Route.sector(s.az,approxBearing)]:"方位 "+Math.round(s.az)+"°";
            }
            if(Double.isFinite(s.relative)&&!s.headed())dir="相对"+Route.DIR[Route.sector(s.relative,0)];
            if(district&&s.headed())dir="方位 "+Math.round(s.az)+"°　俯仰 "+Math.round(s.pitch)+"°";
            String sp=s.located()&&Double.isFinite(s.fix.speed)?String.format(Locale.US,"%.1f m/s",s.fix.speed):"速度未知";
            status.setText(free?"普通取景 · 局部证据，未启用空间深度":dir+"　"+sp+"　"+telemetry.status(s));
            Take a=take;
            if(t-lastCheck>2000000000L){
                lastCheck=t;
                if(Build.VERSION.SDK_INT>=29)level=((PowerManager)getSystemService(POWER_SERVICE)).getCurrentThermalStatus();
                if(a!=null&&started){
                    analysis.execute(a::flush);
                    samplePeriod=level>=3?900:level>=2||a.latencyMax>470?550:350;
                    if(road.getUsableSpace()<170L*1024*1024)end(false,"存储空间不足，提前封段");
                    else if(level>=4)end(false,"系统高温，提前封段");
                    else if(!a.failure.isEmpty())end(false,"日志异常，提前封段");
                }
            }
            if(preparing&&!stopping&&t-startedRequest>12000000000L)end(false,"相机启动超时");
            if(a==null||!started||stopping){
                timer.setText((recorded?"已暂停 · ":"可用 ")+Archive.bytes(road.getUsableSpace()));return;
            }
            long seconds=(t-a.started)/1000000000L;
            if(encodedBytes==0){
                timer.setText("等待视频写入 · "+seconds+" 秒");
                if(t-a.started>5500000000L){
                    retryPending=!compatible;
                    end(retryPending,"未收到有效视频数据");return;
                }
            }else{
                timer.setText(String.format(Locale.CHINA,"● %02d:%02d  ·  %s  · %d%s",seconds/60,seconds%60,
                    Archive.bytes(encodedBytes),a.count,level>=2?"  降频":road.getUsableSpace()<600L*1024*1024?"  存储偏低":""));
                if(t-lastWrite>6000000000L){end(false,"视频写入停滞，请检查原片");return;}
            }
            if(fallback)try{previewSample(a,t);}catch(Exception e){quality.setText("预览取样异常");}
            if(t-Math.max(lastResult,a.started)>2500000000L){
                quality.setText("画质未知 · 未收到分析帧");hint.setText("请检查取景或降低分辨率，录像仍在保存");lastWarning="";
            }
        }
    };
    @Override protected void onStop(){
        background=true;retryPending=false;leaving=true;
        if(recording!=null)end(false,"应用进入后台，已请求封段");
        else if(!stopping&&!isFinishing())finish();
        super.onStop();
    }
    @Override protected void onDestroy(){
        main.removeCallbacksAndMessages(null);
        if(survey!=null)survey.close();
        if(telemetry!=null)telemetry.close();
        if(provider!=null)provider.unbindAll();
        io.shutdown();if(recording==null)analysis.shutdown();
        super.onDestroy();
    }
}
