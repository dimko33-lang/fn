package app.fnsquared.voice;
import java.io.*;
import java.nio.file.*;

/** Host JVM, with org.json: PackSmoke models/multi.json verified.tar */
public final class PackSmoke {
    public static void main(String[] args)throws Exception{
        File root=Files.createTempDirectory("fn-pack").toFile();MultiPack model;
        try(InputStream manifest=new FileInputStream(args[0])){model=new MultiPack(manifest);}
        try{
            for(int offset:new int[]{0,1024}){
                byte[] prefix;
                try(InputStream in=new FileInputStream(args[1])){prefix=in.readNBytes(offset);}
                try{model.install(root,new ByteArrayInputStream(prefix),p->{});throw new AssertionError("Truncated archive accepted");}
                catch(IOException expected){if(root.list().length!=0)throw new AssertionError("Incomplete staging cleanup");}
            }
            int[] percent={-1};
            try(InputStream in=new FileInputStream(args[1])){
                model.install(root,in,p->{if(p<=percent[0])throw new AssertionError();percent[0]=p;});
            }
            if(!MultiPack.installed(root)||percent[0]<99)throw new AssertionError();
            try{model.install(root,new ByteArrayInputStream(new byte[0]),p->{});throw new AssertionError("Replaced installed pack");}
            catch(IOException expected){if(!MultiPack.installed(root))throw new AssertionError();}
            System.out.println("PASS: Multi tar, size and digest checks, progress, truncated files, existing pack preserved");
        }finally{MultiPack.clean(new File(root,MultiPack.ID));MultiPack.clean(root);}
    }
}
