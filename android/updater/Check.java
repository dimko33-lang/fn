package app.fnsquared.updater;
import android.app.Activity;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.*;
import android.view.Gravity;
import java.io.*;
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;
import java.security.MessageDigest;
import java.util.concurrent.*;
import org.json.JSONObject;

/** User-initiated checks only. No IME, microphone, shared UID, scheduler or analytics. */
public final class Check extends Activity {
    private static final String FEED="https://raw.githubusercontent.com/dimko33-lang/fn/main/updates/android.json";
    private static final String CERT="29521008daf3c90e38a59aab144413e11d6352b90cf03374337a54ed06e9f277";
    private static final ExecutorService JOBS=Executors.newSingleThreadExecutor();
    private TextView status;
    private Button action,alternative;
    private boolean settings,resumed,working;
    private Plan ready;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setGravity(Gravity.CENTER);
        int p=(int)(24*getResources().getDisplayMetrics().density);box.setPadding(p,p,p,p);
        status=new TextView(this);status.setTextSize(19);status.setGravity(Gravity.CENTER);box.addView(status);
        action=new Button(this);action.setAllCaps(false);box.addView(action);
        alternative=new Button(this);alternative.setAllCaps(false);box.addView(alternative);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.addView(box);setContentView(scroll);
        check();
    }
    private boolean alive(){return !isDestroyed()&&!isFinishing();}
    private void show(String text,String button,Runnable next){
        working=next==null;
        status.setText(text+"\n");action.setText(button);action.setEnabled(next!=null);
        action.setOnClickListener(next==null?null:v->next.run());alternative.setVisibility(android.view.View.GONE);
    }
    private static void download(String address,int limit,OutputStream output,String expected)throws Exception{
        HttpsURLConnection c=(HttpsURLConnection)new URL(address).openConnection();
        c.setConnectTimeout(15000);c.setReadTimeout(30000);c.setUseCaches(false);
        MessageDigest sha=MessageDigest.getInstance("SHA-256");int total=0;
        try(InputStream input=c.getInputStream()){
            if(c.getResponseCode()!=200 || !"https".equals(c.getURL().getProtocol()))throw new IOException();
            byte[] buf=new byte[65536];for(int n;(n=input.read(buf))!=-1;){
                total+=n;if(total>limit)throw new IOException();sha.update(buf,0,n);output.write(buf,0,n);
            }
            if(expected!=null&&(total!=limit||!expected.equals(Delta.hex(sha.digest()))))throw new IOException();
        }finally{c.disconnect();}
    }
    private static PackageInfo trusted(PackageInfo p,String pkg)throws Exception{
        if(p==null || !pkg.equals(p.packageName) || p.signingInfo==null)throw new IOException();
        Signature[] keys=p.signingInfo.getApkContentsSigners();
        if(keys.length!=1 || !CERT.equals(Delta.hex(MessageDigest.getInstance("SHA-256").digest(keys[0].toByteArray()))))throw new IOException();
        return p;
    }
    private PackageInfo installed(String pkg)throws Exception{return trusted(getPackageManager().getPackageInfo(pkg,PackageManager.GET_SIGNING_CERTIFICATES),pkg);}
    private void check(){
        ready=null;settings=false;show("Fn² · Проверяю обновления…","Проверка…",null);
        JOBS.execute(()->{try{
            PackageInfo app=installed(Plan.APP),helper=installed(Plan.SELF);
            ByteArrayOutputStream data=new ByteArrayOutputStream();download(FEED,65536,data,null);
            JSONObject feed=new JSONObject(data.toString("UTF-8"));
            Plan plan=Plan.next(feed,app.getLongVersionCode(),helper.getLongVersionCode(),false);
            if(plan==null)PackageFile.target(this).delete();
            runOnUiThread(()->{if(!alive())return;
                if(plan==null)show("Fn² "+app.versionName+" · Обновления "+helper.versionName+"\nВсё обновлено","Проверить ещё раз",this::check);
                else offer(plan,feed,app,helper);
            });
        }catch(Exception e){runOnUiThread(()->{if(alive())show("Не удалось проверить обновления. Проверьте сеть и установку Fn².","Повторить",this::check);});}});
    }
    private void offer(Plan plan,JSONObject feed,PackageInfo app,PackageInfo helper){
        String message=plan.title()+"  "+(plan.self()?helper:app).versionName+" → "+plan.version;
        if(plan.both)message+="\nЗатем обновите утилиту. Android попросит два подтверждения.";
        if(!plan.self()&&plan.patchSha==null)message+="\nПолная версия. Настройки сохранятся.";
        show(message,"Обновить · "+plan.amount(),()->apply(plan,feed,app,helper));
    }
    private void apply(Plan plan,JSONObject feed,PackageInfo app,PackageInfo helper){
        show("Загружаю и проверяю "+plan.title()+" "+plan.version+"…","Подождите…",null);
        JOBS.execute(()->{File tmp=new File(getCacheDir(),"building.apk");try{
            if(plan.patchSha!=null){
                ByteArrayOutputStream data=new ByteArrayOutputStream(plan.size);download(plan.url,plan.size,data,plan.patchSha);
                Delta.apply(new File(app.applicationInfo.publicSourceDir),new ByteArrayInputStream(data.toByteArray()),tmp,plan.sha);
            }else try(OutputStream out=new FileOutputStream(tmp)){download(plan.url,plan.size,out,plan.sha);}
            PackageInfo target=trusted(getPackageManager().getPackageArchiveInfo(tmp.getPath(),PackageManager.GET_SIGNING_CERTIFICATES),plan.pkg);
            if(target.getLongVersionCode()!=plan.to || !plan.version.equals(target.versionName) || installed(plan.pkg).getLongVersionCode()!=plan.from || !tmp.renameTo(PackageFile.target(this)))throw new IOException();
            runOnUiThread(()->{if(!alive())return;ready=plan;show(plan.title()+" "+plan.version+" · подпись проверена","Установить",this::install);if(resumed)install();});
        }catch(Exception e){runOnUiThread(()->{if(!alive())return;
            show("Не удалось загрузить или проверить обновление. Ничего не установлено.","Повторить",this::check);
            if(plan.patchSha!=null)try{
                Plan full=Plan.next(feed,app.getLongVersionCode(),helper.getLongVersionCode(),true);
                alternative.setText("Полная версия · "+full.amount());alternative.setVisibility(android.view.View.VISIBLE);
                alternative.setOnClickListener(v->offer(full,feed,app,helper));
            }catch(Exception ignored){}
        });}finally{tmp.delete();}});
    }
    private void install(){
        try{
            if(ready==null||!PackageFile.target(this).isFile()||installed(ready.pkg).getLongVersionCode()!=ready.from){check();return;}
            if(!getPackageManager().canRequestPackageInstalls()){
                settings=true;startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName())));return;
            }
            startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(PackageFile.URI,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        }catch(Exception e){settings=false;show("Система не открыла установщик. Проверьте настройки устройства.","Повторить",this::install);}
    }
    @Override protected void onNewIntent(Intent intent){super.onNewIntent(intent);if(!working&&!settings)check();}
    @Override protected void onPause(){resumed=false;super.onPause();}
    @Override protected void onResume(){
        super.onResume();resumed=true;if(ready==null)return;
        try{if(installed(ready.pkg).getLongVersionCode()!=ready.from){check();return;}}catch(Exception e){check();return;}
        if(settings){settings=false;if(getPackageManager().canRequestPackageInstalls())install();}
    }
}
