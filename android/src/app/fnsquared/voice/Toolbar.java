package app.fnsquared.voice;
import android.content.Context;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.widget.*;

/** Compute from the actual IME width, including split-screen and floating keyboards. */
public final class Toolbar extends LinearLayout {
    public Toolbar(Context c,AttributeSet a){super(c,a);}
    private int dp(int d){return Math.round(d*getResources().getDisplayMetrics().density);}
    private void label(Button b,String text,int size,int width){
        if(!text.contentEquals(b.getText()))b.setText(text);
        b.setTextSize(TypedValue.COMPLEX_UNIT_DIP,size);
        b.getLayoutParams().width=width;
    }
    @Override protected void onMeasure(int spec,int height){
        int width=MeasureSpec.getSize(spec);
        int mic=dp(48),key=Math.min(dp(66),Math.max(0,(width-mic-2*dp(48))/2));
        if(width<5*dp(48))key=Math.max(0,(width-mic)/4);
        findViewById(R.id.giga).getLayoutParams().width=key;
        findViewById(R.id.tiny).getLayoutParams().width=key;
        int room=width-2*key-mic;
        boolean full=room>=dp(246),name=room>=dp(148);
        int chat=name?dp(96):Math.min(dp(48),Math.max(0,room/2));
        label(findViewById(R.id.squirrel),name?"🐿️ Никита":"🐿️",name?15:22,chat);
        label(findViewById(R.id.updates),full?"↻ Обновления":"↻",full?15:26,full?dp(142):Math.min(dp(48),Math.max(0,room-chat)));
        super.onMeasure(spec,height);
    }
}
