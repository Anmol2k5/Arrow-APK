package dev.arrow.apk;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.PackageInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.ViewTreeObserver;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.UUID;

/** Runs on the UI thread. Re-check the signed public launcher at each user-approved launch. */
public final class JoyrideHandoff {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable clear = this::discard;
    private final ViewTreeObserver.OnWindowFocusChangeListener onFocus = focused -> {
        if (!focused) discard();
    };
    private Activity owner;
    private ViewTreeObserver observer;
    private JoyrideGate gate;

    private void discard() {
        ui.removeCallbacks(clear);
        if (observer != null && observer.isAlive()) observer.removeOnWindowFocusChangeListener(onFocus);
        owner = null;
        observer = null;
        gate = null;
    }

    private static boolean available(Activity activity) {
        if (Build.VERSION.SDK_INT < 33 || !activity.hasWindowFocus() || activity.isDestroyed()
            || activity.isFinishing() || activity.isInMultiWindowMode()) return false;
        KeyguardManager lock = activity.getSystemService(KeyguardManager.class);
        return lock != null && !lock.isKeyguardLocked() && ArrowIslandSessions.snapshot().active == 0
            && !ArrowShortcutOverlayService.running() && !WakeMic.isBusy();
    }

    private static Intent launcher() {
        return new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .setPackage(JoyrideGate.PACKAGE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    private static long release(Activity activity) {
        try {
            PackageManager pm = activity.getPackageManager();
            PackageInfo pkg = pm.getPackageInfo(JoyrideGate.PACKAGE, PackageManager.GET_SIGNING_CERTIFICATES);
            if (pkg.signingInfo == null || pkg.signingInfo.hasMultipleSigners()) return -1;
            var signatures = pkg.signingInfo.getApkContentsSigners();
            if (signatures == null || signatures.length != 1) return -1;
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(signatures[0].toByteArray());
            StringBuilder digest = new StringBuilder();
            for (byte b : bytes) {
                digest.append(Character.forDigit((b & 255) >>> 4,16)).append(Character.forDigit(b & 15,16));
            }
            ResolveInfo launcher = pm.resolveActivity(launcher(), 0);
            if (launcher == null || launcher.activityInfo == null) return -1;
            var a = launcher.activityInfo;
            boolean enabled = a.enabled && a.exported && a.permission == null && a.applicationInfo != null
                && a.applicationInfo.enabled && (a.applicationInfo.flags & ApplicationInfo.FLAG_SUSPENDED) == 0;
            long version = pkg.getLongVersionCode();
            return JoyrideGate.trusted(a.packageName,a.name,digest.toString(),version,enabled) ? version : -1;
        } catch (RuntimeException | PackageManager.NameNotFoundException | NoSuchAlgorithmException e) {
            return -1;
        }
    }

    public String review(Activity activity) {
        discard();
        if (!available(activity)) return "busy";
        long version = release(activity);
        if (version < 0) return "unavailable";
        String token = UUID.randomUUID().toString();
        owner = activity;
        gate = new JoyrideGate(SystemClock.elapsedRealtime(),ArrowIslandSessions.stopEpoch(),version,token);
        observer = activity.getWindow().getDecorView().getViewTreeObserver();
        observer.addOnWindowFocusChangeListener(onFocus);
        ui.postDelayed(clear, JoyrideGate.TTL_MS);
        return token;
    }

    public boolean open(Activity activity, String token) {
        JoyrideGate request = gate;
        boolean same = owner == activity;
        discard();
        if (!same || request == null) return false;
        long installed = release(activity);
        if (!request.take(SystemClock.elapsedRealtime(),ArrowIslandSessions.stopEpoch(),installed,
            token,available(activity))) return false;
        try {
            activity.startActivity(launcher().setComponent(new ComponentName(JoyrideGate.PACKAGE,JoyrideGate.ACTIVITY)));
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }
}
