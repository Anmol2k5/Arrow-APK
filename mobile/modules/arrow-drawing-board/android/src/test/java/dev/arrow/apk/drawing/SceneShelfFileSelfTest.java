package dev.arrow.apk.drawing;

import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;

public class SceneShelfFileSelfTest {
    interface Work { void run() throws Exception; }
    static void rejects(Work action) throws Exception {
        try {action.run();}catch(IOException expected){return;}throw new AssertionError("expected I/O error");
    }
    public static void main(String[] args) throws Exception {
        File dir=Files.createTempDirectory("arrow-fixture-shelf").toFile();
        File f=new File(dir,"arrow-universal-scenes-v1.json"),stage=new File(f.getPath()+".staging");
        String v1="{\"version\":1,\"draft\":null,\"projects\":[]}",v2=v1.replace(":1",":2");
        byte[] next=v2.getBytes(StandardCharsets.UTF_8);
        try {
            assert SceneShelfFile.read(f)==null;
            Files.writeString(f.toPath(),v1); // real on-disk legacy file
            Files.writeString(stage.toPath(),"partial last write");
            assert v1.equals(SceneShelfFile.read(f)); // staging debris never becomes the shelf
            rejects(()->SceneShelfFile.save(f,next,(file,b)->{Files.write(file.toPath(),new byte[]{'{'});
                throw new IOException("ENOSPC (injected)");}));
            assert !stage.exists() && v1.equals(SceneShelfFile.read(f));
            rejects(()->SceneShelfFile.save(f,next,(file,b)->Files.write(file.toPath(),new byte[]{1,2})));
            assert v1.equals(SceneShelfFile.read(f));
            SceneShelfFile.save(f,next);
            assert v2.equals(SceneShelfFile.read(f)) && !stage.exists();
            assert v2.equals(SceneShelfFile.read(SceneShelfFile.recovery(f)));
            SceneShelfFile.save(f,(v2+" ").getBytes(StandardCharsets.UTF_8));
            assert (v2+" ").equals(SceneShelfFile.read(SceneShelfFile.recovery(f))); // exact latest, no older snapshot
            SceneShelfFile.save(f,next);
            rejects(()->SceneShelfFile.save(f,new byte[2_000_001]));
            assert v2.equals(SceneShelfFile.read(f));
            byte[] corrupt={(byte)0xc3,0x28};
            Files.write(f.toPath(),corrupt);rejects(()->SceneShelfFile.read(f));
            assert java.util.Arrays.equals(corrupt, Files.readAllBytes(f.toPath()));
            assert v2.equals(SceneShelfFile.read(SceneShelfFile.recovery(f)));
            System.out.println("Scene shelf: legacy upgrade, process interruption, low-space/short writes, size caps and corrupt bytes passed (host).");
        }finally {Files.deleteIfExists(stage.toPath());Files.deleteIfExists(f.toPath());Files.deleteIfExists(SceneShelfFile.recovery(f).toPath());Files.deleteIfExists(dir.toPath());}
    }
}
