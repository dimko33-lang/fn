package app.fnsquared.voice;

import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.drawable.*;
import android.os.Build;
import android.view.*;
import android.widget.*;

/** Part of the keyboard itself, not another window or activity. */
final class QuickPanel extends ScrollView {
    private final LinearLayout body;
    private final TextView status;
    private final String version;
    private int launch;

    QuickPanel(Context c,String active,Runnable onSelected,Runnable onClose){
        super(c);
        setFillViewport(true);
        body=new LinearLayout(c);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setGravity(Gravity.CENTER_VERTICAL);
        body.setPadding(dp(6),0,dp(6),dp(4));
        addView(body,new LayoutParams(-1,-2));
        LinearLayout models=row();
        for(String name:new String[]{"Giga","Dev","Tiny","Multi"}){
            if(name.equals("Multi") && !MultiPack.installed(c.getNoBackupFilesDir()))continue;
            Button b=button(models,name,name.equals(active),()->{
                Models.select(c,name);
                onSelected.run();
            });
            b.setSelected(name.equals(active));
        }
        SharedPreferences prefs=c.getSharedPreferences("mode",0);
        Switch gain=new Switch(c);
        gain.setText(R.string.gain_hint);gain.setTextSize(15);gain.setTextColor(0xfff0eff4);
        gain.setChecked(prefs.getBoolean(MicInput.KEY,true));
        gain.setOnCheckedChangeListener((v,checked)->prefs.edit().putBoolean(MicInput.KEY,checked).apply());
        gain.setThumbTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked},{}},new int[]{0xffa4e2cb,0xffb4b4be}));
        gain.setTrackTintList(ColorStateList.valueOf(0xff565963));
        gain.setPadding(dp(12),0,dp(12),0);gain.setMinHeight(dp(48));
        body.addView(gain,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout actions=row();
        button(actions,"Обновления",false,()->open(()->Links.updates(c)));
        button(actions,"Чат",false,()->open(()->Links.chat(c)));
        LinearLayout footer=row();
        button(footer,"Все настройки",false,()->open(()->c.startActivity(new Intent(c,MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP))));
        button(footer,"К клавишам",false,onClose).setTextColor(0xffb5caff);
        version="Fn²  "+Links.version(c)+"   ·   Android "+Build.VERSION.RELEASE+"   ·   API "+Build.VERSION.SDK_INT;
        status=new TextView(c);status.setGravity(Gravity.CENTER);status.setTextSize(12);
        status.setTextColor(0xffb4b4be);status.setPadding(dp(4),dp(6),dp(4),dp(4));
        status.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setText(version);body.addView(status,new LinearLayout.LayoutParams(-1,-2));
    }
    private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
    private LinearLayout row(){
        LinearLayout row=new LinearLayout(getContext());
        row.setBaselineAligned(false);body.addView(row,new LinearLayout.LayoutParams(-1,-2));return row;
    }
    private Button button(LinearLayout row,String label,boolean active,Runnable action){
        Button b=new Button(getContext());b.setAllCaps(false);b.setText(label);b.setTextSize(14);
        b.setMinWidth(0);b.setMinimumWidth(0);b.setMinHeight(dp(48));b.setPadding(dp(4),dp(6),dp(4),dp(6));
        GradientDrawable cap=new GradientDrawable();cap.setCornerRadius(dp(14));
        cap.setColor(active?0xffb5caff:0xff3b3c44);
        b.setBackground(new InsetDrawable(new RippleDrawable(ColorStateList.valueOf(0x33ffffff),cap,null),dp(3)));
        b.setTextColor(active?0xff112443:0xffeeedf4);b.setStateListAnimator(null);
        b.setOnClickListener(v->action.run());row.addView(b,new LinearLayout.LayoutParams(0,-2,1));return b;
    }
    private void open(Runnable action){
        int id=++launch;
        status.setText(version);
        try{action.run();}
        catch(ActivityNotFoundException|SecurityException ex){fallback();return;}
        // Some ROMs silently ignore a launch from the IME. Don't claim a denial
        // merely because we haven't received a lifecycle callback.
        postDelayed(()->{if(id==launch && isAttachedToWindow() && isShown())fallback();},1200);
    }
    private void fallback(){
        status.setText("Окно не открылось? Откройте Fn² из списка приложений.\n"+version);
        post(()->fullScroll(FOCUS_DOWN));
    }
}
