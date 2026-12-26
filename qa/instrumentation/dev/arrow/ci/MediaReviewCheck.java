package dev.arrow.ci;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.*;
import android.database.Cursor;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.TextView;
import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Emulator-only: test production UI and its MediaStore writer with a synthetic picked file.
 * The picker result is synthetic. No physical camera or third-party sharing is exercised. */
final class MediaReviewCheck {
    private static final String PKG="com.arrowcompanion.apk", ACT="dev.arrow.apk.AgentMediaActivity";
    private static final int COLOR=Color.rgb(40,140,190);
    private static final Uri COLLECTION=MediaStore.Images.Media.EXTERNAL_CONTENT_URI;

    static void run(Instrumentation inst, Context app) throws Exception {
        if (!PKG.equals(app.getPackageName()) || Build.VERSION.SDK_INT<33)
            throw new AssertionError("Requires Arrow in the API 33+ synthetic AVD");
        final ContentResolver resolver=app.getContentResolver();
        final long start=System.currentTimeMillis();
        Activity screen=null;
        Uri source=null, output=null;
        Instrumentation.ActivityMonitor monitor=null;
        try {
            // An explicit capture request must stop at the confirmation screen without a camera intent.
            screen=open(inst,"capture");
            awaitText(inst,screen,"To take a photo,",false);
            close(inst,screen); screen=null;
            screen=open(inst,"pick");
            awaitText(inst,screen,"To select a photo,",false);
            IntentFilter filter=new IntentFilter(MediaStore.ACTION_PICK_IMAGES);
            filter.addDataType("image/*");
            monitor=inst.addMonitor(filter,new Instrumentation.ActivityResult(Activity.RESULT_CANCELED,null),true);
            tap(inst,screen,"Choose one photo");
            awaitText(inst,screen,"Canceled or expired.",false);
            if(monitor.getHits()!=1)throw new AssertionError("Picker was not requested exactly once");
            inst.removeMonitor(monitor);monitor=null;

            ContentValues cv=new ContentValues();
            cv.put(MediaStore.Images.Media.DISPLAY_NAME,"Arrow-synthetic-"+UUID.randomUUID()+".jpg");
            cv.put(MediaStore.Images.Media.RELATIVE_PATH,"Pictures/ArrowFixture/");
            cv.put(MediaStore.Images.Media.MIME_TYPE,"image/jpeg");
            cv.put(MediaStore.Images.Media.IS_PENDING,1);
            source=resolver.insert(COLLECTION,cv);
            if(source==null)throw new AssertionError("Missing synthetic source");
            Bitmap fixture=Bitmap.createBitmap(86,54,Bitmap.Config.ARGB_8888);
            try(OutputStream out=resolver.openOutputStream(source)){
                fixture.eraseColor(COLOR);
                if(out==null || !fixture.compress(Bitmap.CompressFormat.JPEG,95,out))throw new AssertionError("Fixture encode");
            } finally {fixture.recycle();}
            cv.clear();cv.put(MediaStore.Images.Media.IS_PENDING,0);
            if(resolver.update(source,cv,null,null)!=1)throw new AssertionError("Fixture publication");
            monitor=inst.addMonitor(filter,new Instrumentation.ActivityResult(Activity.RESULT_OK,new Intent().setData(source)),true);
            tap(inst,screen,"Choose one photo");
            awaitText(inst,screen,"Review this 86 × 54 JPEG.",false);
            if(monitor.getHits()!=1)throw new AssertionError("Unexpected repeated picker");
            inst.removeMonitor(monitor);monitor=null;

            tap(inst,screen,"Save a copy");
            clickDialog(inst,"Cancel");
            awaitText(inst,screen,"Review this 86 × 54 JPEG.",false);
            if(createdSince(resolver,start)!=null)throw new AssertionError("Cancel saved a copy");
            // Real global native Stop, while a visible synthetic Save review is open.
            // No fixture-only production action, no camera, no real media.
            tap(inst,screen,"Save a copy");
            AccessibilityNodeInfo obsolete=awaitDialogButton(inst,"Save JPEG");
            Activity beforeStop=screen;
            clickDialog(inst,"Stop Arrow");
            inst.waitForIdleSync();
            if(!beforeStop.isFinishing() && !beforeStop.isDestroyed())throw new AssertionError("Media review stayed active after Stop");
            // Replaying the now-obsolete accessibility handle never saves a copy.
            try{obsolete.performAction(AccessibilityNodeInfo.ACTION_CLICK);}catch(IllegalStateException gone){/* closed window */}
            if(createdSince(resolver,start)!=null)throw new AssertionError("Stale Save after Stop published a copy");
            screen=null;
            screen=open(inst,"pick");
            monitor=inst.addMonitor(filter,new Instrumentation.ActivityResult(Activity.RESULT_OK,new Intent().setData(source)),true);
            tap(inst,screen,"Choose one photo");
            awaitText(inst,screen,"Review this 86 × 54 JPEG.",false);
            if(monitor.getHits()!=1)throw new AssertionError("Fresh picker not requested once");
            inst.removeMonitor(monitor);monitor=null;
            tap(inst,screen,"Save a copy");
            clickDialog(inst,"Save JPEG");
            awaitText(inst,screen,"Verified and saved in Pictures/Arrow.",true);
            output=createdSince(resolver,start);
            if(output==null)throw new AssertionError("No published review file");
            try(InputStream in=resolver.openInputStream(output)){
                Bitmap b=BitmapFactory.decodeStream(in);
                if(b==null)throw new AssertionError("Saved file did not decode");
                try{
                    if(b.getWidth()!=86 || b.getHeight()!=54)throw new AssertionError("Saved dimensions");
                    int c=b.getPixel(40,20);
                    if(Math.abs(Color.red(c)-Color.red(COLOR))>6 || Math.abs(Color.green(c)-Color.green(COLOR))>6 ||
                      Math.abs(Color.blue(c)-Color.blue(COLOR))>6)throw new AssertionError("Saved pixels");
                }finally{b.recycle();}
            }
        }finally{
            if(monitor!=null)inst.removeMonitor(monitor);
            if(screen!=null)close(inst,screen);
            if(source!=null)resolver.delete(source,null,null);
            if(output!=null)resolver.delete(output,null,null);
        }
    }

