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

    private boolean runtimeV12Only, liveTabsOnly, frontCameraOnly, universalOnly, reminderOnly, videoStudyOnly, overlay;
    private String fileMode;
    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        overlay=arguments!=null && "overlay".equals(arguments.getString("profile"));
        frontCameraOnly=arguments!=null && "true".equals(arguments.getString("frontCameraOnly"));
        universalOnly=arguments!=null && "true".equals(arguments.getString("universalOnly"));
        reminderOnly=arguments!=null && "true".equals(arguments.getString("reminderOnly"));
        fileMode=arguments==null?null:arguments.getString("controlledFiles");
        videoStudyOnly=arguments!=null && "true".equals(arguments.getString("videoStudyOnly"));
        runtimeV12Only=arguments!=null && "true".equals(arguments.getString("runtimeV12Only"));
        liveTabsOnly=arguments!=null && "true".equals(arguments.getString("liveTabsOnly"));
        start();
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        String stage = "START";
        try {
            Context target = getTargetContext();
            if (!APP.equals(target.getPackageName())) throw new AssertionError("Wrong target package");
            if(videoStudyOnly){
                stage="LOCAL_VIDEO_STUDY";
                VideoStudyCheck.run(this,target);
                result.putString("arrow_result","PASS: local decoded frames, print recognition and explicit selection");
                finish(Activity.RESULT_OK,result);return;
            }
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
            if(runtimeV12Only){
                stage="V12_RUNTIME_VARIATIONS";
                if(!overlay)throw new AssertionError("overlay test candidate required");
                try{
                    Object checked=homeActivity.getClassLoader().loadClass("dev.arrow.apk.DeviceLauncherCheck")
                        .getMethod("runRuntimeV12",Instrumentation.class,Activity.class).invoke(null,this,homeActivity);
                    result.putAll((Bundle)checked);
                }catch(java.lang.reflect.InvocationTargetException failed){throw failed.getCause();}
                result.putString("arrow_result","PASS: runtime fixture node, duplicated label and transient screen; emulated voice final and review");
                finish(Activity.RESULT_OK,result);return;
            }
            if(liveTabsOnly){
                stage="V5_SIGNED_FIXTURE_LIVE";
                if(!overlay)throw new AssertionError("Requires the disposable overlay test candidate");
                try {
                    Object checked=homeActivity.getClassLoader().loadClass("dev.arrow.apk.DeviceLauncherCheck")
                        .getMethod("runLive", Instrumentation.class, Activity.class).invoke(null,this,homeActivity);
                    result.putAll((Bundle)checked);
                }catch(java.lang.reflect.InvocationTargetException failed){throw failed.getCause();}
                result.putString("arrow_result","PASS: signed fixture UI, reviewed planner, actual selected widget, one-use continuation; synthetic final transcript");
                finish(Activity.RESULT_OK,result);return;
            }
            if(reminderOnly) {
                stage="LOCAL_REMINDER_ALARM";
                ReminderAlarmCheck.run(this, target);
                result.putString("arrow_result","PASS: reviewed UI and OS alarm schedule, replacement and cancellation; no delivery claimed");
                finish(Activity.RESULT_OK,result);return;
            }
            if(fileMode!=null){
                stage="UNIVERSAL_DOCUMENTS";
                if(!overlay||!("save".equals(fileMode)||"reinstall".equals(fileMode)))throw new AssertionError("U3D_DOCUMENT_PROFILE");
                // Verify the installed provider's actual PackageManager registration. Do
                // not launch a recipient or enumerate user files to test read-only grants.
                stage="UNIVERSAL_DOC_PROVIDER";
                android.content.pm.ProviderInfo share=target.getPackageManager().resolveContentProvider(APP+".universal-scene-share",0);
                if(share==null||!APP.equals(share.packageName)||!(APP+".universal-scene-share").equals(share.authority)
                    ||!"dev.arrow.apk.drawing.UniversalSceneShareProvider".equals(share.name)
                    ||share.exported||!share.grantUriPermissions)throw new AssertionError("U3D_DOC_SHARE_PROVIDER_POLICY");
                if("save".equals(fileMode)) {
                    try { target.getClassLoader().loadClass("dev.arrow.apk.drawing.UniversalShareCheck")
                            .getMethod("run",Context.class).invoke(null,target); }
                    catch(java.lang.reflect.InvocationTargetException failure){throw new AssertionError("U3D_DOC_READ_ONLY_SHARE_FAILED",failure.getCause());}
                    result.putString("arrow_share_provider","PASS: JSON GLB PNG exact readback, read-only intent, mutation and expired reads denied; no recipient selected");
                }
                Class<?> buddy=target.getClassLoader().loadClass("dev.arrow.apk.UniversalVoiceCheck");
                try{buddy.getMethod("open",Activity.class).invoke(null,homeActivity);}
                catch(java.lang.reflect.InvocationTargetException e){throw e.getCause();}
                stage="UNIVERSAL_DOC_OPEN";awaitVisible("Passenger aeroplane",false,true);
                stage="UNIVERSAL_DOC_FIRST_FRAME";awaitVisible("Hardware 3D",false,true);
                if("save".equals(fileMode)){
                    stage="UNIVERSAL_DOC_COMMAND";sceneCommand("add a blue box");
                    stage="UNIVERSAL_DOC_EDIT_RECEIPT";awaitSceneEditReceipt();
                    stage="UNIVERSAL_DOC_EDIT_FRAME";awaitVisible("Hardware 3D · blue box 1",false,true);
                }
                stage="UNIVERSAL_DOC_MENU";awaitVisible("More",true,true);
                stage="UNIVERSAL_DOC_SHELF";awaitVisible("Saved scenes",true,true);
                if("save".equals(fileMode)){
                    stage="UNIVERSAL_DOC_SAVE";setFixtureText("Project name","Arrow QA Airliner");
                    long saveStart=SystemClock.elapsedRealtime();activateFixtureButton("Save project");
                    awaitVisible("Saved on this device.",false,true);
                    result.putString("arrow_named_save_receipt_ms",Long.toString(SystemClock.elapsedRealtime()-saveStart));
                    for(String type:new String[]{"json","glb","png"}){
                        stage="UNIVERSAL_DOCUMENT_"+type.toUpperCase(java.util.Locale.ROOT);
                        long exportStart=SystemClock.elapsedRealtime();
                        awaitVisible("Export "+type.toUpperCase(java.util.Locale.ROOT),true,true);
                        SceneDocumentsCheck.saveToDownloads(this,type);
                        awaitVisible(type.toUpperCase(java.util.Locale.ROOT)+" exported to your selected file.",false,true);
                        result.putString("arrow_export_"+type+"_receipt_ms",Long.toString(SystemClock.elapsedRealtime()-exportStart));
                    }
                    result.putString("arrow_result","PASS: actual Android Files export receipts and named scene");
                }else{
                    // The test AVD was blank. Open the actual saved project, not the
                    // identically shaped showcase routed above. Show one saved row only.
                    stage="UNIVERSAL_DOC_REOPEN";awaitVisible("Arrow QA Airliner",false,true);
                    long loadStart=SystemClock.elapsedRealtime();activateFixtureButton("Open");
                    // Opening restores the selected component. The revision-bound status
                    // is a single accessible string, not a bare generic renderer label.
                    stage="UNIVERSAL_DOC_REOPEN_FRAME";awaitVisible("Hardware 3D · blue box 1",false,true);awaitVisible("Passenger aeroplane",false,true);
                    stage="UNIVERSAL_DOC_REOPEN_PART";awaitVisible("Parts",true,true);awaitVisible("blue box 1",false,true);
                    result.putString("arrow_named_reopen_part_ms",Long.toString(SystemClock.elapsedRealtime()-loadStart));
                    result.putString("arrow_result","PASS: saved scene reopened after same-APK over-install");
                }
                finish(Activity.RESULT_OK,result);return;
            }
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
                    java.lang.reflect.Method capture=target.getClassLoader().loadClass("dev.arrow.apk.drawing.UniversalRenderCheck")
                        .getMethod("showcasePng",Instrumentation.class,Activity.class);
                    String first=showcase(capture,homeActivity);
                    result.putString("arrow_showcase_png",first);
                    // Synthetic recognized text uses Buddy's normal route above. Subsequent
                    // commands use Arrow's real, app-owned editable field, not hidden app state.
                    // No part is selected in the initial multi-part airliner. Explicitly
                    // target the whole model, keeping camera and selection unchanged.
                    stage="UNIVERSAL_BUDDY_PAINT";sceneCommand("paint whole model blue");
                    awaitVisible("Updated colour.",false,true);
                    awaitVisible("Passenger aeroplane",false,true);
                    awaitVisible("Hardware 3D",false,true);
                    String blue=changedShowcase(capture,homeActivity,first);
                    result.putString("arrow_aircraftblue_png",blue);
                    stage="UNIVERSAL_BUDDY_UNDO";sceneCommand("undo");
                    awaitVisible("Undone.",false,true);
                    awaitVisible("Passenger aeroplane",false,true);
                    awaitVisible("Hardware 3D",false,true);
                    String restored=restoredShowcase(capture,homeActivity,first,blue);
                    result.putString("arrow_aircraftundo_png",restored);
                    sceneCommand("stop");
                    awaitVisible("Stopped pending work. Completed model edits are kept.",false,true);
                    // Preserve the independently sampled Undo state after Stop; no pixel assertion is relaxed.
                    restoredShowcase(capture,homeActivity,first,blue);
                    awaitVisible("Close 3D",true,true);
                    assertNeverGranted(target,"android.permission.RECORD_AUDIO");
                    result.putString("arrow_buddy","PASS: synthetic transcript to production native scene, real typed recolor, undo and Stop; no microphone");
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

    private String showcase(java.lang.reflect.Method capture,Activity home) throws Throwable {
        try{return (String)capture.invoke(null,this,home);}
        catch(java.lang.reflect.InvocationTargetException failure){throw failure.getCause();}
    }
    private static int[] sampleColors(String png){
        byte[] encoded=android.util.Base64.decode(png,android.util.Base64.NO_WRAP);
        android.graphics.Bitmap b=android.graphics.BitmapFactory.decodeByteArray(encoded,0,encoded.length);
        if(b==null||b.getWidth()!=128||b.getHeight()!=128)throw new AssertionError("U3D_AIRCRAFT_BITMAP");
        try{int[] rgb=new int[128*128];b.getPixels(rgb,0,128,0,0,128,128);return rgb;}
        finally{b.recycle();}
    }
    private static int changedColors(int[] a,int[] b){
        int n=0;for(int i=0;i<a.length;i++){
            int u=a[i],v=b[i];
            if(Math.abs((u&255)-(v&255))+Math.abs(((u>>8)&255)-((v>>8)&255))+Math.abs(((u>>16)&255)-((v>>16)&255))>64)n++;
        }return n;
    }
    private static int bluePixels(int[] pixels){
        int n=0;for(int c:pixels){int b=c&255,g=(c>>8)&255,r=(c>>16)&255;if(b>r+18&&b>g+8)n++;}return n;
    }
    private String changedShowcase(java.lang.reflect.Method capture,Activity home,String first) throws Throwable {
        int[] reference=sampleColors(first);int initialBlue=bluePixels(reference);long end=SystemClock.elapsedRealtime()+12000;
        do{String current=showcase(capture,home);
            int[] pixels=sampleColors(current);
            if(changedColors(reference,pixels)>80&&bluePixels(pixels)>initialBlue+30)return current;
            SystemClock.sleep(100);
        }while(SystemClock.elapsedRealtime()<end);throw new AssertionError("U3D_AIRCRAFT_RECOLOR_PIXELS");
    }
    private String restoredShowcase(java.lang.reflect.Method capture,Activity home,String first,String blue)throws Throwable{
        int[] reference=sampleColors(first),edited=sampleColors(blue);int delta=changedColors(reference,edited);
        long end=SystemClock.elapsedRealtime()+12000;
        do{String current=showcase(capture,home);int[] pixels=sampleColors(current);
            if(changedColors(reference,pixels)<delta/2&&changedColors(edited,pixels)>delta/2)return current;
            SystemClock.sleep(100);
        }while(SystemClock.elapsedRealtime()<end);throw new AssertionError("U3D_AIRCRAFT_UNDO_PIXELS");
    }
    private void sceneCommand(String command) {
        // Only the fixed public, synthetic fixture strings from this test are used.
        setFixtureText("3D command",command);
        activateFixtureButton("Apply");
    }
    private AccessibilityNodeInfo fixtureRoot(){
        AccessibilityNodeInfo root=getUiAutomation().getRootInActiveWindow();
        return root!=null&&APP.contentEquals(String.valueOf(root.getPackageName()))?root:null;
    }
    void setFixtureText(String label,String command){
        awaitVisible(label,false,true);
        long end=SystemClock.elapsedRealtime()+6000;boolean set=false;
        do{
            AccessibilityNodeInfo field=find(fixtureRoot(),label,0);
            if(field!=null&&field.isEditable()&&field.isEnabled()){
                Bundle args=new Bundle();args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,command);
                set=field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,args);
            }
            if(!set)SystemClock.sleep(120);
        }while(!set&&SystemClock.elapsedRealtime()<end);
        if(!set)throw new AssertionError("U3D_SCENE_COMMAND_FIELD");
        // ACTION_SET_TEXT signals dispatch, not completion of the controlled RN
        // input update. Observe the exact synthetic value in a new active tree.
        end=SystemClock.elapsedRealtime()+6000;
        do{
            AccessibilityNodeInfo field=find(fixtureRoot(),label,0);
            if(field!=null&&field.isEditable()&&field.isEnabled()&&command.contentEquals(String.valueOf(field.getText())))return;
            SystemClock.sleep(100);
        }while(SystemClock.elapsedRealtime()<end);
        throw new AssertionError("U3D_SCENE_TEXT_NOT_OBSERVED");
    }
    private void activateFixtureButton(String label){
        awaitVisible(label,false,true);
        long end=SystemClock.elapsedRealtime()+8000;
        do{
            AccessibilityNodeInfo button=find(fixtureRoot(),label,0);
            // Restrict this action to the requested RN Pressable. Generic
            // awaitVisible may click a different clickable ancestor of a
            // disabled label, before the native text event reaches React.
            for(int i=0;button!=null&&i<5;i++,button=button.getParent()){
                if(!"android.widget.Button".contentEquals(String.valueOf(button.getClassName())))continue;
                if(button.isVisibleToUser()&&button.isEnabled()&&button.isClickable()&&button.performAction(AccessibilityNodeInfo.ACTION_CLICK))return;
                break;
            }
            SystemClock.sleep(100);
        }while(SystemClock.elapsedRealtime()<end);
        throw new AssertionError("U3D_SCENE_APPLY_NOT_ACTIVATED");
    }
    private void awaitSceneEditReceipt(){
        // The exact receipt remains mandatory. If it is replaced by one of the
        // product's known failure states, report only a fixed diagnostic code,
        // never arbitrary screen content. The fixture exports the same added
        // component and separately requires presentation of the edited revision.
        try{awaitVisible("Added blue box 1.",false,true);}
        catch(AssertionError missing){
            AccessibilityNodeInfo root=fixtureRoot();
            String[][] diagnostics={
                {"The renderer could not prepare that change. Previous scene restored.","U3D_SCENE_EDIT_ROLLED_BACK"},
                {"That would exceed this scene’s limits. Nothing changed.","U3D_SCENE_EDIT_LIMIT"},
                {"This edit is too large for this device. Nothing changed.","U3D_SCENE_EDIT_BUDGET"},
                {"Try “make it blue”, “focus left engine”, “undo”, or name another 3D model.","U3D_SCENE_EDIT_UNRECOGNIZED"},
                {"Software 3D fallback · blue box 1","U3D_SCENE_EDIT_FALLBACK"},
                {"3D command","U3D_SCENE_EDIT_NO_RECEIPT"}
            };
            for(String[] d:diagnostics)if(find(root,d[0],0,false)!=null)throw new AssertionError(d[1],missing);
            throw new AssertionError("U3D_SCENE_EDIT_RECEIPT_MISSING",missing);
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

    void awaitVisible(String label, boolean click, boolean reveal) {
        long nextScroll=SystemClock.elapsedRealtime()+750;
        boolean reverse=false; int steps=0; boolean requestedReveal=false;
        long deadline = SystemClock.elapsedRealtime() + 24000;
        while (SystemClock.elapsedRealtime() < deadline) {
            AccessibilityNodeInfo root = getUiAutomation().getRootInActiveWindow();
            if (root != null && APP.contentEquals(String.valueOf(root.getPackageName()))) {
                AccessibilityNodeInfo match = find(root, label, 0);
                if (match != null && !click) return;
                if (reveal && match==null && SystemClock.elapsedRealtime()>=nextScroll) {
                    AccessibilityNodeInfo target=find(root,label,0,false);
                    boolean fixture=fileMode!=null||universalOnly||reminderOnly;
                    // Android may expose an off-viewport RN Text node that does not
                    // implement SHOW_ON_SCREEN, or may acknowledge without moving.
                    // Never let that node suppress ordinary scroll discovery indefinitely.
                    boolean shown=target!=null&&(!fixture||!requestedReveal)&&
                        target.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.getId());
                    requestedReveal=shown;
                    if(!shown && (target==null||fixture) && !label.equals("Pause lesson")){
                        AccessibilityNodeInfo scroller=null;
                        for(AccessibilityNodeInfo p=target;p!=null;p=p.getParent()){
                            if(!APP.contentEquals(String.valueOf(p.getPackageName())))break;
                            if(p.isVisibleToUser()&&p.isScrollable()){scroller=p;break;}
                        }
                        if(scroller==null)scroller=scrollContainer(root,0);
                        if(scroller!=null){
                            int dir=reverse?AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD:AccessibilityNodeInfo.ACTION_SCROLL_FORWARD;
                            if(fixture&&target!=null){
                                android.graphics.Rect item=new android.graphics.Rect(),viewport=new android.graphics.Rect();
                                target.getBoundsInScreen(item);scroller.getBoundsInScreen(viewport);
                                if(!item.isEmpty()&&!viewport.isEmpty()){
                                    if(item.bottom<=viewport.top)dir=AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD;
                                    else if(item.top>=viewport.bottom)dir=AccessibilityNodeInfo.ACTION_SCROLL_FORWARD;
                                }
                            }
                            boolean did=scroller.performAction(dir);
                            if(fixture&&(!did||++steps>=7)){reverse=!reverse;steps=0;}
                        }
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
