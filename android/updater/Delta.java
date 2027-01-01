package app.fnsquared.updater;
import java.io.*;
import java.security.*;
import java.util.zip.InflaterInputStream;

/** FND1: SHA-256 of source and result, then big-endian literal/copy records. No paths or commands. */
public final class Delta {
    static String hex(byte[] bytes){
        StringBuilder s=new StringBuilder();
        for(byte b:bytes)s.append(Integer.toHexString((b&255)+256).substring(1));
        return s.toString();
    }
    public static void apply(File source,InputStream input,File dest,String expected) throws Exception {
        final int limit=512*1024*1024;
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        byte[] buf=new byte[128*1024],base=new byte[32],target=new byte[32];
        try(RandomAccessFile from=new RandomAccessFile(source,"r");
            DataInputStream in=new DataInputStream(new BufferedInputStream(new InflaterInputStream(input)));
            OutputStream out=new DigestOutputStream(new FileOutputStream(dest),sha)){
            if(in.readInt()!=0x464e4431 || from.length()>limit)throw new IOException("format");
            in.readFully(base);in.readFully(target);
            if(!expected.equals(hex(target)))throw new IOException("target");
            for(int n;(n=from.read(buf))!=-1;)sha.update(buf,0,n);
            if(!MessageDigest.isEqual(base,sha.digest()))throw new IOException("base");
            long total=0,literals=0;
            for(int i=0;;i++){
                int data=in.readInt(),offset=in.readInt(),copy=in.readInt();
                total+=(long)data+copy;literals+=data;
                if(i>4096 || data<0 || offset<0 || copy<0 || (long)offset+copy>from.length() || total>limit || literals>32*1024*1024)throw new IOException("range");
                while(data>0){int n=Math.min(data,buf.length);in.readFully(buf,0,n);out.write(buf,0,n);data-=n;}
                if(copy==0)break;
                from.seek(offset);
                while(copy>0){int n=Math.min(copy,buf.length);from.readFully(buf,0,n);out.write(buf,0,n);copy-=n;}
            }
            if(in.read()!=-1 || !MessageDigest.isEqual(target,sha.digest()))throw new IOException("result");
        }
    }
}
