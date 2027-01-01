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
        label("Fn²   /   Клавиатура и голос",25,0xff97f0ce);
        label("Печатайте на русском и английском или нажмите на микрофон справа вверху для диктовки на русском. Цифры — над буквами, кавычки — на ?123. На обеих страницах знаков кнопка слева в третьем ряду меняет страницу, 1234 открывает цифровой блок. Удерживайте запятую для «ёлочек», тире и эмодзи. Удержите точку и отпустите для запятой или проведите пальцем к нужному знаку. Удерживайте е для ё, ь для ъ. Звук обрабатывается на устройстве, без интернета и записи в файл.",17,0xffe6edf7);
        mic=button("",v->{if(checkSelfPermission(RECORD_AUDIO)!=0)requestPermissions(new String[]{RECORD_AUDIO},1);});
        enable=button("",v->startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)));
        button("3   Выбрать Fn²",v->manager.showInputMethodPicker());
        button("Проверить обновления · установлена "+Links.version(this),v->Links.updates(this));
        label("Как изменить Fn²",20,0xff97f0ce);
        label("Нажмите облачко рядом с Tiny и расскажите Никите в Telegram, что вам неудобно в клавиатуре или диктовке. Например: «Хочу ставить скобки, не меняя раскладку». Так появилась панель знаков под точкой. Когда выйдет новая версия, нажмите круговую стрелку и попробуйте изменение.",16,0xffc7cfdf);
        label("Проверка",20,0xff97f0ce);
        EditText test=new EditText(this);test.setHint("Коснитесь здесь и нажмите на микрофон");test.setMinLines(3);test.setGravity(Gravity.TOP);test.setSaveEnabled(false);box.addView(test);
        label("Слева над буквами выберите Giga или Tiny. Подсветка показывает активную модель. Дождитесь загрузки, нажмите микрофон и говорите, когда появится оранжевый круг с квадратом. Текст появится у курсора. Для остановки нажмите квадрат. Сменить клавиатуру можно системной кнопкой внизу экрана.\n\nРазрешение микрофона нужно только для диктовки. Если Android больше не спрашивает, откройте настройки приложения.",16,0xffc7cfdf);
        button("Настройки приложения",v->startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:"+getPackageName()))));
        button("Поговорить с Никитой…",v->Links.chat(this));
        label("Fn²  "+Links.version(this)+"  ·  GigaAM v4 + TinyASR  ·  ARM64",13,0xff97f0ce);refresh();
    }
    private void refresh(){
        mic.setText(checkSelfPermission(RECORD_AUDIO)==0?"✓   Микрофон разрешён":"1   Разрешить микрофон");
        boolean enabled=false;
        for(android.view.inputmethod.InputMethodInfo info:manager.getEnabledInputMethodList()) if(getPackageName().equals(info.getPackageName())) enabled=true;
        enable.setText(enabled?"✓   Fn² включена · настройки":"2   Включить Fn² в списке клавиатур");
    }
    @Override public void onResume(){super.onResume();refresh();}
    @Override public void onRequestPermissionsResult(int code,String[] p,int[] result){super.onRequestPermissionsResult(code,p,result);refresh();}
}