    /** Real Camera2 via AVD's synthetic front and rear lenses. No physical host webcam is used. */
    static void runFrontCamera(Instrumentation inst, Context app) throws Exception {
        if (!PKG.equals(app.getPackageName()) || Build.VERSION.SDK_INT<33 ||
            app.checkSelfPermission(android.Manifest.permission.CAMERA)!=android.content.pm.PackageManager.PERMISSION_DENIED)
            throw new AssertionError("Camera scenario must begin with no grant on the disposable AVD");
        final ContentResolver resolver=app.getContentResolver();
        final long start=System.currentTimeMillis();
        Activity review=null, lens=null;
        Uri output=null;
        Instrumentation.ActivityMonitor launches=null;
        String cls="dev.arrow.apk.ArrowFrontCameraActivity";
        try {
            launches=inst.addMonitor(cls,null,false);
            review=open(inst,"front-camera");
            awaitText(inst,review,"To use the front lens,",false);
            if(launches.getHits()!=0 || createdSince(resolver,start)!=null)
                throw new AssertionError("The media hint opened the camera or created a copy");
            tap(inst,review,"Open front camera");
            grantUsingAndroidDialog(inst);
            awaitText(inst,review,"Camera permission granted.",false);
            if(launches.getHits()!=0)
                throw new AssertionError("The permission grant opened the camera without a new tap");
            lens=openFront(inst,review,launches);
            launches=null;
            tap(inst,lens,"Switch to rear camera");
            awaitText(inst,lens,"Rear camera is live.",false);
            tap(inst,lens,"Switch to front camera");
            awaitText(inst,lens,"Front camera is live.",false);
            tap(inst,lens,"Cancel camera");lens=null;
            awaitText(inst,review,"Front camera canceled;",false);
            if(createdSince(resolver,start)!=null)
                throw new AssertionError("Lens switching or cancel published an image");
            launches=inst.addMonitor(cls,null,false);
            tap(inst,review,"Open rear camera");
            lens=inst.waitForMonitorWithTimeout(launches,17000);
            launches=null;
            if(lens==null)throw new AssertionError("Rear camera Activity did not open");
            awaitText(inst,lens,"Rear camera is live.",false);
            tap(inst,lens,"Take photo");
            awaitText(inst,review,"Review this ",false);
            lens=null;
            tap(inst,review,"Discard preview");
            awaitText(inst,review,"Preview removed.",false);
            if(createdSince(resolver,start)!=null)
                throw new AssertionError("Unpublished rear preview left a public image");
            launches=inst.addMonitor(cls,null,false);
            lens=openFront(inst,review,launches);
            launches=null;
            if(createdSince(resolver,start)!=null)
                throw new AssertionError("Preview published an image without the shutter");
            tap(inst,lens,"Take photo");
            awaitText(inst,review,"Review this ",false);
            lens=null;
            if(createdSince(resolver,start)!=null)
                throw new AssertionError("The shutter published an image without review");
            tap(inst,review,"Save a copy");
            clickDialog(inst,"Save JPEG");
            awaitText(inst,review,"Verified and saved in Pictures/Arrow.",true);
            output=createdSince(resolver,start);
            if(output==null) throw new AssertionError("No published camera JPEG");
            try(InputStream input=resolver.openInputStream(output)){
                Bitmap decoded=BitmapFactory.decodeStream(input);
                if(decoded==null) throw new AssertionError("The actual camera JPEG did not decode");
                try {
                    if(decoded.getWidth()<160 || decoded.getHeight()<160 ||
                        decoded.getWidth()>2048 || decoded.getHeight()>2048)
                        throw new AssertionError("Camera JPEG dimensions outside production bounds");
                } finally { decoded.recycle(); }
            }
        } finally {
            if(launches!=null)inst.removeMonitor(launches);
            if(lens!=null)close(inst,lens);
            if(review!=null)close(inst,review);
            if(output==null)output=createdSince(resolver,start);
            if(output!=null)resolver.delete(output,null,null);
        }
        // Grant revocation kills the instrumentation target on Android. The
        // CI shell clears/revokes it after this independent run returns.
    }

