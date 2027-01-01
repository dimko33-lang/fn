package app.fnsquared.voice;

import android.app.*;
import android.content.*;
import android.os.IBinder;
import android.widget.Toast;

/** Opt-in residency only. Recording is owned exclusively by VoiceKeyboard. */
public final class ModelKeeper extends Service {
    private static final String CHANNEL="model_cache";
    private static boolean running;
    static void apply(Activity activity,int mode){
        activity.getSharedPreferences("mode",0).edit().putInt(Retention.KEY,mode).apply();
        ModelPool.policyChanged(activity);
        Intent service=new Intent(activity,ModelKeeper.class);
        if(mode!=Retention.ALWAYS){activity.stopService(service);return;}
        try{activity.startForegroundService(service);}
        catch(IllegalStateException|SecurityException denied){fallback(activity);}
    }
    static void resume(Activity activity){
        if(!running && ModelPool.mode(activity)==Retention.ALWAYS)apply(activity,Retention.ALWAYS);
    }
    private static void fallback(Context c){
        c.getSharedPreferences("mode",0).edit().putInt(Retention.KEY,Retention.AUTO).apply();
        ModelPool.policyChanged(c);
        Toast.makeText(c,"Android не разрешил постоянную службу. Выбран режим «Автоматически».",Toast.LENGTH_LONG).show();
    }
    @Override public int onStartCommand(Intent intent,int flags,int startId){
        if(ModelPool.mode(this)!=Retention.ALWAYS){stopSelf(startId);return START_NOT_STICKY;}
        try{
            NotificationManager manager=getSystemService(NotificationManager.class);
            manager.createNotificationChannel(new NotificationChannel(CHANNEL,"Модель в памяти",NotificationManager.IMPORTANCE_LOW));
            PendingIntent settings=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            Notification notification=new Notification.Builder(this,CHANNEL)
                    .setSmallIcon(R.drawable.settings).setContentTitle("Fn² · постоянный режим")
                    .setContentText("Модель для диктовки · нажмите для настройки памяти")
                    .setContentIntent(settings).setOngoing(true).setOnlyAlertOnce(true).build();
            startForeground(24,notification);
        }catch(IllegalStateException|IllegalArgumentException|SecurityException denied){
            fallback(this);stopSelf();return START_NOT_STICKY;
        }
        running=true;ModelPool.pin(this);return START_STICKY;
    }
    @Override public void onDestroy(){running=false;stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy();}
    @Override public IBinder onBind(Intent intent){return null;}
}
