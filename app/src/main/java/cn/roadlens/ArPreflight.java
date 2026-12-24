package cn.roadlens;

import android.app.Activity;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import com.google.ar.core.ArCoreApk;
import static cn.roadlens.Ui.*;

/** One foreground check at a time. Only an explicit start/retry can ask for installation. */
final class ArPreflight {
    static final String PKG="com.google.ar.core";
    final SpaceActivity screen;
    final Ui ui;
    final boolean inspect;
    final Handler main=new Handler(Looper.getMainLooper());
    boolean visible, waiting, serviceSettings, done, found, disabled;
    String version="未检测到", availability="尚未检查", stage="服务检查", error="";
    long began;
    long installedCode=-1;
    int minimumCode;
    static int sdkMinimum(Context c) {
        try {
            ApplicationInfo app=c.getPackageManager().getApplicationInfo(c.getPackageName(),PackageManager.GET_META_DATA);
            return app.metaData==null?0:app.metaData.getInt("com.google.ar.core.min_apk_version",0);
        }catch(PackageManager.NameNotFoundException|RuntimeException ex){return 0;}
    }
    String codes(){
        return "服务版本码 "+(installedCode>=0?String.valueOf(installedCode):"未知")+
            "  ·  最低要求 "+(minimumCode>0?String.valueOf(minimumCode):"未知");
    }
    TextView headline,explain;
    final Runnable again=this::poll;

