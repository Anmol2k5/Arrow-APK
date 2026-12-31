package dev.arrow.apk;

import android.Manifest;import android.app.*;import android.content.*;import android.content.pm.*;
import android.os.*;import java.lang.ref.WeakReference;import java.util.*;

/** A user-initiated, visibly armed microphone service. Never starts on boot, alarm, background broadcast or process restore. */
public final class WakeService extends Service {
 static final String CHANNEL="arrow-local-wake-v1",ARM="dev.arrow.wake.ARM",PAUSE="dev.arrow.wake.PAUSE",STOP="dev.arrow.wake.STOP";
 private static final int NOTICE=6418;private static WakeHandoff.Window pending;
 private static volatile String status="off";private static volatile WakeService live;
 private static WeakReference<Activity> owner=new WeakReference<>(null);private static long leaseTicket;private static final WakeHandoff handoff=new WakeHandoff();private static Runnable listener;
 private final Handler main=new Handler(Looper.getMainLooper());private volatile long generation;
 private final Object io=new Object();private WakeMic mic;private ArrowIslandSessions.Lease island;
 private volatile WakeHandoff.Window window;private WakeAcoustic.Model model;private int sensitivity,lastStart;
 private WakeBuddy buddy;
 private boolean wakePaused,restoreFollowUp,privacyMuteHeld;
 private final WakeHandoff.HeadsetPorts headsetPorts=new WakeHandoff.HeadsetPorts();
 private android.media.AudioDeviceCallback devices;
 private android.media.AudioManager deviceManager;
 private java.util.Set<Integer> headsetSnapshot(){
   if(deviceManager==null)return null;
   try{
     java.util.Set<Integer> ids=new java.util.HashSet<>();
     for(android.media.AudioDeviceInfo port:deviceManager.getDevices(android.media.AudioManager.GET_DEVICES_ALL)){
       switch(port.getType()){
         case android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET:
         case android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES:
         case android.media.AudioDeviceInfo.TYPE_USB_HEADSET:
         case android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO:
         case android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP:
         case android.media.AudioDeviceInfo.TYPE_BLE_HEADSET:
         case android.media.AudioDeviceInfo.TYPE_HEARING_AID: ids.add(port.getId());break;
         default:break;
       }
     }
     return ids;
   }catch(RuntimeException unavailable){return null;}
 }
 /** Watch public port identities only; never pair, select a route or open another mic. */
 private void watchHeadsets(){
   deviceManager=getSystemService(android.media.AudioManager.class);
   if(deviceManager==null){holdAutomaticInput();return;}
   if(headsetPorts.sample(headsetSnapshot()))holdAutomaticInput();
   devices=new android.media.AudioDeviceCallback(){
     @Override public void onAudioDevicesAdded(android.media.AudioDeviceInfo[] ignored){changed();}
     @Override public void onAudioDevicesRemoved(android.media.AudioDeviceInfo[] ignored){changed();}
     private void changed(){if(devices==this&&live==WakeService.this&&buddy!=null)checkHeadsets();}
   };
   try{deviceManager.registerAudioDeviceCallback(devices,main);}
   catch(RuntimeException unavailable){devices=null;holdAutomaticInput();}
 }
 private void unwatchHeadsets(){
   android.media.AudioDeviceCallback old=devices;devices=null;
   if(old!=null&&deviceManager!=null)try{deviceManager.unregisterAudioDeviceCallback(old);}catch(RuntimeException ignored){}
   deviceManager=null;headsetPorts.clear();
 }
 /** Also sample at recognizer-result time: an OS port callback may still be queued. */
 boolean checkHeadsets(){
   if(devices==null)return true; // no auto input if monitoring could not be installed
   if(!headsetPorts.sample(headsetSnapshot()))return true;
   if(live!=this||buddy==null)return false;
   generation++;holdAutomaticInput();
   synchronized(io){if(mic!=null){mic.close();mic=null;}}
   buddy.interruptInput();
   reportBuddy("Headset changed · microphone paused");
   if(!"controls".equals(status))returnToIdle();
   return false;
 }
 // Called only by our already-attached Buddy. Read the real switch; a broadcast
 // is never microphone authority. Unmute alone must NOT resume any input or old task.
 void checkMicrophonePrivacy(WakeBuddy who){
   if(live!=this||buddy!=who||who==null)return;
   if(muted(this)){pauseForPrivacyMute();return;}
   if(!privacyMuteHeld)return;
   privacyMuteHeld=false;
   if("mic_idle".equals(status)&&inputHold.held()){
     // An unmute event updates text only. Never call beginListening or resumeFromControls.
     if(access(this)!=BuddyAccess.READY||locked(this)||!ArrowShortcutOverlayService.allowed(this)){finish("off");return;}
     reportBuddy("Mic available");buddy.idle("Mic available · Tap to speak");
     updateNotice("Buddy ready · microphone idle");
   }
 }
 private void pauseForPrivacyMute(){
   if(live!=this||buddy==null)return;
   if(!access(this).mayKeepVisibleIdle()||locked(this)||!ArrowShortcutOverlayService.allowed(this)){finish("off");return;}
   privacyMuteHeld=true;++generation;holdAutomaticInput();
   synchronized(io){if(mic!=null){mic.close();mic=null;}}
   buddy.interruptInput();
   reportBuddy("Microphone paused by Android");
   if(!"controls".equals(status))returnToIdle();
 }
 private final WakeHandoff.InputHold inputHold=new WakeHandoff.InputHold();
 void holdAutomaticInput(){inputHold.interrupt();}
 boolean allowPendingVoice(){return WakeHandoff.allowPendingVoice(inputHold,ordinaryAudio());}
 boolean canContinueListening(){return inputHold.automatic(!wakePaused) && (buddy==null||devices!=null);}
 // Do not compete for a microphone during a call or communication session. Do not
 // inspect other apps' recording configurations, packages or audio streams.
 boolean ordinaryAudio(){
   try{android.media.AudioManager am=getSystemService(android.media.AudioManager.class);
     return am!=null && am.getMode()==android.media.AudioManager.MODE_NORMAL;
   }catch(RuntimeException unavailable){return false;}
 }
 private String automaticHold(boolean silent){
   try{android.media.AudioManager audio=getSystemService(android.media.AudioManager.class);
     return audio==null?"Audio route unavailable":WakeHandoff.automaticHold(silent,
       audio.getMode()==android.media.AudioManager.MODE_NORMAL,audio.isMusicActive());
   }catch(RuntimeException unavailable){return "Audio route unavailable";}
 }
 private void interruptAutomatic(long epoch,String cause){
   if(epoch!=generation||live!=this||buddy==null)return;
   holdAutomaticInput();reportBuddy(cause);returnToIdle();
 }
 private static ComponentName pendingProvider;
 private ComponentName speechProvider;
 static boolean usingSystemSpeech(){return buddyActive()&&live.speechProvider!=null;}
 private String lastMessage="";
 private boolean lastMessageObserved;
 static String buddyMessage(){return live==null?"":live.lastMessage;}
 void reportBuddy(String message){reportBuddy(message,false);}
 void reportBuddy(String message,boolean observed){lastMessage=message;lastMessageObserved=observed;}
 void buddyPhase(String caption, ArrowIslandSessions.Phase phase){
   if(live!=this || buddy==null)return;
   // Only static phase labels; transcripts and requested searches never enter the notification.
   if(island!=null)island.update(phase);
   reportBuddy(caption);
   updateNotice(caption);
 }
 private void returnToIdle(){
   BuddyAccess readiness=access(this);
   if(window==null||buddy==null||locked(this)||!readiness.mayKeepVisibleIdle()||!ArrowShortcutOverlayService.allowed(this)){finish("off");return;}
   if(readiness==BuddyAccess.MUTED){privacyMuteHeld=true;holdAutomaticInput();reportBuddy("Mic muted · unmute in Android");}
   if(window.handsFree&&!inputHold.held()){
     String why=automaticHold(false);if(why!=null){holdAutomaticInput();reportBuddy(why);}
   }
   if(window.handsFree&&canContinueListening()){
     status="starting";
     beginListening();
   }else{
     status=inputHold.held()?"mic_idle":"ready";
     if(island!=null)island.update(ArrowIslandSessions.Phase.PAUSED);
     String caption=lastMessage.isEmpty()?"Tap to talk":lastMessage+" · Tap to talk";
     buddy.idle(caption,lastMessageObserved);
     updateNotice("Buddy ready · tap Buddy to talk · microphone idle");
   }
 }
 void tapToSpeak(){
   if(buddy==null||live!=this)return;
   BuddyAccess readiness=access(this);
   if(readiness==BuddyAccess.MUTED){pauseForPrivacyMute();return;}
   if(!WakeHandoff.canTap(status,true,!locked(this),readiness==BuddyAccess.READY&&ArrowShortcutOverlayService.allowed(this)))return;
   privacyMuteHeld=false;
   // Invalidate any queued wake match and release AudioRecord before ASR claims it.
   long epoch=++generation;
   synchronized(io){if(mic!=null){mic.close();mic=null;}}
   startCommand(epoch);
 }
 boolean openBuddyControls(){
   if(live!=this||buddy==null||locked(this)||!access(this).mayKeepVisibleIdle()||!ArrowShortcutOverlayService.allowed(this))return false;
   if("controls".equals(status)){exitBuddyControls(false,false);return true;}
   // Cancel the pending turn, any delayed dispatch and an already-queued wake match.
   generation++;
   synchronized(io){if(mic!=null){mic.close();mic=null;}}
   status="controls";
   buddy.showControls();
   buddyPhase("Buddy controls · microphone idle",ArrowIslandSessions.Phase.PAUSED);
   return true;
 }
 void resumeBuddyControls(){
   if(live!=this||buddy==null||!"controls".equals(status)||locked(this)||!allowed(this))return;
   String why=automaticHold(false);
   if(why!=null){holdAutomaticInput();reportBuddy(why);exitBuddyControls(false,false);return;}
   inputHold.resumeFromControls();
   if(wakePaused)buddy.setFollowUp(restoreFollowUp);
   wakePaused=false;
   exitBuddyControls(!window.handsFree,false);
 }
 void exitBuddyControls(boolean talk,boolean pause){
   if(live!=this||buddy==null||!"controls".equals(status))return;
   BuddyAccess readiness=access(this);
   if(locked(this)||!readiness.mayKeepVisibleIdle()||!ArrowShortcutOverlayService.allowed(this)){finish("off");return;}
   if(readiness==BuddyAccess.MUTED){buddy.hideControls();returnToIdle();return;}
   buddy.hideControls();reportBuddy("");
   if(pause){
     if(!wakePaused)restoreFollowUp=buddy.followUp;
     wakePaused=true;buddy.setFollowUp(false);reportBuddy("Paused");
   }else if(!wakePaused||talk)buddy.resumed();
   if(talk){status="ready";tapToSpeak();}else returnToIdle();
 }
 boolean commandActive(WakeBuddy who){return live==this&&buddy==who&&"command".equals(status);}
 static boolean offerRoute(List<String> rows){
   WakeService s=live;
   BuddyRoute route=BuddyRoute.proposed(rows);
   if(route==null||s==null||s.buddy==null||!s.buddy.acceptsRoute()||
      !WakeHandoff.canTap(status,true,!locked(s),allowed(s)&&ArrowShortcutOverlayService.allowed(s)))return false;
   long epoch=++s.generation;
   synchronized(s.io){if(s.mic!=null){s.mic.close();s.mic=null;}}
   s.status="command";
   s.buddy.reviewRoute(route,()->{
     if(epoch==s.generation&&s==live&&s.buddy!=null&&"command".equals(status))s.returnToIdle();
   });
   return true;
 }
 private void startCommand(long epoch){
   if(epoch!=generation||buddy==null||live!=this||"off".equals(status))return;
   reportBuddy("Starting microphone…");
   status="command";
   updateNotice("Arrow Buddy · voice command");
   if(epoch!=generation||buddy==null)return;
   buddy.listen(()->{
     if(epoch!=generation||live!=this||buddy==null||!"command".equals(status))return;
     returnToIdle(); // centralized access check; privacy mute may keep only the visible idle control.
   });
 }
 static void leaveGuideTargetVisible(int display,int left,int top,int right,int bottom){
   WakeService s=live;
   if(s!=null&&s.buddy!=null&&Looper.myLooper()==Looper.getMainLooper()&&!locked(s))
     s.buddy.leaveGuideTargetVisible(display,left,top,right,bottom);
 }
 static boolean handsFreeEnabled(){return buddyActive() && live.window.handsFree&&live.canContinueListening();}
 static void stopBuddyAndTasks(Context context){
   // User-facing Stop revokes all native assistant leases and notifies JS task owners.
   ArrowIslandSessions.stopAll();
   stop(context);
 }
 // The Settings owner is deleting/disabling its personal memory. Revocation must
 // not depend on a focused activity or temporarily unavailable overlay permissions.
 // Main-thread only. No global copy of the history or of the Buddy instance.
 static BuddyTaskContext.TaskLedger.Writer beginNavigationMemory(){
   WakeService s=live;return s!=null&&s.buddy!=null?s.buddy.beginTaskReceipt():null;
 }
 static void forgetReviewedTitle(){WakeService s=live;if(s!=null&&s.buddy!=null)s.buddy.forgetReviewedTitle();}
 static void revokeBuddyPersonalMemory(){
   WakeService s=live;if(s==null||s.buddy==null)return;
   // Settings invokes this on the main queue. Fence queued wake detections/recognizer
   // callbacks before destroying the recorder and clearing the displayed review.
   ++s.generation;s.holdAutomaticInput();
   synchronized(s.io){if(s.mic!=null){s.mic.close();s.mic=null;}}
   s.buddy.revokePersonalMemory();
   s.reportBuddy("Memory off · task stopped");
   s.returnToIdle(); // InputHold is held: no automatic wake recorder, ASR or task restart.
 }
 static boolean videoTopicsEnabled(){return buddyActive() && live.buddy.videoTopics;}
 static boolean setVideoTopics(Activity a,boolean enabled){
   if(!visible(a)||locked(a)||!buddyActive()||!allowed(a)||(enabled&&!PhoneAgentService.buddyConnected()))return false;
   live.buddy.videoTopics=enabled;
   return true;
 }
 static boolean followUpEnabled(){return buddyActive() && live.buddy.followUp;}
 static boolean setFollowUp(Activity activity,boolean enabled){
   if(!visible(activity)||locked(activity)||!buddyActive()||!allowed(activity)||(enabled&&usingSystemSpeech()))return false;
   live.buddy.setFollowUp(enabled);
   return true;
 }
 static boolean buddyActive(){return live!=null && live.buddy!=null;}
 static synchronized boolean startBuddy(Activity a,boolean verify,boolean followUp){
   return startBuddy(a,verify,followUp,false);
 }
 static synchronized boolean startBuddy(Activity a,boolean verify,boolean followUp,boolean handsFree){
   return startLocalBuddy(a,verify,followUp,handsFree,false);
 }
 static synchronized boolean startLocalBuddy(Activity a,boolean verify,boolean followUp,boolean handsFree,boolean immediate){
   if(Build.VERSION.SDK_INT<33||!ArrowShortcutOverlayService.allowed(a)||(TinyModels.selected(a)==0&&!android.speech.SpeechRecognizer.isOnDeviceRecognitionAvailable(a))
       ||a.getSharedPreferences("wake-local",0).getBoolean("bluetoothOnly",false)||live!=null)return false;
   return requestStart(a,new WakeHandoff.Window(SystemClock.elapsedRealtime(),true,true,verify,followUp,handsFree,immediate));
 }
 public static String state(){return status;}
 static String durationLabel(){
   WakeService current=live; if(current==null)return "";
   WakeHandoff.Window w=current.window;
   return w.continuous?" · continuous":" · "+((w.remaining(SystemClock.elapsedRealtime())+59_999)/60_000)+" min left";
 }
 public static synchronized void setDetectionListener(Runnable r){listener=r;}
 public static synchronized void clearDetectionListener(Runnable r){if(listener==r)listener=null;}
 public static synchronized boolean takeDetection(){
   WakeService current=live;
   long now=SystemClock.elapsedRealtime();
   return current!=null&&"detected".equals(status)&&current.window.valid(now)&&handoff.take(now,!locked(current));
 }
 private static synchronized void revoke(){owner.clear();leaseTicket=0;pending=null;pendingProvider=null;handoff.clear();}
 static boolean visible(Activity a){return a!=null&&a.hasWindowFocus()&&!a.isFinishing()&&!a.isDestroyed();}
 static boolean muted(Context c){
   android.media.AudioManager audio=c.getSystemService(android.media.AudioManager.class);
   return audio!=null && audio.isMicrophoneMute();
 }
 static BuddyAccess access(Context c){
   boolean permissions=Build.VERSION.SDK_INT>=33 &&
     c.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED &&
     c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED;
   NotificationManager m=c.getSystemService(NotificationManager.class);
   NotificationChannel ch=m==null?null:m.getNotificationChannel(CHANNEL);
   return BuddyAccess.check(permissions,m!=null&&m.areNotificationsEnabled(),
       ch==null||ch.getImportance()!=NotificationManager.IMPORTANCE_NONE,muted(c));
 }
 static boolean allowed(Context c){return access(c)==BuddyAccess.READY;}
 static synchronized boolean start(Activity a,boolean continuous){
   return requestStart(a,new WakeHandoff.Window(SystemClock.elapsedRealtime(),continuous));
 }
 static synchronized boolean startBuddyWithProvider(Activity a,boolean verify,ComponentName selected){
   if(Build.VERSION.SDK_INT<33||!ArrowShortcutOverlayService.allowed(a)||live!=null||
      a.getSharedPreferences("wake-local",0).getBoolean("bluetoothOnly",false)||!BuddySpeechProvider.available(a,selected))return false;
   return requestStart(a,new WakeHandoff.Window(SystemClock.elapsedRealtime(),true,true,verify,false,false),selected);
 }
 private static boolean requestStart(Activity a,WakeHandoff.Window request){return requestStart(a,request,null);}
 private static boolean requestStart(Activity a,WakeHandoff.Window request,ComponentName provider){
   if(!visible(a)||locked(a)||!allowed(a)||WakeMic.isBusy()||(request.requiresWakeModel()&&!WakeModelStore.exists(a))||"controls".equals(status)||"ready".equals(status)||"listening".equals(status)||"starting".equals(status)||"interrupted".equals(status)||"command".equals(status))return false;
   try{
     a.getPackageManager().getServiceInfo(new ComponentName(a,WakeService.class),0);
     revoke();pending=request;pendingProvider=provider;owner=new WeakReference<>(a);leaseTicket=SystemClock.elapsedRealtime()+3000;status="starting";
     a.startForegroundService(new Intent(a,WakeService.class).setAction(ARM));return true;
   }catch(RuntimeException|PackageManager.NameNotFoundException ex){
     WakeService current=live;
     if(current!=null)current.finish("error");
     else {revoke();status="error";}
     return false;
   }
 }
 public static synchronized boolean resumeAfterVoice(Activity a){
   if(!"detected".equals(status)||!handoff.returnAllowed(SystemClock.elapsedRealtime())||!visible(a)||!allowed(a)||locked(a))return false;
   WakeService current=live;
   return current!=null&&current.window.valid(SystemClock.elapsedRealtime())&&requestStart(a,current.window);
 }
 static boolean locked(Context c){KeyguardManager k=c.getSystemService(KeyguardManager.class);return k==null||k.isDeviceLocked();}
 /** Native ASR / WebRTC reserve the physical input before creating their microphone client.
  * The caller must release the exact owner on every teardown. Never steal another active voice client.
  */
 public static boolean prepareForegroundMic(Context c,Object owner){
   if(c==null||owner==null||Looper.myLooper()!=Looper.getMainLooper())return false;
   String before=status;
   if("command".equals(before))return false;
   if("listening".equals(before)||"starting".equals(before)||"interrupted".equals(before))stop(c);
   return WakeMic.claimExternal(owner);
 }
 public static boolean prepareForegroundMic(Context c){
   if(c==null||Looper.myLooper()!=Looper.getMainLooper())return false;
   String before=status;if("command".equals(before))return false;
   if("listening".equals(before)||"starting".equals(before)||"interrupted".equals(before))stop(c);
   return !WakeMic.isBusy();
 }
 public static void releaseForegroundMic(Object owner){WakeMic.releaseExternal(owner);}
 public static void stop(Context c){synchronized(WakeService.class){revoke();status="off";}
   WakeService s=live;if(s!=null&&Looper.myLooper()==Looper.getMainLooper())s.finish("off");
   else if(s!=null)s.main.post(()->s.finish("off"));
   else if(c!=null)try{c.stopService(new Intent(c,WakeService.class));}catch(RuntimeException ignored){}
 }
 private final Runnable handoffExpired=()->{if("detected".equals(status))finish("off");};
 private final Runnable expire=()->{if(!window.valid(SystemClock.elapsedRealtime()))finish("off");};
 private final Runnable offerExpired=()->{
   if(live!=this||!"detected".equals(status))return;
   long now=SystemClock.elapsedRealtime();
   if(handoff.returnAllowed(now))return;
   // Keep the already visible foreground service. Never launch one from the background.
   if(!handoff.reclaimUnused(window,now)||!allowed(this)||WakeMic.isBusy()){finish("off");return;}
   main.removeCallbacks(handoffExpired);
   status="starting";
   updateNotice("Resuming local wake listening");
   if(live==this)beginListening();
 };
 @Override public IBinder onBind(Intent ignored){return null;}
 @Override public int onStartCommand(Intent intent,int flags,int id){
   lastStart=id;String action=intent==null?null:intent.getAction();
   if(!ARM.equals(action)){
     if(PAUSE.equals(action)&&live==this){pause();}else if(STOP.equals(action)&&live==this){ArrowIslandSessions.stopAll();if(live==this)finish("off");}else finish("off");return START_NOT_STICKY;
   }
   try{
     NotificationManager nm=getSystemService(NotificationManager.class);if(Build.VERSION.SDK_INT<33||nm==null){finish("error");return START_NOT_STICKY;}
     nm.createNotificationChannel(new NotificationChannel(CHANNEL,"Arrow wake microphone",NotificationManager.IMPORTANCE_LOW));
     startForeground(NOTICE,notification("Starting Arrow"),ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
     boolean authorized;
     synchronized(WakeService.class){
       Activity a=owner.get();long now=SystemClock.elapsedRealtime();
       authorized=pending!=null&&pending.valid(now)&&leaseTicket>now&&visible(a)&&!locked(this)&&"starting".equals(status);
       if(authorized){
         window=pending;speechProvider=pendingProvider;
         if(speechProvider!=null && !WakeHandoff.providerAllowed(window.buddy,window.handsFree,window.followUp,
               BuddySpeechProvider.available(this,speechProvider)))authorized=false;
       }
       revoke();
     }
     if(!authorized||!allowed(this)){finish("error");return START_NOT_STICKY;}
     closeMic();main.removeCallbacks(offerExpired);main.removeCallbacks(handoffExpired);model=window.requiresWakeModel()?WakeModelStore.load(this):null;sensitivity=WakeModelStore.sensitivity(this);live=this;
     main.removeCallbacks(expire);
     if(!window.continuous)main.postDelayed(expire,window.remaining(SystemClock.elapsedRealtime()));
     if(island!=null)island.close();
     island=ArrowIslandSessions.register(ArrowIslandSessions.Source.WAKE,ArrowIslandSessions.Phase.STARTING,new ArrowIslandSessions.Controls(){
       public void stop(){finish("off");}
       public void pause(){WakeService.this.pause();}
     },false);
     if(window.buddy){
       buddy=new WakeBuddy(this,window.verifySearch,speechProvider);
       buddy.setFollowUp(window.followUp);
       watchHeadsets();
       // Show a clickable idle Buddy before acquiring any speech input. Tap is
       // the user activation; an enrolled wake listener is a separate opt-in.
       returnToIdle();
       if(window.immediate && live==this && buddy!=null){
         WakeBuddy owner=buddy;
         long startGeneration=generation;
         main.post(()->{
           if(owner==buddy && live==this && startGeneration==generation && "ready".equals(status))tapToSpeak();
         });
       }
     }else beginListening();
   }catch(Exception e){finish("error");}return START_NOT_STICKY;
 }
 private void beginListening(){beginListening(0);}
 private void beginListening(int retry){
   final long epoch=++generation;
   new Thread(()->listen(epoch,retry),"ArrowWakeLocal").start();
 }
 private void listen(long epoch,int retry){
   try{android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO);}catch(SecurityException ignored){}
   WakeAcoustic.Segmenter segments=new WakeAcoustic.Segmenter();short[] block=new short[WakeAcoustic.HOP];boolean detected=false;
   try{
     if(window.buddy){
       String why=automaticHold(false);
       if(why!=null){main.post(()->interruptAutomatic(epoch,why));return;}
     }
     WakeMic r; synchronized(io){if(epoch!=generation||!window.valid(SystemClock.elapsedRealtime())||!allowed(this))throw new IllegalStateException();mic=r=WakeMic.open(this);}
     postState(epoch,"listening");
     long lastCheck=0;boolean interrupted=false;
     final boolean[] hit={false};
     WakeAcoustic.Segmenter.Segment matcher=(x,n)->hit[0]=model.matches(x,n,sensitivity);
     while(epoch==generation&&window.valid(SystemClock.elapsedRealtime())){
       if(!r.block(block)){if(epoch==generation)throw new IllegalStateException();break;}
       long now=SystemClock.elapsedRealtime();if(now-lastCheck>=250){lastCheck=now;
         BuddyAccess readiness=access(this);
         if(window.buddy&&readiness==BuddyAccess.MUTED){
           main.post(()->{if(epoch==generation)pauseForPrivacyMute();});return;
         }
         if(readiness!=BuddyAccess.READY||(window.buddy&&!ArrowShortcutOverlayService.allowed(this)))throw new SecurityException();
         boolean silent=r.silenced();
         if(window.buddy){
           String why=automaticHold(silent);
           if(why!=null){main.post(()->interruptAutomatic(epoch,why));return;}
         }
         if(!silent){final int bands=(int)Math.max(0,Math.min(4,Math.round(Math.log10(1+WakeAcoustic.rms(block,0,block.length)/85.)*2.4)));main.post(()->{if(epoch==generation&&island!=null)island.meter(bands);});}
         if(silent!=interrupted){interrupted=silent;segments.reset();postState(epoch,silent?"interrupted":"listening");}
       }
       if(interrupted)continue;
       segments.feed(block,matcher);
       if(hit[0]){detected=true;break;}
     }
   }catch(WakeMic.LostRecorder lost){
     main.post(()->{
       if(epoch!=generation || live!=this)return;
       if(buddy!=null){interruptAutomatic(epoch,"Microphone interrupted");return;}
       long delay=WakeHandoff.retryDelay(retry,window.remaining(SystemClock.elapsedRealtime()));
       if(delay<0 || !allowed(this)){finish("error");return;}
       postState(epoch,"interrupted");
       main.postDelayed(()->{
         if(epoch!=generation || live!=this)return;
         if(!window.valid(SystemClock.elapsedRealtime()) || !allowed(this)){finish("off");return;}
         beginListening(retry+1);
       },delay);
     });
     return;
   }catch(RuntimeException error){main.post(()->{if(generation==epoch)finish("error");});}
   finally{Arrays.fill(block,(short)0);segments.reset();synchronized(io){if(epoch==generation&&mic!=null){mic.close();mic=null;}}}
   if(!detected){main.post(()->{if(epoch==generation)finish("off");});return;}
   main.post(()->{
     if(epoch!=generation)return;
     if(!window.valid(SystemClock.elapsedRealtime())||!allowed(this)){finish("off");return;}
     if(buddy!=null){
       // Playback may start after the last capture-block check but before a match is delivered.
       String why=automaticHold(false);if(why!=null){interruptAutomatic(epoch,why);return;}
       startCommand(epoch);return;
     }
     Runnable callback;
     synchronized(WakeService.class){status="detected";handoff.detected(SystemClock.elapsedRealtime());callback=listener;}
     if(island!=null)island.update(ArrowIslandSessions.Phase.PAUSED);
     updateNotice("Wake detected. Open Arrow within 15 seconds.");
     if(live!=this)return;
     main.postDelayed(offerExpired,WakeHandoff.OFFER_MS);
     main.removeCallbacks(handoffExpired);main.postDelayed(handoffExpired,WakeHandoff.OFFER_MS+WakeHandoff.RETURN_MS);
     if(callback!=null&&!locked(this))try{callback.run();}catch(RuntimeException e){finish("error");}
   });
 }
 private void postState(long epoch,String next){main.post(()->{if(epoch!=generation)return;status=next;if(buddy!=null){
         boolean ready="listening".equals(next);
         if(ready&&!lastMessage.isEmpty()){
           buddy.idle(lastMessage+" · Tap to speak",lastMessageObserved);
           main.postDelayed(()->{if(epoch==generation&&buddy!=null&&"listening".equals(status))buddy.idle("Hey Arrow");},4500);
         }else buddy.idle(ready?"Hey Arrow":"Mic paused");
       }if(island!=null)island.update("listening".equals(next)?ArrowIslandSessions.Phase.WAKE_ENABLED:ArrowIslandSessions.Phase.PAUSED);updateNotice("listening".equals(next)?"Listening locally for Hey Arrow":"Microphone interrupted by Android");});}
 private void closeMic(){generation++;unwatchHeadsets();if(buddy!=null){buddy.close();buddy=null;}synchronized(io){if(mic!=null){mic.close();mic=null;}}}
 private void pause(){finish("paused");}
 private void finish(String next){revoke();closeMic();status=next;main.removeCallbacksAndMessages(null);if(island!=null){island.close();island=null;}live=null;stopForeground(STOP_FOREGROUND_REMOVE);stopSelfResult(lastStart);}
 @Override public void onDestroy(){closeMic();if(live==this)live=null;if(!"error".equals(status)&&!"paused".equals(status))status="off";revoke();main.removeCallbacksAndMessages(null);if(island!=null){island.close();island=null;}super.onDestroy();}
 @Override public void onTaskRemoved(Intent root){if(window==null||!window.buddy)finish("off");super.onTaskRemoved(root);}
 private void updateNotice(String s){try{getSystemService(NotificationManager.class).notify(NOTICE,notification(s));}catch(RuntimeException e){finish("error");}}
 private Notification notification(String line){
   Intent content="detected".equals(status)?getPackageManager().getLaunchIntentForPackage(getPackageName()):null;
   if(content==null)content=new Intent(this,WakeSetupActivity.class);content.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP);
   int immutable=PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT;
   return new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.ic_btn_speak_now).setContentTitle(window!=null && window.buddy?"Arrow Buddy":"Arrow wake microphone")
     .setContentText(line).setSubText(window==null?null:window.continuous?"Continuous":"30 min").setOngoing(true).setOnlyAlertOnce(true).setVisibility(Notification.VISIBILITY_PRIVATE)
     .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
     .setContentIntent(PendingIntent.getActivity(this,6421,content,immutable))
     .addAction(new Notification.Action.Builder(null,"Pause",PendingIntent.getService(this,6419,new Intent(this,WakeService.class).setAction(PAUSE),immutable)).build())
     .addAction(new Notification.Action.Builder(null,"Stop",PendingIntent.getService(this,6420,new Intent(this,WakeService.class).setAction(STOP),immutable)).build()).build();
 }
}
