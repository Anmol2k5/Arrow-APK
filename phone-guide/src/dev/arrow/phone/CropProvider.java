package dev.arrow.phone;
import android.content.*;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.provider.OpenableColumns;
import java.io.*;
import java.util.UUID;
public final class CropProvider extends ContentProvider {
 private static Uri active;
 private static byte[] data;
 private static long expires;
 static String authority(Context c){ return c.getPackageName()+".crop"; }
 static synchronized Uri prepare(Context c,byte[] png) {
  if(png==null||png.length==0||png.length>8_000_000) throw new IllegalArgumentException("Crop is too large");
  clear(c);
  active=new Uri.Builder().scheme("content").authority(authority(c)).appendPath("crop").appendPath(UUID.randomUUID().toString()).build();
  expires=SystemClock.elapsedRealtime()+120_000; data=png; return active;
 }
 static synchronized void clear(Context context) {
  if(active!=null) context.revokeUriPermission(active,Intent.FLAG_GRANT_READ_URI_PERMISSION);
  active=null; data=null; expires=0;
 }
 static synchronized void clearIf(Context c,Uri uri){ if(uri!=null&&uri.equals(active)) clear(c); }
 private static synchronized byte[] snapshot(Uri uri) {
  if(!uri.equals(active)||SystemClock.elapsedRealtime()>=expires) return null; return data;
 }
 @Override public boolean onCreate(){return true;}
 @Override public String getType(Uri uri){return snapshot(uri)==null?null:"image/png";}
 @Override public Cursor query(Uri uri,String[] columns,String sel,String[] args,String sort){
  byte[] b=snapshot(uri); if(b==null) throw new SecurityException("Crop expired");
  String[] chosen=columns==null?new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE}:columns;
  MatrixCursor cursor=new MatrixCursor(chosen);
  Object[] row=new Object[chosen.length];
  for(int i=0;i<chosen.length;i++) row[i]=OpenableColumns.DISPLAY_NAME.equals(chosen[i])?"arrow-crop.png":OpenableColumns.SIZE.equals(chosen[i])?b.length:null;
  cursor.addRow(row); return cursor;
 }
 @Override public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException {
  byte[] b=snapshot(uri); if(!"r".equals(mode)||b==null) throw new FileNotFoundException("Crop expired");
  return openPipeHelper(uri,"image/png",null,b,(write, u, t, opts, bytes)->{
   try(OutputStream out=new ParcelFileDescriptor.AutoCloseOutputStream(write)){out.write(bytes);}catch(IOException ignored){}
  });
 }
 @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
 @Override public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
 @Override public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
}
