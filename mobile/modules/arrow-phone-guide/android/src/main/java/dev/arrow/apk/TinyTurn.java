package dev.arrow.apk;

import android.content.Context;
import android.os.*;
import android.speech.*;
import java.io.File;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.Executors;
import static dev.arrow.apk.TinyModels.Pack.*;

final class TinyTurn implements AutoCloseable {
    private static final java.util.concurrent.ExecutorService worker=Executors.newSingleThreadExecutor(
        r->new Thread(r,"Arrow-offline-voice"));
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final Context context;
    private final int mode;
    private final long epoch=ArrowIslandSessions.stopEpoch();
    private volatile boolean cancelled;
    private volatile WakeMic mic;

    TinyTurn(Context context,int mode){
        this.context=context.getApplicationContext();
        this.mode=mode;
    }
    private boolean active(){return !cancelled&&epoch==ArrowIslandSessions.stopEpoch();}
    private void post(Runnable callback){ui.post(()->{if(active())callback.run();});}
    @Override public void close(){
        cancelled=true;
        WakeMic current=mic;
        if(current!=null)current.close();
        WakeMic.releaseExternal(this);
    }
    private boolean load(int language){
        File model=(language==TinyModels.HI?HINDI:ENGLISH).file(context);
        return TinySpeech.begin(model.getAbsolutePath(),VAD.file(context).getAbsolutePath(),language==TinyModels.HI);
    }
    void start(RecognitionListener listener,int timeoutMs){
        worker.execute(()->{
            if(!active())return;
            boolean loaded=false;
            int error=SpeechRecognizer.ERROR_AUDIO;
            String text=null;
            try{
                TinySpeech speech=new TinySpeech();
                if(mode!=TinyModels.AUTO && !(loaded=load(mode)))throw new IllegalStateException();
                if(!active())return;
                try(WakeMic recorder=WakeMic.openOwned(context,this)){
                    mic=recorder;
                    if(!active())return;
                    post(()->listener.onReadyForSpeech(null));
                    short[] block=new short[800];
                    short[] prefix=loaded?null:new short[96000];
                    int count=0;
                    boolean signalled=false;
                    long deadline=SystemClock.elapsedRealtime()+timeoutMs;
                    while(active() && SystemClock.elapsedRealtime()<deadline){
                        if(!recorder.block(block)||recorder.silenced())throw new IllegalStateException();
                        if(!active())return;
                        if(!loaded){
                            System.arraycopy(block,0,prefix,count,block.length);
                            count+=block.length;
                            if(count%32000!=0)continue;
                            int language=TinySpeech.identify(Files.readAllBytes(LID.file(context).toPath()),
                                Files.readAllBytes(VAD.file(context).toPath()),prefix,count);
                            if(language==-2){
                                if(count<64000)continue;
                                error=SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE;
                                break;
                            }
                            if(language==0 && count<prefix.length)continue;
                            if(language<=0){error=SpeechRecognizer.ERROR_NO_MATCH;break;}
                            if(!active())return;
                            if(!(loaded=load(language)))throw new IllegalStateException();
                            for(int offset=0;offset<count && active();offset+=block.length){
                                System.arraycopy(prefix,offset,block,0,block.length);
                                speech.feed(block);
                            }
                            Arrays.fill(prefix,(short)0);
                            prefix=null;
                        }else speech.feed(block);
                        if(!signalled&&speech.heard){
                            signalled=true;
                            post(listener::onBeginningOfSpeech);
                        }
                        if(speech.ended&&speech.heard)break;
                    }
                    if(!active())return;
                    // Never send a cut-off instruction when the recording limit expires.
                    if(loaded && speech.ended && speech.heard){
                        post(listener::onEndOfSpeech);
                        speech.feed(null);
                        text=speech.transcript();
                    }
                    if(error!=SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE)error=SpeechRecognizer.ERROR_NO_MATCH;
                }
            }catch(Exception|LinkageError unavailable){
                text=null;
            }finally{
                mic=null;
                if(loaded)TinySpeech.releaseNative();
            }
            if(text==null||text.isBlank()){
                int reason=error;
                post(()->listener.onError(reason));
            }else{
                Bundle result=new Bundle();
                result.putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION,new ArrayList<>(Collections.singletonList(text)));
                post(()->listener.onResults(result));
            }
        });
    }
}
