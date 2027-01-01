package app.fnsquared.voice;
import java.nio.*;
import java.util.Random;
public final class MicSmoke {
    public static void main(String[] args)throws Exception{
        MicInput m=new MicInput();
        if(args.length!=0){
            byte[] data=System.in.readAllBytes();ShortBuffer pcm=ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
            short[] block=new short[1600];while(pcm.hasRemaining()){
                int p=pcm.position(),n=Math.min(pcm.remaining(),block.length);pcm.get(block,0,n);m.apply(block,n);pcm.position(p);pcm.put(block,0,n);
            }
            System.out.write(data);return;
        }
        assert MicInput.segments(0)==0 && MicInput.segments(16000)==36 && MicInput.segments(17000)==37 && MicInput.segments(32768)==40;
        short[] s={0,-1,1,7000,-7000,9000};assert MicInput.peak(s,5)==7000;
        int p=m.apply(s,5);assert p==28000;
        assert java.util.Arrays.equals(s,new short[]{0,-4,4,28000,-28000,9000});
        s=new short[]{-32768,32767,500};m.apply(s,3);assert s[0]==-32768&&s[1]==32767&&s[2]==500;
        Random r=new Random(42);int total=0;
        for(int i=0;i<5000;i++){
            int n=1+r.nextInt(1600),a=1+r.nextInt(32768);short[] x=new short[n];for(int j=0;j<n;j++)x[j]=(short)(r.nextInt(2*a)-a);
            short[] y=x.clone();int level=m.apply(y,n);assert level==MicInput.peak(y,n);total+=n;
            for(int j=0;j<n;j++){int u=x[j],v=y[j];assert Integer.signum(u)==Integer.signum(v);assert Math.abs(v)>=Math.abs(u)&&Math.abs(v)<=Math.abs(u)*4;}
        }
        System.out.println("PASS: "+total+" samples, full scale, silence, short reads, no inversion/clipping");
    }
}
