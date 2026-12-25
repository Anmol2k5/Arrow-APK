package dev.arrow.apk;

import android.content.*;
import android.media.AudioManager;
import android.media.AudioFocusRequest;
import android.media.AudioAttributes;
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
    private final LinearLayout bar,menu;
    private final TextView floatModel;
    private final WakeFace face;
    private final WakeDock dock;
    // Private until the Phone Agent owner agrees to a shared adapter.
    private final BuddySession session=new BuddySession(new BuddySession.Events(){});
    private long voiceTurn;
    private final BuddyPreferences preferences;
    private final BuddyCues cues;
    private SpeechRecognizer speech;
    private AudioFocusRequest focus;
    private boolean audioFocus(long ticket){
        AudioManager audio=service.getSystemService(AudioManager.class);
        if(audio==null)return false;
        AudioFocusRequest request=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setOnAudioFocusChangeListener(change->{
                if(change<0 && ticket==serial && focus!=null && !closed){
                    service.holdAutomaticInput();
                    done("Audio interrupted · tap when ready");
                }
            },ui).build();
        if(audio.requestAudioFocus(request)!=AudioManager.AUDIOFOCUS_REQUEST_GRANTED)return false;
        focus=request;
        return true;
    }
    private AgentBuddyRead reader;
    private boolean awaitingRead;
    private Runnable resume;
    private boolean closed,firstTurn=true;
    private final BroadcastReceiver screenOff=new BroadcastReceiver(){
        @Override public void onReceive(Context context,Intent intent){
            if(Intent.ACTION_SCREEN_OFF.equals(intent.getAction()))WakeService.stopBuddyAndTasks(service);
        }
    };
    private long serial;
    private final WakeConversation conversation=new WakeConversation();
    private final BuddyTaskContext task=new BuddyTaskContext();
    private final Handler expiry=new Handler(Looper.getMainLooper());
    private final Runnable forget=task::clear;
    private boolean openAfterSearch,playAfterChannel;
    private void resetGoal(){
        openAfterSearch=false;
        playAfterChannel=false;
    }
    private void forgetTask(){
        resetGoal();
        expiry.removeCallbacks(forget);
        task.clear();
    }
    private void remember(WakeCommand search,int window,boolean channel){remember(search,window,channel,null);}
    private void remember(WakeCommand search,int window,boolean channel,WakeCommand.Target origin){
        if(origin==null)task.verified(search,window,SystemClock.elapsedRealtime(),channel);
        else task.verifiedTransfer(search,window,SystemClock.elapsedRealtime(),origin);
        expiry.removeCallbacks(forget);
        expiry.postDelayed(forget,BuddyTaskContext.TTL);
    }
    private final WakeConversation.RecentApp recentApp=new WakeConversation.RecentApp();
    boolean followUp;
    boolean videoTopics;
    private void openScene(String request,long ticket){
        if(ticket!=serial||closed||!permitted())return;
        if("context".equals(request)){
            String topic=videoTopics?PhoneAgentService.buddyVideoTopic():null;
            if(topic==null){
                done(videoTopics?"No clear title · Say the topic in 3D":"Say the 3D topic or enable YouTube titles");
                return;
            }
            // A title match is evidence of topic, not the current video moment.
            request="topic|"+topic;
        }
        if("clarify".equals(request)){done("Say explain AI or electrical transformers in 3D");return;}
        release();
        try{
            Intent own=service.getPackageManager().getLaunchIntentForPackage(service.getPackageName());
            if(own==null||own.getComponent()==null||!service.getPackageName().equals(own.getComponent().getPackageName())
                ||!permitted()||!conversation.active(SystemClock.elapsedRealtime())){done("Cannot open 3D");return;}
            BuddyScene.offer(request,SystemClock.elapsedRealtime());
            service.startActivity(new Intent(Intent.ACTION_VIEW,android.net.Uri.parse("arrow://buddy/3d"))
                .setComponent(own.getComponent()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP));
            if(request.startsWith("explain|")||request.startsWith("topic|"))service.holdAutomaticInput();
            done("Opening 3D");
        }catch(RuntimeException e){BuddyScene.clear();done("Could not open 3D");}
    }
    private void reviewOrganizer(String words,long ticket){
        ui.removeCallbacksAndMessages(null);release();forgetTask();recentApp.clear();
        if(provider!=null){done("Use on-device speech or type in Organizer");return;}
        final BuddyOrganizerDraft.Draft draft=BuddyOrganizerDraft.parse(words,java.time.ZonedDateTime.now());
        if(draft==null){done("Use a short note or specify day and time");return;}
        reviewPrompt("Open Arrow to review this "+draft.kind+"?",false,()->{
            if(ticket!=serial||!permitted()||!conversation.active(SystemClock.elapsedRealtime())){
                done("Organizer review expired");return;
            }
            try{
                Intent own=service.getPackageManager().getLaunchIntentForPackage(service.getPackageName());
                if(own==null||own.getComponent()==null||!service.getPackageName().equals(own.getComponent().getPackageName())){
                    done("Open Arrow for organizer");return;
                }
                BuddyOrganizerDraft.offer(draft,SystemClock.elapsedRealtime());
                // Proactively evict even if Arrow never receives the launcher intent.
                // Do not capture the private draft in the expiry callback.
                expiry.postDelayed(()->BuddyOrganizerDraft.available(SystemClock.elapsedRealtime()),BuddyOrganizerDraft.TTL);
                service.startActivity(new Intent(Intent.ACTION_VIEW,android.net.Uri.parse("arrow://buddy/organizer"))
                    .setComponent(own.getComponent()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP));
                service.holdAutomaticInput();done("Review in Arrow · not saved");
            }catch(RuntimeException denied){BuddyOrganizerDraft.clear();done("Could not open organizer");}
        });
    }
    void setFollowUp(boolean enabled){
        if(!enabled){recentApp.clear();forgetTask();}
        followUp=enabled;
        if(!enabled&&conversation.following())done("Conversation off");
    }
    private int dp(int value){return Math.round(value*service.getResources().getDisplayMetrics().density);}
    private final boolean verifySearch;
    private final ComponentName provider;
    WakeBuddy(WakeService owner, boolean verifySearch, ComponentName provider){
        this.provider=provider;
        this.verifySearch=verifySearch;
        service=owner;
        preferences=new BuddyPreferences(owner);
        BuddyShortcutShelf.warm(owner);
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
        menu=new LinearLayout(overlay);menu.setOrientation(LinearLayout.VERTICAL);
        menu.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        LinearLayout top=new LinearLayout(overlay),bottom=new LinearLayout(overlay);
        menu.addView(top);menu.addView(bottom);
        menuItem(top,"Talk",()->owner.exitBuddyControls(true,false));
        menuItem(top,"Resume",owner::resumeBuddyControls);
        floatModel=menuItem(top,"Float 3D",()->{
            if(closed || !menu.isShown() || !bar.isAttachedToWindow() || WakeService.locked(service))return;
            boolean opened=BuddyScenePip.launchFromBuddy(owner);
            owner.exitBuddyControls(false,false);
            if(!opened)idle("Open a supported YouTube watch page");
        });
        floatModel.setVisibility(View.GONE);
        menuItem(bottom,"Move",this::moveAside);
        menuItem(bottom,"Pause",()->owner.exitBuddyControls(false,true));
        menuItem(bottom,"Settings",()->openArrow());
        menu.setVisibility(View.GONE);bar.addView(menu);
        TextView stop=new TextView(overlay);
        stop.setText("Stop");stop.setTextSize(15);stop.setTextColor(0xffffc3bf);
        stop.setMinHeight(dp(48));stop.setMinWidth(dp(60));stop.setGravity(Gravity.CENTER);
        stop.setPadding(dp(9),0,dp(9),0);
        stop.setContentDescription("Stop Arrow Buddy");
        stop.setOnClickListener(v->WakeService.stopBuddyAndTasks(owner));
        bar.addView(stop);
        View.OnClickListener activate=v->{if(closed)return;if(menu.getVisibility()==View.VISIBLE)owner.exitBuddyControls(true,false);else if(resume!=null){forgetTask();done("Cancelled");}else owner.tapToSpeak();};
        chip.setOnClickListener(v->{
            if(routeTap!=null)routeTap.run();
            else if(awaitingRead)approveRead();
            else activate.onClick(v);
        });
        face.setOnClickListener(activate);
        face.setOnLongClickListener(v->owner.openBuddyControls());
        WindowManager.LayoutParams lp=new WindowManager.LayoutParams(-2,-2,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_SECURE,
            PixelFormat.TRANSLUCENT);
        dock=new WakeDock(wm,lp,bar,face,chip,stop);
        idle("Starting");
        wm.addView(bar,lp);
        cues=new BuddyCues(owner,new Handler(Looper.getMainLooper()),preferences);
        try{
            service.registerReceiver(screenOff,new IntentFilter(Intent.ACTION_SCREEN_OFF),Context.RECEIVER_NOT_EXPORTED);
        }catch(RuntimeException failure){
            close();
            throw failure;
        }
    }
    private TextView menuItem(LinearLayout row,String label,Runnable click){
        TextView button=new TextView(row.getContext());
        button.setText(label);button.setTextColor(0xffe8e0ff);button.setTextSize(14);
        button.setGravity(Gravity.CENTER);button.setMinHeight(dp(48));button.setMinWidth(dp(56));
        button.setFilterTouchesWhenObscured(true);button.setOnClickListener(v->click.run());
        row.addView(button);return button;
    }
    void showControls(){
        BuddyOrganizerDraft.clear();
        BuddySceneCue.cancel();
        floatModel.setVisibility(BuddyScenePip.ready()?View.VISIBLE:View.GONE);
        forgetTask();recentApp.clear();
        session.pause();cues.interrupt();
        serial++;resume=null;ui.removeCallbacksAndMessages(null);clearRead();conversation.clear();release();
        face.phase(WakeFace.Phase.PAUSED);
        face.setContentDescription("Arrow Buddy controls. Tap to talk, hold to collapse");
        chip.setVisibility(View.GONE);menu.setVisibility(View.VISIBLE);
        ui.postDelayed(()->{if(!closed&&menu.getVisibility()==View.VISIBLE)service.exitBuddyControls(false,false);},15000);
    }
    /** Changing headphones must not replay a pending turn onto a different audio route. */
    void interruptForHeadset(){
        BuddyOrganizerDraft.clear();
        if(closed)return;
        serial++;resume=null;ui.removeCallbacksAndMessages(null);clearRead();release();
        forgetTask();recentApp.clear();conversation.clear();session.cancel();cues.interrupt();
        BuddySceneCue.cancel();
    }
    void resumed(){session.resume();}
    void hideControls(){ui.removeCallbacksAndMessages(null);menu.setVisibility(View.GONE);}
    private void moveAside(){
        if(!closed&&menu.isShown()&&bar.isAttachedToWindow()&&!WakeService.locked(service)&&dock.moveSide())
            face.announceForAccessibility("Buddy moved to the other side");
    }
    void leaveGuideTargetVisible(int display,int left,int top,int right,int bottom){
        // Never move a pending authorization button under the user's finger.
        if(!closed&&menu.getVisibility()!=View.VISIBLE&&routeTap==null&&!awaitingRead&&chip.isEnabled())
            dock.aside(display,left,top,right,bottom);
    }
    private void openArrow(){
        if(closed||!menu.isShown()||!bar.isAttachedToWindow()||WakeService.locked(service))return;
        service.exitBuddyControls(false,true);
        if(closed)return;
        try{
            Intent open=service.getPackageManager().getLaunchIntentForPackage(service.getPackageName());
            if(open==null||open.getComponent()==null||!service.getPackageName().equals(open.getComponent().getPackageName()))
                throw new IllegalStateException();
            open.setAction(Intent.ACTION_VIEW).setData(android.net.Uri.parse("arrow://buddy/settings"));
            service.startActivity(open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP));
        }catch(RuntimeException unavailable){service.reportBuddy("Open Arrow from home");idle("Open Arrow from home");}
    }
    void idle(String label){
        if(closed||resume!=null)return;
        boolean compact="Hey Arrow".equals(label);
        boolean failed=label.matches("(?is).*(busy|unavailable|timed out|interrupted|blocked|not ready|cannot|unable|no speech|allow mic|install offline).*");
        boolean success=label.contains(" is open")||label.contains("YouTube results found")||label.contains("Spotify results found")||label.contains("Maps results found");
        face.phase(failed?WakeFace.Phase.ERROR:success?WakeFace.Phase.SUCCESS:
            compact||"Tap to talk".equals(label)?WakeFace.Phase.IDLE:label.contains("Paused")||"Mic paused".equals(label)?
            WakeFace.Phase.PAUSED:WakeFace.Phase.RESULT);
        face.setContentDescription("Arrow Buddy. Tap to speak, hold for controls, drag to move");
        chip.setText(compact?"":label);
        chip.setVisibility(compact?View.GONE:View.VISIBLE);
    }
    private void show(WakeFace.Phase phase,String text){
        face.phase(phase);
        face.setContentDescription("Arrow Buddy. Tap to cancel, hold for controls, drag to move");
        chip.setVisibility(View.VISIBLE);
        chip.setText(text);
    }
    private boolean permitted(){
        return !closed && service.commandActive(this) && chip.isShown() && chip.isAttachedToWindow() && !WakeService.locked(service)
            && service.getSystemService(PowerManager.class).isInteractive()
            && WakeService.allowed(service) && ArrowShortcutOverlayService.allowed(service)
            && service.allowPendingVoice();
    }
    private boolean mediaPlaying(){
        android.media.AudioManager audio=service.getSystemService(android.media.AudioManager.class);
        return audio==null||audio.isMusicActive();
    }
    private void release(){
        SpeechRecognizer old=speech;speech=null;
        if(old!=null)try{old.destroy();}catch(RuntimeException ignored){}
        AudioFocusRequest held=focus;focus=null;
        if(held!=null)try{
            AudioManager audio=service.getSystemService(AudioManager.class);
            if(audio!=null)audio.abandonAudioFocusRequest(held);
        }catch(RuntimeException ignored){}
        WakeMic.releaseExternal(this);
    }
    private AgentBrain pendingVoice;
    private void clearRead(){
        if(pendingVoice!=null){pendingVoice.cancel();pendingVoice=null;}
        routeTap=null;
        awaitingRead=false;
        chip.setEnabled(true);
        if(reader!=null){reader.close();reader=null;}
    }
    private Runnable routeTap;
    boolean acceptsRoute(){return verifySearch && !closed && PhoneAgentService.buddyConnected();}
    void reviewRoute(BuddyRoute route,Runnable next){
        forgetTask();recentApp.clear();
        resume=next;
        ui.removeCallbacksAndMessages(null);
        clearRead();release();
        if(route.spoken)conversation.forgetDestination();
        else conversation.clear();
        show(WakeFace.Phase.THINKING,"Checking apps…");
        if(!acceptsRoute()||!permitted()){done("Enable Phone Agent and restart Buddy with verification");return;}
        try{
            for(int i=0;i<route.size();i++){
                if(VoiceLaunchController.buddyIntent(service,route.step(i))==null){
                    done("Unavailable · "+route.step(i).target.label);return;
                }
            }
        }catch(RuntimeException denied){done("Cannot prepare these apps");return;}
        service.buddyPhase("Review app sequence",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
        if(route.voiceRun){
            // Only an explicit spoken "run plan" can use the cancellable countdown.
            // Relay proposals always require a separate physical approval.
            long ticket=serial,start=SystemClock.elapsedRealtime();
            show(WakeFace.Phase.COUNTDOWN,route.preview());
            ui.postDelayed(()->{
                if(ticket!=serial||closed)return;
                if(!permitted()||!acceptsRoute()||!BuddyRoute.dispatchTime(start,SystemClock.elapsedRealtime())||
                    chip.getLayout()==null||chip.getLayout().getHeight()>chip.getHeight()-chip.getCompoundPaddingTop()-chip.getCompoundPaddingBottom()){
                    done("Plan cancelled");return;
                }
                dispatch(route,0);
            },BuddyRoute.COUNTDOWN_MS);
        }else routePrompt(route.preview(),()->dispatch(route,0));
    }
    private void routePrompt(String text,Runnable accepted){
        reviewPrompt(text,true,accepted);
    }
    private void reviewPrompt(String text,boolean needsAgent,Runnable accepted){
        long ticket=serial,offered=SystemClock.elapsedRealtime();
        session.update(session.id,voiceTurn,BuddySession.State.AWAITING_CONFIRMATION);
        show(WakeFace.Phase.REVIEW,text);
        chip.cancelPendingInputEvents();
        chip.setEnabled(false);
        ui.postDelayed(()->{
            if(ticket!=serial||closed)return;
            chip.setEnabled(true);
            routeTap=()->{
                routeTap=null;
                ui.removeCallbacksAndMessages(null);
                long age=SystemClock.elapsedRealtime()-offered;
                if(age<650||age>=12000||!permitted()||!service.checkHeadsets()||(needsAgent&&!acceptsRoute())||chip.getLayout()==null||
                    chip.getLayout().getHeight()>chip.getHeight()-chip.getCompoundPaddingTop()-chip.getCompoundPaddingBottom()){
                    done("Review unavailable");return;
                }
                session.confirm(true);
                accepted.run();
            };
        },650);
        ui.postDelayed(()->done(needsAgent?"Plan expired":"Review expired"),12000);
    }
    private void dispatch(BuddyRoute route,int index){
        WakeCommand step=route.step(index);
        try{
            Intent intent=VoiceLaunchController.buddyIntent(service,step);
            if(intent==null||intent.getComponent()==null||
                    !step.target.pkg.equals(intent.getComponent().getPackageName())||!permitted()||!acceptsRoute()){
                done("Stopped before "+step.target.label);return;
            }
            service.buddyPhase("Running reviewed plan",ArrowIslandSessions.Phase.EXECUTING);
            show(WakeFace.Phase.EXECUTING,(index+1)+"/"+route.size()+" · "+step.target.label);
            service.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            BuddyRoute.Watch watch=new BuddyRoute.Watch(step,SystemClock.elapsedRealtime());
            long ticket=serial;
            ui.postDelayed(()->observe(route,index,watch,ticket,null),450);
        }catch(RuntimeException denied){done("Unable to open "+step.target.label);}
    }
    private void observe(BuddyRoute route,int index,BuddyRoute.Watch watch,long ticket,java.util.function.BooleanSupplier previous){
        if(ticket!=serial||closed)return;
        if(!permitted()||!acceptsRoute()){done("Verification stopped");return;}
        WakeCommand step=route.step(index);
        int id=PhoneAgentService.buddyForegroundWindow(step.target.pkg);
        java.util.function.BooleanSupplier probe=previous==null && watch.canProbe(SystemClock.elapsedRealtime(),id)
            ? PhoneAgentService.routeResultProbe(step.target.pkg,step.query,id):previous;
        boolean matched=probe!=null?probe.getAsBoolean():id>=0 && step.target==WakeCommand.Target.YOUTUBE && !step.query.isEmpty()
            && PhoneAgentService.checkBuddySearch(step.query,verifySearch);
        if(matched && PhoneAgentService.buddyForegroundWindow(step.target.pkg)!=id)id=-1;
        switch(watch.sample(SystemClock.elapsedRealtime(),id,matched)){
            case WAIT:
                ui.postDelayed(()->observe(route,index,watch,ticket,probe),450);break;
            case RECHECK:
                show(WakeFace.Phase.RESULT,"Return to "+step.target.label+" · rechecking");
                ui.postDelayed(()->observe(route,index,watch,ticket,null),900);break;
            case END:
                done("Stopped · cannot verify "+step.target.label);break;
            case UNVERIFIED:
                done(step.target.label+" opened · check results");break;
            case VERIFIED:
                if(PhoneAgentService.buddyForegroundWindow(step.target.pkg)!=id){
                    done("Window changed · stopped");return;
                }
                if(index+1<route.size())dispatch(route,index+1);
                else {
                    if(route.spoken){
                        if(!step.query.isEmpty())remember(step,id,false,route.priorSearchAt(index));
                        recentApp.dispatched(step,SystemClock.elapsedRealtime());
                        continueAfterTurn(step,step.query.isEmpty()?step.target.label+" is open":"Plan verified");
                    }else done("Plan verified");
                }
                break;
        }
    }
    private void pauseMedia(long ticket){
        ui.removeCallbacksAndMessages(null);
        release();
        forgetTask();recentApp.clear();
        show(WakeFace.Phase.THINKING,"Checking active media · Tap to cancel");
        service.buddyPhase("Pause active media",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
        samplePlayback(ticket,new BuddyPause(SystemClock.elapsedRealtime()));
    }
    private void samplePlayback(long ticket,BuddyPause pause){
        if(closed||ticket!=serial)return;
        try{
            AudioManager audio=service.getSystemService(AudioManager.class);
            if(audio==null||audio.getMode()!=AudioManager.MODE_NORMAL){done("Media unavailable");return;}
            long now=SystemClock.elapsedRealtime();
            switch(pause.sample(now,permitted()&&conversation.active(now),audio.isMusicActive())){
                case SEND:
                    service.buddyPhase("Pausing media",ArrowIslandSessions.Phase.EXECUTING);
                    if(closed||ticket!=serial||!permitted()||!audio.isMusicActive()||
                        audio.getMode()!=AudioManager.MODE_NORMAL){done("Pause cancelled");return;}
                    long at=SystemClock.uptimeMillis();
                    // Android routes this to the active media session. A toggle could restart a paused player.
                    audio.dispatchMediaKeyEvent(new KeyEvent(at,at,KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_MEDIA_PAUSE,0));
                    audio.dispatchMediaKeyEvent(new KeyEvent(at,SystemClock.uptimeMillis(),KeyEvent.ACTION_UP,KeyEvent.KEYCODE_MEDIA_PAUSE,0));
                    show(WakeFace.Phase.THINKING,"Checking audio…");
                    break;
                case WAIT: break;
                case QUIET: done("Pause sent · audio stopped");return;
                case NO_MEDIA: done("No active media detected");return;
                case UNVERIFIED: done("Pause sent · check player");return;
                case CANCELLED: done("Pause cancelled");return;
            }
            ui.postDelayed(()->samplePlayback(ticket,pause),250);
        }catch(RuntimeException unavailable){done("Pause unverified · check player");}
    }
    // Route only exact supported requests. A chain is never sent as literal search text.
    private boolean routeTask(String phrase,long ticket){
        long now=SystemClock.elapsedRealtime();
        if(BuddyTaskContext.previousRequested(phrase)){
            WakeCommand.Target origin=task.source(now);
            int id=origin!=null&&acceptsRoute()?PhoneAgentService.buddyForegroundWindow(origin.pkg):-1;
            WakeCommand prior=task.previousLaunch(id,now);
            if(prior==null){forgetTask();done("No verified previous app · say the app name");return true;}
            ui.removeCallbacksAndMessages(null);release();
            service.buddyPhase("Review previous app",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
            routePrompt("Tap to reopen "+prior.target.label+" · no search replay",()->{
                long at=SystemClock.elapsedRealtime();
                WakeCommand still=task.previousLaunch(id,at);
                if(ticket!=serial||!conversation.active(at)||!acceptsRoute()||still==null||still.target!=prior.target||
                    task.source(at)!=origin||PhoneAgentService.buddyForegroundWindow(origin.pkg)!=id){
                    forgetTask();done("App changed · return cancelled");return;
                }
                forgetTask();launchNow(prior,ticket,-1);
            });
            return true;
        }
        if(!BuddyRoute.compound(phrase)&&BuddyTaskContext.repeats(phrase)){
            WakeCommand.Target origin=task.source(now);
            int source=origin!=null&&acceptsRoute()?PhoneAgentService.buddyForegroundWindow(origin.pkg):-1;
            WakeCommand forward=task.forward(phrase,now);
            if(forward==null||!task.matches(source,now)){
                forgetTask();done("Say the app and search words");return true;
            }
            ui.removeCallbacksAndMessages(null);release();
            service.buddyPhase("Review search",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
            boolean listed=forward.target==WakeCommand.Target.SPOTIFY||forward.target==WakeCommand.Target.MAPS;
            routePrompt("Tap to search "+forward.target.label+"\n"+forward.query+
                (listed?"\nCheck results locally for up to 4s":""),()->{
                long time=SystemClock.elapsedRealtime();
                if(ticket!=serial||!conversation.active(time)||!task.matches(source,time)||
                        !acceptsRoute()||task.source(time)!=origin||PhoneAgentService.buddyForegroundWindow(origin.pkg)!=source){
                    forgetTask();done("Source changed · cancelled");return;
                }
                forgetTask();launchNow(forward,ticket,-1,origin);
            });
            return true;
        }
        var publicKind=PublicResultStep.requested(phrase);
        if(publicKind!=null){offerPublicResult(publicKind,ticket);return true;}
        var result=AgentChannel.resultRequested(phrase);
        boolean hasSearch=(AgentChannel.backRequested(phrase)||BuddyPause.requested(phrase)) && task.source(now)==WakeCommand.Target.YOUTUBE&&task.subject(now)!=null&&acceptsRoute() &&
            task.matches(PhoneAgentService.buddyForegroundWindow(VoiceLaunchPolicy.YOUTUBE),now);
        boolean back=hasSearch&&AgentChannel.backRequested(phrase);
        var player=hasSearch&&BuddyPause.requested(phrase)?AgentChannel.Stage.PAUSE:AgentChannel.playerRequested(phrase);
        if(result!=null || player!=null || back){
            final String pkg=VoiceLaunchPolicy.YOUTUBE;
            int win=acceptsRoute()?PhoneAgentService.buddyForegroundWindow(pkg):-1;
            String subject=task.subject(now);
            if(win<0 || !PhoneAgentService.canCheckYouTube() || (result!=null && (subject==null || !task.matches(win,now)))){
                done(result!=null?"First verify your YouTube search results":"Show the YouTube player and enable local verification");return true;
            }
            ui.removeCallbacksAndMessages(null);release();
            service.buddyPhase("Review local screen access",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
            routePrompt(result!=null?"Tap to inspect this result list locally":"Tap to inspect visible YouTube player controls",()->{
                if(ticket!=serial||!permitted()||!acceptsRoute()||PhoneAgentService.buddyForegroundWindow(pkg)!=win){
                    done("Window or permission changed");return;
                }
                if((result!=null || back || player==AgentChannel.Stage.PAUSE) && (!task.matches(win,SystemClock.elapsedRealtime()) || !subject.equals(task.subject(SystemClock.elapsedRealtime())))){
                    done("Search context expired");return;
                }
                var check=result!=null?PhoneAgentService.reviewVideoResult(win,result,subject):back?
                    PhoneAgentService.reviewPlayerBack(win,subject,task.onChannel(SystemClock.elapsedRealtime())):PhoneAgentService.reviewPlayer(win,player);
                if(check==null){done("No unambiguous video or player control · choose manually");return;}
                playAfterChannel=false;reviewChannelStep(check,ticket);
            });return true;
        }
        var sequence=AgentChannel.sequence(phrase);
        boolean video=AgentChannel.playRequested(phrase);
        boolean channel=AgentChannel.requested(phrase);
        if(sequence==null&&!video&&!channel)return false;
        if(!acceptsRoute()){done("Enable Phone Agent and Buddy verification");return true;}
        if(sequence!=null&&!sequence.getPrefix().isEmpty()){
            String prefix=sequence.getPrefix();
            boolean contextual=WakeCommand.resolve(prefix,null,false)==null;
            int window=contextual?PhoneAgentService.buddyForegroundWindow(VoiceLaunchPolicy.YOUTUBE):-1;
            WakeCommand search=BuddyTaskContext.videoSearch(prefix,window>=0);
            if(search==null){
                done("Say Search YouTube for a channel, then play latest video");return true;
            }
            ui.removeCallbacksAndMessages(null);release();
            forgetTask();openAfterSearch=true;playAfterChannel=sequence.getPlay();
            launchNow(search,ticket,window);
            return true;
        }
        playAfterChannel=sequence!=null;
        offerChannel(ticket,video);
        return true;
    }
    private void offerChannel(long ticket,boolean video){
        ui.removeCallbacksAndMessages(null);
        release();
        if(!acceptsRoute()){done("Enable Phone Agent and restart Buddy with verification");return;}
        int window=PhoneAgentService.buddyForegroundWindow(VoiceLaunchPolicy.YOUTUBE);
        if(window<0||!PhoneAgentService.canCheckYouTube()){done(video?"Show YouTube Videos · Latest":"Show YouTube results and hide keyboard");return;}
        long observed=SystemClock.elapsedRealtime();
        if(task.fresh(observed)&&task.source(observed)!=WakeCommand.Target.YOUTUBE){
            forgetTask();done("Search YouTube first");return;
        }
        String subject=task.subject(observed);
        if(subject!=null&&!task.matches(window,observed)){
            forgetTask();done("YouTube window changed · repeat search");return;
        }
        service.buddyPhase("Review local screen access",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
        String prompt=video?(task.onChannel(observed)?"Read channel locally? Review latest video":"Read YouTube locally? Tap to review each step")
                :"Tap here to read YouTube results locally";
        routePrompt(prompt,()->{
            if(ticket!=serial||!permitted())return;
            if(subject!=null&&!task.matches(window,SystemClock.elapsedRealtime())){done("Search context expired");return;}
            PhoneAgentService.ChannelReview review=PhoneAgentService.reviewChannel(window,video,subject);
            if(review==null){done(video?"Show Videos · Latest, scrolled to top":"No unique channel matching the search");return;}
            playAfterChannel=(playAfterChannel||video)&&review.getStage()==AgentChannel.Stage.CHANNEL;
            reviewChannelStep(review,ticket);
        });
    }
    private void offerPublicResult(PublicResultStep.Kind kind,long ticket){
        WakeCommand.Target app=kind==PublicResultStep.Kind.PLACE?WakeCommand.Target.MAPS:WakeCommand.Target.SPOTIFY;
        int win=acceptsRoute()?PhoneAgentService.buddyForegroundWindow(app.pkg):-1;
        String query=task.resultQuery(app,win,SystemClock.elapsedRealtime());
        if(win<0||query==null){done("First verify a "+app.label+" search for the exact name");return;}
        ui.removeCallbacksAndMessages(null);release();
        java.util.function.BooleanSupplier live=()->ticket==serial&&!closed&&permitted()&&acceptsRoute()&&
            conversation.active(SystemClock.elapsedRealtime())&&PhoneAgentService.buddyForegroundWindow(app.pkg)==win&&
            query.equals(task.resultQuery(app,win,SystemClock.elapsedRealtime()));
        service.buddyPhase("Review local screen access",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
        routePrompt("Tap to inspect "+app.label+" results locally for this "+kind.getNoun(),()->{
            if(!live.getAsBoolean()){done("Search or permission changed");return;}
            var review=PhoneAgentService.reviewPublicResult(win,kind,query);
            if(review==null){done("No unique exact "+kind.getNoun()+" match · choose manually");return;}
            service.buddyPhase("Review result",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
            routePrompt("Tap to open this "+kind.getNoun()+" in "+app.label+"\n"+review.getName(),()->{
                if(!live.getAsBoolean()||!review.approve(live)){done("Result changed · not opened");return;}
                service.buddyPhase("Checking detail screen",ArrowIslandSessions.Phase.VERIFYING);
                show(WakeFace.Phase.THINKING,"Checking "+app.label+"…");
                long sent=SystemClock.elapsedRealtime();
                ui.postDelayed(new Runnable(){@Override public void run(){
                    if(ticket!=serial||closed)return;
                    if(SystemClock.elapsedRealtime()-sent>4000||!live.getAsBoolean()){done("Tap sent · detail not verified");return;}
                    if(review.verified(live)){forgetTask();continueAfterTurn(null,"Verified "+kind.getNoun()+" details");}
                    else ui.postDelayed(this,450);
                }},350);
            });
        });
    }
    private void reviewChannelStep(PhoneAgentService.ChannelReview review,long ticket){
        if(ticket!=serial||closed)return;
        if(!permitted()||!acceptsRoute()||!conversation.active(SystemClock.elapsedRealtime())){
            done("Review expired");return;
        }
        String prompt=switch(review.getStage()){
            case CHANNEL -> "Tap to open and verify channel";
            case VIDEOS -> "Tap to open Videos";
            case LATEST -> "Tap to select Latest";
            case PLAY -> "Tap to play and verify";
            case PAUSE -> "Tap to pause this video";
            case BACK_CHANNEL -> "Tap Back · check previous channel";
            case BACK_RESULTS -> "Tap Back · check previous results";
            case RESUME -> "Tap to resume this video";
            case NEXT -> "Tap for the named next video";
        };
        service.buddyPhase("Review YouTube action",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
        routePrompt(prompt+"\n"+review.getName(),()->{
            if(ticket!=serial||closed)return;
            service.buddyPhase("YouTube action",ArrowIslandSessions.Phase.EXECUTING);
            if(!review.approve(()->ticket==serial&&permitted()&&acceptsRoute()&&
                    conversation.active(SystemClock.elapsedRealtime()))){
                done("Not verified · check YouTube");return;
            }
            show(WakeFace.Phase.THINKING,"Checking YouTube…");
            service.buddyPhase("Checking YouTube",ArrowIslandSessions.Phase.VERIFYING);
            checkChannel(review,ticket,SystemClock.elapsedRealtime());
        });
    }
    private void checkChannel(PhoneAgentService.ChannelReview review,long ticket,long started){
        ui.postDelayed(()->{
            if(closed||ticket!=serial)return;
            if(!permitted()||!acceptsRoute()||SystemClock.elapsedRealtime()-started>4000){
                done("Tap sent · check YouTube");return;
            }
            if(!review.verified()){checkChannel(review,ticket,started);return;}
            switch(review.getStage()){
                case VIDEOS, LATEST -> {
                    PhoneAgentService.ChannelReview next=review.nextReview();
                    if(next==null)done("Check YouTube");else reviewChannelStep(next,ticket);
                }
                case CHANNEL -> {
                    int window=review.getWindow();
                    // Only keep words the user supplied, never copy the scanned title into memory.
                    String subject=task.subject(SystemClock.elapsedRealtime());
                    if(subject!=null&&subject.equalsIgnoreCase(review.getName()))
                        remember(WakeCommand.search(WakeCommand.Target.YOUTUBE,subject),window,true);
                    if(playAfterChannel){
                        playAfterChannel=false;
                        PhoneAgentService.ChannelReview next=review.latestReview();
                        if(next==null)done("Channel opened · cannot identify latest video");
                        else reviewChannelStep(next,ticket);
                    }else continueAfterTurn(null,"Channel opened · "+review.getName());
                }
                case BACK_CHANNEL -> continueAfterTurn(null,"Previous channel verified");
                case BACK_RESULTS -> continueAfterTurn(null,"Previous search results verified");
                case PAUSE -> done("Player shows this video paused");
                case PLAY, RESUME, NEXT -> {service.holdAutomaticInput();done("Player shows this video playing");}
            }
        },600);
    }
    private void offerRead(AgentBuddyScreen.Question question){
        ui.removeCallbacksAndMessages(null);
        release();
        if(!PhoneAgentService.buddyConnected()){done("Enable Phone Agent in Arrow");return;}
        if(PhoneAgentService.offerBuddyLocator(question)){done("Check Phone Agent");return;}
        reader=PhoneAgentService.offerBuddyRead(question);
        if(reader==null){done("Screen unavailable or restricted");return;}
        session.update(session.id,voiceTurn,BuddySession.State.AWAITING_CONFIRMATION);
        show(WakeFace.Phase.REVIEW,reader.getPkg()+"\nRead controls locally for 10s?\nTap here to allow");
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
        session.confirm(true);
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
        resetGoal();
        serial++;ui.removeCallbacksAndMessages(null);clearRead();release();
        Runnable next=resume;resume=null;
        conversation.clear();
        session.confirm(false);
        if("Cancelled".equals(message)){BuddySceneCue.cancel();session.cancel();}
        else session.finishTurn();
        service.reportBuddy(message);
        idle(message);
        // A visible retry label must accept a tap immediately; never require another wake match.
        next.run();
    }
    void listen(Runnable next){
        BuddyOrganizerDraft.clear();
        session.resume();cues.interrupt();
        conversation.start(SystemClock.elapsedRealtime());
        resume=next;
        show(WakeFace.Phase.PREPARING,"Getting ready…");
        // Start as soon as the new window is attached. Later turns have to
        // wait for Android to tear down the wake recorder first.
        if(firstTurn){
            firstTurn=false;
            // Handle failed attachment explicitly rather than enqueueing an unbounded View.post.
            long deadline=SystemClock.elapsedRealtime()+1200;
            ui.post(new Runnable(){
                public void run(){
                    if(closed||resume!=next)return;
                    if(bar.isAttachedToWindow()&&chip.isShown())recognize(next,null,0);
                    else if(SystemClock.elapsedRealtime()<deadline)ui.postDelayed(this,50);
                    else done("Buddy not visible · open Arrow");
                }
            });
        }else ui.postDelayed(()->{if(!closed&&resume==next)recognize(next,null,0);},300);
    }
    private void micFailure(int code){
        if(code==SpeechRecognizer.ERROR_AUDIO||code==SpeechRecognizer.ERROR_RECOGNIZER_BUSY||code==SpeechRecognizer.ERROR_SERVER_DISCONNECTED)
            service.holdAutomaticInput();
        done(WakeHandoff.speechError(code));
    }
    private void recover(Runnable next,WakeCommand.TopicPrompt prompt,int attempt,int code){
        int delay=BuddySession.recognizerRetry(attempt,provider==null,false,code);
        if(delay<0){micFailure(code);return;}
        long epoch=++serial;
        ui.removeCallbacksAndMessages(null);
        release();
        show(WakeFace.Phase.PREPARING,"Retrying mic…");
        ui.postDelayed(()->{
            if(!closed&&serial==epoch&&resume==next)recognize(next,prompt,attempt+1);
        },delay);
    }
    private void recognize(Runnable next,WakeCommand.TopicPrompt topicPrompt,int attempt){
        final boolean topic=topicPrompt!=null;
        if(topic&&!topicPrompt.fresh(SystemClock.elapsedRealtime())){done("Search question expired");return;}
        if(closed)return;
        if(!conversation.active(SystemClock.elapsedRealtime())){done("Conversation ended");return;}
        if(!service.checkHeadsets())return;
        resume=next;
        if(WakeService.muted(service)){done(BuddyAccess.MUTED.message);return;}
        if(!permitted()){done(WakeService.locked(service)?"Unlock to talk":"Check mic and overlay access");return;}
        if(!service.ordinaryAudio()){
            service.holdAutomaticInput();done("Call audio in use · tap afterwards");return;
        }
        if((topic||conversation.following())&&(mediaPlaying()||!service.canContinueListening())){
            done("Microphone paused · tap to speak");return;
        }
        if(attempt==0)voiceTurn=session.listen();
        if(voiceTurn<0){done("Paused");return;}
        if(!WakeMic.claimExternal(this)){micFailure(SpeechRecognizer.ERROR_RECOGNIZER_BUSY);return;}
        final long ticket=++serial;
        final WakeSpeechTurn turn=new WakeSpeechTurn(ticket);
        final BuddySceneCue.Turn sceneTurn=topic||provider!=null?null:BuddySceneCue.begin(SystemClock.elapsedRealtime());
        show(WakeFace.Phase.PREPARING,"Getting ready…");

        try{
            if(!audioFocus(ticket)){micFailure(SpeechRecognizer.ERROR_AUDIO);return;}
            service.buddyPhase("Starting microphone…",ArrowIslandSessions.Phase.STARTING);
            // Notification failure may synchronously close this session.
            if(closed||resume!=next||ticket!=serial){release();return;}
            if(provider!=null&&!BuddySpeechProvider.available(service,provider)){done("Speech provider changed · restart from Arrow");return;}
            speech=provider==null?SpeechRecognizer.createOnDeviceSpeechRecognizer(service):SpeechRecognizer.createSpeechRecognizer(service,provider);
            speech.setRecognitionListener(new RecognitionListener(){
                private boolean heard,ready;
                // Not offered to a separately selected (possibly network-backed) provider.
                private final BuddyEndpoint natural=provider==null?new BuddyEndpoint():null;
                private final Runnable endpoint=()->{
                    if(!current()||!turn.listening(serial))return;
                    if(!heard){done("No speech heard");return;}
                    onEndOfSpeech();
                    if(current())try{speech.stopListening();}catch(RuntimeException e){done("Mic interrupted · tap to retry");}
                };
                private boolean current(){return ticket==serial&&!closed&&speech!=null;}
                {
                    ui.postDelayed(()->{
                        if(current()&&turn.waiting(serial)){
                            service.holdAutomaticInput();done("Mic not ready · tap to retry");
                        }
                    },4000);
                }
                private void prompt(){
                    if(!current()||!turn.ready(serial))return;
                    ready=true;ui.postDelayed(endpoint,preferences.timeout());
                    service.buddyPhase("Speak now",ArrowIslandSessions.Phase.LISTENING);
                    chip.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    show(WakeFace.Phase.LISTENING,topic?"What to search on "+topicPrompt.app.label+"?":conversation.following()?"Listening again":"Speak now");
                }
                public void onReadyForSpeech(Bundle b){prompt();}
                public void onBeginningOfSpeech(){if(current()){heard=true;if(natural!=null)natural.speechSignal();prompt();}}
                public void onRmsChanged(float level){
                    if(!current()||!Float.isFinite(level))return;
                    if(turn.listening(serial)){
                        face.amplitude(level);
                        // Submits no partial text. Android must still return a final, current ticket.
                        if(natural!=null&&natural.sample(SystemClock.elapsedRealtime(),level))endpoint.run();
                    }
                }
                public void onBufferReceived(byte[] data){}
                public void onEndOfSpeech(){
                    if(!current()||!turn.end(serial))return;
                    ui.removeCallbacks(endpoint);
                    ui.postDelayed(()->{if(current()&&turn.fail(serial))done("Speech timed out");},4000);
                    service.buddyPhase("Processing speech…",ArrowIslandSessions.Phase.THINKING);
                    show(WakeFace.Phase.THINKING,"Processing…");
                }
                public void onPartialResults(Bundle b){
                    if(!current() || !(turn.waiting(serial)||turn.listening(serial)) || b==null)return;
                    ArrayList<String> words=b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if(words==null||words.isEmpty()||words.get(0)==null||words.get(0).trim().isEmpty())return;
                    heard=true;if(natural!=null)natural.speechSignal();prompt();
                    // Never dispatch partial speech or expose raw speech over another application.
                    chip.setText("Hearing you… · Cancel");
                }
                public void onEvent(int event,Bundle b){}
                public void onError(int code){
                    if(!current())return;
                    if(!turn.fail(serial))return;
                    if(WakeService.muted(service)){done(BuddyAccess.MUTED.message);return;}
                    if(BuddySession.recognizerRetry(attempt,provider==null,heard||ready,code)>=0){
                        recover(next,topicPrompt,attempt,code);
                    }else if(conversation.following()&&(code==SpeechRecognizer.ERROR_SPEECH_TIMEOUT||
                            code==SpeechRecognizer.ERROR_NO_MATCH))done("Conversation paused");
                    else micFailure(code);
                }
                public void onResults(Bundle data){
                    if(!current())return;
                    if(turn.waiting(serial)){done("Mic did not become ready");return;}
                    if(!turn.result(serial)||!service.checkHeadsets())return;
                    ArrayList<String> words=data==null?null:data.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    String wordsHeard=words==null||words.isEmpty()?null:words.get(0);
                    if(WakeConversation.stop(wordsHeard)){WakeService.stopBuddyAndTasks(service);return;}
                    if(WakeConversation.pauseInput(wordsHeard)){
                        // Local explicit mic pause even if a media player has started;
                        // drop ephemeral context and suppress all automatic input.
                        service.holdAutomaticInput();forgetTask();recentApp.clear();BuddySceneCue.cancel();
                        done("Mic paused · hold Buddy for Resume");return;
                    }
                    if(!permitted()||!conversation.active(SystemClock.elapsedRealtime())){done("Conversation ended");return;}
                    if((topic||conversation.following())&&mediaPlaying()){
                        service.holdAutomaticInput();done("Media playing · Tap to speak");return;
                    }
                    if(BuddySession.cancelWord(wordsHeard)||WakeCommand.cancelled(wordsHeard)){forgetTask();recentApp.clear();done("Cancelled");return;}
                    if(!topic && DeviceAppMatch.INSTANCE.contactPhrase(wordsHeard)){
                        if(!session.submit(voiceTurn,"Private contact review")){done("No speech heard");return;}
                        var goal=DeviceAppMatch.INSTANCE.contactGoal(wordsHeard);
                        if(provider!=null||goal==null){done(provider!=null?"Use on-device dictation or type a draft in Arrow":"Check the recipient and draft privately in Arrow");return;}
                        ui.removeCallbacksAndMessages(null);release();forgetTask();recentApp.clear();conversation.forgetDestination();
                        service.buddyPhase("Review communication",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
                        reviewPrompt("Tap to review privately in Arrow",false,()->{
                            if(ticket!=serial||closed||!permitted()||!conversation.active(SystemClock.elapsedRealtime())){done("Review expired");return;}
                            service.holdAutomaticInput();
                            boolean opened=BuddyContactActivity.open(service,goal);
                            done(opened?"Private review requested · nothing sent":"Private review unavailable");
                        });
                        return;
                    }
                    if(!session.submit(voiceTurn,wordsHeard)){done("No speech heard");return;}
                    BuddySceneCue.Cue sceneCue=sceneTurn==null?null:BuddySceneCue.parse(wordsHeard);
                    if(sceneCue!=null){
                        ui.removeCallbacksAndMessages(null);release();
                        if(!BuddySceneCue.submit(sceneTurn,sceneCue,SystemClock.elapsedRealtime())){done("Scene changed · try again");return;}
                        forgetTask();recentApp.clear();conversation.forgetDestination();
                        // The viewer independently consumes the receipt and rechecks its current
                        // revision. Delivery is not proof of an edit or rendered frame.
                        if(sceneCue==BuddySceneCue.Cue.LESSON||sceneCue==BuddySceneCue.Cue.HINDI)
                            service.holdAutomaticInput();
                        continueAfterTurn(null,"Sent to 3D viewer");return;
                    }
                    if(!topic&&BuddyOrganizerDraft.requested(wordsHeard)){reviewOrganizer(wordsHeard,ticket);return;}
                    String phrase=WakeCommand.normalize(wordsHeard);
                    String savedScene=topic?null:BuddyScene.project(wordsHeard,provider==null);
                    if(savedScene!=null){forgetTask();recentApp.clear();openScene(savedScene,ticket);return;}
                    WakeCommand inferred=recentApp.takeSearch(wordsHeard,SystemClock.elapsedRealtime());
                    if(!topic&&routeTask(phrase,ticket))return;
                    forgetTask();
                    WakeCommand combined=topic?null:BuddyTaskContext.combinedSearch(phrase);
                    if(combined!=null){
                        ui.removeCallbacksAndMessages(null);release();
                        launchNow(combined,ticket,-1);return;
                    }
                    if(!topic && BuddyRoute.compound(wordsHeard)){
                        if(provider==null&&PhoneAgentService.proposeLocalJourney(phrase)){done("Review workflow on Phone Agent");return;}
                        BuddyRoute route=BuddyRoute.spoken(wordsHeard);
                        if(route==null)done("Heard you · try one action at a time");
                        else reviewRoute(route,next);
                        return;
                    }
                    String scene=topic?null:BuddyScene.parse(wordsHeard);
                    if(scene!=null){openScene(scene,ticket);return;}
                    if(!topic&&BuddyPause.requested(phrase)){pauseMedia(ticket);return;}
                    if(!topic&&PhoneAgentService.proposeNavigation(phrase,provider==null)){
                        done("Review on Phone Agent");return;
                    }
                    AgentBuddyScreen.Question question=topic?null:AgentBuddyScreen.parse(wordsHeard);
                    if(question!=null){offerRead(question);return;}
                    WakeCommand.TopicPrompt missing=topic?null:WakeCommand.incompleteSearch(wordsHeard,SystemClock.elapsedRealtime());
                    if(missing!=null){
                        release();ui.removeCallbacksAndMessages(null);
                        // A system speech grant is single-utterance, never chained. For a
                        // local tap-only session, explicitly ask before opening the mic again.
                        if(provider!=null||!service.canContinueListening()){done("Tap and say the full search for "+missing.app.label);return;}
                        String topicQuestion="What to search on "+missing.app.label+"?";
                        Runnable ask=()->{
                            if(ticket==serial&&!closed&&resume==next&&permitted()&&missing.fresh(SystemClock.elapsedRealtime()))
                                recognize(next,missing,0);
                            else done("Search question expired");
                        };
                        if(followUp){show(WakeFace.Phase.PREPARING,topicQuestion);ui.postDelayed(ask,600);}
                        else{service.buddyPhase("Review microphone turn",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
                            reviewPrompt(topicQuestion+"\nTap to speak once",false,ask);}
                        return;
                    }

                    String answer=topic||!followUp?null:conversation.answer(wordsHeard);
                    if(answer!=null){
                        ui.removeCallbacksAndMessages(null);
                        release();
                        show(WakeFace.Phase.RESULT,answer);
                        ui.postDelayed(()->continueAfterTurn(null,"Ready"),2700);
                        return;
                    }
                    WakeCommand saved=topic?null:BuddyShortcutShelf.spoken(service,wordsHeard);
                    WakeCommand command=topic?topicPrompt.answer(wordsHeard,SystemClock.elapsedRealtime()):
                        saved!=null?saved:conversation.resolve(wordsHeard,false);
                    if(command==null&&inferred==null&&!topic&&WakeCommand.isSearchPhrase(phrase)&&
                            acceptsRoute()&&PhoneAgentService.canCheckYouTube()&&
                            PhoneAgentService.buddyForegroundWindow(VoiceLaunchPolicy.YOUTUBE)>=0){
                        inferred=WakeCommand.resolve(phrase,WakeCommand.Target.YOUTUBE,false);
                    }
                    if(!permitted()){done("Cancelled");return;}
                    if(command==null && (topic || inferred==null)){
                        if(!topic && DeviceVoiceLaunch.query(phrase)!=null){
                            ui.removeCallbacksAndMessages(null);
                            release();
                            forgetTask();recentApp.clear();
                            conversation.forgetDestination();
                            lookupApp(ticket,phrase,null);
                            return;
                        }
                        if(topic)done("Search not supported · try another topic");
                        else offerVoiceNavigation(phrase,ticket);
                        return;
                    }
                    ui.removeCallbacksAndMessages(null);release();
                    WakeCommand selected=command!=null?command:inferred;
                    // Both forms of remembered context (another manual tap or an opted-in
                    // conversational turn) must use the same destination review boundary.
                    boolean contextual=BuddyRoute.usesSearchContext(selected,wordsHeard,topic,saved!=null);
                    int window=contextual&&verifySearch?PhoneAgentService.buddyForegroundWindow(selected.target.pkg):-1;
                    switch(BuddyRoute.searchGate(contextual,verifySearch,window)){
                        case CANCEL -> done("App changed or unavailable · search cancelled");
                        case CURRENT_WINDOW -> launchNow(selected,ticket,window);
                        case EXPLICIT -> launchNow(selected,ticket,-1);
                        case REVIEW -> {
                            service.buddyPhase("Review search",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
                            reviewPrompt("Tap here to search "+selected.target.label+"\n"+selected.query,false,()->{
                                launchNow(selected,ticket,-1);
                            });
                        }
                    }
                }
            });
            // Android enforces microphone permissions; proactively end this turn if our
            // visible UI/permission boundary disappears before recognizer callbacks arrive.
            ui.postDelayed(new Runnable(){public void run(){
                if(closed||serial!=ticket||speech==null)return;
                if(!service.ordinaryAudio()){
                    service.holdAutomaticInput();done("Call audio in use · tap afterwards");return;
                }
                if(!permitted()){done("Listening stopped · Buddy no longer available");return;}
                ui.postDelayed(this,250);
            }},250);
            Intent request=new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,provider==null)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,true)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS,1);
            preferences.configure(request,provider==null);
            speech.startListening(request);
        }catch(RuntimeException e){done("Speech unavailable");}
    }
    private void lookupApp(long ticket,String phrase,DeviceVoiceLaunch.Review review){
        long started=SystemClock.elapsedRealtime();
        show(WakeFace.Phase.THINKING,review==null?"Finding app…":"Checking app…");
        Runnable timeout=()->{if(ticket==serial&&!closed)done("App lookup timed out");};
        ui.postDelayed(timeout,4000);
        new Thread(()->{
            DeviceVoiceLaunch.Target target=DeviceVoiceLaunch.resolve(service,phrase);
            ui.post(()->{
                if(ticket!=serial||closed)return;
                ui.removeCallbacks(timeout);
                long now=SystemClock.elapsedRealtime();
                if(now-started>=4000||!permitted()||!conversation.active(now)){done("Cancelled");return;}
                if(review==null){
                    if(target==null){done("No unique match · say the full app name");return;}
                    DeviceInstalledApp app=target.getApp();
                    DeviceVoiceLaunch.Review offer=new DeviceVoiceLaunch.Review(target);
                    service.buddyPhase("Review app",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
                    reviewPrompt("Tap here to open "+app.getLabel()+"\n"+app.getPackageName(),false,
                        ()->lookupApp(ticket,phrase,offer));
                    return;
                }
                try{
                    Intent action=review.consume(target);
                    if(action==null){done("App changed · cancelled");return;}
                    service.buddyPhase("Opening app…",ArrowIslandSessions.Phase.EXECUTING);
                    if(!permitted()){done("Cancelled");return;}
                    service.startActivity(action);
                    if(!verifySearch){done("Open request sent · unverified");return;}
                    BuddyWindowProof proof=new BuddyWindowProof(SystemClock.elapsedRealtime());
                    service.buddyPhase("Checking app…",ArrowIslandSessions.Phase.VERIFYING);
                    DeviceInstalledApp app=target.getApp();
                    ui.postDelayed(()->checkOpened(null,app.getPackageName(),app.getLabel(),ticket,proof),300);
                }catch(RuntimeException blocked){done("Unable to open app");}
            });
        },"Arrow-app-lookup").start();
    }
    private void offerVoiceNavigation(String phrase,long ticket){
        ui.removeCallbacksAndMessages(null);
        release();
        if(!BuddyVoiceChoice.eligible(phrase)){
            done("Heard you · only public navigation is supported");return;
        }
        PhonePlanning.NavigationSelection selection=PhonePlanning.INSTANCE.selection();
        if(selection==null){done("Heard you · enable ChatGPT phone navigation in Settings");return;}
        if(!PhoneAgentService.buddyConnected()){done("Heard you · enable Phone Agent");return;}
        service.buddyPhase("Review AI request",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
        reviewPrompt("Send once to OpenAI ("+selection.getModel()+") for navigation?\n“"+phrase+"”\nTap to send",false,()->{
            if(!conversation.active(SystemClock.elapsedRealtime())||!PhoneAgentService.buddyConnected()){
                done("Navigation expired");return;
            }
            BuddyVoiceChoice choice=new BuddyVoiceChoice();
            AgentBrain brain=PhonePlanning.INSTANCE.brain(choice,selection);
            if(brain==null){done("Reconnect ChatGPT in Settings");return;}
            pendingVoice=brain;
            show(WakeFace.Phase.THINKING,"Asking ChatGPT · Tap to cancel");
            service.buddyPhase("Understanding request",ArrowIslandSessions.Phase.THINKING);
            ui.postDelayed(()->{if(pendingVoice==brain)done("ChatGPT timed out");},20000);
            new Thread(()->{
                AgentBrain.Result result=brain.turn(phrase);
                String label=choice.proposed(result);
                ui.post(()->{
                    if(closed||ticket!=serial||pendingVoice!=brain)return;
                    if(!permitted()||!conversation.active(SystemClock.elapsedRealtime())||
                        selection!=PhonePlanning.INSTANCE.selection()){done("Navigation expired");return;}
                    if(label==null){
                        done(result==AgentBrain.Result.FAILED?"ChatGPT unavailable · check connection":
                            "Try Search, Videos, Library, Albums or Downloads");return;
                    }
                    // The phone service checks its own scope and asks separately before any action.
                    if(PhoneAgentService.proposeNavigation("Open "+label,false))done("Review "+label+" in Phone Agent");
                    else done("Start reviewed discovery in Phone Agent");
                });
            },"BuddyVoiceChoice").start();
        });
    }
    private void launchNow(WakeCommand command,long ticket,int expectedWindow){launchNow(command,ticket,expectedWindow,null);}
    // Non-null origin is supplied ONLY from the reviewed same-query transfer above.
    private void launchNow(WakeCommand command,long ticket,int expectedWindow,WakeCommand.Target origin){
        if(ticket!=serial||closed)return;
        if(!permitted()||!conversation.active(SystemClock.elapsedRealtime())){done("Cancelled");return;}
        if(expectedWindow>=0&&PhoneAgentService.buddyForegroundWindow(command.target.pkg)!=expectedWindow){
            done("App changed · search cancelled");return;
        }
        launch(command,origin);
    }
    private void launch(WakeCommand command,WakeCommand.Target origin){
        try{
            if(!BuddyShortcutShelf.current(command)){done("Shortcut changed · cancelled");return;}
            Intent action=VoiceLaunchController.buddyIntent(service,command);
            if(action==null||!permitted()){done("Cannot open "+command.target.label);return;}
            session.update(session.id,voiceTurn,BuddySession.State.EXECUTING);
            show(WakeFace.Phase.EXECUTING,"Opening…");
            service.buddyPhase("Opening app…",ArrowIslandSessions.Phase.EXECUTING);
            if(!permitted()){done("Cannot open app safely");return;}
            service.startActivity(action.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            // The camera may take input immediately even before its foreground is proven.
            // Relinquish both follow-up ASR and the passive wake recorder, including if
            // foreground verification times out; the intent does not take a picture.
            if(command.target==WakeCommand.Target.CAMERA)service.holdAutomaticInput();
            long sent=SystemClock.elapsedRealtime();
            recentApp.dispatched(command,sent);
            if(verifySearch && command.target==WakeCommand.Target.YOUTUBE && !command.query.isEmpty()){
                service.buddyPhase("Checking result…",ArrowIslandSessions.Phase.VERIFYING);
                show(WakeFace.Phase.THINKING,"Checking YouTube…");
                long ticket=serial;
                BuddyWindowProof proof=new BuddyWindowProof(sent);
                ui.postDelayed(()->checkSearch(command,ticket,proof,origin),800);
            }else if(verifySearch&&origin!=null&&!command.query.isEmpty()&&
                    (command.target==WakeCommand.Target.SPOTIFY||command.target==WakeCommand.Target.MAPS)){
                long ticket=serial;
                service.buddyPhase("Checking approved search",ArrowIslandSessions.Phase.VERIFYING);
                show(WakeFace.Phase.THINKING,"Checking "+command.target.label+"…");
                ui.postDelayed(()->checkTransfer(command,origin,ticket,new BuddyCheckedTransfer(sent),null),400);
            }else if(verifySearch && command.query.isEmpty()){
                // Compare the package Android was actually asked to launch. Never
                // inspect text here; an app opening is not proof of an in-app task.
                String pkg=action.getComponent()!=null?action.getComponent().getPackageName():action.getPackage();
                if(pkg==null||pkg.equals(service.getPackageName())){continueAfterTurn(command,"Open request sent · unverified");return;}
                service.buddyPhase("Checking app…",ArrowIslandSessions.Phase.VERIFYING);
                show(WakeFace.Phase.THINKING,"Checking app…");
                long ticket=serial;
                BuddyWindowProof proof=new BuddyWindowProof(sent);
                ui.postDelayed(()->checkOpened(command,pkg,command.target.label,ticket,proof),300);
            }else continueAfterTurn(command,command.query.isEmpty()?"Open request sent · unverified":"Search sent · unverified");
        }catch(RuntimeException blocked){done("Unable to open "+command.target.label);}
    }
    private void checkOpened(WakeCommand command,String pkg,String label,long ticket,BuddyWindowProof proof){
        if(ticket!=serial||closed)return;
        if(!permitted()){done("Open request sent · unverified");return;}
        long now=SystemClock.elapsedRealtime();
        if(!proof.expired(now)){
            int window=PhoneAgentService.buddyForegroundWindow(pkg);
            if(!proof.sample(now,window)){
                ui.postDelayed(()->checkOpened(command,pkg,label,ticket,proof),350);
                return;
            }
            if(command!=null)BuddyShortcutShelf.verified(service,command);
            continueAfterTurn(command,label+" is open");
        }else {
            recentApp.clear();
            done("Couldn’t verify app · Tap to retry");
        }
    }
    private void checkTransfer(WakeCommand command,WakeCommand.Target origin,long ticket,BuddyCheckedTransfer gate,java.util.function.BooleanSupplier witness){
        if(ticket!=serial||closed)return;
        long now=SystemClock.elapsedRealtime();
        if(!permitted()||!acceptsRoute()||!conversation.active(now)){done("Search sent · unverified");return;}
        int window=PhoneAgentService.buddyForegroundWindow(command.target.pkg);
        switch(gate.sample(now,window)){
            case END: done("Search sent · results unverified");return;
            case OPEN:
                witness=PhoneAgentService.routeResultProbe(command.target.pkg,command.query,window);
                if(witness==null){done("Search sent · check results");return;}
                break;
            case CHECK:
                if(witness==null){done("Search sent · check results");return;}
                if(witness.getAsBoolean()){
                    long latest=SystemClock.elapsedRealtime();
                    if(ticket!=serial||closed)return;
                    if(!permitted()||!acceptsRoute()||!conversation.active(latest)||
                        !gate.finish(latest,PhoneAgentService.buddyForegroundWindow(command.target.pkg))){
                        done("App changed · results unverified");return;
                    }
                    remember(command,window,false,origin);
                    continueAfterTurn(command,command.target.label+" results found");return;
                }
                break;
            case WAIT: break;
        }
        final java.util.function.BooleanSupplier probe=witness;
        ui.postDelayed(()->checkTransfer(command,origin,ticket,gate,probe),350);
    }
    private void checkSearch(WakeCommand command,long ticket,BuddyWindowProof proof,WakeCommand.Target origin){
        if(ticket!=serial||closed)return;
        long now=SystemClock.elapsedRealtime();
        if(!permitted()||!conversation.active(now)||proof.expired(now)){done("Search sent · unverified");return;}
        int window=PhoneAgentService.buddyForegroundWindow(command.target.pkg);
        // Require two observations of this query in the same foreground window.
        // A missing result, window transition or intervening lost permission resets proof.
        boolean matched=window>=0 && command.target==WakeCommand.Target.YOUTUBE &&
            PhoneAgentService.checkBuddySearch(command.query,verifySearch) &&
            PhoneAgentService.buddyForegroundWindow(command.target.pkg)==window;
        now=SystemClock.elapsedRealtime();
        if(!permitted()||!conversation.active(now)){done("Search sent · unverified");return;}
        if(proof.sample(now,matched?window:-1)){
            BuddyShortcutShelf.verified(service,command);
            remember(command,window,false,origin);
            if(openAfterSearch){
                openAfterSearch=false;
                offerChannel(ticket,false);
            }else continueAfterTurn(command,"YouTube results found");
        }else ui.postDelayed(()->checkSearch(command,ticket,proof,origin),450);
    }
    private void continueAfterTurn(WakeCommand command,String result){
        boolean verified=result.endsWith(" is open")||result.equals("YouTube results found")||result.equals("Spotify results found")||result.equals("Maps results found")||result.equals("Google Maps results found")||result.equals("Plan verified");
        session.update(session.id,voiceTurn,BuddySession.State.SUCCESS);
        if(command!=null&&!followUp&&!WakeService.handsFreeEnabled()&&!mediaPlaying()
                && command.target!=WakeCommand.Target.CAMERA && (verified||result.contains("sent")))
            cues.result(verified);
        if(provider!=null||!followUp||!service.canContinueListening()||!conversation.advance(command,SystemClock.elapsedRealtime())){
            done(result);return;
        }
        show(verified?WakeFace.Phase.SUCCESS:WakeFace.Phase.RESULT,result+"\nListening again soon · Cancel");
        long sent=SystemClock.elapsedRealtime();
        ui.postDelayed(()->{
            if(!followUp||!service.canContinueListening()||!permitted()||!conversation.active(SystemClock.elapsedRealtime())||
                    SystemClock.elapsedRealtime()-sent>3500){done(result);return;}
            if(mediaPlaying()){
                service.holdAutomaticInput();done("Media playing · Tap to speak");return;
            }
            recognize(resume,null,0);
        },1300);
    }
    @Override public void close(){
        BuddyOrganizerDraft.clear();BuddyScenePip.clear();BuddyScene.clear();BuddySceneCue.cancel();
        if(closed)return;
        forgetTask();recentApp.clear();
        session.stop();cues.close();
        closed=true;BuddyShortcutShelf.forgetPending();clearRead();conversation.clear();serial++;resume=null;ui.removeCallbacksAndMessages(null);release();
        try{service.unregisterReceiver(screenOff);}catch(IllegalArgumentException ignored){}
        dock.close();
        try{wm.removeViewImmediate(bar);}catch(RuntimeException ignored){}
    }
}
