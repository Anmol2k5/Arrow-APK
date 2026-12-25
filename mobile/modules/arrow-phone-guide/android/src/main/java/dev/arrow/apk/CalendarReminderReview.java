package dev.arrow.apk;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.CalendarContract;
import android.view.WindowManager;
import java.util.HashSet;
import java.util.function.Consumer;

/** User-reviewed ACTION_INSERT editor. Never touches ContentResolver or calendar account data.
 * https://developer.android.com/identity/providers/calendar-provider#intents */
final class CalendarReminderReview {
    private static final Handler main=new Handler(Looper.getMainLooper());
    private static Pending active;
    private static final class Destination {
        final ComponentName component;
        final int uid;
        final long update;
        Destination(ComponentName c,int u,long t){component=c;uid=u;update=t;}
        boolean same(Destination d){return d!=null && component.equals(d.component) && uid==d.uid && update==d.update;}
    }
    private static Intent editor(CalendarReminderPolicy.Draft d){
        return new Intent(Intent.ACTION_INSERT,CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE,d.title)
            .putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY,true)
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME,d.start)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME,d.end);
    }
    private static boolean ordinaryCalendar(String pkg){
        return "com.android.calendar".equals(pkg) || "com.google.android.calendar".equals(pkg) ||
            "com.samsung.android.calendar".equals(pkg);
    }
    private static Destination destination(Activity a,CalendarReminderPolicy.Draft d){
        try{
            PackageManager pm=a.getPackageManager();
            Intent intent=editor(d);
            HashSet<ComponentName> candidates=new HashSet<>();
            for(android.content.pm.ResolveInfo r:pm.queryIntentActivities(intent,PackageManager.MATCH_DEFAULT_ONLY)){
                android.content.pm.ActivityInfo i=r.activityInfo;
                if(i==null || i.applicationInfo==null || !ordinaryCalendar(i.packageName) ||
                    !i.exported || !i.enabled || !i.applicationInfo.enabled ||
                    (i.applicationInfo.flags&(ApplicationInfo.FLAG_SYSTEM|ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))==0 ||
                    (i.permission!=null&&!i.permission.isEmpty()&&a.checkSelfPermission(i.permission)!=PackageManager.PERMISSION_GRANTED))continue;
                candidates.add(new ComponentName(i.packageName,i.name));
            }
            // No fallback to browser, arbitrary app or ambiguous editor.
            ComponentName component=null;
            android.content.pm.ResolveInfo resolved=pm.resolveActivity(intent,PackageManager.MATCH_DEFAULT_ONLY);
            if(resolved!=null && resolved.activityInfo!=null){
                ComponentName preferred=new ComponentName(resolved.activityInfo.packageName,resolved.activityInfo.name);
                if(candidates.contains(preferred))component=preferred;
            }
            if(component==null && candidates.size()==1)component=candidates.iterator().next();
            if(component==null)return null;
            PackageInfo p=pm.getPackageInfo(component.getPackageName(),0);
            return p.applicationInfo==null?null:new Destination(component,p.applicationInfo.uid,p.lastUpdateTime);
        }catch(Exception unavailable){return null;}
    }
    private static boolean usable(Activity a){
        return !a.isFinishing() && !a.isDestroyed() &&
            a.getSystemService(android.app.KeyguardManager.class)!=null &&
            !a.getSystemService(android.app.KeyguardManager.class).isKeyguardLocked() &&
            a.getSystemService(android.os.PowerManager.class)!=null &&
            a.getSystemService(android.os.PowerManager.class).isInteractive();
    }
    private static final class Pending implements Application.ActivityLifecycleCallbacks {
        final Activity activity;
        final Consumer<String> done;
        final AgentMediaPolicy.ReviewedDecision review;
        AlertDialog dialog;
        final Runnable timeout=()->finish(this,"CANCELLED");
        Pending(Activity a,Consumer<String> cb){activity=a;done=cb;long now=SystemClock.elapsedRealtime();
            review=new AgentMediaPolicy.ReviewedDecision(1,ArrowIslandSessions.stopEpoch(),now,now+30_000);}
        public void onActivityCreated(Activity a,Bundle b){}
        public void onActivityStarted(Activity a){}
        public void onActivityResumed(Activity a){}
        public void onActivityPaused(Activity a){if(a==activity)finish(this,"CANCELLED");}
        public void onActivityStopped(Activity a){if(a==activity)finish(this,"CANCELLED");}
        public void onActivitySaveInstanceState(Activity a,Bundle b){}
        public void onActivityDestroyed(Activity a){if(a==activity)finish(this,"CANCELLED");}
    }
    private static void finish(Pending p,String status){
        if(active!=p)return;
        active=null;p.review.cancel();main.removeCallbacks(p.timeout);
        p.activity.getApplication().unregisterActivityLifecycleCallbacks(p);
        if(p.dialog!=null && p.dialog.isShowing())p.dialog.dismiss();
        p.done.accept(status);
    }
    static void cancel(){
        if(Looper.myLooper()!=Looper.getMainLooper()){main.post(CalendarReminderReview::cancel);return;}
        if(active!=null)finish(active,"CANCELLED");
    }
    static void review(Activity a,String title,String day,Consumer<String> done) {
        if(Looper.myLooper()!=Looper.getMainLooper() || active!=null || !usable(a) || !a.hasWindowFocus()){
            done.accept("BLOCKED");return;
        }
        CalendarReminderPolicy.Draft draft=CalendarReminderPolicy.draft(title,day);
        if(draft==null){done.accept("BLOCKED");return;}
        Destination first=destination(a,draft);
        if(first==null){done.accept("UNSUPPORTED");return;}
        Pending p=new Pending(a,done);active=p;
        a.getApplication().registerActivityLifecycleCallbacks(p);main.postDelayed(p.timeout,30_000);
        try{
            p.dialog=new AlertDialog.Builder(a).setTitle("Review Calendar event draft")
                .setMessage("Title: "+draft.title+"\nDate: "+draft.day+" (all day)\n\nDestination: "+first.component.getPackageName()+
                    "\nThe Calendar app receives this title and date. It may sync them with your selected account. Review the editor, choose an alert if desired, and save yourself. Arrow cannot confirm a saved event or alert.")
                .setNegativeButton("Cancel",(dialog,id)->finish(p,"CANCELLED"))
                .setPositiveButton("Open Calendar editor",(dialog,id)->{
                    Destination current=destination(a,draft);
                    boolean focused=p.dialog!=null && p.dialog==dialog && p.dialog.isShowing() &&
                        p.dialog.getWindow()!=null && p.dialog.getWindow().getDecorView().hasWindowFocus();
                    if(active!=p || !p.review.claim(1,ArrowIslandSessions.stopEpoch(),SystemClock.elapsedRealtime(),
                            focused && usable(a) && first.same(current))){finish(p,"BLOCKED");return;}
                    // Retire before launching so Activity pause cannot consume the same review
                    // or report success for an editor that never opened.
                    active=null;main.removeCallbacks(p.timeout);
                    a.getApplication().unregisterActivityLifecycleCallbacks(p);
                    String status;
                    try{a.startActivity(editor(draft).setComponent(first.component));status="EXECUTED_UNVERIFIED";}
                    catch(Exception unavailable){status="FAILED";}
                    p.done.accept(status);
                }).create();
            p.dialog.setOnDismissListener(dialog->finish(p,"CANCELLED"));
            p.dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            p.dialog.show();
            p.dialog.getButton(AlertDialog.BUTTON_POSITIVE).setFilterTouchesWhenObscured(true);
        }catch(Exception unavailable){finish(p,"FAILED");}
    }
}
