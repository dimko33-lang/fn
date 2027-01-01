package app.fnsquared.voice;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.json.*;

final class Engine extends Recognizer {
    static { System.loadLibrary("fnvoice"); }
    private static native long load(String asr,String vad,String par);
    private static native long start(long model);
    private static native byte[] step(long session,short[] pcm,int n);
    private static native void end(long session);
    private static native void unload(long model);
    private long model,session;
    private final StringBuilder words=new StringBuilder(),draft=new StringBuilder();
    void open(File dir) throws IOException {
        if(model==0) model=load(new File(dir,"en-ru-uk.tzf").getPath(),new File(dir,"silero_vad.onnx").getPath(),new File(dir,"tinypar.tpar").getPath());
        if(model==0 || (session=start(model))==0) throw new IOException("TinyASR");
        words.setLength(0);draft.setLength(0);
    }
    private static void append(StringBuilder b,JSONArray tokens) throws JSONException {
        for(int i=0;i<tokens.length();i++){
            JSONObject w=tokens.getJSONObject(i);
            if(!w.optBoolean("join")) b.append(' ');
            b.append(w.getString("text"));
        }
    }
    String feed(short[] pcm,int n) throws Exception {
        byte[] bytes=step(session,pcm,n);
        if(bytes==null) throw new IOException("TinyASR");
        JSONArray events=new JSONArray(new String(bytes,StandardCharsets.UTF_8));
        if(pcm!=null && events.length()==0) return null;
        for(int i=0;i<events.length();i++){
            JSONObject e=events.getJSONObject(i);
            switch(e.getString("type")){
                case "replace": words.setLength(0); // fall through
                case "commit": append(words,e.getJSONArray("words"));draft.setLength(0);break;
                case "partial": draft.setLength(0);append(draft,e.getJSONArray("open"));append(draft,e.getJSONArray("tail"));break;
            }
        }
        return (words.toString()+(pcm==null?"":draft.toString())).trim();
    }
    void reset(){if(session!=0) end(session);session=0;}
    void close(){reset();if(model!=0) unload(model);model=0;}
}
