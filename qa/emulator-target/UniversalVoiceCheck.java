package dev.arrow.apk;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.net.Uri;
import android.os.SystemClock;

/** x86 only: exactly one public synthetic transcript after recognition, never starts the mic. */
public final class UniversalVoiceCheck {
    public static void open(Activity home) {
        String route=BuddyScene.parse("Ek 3D aeroplane banao");
        if(!"make|airplane".equals(route))throw new AssertionError("U3D_BUDDY_ROUTE");
        Intent own=home.getPackageManager().getLaunchIntentForPackage(home.getPackageName());
        ComponentName c=own==null?null:own.getComponent();
        if(c==null||!home.getPackageName().equals(c.getPackageName()))throw new AssertionError("U3D_BUDDY_DESTINATION");
        BuddyScene.offer(route,SystemClock.elapsedRealtime());
        home.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("arrow://buddy/3d"))
            .setComponent(c).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP));
    }
    private UniversalVoiceCheck(){}
}
