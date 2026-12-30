package dev.arrow.apk;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.speech.RecognizerIntent;
import android.content.Intent;
import android.widget.*;
import java.util.*;

final class BuddyPreferences {
    private final SharedPreferences prefs;
    BuddyPreferences(Context context){ prefs=context.getSharedPreferences("wake-local",0); }

    int timeout(){return BuddySession.timeout(prefs.getInt("turnSeconds",12));}
    boolean navigationStop(){return prefs.getBoolean("navigationStopMic",false);}
    boolean extendedNavigationStop(){return navigationStop()&&prefs.getBoolean("navigationStopMicExtended",false);}
    boolean navigationCorrections(){return navigationStop()&&prefs.getBoolean("navigationCorrectionMic",false);}
    boolean longerConversation(){return prefs.getBoolean("longerLocalConversation",false);}
    boolean spoken(){return prefs.getBoolean("spokenStatus",false);}
    boolean automatic(){
        String mode=prefs.getString("buddyLocale","auto");
        return "auto".equals(mode)||"mixed".equals(mode);
    }
    String language(){
        String code=prefs.getString("buddyLocale","auto");
        if ("mixed".equals(code)) return "en-IN";
        if (!"auto".equals(code)) return code;
        Locale device=Locale.getDefault();
        return "hi".equals(device.getLanguage())?"hi-IN":"en".equals(device.getLanguage())?device.toLanguageTag():"en-US";
    }
    void configure(Intent intent, boolean local){
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE,language());
        if (local && Build.VERSION.SDK_INT>=34 && automatic()){
            ArrayList<String> pair=new ArrayList<>(Arrays.asList("en-IN","hi-IN"));
            if(!pair.contains(language()))pair.add(language());
            intent.putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_DETECTION,true)
                .putStringArrayListExtra(RecognizerIntent.EXTRA_LANGUAGE_DETECTION_ALLOWED_LANGUAGES,pair)
                .putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_SWITCH,RecognizerIntent.LANGUAGE_SWITCH_BALANCED)
                .putStringArrayListExtra(RecognizerIntent.EXTRA_LANGUAGE_SWITCH_ALLOWED_LANGUAGES,pair);
        }
    }
    void addTo(LinearLayout parent){
        Context context=parent.getContext();
        TextView label=new TextView(context);
        label.setText("Buddy speech · Auto and Hinglish switch languages on supported Android 14+ devices. Install both offline languages.");
        parent.addView(label);
        RadioGroup group=new RadioGroup(context);
        parent.addView(group);
        String[] tags={"auto","en-IN","hi-IN","mixed"};
        String[] labels={"Auto · English / हिन्दी","English (India)","हिन्दी","Hinglish"};
        for(int i=0;i<tags.length;i++){
            String tag=tags[i];
            RadioButton button=new RadioButton(context);
            button.setText(labels[i]);
            group.addView(button);
            button.setChecked(tag.equals(prefs.getString("buddyLocale","auto")));
            button.setOnCheckedChangeListener((v,on)->{if(on)prefs.edit().putString("buddyLocale",tag).apply();});
        }
        TextView hint=new TextView(context);
        hint.setText("Listening limit per turn · silence can end a turn sooner");
        parent.addView(hint);
        RadioGroup limits=new RadioGroup(context);
        limits.setOrientation(RadioGroup.HORIZONTAL);
        parent.addView(limits);
        for(int seconds:new int[]{8,12,20}){
            RadioButton button=new RadioButton(context);
            button.setText(seconds+" s");
            limits.addView(button);
            button.setChecked(timeout()==seconds*1000);
            button.setOnCheckedChangeListener((v,on)->{if(on)prefs.edit().putInt("turnSeconds",seconds).apply();});
        }
        CheckBox more=new CheckBox(context);
        more.setText("Longer local Keep talking: up to 16 turns or 8 minutes. Silence or Stop ends the conversation. Applies to new sessions; off by default.");
        more.setChecked(longerConversation());
        more.setOnCheckedChangeListener((v,on)->prefs.edit().putBoolean("longerLocalConversation",on).apply());
        parent.addView(more);
        CheckBox voice=new CheckBox(context);
        voice.setText("Speak brief status cues offline (next start)");
        voice.setChecked(spoken());
        voice.setOnCheckedChangeListener((v,on)->prefs.edit().putBoolean("spokenStatus",on).apply());
        parent.addView(voice);
        CheckBox interrupt=new CheckBox(context);
        interrupt.setText("During a reviewed Buddy navigation, listen on this phone for Stop for up to 8 seconds. Stop only unless corrections below are also enabled. Off by default.");
        interrupt.setChecked(navigationStop());
        parent.addView(interrupt);
        CheckBox correction=new CheckBox(context);
        correction.setText("Also understand Wait or “Actually, go to …” in that same short local window. A new destination needs a fresh tap to approve. Off by default.");
        correction.setChecked(navigationCorrections());correction.setEnabled(navigationStop());
        correction.setOnCheckedChangeListener((v,on)->prefs.edit().putBoolean("navigationCorrectionMic",on).apply());
        CheckBox extended=new CheckBox(context);
        extended.setText("After that first window, keep listening locally for Stop only during this task (up to 90 seconds, with short gaps). Other speech ends listening. Tap Buddy to cancel at any time.");
        extended.setEnabled(navigationStop());extended.setChecked(extendedNavigationStop());
        extended.setOnCheckedChangeListener((v,on)->prefs.edit().putBoolean("navigationStopMicExtended",on&&navigationStop()).apply());
        interrupt.setOnCheckedChangeListener((v,on)->{
            if(!on)extended.setChecked(false);
            extended.setEnabled(on);
            prefs.edit().putBoolean("navigationStopMic",on).apply();
            if(!on)correction.setChecked(false);
            correction.setEnabled(on);
        });
        parent.addView(correction);parent.addView(extended);
        TextView recovery=new TextView(context);
        recovery.setText("Mic blocked? Close Camera or other recorders, enable Android microphone access and Arrow’s microphone permission, then reopen Arrow and tap Start.");
        parent.addView(recovery);
    }
}
