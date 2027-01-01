package app.fnsquared.voice;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import java.io.*;
import java.util.concurrent.*;

/** One process-wide model. All native calls, including recording and release,
 * run on the same queue. Never retain a keyboard, input field or audio source. */
final class ModelPool {
    static final ScheduledExecutorService worker=Executors.newSingleThreadScheduledExecutor();
    private static Recognizer engine;
    private static boolean prepared,attached;
    private static long idleSince=0;
    private static ScheduledFuture<?> timer;
    private static volatile String status="Модель не загружена";
    static String status(){return status;}
    static int mode(Context c){return c.getSharedPreferences("mode",0).getInt(Retention.KEY,Retention.AUTO);}
    static void visibility(Context context,boolean visible,boolean alive){
        Context c=context.getApplicationContext();
        worker.execute(()->{
            attached=alive;
            if(visible){
                // A sleeping device can defer scheduled work until it wakes.
                expire(c);idleSince=-1;
            }else if(idleSince<0)idleSince=SystemClock.elapsedRealtime();
            expire(c);
        });
    }
    private static void expire(Context c){
        if(timer!=null){timer.cancel(false);timer=null;}
        if(engine==null)return;
        long delay=Retention.remaining(mode(c),attached,idleSince,SystemClock.elapsedRealtime());
        if(delay==0)release();
        else if(delay>0)timer=worker.schedule(()->expire(c),delay,TimeUnit.MILLISECONDS);
    }
    static void policyChanged(Context context){
        Context c=context.getApplicationContext();
        worker.execute(()->{
            if(idleSince>=0)idleSince=SystemClock.elapsedRealtime();
            expire(c);
        });
    }
    static void pin(Context context){
        Context c=context.getApplicationContext();
        worker.execute(()->{
            if(mode(c)!=Retention.ALWAYS)return;
            preload(c,c.getSharedPreferences("mode",0).getBoolean("giga",false),Models.variant(c));
            expire(c);
        });
    }
    static void warm(Context context,boolean giga,String variant){
        Context c=context.getApplicationContext();
        worker.execute(()->preload(c,giga,variant));
    }
    private static void preload(Context c,boolean giga,String variant){
        if(ready(giga,variant) && prepared)return;
        SharedPreferences prefs=c.getSharedPreferences("mode",0);
        String guard=giga?"loading"+variant:"loadingTiny";
        // If Android killed us in a native load, wait for a manual mic tap.
        if(prefs.getBoolean(guard,false))return;
        boolean cold=!ready(giga,variant);
        if(cold && !prefs.edit().putBoolean(guard,true).commit())return;
        try{
            open(c,giga,variant);
            if(cold)prefs.edit().remove(guard).apply();
        }catch(Exception|LinkageError failure){status="Не удалось загрузить модель · нажмите микрофон для повтора";}
    }
    private static boolean ready(boolean giga,String name){
        return engine!=null && (giga?engine instanceof Giga && name.equals(((Giga)engine).variant):engine instanceof Engine);
    }
    private static void release(){
        prepared=false;
        if(engine!=null){engine.close();engine=null;}
        status="Модель не загружена";
    }
    private static void open(Context c,boolean giga,String name)throws IOException {
        boolean cold=!ready(giga,name);
        long start=SystemClock.elapsedRealtime();
        String label=giga?name:"Tiny";
        if(cold){release();status=label+" · загрузка…";}
        if(prepared)return;
        try{
            if(engine==null)engine=giga?new Giga(name):new Engine();
            engine.open(models(c,giga,name));prepared=true;
            if(cold)status=label+" в памяти · загрузка "+(SystemClock.elapsedRealtime()-start)+" мс";
        }catch(IOException|RuntimeException|LinkageError failure){release();throw failure;}
    }
    static Recognizer begin(Context c,boolean giga,String name)throws IOException {
        open(c,giga,name);prepared=false;
        c.getSharedPreferences("mode",0).edit().remove(giga?"loading"+name:"loadingTiny").apply();
        return engine;
    }
    private static File models(Context c,boolean useGiga,String variant)throws IOException {
        File root=c.getNoBackupFilesDir();
        if(useGiga && variant.equals("Multi")){
            if(!MultiPack.installed(root))throw new IOException();
            return new File(root,MultiPack.ID);
        }
        File dir=new File(root,useGiga?"giga-v4-int8-1":"tiny-v1");if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException();
        String[] files=useGiga?new String[]{"frontend.onnx","step.onnx","decoder.onnx","joint.onnx","pieces.txt"}:new String[]{"en-ru-uk.tzf","silero_vad.onnx","tinypar.tpar"};
        if(useGiga && variant.equals("Dev")){
            File dev=new File(dir,"dev");if(!dev.isDirectory()&&!dev.mkdirs())throw new IOException();
            files=new String[]{"frontend.onnx","step.onnx","dev/decoder.onnx","dev/joint.onnx","pieces.txt"};
        }
        for(String name:files){
            File out=new File(dir,name);if(out.isFile())continue;
            File tmp=new File(dir,name+".tmp");
            try(InputStream in=c.getAssets().open(name);FileOutputStream stream=new FileOutputStream(tmp)){
                byte[] buf=new byte[65536];int n;while((n=in.read(buf))!=-1)stream.write(buf,0,n);
            }
            if(!tmp.renameTo(out))throw new IOException();
        }
        return dir;
    }
}