    private static Activity openFront(Instrumentation inst,Activity review,Instrumentation.ActivityMonitor m) {
        tap(inst,review,"Open front camera");
        Activity activity=inst.waitForMonitorWithTimeout(m,17000);
        if(activity==null) throw new AssertionError("Front camera Activity did not open");
        awaitText(inst,activity,"Front camera is live.",false);
        return activity;
    }

    private static void grantUsingAndroidDialog(Instrumentation i) {
        long end=SystemClock.elapsedRealtime()+12000;
        while(SystemClock.elapsedRealtime()<end){
            AccessibilityNodeInfo root=i.getUiAutomation().getRootInActiveWindow();
            if(root!=null){
                String pkg=String.valueOf(root.getPackageName());
                if("com.google.android.permissioncontroller".equals(pkg) || "com.android.permissioncontroller".equals(pkg)){
                    for(AccessibilityNodeInfo n:root.findAccessibilityNodeInfosByText("While using the app")){
                        if(n.isVisibleToUser() && n.isEnabled() &&
                            "While using the app".equalsIgnoreCase(String.valueOf(n.getText())) &&
                            n.performAction(AccessibilityNodeInfo.ACTION_CLICK))return;
                    }
                }
            }
            SystemClock.sleep(100);
        }
        throw new AssertionError("Android did not offer the expected camera permission dialog");
    }

