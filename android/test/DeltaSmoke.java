import app.fnsquared.updater.Delta;
import java.io.*;
import java.nio.file.*;

/** java DeltaSmoke old.apk patch.fnd SHA256 signed.apk */
public class DeltaSmoke {
    static void reject(File source,byte[] input,File out,String sha) throws Exception {
        try{Delta.apply(source,new ByteArrayInputStream(input),out,sha);}
        catch(IOException expected){return;}
        throw new AssertionError("accepted invalid data");
    }
    public static void main(String[] args)throws Exception {
        File old=new File(args[0]),out=File.createTempFile("fn-test-",".apk");
        byte[] patch=Files.readAllBytes(Paths.get(args[1]));
        try{
            Delta.apply(old,new ByteArrayInputStream(patch),out,args[2]);
            if(Files.mismatch(out.toPath(),Paths.get(args[3]))!=-1)throw new AssertionError("not identical");
            reject(new File(args[3]),patch,out,args[2]);
            reject(old,patch,out,"wrong");
            patch[patch.length/2]^=1;reject(old,patch,out,args[2]);
            System.out.println("PASS "+old+": exact APK; rejected wrong base, target and corrupt patch");
        }finally{out.delete();}
    }
}
