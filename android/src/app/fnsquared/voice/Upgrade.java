package app.fnsquared.voice;

import android.app.Activity;
import android.os.Bundle;
import android.widget.*;

/** One-time handoff: helpers 1.0 and 1.1 cannot update themselves. */
public final class Upgrade extends Activity {
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        boolean old=Links.helperBuild(this)>0;
        setTitle("Fn² Обновления · 1.2");
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
        int pad=(int)(20*getResources().getDisplayMetrics().density);box.setPadding(pad,pad,pad,pad);
        TextView info=new TextView(this);info.setTextSize(17);
        info.setText("Один раз откройте скачанный fn-updater.apk и подтвердите установку. Затем кнопка обновлений будет проверять и клавиатуру, и утилиту. Клавиатуру скачивать заново не нужно.");box.addView(info);
        Button update=new Button(this);update.setAllCaps(false);update.setText(old?"Обновить утилиту":"Скачать утилиту");
        update.setOnClickListener(v->{Links.open(this,Links.APK);finish();});box.addView(update);
        if(old){
            Button skip=new Button(this);skip.setAllCaps(false);skip.setText("Проверить только клавиатуру");
            skip.setOnClickListener(v->{Links.launchHelper(this);finish();});box.addView(skip);
        }
        setContentView(box);
    }
}
