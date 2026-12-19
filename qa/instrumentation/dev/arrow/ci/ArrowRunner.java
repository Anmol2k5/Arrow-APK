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
            awaitVisible("Offline Calculator", false);
            awaitVisible("Settings", true);
            awaitVisible("Appearance", false);
            assertNeverGranted(target, "android.permission.CAMERA");
            assertNeverGranted(target, "android.permission.RECORD_AUDIO");
            result.putString("arrow_result", "PASS: embedded launcher, tabs, offline skills, opt-in permissions");
            finish(Activity.RESULT_OK, result);
        } catch (Throwable t) {
            result.putString("arrow_error", t.getClass().getSimpleName() + ": " + t.getMessage());
            finish(Activity.RESULT_CANCELED, result);
        }
    }

    private static void assertNeverGranted(Context ctx, String p) {
        if (ctx.checkSelfPermission(p) != PackageManager.PERMISSION_DENIED)
            throw new AssertionError("Permission unexpectedly granted: " + p);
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
