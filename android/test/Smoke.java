package app.fnsquared.voice;
import java.io.*;
import java.nio.*;
// Host test: model folder, mono signed 16-bit LE PCM at 16 kHz (spoken Russian).
public final class Smoke {
    public static void main(String[] args) throws Exception {
        Recognizer engine=args.length>2 && args[2].equals("giga")?new Giga():
            args.length>2 && (args[2].equals("Dev") || args[2].equals("Multi"))?new Giga(args[2]):new Engine();
        try {
            engine.open(new File(args[0]));
            short[] samples=new short[1600];byte[] block=new byte[3200];int partials=0;
            try(InputStream input=new FileInputStream(args[1])){
                int n;while((n=input.read(block))>0){
                    ByteBuffer.wrap(block).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples,0,n/2);
                    String text=engine.feed(samples,n/2);if(text!=null && !text.isEmpty())partials++;
                }
            }
            String result=engine.feed(null,0);
            if(partials<2 || result.length()<10)throw new AssertionError();
            if(args.length>3)java.nio.file.Files.writeString(java.nio.file.Path.of(args[3]),result);
            System.out.println("partials="+partials+" final characters="+result.length());
            engine.reset();engine.open(new File(args[0]));engine.feed(new short[1600],1600);
            if(!engine.feed(null,0).isEmpty())throw new AssertionError("session leak");
        }finally{engine.close();}
    }
}
