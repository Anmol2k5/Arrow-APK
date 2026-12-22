package dev.arrow.apk;

import android.content.*;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;

import android.os.*;
import android.speech.*;
import android.view.*;
import android.widget.TextView;
import android.widget.LinearLayout;
import java.util.*;

/** One visible session owned by the foreground microphone service. All callbacks on main. */
final class WakeBuddy implements AutoCloseable {
    private final WakeService service;
    private final WindowManager wm;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final TextView chip;
    private final LinearLayout bar;
    private SpeechRecognizer speech;
    private Runnable resume;
    private boolean closed;
    private long serial;
    private WakeCommand.Target previous;
    boolean followUp;
    void setFollowUp(boolean enabled){
        followUp=enabled;
        if(!enabled&&previous!=null)done("Follow-up off");
    }
    private int dp(int value){return Math.round(value*service.getResources().getDisplayMetrics().density);}
    WakeBuddy(WakeService owner){
        service=owner;
        wm=owner.getSystemService(WindowManager.class);
        chip=new TextView(owner);
        chip.setTextSize(15);chip.setTextColor(0xffffffff);
        chip.setGravity(Gravity.CENTER);chip.setMinHeight(dp(48));chip.setMaxWidth(dp(216));
        chip.setPadding(dp(16),dp(7),dp(16),dp(7));
        GradientDrawable bg=new GradientDrawable();
        bg.setColor(0xff211a3d);bg.setCornerRadius(dp(26));bg.setStroke(dp(1),0xff9385ed);
        bar=new LinearLayout(owner);
        bar.setBackground(bg);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setFilterTouchesWhenObscured(true);
        chip.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        bar.addView(chip);
        TextView stop=new TextView(owner);
        stop.setText("Stop");stop.setTextSize(15);stop.setTextColor(0xffffc3bf);
        stop.setMinHeight(dp(48));stop.setMinWidth(dp(60));stop.setGravity(Gravity.CENTER);
        stop.setPadding(dp(8),0,dp(16),0);
        stop.setContentDescription("Stop Arrow Buddy");
        stop.setOnClickListener(v->WakeService.stop(owner));
        bar.addView(stop);
        chip.setOnClickListener(v->{if(resume!=null)done("Cancelled");else if(!closed)owner.tapToSpeak();});
        WindowManager.LayoutParams lp=new WindowManager.LayoutParams(-2,-2,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_SECURE,
            PixelFormat.TRANSLUCENT);
        lp.gravity=Gravity.TOP|Gravity.END;lp.y=dp(68);lp.x=dp(12);
        idle("Starting");
        wm.addView(bar,lp);
    }
    void idle(String label){
        if(!closed && resume==null)chip.setText("Hey Arrow".equals(label)?"Hey Arrow · Tap to speak":label);
    }
    private boolean permitted(){
        return !closed && chip.isShown() && chip.isAttachedToWindow() && !WakeService.locked(service)
            && service.getSystemService(PowerManager.class).isInteractive()
            && WakeService.allowed(service) && ArrowShortcutOverlayService.allowed(service);
    }
    private void release(){
        SpeechRecognizer old=speech;speech=null;
        if(old!=null)try{old.destroy();}catch(RuntimeException ignored){}
        WakeMic.releaseExternal(this);
    }
    private void done(String message){
        if(closed||resume==null)return;
        serial++;ui.removeCallbacksAndMessages(null);release();
        Runnable next=resume;resume=null;
        previous=null;
        service.reportBuddy(message);
        idle(message);
        ui.postDelayed(next,650);
    }
    void listen(Runnable next){
        previous=null;
        resume=next;
        chip.setText("Getting ready… · Cancel");
        // Allow Android to tear down the previous recording client before starting ASR.
        ui.postDelayed(()->recognize(next,false),300);
    }
    private void recognize(Runnable next,boolean topic){recognize(next,topic,false);}
    private void recognize(Runnable next,boolean topic,boolean retried){
        if(closed)return;
        resume=next;
        if(!permitted()){done("Unlock to talk");return;}
        if(!WakeMic.claimExternal(this)){done("Mic busy");return;}
        final long ticket=++serial;
        chip.setText("↗  Getting ready…  ·  Cancel");
        ui.postDelayed(()->done("Speech timed out"),12000);
        try{
            speech=SpeechRecognizer.createOnDeviceSpeechRecognizer(service);
            speech.setRecognitionListener(new RecognitionListener(){
                private boolean current(){return ticket==serial&&!closed&&speech!=null;}
                private boolean ready;
                private void prompt(){
                    if(!current()||ready)return;
                    ready=true;
                    chip.setText(topic?"●  Say YouTube topic  ·  Cancel":previous!=null?"●  Next command  ·  Cancel":"●  Speak now  ·  Cancel");
                }
                public void onReadyForSpeech(Bundle b){prompt();}
                public void onBeginningOfSpeech(){prompt();}
                public void onRmsChanged(float level){}
                public void onBufferReceived(byte[] data){}
                public void onEndOfSpeech(){}
                public void onPartialResults(Bundle b){}
                public void onEvent(int event,Bundle b){}
                public void onError(int code){
                    if(!current())return;
                    if(!ready&&!retried&&code==SpeechRecognizer.ERROR_RECOGNIZER_BUSY){
                        ui.removeCallbacksAndMessages(null);
                        release();
                        chip.setText("Retrying mic… · Cancel");
                        ui.postDelayed(()->recognize(next,topic,true),750);
                    }else done(WakeHandoff.speechError(code));
                }
                public void onResults(Bundle data){
                    if(!current())return;
                    ArrayList<String> words=data==null?null:data.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    String wordsHeard=words==null||words.isEmpty()?null:words.get(0);
                    if(!topic&&WakeCommand.needsTopic(wordsHeard)&&permitted()){
                        release();ui.removeCallbacksAndMessages(null);
                        chip.setText("What to search?  ·  Cancel");
                        ui.postDelayed(()->recognize(next,true),600);
                        return;
                    }
                    if(WakeCommand.cancelled(wordsHeard)){done("Cancelled");return;}
                    WakeCommand command=WakeCommand.resolve(wordsHeard,previous,topic);
                    if(command==null||!permitted()){done("Try “Open YouTube”");return;}
                    ui.removeCallbacksAndMessages(null);release();
                    long start=SystemClock.elapsedRealtime();
                    chip.setText(command.preview()+"\nTap to cancel · 3s");
                    ui.postDelayed(()->{
                        if(ticket!=serial||closed)return;
                        if(!permitted()||SystemClock.elapsedRealtime()-start>4500){done("Cancelled");return;}
                        launch(command);
                    },3000);
                }
            });
            Locale device=Locale.getDefault();
            String locale="hi".equals(device.getLanguage())?"hi-IN":"en".equals(device.getLanguage())?device.toLanguageTag():"en-US";
            speech.startListening(new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE,locale)
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,true)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS,1));
        }catch(RuntimeException e){done("Speech unavailable");}
    }
    private void launch(WakeCommand command){
        try{
            Intent action=VoiceLaunchController.buddyIntent(service,command);
            if(action==null||!permitted()){done("Cannot open "+command.target.label);return;}
            service.startActivity(action.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            if(!followUp||previous!=null||command.target==WakeCommand.Target.CAMERA){
                done("Request sent");return;
            }
            previous=command.target;
            chip.setText("Next command soon · Cancel");
            long sent=SystemClock.elapsedRealtime();
            ui.postDelayed(()->{
                if(!followUp||!permitted()||SystemClock.elapsedRealtime()-sent>3500){done("Request sent");return;}
                recognize(resume,false);
            },1300);
        }catch(RuntimeException blocked){done("Unable to open "+command.target.label);}
    }
    @Override public void close(){
        if(closed)return;
        closed=true;serial++;resume=null;ui.removeCallbacksAndMessages(null);release();
        try{wm.removeViewImmediate(bar);}catch(RuntimeException ignored){}
    }
}
