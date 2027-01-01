package app.fnsquared.voice;
import android.content.Context;
import android.util.AttributeSet;
import android.widget.LinearLayout;

/** Leave surplus space before the microphone, not between the controls on the left. */
public final class Toolbar extends LinearLayout {
    public Toolbar(Context c,AttributeSet a){super(c,a);}
    private int dp(int d){return Math.round(d*getResources().getDisplayMetrics().density);}
    @Override protected void onMeasure(int spec,int height){
        int room=Math.max(0,MeasureSpec.getSize(spec)-dp(48));
        int icon=Math.min(dp(48),Math.min(room/6,Math.max(room/7,(room-2*dp(48))/4)));
        int key=Math.min(dp(66),(room-4*icon)/2);
        findViewById(R.id.giga).getLayoutParams().width=key;
        findViewById(R.id.tiny).getLayoutParams().width=key;
        findViewById(R.id.chat).getLayoutParams().width=icon;
        findViewById(R.id.updates).getLayoutParams().width=icon;
        findViewById(R.id.gain).getLayoutParams().width=icon;
        findViewById(R.id.settings).getLayoutParams().width=icon;
        super.onMeasure(spec,height);
    }
}
