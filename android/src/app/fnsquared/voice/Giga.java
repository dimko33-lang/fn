package app.fnsquared.voice;
import java.io.*;
import java.nio.charset.StandardCharsets;

final class Giga extends Recognizer {
    static { System.loadLibrary("fngiga"); }
    private static native long openNative(String path,boolean dev,boolean multi);
    final String variant;
    Giga(){this("Giga");}
    Giga(String name){variant=name;}
    private static native boolean resetNative(long model);
    private static native byte[] feedNative(long model,short[] pcm,int n);
    private static native void freeNative(long model);
    private long model;
    void open(File dir) throws IOException {
        if(model==0)model=openNative(dir.getAbsolutePath(),variant.equals("Dev"),variant.equals("Multi"));
        if(model==0 || !resetNative(model))throw new IOException("GigaAM");
    }
    String feed(short[] pcm,int n) throws IOException {
        byte[] data=feedNative(model,pcm,n);
        if(data==null)throw new IOException("GigaAM");
        if(pcm!=null && data.length==0)return null;
        return new String(data,StandardCharsets.UTF_8).trim();
    }
    void reset(){} // open() resets the caches before every recording
    void close(){if(model!=0)freeNative(model);model=0;}
}
