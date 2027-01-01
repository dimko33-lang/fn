package app.fnsquared.voice;

import android.app.Activity;
import android.content.*;
import android.net.Uri;
import android.widget.Toast;

/** External navigation only. No editor data, clipboard, device details or network permission. */
final class Links {
    private static final String ROOM="https://t.me/+qVu-MWiMnkxiNjNi";
    private static final String ANDROID="https://github.com/dimko33-lang/fn/blob/main/android/README.md";

    static String version(Context context){
        try { return context.getPackageManager().getPackageInfo(context.getPackageName(),0).versionName; }
        catch (android.content.pm.PackageManager.NameNotFoundException impossible) { return "?"; }
    }
    static void chat(Context context){ open(context,ROOM); }
    static void updates(Context context){
        String updater="app.fnsquared.updater";
        if(context.getPackageManager().checkSignatures(context.getPackageName(),updater)==android.content.pm.PackageManager.SIGNATURE_MATCH){
            try {
                context.startActivity(new Intent().setClassName(updater,updater+".Check").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return;
            } catch(ActivityNotFoundException | SecurityException ignored){}
        }
        Toast.makeText(context,"Fn² "+version(context)+". Для небольших обновлений установите «Fn² Обновления».",Toast.LENGTH_LONG).show();
        open(context,ANDROID);
    }
    private static void open(Context context,String link){
        Intent intent=new Intent(Intent.ACTION_VIEW,Uri.parse(link));
        if(!(context instanceof Activity))intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { context.startActivity(intent); }
        catch(ActivityNotFoundException | SecurityException e){
            Toast.makeText(context,"Не удалось открыть: "+link,Toast.LENGTH_LONG).show();
        }
    }
}
