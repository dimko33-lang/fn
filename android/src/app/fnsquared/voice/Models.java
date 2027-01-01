package app.fnsquared.voice;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.*;
import android.widget.*;
import java.io.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Model selection only. Downloads come through the signed companion, never through an IME socket. */
public final class Models extends Activity {
    static final String PRIMARY="gigaVariant";
    private static final String HELPER="app.fnsquared.updater";
    private static final Uri SOURCE=Uri.parse("content://app.fnsquared.updater.models/"+MultiPack.ID);
    private static final AtomicBoolean loading=new AtomicBoolean();
    private static volatile int progress;
    private static volatile String status="";
    private final Handler ui=new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private LinearLayout box;
    private Button giga,dev,tiny,multi,remove;
    private TextView message;
    private int dp(int v){return Math.round(v*getResources().getDisplayMetrics().density);}
    private TextView text(String s,int size){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(0xffe6edf7);t.setPadding(0,dp(8),0,dp(12));box.addView(t);return t;
    }
    private Button button(String name,Runnable action){
        Button b=new Button(this);b.setText(name);b.setMinHeight(dp(54));b.setAllCaps(false);b.setOnClickListener(v->action.run());box.addView(b);return b;
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);prefs=getSharedPreferences("mode",0);
        ScrollView scroll=new ScrollView(this);box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20),dp(12),dp(20),dp(20));scroll.addView(box);setContentView(scroll);
        scroll.setOnApplyWindowInsetsListener((v,i)->{v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());return i;});
        text("Fn²   /   Модели",25);
        text("Выберите модель здесь. Её название появится рядом с шестерёнкой при следующем открытии клавиатуры.",16);
        giga=button("",()->choose("Giga"));text("Обычная диктовка на русском и английском.",15);
        dev=button("",()->choose("Dev"));text("Для ИТ-терминов в русской речи: GitHub, Python, MacBook. Встроенное дополнение alesha-pro, ONNX: Valeriy-P. Не изменяет обычную Giga.",15);
        tiny=button("",()->choose("Tiny"));text("Лёгкая модель Telegram. В Fn² настроена на русский язык.",15);
        multi=button("",()->{if(MultiPack.installed(getNoBackupFilesDir()))choose("Multi");else download();});
        text("GigaAM Multilingual v2 · 21 язык с автоопределением, включая русский. Требует больше памяти. После загрузки работает без интернета.",15);
        message=text("",16);
        remove=button("Удалить Multi · 802 МБ",()->new AlertDialog.Builder(this).setMessage("Удалить скачанную модель Multi?").setNegativeButton("Отмена",null).setPositiveButton("Удалить",(d,w)->{
            if(loading.get() || "Multi".equals(prefs.getString(PRIMARY,"Giga")))return;
            try{MultiPack.clean(new File(getNoBackupFilesDir(),MultiPack.ID));status="Multi удалена.";}catch(IOException e){status="Не удалось удалить Multi.";}refresh();
        }).show());
    }
    static String variant(Context c){
        String v=c.getSharedPreferences("mode",0).getString(PRIMARY,"Giga");
        if("Multi".equals(v) && MultiPack.installed(c.getNoBackupFilesDir()))return v;
        return "Dev".equals(v)?v:"Giga";
    }
    private void choose(String model){
        select(this,model);status="Выбрано: "+model;refresh();
    }
    static void select(Context context,String model){
        boolean useGiga=!model.equals("Tiny");
        SharedPreferences.Editor edit=context.getSharedPreferences("mode",0).edit().putBoolean("giga",useGiga);
        if(useGiga)edit.putString(PRIMARY,model);
        edit.apply();
        if(ModelPool.mode(context)==Retention.ALWAYS)ModelPool.pin(context);
    }
    private void refresh(){
        ui.removeCallbacks(tick);
        boolean installed=MultiPack.installed(getNoBackupFilesDir()),running=loading.get();
        String active=prefs.getBoolean("giga",false)?variant(this):"Tiny";
        giga.setText((active.equals("Giga")?"✓  ":"")+"GigaAM v4");dev.setText((active.equals("Dev")?"✓  ":"")+"GigaAM Dev · ИТ");
        tiny.setText((active.equals("Tiny")?"✓  ":"")+"TinyASR");
        multi.setEnabled(!running);
        multi.setText(running?"Загружаю Multi · "+progress+"%":installed?(active.equals("Multi")?"✓  ":"")+"GigaAM Multi · 21 язык":"Скачать Multi · 802 МБ");
        boolean pinned=installed && variant(this).equals("Multi");
        remove.setVisibility(installed&&!running&&!pinned?android.view.View.VISIBLE:android.view.View.GONE);
        message.setText(running?"Оставьте экран открытым до завершения проверки.":status+(pinned?"\nЧтобы удалить Multi, сначала выберите Giga или Dev.":""));
        if(running)ui.postDelayed(tick,400);
    }
    private final Runnable tick=this::refresh;
    @Override protected void onResume(){super.onResume();refresh();}
    @Override protected void onPause(){ui.removeCallbacks(tick);super.onPause();}
    private boolean companion(){
        PackageManager pm=getPackageManager();ProviderInfo p=pm.resolveContentProvider(SOURCE.getAuthority(),0);
        return p!=null && HELPER.equals(p.packageName) && pm.checkSignatures(getPackageName(),HELPER)==PackageManager.SIGNATURE_MATCH;
    }
    private void download(){
        if(!companion()){
            new AlertDialog.Builder(this).setMessage("Клавиатура не имеет доступа в интернет. Установите «Fn² Обновления» 1.2 или новее поверх прежней версии и вернитесь сюда.")
                .setPositiveButton("Скачать утилиту",(d,w)->Links.open(this,Links.APK))
                .setNegativeButton("Отмена",null).show();return;
        }
        new AlertDialog.Builder(this).setMessage("Скачать 802 МБ с Hugging Face? Потоковая версия ONNX от Tdhdcd. Понадобится около 850 МБ свободного места.")
            .setPositiveButton("Скачать",(d,w)->startDownload()).setNegativeButton("Отмена",null).show();
    }
    private void startDownload(){
        if(!loading.compareAndSet(false,true))return;
        progress=0;refresh();Context app=getApplicationContext();
        new Thread(()->{
            File root=app.getNoBackupFilesDir();
            try(InputStream manifest=app.getAssets().open("dev/multi.json")){
                MultiPack pack=new MultiPack(manifest);
                MultiPack.clean(new File(root,MultiPack.ID+".part"));
                if(root.getUsableSpace()<834000000)throw new IOException();
                try(InputStream in=app.getContentResolver().openInputStream(SOURCE)){
                    if(in==null)throw new IOException();
                    pack.install(root,in,n->progress=n);
                }
                status="Модель проверена. Коснитесь Multi, чтобы выбрать её.";
            }catch(Exception e){status="Не удалось загрузить Multi. Проверьте сеть и свободное место.";}
            finally{loading.set(false);}
        },"FnModel").start();
    }
}
