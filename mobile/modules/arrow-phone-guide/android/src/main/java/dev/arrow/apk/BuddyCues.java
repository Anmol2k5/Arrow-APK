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
    private String preferred="en",reply="en";
    private final boolean automatic;
    private final java.util.Map<String,Voice> voices=new java.util.HashMap<>();
    BuddyCues(Context context, Handler main, BuddyPreferences preferences) {
        automatic=preferences.automatic();
        if (!preferences.spoken()) return;
        Locale language=Locale.forLanguageTag(preferences.language());
        preferred=reply=language.getLanguage();
        try {
            engine=new TextToSpeech(context,status->main.post(()->{
                if (engine==null || status!=TextToSpeech.SUCCESS) return;
                try {
                    for (Voice v:engine.getVoices()) {
                        String code=v.getLocale().getLanguage();
                        if(!v.isNetworkConnectionRequired() && ("en".equals(code)||"hi".equals(code)) &&
                            !v.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)){
                            Voice prior=voices.get(code);
                            if(prior==null || prior.getQuality()<v.getQuality())voices.put(code,v);
                        }
                    }
                    ready=!voices.isEmpty();
                } catch (RuntimeException unavailable) { ready=false; }
            }));
        } catch (RuntimeException unavailable) { ready=false; }
    }
    void heard(String words){
        reply=automatic?BuddyTurnLog.language(words,preferred):preferred;
    }
    void result(BuddyTurnLog.Outcome outcome){
        if(!ready || engine==null)return;
        String style=reply;
        Voice voice=voices.get("mix".equals(style)?"hi":style);
        if(voice==null && automatic){style=preferred;voice=voices.get(style);}
        if(voice==null)return;
        try {
            if(engine.setVoice(voice)!=TextToSpeech.SUCCESS || engine.getVoice()==null ||
                engine.getVoice().isNetworkConnectionRequired() || !voice.getName().equals(engine.getVoice().getName()))return;
            engine.speak(outcome.say(style),TextToSpeech.QUEUE_FLUSH,null,"buddy-status");
        }catch(RuntimeException unavailable){ready=false;}
    }
    void interrupt(){
        if (engine!=null) try { engine.stop(); } catch (RuntimeException ignored) {}
    }
    void close(){
        interrupt();
        ready=false;
        if (engine!=null) try { engine.shutdown(); } catch (RuntimeException ignored) {}
        engine=null;
    }
}