    ArPreflight(SpaceActivity activity,boolean inspect,boolean waiting) {
        this.screen=activity;
        this.inspect=inspect;
        this.waiting=waiting;
        ui=activity.ui;
        minimumCode=sdkMinimum(screen);
    }
    void pause(){
        visible=false;
        main.removeCallbacks(again);
    }
    void resume(){
        visible=true;
        if(serviceSettings){
            serviceSettings=false;
            waiting=false;
            // A visit to Settings is not consent to open the installer again.
            start(true);
        }else if(!done)start(false);
    }
    boolean statusOnly;
    void start(boolean passive){
        if(!visible||screen.isFinishing()||screen.isDestroyed())return;
        main.removeCallbacks(again);
        statusOnly=inspect||passive;
        done=false;error="";stage="可用性检查";availability="等待中";
        began=SystemClock.elapsedRealtime();
        page(null);
        main.post(again);
    }
    void readPackage(){
        installedCode=-1;found=false;disabled=false;version="当前用户下未检测到";
        try{
            PackageInfo p=screen.getPackageManager().getPackageInfo(PKG,PackageManager.MATCH_DISABLED_COMPONENTS);
            installedCode=Build.VERSION.SDK_INT>=28?p.getLongVersionCode():p.versionCode;
            found=true;disabled=p.applicationInfo!=null&&!p.applicationInfo.enabled;
            version=(p.versionName==null?"已安装":p.versionName)+(disabled?" · 已停用":" · 已启用");
        }catch(PackageManager.NameNotFoundException ignored){}
        catch(RuntimeException blocked){version="系统未提供版本信息";}
    }
    void poll(){
        if(!visible||done||screen.isFinishing()||screen.isDestroyed())return;
        try{
            readPackage();
            if(disabled){show("DISABLED");return;}
            ArCoreApk api=ArCoreApk.getInstance();
            availability=api.checkAvailability(screen).name();
            ArCheck.Step step=ArCheck.next(availability,disabled,statusOnly,waiting,SystemClock.elapsedRealtime()-began);
            if(step==ArCheck.Step.WAIT){
                explain.setText(waiting?"正在确认软件商店的安装结果…":"正在检查设备兼容性，最多等 8 秒…");
                main.postDelayed(again,300);
                return;
            }
            if(step==ArCheck.Step.SHOW){show(availability);return;}
            boolean ask=step==ArCheck.Step.REQUEST;
            stage=ask?"安装与设备配置":"安装返回检查";
            ArCoreApk.InstallStatus result=api.requestInstall(screen,ask);
            if(result==ArCoreApk.InstallStatus.INSTALL_REQUESTED){
                waiting=true;
                explain.setText("等待系统完成安装或更新，完成后请回到沿途。");
                return;
            }
            waiting=false;
            stage="启动 AR 会话";
            if(screen.startSession())done=true;else show("NO_DEPTH");
        }catch(Exception|LinkageError failure){
            error=failure.getClass().getSimpleName();
            android.util.Log.w("Space","AR setup at "+stage+" failed: "+error);
            readPackage();
            show(ArCheck.reason(availability,error));
        }
    }
    void show(String reason){
        main.removeCallbacks(again);
        waiting=false;done=true;
        page(reason);
    }
    void external(boolean settings){
        Intent t=settings?new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:"+PKG)):
            new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id="+PKG));
        try{
            serviceSettings=true;
            screen.startActivity(t);
        }catch(RuntimeException e){
            serviceSettings=false;
            ui.say(settings?"请到系统的应用管理中查看 AR 服务":"请在手机自带软件商店搜索 Google Play Services for AR");
        }
    }
    String report(String reason){
        return "沿途 0.3.6 / Android "+Build.VERSION.RELEASE+" / "+Build.MODEL+
            "\nAR 服务 "+version+"\n"+codes()+"\nSDK 检测 "+availability+"\n检查阶段 "+stage+
            "\n结果 "+ArCheck.summary(reason,found)+(error.isEmpty()?"":"\n异常 "+error);
    }
    void page(String reason){
        ScrollView scroll=new ScrollView(screen);
        scroll.setBackgroundColor(PAPER);scroll.setFillViewport(true);
        LinearLayout box=ui.col();box.setPadding(ui.dp(18),ui.dp(20),ui.dp(18),ui.dp(18));scroll.addView(box);
        ui.add(box,ui.txt("沿途  /  引导 0.3.6",14,GREEN,true),8);
        ui.add(box,ui.txt("AR 服务检查",26,INK,true),12);
        LinearLayout card=ui.card(box);card.setBackground(ui.box(INK,19));
        boolean running=reason==null;
        headline=ui.txt(running?"正在连接 AR 服务":ArCheck.summary(reason,found),20,LIME,true);
        ui.add(card,headline,4);
        if(!running)ui.add(card,ui.txt("Google Play Services for AR\n"+version,14,0xffbcd6d1,false),12);
        if(!running)ui.add(card,ui.txt(codes(),12,0xffc7e0da,false),6);
        explain=ui.txt(running?"稍候，检查完成后会显示结果。":ArCheck.advice(reason,found),15,WHITE,false);
        ui.add(card,explain,12);
        if(!running){
            if(inspect&&"SUPPORTED_INSTALLED".equals(reason)){
                ui.add(card,ui.button("进入深度扫描",LIME,INK,()->{
                    screen.setResult(Activity.RESULT_OK);screen.finish();
                }),14);
            }
            ui.add(card,ui.button(!inspect&&statusOnly?"继续启动扫描":"重新检测",LIME,INK,()->{
                waiting=false;start(false);
            }),16);
            LinearLayout controls=ui.row();ui.add(box,controls,14);
            if(found)ui.flex(controls,ui.light("服务设置",()->external(true)));
            ui.flex(controls,ui.light("软件商店",()->external(false)));
            if(!error.isEmpty())ui.info(box,"未完成的步骤 · "+stage);
            String text=report(reason);
            ui.add(box,ui.light("复制诊断信息",()->{
                ClipboardManager manager=(ClipboardManager)screen.getSystemService(Context.CLIPBOARD_SERVICE);
                manager.setPrimaryClip(ClipData.newPlainText("AR 服务检查",text));
                if(Build.VERSION.SDK_INT<33)ui.say("已复制，可粘贴到反馈消息中");
            }),10);
            ui.info(box,"仅复制手机型号、系统版本、AR 服务版本和检查结果。不会自动上传。");
        }
        ui.info(box,"AR 服务没有独立操作界面，由沿途调用。请在这里检测，无需在商店中打开服务。");
        if(inspect){
            ui.info(box,"检测本身不打开相机，也不会自动安装服务。点「进入深度扫描」后才会新建项目。");
        }else{
            ui.add(box,ui.primary("改用普通取景",()->{screen.setResult(Activity.RESULT_FIRST_USER);screen.finish();}),16);
            ui.info(box,"保留录像、质量提示和选图，无法显示贴面白线。");
        }
        ui.add(box,ui.light("返回",screen::finish),12);
        ui.info(box,"ARCore 由 Google 提供。使用服务适用 Google 隐私政策。");
        ui.add(box,ui.light("查看 Google 隐私政策",()->{
            try{screen.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://policies.google.com/privacy")));}
            catch(RuntimeException e){ui.say("https://policies.google.com/privacy");}
        }),6);
        screen.setContentView(scroll);ui.inset(scroll);
    }
}
