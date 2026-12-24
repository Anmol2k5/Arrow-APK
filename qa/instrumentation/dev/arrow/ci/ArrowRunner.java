package dev.arrow.ci;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;

/** Operates ONLY on an ephemeral synthetic test AVD. No network, screenshots or raw tree logs. */
public final class ArrowRunner extends Instrumentation {
    private static final String APP = "com.arrowcompanion.apk";

    private boolean frontCameraOnly, universalOnly, overlay;
    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        overlay=arguments!=null && "overlay".equals(arguments.getString("profile"));
        frontCameraOnly=arguments!=null && "true".equals(arguments.getString("frontCameraOnly"));
        universalOnly=arguments!=null && "true".equals(arguments.getString("universalOnly"));
        start();
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        String stage = "START";
        try {
            Context target = getTargetContext();
            if (!APP.equals(target.getPackageName())) throw new AssertionError("Wrong target package");
            if (frontCameraOnly) {
                stage = "FRONT_CAMERA";
                assertNeverGranted(target, "android.permission.CAMERA");
                MediaReviewCheck.runFrontCamera(this,target);
                result.putString("arrow_result","PASS: real emulated front camera");
                finish(Activity.RESULT_OK,result);
                return;
            }
            Intent launch = target.getPackageManager().getLaunchIntentForPackage(APP);
            if (launch == null) throw new AssertionError("Missing launcher");
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            Activity homeActivity=startActivitySync(launch);
            awaitVisible("Home", false);
            if(universalOnly) {
                stage = "UNIVERSAL_RENDER";
                try {
                    Bundle evidence=(Bundle)target.getClassLoader().loadClass("dev.arrow.apk.drawing.UniversalRenderCheck")
                        .getMethod("run", Instrumentation.class, Activity.class).invoke(null,this,homeActivity);
                    result.putAll(evidence);
                } catch(java.lang.reflect.InvocationTargetException failure) {
                    throw failure.getCause();
                }
                if(overlay) {
                    stage="UNIVERSAL_BUDDY";
                    Class<?> probe=target.getClassLoader().loadClass("dev.arrow.apk.UniversalVoiceCheck");
                    try { probe.getMethod("open",Activity.class).invoke(null,homeActivity); }
                    catch(java.lang.reflect.InvocationTargetException failure){throw failure.getCause();}
                    awaitVisible("Passenger aeroplane",false,true);
                    awaitVisible("Hardware 3D",false,true);
                    try{
                        String png=(String)target.getClassLoader().loadClass("dev.arrow.apk.drawing.UniversalRenderCheck")
                            .getMethod("showcasePng",Instrumentation.class,Activity.class).invoke(null,this,homeActivity);
                        result.putString("arrow_showcase_png",png);
                    }catch(java.lang.reflect.InvocationTargetException failure){throw failure.getCause();}
                    awaitVisible("Close 3D",true,true);
                    assertNeverGranted(target,"android.permission.RECORD_AUDIO");
                    result.putString("arrow_buddy","PASS: synthetic transcript to production native scene; no microphone");
                }
                result.putString("arrow_result","PASS: actual Filament pixels, scene and playback updates, surface recreation");
                finish(Activity.RESULT_OK,result); return;
            }
            stage = "REVIEWED_LAUNCHER";
            DeviceAppToolsCheck.run(this,homeActivity);
            awaitVisible("Home", false);
            stage = "VOICE_HOME";
            awaitVisible("Voice", true);
            awaitVisible("Go to phone tasks", false);
            AccessibilityNodeInfo voiceRoot = getUiAutomation().getRootInActiveWindow();
            if (find(voiceRoot,"Chat",0)!=null || find(voiceRoot,"Message for Arrow",0)!=null)
                throw new AssertionError("Unexpected chat UI in voice mode");
            stage = "OFFLINE_SKILLS";
            awaitVisible("Skills", true);
            awaitVisible("Teaching whiteboard", false);
            awaitSkill("Offline Calculator");
            stage = "CANVAS_3D_OPEN";
            awaitVisible("Open Sketch Studio", true, true);
            awaitVisible("Canvas 3D", true, true);
            stage = "CANVAS_3D_PARTS";
            awaitVisible("Rocket", true, true);
            awaitVisible("Separate parts", true, true);
            awaitVisible("Assemble", true, true);
            awaitVisible("Inspect parts", true, true);
            awaitVisible("Hide 2 cone", true, true);
            awaitVisible("Show all", true, true);
            awaitVisible("Close parts", true, true);
            if (overlay) {
                // Verify account entry points offline. Never click Connect or transmit a prompt.
                stage = "CANVAS_3D_ACCOUNT";
                awaitVisible("Edit with AI", true, true);
                awaitVisible("Edit this model", false, true);
                awaitVisible("Connect ChatGPT", false, true);
                awaitVisible("Back to model", true, true);
                awaitVisible("Build with AI", true, true);
                awaitVisible("Build a 3D model", false, true);
                awaitVisible("Back to model", true, true);
            }
            stage = "CANVAS_3D_MODEL";
            awaitVisible("Gears", true, true);
            awaitVisible("Next step", true, true);
            awaitVisible("Spring", true, true);
            awaitVisible("The top plate compresses the spring. Watch the gaps between the six coils shrink and expand.", false, true);
            awaitVisible("Water", true, true);
            awaitVisible("Two hydrogen atoms flank the red oxygen atom at an angle of 104.5°.", false, true);
            stage = "CANVAS_3D_CAMERA";
            awaitVisible("Zoom in", true, true);
            awaitVisible("Rotate right", true, true);
            stage = "CANVAS_3D_MOTION";
            // React Native derives Android reduced motion from the transition scale.
            if (android.provider.Settings.Global.getFloat(target.getContentResolver(),
                    android.provider.Settings.Global.TRANSITION_ANIMATION_SCALE, 1f) == 0f) {
                AccessibilityNodeInfo root = getUiAutomation().getRootInActiveWindow();
                if (root == null || find(root,"Play",0,false)!=null || find(root,"Pause",0,false)!=null)
                    throw new AssertionError("Unexpected playback control under reduced motion");
            } else {
                awaitVisible("Play", true, true);
                awaitVisible("Pause", true, true);
            }
            stage = "CANVAS_3D_RETURN";
            awaitVisible("Back to sketch", true, true);
            awaitVisible("Blank sketch", false, true);
            stage = "OFFLINE_SKILLS";
            awaitVisible("Settings", true);
            awaitVisible("Appearance", false);
            stage = "EXPORTS";
            verifyExports(target);
            stage = "REVIEWED_MEDIA";
            MediaReviewCheck.run(this,target);
            awaitVisible("Skills", true);
            awaitVisible("Teaching whiteboard", false);
            stage = "LESSON_PLAYBACK";
            verifyPlayback();
            stage = "ICON_GUIDE";
            IconGuideCheck.verify(this,target);
            assertNeverGranted(target, "android.permission.CAMERA");
            assertNeverGranted(target, "android.permission.RECORD_AUDIO");
            stage = "REVIEWED_CATALOG";
            try {
                target.getClassLoader().loadClass("dev.arrow.apk.CatalogCheck")
                    .getMethod("run",Context.class,android.app.UiAutomation.class)
                    .invoke(null,target,getUiAutomation());
            } catch(java.lang.reflect.InvocationTargetException failure) {
                throw failure.getCause();
            }
            result.putString("arrow_result", "PASS: 3D model switch, zoom, orbit, motion preference and return; reviewed calculator app launch, cancel and Back; synthetic two-step Brain route, stale, duplicate and cancelled approvals; catalog private dialog and delayed tap/search/scroll; embedded launcher, tabs, offline skills, play/pause/replay, PNG pixels, SVG geometry, opt-in permissions");
            finish(Activity.RESULT_OK, result);
        } catch (Throwable t) {
            result.putString("arrow_stage", stage);
            result.putString("arrow_error", t.getClass().getSimpleName() + ": " + t.getMessage());
            // Bounded diagnostic type and source frames only, with no exception causes' messages
            // or live screen text. Useful for initialization/R8/platform failures in this fixture.
            Throwable cause = t;
            StringBuilder trace = new StringBuilder();
            for(int level=0; cause!=null && level<4; level++, cause=cause.getCause()) {
                if(level>0) trace.append(" <- ");
                trace.append(cause.getClass().getName());
                StackTraceElement[] frames = cause.getStackTrace();
                for(int i=0;i<Math.min(frames.length,4);i++) {
                    trace.append(" | ").append(frames[i].getClassName()).append('.').append(frames[i].getMethodName()).append(':').append(frames[i].getLineNumber());
                }
            }
            result.putString("arrow_diagnostic", trace.toString());
            finish(Activity.RESULT_CANCELED, result);
        }
    }

    private static void verifyExports(Context target) throws Exception {
        String packet="[{\"start\":0,\"duration\":900,\"width\":4,\"color\":\"#1D4ED8\","
                + "\"paths\":[[[20,30],[220,30]]]},"
                + "{\"start\":900,\"duration\":800,\"width\":1,\"color\":\"#203047\","
                + "\"x\":100,\"y\":80,\"w\":300,\"size\":20,\"text\":\"बल & A < B\"}]";
        Class<?> renderer=target.getClassLoader().loadClass("dev.arrow.apk.drawing.SketchRenderer");
        Object instance=renderer.getConstructor().newInstance();
        java.lang.reflect.Method encode=renderer.getMethod("encode",String.class,String.class);
        byte[] png=(byte[])encode.invoke(instance,packet,"png");
        android.graphics.Bitmap image=android.graphics.BitmapFactory.decodeByteArray(png,0,png.length);
        if(image==null || image.getWidth()!=1280 || image.getHeight()!=720 ||
           image.getPixel(120,60)!=0xff1d4ed8 || image.getPixel(10,10)!=0xfffffcf7)
            throw new AssertionError("PNG pixels or dimensions");
        image.recycle();
        byte[] svg=(byte[])encode.invoke(instance,packet,"svg");
        org.xmlpull.v1.XmlPullParser xml=android.util.Xml.newPullParser();
        xml.setInput(new java.io.ByteArrayInputStream(svg),"UTF-8");
        boolean board=false, line=false, label=false;
        while(xml.next()!=org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
            if(xml.getEventType()!=org.xmlpull.v1.XmlPullParser.START_TAG) continue;
            if(xml.getDepth()==1) board="svg".equals(xml.getName()) &&
                "0 0 640 360".equals(xml.getAttributeValue(null,"viewBox"));
            if("polyline".equals(xml.getName())) line="20.0,30.0 220.0,30.0".equals(xml.getAttributeValue(null,"points"));
            if("text".equals(xml.getName())) label="बल & A < B".equals(xml.nextText());
        }
        if(!board||!line||!label) throw new AssertionError("SVG viewBox, line or escaped label");
    }

    private static void assertNeverGranted(Context ctx, String p) {
        if (ctx.checkSelfPermission(p) != PackageManager.PERMISSION_DENIED)
            throw new AssertionError("Permission unexpectedly granted: " + p);
    }

    // The second skill may sit below the fold on a compact or large-font AVD.
    private void awaitSkill(String label) {
        for (int attempt=0; attempt<6; attempt++) {
            AccessibilityNodeInfo root=getUiAutomation().getRootInActiveWindow();
            if (root!=null && APP.contentEquals(String.valueOf(root.getPackageName()))) {
                if (find(root,label,0)!=null) return;
                AccessibilityNodeInfo board=find(root,"Teaching whiteboard",0);
                while (board!=null && !board.isScrollable()) board=board.getParent();
                if (board!=null) board.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
            }
            SystemClock.sleep(350);
        }
        awaitVisible(label,false);
    }

    // Use the first live Pause node instead of waiting for the animated canvas
    // to settle, which can consume the entire playback interval on a busy AVD.
    private void verifyPlayback() {
        awaitVisible("Open teaching whiteboard", true, true);
        awaitVisible("Play silently", true, true);
        awaitVisible("Pause lesson", true, true);
        awaitVisible("Paused", false, true);
        awaitVisible("Show completed drawing", true, true);
        awaitVisible("Replay this step", true, true);
        awaitVisible("Pause lesson", true, true);
        awaitVisible("Paused", false, true);
    }

    private AccessibilityNodeInfo scrollContainer(AccessibilityNodeInfo node,int depth) {
        if(node==null || depth>45)return null;
        if(node.isVisibleToUser() && node.isScrollable())return node;
        for(int i=0;i<node.getChildCount();i++){
            AccessibilityNodeInfo found=scrollContainer(node.getChild(i),depth+1);
            if(found!=null)return found;
        }
        return null;
    }

    private void awaitVisible(String label, boolean click) {
        awaitVisible(label,click,false);
    }

    private void awaitVisible(String label, boolean click, boolean reveal) {
        long nextScroll=SystemClock.elapsedRealtime()+750;
        long deadline = SystemClock.elapsedRealtime() + 24000;
        while (SystemClock.elapsedRealtime() < deadline) {
            AccessibilityNodeInfo root = getUiAutomation().getRootInActiveWindow();
            if (root != null && APP.contentEquals(String.valueOf(root.getPackageName()))) {
                AccessibilityNodeInfo match = find(root, label, 0);
                if (match != null && !click) return;
                if (reveal && match==null && SystemClock.elapsedRealtime()>=nextScroll) {
                    AccessibilityNodeInfo target=find(root,label,0,false);
                    if(target!=null){
                        target.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.getId());
                    } else if(!label.equals("Pause lesson")) {
                        AccessibilityNodeInfo scroller=scrollContainer(root,0);
                        if(scroller!=null)scroller.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
                    }
                    nextScroll=SystemClock.elapsedRealtime()+1000;
                }
                for (int i = 0; match != null && i < 5; i++, match = match.getParent())
                    if (match.isClickable() && match.isEnabled() &&
                        match.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return;
            }
            SystemClock.sleep(180);
        }
        throw new AssertionError("Could not " + (click ? "activate " : "find ") + label);
    }

    private AccessibilityNodeInfo find(AccessibilityNodeInfo node, String label, int depth) {
        return find(node,label,depth,true);
    }

    private AccessibilityNodeInfo find(AccessibilityNodeInfo node,String label,int depth,boolean visibleOnly) {
        if (depth > 45 || node == null) return null;
        if ((!visibleOnly || node.isVisibleToUser()) && (label.equals(String.valueOf(node.getText())) ||
            label.equals(String.valueOf(node.getContentDescription())))) return node;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo found = find(node.getChild(i), label, depth + 1,visibleOnly);
            if (found != null) return found;
        }
        return null;
    }
}
