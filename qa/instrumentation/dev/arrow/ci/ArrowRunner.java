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

    @Override public void onCreate(Bundle arguments) { super.onCreate(arguments); start(); }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            Context target = getTargetContext();
            if (!APP.equals(target.getPackageName())) throw new AssertionError("Wrong target package");
            Intent launch = target.getPackageManager().getLaunchIntentForPackage(APP);
            if (launch == null) throw new AssertionError("Missing launcher");
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivitySync(launch);
            awaitVisible("Home", false);
            awaitVisible("Chat", false);
            awaitVisible("Skills", true);
            awaitVisible("Teaching whiteboard", false);
            awaitSkill("Offline Calculator");
            awaitVisible("Settings", true);
            awaitVisible("Appearance", false);
            verifyExports(target);
            assertNeverGranted(target, "android.permission.CAMERA");
            assertNeverGranted(target, "android.permission.RECORD_AUDIO");
            result.putString("arrow_result", "PASS: embedded launcher, tabs, offline skills, PNG pixels, SVG geometry, opt-in permissions");
            finish(Activity.RESULT_OK, result);
        } catch (Throwable t) {
            result.putString("arrow_error", t.getClass().getSimpleName() + ": " + t.getMessage());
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

    private void awaitVisible(String label, boolean click) {
        long deadline = SystemClock.elapsedRealtime() + 24000;
        while (SystemClock.elapsedRealtime() < deadline) {
            AccessibilityNodeInfo root = getUiAutomation().getRootInActiveWindow();
            if (root != null && APP.contentEquals(String.valueOf(root.getPackageName()))) {
                AccessibilityNodeInfo match = find(root, label, 0);
                if (match != null && !click) return;
                for (int i = 0; match != null && i < 5; i++, match = match.getParent())
                    if (match.isClickable() && match.isEnabled() &&
                        match.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return;
            }
            SystemClock.sleep(180);
        }
        throw new AssertionError("Could not " + (click ? "activate " : "find ") + label);
    }

    private AccessibilityNodeInfo find(AccessibilityNodeInfo node, String label, int depth) {
        if (depth > 45 || node == null) return null;
        if (node.isVisibleToUser() && (label.equals(String.valueOf(node.getText())) ||
            label.equals(String.valueOf(node.getContentDescription())))) return node;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo found = find(node.getChild(i), label, depth + 1);
            if (found != null) return found;
        }
        return null;
    }
}
