package dev.arrow.apk;

import android.app.Activity;
import android.app.Application;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.Button;

import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/** User-started shortcut only. Neither UI observation nor external interaction lives here. */
public final class ArrowShortcutOverlayService extends Service implements Application.ActivityLifecycleCallbacks {
    private static final String START = "arrow.shortcut.START", STOP = "arrow.shortcut.STOP";
    private static final String CHANNEL = "arrow-shortcut-window";
    private static final int NOTIFICATION = 5241;
    private static WeakReference<Activity> initialActivity = new WeakReference<>(null);
    private static boolean running;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Set<Activity> visible = Collections.newSetFromMap(new IdentityHashMap<>());
    private Button window;
    private boolean registered, active, closing;
    private long started = -1;
    private final Runnable tick = new Runnable() {
        @Override public void run() { if (updateWindow()) main.postDelayed(this, 750); }
    };
    private final BroadcastReceiver stopOnLock = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { finishShortcut(); }
    };

    private static ComponentName component(Context c) { return new ComponentName(c, ArrowShortcutOverlayService.class); }
    public static boolean available(Context context) {
        if (context == null || Build.VERSION.SDK_INT < 26) return false;
        try { return context.getPackageManager().getServiceInfo(component(context), 0).enabled; }
        catch (PackageManager.NameNotFoundException | SecurityException e) { return false; }
    }
    public static boolean allowed(Context c) { return available(c) && Settings.canDrawOverlays(c); }
    public static boolean running() { return running; }
    private static boolean foreground(Activity a) {
        return a != null && !a.isFinishing() && !a.isDestroyed() && a.hasWindowFocus();
    }
    public static boolean openPermissionSettings(Activity a) {
        if (!foreground(a) || !available(a)) return false;
        try {
            // Android may show the full permission list instead of this package, per OS version.
            a.startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.fromParts("package", a.getPackageName(), null)));
            return true;
        } catch (RuntimeException e) { return false; }
    }
    public static boolean start(Activity a) {
        if (!foreground(a) || !allowed(a) || running || initialActivity.get() != null) return false;
        initialActivity = new WeakReference<>(a);
        try { a.startForegroundService(new Intent(START).setComponent(component(a))); return true; }
        catch (RuntimeException e) { initialActivity.clear(); return false; }
    }
    public static boolean stop(Context c) {
        initialActivity.clear();
        return c != null && available(c) && c.stopService(new Intent().setComponent(component(c)));
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (intent == null || !START.equals(intent.getAction())) {
            finishShortcut(); return START_NOT_STICKY;
        }
        if (active || closing) return START_NOT_STICKY;
        // Stop/restart cannot reuse an old Activity approval. Rotation or background during startup fails closed.
        Activity owner = initialActivity.get();
        initialActivity.clear();
        try {
            Notification n = makeNotification();
            if (Build.VERSION.SDK_INT >= 34)
                startForeground(NOTIFICATION, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            else startForeground(NOTIFICATION, n);
            if (!foreground(owner) || !allowed(this)) { finishShortcut(); return START_NOT_STICKY; }
            started = SystemClock.elapsedRealtime();
            visible.add(owner);
            active = running = true;
            registerActivityLifecycleCallbacks();
            IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(stopOnLock, filter, Context.RECEIVER_NOT_EXPORTED);
            else registerReceiver(stopOnLock, filter);
            registered = true;
            main.post(tick);
        } catch (RuntimeException e) { finishShortcut(); }
        return START_NOT_STICKY;
    }

    private void registerActivityLifecycleCallbacks() { getApplication().registerActivityLifecycleCallbacks(this); }

    private Notification makeNotification() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) throw new IllegalStateException();
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Arrow floating shortcut", NotificationManager.IMPORTANCE_LOW));
        PendingIntent off = PendingIntent.getService(this, 0, new Intent(STOP).setComponent(component(this)),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this, CHANNEL)
            .setContentTitle("Arrow floating shortcut is on")
            .setContentText("Open Arrow or stop the shortcut. No screen access.")
            .setSmallIcon(android.R.drawable.ic_menu_view).setOngoing(true).setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .addAction(new Notification.Action.Builder(null, "Stop shortcut", off).build()).build();
    }

    private boolean updateWindow() {
        if (!active || closing) return false;
        PowerManager power = getSystemService(PowerManager.class);
        KeyguardManager keyguard = getSystemService(KeyguardManager.class);
        boolean on = power != null && power.isInteractive();
        boolean locked = keyguard == null || keyguard.isKeyguardLocked();
        boolean granted = allowed(this);
        long now = SystemClock.elapsedRealtime();
        if (!ArrowShortcutOverlayPolicy.valid(started, now, granted, on, locked)) { finishShortcut(); return false; }
        if (!ArrowShortcutOverlayPolicy.mayShow(started, now, granted, on, locked, !visible.isEmpty())) {
            removeWindow(); return true;
        }
        if (window != null) return true;
        WindowManager wm = getSystemService(WindowManager.class);
        if (wm == null) {finishShortcut();return false;}
        Button b = new Button(this);
        b.setText("Arrow"); b.setAllCaps(false); b.setTextSize(12); b.setTextColor(Color.WHITE);
        b.setPadding(0, 0, 0, 0); b.setMinWidth(0); b.setMinHeight(0);
        b.setContentDescription("Open Arrow. Long press to stop floating shortcut.");
        b.setFilterTouchesWhenObscured(true);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(0xff302263); shape.setCornerRadius(dp(22)); b.setBackground(shape);
        b.setOnClickListener(v -> launchOnly());
        b.setOnLongClickListener(v -> { finishShortcut(); return true; });
        WindowManager.LayoutParams layout = new WindowManager.LayoutParams(dp(56), dp(56),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT);
        layout.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
        layout.x = dp(8);
        try { wm.addView(b, layout); window = b; return true; }
        catch (RuntimeException e) { finishShortcut(); return false; }
    }
    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private void launchOnly() {
        if (window == null || !active || closing || !updateWindow() || window == null) return;
        try {
            Intent i = getPackageManager().getLaunchIntentForPackage(getPackageName());
            if (i != null && i.getComponent() != null && getPackageName().equals(i.getComponent().getPackageName())) {
                startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            }
        } catch (RuntimeException ignored) { /* No retry or fallback from the background. */ }
        finishShortcut();
    }
    private void removeWindow() {
        Button prior = window; window = null;
        if (prior == null) return;
        WindowManager wm = getSystemService(WindowManager.class);
        if (wm != null) try { wm.removeViewImmediate(prior); } catch (IllegalArgumentException ignored) { }
    }
    private void finishShortcut() {
        closing = true; active = running = false; main.removeCallbacks(tick); removeWindow();
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }
    @Override public void onTaskRemoved(Intent i) { finishShortcut(); super.onTaskRemoved(i); }
    @Override public void onDestroy() {
        active = running = false;
        main.removeCallbacks(tick); removeWindow(); visible.clear();
        getApplication().unregisterActivityLifecycleCallbacks(this);
        if (registered) unregisterReceiver(stopOnLock);
        super.onDestroy();
    }
    @Override public void onActivityStarted(Activity a) { visible.add(a); removeWindow(); }
    @Override public void onActivityStopped(Activity a) { visible.remove(a); }
    @Override public void onActivityDestroyed(Activity a) { visible.remove(a); }
    @Override public void onActivityCreated(Activity a, Bundle b) {}
    @Override public void onActivityResumed(Activity a) {}
    @Override public void onActivityPaused(Activity a) {}
    @Override public void onActivitySaveInstanceState(Activity a, Bundle b) {}
}
