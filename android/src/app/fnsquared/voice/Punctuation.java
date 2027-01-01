package app.fnsquared.voice;

/** Geometry and gesture state for the period key. No editor or text is retained. */
final class Punctuation {
    static final String[] ROWS={"[]{}@#", "«»:;—…", "-/()?!"};
    static final int COLS=6;
    float left,top,width,height,cellW,cellH;
    private float anchorLeft,anchorRight,anchorTop,anchorBottom;
    private boolean open,first,entered;
    int selected=-1;
    boolean visible(){return open;}
    void show(int viewWidth,float d,int x,int y,int w,int h){
        width=Math.min(viewWidth-12*d,COLS*50*d);
        height=Math.min(y-12*d,ROWS.length*48*d);
        if(width<=0 || height<=0)return;
        cellW=width/COLS;cellH=height/ROWS.length;
        // Put ? above the period whenever there is room on both sides.
        left=Math.max(6*d,Math.min(x+w/2f-4.5f*cellW,viewWidth-width-6*d));
        top=y-height-6*d;
        anchorLeft=x-6*d;anchorRight=x+w+6*d;anchorTop=y-6*d;anchorBottom=y+h+6*d;
        open=first=true;entered=false;selected=-1;
    }
    void close(){open=false;selected=-1;}
    void move(float x,float y){
        selected=-1;
        if(!open || x<left || x>=left+width || y<top || y>=top+height)return;
        int col=Math.min(COLS-1,(int)((x-left)/cellW));
        int row=Math.min(ROWS.length-1,(int)((y-top)/cellH));
        selected=row*COLS+col;entered=true;
    }
    void down(float x,float y){
        first=false;move(x,y);
        if(selected<0)close();
    }
    int release(float x,float y){
        if(!open)return -1;
        move(x,y);
        if(first && !entered && x>=anchorLeft && x<anchorRight && y>=anchorTop && y<anchorBottom){
            first=false;return -1; // lift at the anchor: wait for a separate tap
        }
        int code=selected<0?-1:ROWS[selected/COLS].charAt(selected%COLS);
        close();return code;
    }
}