    private static Uri createdSince(ContentResolver r,long start) {
        // Only this app's test-window rows in Pictures/Arrow on the disposable AVD.
        String where=MediaStore.Images.Media.RELATIVE_PATH+"=? AND "+MediaStore.Images.Media.MIME_TYPE+"=? AND "+
                MediaStore.Images.Media.OWNER_PACKAGE_NAME+"=? AND "+MediaStore.Images.Media.IS_PENDING+"=?";
        try(Cursor c=r.query(COLLECTION,new String[]{"_id","_display_name"},where,
                new String[]{"Pictures/Arrow/","image/jpeg",PKG,"0"},null)){
            if(c==null)throw new AssertionError("MediaStore query unavailable");
            Uri match=null;
            while(c.moveToNext()){
                String name=c.getString(1);
                if(name==null || !name.matches("Arrow-[0-9]+[.]jpg"))continue;
                long at=Long.parseLong(name.substring(6,name.length()-4));
                if(at<start || at>System.currentTimeMillis())continue;
                if(match!=null)throw new AssertionError("Unexpected duplicate save");
                match=ContentUris.withAppendedId(COLLECTION,c.getLong(0));
            }
            return match;
        }
    }
    private static Activity open(Instrumentation inst,String entry) {
        Activity result=inst.startActivitySync(new Intent().setClassName(PKG,ACT)
            .putExtra("photo-entry",entry).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        if(result==null)throw new AssertionError("Media entry missing");
        return result;
    }
    private static void close(Instrumentation i,Activity a){i.runOnMainSync(new Runnable(){public void run(){a.finish();}});i.waitForIdleSync();}
    private static View lookup(View v,String text,boolean exact) {
        if(v instanceof TextView && v.isShown()){
            String t=((TextView)v).getText().toString();
            if(exact?t.equals(text):t.startsWith(text))return v;
        }
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;
            for(int n=0;n<g.getChildCount();n++){View child=lookup(g.getChildAt(n),text,exact);if(child!=null)return child;}}
        return null;
    }
    private static void awaitText(Instrumentation i,Activity a,String text,boolean exact){
        long end=SystemClock.elapsedRealtime()+15000;
        while(SystemClock.elapsedRealtime()<end){
            AtomicBoolean ok=new AtomicBoolean();
            i.runOnMainSync(new Runnable(){public void run(){ok.set(a.hasWindowFocus() && lookup(a.getWindow().getDecorView(),text,exact)!=null);}});
            if(ok.get())return;
            SystemClock.sleep(100);
        }
        throw new AssertionError("Photo review status did not appear: "+text);
    }
    private static void tap(Instrumentation i,Activity a,String label){
        awaitText(i,a,label,true);
        i.runOnMainSync(new Runnable(){public void run(){
            View view=lookup(a.getWindow().getDecorView(),label,true);
            if(!(view instanceof Button)||!view.isEnabled()||!view.performClick())throw new AssertionError("Media button: "+label);
        }});
    }
    private static AccessibilityNodeInfo awaitDialogButton(Instrumentation i,String text) {
        long end=SystemClock.elapsedRealtime()+12000;
        while(SystemClock.elapsedRealtime()<end){
            AccessibilityNodeInfo root=i.getUiAutomation().getRootInActiveWindow();
            if(root!=null && PKG.contentEquals(String.valueOf(root.getPackageName()))) {
                for(AccessibilityNodeInfo n:root.findAccessibilityNodeInfosByText(text))
                    if(n.isVisibleToUser() && n.isEnabled() && text.equals(String.valueOf(n.getText())))return n;
            }
            SystemClock.sleep(120);
        }
        throw new AssertionError("Media confirmation unavailable: "+text);
    }
    private static void clickDialog(Instrumentation i,String text) {
        long end=SystemClock.elapsedRealtime()+12000;
        while(SystemClock.elapsedRealtime()<end){
            AccessibilityNodeInfo root=i.getUiAutomation().getRootInActiveWindow();
            if(root!=null && PKG.contentEquals(String.valueOf(root.getPackageName()))){
                for(AccessibilityNodeInfo n: root.findAccessibilityNodeInfosByText(text))
                    if(n.isVisibleToUser() && n.isEnabled() && text.equalsIgnoreCase(String.valueOf(n.getText()))
                     && n.performAction(AccessibilityNodeInfo.ACTION_CLICK))return;
            }
            SystemClock.sleep(120);
        }
        throw new AssertionError("Photo confirmation missing: "+text);
    }
}
