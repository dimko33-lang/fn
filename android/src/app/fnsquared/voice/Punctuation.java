package app.fnsquared.voice;

/** Long-press period: slide to a symbol and lift. No editor or text is retained. */
final class Punctuation {
    static final String[] ROWS={"&%+\"-:'@", ";/()#!,?"};
    static final int COLS=8,COMMA=COLS+6;
    float left,top,width,height,cellW,cellH,pad;
    private float anchorLeft,anchorRight,anchorTop,anchorBottom;
    private boolean open;
    int selected=-1;
    boolean visible(){return open;}
    void show(int viewWidth,float d,int x,int y,int w,int h){
        close();
        pad=Math.min(13*d,viewWidth*.032f);
        cellW=Math.min(46.5f*d,(viewWidth-2*pad-4*d)/COLS);
        cellH=Math.min(46.5f*d,(y-2*pad-4*d)/ROWS.length);
        if(cellW<=0 || cellH<=0)return;
        width=COLS*cellW;height=ROWS.length*cellH;
        float edge=pad+2*d;
        // Column seven directly above the period, with ? to its right.
        left=Math.max(edge,Math.min(x+w/2f-6.5f*cellW-2*d,viewWidth-width-edge));
        top=y-height-pad-2*d;
        anchorLeft=x-3*d;anchorRight=x+w+3*d;anchorTop=y;anchorBottom=y+h+2*d;
        open=true;selected=COMMA;
    }
    void close(){open=false;selected=-1;}
    void move(float x,float y){
        selected=-1;
        if(!open)return;
        // The finger may start anywhere on the key, particularly on a tablet.
        if(y>=anchorTop && y<anchorBottom && x>=anchorLeft && x<anchorRight){selected=COMMA;return;}
        if(x<left-pad || x>=left+width+pad || y<top-pad || y>=anchorTop)return;
        int col=Math.max(0,Math.min(COLS-1,(int)((x-left)/cellW)));
        int row=y<top+cellH?0:1;
        selected=row*COLS+col;
    }
    int release(float x,float y){
        move(x,y);
        int code=selected<0?-1:ROWS[selected/COLS].charAt(selected%COLS);
        close();return code;
    }
}
