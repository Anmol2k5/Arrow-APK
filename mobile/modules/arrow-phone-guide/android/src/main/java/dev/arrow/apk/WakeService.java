package dev.arrow.apk;

import android.Manifest;import android.app.*;import android.content.*;import android.content.pm.*;
import android.os.*;import java.lang.ref.WeakReference;import java.util.*;

/** A bounded, visibly armed microphone service. Never starts on boot, alarm, background broadcast or process restore. */
public final class WakeService extends Service {
 static final String CHANNEL="arrow-local-wake-v1",ARM="dev.arrow.wake.ARM",PAUSE="dev.arrow.wake.PAUSE",STOP="dev.arrow.wake.STOP";
 private static final int NOTICE=6418;private static final long MAX=30*60_000L;
 private static volatile String status="off";private static volatile WakeService live;
 private static WeakReference<Activity> owner=new WeakReference<>(null);private static long leaseTicket;private static final WakeHandoff handoff=new WakeHandoff();private static Runnable listener;
 private final Handler main=new Handler(Looper.getMainLooper());private volatile long generation;
 private final Object io=new Object();private WakeMic mic;private ArrowIslandSessions.Lease island;
 private long deadline;private WakeAcoustic.Model model;private int sensitivity,lastStart;
 public static String state(){return status;}
 public static synchronized void setDetectionListener(Runnable r){listener=r;}
 public static synchronized void clearDetectionListener(Runnable r){if(listener==r)listener=null;}
 public static synchronized boolean takeDetection(){
   return live!=null&&"detected".equals(status)&&handoff.take(SystemClock.elapsedRealtime(),!locked(live));
 }
 private static synchronized void revoke(){owner.clear();leaseTicket=0;handoff.clear();}
 static boolean visible(Activity a){return a!=null&&a.hasWindowFocus()&&!a.isFinishing()&&!a.isDestroyed();}
 static boolean allowed(Context c){
   if(Build.VERSION.SDK_INT<33||c.checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED||c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return false;
   NotificationManager m=c.getSystemService(NotificationManager.class);if(m==null||!m.areNotificationsEnabled())return false;
   NotificationChannel ch=m.getNotificationChannel(CHANNEL);return ch==null||ch.getImportance()!=NotificationManager.IMPORTANCE_NONE;
 }
 public static synchronized boolean start(Activity a){
   if(!visible(a)||!allowed(a)||WakeMic.isBusy()||!WakeModelStore.exists(a)||"listening".equals(status)||"starting".equals(status)||"interrupted".equals(status))return false;
   try{
     a.getPackageManager().getServiceInfo(new ComponentName(a,WakeService.class),0);
     revoke();owner=new WeakReference<>(a);leaseTicket=SystemClock.elapsedRealtime()+3000;status="starting";
     a.startForegroundService(new Intent(a,WakeService.class).setAction(ARM));return true;
   }catch(RuntimeException|PackageManager.NameNotFoundException ex){revoke();status="error";return false;}
 }
 public static synchronized boolean resumeAfterVoice(Activity a){
   if(!"detected".equals(status)||!handoff.returnAllowed(SystemClock.elapsedRealtime())||!visible(a)||!allowed(a)||locked(a))return false;
   return start(a);
 }
 static boolean locked(Context c){KeyguardManager k=c.getSystemService(KeyguardManager.class);return k==null||k.isDeviceLocked();}
 /** Native ASR / WebRTC reserve the physical input before creating their microphone client.
  * The caller must release the exact owner on every teardown. Never steal another active voice client.
  */
 public static boolean prepareForegroundMic(Context c,Object owner){
   if(c==null||owner==null||Looper.myLooper()!=Looper.getMainLooper())return false;
   String before=status;
   if("listening".equals(before)||"starting".equals(before)||"interrupted".equals(before))stop(c);
   return WakeMic.claimExternal(owner);
 }
 public static boolean prepareForegroundMic(Context c){
   if(c==null||Looper.myLooper()!=Looper.getMainLooper())return false;
   String before=status;if("listening".equals(before)||"starting".equals(before)||"interrupted".equals(before))stop(c);
   return !WakeMic.isBusy();
 }
 public static void releaseForegroundMic(Object owner){WakeMic.releaseExternal(owner);}
 public static void stop(Context c){synchronized(WakeService.class){revoke();status="off";}
   WakeService s=live;if(s!=null&&Looper.myLooper()==Looper.getMainLooper())s.finish("off");
   else if(s!=null)s.main.post(()->s.finish("off"));
   else if(c!=null)try{c.stopService(new Intent(c,WakeService.class));}catch(RuntimeException ignored){}
 }
 private final Runnable expire=()->{if(SystemClock.elapsedRealtime()>=deadline)finish("off");};
 private final Runnable handoffExpired=()->{if("detected".equals(status))finish("off");};
 @Override public IBinder onBind(Intent ignored){return null;}
 @Override public int onStartCommand(Intent intent,int flags,int id){
   lastStart=id;String action=intent==null?null:intent.getAction();
   if(!ARM.equals(action)){
     if(PAUSE.equals(action)&&live==this){pause();}else if(STOP.equals(action)&&live==this){ArrowIslandSessions.stopAll();if(live==this)finish("off");}else finish("off");return START_NOT_STICKY;
   }
   try{
     NotificationManager nm=getSystemService(NotificationManager.class);if(Build.VERSION.SDK_INT<33||nm==null){finish("error");return START_NOT_STICKY;}
     nm.createNotificationChannel(new NotificationChannel(CHANNEL,"Arrow wake microphone",NotificationManager.IMPORTANCE_LOW));
     startForeground(NOTICE,notification("Starting wake listener"),ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
     boolean authorized;synchronized(WakeService.class){Activity a=owner.get();authorized=leaseTicket>SystemClock.elapsedRealtime()&&visible(a)&&!locked(this)&&"starting".equals(status);revoke();}
     if(!authorized||!allowed(this)){finish("error");return START_NOT_STICKY;}
     closeMic();main.removeCallbacks(handoffExpired);model=WakeModelStore.load(this);sensitivity=WakeModelStore.sensitivity(this);live=this;
     deadline=SystemClock.elapsedRealtime()+MAX;main.removeCallbacks(expire);main.postDelayed(expire,MAX);
     if(island!=null)island.close();
     island=ArrowIslandSessions.register(ArrowIslandSessions.Source.WAKE,ArrowIslandSessions.Phase.STARTING,new ArrowIslandSessions.Controls(){
       public void stop(){finish("off");}
       public void pause(){WakeService.this.pause();}
     },false);
     final long epoch=++generation;Thread thread=new Thread(()->listen(epoch),"ArrowWakeLocal");thread.start();
   }catch(Exception e){finish("error");}return START_NOT_STICKY;
 }
 private void listen(long epoch){
   android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO);
   WakeAcoustic.Segmenter segments=new WakeAcoustic.Segmenter();short[] block=new short[WakeAcoustic.HOP];boolean detected=false;
   try{
     WakeMic r; synchronized(io){if(epoch!=generation)return;mic=r=WakeMic.open(this);}
     postState(epoch,"listening");
     long lastCheck=0;boolean interrupted=false;
     while(epoch==generation&&SystemClock.elapsedRealtime()<deadline){
       if(!r.block(block)){if(epoch==generation)throw new IllegalStateException();break;}
       long now=SystemClock.elapsedRealtime();if(now-lastCheck>=250){lastCheck=now;
         if(!allowed(this))throw new SecurityException();
         boolean silent=r.silenced();
         if(!silent){final int bands=(int)Math.max(0,Math.min(4,Math.round(Math.log10(1+WakeAcoustic.rms(block,0,block.length)/85.)*2.4)));main.post(()->{if(epoch==generation&&island!=null)island.meter(bands);});}
         if(silent!=interrupted){interrupted=silent;segments.reset();postState(epoch,silent?"interrupted":"listening");}
       }
       if(interrupted)continue;
       final boolean[] hit={false};segments.feed(block,(x,n)->hit[0]=model.matches(x,n,sensitivity));
       if(hit[0]){detected=true;break;}
     }
   }catch(RuntimeException error){main.post(()->{if(generation==epoch)finish("error");});}
   finally{Arrays.fill(block,(short)0);segments.reset();synchronized(io){if(epoch==generation&&mic!=null){mic.close();mic=null;}}}
   if(detected)main.post(()->{
     if(epoch!=generation)return;Runnable callback;
     synchronized(WakeService.class){status="detected";handoff.detected(SystemClock.elapsedRealtime());callback=listener;}
     if(island!=null)island.update(ArrowIslandSessions.Phase.PAUSED);
     updateNotice("Wake detected. Open Arrow to continue.");
     main.removeCallbacks(handoffExpired);main.postDelayed(handoffExpired,195_000);
     if(callback!=null&&!locked(this))callback.run();
   });
 }
 private void postState(long epoch,String next){main.post(()->{if(epoch!=generation)return;status=next;if(island!=null)island.update("listening".equals(next)?ArrowIslandSessions.Phase.WAKE_ENABLED:ArrowIslandSessions.Phase.PAUSED);updateNotice("listening".equals(next)?"Listening locally for Hey Arrow":"Microphone interrupted by Android");});}
 private void closeMic(){generation++;synchronized(io){if(mic!=null){mic.close();mic=null;}}}
 private void pause(){finish("paused");}
 private void finish(String next){revoke();closeMic();status=next;main.removeCallbacksAndMessages(null);if(island!=null){island.close();island=null;}live=null;stopForeground(STOP_FOREGROUND_REMOVE);stopSelfResult(lastStart);}
 @Override public void onDestroy(){closeMic();if(live==this)live=null;if(!"error".equals(status)&&!"paused".equals(status))status="off";revoke();main.removeCallbacksAndMessages(null);if(island!=null){island.close();island=null;}super.onDestroy();}
 @Override public void onTaskRemoved(Intent root){finish("off");super.onTaskRemoved(root);}
 private void updateNotice(String s){try{getSystemService(NotificationManager.class).notify(NOTICE,notification(s));}catch(RuntimeException e){finish("error");}}
 private Notification notification(String line){
   Intent content="detected".equals(status)?getPackageManager().getLaunchIntentForPackage(getPackageName()):null;
   if(content==null)content=new Intent(this,WakeSetupActivity.class);content.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP);
   int immutable=PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT;
   return new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.ic_btn_speak_now).setContentTitle("Arrow wake microphone")
     .setContentText(line).setOngoing(true).setOnlyAlertOnce(true).setVisibility(Notification.VISIBILITY_PRIVATE)
     .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
     .setContentIntent(PendingIntent.getActivity(this,6421,content,immutable))
     .addAction(new Notification.Action.Builder(null,"Pause",PendingIntent.getService(this,6419,new Intent(this,WakeService.class).setAction(PAUSE),immutable)).build())
     .addAction(new Notification.Action.Builder(null,"Stop",PendingIntent.getService(this,6420,new Intent(this,WakeService.class).setAction(STOP),immutable)).build()).build();
 }
}
