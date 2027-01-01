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

/** Optional foreground updater. No IME, microphone, shared UID, background scheduler or analytics. */
public final class Check extends Activity {
    private static final String APP="app.fnsquared.voice", REPO="https://github.com/dimko33-lang/fn/";
    private static final String FEED="https://raw.githubusercontent.com/dimko33-lang/fn/main/updates/android.json";
    private static final String CERT="29521008daf3c90e38a59aab144413e11d6352b90cf03374337a54ed06e9f277";
    private static final ExecutorService JOBS=Executors.newSingleThreadExecutor();
    private TextView status;
    private Button action;
    private boolean settings;
    private long ready;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setGravity(Gravity.CENTER);
        int p=(int)(24*getResources().getDisplayMetrics().density);box.setPadding(p,p,p,p);
        status=new TextView(this);status.setTextSize(19);status.setGravity(Gravity.CENTER);box.addView(status);
        action=new Button(this);action.setAllCaps(false);box.addView(action);
        Button full=new Button(this);full.setText("Полная версия на GitHub");full.setAllCaps(false);box.addView(full);
        full.setOnClickListener(v->{try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(REPO+"blob/main/android/README.md")));}catch(ActivityNotFoundException e){Toast.makeText(this,"Нет браузера",Toast.LENGTH_SHORT).show();}});
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.addView(box);setContentView(scroll);
        check();
    }
    private void show(String text,String button,Runnable next){
        runOnUiThread(()->{if(isDestroyed()||isFinishing())return;
            status.setText(text+"\n");action.setText(button);action.setEnabled(next!=null);
            action.setOnClickListener(next==null?null:v->next.run());});
    }
    private static byte[] download(String address,int limit)throws Exception{
        HttpsURLConnection c=(HttpsURLConnection)new URL(address).openConnection();
        c.setConnectTimeout(15000);c.setReadTimeout(30000);c.setUseCaches(false);
        try(InputStream input=c.getInputStream();ByteArrayOutputStream data=new ByteArrayOutputStream()){
            if(c.getResponseCode()!=200 || !"https".equals(c.getURL().getProtocol()))throw new IOException();
            byte[] buf=new byte[16384];for(int n;(n=input.read(buf))!=-1;){if(data.size()+n>limit)throw new IOException();data.write(buf,0,n);}return data.toByteArray();
        }finally{c.disconnect();}
    }
    private static PackageInfo trusted(PackageInfo p)throws Exception{
        if(p==null || !APP.equals(p.packageName) || p.signingInfo==null)throw new IOException();
        Signature[] keys=p.signingInfo.getApkContentsSigners();
        if(keys.length!=1 || !CERT.equals(Delta.hex(MessageDigest.getInstance("SHA-256").digest(keys[0].toByteArray()))))throw new IOException();
        return p;
    }
    private PackageInfo installed()throws Exception{return trusted(getPackageManager().getPackageInfo(APP,PackageManager.GET_SIGNING_CERTIFICATES));}
    private void check(){
        ready=0;show("Fn² · Проверяю версию…","Проверка…",null);
        JOBS.execute(()->{try{
            PackageInfo p=installed();long from=p.getLongVersionCode();
            JSONObject feed=new JSONObject(new String(download(FEED,65536),"UTF-8"));
            long to=feed.getLong("build");String version=feed.getString("version"),tag=feed.getString("tag");
            if(!version.matches("[0-9]+\\.[0-9]+\\.[0-9]+") || !tag.equals("android-v"+version+"-alpha."+to))throw new IOException();
            if(to<=from){PackageFile.target(this).delete();show("Fn² "+p.versionName+" · установлена актуальная версия","Проверить ещё раз",this::check);return;}
            JSONObject patch=feed.getJSONObject("patches").optJSONObject(String.valueOf(from));
            if(patch==null){show("Для перехода с "+p.versionName+" на "+version+" нужен полный APK.","Проверить ещё раз",this::check);return;}
            int size=patch.getInt("size");if(size<1||size>16*1024*1024)throw new IOException();
            String hash=patch.getString("sha256"),result=feed.getString("sha256");
            String url=REPO+"releases/download/"+tag+"/fn-"+from+"-"+to+".fnd";
            show("Fn²  "+p.versionName+" → "+version+"\nМодели останутся на устройстве. Для сборки APK нужно около 250 МБ свободного места.","Загрузить изменения · "+((size+1023)/1024)+" КБ",()->apply(p,to,url,size,hash,result));
        }catch(PackageManager.NameNotFoundException e){show("Сначала установите клавиатуру Fn².","Проверить ещё раз",this::check);}
         catch(Exception e){show("Не удалось проверить версию. Проверьте сеть и установку Fn².","Повторить",this::check);}});
    }
    private void apply(PackageInfo p,long to,String url,int size,String hash,String result){
        show("Собираю и проверяю обновление…","Подождите…",null);
        JOBS.execute(()->{File tmp=new File(getCacheDir(),"building.apk");try{
            byte[] data=download(url,size);
            if(data.length!=size || !hash.equals(Delta.hex(MessageDigest.getInstance("SHA-256").digest(data))))throw new IOException();
            Delta.apply(new File(p.applicationInfo.publicSourceDir),new ByteArrayInputStream(data),tmp,result);
            PackageInfo target=trusted(getPackageManager().getPackageArchiveInfo(tmp.getPath(),PackageManager.GET_SIGNING_CERTIFICATES));
            if(target.getLongVersionCode()!=to || installed().getLongVersionCode()!=p.getLongVersionCode() || !tmp.renameTo(PackageFile.target(this)))throw new IOException();
            runOnUiThread(()->{if(isDestroyed()||isFinishing())return;ready=to;show("Подпись Fn² "+target.versionName+" проверена. Завершите диктовку перед установкой.","Установить",this::install);});
        }catch(Exception e){show("Не удалось собрать или проверить APK. Клавиатура не изменена. Повторите или скачайте полную версию.","Повторить",this::check);}finally{tmp.delete();}});
    }
    private void install(){
        try{
            if(!getPackageManager().canRequestPackageInstalls()){
                settings=true;startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName())));return;
            }
            startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(PackageFile.URI,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        }catch(RuntimeException e){settings=false;show("Система не открыла установщик. Проверьте настройки устройства.","Повторить",this::install);}
    }
    @Override protected void onResume(){
        super.onResume();if(ready==0)return;
        try{if(installed().getLongVersionCode()>=ready){check();return;}}catch(Exception e){check();return;}
        if(settings){settings=false;if(getPackageManager().canRequestPackageInstalls())install();}
    }
}
