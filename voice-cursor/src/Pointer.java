package dev.arrow.cursor;

import android.accessibilityservice.*;
import android.content.*;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.graphics.*;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.view.*;
import android.view.accessibility.AccessibilityEvent;
import android.widget.*;
import java.util.Locale;

public class Pointer extends AccessibilityService {
    static Pointer current;
    private final Command command = new Command();
    private WindowManager wm;
    private Marker marker;
    private Button stop;
    private int x, y;
    private boolean hold;
    private final Runnable expire = () -> say("Ready");

    private class Marker extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Marker() { super(Pointer.this); }
        @Override protected void onDraw(Canvas c) {
            c.translate(x, y);
            float scale = getResources().getDisplayMetrics().density;
            c.scale(x > getWidth()/2 ? -scale : scale, y > getHeight()/2 ? -scale : scale);
            Path p = new Path();
            p.moveTo(0,0); p.lineTo(6,27); p.lineTo(11,19); p.lineTo(18,29);
            p.lineTo(23,26); p.lineTo(16,16); p.lineTo(26,15); p.close();
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(3); paint.setColor(Color.WHITE);
            c.drawPath(p, paint);
            paint.setStyle(Paint.Style.FILL); paint.setColor(0xff5531d9); c.drawPath(p, paint);
        }
    }

    @Override protected void onServiceConnected() { current = this; }
    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        // A new window invalidates any pending tap. Never inspect event content.
        if (marker != null) cancelReview();
    }
    @Override public void onInterrupt() { finish(); }
    @Override public void onConfigurationChanged(Configuration config) { super.onConfigurationChanged(config); finish(); }
    @Override public void onDestroy() { finish(); if (current == this) current = null; super.onDestroy(); }
    private void finish() { hide(); stopService(new Intent(this, Listening.class)); }

    private WindowManager.LayoutParams params(int size, int flags) {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(size, size,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            flags | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        return p;
    }

    void show() {
        wm = getSystemService(WindowManager.class);
        marker = new Marker();
        stop = new Button(this);
        stop.setAllCaps(false);
        stop.setTextColor(Color.WHITE);
        stop.setBackgroundColor(0xff352063);
        stop.setOnClickListener(v -> finish());
        say("Starting");
        WindowManager.LayoutParams full = params(-1, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
        full.setFitInsetsTypes(0);
        wm.addView(marker, full);
        wm.addView(stop, params(-2, 0));
        marker.post(() -> { if (marker != null) center(); });
    }

    void hide() {
        cancelReview();
        if (marker != null && marker.isAttachedToWindow()) wm.removeViewImmediate(marker);
        if (stop != null && stop.isAttachedToWindow()) wm.removeViewImmediate(stop);
        marker = null;
        stop = null;
    }

    void say(String text) { if (stop != null) stop.setText("● " + text + "   ·   Stop"); }
    private void center() { x = marker.getWidth()/2; y = marker.getHeight()/2; marker.invalidate(); }
    private void cancelReview() {
        command.accept("cancel", 0);
        if (stop != null) { stop.removeCallbacks(expire); say("Ready"); }
    }

    void handle(String input) {
        if (marker == null || marker.getWidth() == 0) return;
        String action = command.accept(input, SystemClock.elapsedRealtime());
        stop.removeCallbacks(expire);
        say("Ready");
        int w = marker.getWidth(), h = marker.getHeight();
        int step = Math.max(1, w / (action.endsWith("little") ? 60 : action.endsWith("lot") ? 4 : 12));
        switch (action) {
            case "stop": finish(); return;
            case "cancel": return;
            case "center": center(); return;
            case "home": performGlobalAction(GLOBAL_ACTION_HOME); return;
            case "back": performGlobalAction(GLOBAL_ACTION_BACK); return;
            case "review": case "review long":
                hold = action.endsWith("long");
                say(hold ? "Confirm long press?" : "Confirm tap?");
                stop.postDelayed(expire, 8000);
                return;
            case "execute": gesture(x,y,x,y,hold ? 850 : 80); return;
            case "scroll down": gesture(w/2,h*3/4,w/2,h/4,420); return;
            case "scroll up": gesture(w/2,h/4,w/2,h*3/4,420); return;
            default:
                if (action.startsWith("open ")) { launch(action.substring(5)); return; }
                if (action.startsWith("up")) y -= step;
                else if (action.startsWith("down")) y += step;
                else if (action.startsWith("left")) x -= step;
                else if (action.startsWith("right")) x += step;
                else { say("Try again"); return; }
                x = Math.max(1, Math.min(w-1, x));
                y = Math.max(1, Math.min(h-1, y));
                marker.invalidate();
        }
    }

    private void gesture(int a,int b,int c,int d,int ms) {
        Path path = new Path();
        path.moveTo(a,b);
        if (a != c || b != d) path.lineTo(c,d);
        if (!dispatchGesture(new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path,0,ms)).build(),null,null))
            say("Gesture unavailable");
    }

    private void launch(String name) {
        Intent target = null;
        if (name.equals("camera")) target = new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA);
        else if (name.equals("whatsapp")) target = getPackageManager().getLaunchIntentForPackage("com.whatsapp");
        else {
            Intent list = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            for (ResolveInfo item : getPackageManager().queryIntentActivities(list, 0)) {
                if (!name.equals(item.loadLabel(getPackageManager()).toString().toLowerCase(Locale.ROOT))) continue;
                if (target != null) { say("Multiple matches"); return; }
                target = Intent.makeMainActivity(new ComponentName(item.activityInfo.packageName, item.activityInfo.name));
            }
        }
        if (target == null) { say("App unavailable"); return; }
        try { startActivity(target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
        catch (RuntimeException e) { say("Cannot open app"); }
    }
}
