package app.fnsquared.voice;

import java.io.*;
import java.security.*;
import java.util.function.IntConsumer;
import java.nio.charset.StandardCharsets;
import org.json.*;

/** Never extract paths or trust sizes from the network. Only install a complete pinned pack. */
final class MultiPack {
    static final String ID="multi-v2-int8-1";
    private static String hex(byte[] data){
        StringBuilder s=new StringBuilder();
        for(byte b:data)s.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
        return s.toString();
    }
    private final JSONObject info;
    MultiPack(InputStream manifest)throws Exception{
        ByteArrayOutputStream data=new ByteArrayOutputStream();byte[] buf=new byte[4096];
        for(int n;(n=manifest.read(buf))!=-1;)data.write(buf,0,n);
        info=new JSONObject(data.toString("UTF-8"));
        if(!ID.equals(info.getString("id")))throw new IOException();
    }
    static boolean installed(File root){return new File(new File(root,ID),"ready").isFile();}
    static void clean(File folder)throws IOException{
        File[] files=folder.listFiles();if(files!=null)for(File f:files)if(!f.delete())throw new IOException();
        if(folder.exists()&&!folder.delete())throw new IOException();
    }
    void install(File root,InputStream input,IntConsumer progress)throws Exception{
        File dest=new File(root,ID),tmp=new File(root,ID+".part");
        if(dest.exists())throw new IOException();
        clean(tmp);
        int size=info.getInt("size"),last=-1,read=0;
        if(root.getUsableSpace()<size+32000000 || !tmp.mkdir())throw new IOException();
        try{
            MessageDigest archive=MessageDigest.getInstance("SHA-256");
            DataInputStream in=new DataInputStream(new DigestInputStream(input,archive));
            byte[] buf=new byte[65536];JSONArray files=info.getJSONArray("files");
            for(int i=0;i<files.length();i++){
                JSONArray spec=files.getJSONArray(i);String name=spec.getString(0);int length=spec.getInt(1);
                in.readFully(buf,0,512);read+=512;
                if(!name.equals(new String(buf,0,100,StandardCharsets.US_ASCII).trim()) || buf[156]!='0')throw new IOException();
                MessageDigest hash=MessageDigest.getInstance("SHA-256");
                try(FileOutputStream file=new FileOutputStream(new File(tmp,name))){
                    for(int left=length;left>0;){
                        int n=Math.min(left,buf.length);in.readFully(buf,0,n);hash.update(buf,0,n);file.write(buf,0,n);left-=n;read+=n;
                        int percent=(int)(100L*read/size);if(last!=percent){last=percent;progress.accept(last);}
                    }
                }
                if(!hex(hash.digest()).equals(spec.getString(2)))throw new IOException();
                int padding=(512-length%512)%512;in.readFully(buf,0,padding);read+=padding;
            }
            while(read<size){int n=Math.min(size-read,buf.length);in.readFully(buf,0,n);read+=n;}
            if(in.read()!=-1 || !hex(archive.digest()).equals(info.getString("sha256")))throw new IOException();
            if(!new File(tmp,"ready").createNewFile() || !tmp.renameTo(dest))throw new IOException();
        }finally{if(tmp.exists())clean(tmp);}
    }
}
