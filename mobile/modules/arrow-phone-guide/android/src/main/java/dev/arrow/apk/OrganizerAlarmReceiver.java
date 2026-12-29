package dev.arrow.apk;

import android.Manifest;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.AtomicFile;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Private, explicit local alarm receiver. No note text, screen content, or network access. */
public final class OrganizerAlarmReceiver extends BroadcastReceiver {
    private static final String ACTION = "dev.arrow.apk.ORGANIZER_ALARM";
    private static final String CHANNEL = "arrow_local_reminders";
    private static final int NOTIFICATION_ID = 6081;
    private static final int MAX_RECORDS = 7; // six organizer reminders plus a single explicit timer
    private static final String TIMER="timer";
    private static final Handler timerHandler=new Handler(Looper.getMainLooper());
    private static Runnable foregroundTimer;
    private static String foregroundTimerToken;
    private static boolean lookupId(String id){return TIMER.equals(id)||ReminderSchedulePolicy.validId(id);}
    private static int boot(Context c){return Settings.Global.getInt(c.getContentResolver(),"boot_count",-1);}
    static final class Entry {
        final String id, token, zone, repeat;
        final long anchor, at, elapsedEnd; final int boot;
        boolean timer(){return TIMER.equals(id);}
        Entry(String id, String token, long anchor, long at, String zone, String repeat) {this(id,token,anchor,at,zone,repeat,0,-1);}
        Entry(String id, String token, long anchor, long at, String zone, String repeat,long elapsedEnd,int boot) {
            if (!lookupId(id) || token == null || !token.matches("[0-9a-f-]{36}") ||
                anchor <= 0 || at < anchor || !ReminderSchedulePolicy.validRepeat(repeat) || zone == null || zone.length() > 80)
                throw new IllegalArgumentException("Invalid reminder schedule.");
            java.time.ZoneId.of(zone);
            if(TIMER.equals(id)?(elapsedEnd<=0||boot<0||!"once".equals(repeat)):(elapsedEnd!=0||boot!=-1))throw new IllegalArgumentException("Invalid timer record.");
            this.id=id;this.token=token;this.anchor=anchor;this.at=at;this.zone=zone;this.repeat=repeat;this.elapsedEnd=elapsedEnd;this.boot=boot;
        }
        JSONObject json() throws Exception {
            JSONObject row=new JSONObject().put("id",id).put("token",token).put("anchor",anchor).put("at",at).put("zone",zone).put("repeat",repeat);return timer()?row.put("elapsedEnd",elapsedEnd).put("boot",boot):row;
        }
        static Entry from(JSONObject x) throws Exception {
            boolean timer=TIMER.equals(x.getString("id"));if(x.length()!=(timer?8:6))throw new IllegalArgumentException("Invalid reminder record.");
            return new Entry(x.getString("id"),x.getString("token"),x.getLong("anchor"),x.getLong("at"),x.getString("zone"),x.getString("repeat"),timer?x.getLong("elapsedEnd"):0,timer?x.getInt("boot"):-1);
        }
        Map<String,Object> summary(Context c,boolean handlePresent) {
            Map<String,Object> out=new LinkedHashMap<>();out.put("id",id);out.put("token",token);out.put("at",(double)at);out.put("zone",zone);out.put("repeat",repeat);out.put("handlePresent",handlePresent);if(!timer())out.put("anchorAt",(double)anchor);if(timer())out.put("remainingMs",(double)ReminderSchedulePolicy.timerRemaining(elapsedEnd,SystemClock.elapsedRealtime(),boot,boot(c)));return out;
        }
    }
    private static AtomicFile storage(Context c){return new AtomicFile(new File(c.getNoBackupFilesDir(),"arrow-organizer-alarms-v1.json"));}
    private static Map<String,Entry> read(Context c) throws Exception {
        Map<String,Entry> out=new LinkedHashMap<>(); AtomicFile f=storage(c);
        byte[] raw;try{raw=f.readFully();}catch(java.io.FileNotFoundException absent){return out;}if(raw.length>8192)throw new IllegalStateException("Invalid reminder records.");
        JSONArray rows=new JSONArray(new String(raw,StandardCharsets.UTF_8));if(rows.length()>MAX_RECORDS)throw new IllegalStateException("Too many reminders.");
        for(int i=0;i<rows.length();i++){Entry e=Entry.from(rows.getJSONObject(i));if(out.put(e.id,e)!=null)throw new IllegalStateException("Duplicate reminder.");}
        return out;
    }
    private static void write(Context c,Map<String,Entry> entries) throws Exception {
        JSONArray rows=new JSONArray();for(Entry e:entries.values())rows.put(e.json());
        AtomicFile f=storage(c);FileOutputStream stream=f.startWrite();try{stream.write(rows.toString().getBytes(StandardCharsets.UTF_8));f.finishWrite(stream);}catch(Exception e){f.failWrite(stream);throw e;}
    }
    private static Intent intent(Context c,Entry e){
        return new Intent(c,OrganizerAlarmReceiver.class).setAction(ACTION).setData(new Uri.Builder().scheme("arrow-reminder").authority("local").appendPath(e.id).appendPath(e.token).build());
    }
    private static PendingIntent pending(Context c,Entry e,int flags){return PendingIntent.getBroadcast(c,0,intent(c,e),flags|PendingIntent.FLAG_IMMUTABLE);}
    private static AlarmManager alarms(Context c){return c.getSystemService(AlarmManager.class);}
    static boolean notificationsEnabled(Context c){
        NotificationManager m=c.getSystemService(NotificationManager.class);
        if(Build.VERSION.SDK_INT<26||m==null||!m.areNotificationsEnabled())return false;
        if(Build.VERSION.SDK_INT>=33&&c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return false;
        NotificationChannel channel=m.getNotificationChannel(CHANNEL);return channel==null||channel.getImportance()!=NotificationManager.IMPORTANCE_NONE;
    }
    private static void arm(Context c,Entry e){
        AlarmManager m=alarms(c);if(m==null)throw new IllegalStateException("Alarm service unavailable.");
        PendingIntent p=pending(c,e,PendingIntent.FLAG_UPDATE_CURRENT);
        // Inexact, user-reviewed reminder; no special exact-alarm privilege.
        m.setAndAllowWhileIdle(e.timer()?AlarmManager.ELAPSED_REALTIME_WAKEUP:AlarmManager.RTC_WAKEUP,e.timer()?e.elapsedEnd:e.at,p);
        if(e.timer()){
            if(foregroundTimer!=null)timerHandler.removeCallbacks(foregroundTimer);
            Context local=c.getApplicationContext();foregroundTimerToken=e.token;
            foregroundTimer=()->{try{delivered(local,intent(local,e));}catch(Exception ignored){}};
            timerHandler.postDelayed(foregroundTimer,Math.max(0,e.elapsedEnd-SystemClock.elapsedRealtime()));
        }
    }
    private static void disarm(Context c,Entry e){
        if(e.timer()&&e.token.equals(foregroundTimerToken)){timerHandler.removeCallbacks(foregroundTimer);foregroundTimer=null;foregroundTimerToken=null;}
        try{PendingIntent p=pending(c,e,PendingIntent.FLAG_NO_CREATE);if(p!=null){AlarmManager m=alarms(c);if(m!=null)m.cancel(p);p.cancel();}}catch(RuntimeException ignored){/* durable record already revoked */}
    }
    private static void dismiss(Context c,String id){NotificationManager m=c.getSystemService(NotificationManager.class);if(m!=null)m.cancel("arrow-reminder-"+id,NOTIFICATION_ID);}
    static synchronized Map<String,Object> status(Context c,String id) throws Exception {
        if(!lookupId(id))throw new IllegalArgumentException("Invalid reminder.");
        if(Build.VERSION.SDK_INT<26)return null;Entry e=read(c).get(id);if(e==null)return null;
        if(e.timer()){
            long remaining=ReminderSchedulePolicy.timerRemaining(e.elapsedEnd,SystemClock.elapsedRealtime(),e.boot,boot(c));
            if(remaining<0){cancel(c,TIMER,null);return null;}
            if(remaining==0){delivered(c,intent(c,e));return null;}
        }
        return e.summary(c,pending(c,e,PendingIntent.FLAG_NO_CREATE)!=null);
    }
    static synchronized Map<String,Object> schedule(Context c,String id,long at,String zone,String repeat,String expectedToken) throws Exception {
        if(Build.VERSION.SDK_INT<26||!notificationsEnabled(c))throw new IllegalStateException("Enable Arrow notification permission first.");
        if(!ReminderSchedulePolicy.validId(id)||!ReminderSchedulePolicy.validStart(System.currentTimeMillis(),at,zone,repeat))throw new IllegalArgumentException("Select a future time within one year.");
        Map<String,Entry> rows=read(c);Entry old=rows.get(id);
        if(!(old==null?expectedToken==null||expectedToken.isEmpty():old.token.equals(expectedToken)))throw new IllegalStateException("Reminder changed. Refresh and review again.");
        if(old==null&&rows.size()-(rows.containsKey(TIMER)?1:0)>=MAX_RECORDS-1)throw new IllegalStateException("Reminder limit reached.");
        Entry next=new Entry(id,UUID.randomUUID().toString(),at,at,zone,repeat);
        // Persist first; receiver never acts on a stale token, including a previous alarm replacing this one.
        rows.put(id,next);write(c,rows);
        try{arm(c,next);}catch(Exception e){if(old==null)rows.remove(id);else rows.put(id,old);write(c,rows);disarm(c,next);throw e;}
        if(old!=null)disarm(c,old);dismiss(c,id);return next.summary(c,pending(c,next,PendingIntent.FLAG_NO_CREATE)!=null);
    }
    static synchronized Map<String,Object> scheduleTimer(Context c,int seconds,String expectedToken) throws Exception {
        if(Build.VERSION.SDK_INT<26||!notificationsEnabled(c)||!ReminderSchedulePolicy.validTimerSeconds(seconds))throw new IllegalStateException("Review a timer from 1 to 7200 seconds and enable notifications.");
        int b=boot(c);if(b<0)throw new IllegalStateException("Device monotonic timer unavailable.");
        Map<String,Entry> rows=read(c);Entry old=rows.get(TIMER);
        if(!(old==null?expectedToken==null||expectedToken.isEmpty():old.token.equals(expectedToken)))throw new IllegalStateException("Timer changed. Refresh and review again.");
        long delta=seconds*1000L,at=System.currentTimeMillis()+delta,elapsed=SystemClock.elapsedRealtime()+delta;
        Entry next=new Entry(TIMER,UUID.randomUUID().toString(),at,at,"UTC","once",elapsed,b);
        rows.put(TIMER,next);write(c,rows);try{arm(c,next);}catch(Exception e){if(old==null)rows.remove(TIMER);else rows.put(TIMER,old);write(c,rows);disarm(c,next);throw e;}
        if(old!=null)disarm(c,old);dismiss(c,TIMER);return next.summary(c,pending(c,next,PendingIntent.FLAG_NO_CREATE)!=null);
    }
    static synchronized boolean cancel(Context c,String id,String expectedToken) throws Exception {
        if(!lookupId(id))throw new IllegalArgumentException("Invalid reminder.");
        if(Build.VERSION.SDK_INT<26)return true;
        Map<String,Entry> rows=read(c);Entry current=rows.get(id);
        if(expectedToken!=null&&(current==null?!expectedToken.isEmpty():!current.token.equals(expectedToken)))return false;
        if(current!=null){rows.remove(id);write(c,rows);disarm(c,current);}dismiss(c,id);return true;
    }
    static synchronized void cancelAll(Context c) throws Exception {
        if(Build.VERSION.SDK_INT<26)return;
        Map<String,Entry> rows;try{rows=read(c);}catch(Exception e){rows=new LinkedHashMap<>();}
        // Persist empty state even on corruption, so every old explicit receiver callback fails closed.
        write(c,new LinkedHashMap<>());for(Entry e:rows.values()){disarm(c,e);dismiss(c,e.id);}
        NotificationManager m=c.getSystemService(NotificationManager.class);if(m!=null)for(android.service.notification.StatusBarNotification n:m.getActiveNotifications())if(n.getId()==NOTIFICATION_ID&&n.getTag()!=null&&n.getTag().startsWith("arrow-reminder-"))m.cancel(n.getTag(),n.getId());
    }
    private static void post(Context c,Entry e){
        if(!notificationsEnabled(c))return;NotificationManager m=c.getSystemService(NotificationManager.class);if(m==null)return;
        m.createNotificationChannel(new NotificationChannel(CHANNEL,"Arrow local reminders",NotificationManager.IMPORTANCE_DEFAULT));
        Intent open=c.getPackageManager().getLaunchIntentForPackage(c.getPackageName());
        Notification.Builder b=new Notification.Builder(c,CHANNEL).setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(e.timer()?"Arrow timer finished":"Arrow reminder").setContentText(e.timer()?"Your reviewed timer elapsed.":"Open Arrow to review your local organizer.")
            .setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true).setOnlyAlertOnce(true);
        if(open!=null)b.setContentIntent(PendingIntent.getActivity(c,0,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE));
        m.notify("arrow-reminder-"+e.id,NOTIFICATION_ID,b.build());
    }
    private static void rescheduleOrRemove(Context c,Map<String,Entry> rows,Entry e,long now) throws Exception {
        long next=ReminderSchedulePolicy.next(e.anchor,now,e.zone,e.repeat);
        if(next<=now){rows.remove(e.id);write(c,rows);return;}
        Entry update=new Entry(e.id,UUID.randomUUID().toString(),e.anchor,next,e.zone,e.repeat);
        rows.put(e.id,update);write(c,rows);
        try{arm(c,update);}catch(Exception failure){rows.remove(e.id);write(c,rows);}
    }
    private static synchronized void delivered(Context c,Intent incoming) throws Exception {
        Uri data=incoming.getData();if(data==null||!"arrow-reminder".equals(data.getScheme())||!"local".equals(data.getAuthority())||data.getPathSegments().size()!=2)return;
        Map<String,Entry> rows=read(c);Entry e=rows.get(data.getPathSegments().get(0));
        if(e==null||!e.token.equals(data.getPathSegments().get(1)))return;
        long now=System.currentTimeMillis();
        if(e.timer()){
            long remaining=ReminderSchedulePolicy.timerRemaining(e.elapsedEnd,SystemClock.elapsedRealtime(),e.boot,boot(c));
            if(remaining<0){rows.remove(e.id);write(c,rows);disarm(c,e);return;}
            if(remaining>0){arm(c,e);return;}
            rows.remove(e.id);write(c,rows);disarm(c,e);post(c,e);return;
        }
        if(now<e.at){arm(c,e);return;}
        // Revoke this exact generation BEFORE posting/advancing. No duplicate notification from a replayed intent.
        rows.remove(e.id);write(c,rows);disarm(c,e);
        if(!"once".equals(e.repeat))rescheduleOrRemove(c,rows,e,now);
        if(now-e.at<=ReminderSchedulePolicy.MISSED_GRACE)post(c,e);
    }
    private static synchronized void restore(Context c) throws Exception {
        Map<String,Entry> rows=read(c);long now=System.currentTimeMillis();
        for(Entry e:new java.util.ArrayList<>(rows.values())){
            // A monotonic timer is not restarted across a reboot; dated reminders are restored.
            if(e.timer()&&e.boot!=boot(c)){rows.remove(e.id);write(c,rows);disarm(c,e);continue;}
            if(e.at>now){try{arm(c,e);}catch(Exception failure){rows.remove(e.id);write(c,rows);}}
            else if(now-e.at<=ReminderSchedulePolicy.MISSED_GRACE){try{arm(c,new Entry(e.id,e.token,e.anchor,e.at,e.zone,e.repeat));}catch(Exception failure){rows.remove(e.id);write(c,rows);}}
            else if(!"once".equals(e.repeat))rescheduleOrRemove(c,rows,e,now);
            else{rows.remove(e.id);write(c,rows);}
        }
    }
    @Override public void onReceive(Context c,Intent incoming){
        if(Build.VERSION.SDK_INT<26||incoming==null)return;
        try{if(ACTION.equals(incoming.getAction()))delivered(c,incoming);else if(Intent.ACTION_BOOT_COMPLETED.equals(incoming.getAction()))restore(c);}
        catch(Exception ignored){/* fail closed: no notification or sensitive data logging on corrupt/invalid state */}
    }
}
