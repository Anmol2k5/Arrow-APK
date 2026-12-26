package dev.arrow.apk;

import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.*;

/** App-private bridge between Expo's drawing library and visible, explicitly enabled Buddy.
 * Never starts a service, reads a title, uses accessibility overlay APIs, or injects a touch. */
public final class BuddyScenePip {
    public interface Presenter { void launch(Context fromTap,long token); void close(); default boolean interactive(){return false;} }
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final BuddyPipTicket lease=new BuddyPipTicket();
    private static Presenter presenter;
    private static final Runnable stop=()->{if(Looper.myLooper()==Looper.getMainLooper())clear();else main.post(BuddyScenePip::clear);};
    private static long now(){return SystemClock.elapsedRealtime();}
    private static boolean permitted(Context c){
        PowerManager power=c==null?null:c.getSystemService(PowerManager.class);
        return c!=null && power!=null && Build.VERSION.SDK_INT>=34 && Looper.myLooper()==Looper.getMainLooper()
            && !WakeService.locked(c)&&ArrowShortcutOverlayService.allowed(c)&&WakeService.videoTopicsEnabled()
            && PhoneAgentService.buddyConnected()&&power.isInteractive();
    }
    public static boolean available(Activity a){
        return availableInteractive(a) && a.getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE);
    }
    public static boolean availableInteractive(Activity a){
        return a!=null&&!a.isFinishing()&&!a.isDestroyed()&&a.hasWindowFocus()&&permitted(a)&&PhoneAgentService.canCheckYouTube();
    }
    public static boolean stage(Activity a, Presenter p) {
        if(p==null || !(p.interactive()?availableInteractive(a):available(a)))return false;
        clear();lease.stage(now());presenter=p;
        ArrowIslandSessions.addStopListener(stop);
        main.postDelayed(stop,45000);
        return true;
    }
    static boolean ready(){return presenter!=null&&lease.ready(now());}
    static boolean launchFromBuddy(Context c){
        if(!ready()||!permitted(c)||!PhoneAgentService.canCheckYouTube()){clear();return false;}
        int window=PhoneAgentService.buddyPipWatchWindow(-1);
        if(!lease.launch(now(),window))return false;
        main.removeCallbacks(stop);main.postDelayed(stop,45000);
        try{presenter.launch(c,lease.id());return true;}catch(RuntimeException failure){clear();return false;}
    }
    /** Blank Activity startup may proceed; this gate is NOT permission to display scene contents. */
    public static boolean admitted(Activity a,long token){return permitted(a)&&lease.current(token,now());}
    public static boolean valid(Activity a,long token){
        if(!admitted(a,token))return false;
        if(lease.isExpanded())return a.hasWindowFocus()&&!a.isInPictureInPictureMode();
        // Use OUR decor node ID. Never query another app’s PiP root/title to discover its identity.
        android.view.View decor=a.getWindow().getDecorView();
        if(!decor.isAttachedToWindow())return false;
        android.view.accessibility.AccessibilityNodeInfo node=decor.createAccessibilityNodeInfo();
        if(node==null)return false;
        int ourWindow=node.getWindowId();node.recycle();
        return ourWindow>=0 && lease.target(token,now(),PhoneAgentService.buddyPipWatchWindow(ourWindow));
    }
    /** The staged compact window has no right to switch foreground apps or survive a changed form. */
    public static boolean validInteractive(Context c,long token){
        return presenter!=null && presenter.interactive() && permitted(c) && lease.current(token,now())
            && PhoneAgentService.canCheckYouTube() && lease.target(token,now(),PhoneAgentService.buddyPipWatchWindow(-1));
    }
    public static boolean expand(Activity a,long token){
        return permitted(a)&&!a.isInPictureInPictureMode()&&a.hasWindowFocus()&&lease.expand(token,now());
    }
    public static void stop(long token){if(token!=0 && lease.id()==token)clear();}
    public static void cancel(Presenter owner){if(owner!=null && presenter==owner)clear();}
    public static void clear(){
        main.removeCallbacks(stop);ArrowIslandSessions.removeStopListener(stop);
        lease.clear(); Presenter old=presenter;presenter=null;if(old!=null)old.close();
    }
    private BuddyScenePip(){}
}
