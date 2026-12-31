package dev.arrow.apk;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.widget.*;
import java.io.*;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.GZIPInputStream;
import javax.net.ssl.HttpsURLConnection;

final class TinyModels {
    static final int OFF=0, EN=1, HI=2, AUTO=3;
    private static final String KEY="tinyAsrV10";
    private static final String BASE="https://raw.githubusercontent.com/dkaraush/tinyasr/c2e03f26442ab2e4b9e14c3919a85eede2f86d84/models/";
    private static final String[] modes={"Android speech","TinyASR English","TinyASR हिन्दी","TinyASR Auto · English / हिन्दी"};
    private static final AtomicBoolean busy=new AtomicBoolean();
    enum Pack {
        VAD("silero_vad.onnx",2204103,"f6f4407b41e05e277e7f5cfd9b9ae957b1dfe763c6076a934734c0b448e09b31"),
        ENGLISH("en-ru-uk.tzf",38257705,"78ab8bfdf294829dcc804ec9403283bb9ce4e69483ea59812c49ea5934b7ee69"),
        HINDI("hi-mr-ur.tzf",42916681,"8b936c34c4aa1857425c016e5e304db87419129d3509835fd539ade5ddd4a133"),
        LID("tinylid.bin",4443098,"fd4535843d26625a3267b5ca269e145007c62188da718672930bb409653e64bc");
        final String name,hash;
        final int bytes;
        Pack(String name,int bytes,String hash){this.name=name;this.bytes=bytes;this.hash=hash;}
        File file(Context c){return new File(c.getNoBackupFilesDir(),"tiny10-"+name);}
        boolean needed(int mode){return mode==AUTO||this==VAD||this==ENGLISH&&mode==EN||this==HINDI&&mode==HI;}
        void install(Context c,AtomicBoolean cancel)throws Exception{
            File target=file(c);
            if(target.length()==bytes)return;
            File tmp=File.createTempFile("asr",".part",c.getNoBackupFilesDir());
            HttpsURLConnection connection=(HttpsURLConnection)new URL(BASE+name+".gz").openConnection();
            try{
                connection.setInstanceFollowRedirects(false);
                connection.setUseCaches(false);
                connection.setRequestProperty("Accept-Encoding","identity");
                connection.setConnectTimeout(12000);
                connection.setReadTimeout(15000);
                if(connection.getResponseCode()!=200)throw new IOException();
                MessageDigest sha=MessageDigest.getInstance("SHA-256");
                int size=0;
                try(InputStream in=new GZIPInputStream(connection.getInputStream(),32768);
                    OutputStream out=new FileOutputStream(tmp)){
                    byte[] buffer=new byte[32768];
                    for(int n;(n=in.read(buffer))!=-1;){
                        if(cancel.get()||(size+=n)>bytes)throw new IOException();
                        out.write(buffer,0,n);
                        sha.update(buffer,0,n);
                    }
                }
                StringBuilder digest=new StringBuilder();
                for(byte b:sha.digest())digest.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
                if(size!=bytes||!hash.contentEquals(digest)||cancel.get())throw new IOException();
                Files.move(tmp.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE);
            }finally{connection.disconnect();tmp.delete();}
        }
    }
    static int selected(Context c){
        int mode=c.getSharedPreferences("wake-local",0).getInt(KEY,OFF);
        if(mode<EN||mode>AUTO)return OFF;
        for(Pack p:Pack.values())if(p.needed(mode)&&p.file(c).length()!=p.bytes)return OFF;
        return mode;
    }
    static void addTo(Activity a,LinearLayout parent){
        if(!java.util.Arrays.asList(android.os.Build.SUPPORTED_ABIS).contains("arm64-v8a"))return;
        SharedPreferences prefs=a.getSharedPreferences("wake-local",0);
        Button button=new Button(a);
        Runnable refresh=()->button.setText("Offline voice · "+modes[selected(a)]);
        refresh.run();
        parent.addView(button);
        button.setOnClickListener(v->new AlertDialog.Builder(a).setTitle("Buddy offline voice")
            .setItems(new String[]{"Android speech","English · up to 34 MiB","हिन्दी · up to 33 MiB",
                "Auto · up to 68 MiB","Remove TinyASR downloads"},(dialog,mode)->{
                if(busy.get())return;
                if(mode==OFF||mode==4){
                    prefs.edit().remove(KEY).apply();
                    if(mode==4)for(Pack p:Pack.values())p.file(a).delete();
                    refresh.run();return;
                }
                new AlertDialog.Builder(a).setTitle(modes[mode])
                    .setMessage("Download missing packs from GitHub. Voice recognition stays on this phone. One language per command. For short commands choose English or हिन्दी. Auto may need a longer phrase. Android speech remains available.")
                    .setNegativeButton("Cancel",null).setPositiveButton("Use offline", (d,w)->{
                        if(!busy.compareAndSet(false,true))return;
                        AtomicBoolean cancel=new AtomicBoolean();
                        AlertDialog progress=new AlertDialog.Builder(a).setTitle("Preparing offline voice")
                            .setMessage("Checking packs…").setNegativeButton("Cancel",(x,y)->cancel.set(true))
                            .setOnCancelListener(x->cancel.set(true)).show();
                        new Thread(()->{
                            boolean success=false;
                            try{
                                for(Pack p:Pack.values())if(p.needed(mode)){
                                    if(cancel.get())return;
                                    a.runOnUiThread(()->{if(progress.isShowing())progress.setMessage("Checking "+p.name);});
                                    p.install(a,cancel);
                                }
                                success=true;
                            }catch(Exception ignored){
                            }finally{
                                boolean ok=success;
                                a.runOnUiThread(()->{
                                    busy.set(false);
                                    if(a.isDestroyed()||a.isFinishing())return;
                                    progress.dismiss();
                                    if(cancel.get())return;
                                    if(ok)prefs.edit().putInt(KEY,mode).apply();
                                    refresh.run();
                                    Toast.makeText(a,ok?"Ready for your next Buddy command":"Download failed. Check network and storage.",Toast.LENGTH_LONG).show();
                                });
                            }
                        },"Arrow-offline-packs").start();
                    }).show();
            }).show());
    }
}
