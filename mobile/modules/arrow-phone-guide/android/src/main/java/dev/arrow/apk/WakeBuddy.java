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
    private final WakeFace face;
    private final WakeDock dock;
    private SpeechRecognizer speech;
    private AgentBuddyRead reader;
    private boolean awaitingRead;
    private Runnable resume;
    private boolean closed,firstTurn=true;
    private final BroadcastReceiver screenOff=new BroadcastReceiver(){
        @Override public void onReceive(Context context,Intent intent){
            if(Intent.ACTION_SCREEN_OFF.equals(intent.getAction()))done("Conversation ended");
        }
    };
    private long serial;
    private final WakeConversation conversation=new WakeConversation();
    boolean followUp;
    void setFollowUp(boolean enabled){
        followUp=enabled;
        if(!enabled&&conversation.following())done("Conversation off");
    }
    private int dp(int value){return Math.round(value*service.getResources().getDisplayMetrics().density);}
    private final boolean verifySearch;
    WakeBuddy(WakeService owner, boolean verifySearch){
        this.verifySearch=verifySearch;
        service=owner;
        Display display=owner.getSystemService(android.hardware.display.DisplayManager.class)
            .getDisplay(Display.DEFAULT_DISPLAY);
        Context overlay=owner.createWindowContext(display, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,null);
        wm=overlay.getSystemService(WindowManager.class);
        chip=new TextView(overlay);
        chip.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        chip.setTextSize(14);chip.setTextColor(0xffffffff);
        chip.setGravity(Gravity.CENTER);chip.setMinHeight(dp(48));chip.setMaxWidth(dp(216));
        chip.setPadding(dp(4),dp(7),dp(4),dp(7));
        GradientDrawable bg=new GradientDrawable();
        bg.setColor(0xff211a3d);bg.setCornerRadius(dp(26));bg.setStroke(dp(1),0xff9385ed);
        bar=new LinearLayout(overlay);
        bar.setBackground(bg);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setFilterTouchesWhenObscured(true);
        chip.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        face=new WakeFace(overlay);
        bar.addView(face,dp(52),dp(52));
        bar.addView(chip,new LinearLayout.LayoutParams(-2,-2,1));
        TextView stop=new TextView(overlay);
        stop.setText("Stop");stop.setTextSize(15);stop.setTextColor(0xffffc3bf);
        stop.setMinHeight(dp(48));stop.setMinWidth(dp(60));stop.setGravity(Gravity.CENTER);
        stop.setPadding(dp(9),0,dp(9),0);
        stop.setContentDescription("Stop Arrow Buddy");
        stop.setOnClickListener(v->WakeService.stop(owner));
        bar.addView(stop);
        View.OnClickListener activate=v->{if(resume!=null)done("Cancelled");else if(!closed)owner.tapToSpeak();};
        chip.setOnClickListener(v->{
            if(awaitingRead)approveRead();
            else activate.onClick(v);
        });
        face.setOnClickListener(activate);
        WindowManager.LayoutParams lp=new WindowManager.LayoutParams(-2,-2,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_SECURE,
            PixelFormat.TRANSLUCENT);
        dock=new WakeDock(wm,lp,bar,face,chip,stop);
        idle("Starting");
        wm.addView(bar,lp);
        try{
            service.registerReceiver(screenOff,new IntentFilter(Intent.ACTION_SCREEN_OFF),Context.RECEIVER_NOT_EXPORTED);
        }catch(RuntimeException failure){
            close();
            throw failure;
        }
    }
    void idle(String label){
        if(closed||resume!=null)return;
        boolean compact="Hey Arrow".equals(label);
        face.phase(compact?WakeFace.Phase.IDLE:"Mic paused".equals(label)?
            WakeFace.Phase.PAUSED:WakeFace.Phase.RESULT);
        face.setContentDescription("Arrow Buddy. Tap to speak, drag to move");
        chip.setText(compact?"":label);
        chip.setVisibility(compact?View.GONE:View.VISIBLE);
    }
    private void show(WakeFace.Phase phase,String text){
        face.phase(phase);
        face.setContentDescription("Arrow Buddy. Tap to cancel, drag to move");
        chip.setVisibility(View.VISIBLE);
        chip.setText(text);
    }
    private boolean permitted(){
        return !closed && chip.isShown() && chip.isAttachedToWindow() && !WakeService.locked(service)
            && service.getSystemService(PowerManager.class).isInteractive()
            && WakeService.allowed(service) && ArrowShortcutOverlayService.allowed(service);
    }
    private boolean mediaPlaying(){
        android.media.AudioManager audio=service.getSystemService(android.media.AudioManager.class);
        return audio==null||audio.isMusicActive();
    }
    private void release(){
        SpeechRecognizer old=speech;speech=null;
        if(old!=null)try{old.destroy();}catch(RuntimeException ignored){}
        WakeMic.releaseExternal(this);
    }
    private void clearRead(){
        awaitingRead=false;
        chip.setEnabled(true);
        if(reader!=null){reader.close();reader=null;}
    }
    private void offerRead(AgentBuddyScreen.Question question){
        ui.removeCallbacksAndMessages(null);
        release();
        if(!PhoneAgentService.buddyConnected()){done("Enable Phone Agent in Arrow");return;}
        reader=PhoneAgentService.offerBuddyRead(question);
        if(reader==null){done("Screen unavailable or restricted");return;}
        show(WakeFace.Phase.RESULT,reader.getPkg()+"\nRead controls locally for 10s?\nTap here to allow");
        // A pending tap on the former Cancel caption cannot grant access.
        chip.cancelPendingInputEvents();
        chip.setEnabled(false);
        ui.postDelayed(()->{chip.setEnabled(true);awaitingRead=true;},650);
        ui.postDelayed(()->done("Screen request expired"),12000);
    }
    private void approveRead(){
        awaitingRead=false;
        final AgentBuddyRead request=reader;
        if(request==null||!permitted()||bar.getDisplay()==null){done("Screen request cancelled");return;}
        ui.removeCallbacksAndMessages(null);
        show(WakeFace.Phase.THINKING,"Reading · Tap to end");
        request.start(bar.getDisplay(),()->reader==request && permitted(),
            answer->show(WakeFace.Phase.RESULT,answer+"\nLive · Tap to end"),
            reason->{
                if(reader!=request||closed)return;
                clearRead();
                done(reason);
            });
    }
    private void done(String message){
        if(closed||resume==null)return;
        serial++;ui.removeCallbacksAndMessages(null);clearRead();release();
        Runnable next=resume;resume=null;
        conversation.clear();
        service.reportBuddy(message);
        idle(message);
        ui.postDelayed(next,650);
    }
    void listen(Runnable next){
        conversation.start(SystemClock.elapsedRealtime());
        resume=next;
        show(WakeFace.Phase.PREPARING,"Getting ready…");
        // Start as soon as the new window is attached. Later turns have to
        // wait for Android to tear down the wake recorder first.
        if(firstTurn){
            firstTurn=false;
            chip.post(()->{if(!closed&&resume==next)recognize(next,false);});
        }else ui.postDelayed(()->recognize(next,false),300);
    }
    private void recognize(Runnable next,boolean topic){recognize(next,topic,false);}
    private void recognize(Runnable next,boolean topic,boolean retried){
        if(closed)return;
        if(!conversation.active(SystemClock.elapsedRealtime())){done("Conversation ended");return;}
        resume=next;
        if(!permitted()){done(WakeService.locked(service)?"Unlock to talk":"Check mic and overlay access");return;}
        if(!WakeMic.claimExternal(this)){done("Mic busy");return;}
        final long ticket=++serial;
        show(WakeFace.Phase.PREPARING,"Getting ready…");
        ui.postDelayed(()->done("Speech timed out"),12000);
        try{
            speech=SpeechRecognizer.createOnDeviceSpeechRecognizer(service);
            speech.setRecognitionListener(new RecognitionListener(){
                private boolean current(){return ticket==serial&&!closed&&speech!=null;}
                private boolean ready,ended;
                {
                    ui.postDelayed(()->{
                        if(current()&&!ready&&!ended)done("Mic not ready · Tap to retry");
                    },4000);
                }
                private void prompt(){
                    if(!current()||ready||ended)return;
                    ready=true;
                    chip.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    show(WakeFace.Phase.LISTENING,topic?"Say YouTube topic":conversation.following()?"Listening again":"Speak now");
                }
                public void onReadyForSpeech(Bundle b){prompt();}
                public void onBeginningOfSpeech(){prompt();}
                public void onRmsChanged(float level){
                    if(current()&&ready&&!ended&&Float.isFinite(level))
                        face.amplitude(level);
                }
                public void onBufferReceived(byte[] data){}
                public void onEndOfSpeech(){
                    if(!current())return;
                    ended=true;
                    show(WakeFace.Phase.THINKING,"Processing…");
                }
                public void onPartialResults(Bundle b){
                    if(!current()||ended||b==null)return;
                    ArrayList<String> words=b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if(words==null||words.isEmpty()||words.get(0)==null)return;
                    prompt();
                    // Only display a safe local preview. Never dispatch partial speech.
                    WakeCommand preview=conversation.resolve(words.get(0),topic);
                    chip.setText(preview==null?"Listening… · Cancel":preview.preview()+"… · Cancel");
                }
                public void onEvent(int event,Bundle b){}
                public void onError(int code){
                    if(!current())return;
                    if(!ready&&!retried&&code==SpeechRecognizer.ERROR_RECOGNIZER_BUSY){
                        ui.removeCallbacksAndMessages(null);
                        release();
                        show(WakeFace.Phase.PREPARING,"Retrying mic…");
                        ui.postDelayed(()->recognize(next,topic,true),750);
                    }else if(conversation.following()&&(code==SpeechRecognizer.ERROR_SPEECH_TIMEOUT||
                            code==SpeechRecognizer.ERROR_NO_MATCH))done("Conversation paused");
                    else done(WakeHandoff.speechError(code));
                }
                public void onResults(Bundle data){
                    if(!current())return;
                    ArrayList<String> words=data==null?null:data.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    String wordsHeard=words==null||words.isEmpty()?null:words.get(0);
                    if(WakeConversation.stop(wordsHeard)){WakeService.stop(service);return;}
                    if(!permitted()||!conversation.active(SystemClock.elapsedRealtime())){done("Conversation ended");return;}
                    if((topic||conversation.following())&&mediaPlaying()){
                        done("Media playing · Tap to speak");return;
                    }
                    AgentBuddyScreen.Question question=topic?null:AgentBuddyScreen.parse(wordsHeard);
                    if(question!=null){offerRead(question);return;}
                    if(!topic&&WakeCommand.needsTopic(wordsHeard)){
                        release();ui.removeCallbacksAndMessages(null);
                        show(WakeFace.Phase.PREPARING,"What to search?");
                        ui.postDelayed(()->recognize(next,true),600);
                        return;
                    }
                    if(WakeCommand.cancelled(wordsHeard)){done("Cancelled");return;}
                    String answer=topic||!followUp?null:conversation.answer(wordsHeard);
                    if(answer!=null){
                        ui.removeCallbacksAndMessages(null);
                        release();
                        show(WakeFace.Phase.RESULT,answer);
                        ui.postDelayed(()->continueAfterTurn(null,"Ready"),2700);
                        return;
                    }
                    WakeCommand command=conversation.resolve(wordsHeard,topic);
                    if(command==null||!permitted()){done("Try “Open YouTube”");return;}
                    ui.removeCallbacksAndMessages(null);release();
                    long start=SystemClock.elapsedRealtime();
                    countdown(command,ticket,3);
                    ui.postDelayed(()->{
                        if(ticket!=serial||closed)return;
                        if(!permitted()||!conversation.active(SystemClock.elapsedRealtime())||SystemClock.elapsedRealtime()-start>4500){done("Cancelled");return;}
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
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,true)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS,1));
        }catch(RuntimeException e){done("Speech unavailable");}
    }
    private void launch(WakeCommand command){
        try{
            Intent action=VoiceLaunchController.buddyIntent(service,command);
            if(action==null||!permitted()){done("Cannot open "+command.target.label);return;}
            service.startActivity(action.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            long sent=SystemClock.elapsedRealtime();
            if(verifySearch&&!command.query.isEmpty()){
                show(WakeFace.Phase.THINKING,"Checking YouTube…");
                long ticket=serial;
                ui.postDelayed(()->checkSearch(command,sent,ticket,0),1050);
            }else continueAfterTurn(command,command.query.isEmpty()?"Open request sent":"Search sent · unverified");
        }catch(RuntimeException blocked){done("Unable to open "+command.target.label);}
    }
    private void countdown(WakeCommand command,long ticket,int seconds){
        if(ticket!=serial||closed)return;
        show(WakeFace.Phase.COUNTDOWN,command.preview()+"\nTap to cancel · "+seconds+"s");
        if(seconds>1)ui.postDelayed(()->countdown(command,ticket,seconds-1),1000);
    }
    private void checkSearch(WakeCommand command,long sent,long ticket,int attempt){
        if(ticket!=serial||closed)return;
        if(!permitted()||SystemClock.elapsedRealtime()-sent>4500){done("Search sent · unverified");return;}
        if(PhoneAgentService.checkBuddySearch(command.query)){
            continueAfterTurn(command,"YouTube results found");
        }else if(attempt<2){
            ui.postDelayed(()->checkSearch(command,sent,ticket,attempt+1),850);
        }else continueAfterTurn(command,"Search sent · unverified");
    }
    private void continueAfterTurn(WakeCommand command,String result){
        if(!followUp||!conversation.advance(command,SystemClock.elapsedRealtime())){
            done(result);return;
        }
        show(WakeFace.Phase.RESULT,result+"\nListening again soon · Cancel");
        long sent=SystemClock.elapsedRealtime();
        ui.postDelayed(()->{
            if(!followUp||!permitted()||!conversation.active(SystemClock.elapsedRealtime())||
                    SystemClock.elapsedRealtime()-sent>3500){done(result);return;}
            if(mediaPlaying()){
                done("Media playing · Tap to speak");return;
            }
            recognize(resume,false);
        },1300);
    }
    @Override public void close(){
        if(closed)return;
        closed=true;clearRead();conversation.clear();serial++;resume=null;ui.removeCallbacksAndMessages(null);release();
        try{service.unregisterReceiver(screenOff);}catch(IllegalArgumentException ignored){}
        dock.close();
        try{wm.removeViewImmediate(bar);}catch(RuntimeException ignored){}
    }
}
