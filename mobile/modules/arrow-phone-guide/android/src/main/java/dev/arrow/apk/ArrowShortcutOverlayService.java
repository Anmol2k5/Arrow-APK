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
import android.widget.LinearLayout;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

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
    private LinearLayout window;
    private boolean island;
    private Button islandHandle;
    private Button sessionButton;
    private ArrowIslandSessions.Snapshot shownSession;
    private boolean islandAtBottom;
    private final Runnable fold = () -> {
        if (islandHandle != null && islandHandle.isSelected()) islandHandle.performClick();
    };
    // Private, in-process handoff only. No links, intent extras or saved state.
    private static final ArrowShortcutOverlayPolicy.DestinationHandoff destinationHandoff =
        new ArrowShortcutOverlayPolicy.DestinationHandoff();
    public static long pendingDestinationVersion(long now,long epoch) {
        return destinationHandoff.pending(now,epoch);
    }
    public static String takeDestinationIf(long version,long now,long epoch,boolean focused) {
        return destinationHandoff.take(version,now,epoch,focused);
    }
    public static void discardDestinationIf(long version){destinationHandoff.discard(version);}
    public static void revokeDestination(){destinationHandoff.clear();}
    private static void select(String destination) {
        destinationHandoff.offer(destination,SystemClock.elapsedRealtime(),ArrowIslandSessions.stopEpoch());
    }
    private boolean registered, active, closing;
    private long started = -1;
    private final Runnable tick = new Runnable() {
        @Override public void run() { if (updateWindow()) main.postDelayed(this, 750); }
    };
    private final BroadcastReceiver stopOnLock = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { revokeDestination();finishShortcut(); }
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
    public static boolean start(Activity a, boolean island) {
        if (!foreground(a) || !allowed(a) || running || initialActivity.get() != null) return false;
        initialActivity = new WeakReference<>(a);
        try { a.startForegroundService(new Intent(START).putExtra("island", island).setComponent(component(a))); return true; }
        catch (RuntimeException e) { initialActivity.clear(); return false; }
    }
    public static boolean stop(Context c) {
        initialActivity.clear();
        return c != null && available(c) && c.stopService(new Intent().setComponent(component(c)));
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (intent == null || !START.equals(intent.getAction())) {
            if (intent != null && STOP.equals(intent.getAction())) {
                revokeDestination();if(active)stopParticipants();
            }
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
            island = intent.getBooleanExtra("island", false);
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

    private void stopParticipants() {
        revokeDestination(); // Never replay a pending handoff after an explicit Stop.
        ArrowIslandSessions.stopAll();
        PhoneAgentService.Companion.stop();
    }
    private void stopFromControl() {
        stopParticipants();
        finishShortcut();
    }

    private Notification makeNotification() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) throw new IllegalStateException();
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Arrow floating shortcut", NotificationManager.IMPORTANCE_LOW));
        PendingIntent off = PendingIntent.getService(this, 0, new Intent(STOP).setComponent(component(this)),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this, CHANNEL)
            .setContentTitle("Arrow floating shortcut is on")
            .setContentText("Stop ends active assistant sessions and removes this shortcut.")
            .setSmallIcon(android.R.drawable.ic_menu_view).setOngoing(true).setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .addAction(new Notification.Action.Builder(null, "Stop assistant", off).build()).build();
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
        if (window != null) {
            if (islandHandle != null) refreshIsland(now);
            return true;
        }
        WindowManager wm = getSystemService(WindowManager.class);
        if (wm == null) {finishShortcut();return false;}
        if (island) return showIsland(wm, now);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setFilterTouchesWhenObscured(true);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(0xff302263);
        shape.setCornerRadius(dp(18));
        panel.setBackground(shape);
        Button handle = button("Arrow");
        handle.setContentDescription("Arrow tools. Drag to move or long press to stop.");
        panel.addView(handle, -1, dp(56));
        LinearLayout menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        for (String route : new String[]{"Ask", "Control", "Draw", "Explain", "Stop"}) {
            Button action = button(route);
            action.setOnClickListener(v -> {
                if ("Stop".equals(route)) stopFromControl();
                else launchOnly(route);
            });
            menu.addView(action, -1, dp(48));
        }
        menu.setVisibility(View.GONE);
        panel.addView(menu, -1, -2);
        WindowManager.LayoutParams layout = new WindowManager.LayoutParams(dp(56), -2,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT);
        layout.gravity = Gravity.RIGHT | Gravity.CENTER_VERTICAL;
        layout.x = dp(8);
        handle.setOnClickListener(v -> {
            boolean expand = menu.getVisibility() != View.VISIBLE;
            menu.setVisibility(expand ? View.VISIBLE : View.GONE);
            layout.width = dp(expand ? 116 : 56);
            position(wm, layout, expand);
        });
        handle.setOnLongClickListener(v -> { stopFromControl(); return true; });
        handle.setOnTouchListener(new View.OnTouchListener() {
            private float x, y;
            private int left, top;
            private boolean moved;
            private final int slop = ViewConfiguration.get(ArrowShortcutOverlayService.this).getScaledTouchSlop();
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    x=e.getRawX(); y=e.getRawY(); left=layout.x; top=layout.y; moved=false;
                } else if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
                    float dx=e.getRawX()-x, dy=e.getRawY()-y;
                    if (moved || Math.hypot(dx,dy)>slop) {
                        moved=true; v.cancelLongPress(); v.setPressed(false);
                        layout.x=left-Math.round(dx); layout.y=top+Math.round(dy);
                        position(wm, layout, menu.getVisibility()==View.VISIBLE);
                    }
                }
                return moved;
            }
        });
        try { wm.addView(panel, layout); window = panel; return true; }
        catch (RuntimeException e) { finishShortcut(); return false; }
    }
    private void refreshIsland(long now) {
        String time = ArrowShortcutOverlayPolicy.remaining(started, now);
        ArrowIslandSessions.Snapshot state = ArrowIslandSessions.snapshot();
        String status = state.phase == null ? "Arrow" : state.phase.label;
        if (state.reviews != null && islandHandle.isSelected()) status += " · " + state.reviews.verified + "/" + state.reviews.proposed + " verified";
        String suffix = islandHandle.isSelected() ? " ▴" : " ▾";
        String strength = state.meter < 0 ? "" : " " + new String[]{"▁","▂","▄","▆","█"}[state.meter];
        String caption = "↗ " + status + strength + "  " + time + suffix;
        if (!caption.contentEquals(islandHandle.getText())) islandHandle.setText(caption);
        islandHandle.setContentDescription(status + ". " + (state.reviews == null ? "" : state.reviews.summary() + ". ") + (islandHandle.isSelected() ?
            "Collapse Arrow tools." : "Expand Arrow tools.") + " Long press to stop the assistant.");
        shownSession = state;
        if (sessionButton != null) {
            sessionButton.setVisibility(state.canPause ? View.VISIBLE : View.GONE);
            sessionButton.setText(state.phase == ArrowIslandSessions.Phase.PAUSED ? "Resume" : "Pause");
        }
    }

    private boolean showIsland(WindowManager wm, long now) {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setFilterTouchesWhenObscured(true);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(0xff080b12);
        shape.setCornerRadius(dp(25));
        shape.setStroke(dp(1), 0xff334155);
        panel.setBackground(shape);
        Button top = button("Arrow");
        top.setTextColor(0xff80e2ff);
        top.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        top.setContentDescription("Expand Arrow tools. Long press to stop.");
        panel.addView(top, -1, dp(50));
        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.VERTICAL);
        tools.setPadding(dp(10), 0, dp(10), dp(8));
        sessionButton = button("Pause");
        sessionButton.setOnClickListener(v -> {
            ArrowIslandSessions.Snapshot shown = shownSession;
            if (shown == null || !active || closing || !islandControlsVisible()) return;
            try {
                ArrowIslandSessions.setPaused(shown, shown.phase != ArrowIslandSessions.Phase.PAUSED);
            } finally { if (islandHandle != null) refreshIsland(SystemClock.elapsedRealtime()); }
        });
        tools.addView(sessionButton, -1, dp(48));
        for (String[] pair : new String[][]{{"Ask","Control"},{"Draw","Explain"},{"Move","Stop"}}) {
            LinearLayout row = new LinearLayout(this);
            for (String route : pair) {
                Button action = button(route);
                if ("Stop".equals(route)) action.setTextColor(0xffffacab);
                action.setOnClickListener(v -> {
                    if ("Stop".equals(route)) stopFromControl();
                    else if ("Move".equals(route)) {
                        if (window != panel || !islandControlsVisible()) return;
                        WindowManager.LayoutParams current = (WindowManager.LayoutParams)panel.getLayoutParams();
                        islandAtBottom = !islandAtBottom;
                        current.gravity = (islandAtBottom ? Gravity.BOTTOM : Gravity.TOP) | Gravity.CENTER_HORIZONTAL;
                        try { wm.updateViewLayout(panel, current); }
                        catch (RuntimeException e) { finishShortcut(); }
                    } else launchOnly(route);
                });
                row.addView(action, new LinearLayout.LayoutParams(0, dp(48), 1f));
            }
            tools.addView(row, -1, -2);
        }
        tools.setVisibility(View.GONE);
        panel.addView(tools, -1, -2);
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(dp(178), -2,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT);
        // Fit inside the system's available frame, below the status bar and camera cutout.
        params.gravity = (islandAtBottom ? Gravity.BOTTOM : Gravity.TOP) | Gravity.CENTER_HORIZONTAL;
        params.y = dp(8);
        if (Build.VERSION.SDK_INT >= 28)
            params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER;
        top.setOnLongClickListener(v -> { stopFromControl(); return true; });
        top.setOnClickListener(v -> {
            if (window != panel || !updateWindow() || window != panel) return;
            boolean expand = !top.isSelected();
            top.setSelected(expand);
            top.setContentDescription(expand ? "Collapse Arrow tools" : "Expand Arrow tools. Long press to stop.");
            refreshIsland(SystemClock.elapsedRealtime());
            tools.setVisibility(expand ? View.VISIBLE : View.GONE);
            params.width = Math.min(dp(expand ? 288 : 178), getResources().getDisplayMetrics().widthPixels);
            main.removeCallbacks(fold);
            android.view.accessibility.AccessibilityManager accessibility =
                getSystemService(android.view.accessibility.AccessibilityManager.class);
            if (expand && accessibility != null && !accessibility.isTouchExplorationEnabled()) {
                int delay = Build.VERSION.SDK_INT >= 29 ? accessibility.getRecommendedTimeoutMillis(8000,
                    android.view.accessibility.AccessibilityManager.FLAG_CONTENT_CONTROLS) : 8000;
                main.postDelayed(fold, delay);
            }
            try {
                wm.updateViewLayout(panel, params);
                if (expand && android.animation.ValueAnimator.areAnimatorsEnabled()) {
                    tools.setAlpha(0f);
                    tools.setTranslationY(-dp(8));
                    tools.animate().alpha(1f).translationY(0).setDuration(180).start();
                }
            } catch (RuntimeException e) { finishShortcut(); }
        });
        islandHandle = top;
        refreshIsland(now);
        try { wm.addView(panel, params); window = panel; return true; }
        catch (RuntimeException e) { finishShortcut(); return false; }
    }

    private boolean islandControlsVisible() {
        KeyguardManager keyguard = getSystemService(KeyguardManager.class);
        PowerManager power = getSystemService(PowerManager.class);
        return window != null && window.isShown() && active && !closing && visible.isEmpty() &&
            ArrowShortcutOverlayPolicy.valid(started, SystemClock.elapsedRealtime(), allowed(this),
                power != null && power.isInteractive(), keyguard == null || keyguard.isKeyguardLocked());
    }
    private Button button(String label) {
        Button b = new Button(this);
        b.setText(label); b.setAllCaps(false); b.setTextSize(13); b.setTextColor(Color.WHITE);
        b.setPadding(0,0,0,0); b.setMinWidth(0); b.setMinHeight(0);
        b.setFilterTouchesWhenObscured(true); b.setBackgroundColor(Color.TRANSPARENT);
        return b;
    }
    private void position(WindowManager wm, WindowManager.LayoutParams layout, boolean expanded) {
        if (window == null) return;
        android.util.DisplayMetrics screen = getResources().getDisplayMetrics();
        int limit = Math.max(0, (screen.heightPixels - dp(expanded ? 296 : 56))/2 - dp(36));
        layout.y = Math.max(-limit, Math.min(limit, layout.y));
        layout.x = Math.max(0, Math.min(screen.widthPixels - layout.width, layout.x));
        try { wm.updateViewLayout(window,layout); }
        catch (RuntimeException e) { finishShortcut(); }
    }
    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private void launchOnly(String route) {
        if (window == null || !active || closing || !updateWindow() || window == null) return;
        try {
            Intent i = getPackageManager().getLaunchIntentForPackage(getPackageName());
            if (i != null && i.getComponent() != null && getPackageName().equals(i.getComponent().getPackageName())) {
                select(route);
                startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            }
        } catch (RuntimeException ignored) { revokeDestination(); }
        finishShortcut();
    }
    private void removeWindow() {
        main.removeCallbacks(fold); islandHandle = null; sessionButton = null; shownSession = null;
        View prior = window; window = null;
        if (prior == null) return;
        WindowManager wm = getSystemService(WindowManager.class);
        if (wm != null) try { wm.removeViewImmediate(prior); } catch (IllegalArgumentException ignored) { }
    }
    private void finishShortcut() {
        closing = true; active = running = false; main.removeCallbacks(tick); removeWindow();
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }
    @Override public void onTaskRemoved(Intent i) { revokeDestination();finishShortcut(); super.onTaskRemoved(i); }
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
