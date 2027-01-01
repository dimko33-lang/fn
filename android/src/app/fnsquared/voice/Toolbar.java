package app.fnsquared.voice;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

/** Passive mono strip. Driven only by the existing 100 ms microphone reads. */
public final class Toolbar extends View {
    private final Paint paint=new Paint();
    private final float dp=getResources().getDisplayMetrics().density;
    private int bars,marker;
    private long hold,limit;
    private boolean active,over;
    public Toolbar(Context c,AttributeSet a){super(c,a);}
    void reset(){
        active=over=false;bars=marker=0;limit=hold=0;invalidate();
    }
    void sample(int peak,long now){
        active=true;
        int next=MicInput.segments(peak);
        bars=Math.max(next,bars-4);
        if(next>=marker){marker=next;hold=now+450;}
        else if(now>hold)marker=Math.max(bars,marker-2);
        if(peak>=32767)limit=now+1000;
        over=now<limit;
        invalidate();
    }
    @Override protected void onDraw(Canvas c){
        if(!active)return;
        float end=getWidth(),width=Math.min(end,260*dp),step=width/40,mid=getHeight()/2f;
        for(int i=0;i<40;i++){
            float x=end-width+i*step;
            paint.setColor(i>=36?0xffef6962:i>=32?0xffdbad61:0xff68b99b);
            paint.setAlpha(i+1==marker?235:i<bars?185:38);
            c.drawRect(x,mid-3*dp,x+step*.78f,mid+3*dp,paint);
        }
        if(over){paint.setColor(0xffef6962);c.drawRect(end-width,mid+5*dp,end,mid+6*dp,paint);}
    }
}
