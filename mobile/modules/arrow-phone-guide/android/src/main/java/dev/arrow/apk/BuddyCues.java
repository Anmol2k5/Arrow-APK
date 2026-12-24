package dev.arrow.apk;

import android.content.Context;
import android.os.Handler;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;
import java.util.Locale;

/** Never synthesize transcripts, agent content or screen text. */
final class BuddyCues {
    private TextToSpeech engine;
    private boolean ready;
    BuddyCues(Context context, Handler main, BuddyPreferences preferences) {
        if (!preferences.spoken()) return;
        Locale language=Locale.forLanguageTag(preferences.language());
        try {
            engine=new TextToSpeech(context,status->main.post(()->{
                if (engine==null || status!=TextToSpeech.SUCCESS) return;
                try {
                    for (Voice v:engine.getVoices()) {
                        if (!v.isNetworkConnectionRequired() && v.getLocale().getLanguage().equals(language.getLanguage())
                            && engine.setVoice(v)==TextToSpeech.SUCCESS) { ready=true; break; }
                    }
                } catch (RuntimeException unavailable) { ready=false; }
            }));
        } catch (RuntimeException unavailable) { ready=false; }
    }
    void result(boolean verified){
        if (ready) engine.speak(verified?"Done":"Request sent",TextToSpeech.QUEUE_FLUSH,null,"buddy-status");
    }
    void interrupt(){ if (ready) engine.stop(); }
    void close(){ready=false;if(engine!=null){engine.stop();engine.shutdown();engine=null;}}
}
