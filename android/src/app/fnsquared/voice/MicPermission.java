package app.fnsquared.voice;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import static android.Manifest.permission.RECORD_AUDIO;

/** Only reached from an explicit microphone tap. Granting never starts recording. */
public final class MicPermission extends Activity {
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        if(checkSelfPermission(RECORD_AUDIO)==0){finish();return;}
        if(state==null)requestPermissions(new String[]{RECORD_AUDIO},1);
        else if(state.getBoolean("denied"))denied();
    }
    private boolean denied;
    @Override protected void onSaveInstanceState(Bundle state){state.putBoolean("denied",denied);super.onSaveInstanceState(state);}
    @Override public void onRequestPermissionsResult(int code,String[] names,int[] results){
        super.onRequestPermissionsResult(code,names,results);
        if(checkSelfPermission(RECORD_AUDIO)==0 || shouldShowRequestPermissionRationale(RECORD_AUDIO))finish();else denied();
    }
    private void denied(){
        denied=true;
        new AlertDialog.Builder(this).setMessage("Для диктовки разрешите Fn² доступ к микрофону в настройках Android. Ручной набор работает и без него.")
            .setPositiveButton("Настройки",(d,w)->{
                try{startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())));}catch(ActivityNotFoundException ignored){}
                finish();
            }).setNegativeButton("Отмена",(d,w)->finish()).setOnCancelListener(d->finish()).show();
    }
}
