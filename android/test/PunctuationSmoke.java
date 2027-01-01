package app.fnsquared.voice;

/** Host JVM test: run with -ea. No Android device or editor required. */
public class PunctuationSmoke {
    public static void main(String[] args){
        int cases=0;
        for(int width:new int[]{240,320,360,411,600,800,1024,1280})for(int height:new int[]{36,48,51})for(float d:new float[]{1,1.3125f,2.75f}){
            int px=Math.round(width*d),h=Math.round(height*d),w=px/10,x=Math.round(px*.75f),y=4*h;
            Punctuation p=new Punctuation();
            String expected="&%+\"-:'@;/()#!,?";
            for(int i=0;i<expected.length();i++){
                p.show(px,d,x,y,w,h);
                assert p.visible() && p.left>=p.pad && p.top>=p.pad && p.left+p.width+p.pad<=px && p.top+p.height+p.pad<y;
                assert p.selected==14;
                float tx=p.left+(i%8+.5f)*p.cellW,ty=p.top+(i/8+.5f)*p.cellH;
                p.move(tx,ty);assert p.selected==i;
                assert p.release(tx,ty)==expected.charAt(i) && !p.visible();
                assert p.release(tx,ty)==-1;
                cases++;
            }
            for(int off:new int[]{0,w/2,w-1}){
                p.show(px,d,x,y,w,h);assert p.release(x+off,y+h/2f)==',';
            }
            p.show(px,d,x,y,w,h);assert p.release(px-2,y+h/2f)==-1;
            p.show(px,d,x,y,w,h);assert p.release(p.left,p.top-p.pad-1)==-1;
            p.show(px,d,x,y,w,h);p.close();assert p.release(p.left+4,p.top+4)==-1;
        }
        // 800 x 1280 Samsung: overlay in screen coordinates, excluding system insets.
        Punctuation p=new Punctuation();p.show(774,210/160f,581,268,77,67);
        float left=13+p.left-p.pad,top=882+p.top-p.pad;
        assert Math.abs(left-217)<5 && Math.abs(top-992)<5;
        assert Math.abs(p.width+2*p.pad-522)<3 && Math.abs(p.height+2*p.pad-156)<3;
        assert Math.abs(13+p.left+6.5f*p.cellW-630)<3;
        System.out.println("PASS: "+cases+" slide gestures, default comma, cancellation, Samsung panel "+left+","+top+" "+(p.width+2*p.pad)+"x"+(p.height+2*p.pad));
    }
}
