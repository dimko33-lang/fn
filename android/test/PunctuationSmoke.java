package app.fnsquared.voice;

/** Host JVM test: run with -ea. No Android device or editor required. */
public class PunctuationSmoke {
    public static void main(String[] args){
        int cases=0;
        for(int width:new int[]{240,320,360,411,600,800,1024,1280})for(int height:new int[]{36,48,51})for(float d:new float[]{1,1.3125f,2.75f}){
            int px=Math.round(width*d),h=Math.round(height*d),w=px/10,x=Math.round(px*.75f),y=4*h;
            Punctuation p=new Punctuation();
            String expected="[]{}@#«»:;—…-/()?!";
            for(int i=0;i<expected.length();i++){
                p.show(px,d,x,y,w,h);
                assert p.visible() && p.left>=0 && p.top>=0 && p.left+p.width<=px && p.top+p.height<y;
                float tx=p.left+(i%6+.5f)*p.cellW,ty=p.top+(i/6+.5f)*p.cellH;
                p.move(tx,ty);assert p.selected==i;
                assert p.release(tx,ty)==expected.charAt(i) && !p.visible();
                assert p.release(tx,ty)==-1;
                p.show(px,d,x,y,w,h);
                assert p.release(x+w/2f,y+h/2f)==-1 && p.visible();
                p.down(tx,ty);assert p.release(tx,ty)==expected.charAt(i) && !p.visible();
                cases+=2;
            }
            p.show(px,d,x,y,w,h);p.move(p.left+3,p.top+3);
            assert p.release(x,y+h/2f)==-1 && !p.visible();
            p.show(px,d,x,y,w,h);p.release(x,y+h/2f);p.down(px-2,y+h/2f);
            assert !p.visible() && p.release(px-2,y+h/2f)==-1;
            p.show(px,d,x,y,w,h);p.close();assert p.release(p.left+4,p.top+4)==-1;
        }
        System.out.println("PASS: "+cases+" punctuation gestures; outside, drag back, repeated up and cancellation");
    }
}
