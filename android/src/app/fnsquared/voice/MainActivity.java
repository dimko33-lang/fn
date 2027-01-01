package app.fnsquared.voice;
import android.app.Activity;
import android.content.*;
import android.os.Bundle;
import android.provider.Settings;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import static android.Manifest.permission.RECORD_AUDIO;

public final class MainActivity extends Activity {
    private Button mic,enable;
    private Switch gain;
    private final SharedPreferences.OnSharedPreferenceChangeListener gainListener=(prefs,key)->{
        if(MicInput.KEY.equals(key))gain.setChecked(prefs.getBoolean(key,false));
    };
    private InputMethodManager manager;
    private LinearLayout box;
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private void label(String s,int size,int color){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);t.setPadding(0,dp(12),0,dp(12));box.addView(t);
    }
    private Button button(String text,View.OnClickListener action){
        Button b=new Button(this);b.setAllCaps(false);b.setText(text);b.setOnClickListener(action);b.setMinHeight(dp(58));box.addView(b);return b;
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);manager=getSystemService(InputMethodManager.class);
        ScrollView scroll=new ScrollView(this);box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(24),dp(16),dp(24),dp(24));scroll.addView(box);setContentView(scroll);
        scroll.setOnApplyWindowInsetsListener((v,i)->{v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());return i;});
        label("Fn²   /   Настройки",25,0xff97f0ce);
        button("Модели · Giga, Tiny, Dev, Multi",v->startActivity(new Intent(this,Models.class)));
        SharedPreferences prefs=getSharedPreferences("mode",0);
        gain=new Switch(this);gain.setText(R.string.gain_hint);gain.setTextSize(18);gain.setMinHeight(dp(54));
        gain.setChecked(prefs.getBoolean(MicInput.KEY,false));
        gain.setOnCheckedChangeListener((button,enabled)->{
            if(enabled!=prefs.getBoolean(MicInput.KEY,false))prefs.edit().putBoolean(MicInput.KEY,enabled).apply();
        });
        box.addView(gain);
        label("Волна с плюсом на клавиатуре включает то же усиление до +12 дБ. Голубой фон — включено. Усиливается и голос, и окружающий звук.",16,0xffc7cfdf);
        label("Клавиатура и голос",20,0xff97f0ce);
        label("Печатайте на русском и английском или нажмите на микрофон справа вверху для диктовки на русском. Цифры — над буквами, кавычки — на ?123. На обеих страницах знаков кнопка слева в третьем ряду меняет страницу, 1234 открывает цифровой блок. Удерживайте запятую для «ёлочек», тире и эмодзи. Удержите точку и отпустите для запятой или проведите пальцем к нужному знаку. Удерживайте е для ё, ь для ъ. Звук обрабатывается на устройстве, без интернета и записи в файл.",17,0xffe6edf7);
        mic=button("",v->{if(checkSelfPermission(RECORD_AUDIO)!=0)requestPermissions(new String[]{RECORD_AUDIO},1);});
        enable=button("",v->startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)));
        button("3   Выбрать Fn²",v->manager.showInputMethodPicker());
        button("Проверить обновления · установлена "+Links.version(this),v->Links.updates(this));
        label("Как изменить Fn²",20,0xff97f0ce);
        label("Нажмите облачко рядом с Tiny и расскажите Никите в Telegram, что вам неудобно в клавиатуре или диктовке. Например: «Хочу ставить скобки, не меняя раскладку». Так появилась панель знаков под точкой. Когда выйдет новая версия, нажмите круговую стрелку и попробуйте изменение.",16,0xffc7cfdf);
        label("Проверка",20,0xff97f0ce);
        EditText test=new EditText(this);test.setHint("Коснитесь здесь и нажмите на микрофон");test.setMinLines(3);test.setGravity(Gravity.TOP);test.setSaveEnabled(false);box.addView(test);
        label("Слева над буквами выберите Giga, Dev или Multi, справа от неё — Tiny. Настроить первую кнопку можно в разделе «Модели». Подсветка показывает активную модель. Модель готовится при открытии клавиатуры. Можно сразу нажать микрофон. Голубой круг с квадратом — подготовка, оранжевый — говорите. Текст появится у курсора. Для остановки нажмите квадрат. Сменить клавиатуру можно системной кнопкой внизу экрана.\n\nРазрешение микрофона нужно только для диктовки. Если Android больше не спрашивает, откройте настройки приложения.",16,0xffc7cfdf);
        if(android.os.Build.VERSION.SDK_INT>=30)button("Почему закрывалась Fn²?",v->showExits());
        button("Настройки приложения",v->startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:"+getPackageName()))));
        button("Поговорить с Никитой…",v->Links.chat(this));
        label("Fn²  "+Links.version(this)+"  ·  GigaAM v4 + TinyASR  ·  ARM64",13,0xff97f0ce);refresh();
    }
    @android.annotation.TargetApi(30)
    private void showExits(){
        StringBuilder report=new StringBuilder();
        try{
            android.app.ActivityManager am=getSystemService(android.app.ActivityManager.class);
            for(android.app.ApplicationExitInfo info:am.getHistoricalProcessExitReasons(getPackageName(),0,16)){
                String why;
                switch(info.getReason()){
                    case android.app.ApplicationExitInfo.REASON_ANR:why="приложение не отвечало";break;
                    case android.app.ApplicationExitInfo.REASON_CRASH:why="сбой приложения";break;
                    case android.app.ApplicationExitInfo.REASON_CRASH_NATIVE:why="сбой нативного кода";break;
                    case android.app.ApplicationExitInfo.REASON_LOW_MEMORY:why="устройству не хватило памяти";break;
                    // Android 17.0/17.1 use OTHER + a marker. API 37.2 has a dedicated reason.
                    case android.app.ApplicationExitInfo.REASON_OTHER:
                        String description=info.getDescription();
                        if(description==null || !description.contains("MemoryLimiter:AnonSwap"))continue;
                        why="Fn² превысила лимит памяти приложения";break;
                    case 17: // REASON_MEMORY_LIMITER, not defined in the base API 37 SDK
                        if(android.os.Build.VERSION.SDK_INT<37)continue;
                        why="Fn² превысила лимит памяти приложения";break;
                    case android.app.ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE:why="превышен лимит ресурсов";break;
                    case android.app.ApplicationExitInfo.REASON_SIGNALED:why="остановка по сигналу "+info.getStatus();break;
                    default:continue;
                }
                report.append(android.text.format.DateFormat.format("dd.MM HH:mm",info.getTimestamp())).append(" · ").append(why).append('\n');
            }
            if(report.length()==0)report.append("В последних записях Android нет сведений о сбоях Fn².");
        }catch(RuntimeException unavailable){report.append("Android не предоставил сведения.");}
        new android.app.AlertDialog.Builder(this).setTitle("Завершения Fn² по данным Android")
            .setMessage(report+"\nВключая предыдущие версии. Ничего не отправляется.").setPositiveButton("Закрыть",null).show();
    }
    private void refresh(){
        mic.setText(checkSelfPermission(RECORD_AUDIO)==0?"✓   Микрофон разрешён":"1   Разрешить микрофон");
        boolean enabled=false;
        for(android.view.inputmethod.InputMethodInfo info:manager.getEnabledInputMethodList()) if(getPackageName().equals(info.getPackageName())) enabled=true;
        enable.setText(enabled?"✓   Fn² включена · настройки":"2   Включить Fn² в списке клавиатур");
    }
    @Override protected void onStart(){
        super.onStart();SharedPreferences prefs=getSharedPreferences("mode",0);
        prefs.registerOnSharedPreferenceChangeListener(gainListener);
        gain.setChecked(prefs.getBoolean(MicInput.KEY,false));
    }
    @Override protected void onStop(){
        getSharedPreferences("mode",0).unregisterOnSharedPreferenceChangeListener(gainListener);
        super.onStop();
    }
    @Override public void onResume(){super.onResume();refresh();}
    @Override public void onRequestPermissionsResult(int code,String[] p,int[] result){super.onRequestPermissionsResult(code,p,result);refresh();}
}
