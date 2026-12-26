package dev.arrow.apk.drawing;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Same-directory checked rename on Android's private Linux filesystem. Keep the v1 filename so
 * installed users get an in-place schema upgrade, without retaining deleted projects in a backup. */
final class SceneShelfFile {
    static final int MAX_BYTES=2_000_000;
    interface Writer { void write(File staged,byte[] data) throws IOException; }
    private static final Writer DISK=(staged,data)->{
        try(FileOutputStream out=new FileOutputStream(staged)){out.write(data);out.getFD().sync();}
    };
    private SceneShelfFile(){}
    static String read(File f) throws IOException {
        if(!f.exists())return null;
        return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(readBytes(f))).toString();
    }
    private static byte[] readBytes(File f) throws IOException {
        if(f.length()>MAX_BYTES)throw new IOException("Library exceeds supported storage limit.");
        try(InputStream in=new FileInputStream(f);ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] block=new byte[8192];int n;
            while((n=in.read(block))!=-1){if(n==0||out.size()+n>MAX_BYTES)throw new IOException("Invalid library size.");out.write(block,0,n);}
            return out.toByteArray();
        }
    }
    static File recovery(File f){return new File(f.getParentFile(),f.getName()+".recovery");}
    static void save(File f,byte[] bytes) throws IOException {save(f,bytes,DISK);}
    static void save(File f,byte[] bytes,Writer writer) throws IOException {
        if(bytes.length<2||bytes.length>MAX_BYTES)throw new IOException("Invalid library size.");
        File parent=f.getParentFile();if(parent==null)throw new IOException("No library directory.");
        File staged=new File(parent,f.getName()+".staging"); // private; all callers share the process lock
        try {
            writer.write(staged,bytes);
            if(!Arrays.equals(bytes,readBytes(staged)))throw new IOException("Incomplete library save.");
            File mirror=recovery(f);
            // Never leave an older recovery snapshot containing a subsequently deleted project.
            if(mirror.exists()&&!mirror.delete())throw new IOException("Could not retire old recovery copy.");
            if(!staged.renameTo(f))throw new IOException("Could not commit library save.");
            try {
                DISK.write(staged,bytes);
                if(Arrays.equals(bytes,readBytes(staged)))staged.renameTo(mirror);
            }catch(IOException ignored){/* The primary is committed; a second-copy space failure is nonfatal. */}
        } finally { if(staged.exists())staged.delete(); }
    }
}
