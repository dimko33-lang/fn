package app.fnsquared.updater;

import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import java.io.*;
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;

/** A single read-only pipe. No network address, request body or filename from clients. */
public final class ModelStream extends ContentProvider {
    private static final String APP="app.fnsquared.voice";
    private static final String URL_MULTI="https://huggingface.co/Tdhdcd/gigaam-multilingual-v2-rnnt-stream-int8-onnx/resolve/286bde65b08e42a7219a9c46b0dc4f7636703fa1/gigaam-multilingual-v2-rnnt-stream-int8.tar";
    public boolean onCreate(){return true;}
    @Override public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{
        if(!APP.equals(getCallingPackage()) || getContext().getPackageManager().checkSignatures(Binder.getCallingUid(),android.os.Process.myUid())!=PackageManager.SIGNATURE_MATCH)
            throw new SecurityException();
        if(!"r".equals(mode) || !"content://app.fnsquared.updater.models/multi-v2-int8-1".equals(uri.toString()))throw new FileNotFoundException();
        return openPipeHelper(uri,"application/octet-stream",null,null,(fd,u,m,o,args)->{
            HttpsURLConnection c=null;
            try(OutputStream out=new ParcelFileDescriptor.AutoCloseOutputStream(fd)){
                c=(HttpsURLConnection)new URL(URL_MULTI).openConnection();
                c.setConnectTimeout(20000);c.setReadTimeout(60000);c.setUseCaches(false);
                c.setRequestProperty("Accept-Encoding","identity");
                if(c.getResponseCode()!=200 || !"https".equals(c.getURL().getProtocol()))return;
                try(InputStream in=c.getInputStream()){
                    byte[] buf=new byte[65536];int left=801853440;
                    for(int n;(n=in.read(buf))!=-1;){if(n>left)return;out.write(buf,0,n);left-=n;}
                }
            }catch(IOException ignored){/* Truncated transfers fail size and digest checks in the client. */}
            finally{if(c!=null)c.disconnect();}
        });
    }
    public String getType(Uri u){return null;}
    public Cursor query(Uri u,String[] p,String s,String[] a,String order){throw new UnsupportedOperationException();}
    public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
    public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
}
