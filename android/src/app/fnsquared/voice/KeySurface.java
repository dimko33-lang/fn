package app.fnsquared.voice;

import android.content.Context;
import android.graphics.*;
import android.inputmethodservice.Keyboard;
import android.inputmethodservice.KeyboardView;
import android.util.AttributeSet;
import android.view.MotionEvent;

/** AOSP manages touch, accessibility and repeat. Draw the caps inside their full hit targets. */
public final class KeySurface extends KeyboardView {
    private final Paint ink=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect=new RectF();
    private final Path path=new Path();
    private final float d;
    private final boolean tablet;
    private Typing typing;
    private final Punctuation marks=new Punctuation();
    private boolean captureMarks;
    public KeySurface(Context c,AttributeSet attrs){
        super(c,attrs);d=getResources().getDisplayMetrics().density;
        tablet=getResources().getConfiguration().smallestScreenWidthDp>=600;
        ink.setTextAlign(Paint.Align.CENTER);ink.setStrokeJoin(Paint.Join.ROUND);ink.setStrokeCap(Paint.Cap.ROUND);
    }
    void attach(Typing t){typing=t;}
    @Override protected boolean onLongPress(Keyboard.Key k){
        int code=k.codes[0];
        if(code=='.'){
            marks.show(getWidth(),d,k.x,k.y,k.width,k.height);
            if(!marks.visible())return false;
            captureMarks=true;invalidate();
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            announceForAccessibility("Знаки препинания. Проведите к знаку или коснитесь его.");
            return true; // KeyboardView suppresses the original period
        }
        if(code=='е'||code=='ь'){
            typing.onKey(code=='е'?'ё':'ъ',null);performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);return true;
        }
        return false;
    }
    boolean dismissMarks(){
        if(!marks.visible())return false;
        marks.close();invalidate();return true;
    }
    @Override public void closing(){dismissMarks();super.closing();}
    @Override public boolean onTouchEvent(MotionEvent event){
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN)captureMarks=marks.visible();
        if(!captureMarks)return super.onTouchEvent(event);
        // Consume the entire gesture, including an outside tap over Enter or Delete.
        float x=event.getX(),y=event.getY();
        if(event.getPointerCount()!=1 || action==MotionEvent.ACTION_CANCEL)marks.close();
        else if(action==MotionEvent.ACTION_DOWN)marks.down(x,y);
        else if(action==MotionEvent.ACTION_MOVE)marks.move(x,y);
        else if(action==MotionEvent.ACTION_UP){
            int code=marks.release(x,y);
            if(code>=0)typing.onKey(code,null);
        }
        if(action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL)captureMarks=false;
        invalidate();return true;
    }
    private void drawMarks(Canvas canvas){
        ink.setStyle(Paint.Style.FILL);canvas.drawColor(0x39000000);
        float radius=13*d;
        rect.set(marks.left-4*d,marks.top-4*d,marks.left+marks.width+4*d,marks.top+marks.height+4*d);
        ink.setColor(0xff535660);canvas.drawRoundRect(rect,radius,radius,ink);
        ink.setTextSize(Math.min(23*d,Math.min(marks.cellW,marks.cellH)*.6f));
        float baseline=-(ink.ascent()+ink.descent())/2;
        for(int row=0;row<Punctuation.ROWS.length;row++)for(int col=0;col<Punctuation.COLS;col++){
            float x=marks.left+col*marks.cellW,y=marks.top+row*marks.cellH;
            boolean active=marks.selected==row*Punctuation.COLS+col;
            rect.set(x+1.5f*d,y+1.5f*d,x+marks.cellW-1.5f*d,y+marks.cellH-1.5f*d);
            ink.setColor(active?0xffb5caff:0xff383a43);canvas.drawRoundRect(rect,9*d,9*d,ink);
            ink.setColor(active?0xff102245:0xfff0eff4);
            canvas.drawText(Punctuation.ROWS[row],col,col+1,rect.centerX(),rect.centerY()+baseline,ink);
        }
    }
    @Override public void invalidateKey(int index){invalidate();}
    @Override public void onDraw(Canvas canvas){
        Keyboard board=getKeyboard();if(board==null)return;
        for(Keyboard.Key k:board.getKeys()){
            int code=k.codes[0];float x=k.x+k.width/2f,y=k.y+k.height/2f;
            float gapX=(tablet?4.3f:2.1f)*d,gapY=(tablet?4.5f:3f)*d;
            rect.set(k.x+gapX,k.y+gapY,k.x+k.width-gapX,k.y+k.height-gapY);
            boolean accent=code==-1||code==-5||code==-2||code==10||code==44||code==46;
            float radius=(code==10||code==-2)?rect.height()/2:(tablet?10:7)*d;
            ink.setStyle(Paint.Style.FILL);ink.setColor(k.pressed?0xff646c80:accent?0xff404960:0xff45454b);
            canvas.drawRoundRect(rect,radius,radius,ink);
            ink.setColor(accent?0xffe0e7fc:0xfff0eff4);
            String label=k.label.toString();
            if(code==-101 || code==-5 || code==10 || (code==-1 && !label.contains("/"))){
                canvas.save();canvas.translate(x,y);float scale=Math.min(d,Math.min(rect.width(),rect.height())/26f);canvas.scale(scale,scale);
                ink.setStyle(Paint.Style.STROKE);ink.setStrokeWidth(1.7f);path.reset();
                if(code==-101){
                    canvas.drawCircle(0,0,9,ink);canvas.drawOval(-4,-9,4,9,ink);canvas.drawLine(-9,0,9,0,ink);
                }else if(code==10){
                    path.moveTo(9,-6);path.lineTo(9,2);path.lineTo(-9,2);path.moveTo(-4,-3);path.lineTo(-9,2);path.lineTo(-4,7);
                }else if(code==-5){
                    path.moveTo(-11,0);path.lineTo(-5,-8);path.lineTo(11,-8);path.lineTo(11,8);path.lineTo(-5,8);path.close();
                    canvas.drawLine(0,-3,6,3,ink);canvas.drawLine(0,3,6,-3,ink);
                }else{
                    path.moveTo(0,-10);path.lineTo(10,0);path.lineTo(5,0);path.lineTo(5,8);path.lineTo(-5,8);path.lineTo(-5,0);path.lineTo(-10,0);path.close();
                    if(label.equals("⇧"))ink.setStyle(Paint.Style.FILL_AND_STROKE);
                }
                canvas.drawPath(path,ink);canvas.restore();continue;
            }
            float size=code==32?15:code<0?16:tablet?25:21;
            ink.setTextSize(Math.min(size*d,rect.height()*.75f));
            float width=ink.measureText(label);
            if(width>rect.width()-4*d)ink.setTextSize(ink.getTextSize()*(rect.width()-4*d)/width);
            canvas.drawText(label,x,y-(ink.ascent()+ink.descent())/2,ink);
        }
        if(marks.visible())drawMarks(canvas);
    }
}
