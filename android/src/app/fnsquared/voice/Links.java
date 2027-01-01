package app.fnsquared.voice;

import android.app.Activity;
import android.content.*;
import android.net.Uri;
import android.widget.Toast;

/** External navigation only. No editor data, clipboard, device details or network permission. */
final class Links {
    private static final String ROOM="https://t.me/+qVu-MWiMnkxiNjNi";
    static final String APK="https://github.com/dimko33-lang/fn/releases/download/android-v0.10.1-alpha.20/fn-updater.apk";
    static final String HELPER="app.fnsquared.updater";

    static String version(Context context){
        try { return context.getPackageManager().getPackageInfo(context.getPackageName(),0).versionName; }
        catch (android.content.pm.PackageManager.NameNotFoundException impossible) { return "?"; }
    }
    static void chat(Context context){ open(context,ROOM); }
    static void updates(Context context){
        if(helperBuild(context)>=3){launchHelper(context);return;}
        context.startActivity(new Intent(context,Upgrade.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }
    static long helperBuild(Context context){
        android.content.pm.PackageManager pm=context.getPackageManager();
        if(pm.checkSignatures(context.getPackageName(),HELPER)!=android.content.pm.PackageManager.SIGNATURE_MATCH)return 0;
        try{return pm.getPackageInfo(HELPER,0).getLongVersionCode();}
        catch(android.content.pm.PackageManager.NameNotFoundException e){return 0;}
    }
    static void launchHelper(Context context){
        if(helperBuild(context)==0)return;
        try {context.startActivity(new Intent().setClassName(HELPER,HELPER+".Check").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));}
        catch(ActivityNotFoundException | SecurityException e){Toast.makeText(context,"Не удалось открыть «Fn² Обновления».",Toast.LENGTH_LONG).show();}
    }
    static void open(Context context,String link){
        Intent intent=new Intent(Intent.ACTION_VIEW,Uri.parse(link));
        if(!(context instanceof Activity))intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { context.startActivity(intent); }
        catch(ActivityNotFoundException | SecurityException e){
            Toast.makeText(context,"Не удалось открыть: "+link,Toast.LENGTH_LONG).show();
        }
    }
}
