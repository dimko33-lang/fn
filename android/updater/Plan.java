package app.fnsquared.updater;

import org.json.JSONObject;
import java.io.IOException;

/** Never take a package name, download host or arbitrary path from the feed. */
final class Plan {
    static final String APP="app.fnsquared.voice", SELF="app.fnsquared.updater";
    static final int PATCH_LIMIT=16*1024*1024, APK_LIMIT=512*1024*1024;
    final String pkg,version,url,sha,patchSha;
    final long from,to;
    final int size;
    final boolean both;
    private static String hash(JSONObject data)throws Exception{
        String s=data.getString("sha256");if(!s.matches("[a-f0-9]{64}"))throw new IOException("digest");return s;
    }
    private static int size(JSONObject data,int max)throws Exception{
        long n=data.getLong("size");if(n<=0||n>max)throw new IOException("size");return (int)n;
    }
    static Plan next(JSONObject feed,long voice,long updater,boolean full)throws Exception{
        JSONObject helper=feed.optJSONObject("updater");
        boolean app=feed.getLong("build")>voice, self=helper!=null && helper.getLong("build")>updater;
        if(!app&&!self)return null;
        // Updating the keyboard first keeps this activity alive for the second confirmation.
        return new Plan(feed,app?null:helper,app?voice:updater,full,app&&self);
    }
    private Plan(JSONObject feed,JSONObject helper,long installed,boolean full,boolean both)throws Exception{
        String tag=feed.getString("tag"),v=feed.getString("version");long build=feed.getLong("build");
        if(!v.matches("[0-9]+\\.[0-9]+\\.[0-9]+")||build<1||!tag.equals("android-v"+v+"-alpha."+build))throw new IOException("tag");
        String base="https://github.com/dimko33-lang/fn/releases/download/"+tag+"/";
        this.both=both;from=installed;
        if(helper!=null){
            pkg=SELF;version=helper.getString("version");to=helper.getLong("build");
            if(!version.matches("[0-9]+\\.[0-9]+(\\.[0-9]+)?"))throw new IOException("version");
            size=size(helper,4*1024*1024);sha=hash(helper);patchSha=null;url=base+"fn-updater.apk";
        }else{
            pkg=APP;version=v;to=build;sha=hash(feed);
            JSONObject patches=feed.optJSONObject("patches");
            JSONObject patch=full||patches==null?null:patches.optJSONObject(String.valueOf(from));
            if(patch==null){size=size(feed,APK_LIMIT);patchSha=null;url=base+"fn-android-arm64.apk";}
            else{size=size(patch,PATCH_LIMIT);patchSha=hash(patch);url=base+"fn-"+from+"-"+to+".fnd";}
        }
    }
    boolean self(){return SELF.equals(pkg);}
    String title(){return self()?"Fn² Обновления":"Fn²";}
    String amount(){return size<1000000?((size+1023)/1024)+" КБ":String.format(java.util.Locale.US,"%.1f МБ",size/1000000.0);}
}
