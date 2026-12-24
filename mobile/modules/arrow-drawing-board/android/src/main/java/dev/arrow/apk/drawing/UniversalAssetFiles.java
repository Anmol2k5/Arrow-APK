package dev.arrow.apk.drawing;

import android.content.Context;
import android.util.AtomicFile;
import java.io.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.regex.Pattern;

/** App-private static art cache. Ingress is via the system picker only; rendering accepts
 * a SHA-256 handle, never a URI, filename, path or URL. LRU constrained by bytes and count. */
public final class UniversalAssetFiles {
    private UniversalAssetFiles(){}
    static final long MAX_CACHE=24L*1024*1024;static final int MAX_FILES=12;
    private static final Pattern ID=Pattern.compile("[0-9a-f]{64}"),FILE=Pattern.compile("[0-9a-f]{64}\\.glb");
    private static final Object LOCK=new Object();
    private static File directory(Context c)throws IOException{
        File root=c.getNoBackupFilesDir().getCanonicalFile(); File d=new File(root,"arrow-static-assets-v1");
        if(!d.isDirectory()&&!d.mkdir())throw new IOException("Private asset storage is unavailable");
        if(!d.equals(d.getCanonicalFile()))throw new IOException("Invalid private asset folder");
        return d;
    }
    private static File entry(File d,String id)throws IOException{
        if(id==null||!ID.matcher(id).matches())throw new IllegalArgumentException("Invalid local asset");
        File f=new File(d,id+".glb");if(!f.equals(f.getCanonicalFile()))throw new IOException("Invalid local asset");
        return f;
    }
    static String sha(byte[] data){
        try{byte[] hash=MessageDigest.getInstance("SHA-256").digest(data);char[] out=new char[64],hex="0123456789abcdef".toCharArray();
            for(int i=0;i<hash.length;i++){out[2*i]=hex[(hash[i]>>>4)&15];out[2*i+1]=hex[hash[i]&15];}return new String(out);
        }catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    static byte[] bounded(InputStream input,int limit)throws IOException{
        try(InputStream in=input){ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] block=new byte[16384];
            int n;while((n=in.read(block))!=-1){if(n==0||out.size()+n>limit)throw new IOException("Invalid asset size");out.write(block,0,n);}return out.toByteArray();}
    }
    private static File[] files(File d)throws IOException{
        File[] items=d.listFiles(f->FILE.matcher(f.getName()).matches()&&f.isFile());
        if(items==null)throw new IOException("Could not list assets");Arrays.sort(items,Comparator.comparingLong(File::lastModified));return items;
    }
    public static byte[] read(Context context,String id)throws IOException{
        byte[] data;synchronized(LOCK){File f=entry(directory(context),id);data=bounded(new AtomicFile(f).openRead(),UniversalAssetGuard.MAX_INPUT);
            if(!sha(data).equals(id)){new AtomicFile(f).delete();throw new IOException("Cached asset damaged");}
            f.setLastModified(System.currentTimeMillis());}
        return UniversalAssetGuard.inspect(data).glb;
    }
    static String store(Context context,UniversalAssetGuard.Verified asset)throws IOException{
        byte[] bytes=asset.glb;String id=sha(bytes);synchronized(LOCK){
            File d=directory(context),f=entry(d,id);
            if(f.exists()){byte[] prev=bounded(new AtomicFile(f).openRead(),UniversalAssetGuard.MAX_INPUT);if(sha(prev).equals(id)){
                f.setLastModified(System.currentTimeMillis());return id;}}
            AtomicFile atom=new AtomicFile(f);FileOutputStream stream=atom.startWrite();
            try{stream.write(bytes);atom.finishWrite(stream);}catch(IOException|RuntimeException e){atom.failWrite(stream);throw e;}
            if(!sha(bounded(atom.openRead(),UniversalAssetGuard.MAX_INPUT)).equals(id)){atom.delete();throw new IOException("Asset changed during save");}
            File[] items=files(d);long total=0;int count=items.length;for(File x:items)total+=x.length();
            for(File x:items)if((count>MAX_FILES||total>MAX_CACHE)&&!x.equals(f)){
                long size=x.length();new AtomicFile(x).delete();if(x.exists())throw new IOException("Could not evict asset");total-=size;count--;}
        }return id;
    }
    public static List<Map<String,Object>> list(Context c)throws IOException{synchronized(LOCK){
        File[] items=files(directory(c));List<Map<String,Object>> rows=new ArrayList<>();
        for(int i=items.length-1;i>=0&&rows.size()<MAX_FILES;i--){File f=items[i];Map<String,Object> row=new HashMap<>();
            row.put("id",f.getName().substring(0,64));row.put("bytes",(int)f.length());rows.add(row);}return rows;
    }}
    public static void clear(Context c)throws IOException{synchronized(LOCK){for(File f:files(directory(c))){
        new AtomicFile(f).delete();if(f.exists())throw new IOException("Could not clear asset");}}}
}
