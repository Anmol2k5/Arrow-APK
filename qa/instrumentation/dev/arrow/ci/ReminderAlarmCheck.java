package dev.arrow.ci;

import android.app.UiAutomation;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

/** Instrumentation-only: exercises production controls and observes Android's own pending alarms. */
final class ReminderAlarmCheck {
    private static final String PERMISSION="android.permission.POST_NOTIFICATIONS";
    private static final String ACCEPTED="Android accepted the inexact reminder schedule. Notification delivery depends on system settings, Doze and battery policy.";
    static void run(ArrowRunner r, Context target) throws Exception {
        if(Build.VERSION.SDK_INT<33 || !("ranchu".equals(Build.HARDWARE)||"goldfish".equals(Build.HARDWARE)) ||
            !("com.arrowcompanion.apk".equals(target.getPackageName()))) throw new AssertionError("REMINDER_AVD_ONLY");
        // Android package visibility is intentionally narrow in the release
        // APK. Verify the synthetic fixture from this test-only shell instead.
        try (java.io.BufferedReader line=new java.io.BufferedReader(new java.io.InputStreamReader(new ParcelFileDescriptor.AutoCloseInputStream(r.getUiAutomation().executeShellCommand("pm path dev.arrow.catalog"))))) {
            String path=line.readLine();
            if(path==null||!path.startsWith("package:/data/app/")||!path.endsWith("/base.apk"))throw new AssertionError("REMINDER_TEST_CATALOG_REQUIRED");
        }
        if(target.checkSelfPermission(PERMISSION)==PackageManager.PERMISSION_GRANTED)throw new AssertionError("REMINDER_FRESH_INSTALL_REQUIRED");
        ZoneId zone=ZoneId.systemDefault();LocalDate day=LocalDate.now(zone).plusDays(2);
        long a=day.atTime(9,0).atZone(zone).toInstant().toEpochMilli(), b=day.atTime(15,30).atZone(zone).toInstant().toEpochMilli();
        expect(r,0);
        click(r,"Settings");click(r,"Open local privacy controls");click(r,"Allow local opt-ins");
        click(r,"Enable saved preferences");click(r,"Enable local organizer");click(r,"reminder");
        r.setFixtureText("Organizer title","Arrow QA local reminder");r.setFixtureText("Reminder date",day.toString());
        click(r,"Review organizer item"); click(r,"Confirm organizer change");see(r,"No local alert scheduled.");
        click(r,"Enable reminder notifications");grantNotification(r.getUiAutomation(),target);
        r.setFixtureText("Reminder alert time","09:00");click(r,"Review local alert");see(r,"Confirm local alert");expect(r,0);
        click(r,"Confirm local alert");see(r,ACCEPTED);scheduled(r);expect(r,a);
        r.setFixtureText("Reminder alert time","15:30");click(r,"Review changed alert");see(r,"Confirm local alert");expect(r,a);
        click(r,"Confirm local alert");see(r,ACCEPTED);scheduled(r);expect(r,b);
        click(r,"Review alert cancellation");see(r,"Confirm local alert");click(r,"Cancel alert review");expect(r,b);
        click(r,"Review alert cancellation");click(r,"Confirm local alert");see(r,"Reminder alert cancelled.");see(r,"No local alert scheduled.");expect(r,0);

        // Evaluate the independent elapsed-realtime timer even with wall-clock reminders gone.
        // Choose 90 minutes (> fixture timeout) and cancel before leaving the isolated AVD.
        click(r,"Local timer");see(r,"No active timer.");r.setFixtureText("Timer duration","90");
        click(r,"Review timer");see(r,"Confirm timer review");expect(r,0,true);
        long end=SystemClock.elapsedRealtime()+90*60000L;click(r,"Confirm timer review");
        see(r,"Android accepted the timer. Background delivery may be delayed.");expect(r,end,true);
        click(r,"Review timer cancellation");see(r,"Confirm timer review");expect(r,end,true);
        click(r,"Confirm timer review");see(r,"Timer cancelled.");see(r,"No active timer.");expect(r,0,true);
    }
    private static void scheduled(ArrowRunner r){
        see(r,"Review alert cancellation");
        long end=SystemClock.elapsedRealtime()+3000;
        do{AccessibilityNodeInfo n=r.getUiAutomation().getRootInActiveWindow();if(n!=null&&"com.arrowcompanion.apk".contentEquals(String.valueOf(n.getPackageName()))&&scheduled(n,0))return;SystemClock.sleep(100);}while(SystemClock.elapsedRealtime()<end);
        throw new AssertionError("REMINDER_DISPLAY_STATUS_MISSING");
    }
    private static boolean scheduled(AccessibilityNodeInfo n,int d){
        if(n==null||d>45)return false;
        if(String.valueOf(n.getText()).startsWith("Scheduled (inexact): ")||String.valueOf(n.getContentDescription()).startsWith("Scheduled (inexact): "))return true;
        for(int i=0;i<n.getChildCount();i++)if(scheduled(n.getChild(i),d+1))return true;return false;
    }
    private static void see(ArrowRunner r,String label){r.awaitVisible(label,false,true);}
    private static void click(ArrowRunner r,String label){r.awaitVisible(label,true,true);}
    private static void grantNotification(UiAutomation ui,Context target){
        long end=SystemClock.elapsedRealtime()+12000; boolean clicked=false;
        while(SystemClock.elapsedRealtime()<end){
            if(target.checkSelfPermission(PERMISSION)==PackageManager.PERMISSION_GRANTED && clicked)return;
            AccessibilityNodeInfo n=ui.getRootInActiveWindow();
            String pkg=n==null?"":String.valueOf(n.getPackageName());
            if(!clicked && ("com.android.permissioncontroller".equals(pkg)||"com.google.android.permissioncontroller".equals(pkg))){
                List<AccessibilityNodeInfo> nodes=n.findAccessibilityNodeInfosByText("Allow");
                for(AccessibilityNodeInfo button:nodes){
                    if((pkg+":id/permission_allow_button").equals(button.getViewIdResourceName()) ||
                         ("Allow".contentEquals(String.valueOf(button.getText())) && "android.widget.Button".contentEquals(String.valueOf(button.getClassName())))){
                        if(button.isVisibleToUser()&&button.isClickable()&&button.isEnabled())clicked=button.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                        if(clicked)break;
                    }
                }
            }
            SystemClock.sleep(120);
        }
        throw new AssertionError("REMINDER_SYSTEM_PERMISSION_NOT_GRANTED");
    }
    private static void expect(ArrowRunner r,long expected) throws Exception{expect(r,expected,false);}
    private static void expect(ArrowRunner r,long expected,boolean timer) throws Exception{
        long end=SystemClock.elapsedRealtime()+8000;
        do{
            // Never persist, print, or return the dump. Source is Android's service,
            // not Arrow's own database, a pending-intent token or a status label.
            try(InputStream in=new ParcelFileDescriptor.AutoCloseInputStream(r.getUiAutomation().executeShellCommand("dumpsys alarm --proto"))){
                ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buf=new byte[8192];int n;
                while((n=in.read(buf))>=0){if(out.size()+n>ReminderAlarmDump.LIMIT)throw new AssertionError("REMINDER_DUMP_LIMIT");out.write(buf,0,n);}
                if(ReminderAlarmDump.matches(out.toByteArray(),expected,System.currentTimeMillis(),timer))return;
            }
            SystemClock.sleep(200);
        }while(SystemClock.elapsedRealtime()<end);
        throw new AssertionError("REMINDER_OS_ALARM_MISMATCH");
    }
}
