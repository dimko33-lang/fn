package app.fnsquared.updater;
import android.content.*;
import android.net.Uri;
import android.database.*;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;

/** Read-only grant to the system installer for one verified APK only. */
public final class PackageFile extends ContentProvider {
    static final Uri URI=Uri.parse("content://app.fnsquared.updater.file/Fn.apk");
    static File target(Context context){return new File(context.getCacheDir(),"verified.apk");}
    public boolean onCreate(){return true;}
    public String getType(Uri uri){return URI.equals(uri)?"application/vnd.android.package-archive":null;}
    public ParcelFileDescriptor openFile(Uri uri,String mode) throws FileNotFoundException {
        if(!URI.equals(uri)||!"r".equals(mode))throw new FileNotFoundException();
        return ParcelFileDescriptor.open(target(getContext()),ParcelFileDescriptor.MODE_READ_ONLY);
    }
    public Cursor query(Uri uri,String[] columns,String s,String[] args,String order){
        if(!URI.equals(uri))return null;
        MatrixCursor c=new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE});
        c.addRow(new Object[]{"Fn.apk",target(getContext()).length()});return c;
    }
    public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
    public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
}
