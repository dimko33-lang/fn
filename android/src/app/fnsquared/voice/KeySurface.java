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
            captureMarks=true;dimToolbar(true);invalidate();
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            announceForAccessibility("Запятая. Проведите пальцем к другому знаку и отпустите.");
            return true; // KeyboardView suppresses the original period
        }
        if(code==','){
            typing.toggleEmoji();performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);return true;
        }
        if(code=='е'||code=='ь'){
            typing.onKey(code=='е'?'ё':'ъ',null);performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);return true;
        }
        return false;
    }
    private void dimToolbar(boolean dim){
        if(getParent() instanceof android.view.ViewGroup){
            android.view.View bar=((android.view.ViewGroup)getParent()).findViewById(R.id.toolbar);
            if(bar!=null)bar.setAlpha(dim?.45f:1f);
        }
    }
    boolean dismissMarks(){
        if(!marks.visible())return false;
        marks.close();dimToolbar(false);invalidate();return true;
    }
    @Override public void closing(){dismissMarks();super.closing();}
    @Override public boolean onTouchEvent(MotionEvent event){
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){dismissMarks();captureMarks=false;}
        if(!captureMarks)return super.onTouchEvent(event);
        // Never pass this slide through to the underlying keys.
        float x=event.getX(),y=event.getY();
        if(event.getPointerCount()!=1 || action==MotionEvent.ACTION_CANCEL)dismissMarks();
        else if(action==MotionEvent.ACTION_MOVE)marks.move(x,y);
        else if(action==MotionEvent.ACTION_UP){
            int code=marks.release(x,y);dimToolbar(false);
            if(code>=0)typing.onKey(code,null);
        }
        if(action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL)captureMarks=false;
        invalidate();return true;
    }
    private void drawMarks(Canvas canvas){
        ink.setStyle(Paint.Style.FILL);canvas.drawColor(0x8c202024);
        float radius=Math.min(32*d,marks.cellH*.7f);
        rect.set(marks.left-marks.pad,marks.top-marks.pad,marks.left+marks.width+marks.pad,marks.top+marks.height+marks.pad);
        ink.setColor(0xff45454b);canvas.drawRoundRect(rect,radius,radius,ink);
        ink.setTextSize(Math.min(24*d,Math.min(marks.cellW,marks.cellH)*.64f));
        float baseline=-(ink.ascent()+ink.descent())/2;
        for(int row=0;row<Punctuation.ROWS.length;row++)for(int col=0;col<Punctuation.COLS;col++){
            float x=marks.left+(col+.5f)*marks.cellW,y=marks.top+(row+.5f)*marks.cellH;
            boolean active=marks.selected==row*Punctuation.COLS+col;
            if(active){
                ink.setColor(0xffa8c7fa);
                canvas.drawCircle(x,y,Math.min(marks.cellW,marks.cellH)/2,ink);
            }
            ink.setColor(active?0xff102c55:0xffe6e5eb);
            canvas.drawText(Punctuation.ROWS[row],col,col+1,x,y+baseline,ink);
        }
    }
    @Override public void invalidateKey(int index){invalidate();}
    @Override public void onDraw(Canvas canvas){
        Keyboard board=getKeyboard();if(board==null)return;
        boolean tall=typing.tall(board);
        for(Keyboard.Key k:board.getKeys()){
            int code=k.codes[0];float x=k.x+k.width/2f,y=k.y+k.height/2f;
            boolean footer=(k.edgeFlags&Keyboard.EDGE_BOTTOM)!=0;
            float gapX=(tablet?4.3f:2.1f)*d,gapY=(tablet?4.5f:3f)*d;
            if(tall){
                gapX=(tablet?4.6f:2.1f)*d;
                gapY=footer?2.7f*d:k.height*.125f;
                y+=footer?1.8f*d:-k.height*.07f;
            }
            rect.set(k.x+gapX,y-k.height/2f+gapY,k.x+k.width-gapX,y+k.height/2f-gapY);
            boolean accent=code==-1||code==-5||code==-2||code==10||code==44||code==46||code=='<'||code=='>';
            float radius=(code==10||code==-2)?rect.height()/2:(tablet?10:7)*d;
            ink.setStyle(Paint.Style.FILL);ink.setColor(k.pressed?0xff646c80:accent?0xff404960:0xff45454b);
            canvas.drawRoundRect(rect,radius,radius,ink);
            ink.setColor(accent?0xffe0e7fc:0xfff0eff4);
            String label=k.label.toString();
            if(code==Typing.NUMPAD){
                ink.setTextSize(Math.min(12*d,rect.width()*.4f));
                float dy=ink.getTextSize()*.48f,base=y-(ink.ascent()+ink.descent())/2;
                canvas.drawText("1 2",x,base-dy,ink);canvas.drawText("3 4",x,base+dy,ink);continue;
            }
            if(code==-101 || code==-5 || code==10 || (code==-1 && (label.equals("↑")||label.equals("⇧")))){
                canvas.save();canvas.translate(x,y);float scale=Math.min(d*(tall && code==-5?1.2f:1f),Math.min(rect.width(),rect.height())/26f);canvas.scale(scale,scale);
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
            if(tall && (code==-2 || code=='<' || code=='>'))size=20;
            if(tall && code==-1)size=14;
            ink.setTextSize(Math.min(size*d,rect.height()*.75f));
            float width=ink.measureText(label);
            if(width>rect.width()-4*d)ink.setTextSize(ink.getTextSize()*(rect.width()-4*d)/width);
            canvas.drawText(label,x,y-(ink.ascent()+ink.descent())/2,ink);
        }
        if(marks.visible())drawMarks(canvas);
    }
}
