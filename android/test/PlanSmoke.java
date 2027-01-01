package app.fnsquared.updater;

import org.json.JSONObject;
import java.io.IOException;
import java.nio.file.*;
import java.security.MessageDigest;

/** JDK 17 + org.json. Pass the release directory with android.json, APKs and patches. */
public final class PlanSmoke {
    private static void require(boolean ok){if(!ok)throw new AssertionError();}
    private static void check(Path dir,Plan p,String file)throws Exception{
        require(p.url.endsWith("/"+file)&&p.url.startsWith("https://github.com/dimko33-lang/fn/releases/download/"));
        Path path=dir.resolve(file);require(Files.size(path)==p.size);
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        try(var in=Files.newInputStream(path)){byte[] buf=new byte[65536];for(int n;(n=in.read(buf))!=-1;)sha.update(buf,0,n);}
        require(Delta.hex(sha.digest()).equals(p.patchSha==null?p.sha:p.patchSha));
    }
    private static void reject(JSONObject feed,long app,long self)throws Exception{
        try{Plan.next(feed,app,self,false);throw new AssertionError("unsafe feed accepted");}catch(IOException expected){}
    }
    public static void main(String[] args)throws Exception{
        Path dir=Path.of(args[0]);JSONObject feed=new JSONObject(Files.readString(dir.resolve("android.json")));
        long app=feed.getLong("build"),self=feed.getJSONObject("updater").getLong("build");
        require(Plan.next(feed,app,self,false)==null && Plan.next(feed,app+1,self+1,false)==null);
        for(long installed=1;installed<self;installed++){
            Plan helper=Plan.next(feed,app,installed,false);
            require(helper.self()&&!helper.both&&helper.from==installed&&helper.to==self);check(dir,helper,"fn-updater.apk");
        }
        for(String key:feed.getJSONObject("patches").keySet()){
            long from=Long.parseLong(key);Plan both=Plan.next(feed,from,self-1,false);
            require(both.both&&!both.self()&&both.to==app&&both.patchSha!=null);check(dir,both,"fn-"+key+"-"+app+".fnd");
            require(!Plan.next(feed,from,self,false).both);
        }
        Plan full=Plan.next(feed,app-1,self,true);require(full.patchSha==null&&!full.self());check(dir,full,"fn-android-arm64.apk");
        require(Plan.next(feed,0,self,false).patchSha==null);
        JSONObject legacy=new JSONObject(feed.toString());legacy.remove("updater");legacy.remove("size");
        require(Plan.next(legacy,app,self-1,false)==null && Plan.next(legacy,app-1,self,false).patchSha!=null);
        reject(new JSONObject(feed.toString()).put("tag","../release"),app,self-1);
        JSONObject helper=feed.getJSONObject("updater");helper.put("size",1L<<33);reject(feed,app,self-1);
        helper.put("size",100).put("sha256","broken");reject(feed,app,self-1);
        System.out.println("PASS: current, newer, helper only, keyboard only, both, fallback, old feed, invalid feed, sizes and SHA-256");
    }
}
