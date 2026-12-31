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
    // Task reviews clear ui callbacks. Mic privacy deadlines must never share that queue.
    private final Handler micSafety=new Handler(Looper.getMainLooper());
    private final TextView chip,stopChip;
    private long stopAttemptTicket=Long.MIN_VALUE;
    private final LinearLayout bar,menu;
    private final TextView floatModel,timeline;
    private final BuddyTurnLog turns=new BuddyTurnLog();
    private final WakeFace face;
    private final WakeDock dock;
    // Private until the Phone Agent owner agrees to a shared adapter.
    private final BuddySession session=new BuddySession(new BuddySession.Events(){});
    private long voiceTurn;
    private final BuddyPreferences preferences;
    private final BuddyCues cues;
    private SpeechRecognizer speech;
    private TinyTurn offline;
    private AudioFocusRequest focus;
    // SpeechRecognizer callbacks (including focus loss) can arrive after destroy/abandon.
    // Separate the ordinary recognizer and the Stop-only listener even within the same serial.
    private Object focusOwner;
    private SpeechRecognizer stopSpeech;
    private BuddyNavStop stopWindow;
    private BuddyNavStop.Coverage stopCoverage;
    private boolean audioFocus(long ticket){
        AudioManager audio=service.getSystemService(AudioManager.class);
        if(audio==null)return false;
        Object lease=new Object();
        AudioFocusRequest request=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setOnAudioFocusChangeListener(change->{
                if(change<0 && ticket==serial && focusOwner==lease && focus!=null && !closed){
                    service.holdAutomaticInput();
                    done("Audio interrupted · tap when ready");
                }
            },ui).build();
        if(audio.requestAudioFocus(request)!=AudioManager.AUDIOFOCUS_REQUEST_GRANTED)return false;
        focus=request;focusOwner=lease;
        return true;
    }
    private AgentBuddyRead reader;
    private Runnable resume;
    private boolean closed,firstTurn=true;
    private final BroadcastReceiver screenOff=new BroadcastReceiver(){
        @Override public void onReceive(Context context,Intent intent){
            if(Intent.ACTION_SCREEN_OFF.equals(intent.getAction()))WakeService.stopBuddyAndTasks(service);
            else if(AudioManager.ACTION_MICROPHONE_MUTE_CHANGED.equals(intent.getAction()))service.checkMicrophonePrivacy(WakeBuddy.this);
        }
    };
    private long serial;
    private final WakeConversation conversation=new WakeConversation();
    private final AgentRuntime.SearchFollowUp recentSearch=new AgentRuntime.SearchFollowUp();
    private final Runnable expireSearch=recentSearch::clear;
    private void clearSearch(){
        expiry.removeCallbacks(expireSearch);
        recentSearch.clear();
    }
    private final BuddyTaskContext task=new BuddyTaskContext();
    private final BuddyTaskContext.Readback readback=new BuddyTaskContext.Readback();
    private final BuddyTaskContext.AppTrail appTrail=new BuddyTaskContext.AppTrail();
    private BuddyTaskContext.AppTrail.ReturnReview returning;
    private final Runnable expireReadback=()->{
        long now=SystemClock.elapsedRealtime();readback.expire(now);appTrail.expire(now);
    };
    private void forgetHistory(){clearSearch();PhoneAgentService.forgetBuddyNavigationHistory();forgetDirectionsPlace();PhoneAgentService.invalidateBuddyMemoryReview();expiry.removeCallbacks(expireReadback);readback.clear();appTrail.clear();returning=null;}
    private boolean beginTrail(WakeCommand command){
        var approved=returning;returning=null;
        if(!rememberLocally()||!acceptsRoute()){
            appTrail.clear();return approved==null;
        }
        long now=SystemClock.elapsedRealtime();var source=appTrail.source(now);
        int window=source==null?-1:PhoneAgentService.buddyForegroundWindow(source.pkg);
        if(approved!=null && (appTrail.consume(approved,window,SystemClock.elapsedRealtime())!=command||approved.origin()!=source)){
            appTrail.clear();return false;
        }
        appTrail.begin(command.target,window,serial,SystemClock.elapsedRealtime());return true;
    }
    private void verifiedTrail(WakeCommand command,int window){
        if(rememberLocally()&&acceptsRoute()){
            long now=SystemClock.elapsedRealtime();
            if(appTrail.verified(command.target,window,serial,now)){
                readback.foreground(command.target,now);scheduleHistoryExpiry();
            }
        }else appTrail.clear();
    }
    private boolean privateMemory;
    private boolean rememberLocally(){return !privateMemory&&provider==null&&followUp&&verifySearch&&permitted();}
    private void scheduleHistoryExpiry(){
        // Each new receipt posts a static purge; it captures no user words. Only a
        // bounded number of receipts can be produced during one conversation.
        expiry.postDelayed(expireReadback,BuddyTaskContext.TTL);
    }
    private void rememberResult(BuddyTaskContext.Readback.Kind kind,WakeCommand.Target app,String query){
        rememberResult(kind,app,query,-1);
    }
    private void rememberResult(BuddyTaskContext.Readback.Kind kind,WakeCommand.Target app,String query,int verifiedWindow){
        if(rememberLocally()){
            readback.witnessed(kind,app,query,verifiedWindow,SystemClock.elapsedRealtime());scheduleHistoryExpiry();
        }
    }
    private final Handler expiry=new Handler(Looper.getMainLooper());
    private final Runnable forget=task::clear;
    private boolean openAfterSearch,playAfterChannel;
    private ChannelObjective channelGoal;
    private PublicDetailGoal publicDetailGoal;
    private PhoneAgentService.DirectionsSource directionsPlace;
    private final Runnable expireDirectionsPlace=()->directionsPlace=null;
    private void forgetDirectionsPlace(){expiry.removeCallbacks(expireDirectionsPlace);directionsPlace=null;}
    private Runnable cancelLiveNavigation;
    private void resetGoal(){
        closeNavigationCoverage();
        Runnable cancel=cancelLiveNavigation;
        cancelLiveNavigation=null;
        if(cancel!=null)cancel.run();
        if(publicDetailGoal!=null){publicDetailGoal.stop();publicDetailGoal=null;}
        if(channelGoal!=null){channelGoal.stop();channelGoal=null;}
        openAfterSearch=false;
        playAfterChannel=false;
    }
    private void forgetTask(){
        clearSearch();
        forgetDirectionsPlace();
        resetGoal();
        expiry.removeCallbacks(forget);
        task.clear();
    }
    private void remember(WakeCommand search,int window,boolean channel){remember(search,window,channel,null);}
    private void remember(WakeCommand search,int window,boolean channel,WakeCommand.Target origin){
        if(!channel)verifiedTrail(search,window);
        if(origin==null)task.verified(search,window,SystemClock.elapsedRealtime(),channel);
        else task.verifiedTransfer(search,window,SystemClock.elapsedRealtime(),origin);
        expiry.removeCallbacks(forget);
        expiry.postDelayed(forget,BuddyTaskContext.TTL);
        if(rememberLocally()&&task.matches(window,SystemClock.elapsedRealtime())){
            readback.search(search,channel,window,SystemClock.elapsedRealtime());scheduleHistoryExpiry();
            if(!channel){
                var scope=PhoneAgentService.searchScope();
                if(scope!=null && window==scope.getWindow() && search.target.pkg.equals(scope.getPkg()))
                    keepVerifiedSearch(search.query,scope);
            }
        }
    }
    private final WakeConversation.RecentApp recentApp=new WakeConversation.RecentApp();
    // Accessibility interruption/unbind invalidates every scoped reference,
    // not just the remembered player title. Do not revive old context after
    // service permission returns, and terminate any live pending voice turn.
    void forgetReviewedTitle(){
        forgetSessionReferences(false);
        if(!closed&&resume!=null)done("Phone Agent interrupted · no further action");
    }
    void forgetSessionReferences(boolean makePrivate){
        turns.clear();
        forgetHistory();forgetTask();recentApp.clear();conversation.forgetDestination();
        BuddyShortcutShelf.forgetPending();
        if(makePrivate)privateMemory=true;
    }
    /** Settings revocation may arrive with a live proposal on another screen. Invalidate all
     * owners BEFORE releasing them. Unlike done(), this never calls the old wake/listen continuation. */
    void revokePersonalMemory(){
        if(closed)return;
        privateMemory=true;serial++;resume=null;runtimeUiOwner=null;routeTap=null;
        session.pause();
        ui.removeCallbacksAndMessages(null);
        clearRead();release();cues.interrupt();
        forgetSessionReferences(true);conversation.clear();
        BuddyOrganizerDraft.clear();BuddySkillRouter.clear();BuddySceneCue.cancel();
        menu.setVisibility(View.GONE);
    }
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
            }catch(RuntimeException denied){BuddyOrganizerDraft.clear();BuddySkillRouter.clear();done("Could not open organizer");}
        });
    }
    private void reviewCreative(BuddySkillRouter.Request request,long ticket){
        if(provider!=null){done("Use on-device speech or type in Skills");return;}
        release();ui.removeCallbacksAndMessages(null);forgetTask();recentApp.clear();conversation.forgetDestination();
        boolean draw=request.skill==BuddySkillRouter.Skill.DRAW;
        reviewPrompt(request.skill==BuddySkillRouter.Skill.MATCH?"Review this request and choose an Arrow skill locally?":draw?"Open this sketch idea in Arrow?":request.skill==BuddySkillRouter.Skill.NOTE_LOOKUP?"Review a local saved-note search in Arrow?":request.skill==BuddySkillRouter.Skill.EXCERPT?"Choose your own subtitle excerpt in Arrow?":"Open this lesson topic in Arrow?",false,()->{
            if(ticket!=serial||closed||!permitted()||!conversation.active(SystemClock.elapsedRealtime())){
                done("Skill review expired");return;
            }
            try{
                Intent own=service.getPackageManager().getLaunchIntentForPackage(service.getPackageName());
                if(own==null||own.getComponent()==null||!service.getPackageName().equals(own.getComponent().getPackageName())){done("Open Skills in Arrow");return;}
                String key=BuddySkillRouter.stage(request,SystemClock.elapsedRealtime(),ArrowIslandSessions.stopEpoch(),UUID.randomUUID().toString().replace("-",""));
                if(key==null){done("Skill review unavailable");return;}
                expiry.postDelayed(()->BuddySkillRouter.clearExpired(SystemClock.elapsedRealtime()),BuddySkillRouter.TTL);
                service.startActivity(new Intent(Intent.ACTION_VIEW,android.net.Uri.parse("arrow://buddy/skill/"+key))
                    .setComponent(own.getComponent()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP));
                service.holdAutomaticInput();done("Review in Skills · nothing sent");
            }catch(RuntimeException e){BuddySkillRouter.clear();done("Could not open Skills");}
        });
    }
    void setFollowUp(boolean enabled){
        if(!enabled){forgetHistory();recentApp.clear();forgetTask();}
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
        LinearLayout quick=new LinearLayout(overlay);
        menu.addView(quick);
        timeline=new TextView(overlay);
        timeline.setTextSize(13);
        timeline.setTextColor(0xffe8e0ff);
        timeline.setVisibility(View.GONE);
        menu.addView(timeline);
        menuItem(quick,"Scan",()->{
            if(closed || !menu.isShown() || WakeService.locked(service))return;
            owner.exitBuddyControls(false,true);
            if(closed)return;
            try{service.startActivity(new Intent(service,AgentScanActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));}
            catch(RuntimeException unavailable){idle("Open Scan in Screen help");}
        });
        menuItem(quick,"Recent",()->{
            if(closed || !menu.isShown() || WakeService.locked(service))return;
            timeline.setText(turns.recent(SystemClock.elapsedRealtime()));
            timeline.setVisibility(timeline.isShown()?View.GONE:View.VISIBLE);
        });
        menuItem(quick,"Clear",()->{turns.clear();timeline.setText("");timeline.setVisibility(View.GONE);});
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
        TextView stop=stopChip=new TextView(overlay);
        stop.setText("Stop");stop.setTextSize(15);stop.setLines(2);stop.setTextColor(0xffffc3bf);
        stop.setMinHeight(dp(48));stop.setMinWidth(Math.max(dp(60),
            (int)Math.ceil(stop.getPaint().measureText("Mic on"))+dp(18)));stop.setGravity(Gravity.CENTER);
        stop.setPadding(dp(9),0,dp(9),0);
        stop.setContentDescription("Stop Arrow Buddy");
        stop.setOnClickListener(v->WakeService.stopBuddyAndTasks(owner));
        bar.addView(stop);
        View.OnClickListener activate=v->{if(closed)return;if(menu.getVisibility()==View.VISIBLE)owner.exitBuddyControls(true,false);else if(resume!=null){forgetTask();done("Cancelled");}else owner.tapToSpeak();};
        chip.setOnClickListener(v->{
            if(routeTap!=null)routeTap.run();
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
            IntentFilter lifecycle=new IntentFilter(Intent.ACTION_SCREEN_OFF);
            lifecycle.addAction(AudioManager.ACTION_MICROPHONE_MUTE_CHANGED);
            service.registerReceiver(screenOff,lifecycle,Context.RECEIVER_NOT_EXPORTED);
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
        forgetHistory();
        BuddyOrganizerDraft.clear();BuddySkillRouter.clear();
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
    /** A headset change or Android privacy mute invalidates the entire pending turn. */
    void interruptInput(){
        forgetHistory();
        BuddyOrganizerDraft.clear();BuddySkillRouter.clear();
        if(closed)return;
        serial++;resume=null;ui.removeCallbacksAndMessages(null);clearRead();release();
        forgetTask();recentApp.clear();conversation.clear();session.cancel();cues.interrupt();
        BuddySceneCue.cancel();
    }
    void resumed(){session.resume();}
    void hideControls(){timeline.setText("");timeline.setVisibility(View.GONE);ui.removeCallbacksAndMessages(null);menu.setVisibility(View.GONE);}
    private void moveAside(){
        if(!closed&&menu.isShown()&&bar.isAttachedToWindow()&&!WakeService.locked(service)&&dock.moveSide())
            face.announceForAccessibility("Buddy moved to the other side");
    }
    void leaveGuideTargetVisible(int display,int left,int top,int right,int bottom){
        // Never move a pending authorization button under the user's finger.
        if(!closed&&menu.getVisibility()!=View.VISIBLE&&routeTap==null&&chip.isEnabled())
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
    void idle(String label){idle(label,false);}
    void idle(String label,boolean observed){
        if(closed||resume!=null)return;
        boolean compact="Hey Arrow".equals(label);
        boolean failed=label.matches("(?is).*(busy|unavailable|unverified|timed out|interrupted|blocked|not ready|cannot|could not|unable|no unique|no speech|allow mic|install offline).*");
        face.phase(observed?WakeFace.Phase.SUCCESS:failed?WakeFace.Phase.ERROR:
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
        if(!followUp||!preferences.longerConversation())conversation.restrictToDefault();
        return !closed && service.commandActive(this) && chip.isShown() && chip.isAttachedToWindow() && !WakeService.locked(service)
            && service.getSystemService(PowerManager.class).isInteractive()
            && WakeService.allowed(service) && ArrowShortcutOverlayService.allowed(service)
            && service.allowPendingVoice();
    }
    private boolean mediaPlaying(){
        android.media.AudioManager audio=service.getSystemService(android.media.AudioManager.class);
        return audio==null||audio.isMusicActive();
    }
    private void micBadge(boolean active){micBadge(active,false);}
    private void micBadge(boolean active,boolean corrections){
        stopChip.setText(active?"Stop\nMic on":"Stop");
        stopChip.setContentDescription(active?(corrections?"Stop Arrow Buddy. Local mic accepts Stop, Wait, or a replacement to review.":"Stop Arrow Buddy. Local microphone listening only for Stop."):"Stop Arrow Buddy");
    }
    private void release(){
        micSafety.removeCallbacksAndMessages(null);
        micBadge(false);
        BuddyNavStop window=stopWindow;stopWindow=null;if(window!=null)window.close();
        SpeechRecognizer interrupt=stopSpeech;stopSpeech=null;
        if(interrupt!=null)try{interrupt.destroy();}catch(RuntimeException ignored){}
        TinyTurn local=offline;offline=null;if(local!=null)local.close();
        SpeechRecognizer old=speech;speech=null;
        if(old!=null)try{old.destroy();}catch(RuntimeException ignored){}
        AudioFocusRequest held=focus;focus=null;focusOwner=null;
        if(held!=null)try{
            AudioManager audio=service.getSystemService(AudioManager.class);
            if(audio!=null)audio.abandonAudioFocusRequest(held);
        }catch(RuntimeException ignored){}
        WakeMic.releaseExternal(this);
    }
    private AgentRuntime runtime;
    private AgentSarvamTurn sarvam;
    private Object runtimeUiOwner; // A single voice ticket can contain several reviewed app legs.
    private AgentBrain pendingVoice;
    private AgentBrain.Model pendingDraft;
    private VoiceSearchDraft draftTicket;
    private void clearRead(){
        if(sarvam!=null){sarvam.close();sarvam=null;}
        runtimeUiOwner=null;
        if(runtime!=null){runtime.cancel();runtime=null;}
        if(pendingVoice!=null){pendingVoice.cancel();pendingVoice=null;}
        if(pendingDraft!=null){pendingDraft.cancel();pendingDraft=null;}
        if(draftTicket!=null){draftTicket.cancel();draftTicket=null;}
        routeTap=null;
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
        if(!route.spoken){
            voiceTurn=session.beginReviewedRequest();
            if(voiceTurn<0){done("Another Buddy task is active");return;}
        }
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
        long ticket=serial;
        BuddySession.Review offered=session.beginReview(session.id,voiceTurn,SystemClock.elapsedRealtime());
        if(offered==null){done("Review unavailable");return;}
        show(WakeFace.Phase.REVIEW,text);
        routeTap=null;
        chip.cancelPendingInputEvents();
        chip.setEnabled(false);
        ui.postDelayed(()->{
            if(ticket!=serial||closed||!session.ownsReview(offered))return;
            chip.setEnabled(true);
            routeTap=()->{
                if(ticket!=serial||closed||!session.ownsReview(offered))return;
                routeTap=null;
                ui.removeCallbacksAndMessages(null);
                if(!session.reviewReady(offered,SystemClock.elapsedRealtime())||!permitted()||!service.checkHeadsets()||(needsAgent&&!acceptsRoute())||chip.getLayout()==null||
                    chip.getLayout().getHeight()>chip.getHeight()-chip.getCompoundPaddingTop()-chip.getCompoundPaddingBottom()){
                    done("Review unavailable");return;
                }
                if(!session.confirm(offered,SystemClock.elapsedRealtime())){done("Review unavailable");return;}
                accepted.run();
            };
        },650);
        ui.postDelayed(()->{if(ticket==serial&&!closed&&session.ownsReview(offered))done(needsAgent?"Plan expired":"Review expired");},12000);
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
            if(!beginTrail(step)){done("App changed · nothing opened");return;}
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
                verifiedTrail(step,id);
                if(index+1<route.size())dispatch(route,index+1);
                else {
                    if(route.spoken){
                        if(!step.query.isEmpty())remember(step,id,false,route.priorSearchAt(index));
                        recentApp.dispatched(step,SystemClock.elapsedRealtime());
                        observedTurn(step,step.query.isEmpty()?step.target.label+" is open":"Plan verified");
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
    private void checkSuppliedTitle(String words,int window,boolean offerMemory,boolean finalSave,
                                     long ticket,java.util.function.IntSupplier receipt){
        if(ticket!=serial||closed)return;
        if(!rememberLocally()||!conversation.active(SystemClock.elapsedRealtime())||!acceptsRoute()||
            PhoneAgentService.buddyForegroundWindow(WakeCommand.Target.YOUTUBE.pkg)!=window){done("Title check ended · nothing saved");return;}
        var candidate=receipt!=null?receipt:PhoneAgentService.reviewedYouTubeTitle(window,words,
            ()->ticket==serial&&!closed&&!privateMemory&&followUp&&verifySearch&&provider==null);
        int proof=candidate==null?-1:candidate.getAsInt();
        if(proof==0){
            show(WakeFace.Phase.THINKING,"Checking YouTube player…");
            ui.postDelayed(()->checkSuppliedTitle(words,window,offerMemory,finalSave,ticket,candidate),350);return;
        }
        if(proof!=1&&proof!=2){done("Could not verify that exact player title · nothing saved");return;}
        if(finalSave){
            readback.rememberMatchedTitle(words,window,proof,SystemClock.elapsedRealtime());scheduleHistoryExpiry();
            observedTurn(null,"Matched title kept locally for 60s");return;
        }
        if(!offerMemory){observedTurn(null,"Exact player title matched · nothing saved");return;}
        service.buddyPhase("Review title memory",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
        routePrompt("Keep your matched words for 60s?\n"+words+"\nLocal only · no upload",
            ()->checkSuppliedTitle(words,window,false,true,ticket,null));
    }
    BuddyTaskContext.TaskLedger.Writer beginTaskReceipt(){
        if(closed||!rememberLocally())return null;
        // Timer captures neither the writer nor user data. Covers maximum run plus receipt TTL.
        expiry.postDelayed(expireReadback,90_000L+BuddyTaskContext.TTL);
        return readback.ledger.begin(SystemClock.elapsedRealtime(),ArrowIslandSessions.stopEpoch());
    }
    private boolean routeTask(String phrase,long ticket){
        long now=SystemClock.elapsedRealtime();
        var statusQuestion=BuddyTaskContext.TaskLedger.question(phrase);
        if(statusQuestion!=BuddyTaskContext.TaskLedger.Question.NONE){
            String status="Task history is unavailable in this session.";
            if(rememberLocally()){
                var format=BuddyTaskContext.MusicPreference.active.presentation(now);
                long stop=ArrowIslandSessions.stopEpoch();
                String pending=task.pendingRecap(statusQuestion,stop,now,format);
                status=pending!=null?pending:readback.ledger.answer(statusQuestion,now,stop,format);
            }
            ui.removeCallbacksAndMessages(null);release();show(WakeFace.Phase.RESULT,status);
            ui.postDelayed(()->{if(serial==ticket&&!closed)continueAfterTurn(null,"Ready");},2900);
            return true;
        }
        if(BuddyTaskContext.forgetTitleRequested(phrase)){
            readback.forgetTitle();done("Any remembered video title was cleared");return true;
        }
        String proposedTitle=BuddyTaskContext.proposedTitle(phrase);
        if(BuddyTaskContext.asksTitleCheck(phrase)){
            if(proposedTitle==null){done("Give one short, non-sensitive title");return true;}
            int window=rememberLocally()&&acceptsRoute()?PhoneAgentService.buddyForegroundWindow(WakeCommand.Target.YOUTUBE.pkg):-1;
            if(window<0||!PhoneAgentService.canCheckYouTube()){
                done("Needs local follow-ups, screen-check consent and the YouTube player");return true;
            }
            ui.removeCallbacksAndMessages(null);release();
            service.buddyPhase("Review title check",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
            boolean keep=BuddyTaskContext.wantsToKeepTitle(phrase);
            routePrompt("Compare your title locally?\n"+proposedTitle+"\nYouTube player only",
                ()->checkSuppliedTitle(proposedTitle,window,keep,false,ticket,null));return true;
        }
        if(rememberLocally()){
            // User-supplied words are echoed only over their verified source app. Elsewhere a compact,
            // content-free statement is safe even if the user changed applications.
            String owner=readback.wordOwner(phrase,now);
            int originWindow=owner!=null&&acceptsRoute()?PhoneAgentService.buddyForegroundWindow(owner):-1;
            boolean inOrigin=originWindow>=0&&readback.titleWindowMatches(phrase,originWindow);
            String recall=readback.answer(phrase,now,inOrigin);
            if(recall!=null){
                ui.removeCallbacksAndMessages(null);release();show(WakeFace.Phase.RESULT,recall);
                ui.postDelayed(()->{if(serial==ticket&&!closed)continueAfterTurn(null,"Ready");},2400);
                return true;
            }
        }
        if(BuddyTaskContext.MusicPreference.asksPreference(phrase)){
            String answer=provider==null&&!privateMemory?BuddyTaskContext.MusicPreference.active.recall(now):"Saved preferences are not used in this session.";
            ui.removeCallbacksAndMessages(null);release();show(WakeFace.Phase.RESULT,answer);
            ui.postDelayed(()->{if(serial==ticket&&!closed)continueAfterTurn(null,"Ready");},2400);
            return true;
        }
        if(BuddyTaskContext.MusicPreference.requested(phrase)){
            var preference=BuddyTaskContext.MusicPreference.active;
            var review=provider==null&&!privateMemory?preference.propose(phrase,now):null;
            if(review==null){done("Name the music app, or choose it in Arrow memory settings");return true;}
            ui.removeCallbacksAndMessages(null);release();
            service.buddyPhase("Review music app",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
            boolean inspect=acceptsRoute()&&!review.command.query.isEmpty();
            reviewPrompt("Use your saved music app?\n"+review.command.preview()+
                (inspect?"\nCheck results locally":""),false,()->{
                if(ticket!=serial||closed||!permitted()||!conversation.active(SystemClock.elapsedRealtime())){done("Review cancelled");return;}
                WakeCommand chosen=preference.consume(review,SystemClock.elapsedRealtime());
                if(chosen==null){done("Preference changed · name the app");return;}
                forgetTask();launchNow(chosen,ticket,-1,null,inspect);
            });return true;
        }
        if(BuddyTaskContext.correctionRequested(phrase)&&task.source(now)!=null){
            WakeCommand.Target origin=task.source(now);
            int id=origin!=null&&acceptsRoute()?PhoneAgentService.buddyForegroundWindow(origin.pkg):-1;
            BuddyTaskContext.Correction review=provider==null?task.correct(phrase,id,now):null;
            if(review==null){done("Name the app and your new search");return true;}
            var windowFence=PhoneAgentService.reviewBuddyMemoryWindow(origin.pkg,id);
            if(windowFence==null){done("Review changed · repeat the search");return true;}
            ui.removeCallbacksAndMessages(null);release();
            service.buddyPhase("Review corrected search",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
            routePrompt("Replace search in "+origin.label+"?\n"+review.source.query+" → "+review.replacement.query+"\nCheck results locally",()->{
                if(ticket!=serial||closed||!permitted()||!acceptsRoute()||!windowFence.getAsBoolean()){done("Correction cancelled");return;}
                int liveWindow=PhoneAgentService.buddyForegroundWindow(origin.pkg);
                WakeCommand corrected=task.consume(review,liveWindow,SystemClock.elapsedRealtime());
                if(corrected==null){done("App or search changed · repeat the new search");return;}
                forgetTask();launchNow(corrected,ticket,liveWindow,null,true);
            });return true;
        }
        var searchRecall=BuddyTaskContext.Readback.replayRequested(phrase);
        if(searchRecall!=BuddyTaskContext.Readback.SearchKind.NONE && followUp && provider==null && verifySearch){
            WakeCommand.Target source=rememberLocally()&&acceptsRoute()?appTrail.source(now):null;
            int origin=source!=null?PhoneAgentService.buddyForegroundWindow(source.pkg):-1;
            var recalled=appTrail.matches(source,origin,now)?readback.replay(searchRecall,source,origin,now):null;
            if(recalled==null){done("No verified search in this app · say the new search words");return true;}
            var windowFence=PhoneAgentService.reviewBuddyMemoryWindow(source.pkg,origin);
            if(windowFence==null){done("Review changed · repeat the search");return true;}
            ui.removeCallbacksAndMessages(null);release();
            service.buddyPhase("Review verified search replay",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
            routePrompt("Repeat verified search?\n"+recalled.command.preview()+"\nCheck results locally",()->{
                if(ticket!=serial||closed||!rememberLocally()||!acceptsRoute()||!conversation.active(SystemClock.elapsedRealtime())||!windowFence.getAsBoolean()){
                    done("Search replay cancelled");return;
                }
                long at=SystemClock.elapsedRealtime();
                int window=PhoneAgentService.buddyForegroundWindow(source.pkg);
                WakeCommand command=appTrail.matches(source,window,at)?readback.consumeReplay(recalled,source,window,at):null;
                if(command==null){done("Search or app changed · nothing sent");return;}
                forgetTask();launchNow(command,ticket,window,null,true);
            });return true;
        }
        if(BuddyTaskContext.previousRequested(phrase)){
            WakeCommand.Target source=rememberLocally()&&acceptsRoute()?appTrail.source(now):null;
            int origin=source!=null?PhoneAgentService.buddyForegroundWindow(source.pkg):-1;
            var offer=appTrail.propose(origin,now);
            if(offer==null){appTrail.clear();forgetTask();done("No verified previous app · say the app name");return true;}
            var windowFence=PhoneAgentService.reviewBuddyMemoryWindow(source.pkg,origin);
            if(windowFence==null){done("Review changed · say the app name");return true;}
            ui.removeCallbacksAndMessages(null);release();
            service.buddyPhase("Review previous app",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
            routePrompt("Tap to reopen "+offer.command.target.label+" · no search replay",()->{
                if(ticket!=serial||closed||!rememberLocally()||!conversation.active(SystemClock.elapsedRealtime())||!windowFence.getAsBoolean()){
                    done("Return cancelled");return;
                }
                forgetTask();returning=offer;
                launchNow(offer.command,ticket,-1);
            });return true;
        }
        var entityRequest=readback.requestForTurn(phrase,ticket,ArrowIslandSessions.stopEpoch(),now);
        if(entityRequest!=null){
            if(!rememberLocally()||!acceptsRoute()){done("Use local verified follow-ups or name the search yourself");return true;}
            var ref=readback.resolve(entityRequest,now);
            if(ref.state()==BuddyTaskContext.Readback.Resolution.AMBIGUOUS
                    &&readback.beginClarification(entityRequest,ticket,ArrowIslandSessions.stopEpoch(),now)){
                ui.removeCallbacksAndMessages(null);release();
                continueAfterTurn(null,"Which verified match: latest or previous?");
                return true;
            }
            if(ref.state()!=BuddyTaskContext.Readback.Resolution.OK){
                done(switch(ref.state()){
                    case AMBIGUOUS -> "Name the exact match and destination.";
                    case UNSUPPORTED -> "Name an available search app and the exact words.";
                    default -> "No matching verified entity. Say the exact search words.";
                });return true;
            }
            var origin=ref.source();int window=PhoneAgentService.buddyForegroundWindow(origin.pkg);
            var offer=readback.reviewEntity(entityRequest,origin,window,now);
            var fence=offer==null?null:PhoneAgentService.reviewBuddyMemoryWindow(origin.pkg,window);
            if(offer==null||fence==null){done("The original verified app window is unavailable. Name your search.");return true;}
            ui.removeCallbacksAndMessages(null);release();
            service.buddyPhase("Review remembered search",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
            routePrompt("Reuse your verified search words from "+origin.label+"?\nSearch "+offer.command.target.label+" for: "+offer.command.query,()->{
                if(ticket!=serial||closed||!rememberLocally()||!acceptsRoute()||
                    !conversation.active(SystemClock.elapsedRealtime())||!fence.getAsBoolean()){
                    done("Review ended · nothing sent");return;
                }
                WakeCommand cmd=readback.consumeEntity(offer,origin,PhoneAgentService.buddyForegroundWindow(origin.pkg),SystemClock.elapsedRealtime());
                if(cmd==null){done("Remembered name or window changed · nothing sent");return;}
                forgetTask();launchNow(cmd,ticket,-1,origin);
            });return true;
        }
        if(!BuddyRoute.compound(phrase)&&BuddyTaskContext.repeats(phrase)){
            WakeCommand.Target origin=task.source(now);
            int source=origin!=null&&acceptsRoute()?PhoneAgentService.buddyForegroundWindow(origin.pkg):-1;
            var transfer=task.reviewTransfer(phrase,source,now);
            WakeCommand forward=transfer==null?null:transfer.command;
            if(forward==null||!task.matches(source,now)){
                forgetTask();done("Say the app and search words");return true;
            }
            var windowFence=PhoneAgentService.reviewBuddyMemoryWindow(origin.pkg,source);
            if(windowFence==null){done("Review changed · repeat the search");return true;}
            ui.removeCallbacksAndMessages(null);release();
            service.buddyPhase("Review search",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
            boolean listed=forward.target==WakeCommand.Target.SPOTIFY||forward.target==WakeCommand.Target.MAPS;
            routePrompt("Tap to search "+forward.target.label+"\n"+forward.query+
                (listed?"\nCheck results locally for up to 4s":""),()->{
                long time=SystemClock.elapsedRealtime();
                if(ticket!=serial||!conversation.active(time)||!task.matches(source,time)||
                        !acceptsRoute()||!windowFence.getAsBoolean()||task.source(time)!=origin||PhoneAgentService.buddyForegroundWindow(origin.pkg)!=source){
                    forgetTask();done("Source changed · cancelled");return;
                }
                WakeCommand reviewed=task.consumeTransfer(transfer,origin,PhoneAgentService.buddyForegroundWindow(origin.pkg),time);
                if(reviewed==null){done("Search changed · nothing sent");return;}
                forgetTask();launchNow(reviewed,ticket,-1,origin);
            });
            return true;
        }
        if(AgentMapsRoute.requested(phrase)){
            offerDirections(AgentMapsRoute.interpret(phrase),ticket);return true;
        }
        var publicGoal=PublicDetailGoal.interpret(phrase);
        if(publicGoal!=null){
            if(!acceptsRoute()){done("Enable Phone Agent and Buddy verification for public results");return true;}
            WakeCommand.Target dest=publicGoal.getKind()==PublicResultStep.Kind.PLACE?WakeCommand.Target.MAPS:WakeCommand.Target.SPOTIFY;
            WakeCommand cmd=WakeCommand.search(dest,publicGoal.getQuery());
            if(cmd==null||!dest.pkg.equals(publicGoal.getPkg())){done("Say the exact public "+publicGoal.getKind().getNoun()+" name");return true;}
            ui.removeCallbacksAndMessages(null);release();forgetTask();
            final PublicDetailGoal goal=new PublicDetailGoal(ticket,publicGoal,now);
            publicDetailGoal=goal;
            service.buddyPhase("Review search and detail goal",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
            routePrompt("Search "+dest.label+" for "+cmd.query+"?\nInspect results locally, then review opening the exact "+publicGoal.getKind().getNoun(),()->{
                if(ticket!=serial||closed||publicDetailGoal!=goal)return;
                if(!permitted()||!acceptsRoute()||!conversation.active(SystemClock.elapsedRealtime())||
                    !goal.beginSearch(ticket,dest.pkg,cmd.query,SystemClock.elapsedRealtime())){
                    done("Public detail search expired");return;
                }
                launchNow(cmd,ticket,-1,null,true);
            });return true;
        }
        if(PublicDetailGoal.unresolved(phrase)){
            done("Say the exact place, Spotify artist or album to inspect");return true;
        }
        var publicKind=PublicResultStep.requested(phrase);
        if(publicKind!=null){offerPublicResult(publicKind,ticket);return true;}
        var result=AgentChannel.resultRequested(phrase);
        boolean hasSearch=AgentChannel.backRequested(phrase) && task.source(now)==WakeCommand.Target.YOUTUBE&&task.subject(now)!=null&&acceptsRoute() &&
            task.matches(PhoneAgentService.buddyForegroundWindow(VoiceLaunchPolicy.YOUTUBE),now);
        boolean back=hasSearch&&AgentChannel.backRequested(phrase);
        // Current-player pause does not need (and must not borrow) an old search query.
        boolean visiblePlayer=BuddyPause.requested(phrase)&&acceptsRoute()&&PhoneAgentService.canCheckYouTube()
            &&PhoneAgentService.buddyForegroundWindow(VoiceLaunchPolicy.YOUTUBE)>=0;
        var player=visiblePlayer?AgentChannel.Stage.PAUSE:AgentChannel.playerRequested(phrase);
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
                if((result!=null || back) && (!task.matches(win,SystemClock.elapsedRealtime()) || !AgentChannel.sameSearch(subject,task.subject(SystemClock.elapsedRealtime())))){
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
        if(sequence==null&&!video&&!channel){
            if(ChannelObjective.unresolvedMediaRequest(phrase)){
                done("Say the search topic and a video title or rank, or name a creator and latest video");return true;
            }
            return false;
        }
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
            channelGoal=new ChannelObjective(ticket,search.query,sequence.getPlay(),SystemClock.elapsedRealtime(),sequence.getRanked(),sequence.getNamedTitle());
            if(sequence.getNamedOutcome()){
                String goal=sequence.getNamedTitle()!=null?"video titled "+sequence.getNamedTitle():
                    sequence.getRanked()==null?"channel → latest video":rankedCaption(sequence.getRanked());
                routePrompt("Search YouTube for "+search.query+"?\nReview "+goal,()->launchNow(search,ticket,window));
            }else launchNow(search,ticket,window);
            return true;
        }
        playAfterChannel=sequence!=null;
        offerChannel(ticket,video);
        return true;
    }
    private static String rankedCaption(AgentChannel.ResultPick pick){
        return (pick.getPosition()==0?"first ":"second ")+(pick.getVideosOnly()?"video":"result, only if it is a video");
    }
    private void offerSearchedVideo(long ticket,int window,ChannelObjective goal,String query){
        final var pick=goal.getRanked();
        if(!goal.getSearchedVideo() || goal.getMilestone()!=ChannelObjective.Milestone.SELECT_RESULT){done("Search goal changed");return;}
        java.util.function.BooleanSupplier valid=()->{
            long t=SystemClock.elapsedRealtime();
            return ticket==serial&&!closed&&goal==channelGoal&&goal.canInspectRank(ticket,window,t)&&permitted()&&acceptsRoute()&&conversation.active(t)&&
                query.equals(task.subject(t))&&task.matches(window,t)&&PhoneAgentService.canCheckYouTube()&&
                PhoneAgentService.buddyForegroundWindow(VoiceLaunchPolicy.YOUTUBE)==window;
        };
        if(!valid.getAsBoolean()){done("YouTube search changed · stopped");return;}
        service.buddyPhase("Review local results",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
        String caption=goal.getNamedTitle()!=null?"video titled "+goal.getNamedTitle():rankedCaption(pick);
        routePrompt("Tap to inspect "+caption+" in your results",()->
            inspectSearchedVideo(ticket,window,goal,query,valid));
    }
    private void inspectSearchedVideo(long ticket,int window,ChannelObjective goal,String query,java.util.function.BooleanSupplier valid){
        if(!valid.getAsBoolean()){done("Search or permission changed · stopped");return;}
        var review=goal.getNamedTitle()!=null?PhoneAgentService.reviewNamedVideo(window,query,goal.getNamedTitle()):
            PhoneAgentService.reviewVideoResult(window,goal.getRanked(),query);
        if(!valid.getAsBoolean()){done("Search or permission changed · stopped");return;}
        if(review==null || review.getStage()!=AgentChannel.Stage.PLAY){
            if(goal.permitRescan(ticket,window,SystemClock.elapsedRealtime())){
                routePrompt("No clear video yet. Tap to recheck this list once, or stop.",()->
                    inspectSearchedVideo(ticket,window,goal,query,valid));return;
            }
            done("Could not verify that result is a video · choose manually");return;
        }
        playAfterChannel=false;reviewChannelStep(review,ticket);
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
    private void resumeContinuation(long ticket){
        long now=SystemClock.elapsedRealtime();
        WakeCommand.Target app=rememberLocally()&&acceptsRoute()?task.source(now):null;
        int window=app==null?-1:PhoneAgentService.buddyForegroundWindow(app.pkg);
        var kind=task.continueContinuation(app,window,ticket,ArrowIslandSessions.stopEpoch(),SystemClock.elapsedRealtime());
        if(kind==null||publicDetailGoal!=null||channelGoal!=null){done("No safe unfinished task · give a new instruction");return;}
        // This is a new explicit action read/review, not the expired parent goal.
        if(kind==BuddyTaskContext.ContinuationKind.LATEST_VIDEO){resumeVerifiedLatest(window,ticket);return;}
        offerPublicResult(PublicResultStep.Kind.valueOf(kind.name()),ticket);
    }
    private void resumeVerifiedLatest(int window,long ticket){
        long now=SystemClock.elapsedRealtime();
        String subject=task.subject(now);
        if(subject==null||!task.onChannel(now)||!task.matches(window,now)||!PhoneAgentService.canCheckYouTube()){
            done("Show the verified YouTube channel · nothing opened");return;
        }
        var fence=PhoneAgentService.reviewBuddyMemoryWindow(VoiceLaunchPolicy.YOUTUBE,window);
        if(fence==null){done("Channel changed · nothing opened");return;}
        ui.removeCallbacksAndMessages(null);release();
        service.buddyPhase("Review unfinished channel goal",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
        routePrompt("Recheck Videos and Latest in this verified channel?",()->{
            long at=SystemClock.elapsedRealtime();
            if(ticket!=serial||closed||!rememberLocally()||!conversation.active(at)||!fence.getAsBoolean()||
                !task.onChannel(at)||!task.matches(window,at)||!subject.equals(task.subject(at))){
                done("Channel changed · nothing opened");return;
            }
            var review=PhoneAgentService.reviewChannel(window,true,subject);
            if(review==null||(review.getStage()!=AgentChannel.Stage.VIDEOS&&review.getStage()!=AgentChannel.Stage.LATEST&&
                    review.getStage()!=AgentChannel.Stage.PLAY)){
                done("No eligible latest video · choose manually");return;
            }
            reviewChannelStep(review,ticket);
        });
    }
    private void armLatestContinuation(ChannelObjective parent,long ticket,int window){
        if(parent!=null&&parent==channelGoal&&rememberLocally()){
            task.armContinuation(BuddyTaskContext.ContinuationKind.LATEST_VIDEO,ticket,window,
                ArrowIslandSessions.stopEpoch(),SystemClock.elapsedRealtime());
        }
    }
    private void interruptedLatest(String message,long ticket){
        boolean resumable=rememberLocally()&&task.suspendContinuation(ticket,ArrowIslandSessions.stopEpoch(),SystemClock.elapsedRealtime());
        done(resumable?"Latest not yet opened. Say Continue previous task to recheck.":message);
    }
    private void offerPublicResult(PublicResultStep.Kind kind,long ticket){
        offerPublicResult(kind,ticket,null);
    }
    private void offerPublicResult(PublicResultStep.Kind kind,long ticket,PublicDetailGoal goal){
        if(ticket!=serial||closed||goal!=publicDetailGoal)return;
        WakeCommand.Target app=kind==PublicResultStep.Kind.PLACE?WakeCommand.Target.MAPS:WakeCommand.Target.SPOTIFY;
        int win=acceptsRoute()?PhoneAgentService.buddyForegroundWindow(app.pkg):-1;
        String query=task.resultQuery(app,win,SystemClock.elapsedRealtime());
        if(win<0||query==null||(goal!=null&&(goal.getIntent().getKind()!=kind||
            !goal.inspecting(ticket,app.pkg,query,win,SystemClock.elapsedRealtime())))){
            done("First verify a "+app.label+" search for the exact name");return;
        }
        var windowFence=PhoneAgentService.reviewBuddyMemoryWindow(app.pkg,win);
        if(windowFence==null){done("Search or permission changed");return;}
        ui.removeCallbacksAndMessages(null);release();
        if(goal!=null&&rememberLocally()){
            task.armContinuation(BuddyTaskContext.ContinuationKind.valueOf(kind.name()),ticket,win,
                ArrowIslandSessions.stopEpoch(),SystemClock.elapsedRealtime());
        }
        java.util.function.BooleanSupplier live=()->ticket==serial&&!closed&&goal==publicDetailGoal&&permitted()&&acceptsRoute()&&
            conversation.active(SystemClock.elapsedRealtime())&&PhoneAgentService.buddyForegroundWindow(app.pkg)==win&&
            query.equals(task.resultQuery(app,win,SystemClock.elapsedRealtime()));
        service.buddyPhase("Review local screen access",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
        routePrompt("Tap to inspect "+app.label+" results locally for this "+kind.getNoun(),()->{
            if(!windowFence.getAsBoolean()){done("Search window changed · review ended");return;}
            inspectPublicResult(kind,ticket,goal,app,win,query,live);
        });
    }
    private void inspectPublicResult(PublicResultStep.Kind kind,long ticket,PublicDetailGoal goal,WakeCommand.Target app,int win,
            String query,java.util.function.BooleanSupplier live){
        if(ticket!=serial||closed||publicDetailGoal!=goal)return;
        if(!live.getAsBoolean()||(goal!=null&&!goal.inspecting(ticket,app.pkg,query,win,SystemClock.elapsedRealtime()))){
            done("Search or permission changed");return;
        }
        var review=PhoneAgentService.reviewPublicResult(win,kind,query);
        if(!live.getAsBoolean()){done("Search or permission changed");return;}
        if(review==null){
            if(goal!=null&&goal.permitRescan(ticket,app.pkg,query,win,SystemClock.elapsedRealtime())){
                routePrompt("No unique exact "+kind.getNoun()+". Tap to recheck this list once, or stop.",()->
                    inspectPublicResult(kind,ticket,goal,app,win,query,live));return;
            }
            boolean resumable=goal!=null&&rememberLocally()&&task.suspendContinuation(ticket,ArrowIslandSessions.stopEpoch(),SystemClock.elapsedRealtime());
            done(resumable?"No unique "+kind.getNoun()+". Say Continue previous task to recheck.":"No unique exact "+kind.getNoun()+" match · choose manually");return;
        }
        if(goal!=null&&!goal.review(ticket,review,app.pkg,review.getName(),win,SystemClock.elapsedRealtime())){
            done("Goal changed before review");return;
        }
        service.buddyPhase("Review result",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
        routePrompt("Tap to open this "+kind.getNoun()+" in "+app.label+"\n"+review.getName(),()->{
            if(ticket!=serial||closed||publicDetailGoal!=goal)return;
            task.forgetContinuation();
            if(!live.getAsBoolean()||(goal!=null&&!goal.approve(ticket,review,app.pkg,win,SystemClock.elapsedRealtime()))){
                done("Result review expired");return;
            }
            java.util.function.BooleanSupplier verifying=()->live.getAsBoolean()&&(goal==null||
                goal.awaitingDetail(ticket,review,app.pkg,win,SystemClock.elapsedRealtime()));
            if(!review.approve(verifying)){done("Result changed · not opened");return;}
            service.buddyPhase("Checking detail screen",ArrowIslandSessions.Phase.VERIFYING);
            show(WakeFace.Phase.THINKING,"Checking "+app.label+"…");
            long sent=SystemClock.elapsedRealtime();
            ui.postDelayed(new Runnable(){@Override public void run(){
                if(ticket!=serial||closed||publicDetailGoal!=goal)return;
                if(SystemClock.elapsedRealtime()-sent>4000||!verifying.getAsBoolean()){done("Tap sent · detail not verified");return;}
                if(review.verified(verifying)){
                    if(!verifying.getAsBoolean()||(goal!=null&&!goal.detail(ticket,review,app.pkg,win,SystemClock.elapsedRealtime()))){
                        done("Tap sent · detail not verified");return;
                    }
                        var ref=switch(kind){
                            case ARTIST -> BuddyTaskContext.Readback.Kind.ARTIST;
                            case ALBUM -> BuddyTaskContext.Readback.Kind.ALBUM;
                            case PLACE -> BuddyTaskContext.Readback.Kind.PLACE;
                        };
                        rememberResult(ref,app,query,win);forgetTask();
                        if(kind==PublicResultStep.Kind.PLACE&&rememberLocally()){
                            directionsPlace=review.takeDirectionsSource();
                            if(directionsPlace!=null)expiry.postDelayed(expireDirectionsPlace,AgentMapsRoute.PLACE_TTL);
                        }
                        observedTurn(null,"Verified "+kind.getNoun()+" details");
                    }
                    else ui.postDelayed(this,450);
            }},350);
        });
    }
    /** Only an actually verified place receipt in this consented Buddy session
     * can provide a destination. Explicit origin is mandatory; no location read. */
    private void offerDirections(AgentMapsRoute.Request request,long ticket){
        final var place=directionsPlace;
        if(request==null){
            done("Say directions from a named public place · no current location or navigation");return;
        }
        if(ticket!=serial||closed||place==null||!rememberLocally()||!acceptsRoute()||!place.directionsAvailable()){
            forgetDirectionsPlace();done("First verify the exact public place in Maps");return;
        }
        if(request.getOrigin()==null){
            continueAfterTurn(null,"Say directions from a named public place, such as Central Park");return;
        }
        if(request.getDestination()!=null&&!request.getDestination().equalsIgnoreCase(place.getName())){
            forgetDirectionsPlace();done("Destination differs · verify the new place first");return;
        }
        var readFence=place.directionsReadFence();
        if(readFence==null){forgetDirectionsPlace();done("Place changed · verify it again");return;}
        forgetDirectionsPlace(); // no repeated read/handoff from this continuation
        ui.removeCallbacksAndMessages(null);release();
        java.util.function.BooleanSupplier live=()->ticket==serial&&!closed&&rememberLocally()&&acceptsRoute()&&
            conversation.active(SystemClock.elapsedRealtime());
        service.buddyPhase("Review local place check",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
        routePrompt("Tap to recheck the verified Maps place locally before reviewing the route",()->{
            if(!live.getAsBoolean()||!readFence.getAsBoolean()){done("Place changed · route cancelled");return;}
            var review=place.offerDirections(request.getOrigin(),request.getDestination(),live);
            if(review==null||!live.getAsBoolean()){
                done("Could not verify the same Maps place or route handler · open directions manually");return;
            }
            service.buddyPhase("Review route preview",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
            routePrompt("Open Maps route preview?\nFrom: "+review.getOrigin()+"\nTo: "+review.getDestination()+
                "\nGoogle Maps may process these place names online. Arrow will not start navigation.",()->{
                if(!live.getAsBoolean()){done("Route review expired");return;}
                service.buddyPhase("Opening route preview",ArrowIslandSessions.Phase.EXECUTING);
                if(!review.approve(live)){done("Route preview unverified · check Maps");return;}
                service.buddyPhase("Checking route preview",ArrowIslandSessions.Phase.VERIFYING);
                show(WakeFace.Phase.THINKING,"Checking Maps route preview…");
                long sent=SystemClock.elapsedRealtime();
                ui.postDelayed(new Runnable(){@Override public void run(){
                    if(ticket!=serial||closed)return;
                    if(!live.getAsBoolean()||SystemClock.elapsedRealtime()-sent>4_000L){
                        done("Route preview requested · check Maps. Navigation was not requested.");return;
                    }
                    if(review.verified(live)){
                        observedTurn(null,"Maps route preview verified · check the route. Navigation was not started by Arrow.");return;
                    }
                    ui.postDelayed(this,450);
                }},350);
            });
        });
    }
    private void reviewChannelStep(PhoneAgentService.ChannelReview review,long ticket){
        if(ticket!=serial||closed)return;
        if(!permitted()||!acceptsRoute()||!conversation.active(SystemClock.elapsedRealtime())){
            done("Review expired");return;
        }
        final ChannelObjective currentGoal=channelGoal;
        if(currentGoal!=null && !currentGoal.offer(ticket,review,review.getStage(),review.getName(),review.getWindow(),SystemClock.elapsedRealtime())){
            done("Goal changed · review the current screen");return;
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
            case PREVIOUS -> "Tap for the named previous video";
        };
        service.buddyPhase("Review YouTube action",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
        routePrompt(prompt+"\n"+review.getName(),()->{
            if(ticket!=serial||closed)return;
            task.forgetContinuation(); // do not preserve any action once approval/attempt begins
            if(currentGoal!=null && (channelGoal!=currentGoal || !currentGoal.consume(ticket,review,review.getWindow(),SystemClock.elapsedRealtime()))){
                done("Goal review expired");return;
            }
            service.buddyPhase("YouTube action",ArrowIslandSessions.Phase.EXECUTING);
            if(!review.approve(()->ticket==serial&&permitted()&&acceptsRoute()&&
                    conversation.active(SystemClock.elapsedRealtime()))){
                done("Not verified · check YouTube");return;
            }
            show(WakeFace.Phase.THINKING,"Checking YouTube…");
            service.buddyPhase("Checking YouTube",ArrowIslandSessions.Phase.VERIFYING);
            checkChannel(review,ticket,SystemClock.elapsedRealtime(),currentGoal);
        });
    }
    private void checkChannel(PhoneAgentService.ChannelReview review,long ticket,long started,ChannelObjective expectedGoal){
        ui.postDelayed(()->{
            if(closed||ticket!=serial||channelGoal!=expectedGoal)return;
            long t=SystemClock.elapsedRealtime();
            if(!permitted()||!acceptsRoute()||!conversation.active(t)||t-started>4000||
                (expectedGoal!=null&&!expectedGoal.awaitingEvidence(ticket,review,review.getWindow(),t))){
                done("Tap sent · check YouTube");return;
            }
            if(!review.verified()){checkChannel(review,ticket,started,expectedGoal);return;}
            if(closed||ticket!=serial||channelGoal!=expectedGoal)return;
            if(!permitted()||!acceptsRoute()||!conversation.active(SystemClock.elapsedRealtime())){done("Verification expired");return;}
            if(channelGoal!=null&&!channelGoal.observed(ticket,review,review.getStage(),review.getName(),review.getWindow(),SystemClock.elapsedRealtime())){
                done("Goal changed · no further step");return;
            }
            if(channelGoal!=null&&channelGoal.getMilestone()==ChannelObjective.Milestone.COMPLETE)channelGoal=null;
            switch(review.getStage()){
                case VIDEOS, LATEST -> {
                    armLatestContinuation(expectedGoal,ticket,review.getWindow());
                    PhoneAgentService.ChannelReview next=review.nextReview();
                    if(next==null)interruptedLatest("Check YouTube",ticket);else reviewChannelStep(next,ticket);
                }
                case CHANNEL -> {
                    int window=review.getWindow();
                    // Only keep words the user supplied, never copy the scanned title into memory.
                    String subject=task.subject(SystemClock.elapsedRealtime());
                    if(subject!=null&&subject.equalsIgnoreCase(review.getName()))
                        remember(WakeCommand.search(WakeCommand.Target.YOUTUBE,subject),window,true);
                    if(playAfterChannel){
                        playAfterChannel=false;
                        armLatestContinuation(expectedGoal,ticket,window);
                        PhoneAgentService.ChannelReview next=review.latestReview();
                        if(next==null)interruptedLatest("Channel opened · cannot identify latest video",ticket);
                        else reviewChannelStep(next,ticket);
                    }else observedTurn(null,"Channel opened · "+review.getName());
                }
                case BACK_CHANNEL -> observedTurn(null,"Previous channel verified");
                case BACK_RESULTS -> observedTurn(null,"Previous search results verified");
                case PAUSE -> { rememberResult(BuddyTaskContext.Readback.Kind.PAUSED,WakeCommand.Target.YOUTUBE,null);done("Player shows this video paused"); }
                case PLAY, RESUME, NEXT, PREVIOUS -> {rememberResult(BuddyTaskContext.Readback.Kind.PLAYING,WakeCommand.Target.YOUTUBE,null);service.holdAutomaticInput();done("Player shows this video playing");}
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
        showReadApproval();
    }
    private void showReadApproval(){
        final AgentBuddyRead request=reader;
        reviewPrompt(request.getPkg()+"\nRead controls locally for 10s?\nTap here to allow",false,
            ()->approveRead(request));
    }
    private void approveRead(AgentBuddyRead request){
        if(request==null||reader!=request||!permitted()||bar.getDisplay()==null){done("Screen request cancelled");return;}
        ui.removeCallbacksAndMessages(null);
        show(WakeFace.Phase.THINKING,"Reading · Tap to end");
        request.start(bar.getDisplay(),()->reader==request && permitted(),
            answer->{if(reader==request&&!closed&&permitted())show(WakeFace.Phase.RESULT,answer+"\nLive · Tap to end");},
            reason->{
                if(reader!=request||closed)return;
                clearRead();
                done(reason);
            });
    }
    private void done(String message){done(message,false);}
    private void done(String message,boolean observed){
        if(closed||resume==null)return;
        task.finishContinuation(serial,ArrowIslandSessions.stopEpoch(),SystemClock.elapsedRealtime());
        appTrail.abandon();returning=null;PhoneAgentService.invalidateBuddyMemoryReview();
        resetGoal();
        if(privateMemory){forgetHistory();forgetTask();recentApp.clear();conversation.forgetDestination();}
        serial++;ui.removeCallbacksAndMessages(null);clearRead();release();
        Runnable next=resume;resume=null;
        conversation.clear();
        if("Cancelled".equals(message)){task.forgetContinuation();forgetHistory();BuddySceneCue.cancel();session.cancel();}
        else session.finishTurn();
        service.reportBuddy(message,observed);
        idle(message,observed);
        // A visible retry label must accept a tap immediately; never require another wake match.
        next.run();
    }
    void listen(Runnable next){
        BuddyOrganizerDraft.clear();BuddySkillRouter.clear();
        session.resume();cues.interrupt();
        conversation.start(SystemClock.elapsedRealtime(),provider==null&&followUp&&preferences.longerConversation());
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
        if(BuddySession.micNeedsUser(code))service.holdAutomaticInput();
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
        if(attempt==0)voiceTurn=topic?session.listenClarification(voiceTurn):session.listen();
        if(voiceTurn<0){done("Paused");return;}
        int mode=provider==null?TinyModels.selected(service):TinyModels.OFF;
        final TinyTurn local=mode==TinyModels.OFF?null:new TinyTurn(service,mode);
        offline=local;
        if(!WakeMic.claimExternal(local==null?this:local)){micFailure(SpeechRecognizer.ERROR_RECOGNIZER_BUSY);return;}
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
            if(local==null)speech=provider==null?SpeechRecognizer.createOnDeviceSpeechRecognizer(service):SpeechRecognizer.createSpeechRecognizer(service,provider);
            RecognitionListener callbacks=new RecognitionListener(){
                private boolean heard,ready;
                // Not offered to a separately selected (possibly network-backed) provider.
                private final BuddyEndpoint natural=provider==null?new BuddyEndpoint():null;
                private final Runnable endpoint=()->{
                    if(!current()||!turn.listening(serial))return;
                    if(local!=null){done("Listening limit reached · try again");return;}
                    if(!heard){done("No speech heard");return;}
                    onEndOfSpeech();
                    if(current())try{speech.stopListening();}catch(RuntimeException e){done("Mic interrupted · tap to retry");}
                };
                private boolean current(){return ticket==serial&&!closed&&(local==null?speech!=null:offline==local);}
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
                    if(local!=null && code==SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE){
                        done("Language unclear · try a longer command or choose English or हिन्दी");return;
                    }
                    if(local!=null && code==SpeechRecognizer.ERROR_AUDIO){
                        done("Offline voice unavailable · check mic or choose Android speech");return;
                    }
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
                    cues.heard(wordsHeard);
                    if(WakeConversation.stop(wordsHeard)){WakeService.stopBuddyAndTasks(service);return;}
                    if(WakeConversation.pauseInput(wordsHeard)||WakeConversation.waitHere(wordsHeard)){
                        // Local explicit mic pause even if a media player has started;
                        // drop ephemeral context and suppress all automatic input.
                        service.holdAutomaticInput();forgetHistory();forgetTask();recentApp.clear();BuddySceneCue.cancel();
                        done("Mic paused · hold Buddy for Resume");return;
                    }
                    if(!permitted()||!conversation.active(SystemClock.elapsedRealtime())){done("Conversation ended");return;}
                    var privacy=BuddyTaskContext.privacyRequest(wordsHeard);
                    if(privacy!=BuddyTaskContext.PrivacyRequest.NONE){
                        // Revocation needs no cloud account or second voice turn. A private
                        // Buddy lifespan may finish the current explicit task but keeps no
                        // cross-turn destinations and does not consult personal shortcuts.
                        forgetSessionReferences(privacy==BuddyTaskContext.PrivacyRequest.PRIVATE);
                        done(privateMemory?"Private Buddy · no cross-turn memory until Stop":"This conversation forgotten");return;
                    }
                    PhoneAgentService.setBuddyNavigationHistory(rememberLocally());
                    if((topic||conversation.following())&&mediaPlaying()){
                        service.holdAutomaticInput();done("Media playing · Tap to speak");return;
                    }
                    if(BuddySession.cancelWord(wordsHeard)||WakeCommand.cancelled(wordsHeard)){forgetTask();recentApp.clear();done("Cancelled");return;}
                    String followWords=WakeCommand.normalize(wordsHeard);
                    if(!topic && AgentRuntime.SearchFollowUp.requested(followWords) &&
                        task.forward(followWords,SystemClock.elapsedRealtime())==null){
                        if(!session.submit(voiceTurn,wordsHeard)){done("No speech heard");return;}
                        followVerifiedSearch(followWords,ticket);
                        return;
                    }
                    clearSearch();
                    if(!topic&&BuddyTaskContext.continuationRequested(wordsHeard)){
                        if(!session.submit(voiceTurn,"Continue reviewed task")){done("No speech heard");return;}
                        resumeContinuation(ticket);return;
                    }
                    // Checking progress neither executes nor abandons the independently
                    // verified, time-limited checkpoint. Any other new command still drops it.
                    if(topic||BuddyTaskContext.TaskLedger.question(wordsHeard)==BuddyTaskContext.TaskLedger.Question.NONE)
                        task.forgetContinuation();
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
                    BuddySkillRouter.Request direct=topic?null:BuddySkillRouter.direct(wordsHeard,provider==null);
                    if(!topic&&BuddySkillRouter.noteRequested(wordsHeard)){
                        // A private note lookup is never forwarded as a navigation question.
                        if(privateMemory||provider!=null)done("Use enabled local memory and on-device speech for saved notes");
                        else if(direct==null||direct.skill!=BuddySkillRouter.Skill.NOTE_LOOKUP)done("Say Find my note about a short topic");
                        else reviewCreative(direct,ticket);
                        return;
                    }
                    if(direct!=null&&direct.skill==BuddySkillRouter.Skill.ORGANIZER){reviewOrganizer(wordsHeard,ticket);return;}
                    String phrase=WakeCommand.normalize(wordsHeard);
                    if(!topic && AgentDocument.requested(phrase)){
                        forgetTask();recentApp.clear();service.holdAutomaticInput();
                        try{service.startActivity(new Intent(service,AgentScanActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));done("Scan and explain");}
                        catch(Exception unavailable){done("Open Scan and Explain in Screen help");}
                        return;
                    }
                    String savedScene=direct!=null&&direct.skill==BuddySkillRouter.Skill.SAVED_SCENE?direct.input:null;
                    if(savedScene!=null){forgetTask();recentApp.clear();openScene(savedScene,ticket);return;}
                    if(!topic&&("sarvam voice".equalsIgnoreCase(phrase)||"सर्वम वॉइस".equals(phrase))){
                        offerSarvam(ticket);return;
                    }
                    if(!topic&&AgentRuntime.Goal.modeRequest(phrase)){
                        if(provider!=null||privateMemory||!acceptsRoute()){
                            done("Use on-device speech and enable Phone Agent verification");return;
                        }
                        var requested=AgentRuntime.Goal.parse(phrase);
                        if(requested==null){
                            var fallback=AgentBuddyScreen.parse(wordsHeard);
                            if(fallback!=null){offerRead(fallback);return;}
                        }
                        var guided=requested==null?null:PhoneAgentService.runtimeOffer(requested);
                        if(guided==null){done("Name a navigation control in the current app");return;}
                        startRuntime(guided,ticket);return;
                    }
                    if(!topic&&provider==null&&!privateMemory&&acceptsRoute()){
                        String[] clauses=BuddyRoute.launchClauses(phrase);
                        if(java.util.Arrays.stream(clauses).anyMatch(AgentRuntime.Goal::resultRequest)){
                            var chain=InstalledSequence.route(clauses);
                            if(chain!=null){prepareInstalled(chain.getLaunches(),ticket,null,chain);return;}
                        }
                        AgentRuntime.Goal goal=AgentRuntime.Goal.parse(phrase);
                        if(goal!=null&&(goal.getSearch()==null||goal.getLabels().size()>1)){
                            var offer=PhoneAgentService.runtimeOffer(goal);
                            if(offer!=null){startRuntime(offer,ticket);return;}
                            if(goal.getAi()||goal.getResultIndex()>=0){done("Check the current app and navigation access");return;}
                        }
                    }
                    WakeCommand inferred=recentApp.takeSearch(wordsHeard,SystemClock.elapsedRealtime());
                    if(!topic&&routeTask(phrase,ticket))return;
                    forgetTask();
                    WakeCommand combined=topic?null:BuddyTaskContext.combinedSearch(phrase);
                    if(combined!=null){
                        ui.removeCallbacksAndMessages(null);release();
                        launchNow(combined,ticket,-1);return;
                    }
                    // User explicitly requested a read-only handoff after launching a named app.
                    // A compound request to perform an arbitrary action is never treated as this.
                    String guideLaunch=topic || provider!=null ? null : DeviceVoiceLaunch.guideLaunch(phrase);
                    if(guideLaunch!=null){
                        if(!acceptsRoute()){done("Enable local app verification before starting Guide");return;}
                        ui.removeCallbacksAndMessages(null);release();lookupApp(ticket,guideLaunch,null,true);return;
                    }
                    VoiceAppSearch localSearch=topic||provider!=null||privateMemory?null:VoiceAppSearch.parse(phrase);
                    if(localSearch!=null && localSearch.getLaunch()!=null && WakeCommand.resolve(phrase,null,false)==null){
                        searchApp(localSearch,ticket);return;
                    }
                    String[] launchParts=BuddyRoute.launchClauses(wordsHeard);
                    String finalTab=topic?null:InstalledSequence.finalTab(launchParts);
                    if(!topic&&provider==null&&!privateMemory&&finalTab==null){
                        var journey=InstalledSequence.route(launchParts);
                        if(journey!=null){prepareInstalled(journey.getLaunches(),ticket,null,journey);return;}
                    }
                    if(!topic && (finalTab!=null || BuddyRoute.compound(wordsHeard))){
                        if(provider==null&&!privateMemory&&followUp&&service.canContinueListening()&&
                                beginLiveNavigation(phrase,ticket,null,null))return;
                        if(provider==null&&!privateMemory&&PhoneAgentService.proposeLocalJourney(phrase)){done("Review workflow on Phone Agent");return;}
                        if(finalTab!=null){
                            if(provider!=null||privateMemory){done("Use on-device speech for app and tab navigation");return;}
                            prepareInstalled(java.util.Arrays.copyOf(launchParts,launchParts.length-1),ticket,finalTab);return;
                        }
                        BuddyRoute route=BuddyRoute.spoken(wordsHeard);
                        if(route==null && provider==null && !privateMemory && InstalledSequence.accepts(launchParts)){
                            prepareInstalled(launchParts,ticket,null);return;
                        }
                        if(route==null && provider==null && !privateMemory && BuddyVoiceChoice.planEligible(phrase))
                            offerVoiceNavigation(phrase,wordsHeard,ticket);
                        else if(route==null)done("Heard you · try one action at a time");
                        else reviewRoute(route,next);
                        return;
                    }
                    BuddySkillRouter.Request skill=topic?null:BuddySkillRouter.creative(wordsHeard);
                    if(skill!=null&&skill.skill==BuddySkillRouter.Skill.THREE_D){openScene(skill.input,ticket);return;}
                    if(!topic&&BuddyPause.requested(phrase)){pauseMedia(ticket);return;}
                    if(!topic&&ObservedSearchDraft.matches(wordsHeard)){
                        if(provider==null&&!privateMemory&&PhoneAgentService.proposeSearchDraft(wordsHeard))done("Review the exact search draft on Phone Agent");
                        else done("A local search draft needs a visible selected-app Assist session and non-sensitive words");
                        return;
                    }
                    if(!topic && followUp && provider==null && !privateMemory && service.canContinueListening()
                            && beginLiveNavigation(phrase,ticket,null,null))return;
                    if(!topic&&PhoneAgentService.proposeNavigation(phrase,provider==null&&!privateMemory)){
                        done("Review on Phone Agent");return;
                    }
                    if(!topic&&DeviceOwnedSearch.submitRequested(phrase)){
                        done("No verified Search field to submit · use the selected-app Assist session or submit manually");return;
                    }
                    if(!topic&&DeviceBrain.VisibleAlternative.conditionalRequest(phrase)){
                        done("Conditional goal needs a supported pair of public tabs in a visible Assist session");return;
                    }
                    AgentBuddyScreen.Question question=topic?null:AgentBuddyScreen.parse(wordsHeard);
                    if(question!=null){offerRead(question);return;}
                    if(skill!=null){reviewCreative(skill,ticket);return;}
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

                    String answer=null;
                    if(!topic&&followUp){
                        answer=conversation.answerForBuddy(wordsHeard,false);
                        if(WakeConversation.REDACTED_DISPATCH.equals(answer)&&!privateMemory&&provider==null&&acceptsRoute()){
                            String source=conversation.dispatchOwner(SystemClock.elapsedRealtime());
                            if(source!=null&&PhoneAgentService.buddyForegroundWindow(source)>=0)
                                answer=conversation.answerForBuddy(wordsHeard,true);
                        }
                    }
                    if(answer!=null){
                        ui.removeCallbacksAndMessages(null);
                        release();
                        show(WakeFace.Phase.RESULT,answer);
                        ui.postDelayed(()->{if(ticket==serial&&!closed&&resume==next)continueAfterTurn(null,"Ready");},2700);
                        return;
                    }
                    WakeCommand saved=topic||privateMemory?null:BuddyShortcutShelf.spoken(service,wordsHeard);
                    WakeCommand command=topic?topicPrompt.answer(wordsHeard,SystemClock.elapsedRealtime()):
                        saved!=null?saved:conversation.resolve(wordsHeard,false);
                    if(!topic&&saved==null&&acceptsRoute()&&WakeCommand.isSearchPhrase(phrase)&&
                            WakeCommand.resolve(phrase,null,false)==null&&(localSearch==null||localSearch.getLaunch()==null)){
                        String foreground=PhoneAgentService.searchForeground();
                        WakeCommand visible=BuddyRoute.foregroundSearch(phrase,foreground);
                        if(visible!=null){
                            command=visible;
                        }else if(foreground!=null&&localSearch!=null){
                            searchApp(localSearch,ticket);return;
                        }
                    }
                    if(!permitted()){done("Cancelled");return;}
                    if(command==null && (topic || inferred==null)){
                        if(localSearch!=null){searchApp(localSearch,ticket);return;}
                        if(!topic && DeviceVoiceLaunch.query(phrase)!=null){
                            ui.removeCallbacksAndMessages(null);
                            release();
                            forgetTask();recentApp.clear();
                            conversation.forgetDestination();
                            lookupApp(ticket,phrase,null);
                            return;
                        }
                        if(topic)done("Search not supported · try another topic");
                        else offerVoiceNavigation(phrase,wordsHeard,ticket);
                        return;
                    }
                    ui.removeCallbacksAndMessages(null);release();
                    WakeCommand selected=command!=null?command:inferred;
                    // Both forms of remembered context (another manual tap or an opted-in
                    // conversational turn) must use the same destination review boundary.
                    boolean contextual=BuddyRoute.usesSearchContext(selected,wordsHeard,topic,saved!=null);
                    int window=contextual&&verifySearch?PhoneAgentService.searchWindow(selected.target.pkg):-1;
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
            };
            // Android enforces microphone permissions; proactively end this turn if our
            // visible UI/permission boundary disappears before recognizer callbacks arrive.
            ui.postDelayed(new Runnable(){public void run(){
                if(closed||serial!=ticket||(local==null?speech==null:offline!=local))return;
                if(!service.ordinaryAudio()){
                    service.holdAutomaticInput();done("Call audio in use · tap afterwards");return;
                }
                if(!permitted()){done("Listening stopped · Buddy no longer available");return;}
                ui.postDelayed(this,250);
            }},250);
            if(local!=null){local.start(callbacks,preferences.timeout());return;}
            speech.setRecognitionListener(callbacks);
            Intent request=new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,provider==null)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,true)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS,1);
            preferences.configure(request,provider==null);
            speech.startListening(request);
        }catch(RuntimeException e){done("Speech unavailable");}
    }
    private void offerSarvam(long ticket){
        var selected=PhonePlanning.INSTANCE.apiSelection();
        if(provider!=null||privateMemory||!acceptsRoute()||selected==null||!"Sarvam".equals(selected.getRecipient())){
            done("Enable on-device Buddy, verification and Sarvam navigation first");return;
        }
        ui.removeCallbacksAndMessages(null);clearRead();release();forgetTask();recentApp.clear();
        String source=PhoneAgentService.searchForeground();
        int origin=source==null?-1:PhoneAgentService.searchWindow(source);
        if(origin<0){done("Open one supported app first");return;}
        final var turn=new AgentSarvamTurn(service,selected);
        sarvam=turn;
        if(!turn.canTranscribe()){done("Sarvam speech unavailable or session limit reached · use local voice");return;}
        service.buddyPhase("Review microphone",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
        routePrompt("Record one navigation command? Up to 7s. Review before sending to Sarvam.",()->{
            if(!turn.canTranscribe()){done("Sarvam speech unavailable or session limit reached · nothing recorded");return;}
            if(PhoneAgentService.searchWindow(source)!=origin||!service.ordinaryAudio()||WakeService.muted(service)||!audioFocus(ticket)){
                done("Voice unavailable");return;
            }
            show(WakeFace.Phase.PREPARING,"Getting ready…");
            ui.postDelayed(()->{if(sarvam==turn)done("Recording expired");},9500);
            turn.record(()->{
                if(!permitted()||!service.checkHeadsets()){done("Mic stopped");return;}
                service.buddyPhase("Speak now",ArrowIslandSessions.Phase.LISTENING);
                show(WakeFace.Phase.LISTENING,"Speak now · one command");
            },ok->{
                if(sarvam!=turn||ticket!=serial||closed)return;
                ui.removeCallbacksAndMessages(null);release();
                if(!ok||!permitted()||!turn.valid()||!service.checkHeadsets()){done("No command recorded");return;}
                service.buddyPhase("Review audio",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
                routePrompt("Send this recording to Sarvam for transcription? API charges may apply.",()->{
                    if(!turn.canTranscribe()){done("Sarvam speech unavailable or session limit reached · recording not sent");return;}
                    if(PhoneAgentService.searchWindow(source)!=origin){done("Voice expired");return;}
                    service.buddyPhase("Transcribing",ArrowIslandSessions.Phase.THINKING);
                    show(WakeFace.Phase.THINKING,"Transcribing…");
                    ui.postDelayed(()->{if(sarvam==turn)done("Transcription timed out");},17000);
                    turn.send(words->{
                        if(sarvam!=turn||ticket!=serial||closed)return;
                        if(!turn.valid()||!permitted()||!service.checkHeadsets()||!acceptsRoute()){done("Voice expired");return;}
                        cues.heard(words);
                        if(WakeConversation.stop(words)){WakeService.stopBuddyAndTasks(service);return;}
                        var goal=AgentRuntime.Goal.parse(WakeCommand.normalize(words));
                        var offer=goal==null?null:PhoneAgentService.runtimeOffer(goal);
                        if(offer==null||!offer.matches(source,origin)){done("Try a navigation command in an open app");return;}
                        startRuntime(offer,ticket);
                    });
                });
            });
        });
    }
    private void startRuntime(PhoneAgentService.Companion.RuntimeOffer offer,long ticket){
        startRuntime(offer,ticket,null);
    }
    private void startRuntime(PhoneAgentService.Companion.RuntimeOffer offer,long ticket,Runnable verified){
        ui.removeCallbacksAndMessages(null);clearRead();release();forgetTask();recentApp.clear();
        service.buddyPhase("Review navigation",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
        routePrompt(offer.getPreview(),()->runRuntime(offer,ticket,verified));
    }
    private void runRuntime(PhoneAgentService.Companion.RuntimeOffer offer,long ticket,Runnable verified){
        if(ticket!=serial||closed)return;
        final Object leg=new Object();
        runtimeUiOwner=leg;
        runtime=offer.begin(new PhoneAgentService.Companion.RuntimeUi(){
            public Display display(){return bar.getDisplay();}
            public boolean current(){return runtimeUiOwner==leg&&ticket==serial&&!closed&&permitted()&&acceptsRoute()&&service.checkHeadsets();}
            public void status(String message){if(current()&&!session.waitingForReview())show(WakeFace.Phase.THINKING,message);}
            public void phase(AgentBrain.Phase state){
                // These notification strings are static; never expose spoken goals or private labels.
                if(runtimeUiOwner!=leg||ticket!=serial||closed||runtime==null)return;
                switch(state){
                case OBSERVING: runtimePhase("Looking at controls",WakeFace.Phase.THINKING,ArrowIslandSessions.Phase.READING_SCREEN);break;
                case PLANNING: runtimePhase("Choosing the next step",WakeFace.Phase.THINKING,ArrowIslandSessions.Phase.PLANNING);break;
                case EXECUTING: runtimePhase("Running step",WakeFace.Phase.EXECUTING,ArrowIslandSessions.Phase.EXECUTING);break;
                case VERIFYING: runtimePhase("Checking the result",WakeFace.Phase.THINKING,ArrowIslandSessions.Phase.VERIFYING);break;
                case RECOVERING: runtimePhase("Checking another route",WakeFace.Phase.THINKING,ArrowIslandSessions.Phase.RECOVERING);break;
                default: break; // Reviews, completion and errors have their own UI callbacks.
                }
            }
            public void ask(String prompt,Runnable accept){
                if(!current())return;
                service.buddyPhase("Review control",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
                routePrompt(prompt,()->{
                    if(!current()){done("Navigation expired");return;}
                    show(WakeFace.Phase.EXECUTING,"Checking result…");
                    accept.run();
                });
            }
            public void end(String message){
                if(runtimeUiOwner!=leg||ticket!=serial||closed)return;
                runtimeUiOwner=null; // Consume before callbacks that may open another leg synchronously.
                boolean proved=runtime!=null&&runtime.completed(offer.getGoal());
                release();
                if(!proved){recordOutcome(BuddyTurnLog.Outcome.STOPPED);done(message);return;}
                if(verified!=null){verified.run();return;}
                var goal=offer.getGoal();
                var input=goal.getSearch();
                if(input!=null && !input.getDraft() && goal.getResultIndex()<0){
                    verifiedSearch(input.getWords(),offer.searchSource(),message);
                }else finishRuntimeTurn(offer,input!=null?"Search goal verified":"Navigation verified");
            }
        });
        if(runtime==null){done("Screen changed · ask again");return;}
        service.buddyPhase("Navigating",ArrowIslandSessions.Phase.EXECUTING);
        show(WakeFace.Phase.EXECUTING,"Navigating…");
        AgentRuntime owner=runtime;
        long epoch=ArrowIslandSessions.stopEpoch();
        if(preferences.navigationStop())
            micSafety.postDelayed(()->openStopMic(ticket,epoch,()->runtimeUiOwner==leg&&runtime==owner&&resume!=null,offer),300);
        owner.start();
    }
    private void runtimePhase(String label,WakeFace.Phase face,ArrowIslandSessions.Phase phase){
        if(session.waitingForReview())return; // Never replace a target-specific approval with progress text.
        show(face,label);service.buddyPhase(label,phase);
    }
    private void finishRuntimeTurn(PhoneAgentService.Companion.RuntimeOffer offer,String result){
        if(provider!=null||!followUp||privateMemory||!service.canContinueListening()){done(result,true);return;}
        var fresh=offer.followupWindow();
        if(fresh==null){done(result,true);return;}
        // The next utterance starts a NEW task, never a replay of the old goal or its reviews.
        conversation.forgetDestination();
        continueAfterTurn(null,result,true,fresh);
    }
    private boolean keepVerifiedSearch(String words,AgentRuntime.SearchScope source){
        clearSearch();
        if(source==null || !rememberLocally() || !acceptsRoute() || !WakeConversation.retainableQuery(words) ||
            !recentSearch.verified(source,words,SystemClock.elapsedRealtime()))return false;
        expiry.postDelayed(expireSearch,60_000L);
        return true;
    }
    private void recordOutcome(BuddyTurnLog.Outcome outcome){
        if(!privateMemory && provider==null)turns.record(outcome,SystemClock.elapsedRealtime());
    }
    private void verifiedSearch(String words,AgentRuntime.SearchScope source,String message){
        if(!keepVerifiedSearch(words,source)){
            recordOutcome(BuddyTurnLog.Outcome.SEARCH);
            if(!followUp && !WakeService.handsFreeEnabled() && !mediaPlaying())cues.result(BuddyTurnLog.Outcome.SEARCH);
            done(message,true);return;
        }
        conversation.forgetDestination();
        continueAfterTurn(null,message,true,()->source.same(PhoneAgentService.searchScope()));
    }
    private void followVerifiedSearch(String words,long ticket){
        var next=rememberLocally() && acceptsRoute()
            ?recentSearch.take(words,PhoneAgentService.searchScope(),SystemClock.elapsedRealtime()):null;
        clearSearch();
        if(next==null){done("No recent verified search here · say the full request");return;}
        var source=next.getSource();
        if(next.getTransfer()!=null){
            searchApp(next.getTransfer(),ticket,source);
            return;
        }
        var offer=PhoneAgentService.runtimeOffer(next.getResult());
        if(offer==null || !source.same(offer.searchSource())){done("Search screen changed");return;}
        startRuntime(offer,ticket);
    }
    private void searchApp(VoiceAppSearch input,long ticket){
        searchApp(input,ticket,null);
    }
    private void searchApp(VoiceAppSearch input,long ticket,AgentRuntime.SearchScope source){
        ui.removeCallbacksAndMessages(null);clearRead();release();forgetTask();recentApp.clear();conversation.forgetDestination();
        if(!acceptsRoute()||!permitted()){done("Enable Phone Agent verification for app searches");return;}
        String foreground=input.getLaunch()==null?PhoneAgentService.searchForeground():null;
        int window=foreground==null?-1:PhoneAgentService.searchWindow(foreground);
        if(input.getLaunch()==null&&window<0){done("Open the app or name it in your search");return;}
        resolveSearch(input,ticket,ArrowIslandSessions.stopEpoch(),foreground,window,null,source);
    }
    private void resolveSearch(VoiceAppSearch input,long ticket,long epoch,String foreground,int window,VoiceAppSearch.Plan reviewed,AgentRuntime.SearchScope source){
        long start=SystemClock.elapsedRealtime();
        show(WakeFace.Phase.THINKING,"Checking search…");
        Runnable timeout=()->{if(ticket==serial&&!closed)done("Search lookup expired");};
        ui.postDelayed(timeout,4500);
        new Thread(()->{
            VoiceAppSearch.Plan plan=input.resolve(service,foreground);
            ui.post(()->{
                if(ticket!=serial||closed)return;
                ui.removeCallbacks(timeout);
                if(!sequenceActive(epoch,start)||SystemClock.elapsedRealtime()-start>=4500||
                    (source!=null && (!rememberLocally() || !source.same(PhoneAgentService.searchScope()))) ||
                    (foreground!=null&&PhoneAgentService.searchWindow(foreground)!=window)){done("Search scope changed");return;}
                if(plan==null){done("No unique supported app found");return;}
                DeviceInstalledApp app=plan.getTarget().getApp();
                if(reviewed==null){
                    service.buddyPhase("Review search",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
                    String action=plan.getHandler()!=null?"Send search and check results":"Inspect Search locally · typing needs review";
                    routePrompt(app.getLabel()+" · "+app.getPackageName()+"\n“"+input.getWords()+"”\n"+action,
                        ()->resolveSearch(input,ticket,epoch,foreground,window,plan,source));
                    return;
                }
                if(!reviewed.claim(plan)){done("App or search handler changed");return;}
                try{
                    Intent intent=plan.searchIntent();
                    if(intent==null&&foreground==null){
                        intent=new DeviceVoiceLaunch.Review(reviewed.getTarget()).consume(plan.getTarget());
                        if(intent==null){done("Cannot open app");return;}
                    }
                    if(!sequenceActive(epoch,start)){done("Search cancelled");return;}
                    if(intent!=null)service.startActivity(intent);
                    show(WakeFace.Phase.EXECUTING,"Checking "+app.getLabel());
                    BuddyWindowProof proof=new BuddyWindowProof(SystemClock.elapsedRealtime());
                    ui.postDelayed(()->searchArrival(plan,ticket,epoch,proof,plan.getHandler()==null?window:-1),350);
                }catch(RuntimeException blocked){done("Search unavailable · check the app");}
            });
        },"Arrow-voice-search").start();
    }
    private void searchArrival(VoiceAppSearch.Plan plan,long ticket,long epoch,BuddyWindowProof proof,int expected){
        if(ticket!=serial||closed)return;
        if(epoch!=ArrowIslandSessions.stopEpoch()||!permitted()||!acceptsRoute()||proof.expired(SystemClock.elapsedRealtime())){
            done("Could not verify search app");return;
        }
        int window=PhoneAgentService.searchWindow(plan.getTarget().getApp().getPackageName());
        if(expected>=0&&window!=expected){done("App changed · stopped");return;}
        if(!proof.sample(SystemClock.elapsedRealtime(),window)){
            ui.postDelayed(()->searchArrival(plan,ticket,epoch,proof,expected),350);return;
        }
        if(plan.getHandler()==null){
            String pkg=plan.getTarget().getApp().getPackageName();
            var offer=PhoneAgentService.runtimeOffer(AgentRuntime.Goal.editor(plan.getInput()));
            if(offer==null||!offer.matches(pkg,window)||DeviceVoiceLaunch.installedIdentity(service,plan.getTarget(),true)==null){
                done("Search app changed");return;
            }
            runRuntime(offer,ticket,null);
            return;
        }
        PhoneAgentService.AppSearch session=PhoneAgentService.beginAppSearch(plan,window,epoch);
        if(session==null){done("Search session unavailable");return;}
        searchStep(plan,session,ticket,epoch,window);
    }
    private void searchStep(VoiceAppSearch.Plan plan,PhoneAgentService.AppSearch run,long ticket,long epoch,int window){
        if(ticket!=serial||closed)return;
        if(epoch!=ArrowIslandSessions.stopEpoch()||!permitted()||!acceptsRoute()){done("Search stopped");return;}
        switch(run.sample()){
            case RESULTS:
                var source=PhoneAgentService.searchScope();
                if(source==null || source.getWindow()!=window || !source.getPkg().equals(plan.getTarget().getApp().getPackageName())){
                    done("Search screen changed");return;
                }
                verifiedSearch(plan.getInput().getWords(),source,"Matching search results visible");return;
            case WAIT: ui.postDelayed(()->searchStep(plan,run,ticket,epoch,window),350);return;
            default:
                SearchExit reason=run.failure();
                run.close();
                done(reason==null?"Search handed off · results unverified":reason.getMessage());
        }
    }
    private void prepareInstalled(String[] parts,long ticket,String tab){
        prepareInstalled(parts,ticket,tab,null);
    }
    private void prepareInstalled(String[] parts,long ticket,String tab,InstalledSequence.Companion.Route route){
        ui.removeCallbacksAndMessages(null);clearRead();release();
        forgetTask();recentApp.clear();conversation.forgetDestination();appTrail.clear();returning=null;
        if(!acceptsRoute()||!permitted()){done("Enable Phone Agent verification for app sequences");return;}
        final long epoch=ArrowIslandSessions.stopEpoch(),start=SystemClock.elapsedRealtime();
        show(WakeFace.Phase.THINKING,"Checking installed apps…");
        Runnable timeout=()->{if(ticket==serial&&!closed)done("App lookup timed out");};
        ui.postDelayed(timeout,5000);
        new Thread(()->{
            java.util.List<DeviceVoiceLaunch.Target> targets=new java.util.ArrayList<>();
            for(String part:parts)targets.add(DeviceVoiceLaunch.resolve(service,part));
            InstalledSequence plan=route==null?InstalledSequence.prepare(targets,tab):InstalledSequence.prepareRoute(targets,route);
            boolean eligible=plan!=null && (route==null || targets.stream().allMatch(t->DeviceVoiceLaunch.installedIdentity(service,t,true)!=null)) && (tab==null ||
                DeviceVoiceLaunch.installedIdentity(service,plan.target(plan.size()-1),true)!=null);
            ui.post(()->{
                if(ticket!=serial||closed)return;
                ui.removeCallbacks(timeout);
                if(!sequenceActive(epoch,start)||SystemClock.elapsedRealtime()-start>=5000){done("Plan expired");return;}
                if(plan==null){done("Name distinct installed apps with unique names");return;}
                if(!eligible){done("Tab selection unavailable for this app");return;}
                service.buddyPhase("Review apps",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
                routePrompt(plan.preview(),()->launchInstalled(parts,plan,0,ticket,epoch,SystemClock.elapsedRealtime(),-1));
            });
        },"Arrow-sequence-lookup").start();
    }
    private boolean sequenceActive(long epoch,long start){
        long age=SystemClock.elapsedRealtime()-start;
        return age>=0&&age<20000&&epoch==ArrowIslandSessions.stopEpoch()&&permitted()&&acceptsRoute()&&service.checkHeadsets();
    }
    private void launchInstalled(String[] parts,InstalledSequence plan,int i,long ticket,long epoch,long start,int previous){
        if(ticket!=serial||closed)return;
        if(!sequenceActive(epoch,start)){done("Sequence stopped");return;}
        show(WakeFace.Phase.EXECUTING,(i+1)+"/"+plan.size()+" · "+plan.target(i).getApp().getLabel());
        Runnable timeout=()->{if(ticket==serial&&!closed)done("App lookup timed out");};
        ui.postDelayed(timeout,4000);
        new Thread(()->{
            DeviceVoiceLaunch.Target current=DeviceVoiceLaunch.resolve(service,parts[i]);
            ui.post(()->{
                if(ticket!=serial||closed)return;
                ui.removeCallbacks(timeout);
                try{
                    if(!sequenceActive(epoch,start)){done("Sequence stopped");return;}
                    DeviceVoiceLaunch.Review review=plan.claim(i,current);
                    Intent intent=review==null?null:review.consume(current);
                    if(intent==null || (i>0 && (DeviceVoiceLaunch.installedIdentity(service,plan.target(i-1),false)==null ||
                        PhoneAgentService.buddyForegroundWindow(plan.target(i-1).getApp().getPackageName())!=previous))){
                        done("App changed · sequence stopped");return;
                    }
                    service.buddyPhase("Opening reviewed app",ArrowIslandSessions.Phase.EXECUTING);
                    if(!sequenceActive(epoch,start)){done("Sequence stopped");return;}
                    service.startActivity(intent);
                    BuddyWindowProof proof=new BuddyWindowProof(SystemClock.elapsedRealtime());
                    ui.postDelayed(()->verifyInstalled(parts,plan,i,ticket,epoch,start,proof),350);
                }catch(RuntimeException failed){done("Cannot open app · sequence stopped");}
            });
        },"Arrow-sequence-recheck").start();
    }
    private void verifyInstalled(String[] parts,InstalledSequence plan,int i,long ticket,long epoch,long start,BuddyWindowProof proof){
        if(ticket!=serial||closed||proof.completed())return;
        if(!sequenceActive(epoch,start)||proof.expired(SystemClock.elapsedRealtime())){done("Could not verify app · stopped");return;}
        DeviceVoiceLaunch.Target target=plan.target(i);
        String pkg=target.getApp().getPackageName();
        int window=PhoneAgentService.buddyForegroundWindow(pkg);
        if(!proof.sample(SystemClock.elapsedRealtime(),window)){
            ui.postDelayed(()->verifyInstalled(parts,plan,i,ticket,epoch,start,proof),350);return;
        }
        if(!plan.verified(i,DeviceVoiceLaunch.installedIdentity(service,target,false),window,
                PhoneAgentService.buddyForegroundWindow(pkg))||!sequenceActive(epoch,start)){done("App changed · stopped");return;}
        if(plan.goal(i)!=null){
            var offer=PhoneAgentService.runtimeOffer(plan.goal(i));
            if(offer==null||!offer.matches(pkg,window)){done("App or planner unavailable");return;}
            Runnable onVerified=()->{
                if(epoch!=ArrowIslandSessions.stopEpoch()||!permitted()||!acceptsRoute()||
                    DeviceVoiceLaunch.installedIdentity(service,target,true)==null||
                    PhoneAgentService.buddyForegroundWindow(pkg)!=window||!plan.settle(i,runtime)){
                    done("App changed · workflow stopped");return;
                }
                if(i+1==plan.size()){finishRuntimeTurn(offer,"Verified all "+plan.size()+" navigation goals");return;}
                launchInstalled(parts,plan,i+1,ticket,epoch,SystemClock.elapsedRealtime(),window);
            };
            if(plan.consumeNavigation(i,offer.getGoal(),offer.localNavigation())){
                if(!sequenceActive(epoch,start)||DeviceVoiceLaunch.installedIdentity(service,target,true)==null){
                    done("App changed · workflow stopped");return;
                }
                runRuntime(offer,ticket,onVerified);
            }else startRuntime(offer,ticket,onVerified);
            return;
        }
        if(i+1<plan.size()){launchInstalled(parts,plan,i+1,ticket,epoch,start,window);return;}
        if(plan.getTab()==null){done("Verified "+plan.size()+" app launches");return;}
        PhoneAgentService.LaunchedTab tab=PhoneAgentService.reviewLaunchedTab(target,window,plan.getTab(),epoch);
        if(tab==null){done("App opened · no unique safe tab visible");return;}
        if(!tab.needsTap()){
            ui.postDelayed(()->verifyTab(tab,ticket,epoch),350);return;
        }
        service.buddyPhase("Review tab",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
        routePrompt(target.getApp().getLabel()+" · "+target.getApp().getPackageName()+
            "\nTap to select “"+plan.getTab()+"”",()->{
            if(ticket!=serial||closed)return;
            if(epoch!=ArrowIslandSessions.stopEpoch()||!tab.confirm()){done("Tab could not be confirmed");return;}
            show(WakeFace.Phase.EXECUTING,"Checking tab…");
            ui.postDelayed(()->verifyTab(tab,ticket,epoch),350);
        });
    }
    private void verifyTab(PhoneAgentService.LaunchedTab tab,long ticket,long epoch){
        if(ticket!=serial||closed)return;
        if(epoch!=ArrowIslandSessions.stopEpoch()||!permitted()||!acceptsRoute()){done("Verification stopped");return;}
        switch(tab.sample()){
            case WAIT: ui.postDelayed(()->verifyTab(tab,ticket,epoch),350);break;
            case VERIFIED: done("Requested tab is selected");break;
            case STOP: done("Tab selection unverified · check the app");break;
        }
    }
    private void lookupApp(long ticket,String phrase,DeviceVoiceLaunch.Review review){ lookupApp(ticket,phrase,review,false); }
    private void lookupApp(long ticket,String phrase,DeviceVoiceLaunch.Review review,boolean guide){
        long started=SystemClock.elapsedRealtime();
        final long lookupEpoch=ArrowIslandSessions.stopEpoch();
        var origin=review==null && !guide && provider==null && !privateMemory && acceptsRoute()
            ?PhoneAgentService.searchScope():null;
        show(WakeFace.Phase.THINKING,review==null?"Finding app…":"Checking app…");
        Runnable timeout=()->{if(ticket==serial&&!closed)done("App lookup timed out");};
        ui.postDelayed(timeout,4000);
        new Thread(()->{
            DeviceVoiceLaunch.Target target=DeviceVoiceLaunch.resolve(service,phrase);
            var local=target==null && origin!=null && DeviceVoiceLaunch.noLauncherMatch(service,phrase)
                ?AgentRuntime.Goal.afterLauncherMiss(phrase):null;
            ui.post(()->{
                if(ticket!=serial||closed)return;
                ui.removeCallbacks(timeout);
                long now=SystemClock.elapsedRealtime();
                if(lookupEpoch!=ArrowIslandSessions.stopEpoch()||now-started>=4000||!permitted()||!conversation.active(now)){done("Cancelled");return;}
                if(review==null){
                    if(target==null){
                        if(local!=null && acceptsRoute() && !privateMemory && origin.same(PhoneAgentService.searchScope())){
                            var candidate=PhoneAgentService.runtimeOffer(local);
                            if(candidate!=null && origin.same(candidate.searchSource())){
                                startRuntime(candidate,ticket);return;
                            }
                        }
                        done("No unique match · say the full app name");return;
                    }
                    DeviceInstalledApp app=target.getApp();
                    DeviceVoiceLaunch.Review offer=new DeviceVoiceLaunch.Review(target);
                    service.buddyPhase("Review app",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
                    reviewPrompt("Tap here to open "+app.getLabel()+"\n"+app.getPackageName()+
                        (guide?"\nRead-only Guide needs a separate tap.":""),false,()->{
                            if(lookupEpoch!=ArrowIslandSessions.stopEpoch()){done("Cancelled");return;}
                            lookupApp(ticket,phrase,offer,guide);
                        });
                    return;
                }
                try{
                    Intent action=review.consume(target);
                    if(action==null){done("App changed · cancelled");return;}
                    service.buddyPhase("Opening app…",ArrowIslandSessions.Phase.EXECUTING);
                    if(!permitted()||lookupEpoch!=ArrowIslandSessions.stopEpoch()){done("Cancelled");return;}
                    final long launchEpoch=lookupEpoch;
                    appTrail.clear();returning=null;
                    service.startActivity(action);
                    if(!verifySearch){done("Open request sent · unverified");return;}
                    BuddyWindowProof proof=new BuddyWindowProof(SystemClock.elapsedRealtime());
                    service.buddyPhase("Checking app…",ArrowIslandSessions.Phase.VERIFYING);
                    DeviceInstalledApp app=target.getApp();
                    ui.postDelayed(()->checkOpened(null,app.getPackageName(),app.getLabel(),ticket,proof,target,guide,launchEpoch),300);
                }catch(RuntimeException blocked){done("Unable to open app");}
            });
        },"Arrow-app-lookup").start();
    }
    private void offerVoiceNavigation(String phrase,String original,long ticket){
        ui.removeCallbacksAndMessages(null);
        release();
        String localDestination=BuddyVoiceChoice.localDestination(phrase);
        if(localDestination!=null){
            if(!PhoneAgentService.buddyConnected()){done("Enable Phone Agent for on-device guidance");return;}
            service.buddyPhase("Review on-device guidance",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
            reviewPrompt("Look for "+localDestination+" in the current app?\nTap for on-device review",false,()->{
                if(closed||ticket!=serial||!permitted()||!conversation.active(SystemClock.elapsedRealtime())){
                    done("Navigation expired");return;
                }
                // The question itself never performs a tap or proves the control exists.
                if(PhoneAgentService.proposeNavigation("Open "+localDestination,false))done("Review "+localDestination+" in Phone Agent");
                else done("Start reviewed discovery in Phone Agent");
            });
            return; // No fallback or provider charge, including when the control is absent.
        }
        final boolean multipleGoals=provider==null&&!privateMemory;
        if(!(multipleGoals?BuddyVoiceChoice.planEligible(phrase):BuddyVoiceChoice.eligible(phrase))){
            var match=BuddySkillRouter.match(original,provider==null,privateMemory);
            if(match!=null){reviewCreative(match,ticket);return;}
            done("Heard you · only public navigation is supported");return;
        }
        PhonePlanning.NavigationSelection selection=PhonePlanning.INSTANCE.selection();
        if(selection==null){
            var match=BuddySkillRouter.match(original,provider==null,privateMemory);
            if(match!=null){reviewCreative(match,ticket);return;}
            done("Heard you · choose an API key or ChatGPT navigation in Settings");return;
        }
        final boolean connected=PhoneAgentService.buddyConnected();
        final VoiceChoiceCohort.Scope scope=connected?PhoneAgentService.offerVoiceChoiceScope():null;
        if(scope==null){
            var alternative=BuddySkillRouter.matchCreativeAlternative(original,provider==null,privateMemory);
            if(alternative!=null){reviewCreative(alternative,ticket);return;}
            done(connected?"Open reviewed discovery in Phone Agent first":"Heard you · enable Phone Agent");
            return;
        }
        service.buddyPhase("Review local public controls",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
        reviewPrompt("Inspect public controls locally in "+scope.getPkg()+"?\nNothing sent yet.",false,()->{
            if(closed||ticket!=serial||!permitted()||!conversation.active(SystemClock.elapsedRealtime())||
                selection!=PhonePlanning.INSTANCE.selection()){done("Navigation expired");return;}
            final VoiceChoiceCohort cohort=PhoneAgentService.captureVoiceChoice(scope);
            if(cohort==null){
                if(multipleGoals){
                    VoiceSearchDraft draft=PhoneAgentService.captureVoiceSearchDraft(scope,original);
                    if(draft!=null){offerSearchDraft(draft,selection,ticket);return;}
                }
                done("No unique public controls · open reviewed discovery in Phone Agent");return;
            }
            service.buddyPhase("Review AI request",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
            // Both the exact utterance and the complete bounded canonical choices are
            // visible here. No app identity, screen contents or other actions are sent.
            reviewPrompt("Send once to "+selection.getRecipient()+" ("+selection.getModel()+")?\n“"+phrase+"”\n"+
                "Choices: "+String.join(", ",cohort.getLabels())+
                (multipleGoals?"\nSelected: "+(cohort.getSelectedLabels().isEmpty()?"none":String.join(", ",cohort.getSelectedLabels()))+
                    "\nMay suggest up to four public destinations.":"")+"\nTap to send",false,()->{
                if(closed||ticket!=serial||!permitted()||!conversation.active(SystemClock.elapsedRealtime())||
                    selection!=PhonePlanning.INSTANCE.selection()||!PhoneAgentService.authorizeVoiceChoice(cohort)){
                    cohort.cancel();done("Public screen or model changed · nothing sent");return;
                }
                BuddyVoiceChoice choice=new BuddyVoiceChoice(cohort,SystemClock::elapsedRealtime,multipleGoals);
                AgentBrain brain=PhonePlanning.INSTANCE.brain(choice,selection);
                if(brain==null){cohort.cancel();done("Check your provider in Settings");return;}
                pendingVoice=brain;
                show(WakeFace.Phase.THINKING,"Asking "+selection.getRecipient()+" · Tap to cancel");
                service.buddyPhase("Understanding request",ArrowIslandSessions.Phase.THINKING);
                ui.postDelayed(()->{if(pendingVoice==brain)done("Planner timed out");},20000);
                new Thread(()->{
                    AgentBrain.Result result=brain.turn(phrase);
                    java.util.List<String> milestones=choice.proposedPlan(result);
                    String label=choice.proposed(result);
                    ui.post(()->{
                        if(closed||ticket!=serial||pendingVoice!=brain)return;
                        if(!permitted()||!conversation.active(SystemClock.elapsedRealtime())||
                            selection!=PhonePlanning.INSTANCE.selection()){done("Navigation expired");return;}
                        if(milestones==null){
                            AgentBrain.ProviderIssue issue=brain.getLastProviderIssue();
                            if(issue!=null)done(issue.getExplanation());
                            else if(result==AgentBrain.Result.FAILED)done("Planner unavailable · check connection");
                            else done("No clear public destination · name the tab");
                            return;
                        }
                        // Independently re-observe the original candidate cohort before
                        // handing off one local review. Never recast the nomination as
                        // a general spoken command on whatever app happens to be open.
                        if(multipleGoals&&followUp&&service.canContinueListening()&&
                                beginLiveNavigation(phrase,ticket,cohort,milestones))return;
                        if(label!=null&&PhoneAgentService.reviewVoiceChoice(cohort,label))done("Review "+label+" in Phone Agent");
                        else if(label==null && multipleGoals && PhoneAgentService.reviewVoiceMilestones(cohort,milestones))
                            done("Review "+milestones.size()+" destinations in Phone Agent");
                        else done("Screen or consent changed · no navigation");
                    });
                },"BuddyVoiceChoice").start();
            });
        });
    }
    private void offerSearchDraft(VoiceSearchDraft draft,PhonePlanning.NavigationSelection selection,long ticket){
        draftTicket=draft;
        service.buddyPhase("Review AI request",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
        reviewPrompt("Send once to "+selection.getRecipient()+" ("+selection.getModel()+")?\n“"+draft.getWords()+"”\n"+
            "One empty Search editor is available. Ask for your exact search words only, not a search or any action.\nTap to send",false,()->{
            if(closed||ticket!=serial||!permitted()||!conversation.active(SystemClock.elapsedRealtime())||
                draftTicket!=draft||selection!=PhonePlanning.INSTANCE.selection()||
                !PhoneAgentService.authorizeVoiceSearchDraft(draft)){
                draft.cancel();done("Editor or review changed · nothing sent");return;
            }
            AgentBrain.Model model=PhonePlanning.INSTANCE.searchDraftModel(draft,selection);
            if(model==null){done("Check your provider in Settings");return;}
            pendingDraft=model;
            show(WakeFace.Phase.THINKING,"Finding your search words · Tap to cancel");
            service.buddyPhase("Understanding search draft",ArrowIslandSessions.Phase.THINKING);
            ui.postDelayed(()->{if(pendingDraft==model)done("Planner timed out");},20000);
            new Thread(()->{
                String response;
                try{response=model.choose(draft.getWords());}catch(Exception failed){response=null;}
                final String reply=response;
                ui.post(()->{
                    if(closed||ticket!=serial||pendingDraft!=model||draftTicket!=draft)return;
                    if(!permitted()||!conversation.active(SystemClock.elapsedRealtime())||
                        selection!=PhonePlanning.INSTANCE.selection()){done("Search draft review expired");return;}
                    if(reply!=null&&PhoneAgentService.reviewVoiceSearchDraft(draft,reply))
                        done("Review the exact draft in Phone Agent");
                    else done("No safe exact search topic or current editor · no action. Try Prepare a search for … in this app.");
                });
            },"BuddySearchDraft").start();
        });
    }
    private void launchNow(WakeCommand command,long ticket,int expectedWindow){launchNow(command,ticket,expectedWindow,null);}
    // Non-null origin is supplied ONLY from the reviewed same-query transfer above.
    private void launchNow(WakeCommand command,long ticket,int expectedWindow,WakeCommand.Target origin){
        launchNow(command,ticket,expectedWindow,origin,false);
    }
    private void launchNow(WakeCommand command,long ticket,int expectedWindow,WakeCommand.Target origin,boolean reviewedList){
        if(ticket!=serial||closed)return;
        if(publicDetailGoal!=null&&(!reviewedList||origin!=null||!publicDetailGoal.awaitingResults(ticket,command.target.pkg,
            command.query,SystemClock.elapsedRealtime()))){
            done("Public detail search expired");return;
        }
        // Direct Maps/Spotify searches previously could verify only cross-app transfers.
        // Obtain the same limited and explicit local results-reading consent before dispatch.
        if(origin==null&&!reviewedList&&acceptsRoute()&&!command.query.isEmpty()&&
                (command.target==WakeCommand.Target.MAPS||command.target==WakeCommand.Target.SPOTIFY)){
            ui.removeCallbacksAndMessages(null);release();
            service.buddyPhase("Review search",ArrowIslandSessions.Phase.WAITING_CONFIRMATION);
            routePrompt("Tap to search "+command.target.label+" for "+command.query+"\nCheck results locally for up to 4s",
                ()->launchNow(command,ticket,expectedWindow,null,true));
            return;
        }
        if(ticket!=serial||closed)return;
        if(!permitted()||!conversation.active(SystemClock.elapsedRealtime())){done("Cancelled");return;}
        if(expectedWindow>=0&&PhoneAgentService.searchWindow(command.target.pkg)!=expectedWindow){
            done("App changed · search cancelled");return;
        }
        launch(command,origin,reviewedList);
    }
    private void launch(WakeCommand command,WakeCommand.Target origin,boolean reviewedList){
        try{
            if(!BuddyShortcutShelf.current(command)){done("Shortcut changed · cancelled");return;}
            Intent action=VoiceLaunchController.buddyIntent(service,command);
            if(action==null||!permitted()){done("Cannot open "+command.target.label);return;}
            if(!session.update(session.id,voiceTurn,BuddySession.State.EXECUTING)){done("App request cancelled");return;}
            show(WakeFace.Phase.EXECUTING,"Opening…");
            service.buddyPhase("Opening app…",ArrowIslandSessions.Phase.EXECUTING);
            if(!permitted()){done("Cannot open app safely");return;}
            if(!beginTrail(command)){done("App changed · return cancelled");return;}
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
                final ChannelObjective expectedSearch=openAfterSearch?channelGoal:null;
                ui.postDelayed(()->checkSearch(command,ticket,proof,origin,expectedSearch),800);
            }else if(verifySearch&&(origin!=null||reviewedList)&&!command.query.isEmpty()&&
                    (command.target==WakeCommand.Target.SPOTIFY||command.target==WakeCommand.Target.MAPS)){
                long ticket=serial;
                service.buddyPhase("Checking approved search",ArrowIslandSessions.Phase.VERIFYING);
                show(WakeFace.Phase.THINKING,"Checking "+command.target.label+"…");
                final PublicDetailGoal expectedDetail=publicDetailGoal;
                ui.postDelayed(()->checkTransfer(command,origin,ticket,new BuddyCheckedTransfer(sent),null,expectedDetail),400);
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
        checkOpened(command,pkg,label,ticket,proof,null,false,-1L);
    }
    private void checkOpened(WakeCommand command,String pkg,String label,long ticket,BuddyWindowProof proof,DeviceVoiceLaunch.Target launchTarget,boolean guide,long launchEpoch){
        if(ticket!=serial||closed||proof.completed())return;
        if(launchTarget!=null && launchEpoch!=ArrowIslandSessions.stopEpoch()){done("Stopped. Earlier launch is not undone.");return;}
        if(!permitted()){done("Open request sent · unverified");return;}
        long now=SystemClock.elapsedRealtime();
        if(!proof.expired(now)){
            int window=PhoneAgentService.buddyForegroundWindow(pkg);
            if(!proof.sample(now,window)){
                ui.postDelayed(()->checkOpened(command,pkg,label,ticket,proof,launchTarget,guide,launchEpoch),350);
                return;
            }
            if(launchTarget!=null && (DeviceVoiceLaunch.installedIdentity(service,launchTarget,false)==null ||
                launchEpoch!=ArrowIslandSessions.stopEpoch() || !permitted() || PhoneAgentService.buddyForegroundWindow(pkg)!=window)){
                done("App changed · open request unverified");return;
            }
            if(guide && launchTarget!=null){
                reader=PhoneAgentService.offerLaunchedGuide(launchTarget,window);
                if(reader==null){done("App opened · no safe Guide on this screen. Try its public app page.");return;}
                showReadApproval();return;
            }
            if(command!=null){
                verifiedTrail(command,window);
                if(!privateMemory)BuddyShortcutShelf.verified(service,command);
                if(rememberLocally()){
                    readback.foreground(command.target,now);scheduleHistoryExpiry();
                }
            }
            observedTurn(command,label+" is open");
        }else {
            recentApp.clear();
            done("Couldn’t verify app · Tap to retry");
        }
    }
    private void checkTransfer(WakeCommand command,WakeCommand.Target origin,long ticket,BuddyCheckedTransfer gate,
            java.util.function.BooleanSupplier witness,PublicDetailGoal expectedDetail){
        if(ticket!=serial||closed||publicDetailGoal!=expectedDetail)return;
        long now=SystemClock.elapsedRealtime();
        if(expectedDetail!=null&&!expectedDetail.awaitingResults(ticket,command.target.pkg,command.query,now)){
            done("Search goal expired");return;
        }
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
                    if(ticket!=serial||closed||publicDetailGoal!=expectedDetail)return;
                    if(!permitted()||!acceptsRoute()||!conversation.active(latest)||
                        !gate.finish(latest,PhoneAgentService.buddyForegroundWindow(command.target.pkg))){
                        done("App changed · results unverified");return;
                    }
                    if(expectedDetail!=null&&!expectedDetail.results(ticket,command.target.pkg,command.query,window,latest)){
                        done("Results seen · remaining goal expired");return;
                    }
                    remember(command,window,false,origin);
                    if(expectedDetail!=null)offerPublicResult(expectedDetail.getIntent().getKind(),ticket,expectedDetail);
                    else observedTurn(command,command.target.label+" results found");
                    return;
                }
                break;
            case WAIT: break;
        }
        final java.util.function.BooleanSupplier probe=witness;
        ui.postDelayed(()->checkTransfer(command,origin,ticket,gate,probe,expectedDetail),350);
    }
    private void checkSearch(WakeCommand command,long ticket,BuddyWindowProof proof,WakeCommand.Target origin,ChannelObjective expectedSearch){
        if(ticket!=serial||closed||proof.completed()||expectedSearch!=channelGoal)return;
        long now=SystemClock.elapsedRealtime();
        if(expectedSearch!=null&&!expectedSearch.awaitingSearch(ticket,command.query,now)){done("Search goal expired");return;}
        if(!permitted()||!conversation.active(now)||proof.expired(now)){done("Search sent · unverified");return;}
        int window=PhoneAgentService.buddyForegroundWindow(command.target.pkg);
        // Require two observations of this query in the same foreground window.
        // A missing result, window transition or intervening lost permission resets proof.
        boolean matched=window>=0 && command.target==WakeCommand.Target.YOUTUBE &&
            PhoneAgentService.checkBuddySearch(command.query,verifySearch) &&
            PhoneAgentService.buddyForegroundWindow(command.target.pkg)==window;
        now=SystemClock.elapsedRealtime();
        if(ticket!=serial||closed||expectedSearch!=channelGoal)return;
        if(!permitted()||!conversation.active(now)||(expectedSearch!=null&&!expectedSearch.awaitingSearch(ticket,command.query,now))){done("Search sent · unverified");return;}
        if(proof.sample(now,matched?window:-1)){
            if(!privateMemory)BuddyShortcutShelf.verified(service,command);
            remember(command,window,false,origin);
            if(openAfterSearch){
                if(channelGoal==null||!channelGoal.results(ticket,command.query,window,SystemClock.elapsedRealtime())){
                    done("Search verified · remaining goal expired");return;
                }
                openAfterSearch=false;
                if(!channelGoal.getSearchedVideo())offerChannel(ticket,false);
                else offerSearchedVideo(ticket,window,channelGoal,command.query);
            }else observedTurn(command,"YouTube results found");
        }else ui.postDelayed(()->checkSearch(command,ticket,proof,origin,expectedSearch),450);
    }
    private boolean beginLiveNavigation(String phrase,long ticket,VoiceChoiceCohort cohort,
                                        java.util.List<String> milestones){
        long stop=ArrowIslandSessions.stopEpoch();
        Runnable cancel=PhoneAgentService.liveNavigation(phrase,cohort,milestones,proof->{
            if(ticket!=serial||closed||resume==null||cancelLiveNavigation==null)return;
            cancelLiveNavigation=null;
            closeNavigationCoverage();
            if(stopWindow!=null)release();
            if(proof==null||stop!=ArrowIslandSessions.stopEpoch()||!permitted()||!followUp||privateMemory){
                done("Navigation ended · Check the app");return;
            }
            continueAfterTurn(null,"Navigation verified",true,proof);
        });
        if(cancel==null)return false;
        cancelLiveNavigation=cancel;
        clearRead();
        ui.removeCallbacksAndMessages(null);
        release();
        recentApp.clear();conversation.forgetDestination();
        if(!session.update(session.id,voiceTurn,BuddySession.State.EXECUTING)){done("Task ended");return true;}
        show(WakeFace.Phase.THINKING,"Check Phone Agent · Tap Buddy to cancel");
        if(preferences.navigationStop())micSafety.postDelayed(()->listenForNavigationStop(ticket,stop,cancel),300);
        ui.postDelayed(()->{
            if(!closed && ticket==serial && cancelLiveNavigation==cancel)done("Navigation timed out");
        },90_000);
        return true;
    }
    private boolean stopMicAllowed(long ticket,long epoch,java.util.function.BooleanSupplier owner){
        return !closed&&ticket==serial&&ArrowIslandSessions.stopEpoch()==epoch&&owner.getAsBoolean()
            &&resume!=null&&provider==null&&followUp&&!privateMemory&&preferences.navigationStop()
            &&permitted()&&service.canContinueListening()&&conversation.active(SystemClock.elapsedRealtime())
            &&!mediaPlaying()&&!WakeService.muted(service)&&service.ordinaryAudio();
    }
    private void closeNavigationCoverage(){
        BuddyNavStop.Coverage old=stopCoverage;stopCoverage=null;if(old!=null)old.close();
    }
    private void listenForNavigationStop(long ticket,long epoch,Runnable cancel){
        openStopMic(ticket,epoch,()->cancelLiveNavigation==cancel,null);
    }
    private void openStopMic(long ticket,long epoch,java.util.function.BooleanSupplier owner,
                             PhoneAgentService.Companion.RuntimeOffer correctable){
        if(stopAttemptTicket==ticket||!stopMicAllowed(ticket,epoch,owner)||!service.checkHeadsets()||speech!=null||offline!=null||stopSpeech!=null)return;
        stopAttemptTicket=ticket; // One scoped grant per task, never carry into the next leg.
        closeNavigationCoverage();
        var lease=new BuddyNavStop.Coverage(SystemClock.elapsedRealtime(),ticket,epoch,preferences.extendedNavigationStop());
        stopCoverage=lease;
        nextStopWindow(ticket,epoch,owner,correctable,lease,true);
    }
    private void nextStopWindow(long ticket,long epoch,java.util.function.BooleanSupplier owner,
                                PhoneAgentService.Companion.RuntimeOffer correctable,BuddyNavStop.Coverage lease,boolean first){
        if(stopCoverage!=lease)return;
        if(!stopMicAllowed(ticket,epoch,owner)||!service.checkHeadsets()||speech!=null||offline!=null||stopSpeech!=null
                ||!lease.consent(preferences.extendedNavigationStop())){closeNavigationCoverage();return;}
        if(!SpeechRecognizer.isOnDeviceRecognitionAvailable(service)||!WakeMic.claimExternal(this)){closeNavigationCoverage();return;}
        final BuddyNavStop listener=lease.acquire(SystemClock.elapsedRealtime(),serial,ArrowIslandSessions.stopEpoch());
        if(listener==null){WakeMic.releaseExternal(this);closeNavigationCoverage();return;}
        stopWindow=listener;
        final boolean corrections=first&&correctable!=null&&preferences.navigationCorrections();
        final java.util.function.Consumer<Boolean> end=quiet->{
            if(stopWindow!=listener)return;
            boolean again=lease.end(listener,quiet&&preferences.extendedNavigationStop(),SystemClock.elapsedRealtime(),serial,ArrowIslandSessions.stopEpoch());
            release();
            if(!again){if(stopCoverage==lease)closeNavigationCoverage();return;}
            micSafety.postDelayed(()->nextStopWindow(ticket,epoch,owner,correctable,lease,false),BuddyNavStop.Coverage.GAP_MS);
        };
        final Runnable finish=()->end.accept(false);
        try{
            if(!stopMicAllowed(ticket,epoch,owner)||!audioFocus(ticket)){service.holdAutomaticInput();finish.run();return;}
            stopSpeech=SpeechRecognizer.createOnDeviceSpeechRecognizer(service);
            stopSpeech.setRecognitionListener(new RecognitionListener(){
                private BuddySession.Review spokenDuring;
                private boolean current(){return stopWindow==listener&&lease.consent(preferences.extendedNavigationStop())
                    &&lease.current(SystemClock.elapsedRealtime(),serial,ArrowIslandSessions.stopEpoch())&&stopMicAllowed(ticket,epoch,owner)
                    &&listener.current(SystemClock.elapsedRealtime(),serial,ArrowIslandSessions.stopEpoch());}
                public void onReadyForSpeech(Bundle b){
                    if(!current()){finish.run();return;}
                    listener.ready(SystemClock.elapsedRealtime(),serial,ArrowIslandSessions.stopEpoch());
                    // The Stop badge signals mic use separately: an actionable chip must keep its exact review text.
                    micBadge(true,corrections);
                }
                public void onBeginningOfSpeech(){
                    if(!current())return;
                    listener.speech(SystemClock.elapsedRealtime(),serial,ArrowIslandSessions.stopEpoch());
                    if(corrections)spokenDuring=session.currentReview();
                }
                public void onRmsChanged(float v){}
                public void onBufferReceived(byte[] ignored){}
                public void onEndOfSpeech(){}
                public void onPartialResults(Bundle ignored){} // Never authorize or even cancel from partial text.
                public void onEvent(int event,Bundle ignored){}
                public void onError(int code){
                    if(stopWindow==listener&&BuddySession.micNeedsUser(code))service.holdAutomaticInput();
                    end.accept(code==SpeechRecognizer.ERROR_SPEECH_TIMEOUT&&stopMicAllowed(ticket,epoch,owner));
                }
                public void onResults(Bundle b){
                    if(!current()||!service.checkHeadsets()){finish.run();return;}
                    var choices=b==null?null:b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    var input=listener.finishInput(choices==null||choices.isEmpty()?null:choices.get(0),
                        SystemClock.elapsedRealtime(),serial,ArrowIslandSessions.stopEpoch(),
                        corrections&&preferences.navigationCorrections());
                    switch(input.kind()){
                    case STOP: WakeService.stopBuddyAndTasks(service);break;
                    case CORRECT: case HOLD: interruptRuntime(ticket,correctable,spokenDuring,input);break;
                    default: finish.run();
                    }
                }
            });
            Intent request=new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,true).putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,false)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS,1);
            preferences.configure(request,true);micBadge(true,corrections);stopSpeech.startListening(request);
            micSafety.postDelayed(new Runnable(){public void run(){
                if(stopWindow!=listener)return;
                if(!service.ordinaryAudio()||WakeService.muted(service)||mediaPlaying())
                    service.holdAutomaticInput();
                if(!stopMicAllowed(ticket,epoch,owner)||!lease.consent(preferences.extendedNavigationStop())||
                        !lease.current(SystemClock.elapsedRealtime(),serial,ArrowIslandSessions.stopEpoch())){finish.run();return;}
                if(!listener.current(SystemClock.elapsedRealtime(),serial,ArrowIslandSessions.stopEpoch())){end.accept(true);return;}
                micSafety.postDelayed(this,200);
            }},200);
        }catch(SecurityException revoked){service.holdAutomaticInput();finish.run();}
        catch(RuntimeException unavailable){finish.run();}
    }
    /** An ASR correction cancels the old task; it cannot confirm that task's card,
     * repeat a previous tap, or borrow provider/screen authorization for the replacement. */
    private void interruptRuntime(long ticket,PhoneAgentService.Companion.RuntimeOffer offer,
                                  BuddySession.Review spokenDuring,BuddyNavStop.Input input){
        if(ticket!=serial||closed||offer==null||runtime==null||runtimeUiOwner==null)return;
        PhoneAgentService.Companion.RuntimeOffer replacement=null;
        if(input.kind()==BuddyNavStop.Kind.CORRECT&&session.ownsReview(spokenDuring)){
            var goal=AgentRuntime.Goal.parse(input.replacement());
            if(goal!=null)replacement=offer.correctionOffer(goal);
        }
        if(replacement==null){
            // Previous dispatch may already have occurred. Never blindly replay or start a second action.
            service.holdAutomaticInput();done(input.kind()==BuddyNavStop.Kind.HOLD?
                "Task stopped · mic paused. Tap when ready":"Task stopped · earlier steps may have happened. Tap to give a new goal");
            return;
        }
        long renewed=++serial;
        ui.removeCallbacksAndMessages(null);clearRead();release();forgetTask();conversation.forgetDestination();recentApp.clear();
        session.finishTurn();voiceTurn=session.beginReviewedRequest();
        if(voiceTurn<0||!permitted()){done("Task stopped · Tap for a new goal");return;}
        stopAttemptTicket=renewed; // The corrective utterance did not grant another open microphone.
        startRuntime(replacement,renewed);
    }
    private void continueAfterTurn(WakeCommand command,String result){
        continueAfterTurn(command,result,false,null);
    }
    private void observedTurn(WakeCommand command,String result){
        continueAfterTurn(command,result,true,null);
    }
    private void continueAfterTurn(WakeCommand command,String result,boolean verified,java.util.function.BooleanSupplier proof){
        appTrail.abandon();returning=null;
        if(privateMemory){forgetHistory();forgetTask();recentApp.clear();conversation.forgetDestination();command=null;}
        if(!session.result(session.id,voiceTurn,verified)){done("Task ended");return;}
        if(verified || result.contains("sent")){
            BuddyTurnLog.Outcome event=!verified?BuddyTurnLog.Outcome.SENT:
                result.endsWith(" is open")?BuddyTurnLog.Outcome.OPEN:
                result.contains("results")?BuddyTurnLog.Outcome.SEARCH:BuddyTurnLog.Outcome.ROUTE;
            recordOutcome(event);
            if(!followUp&&!WakeService.handsFreeEnabled()&&!mediaPlaying() &&
                (command==null || command.target!=WakeCommand.Target.CAMERA))cues.result(event);
        }
        if(provider!=null||!followUp||!service.canContinueListening()||!conversation.advance(command,SystemClock.elapsedRealtime())){
            done(result,verified);return;
        }
        show(verified?WakeFace.Phase.SUCCESS:WakeFace.Phase.RESULT,result+"\nListening again soon · Cancel");
        long sent=SystemClock.elapsedRealtime();
        long owner=serial;
        ui.postDelayed(()->{
            if(owner!=serial||closed||resume==null)return;
            if(!followUp||!service.canContinueListening()||!permitted()||!conversation.active(SystemClock.elapsedRealtime())||
                    SystemClock.elapsedRealtime()-sent>3500){done(result,verified);return;}
            if(mediaPlaying()){
                service.holdAutomaticInput();done("Media playing · Tap to speak");return;
            }
            // Check all microphone/session permissions BEFORE requesting another observation.
            if(!service.checkHeadsets())return;
            if(WakeService.muted(service)){service.holdAutomaticInput();done(BuddyAccess.MUTED.message);return;}
            if(proof!=null&&(privateMemory||!proof.getAsBoolean())){done("Screen changed · Tap to speak");return;}
            recognize(resume,null,0);
        },1300);
    }
    @Override public void close(){
        turns.clear();
        forgetHistory();
        BuddyOrganizerDraft.clear();BuddySkillRouter.clear();BuddyScenePip.clear();BuddyScene.clear();BuddySceneCue.cancel();
        if(closed)return;
        forgetTask();recentApp.clear();
        session.stop();cues.close();
        closed=true;BuddyShortcutShelf.forgetPending();clearRead();conversation.clear();serial++;resume=null;ui.removeCallbacksAndMessages(null);release();
        try{service.unregisterReceiver(screenOff);}catch(IllegalArgumentException ignored){}
        dock.close();
        try{wm.removeViewImmediate(bar);}catch(RuntimeException ignored){}
    }
}
