package dev.arrow.apk;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

/** Original Arrow face. The recognizer supplies levels; this view never opens the mic. */
final class WakeFace extends View {
    enum Phase { IDLE, PREPARING, LISTENING, THINKING, REVIEW, COUNTDOWN, PAUSED, EXECUTING, SUCCESS, ERROR, RESULT }
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Shader shell = new LinearGradient(9, 8, 42, 44,
        0xffbeaaff, 0xff7152ed, Shader.TileMode.CLAMP);
    private Phase phase = Phase.IDLE;
    private long since = SystemClock.uptimeMillis();
    private float level, energy;
    private boolean dragging;
    private final Runnable tick = this::invalidate;

    WakeFace(Context context) {
        super(context);
        setClickable(true);
        setFocusable(true);
        paint.setStrokeCap(Paint.Cap.ROUND);
    }

    void phase(Phase next) {
        if (next == phase) return;
        phase = next;
        since = SystemClock.uptimeMillis();
        level = energy = 0;
        invalidate();
    }

    void amplitude(float db) {
        if (phase == Phase.LISTENING && Float.isFinite(db))
            level = Math.max(0f, Math.min(1f, (db + 2) / 12f));
    }

    void dragging(boolean active) {
        dragging = active;
        invalidate();
    }

    @Override public CharSequence getAccessibilityClassName() { return "android.widget.Button"; }

    @Override public void onVisibilityAggregated(boolean visible) {
        super.onVisibilityAggregated(visible);
        if (visible) invalidate(); else removeCallbacks(tick);
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(tick);
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas c) {
        removeCallbacks(tick);
        boolean animate = ValueAnimator.areAnimatorsEnabled() && isShown() && !dragging;
        long elapsed = animate ? SystemClock.uptimeMillis() - since : 0;
        float t = elapsed / 1000f;
        boolean listening = phase == Phase.LISTENING;
        boolean busy = phase == Phase.PREPARING || phase == Phase.THINKING;
        boolean executing = phase == Phase.EXECUTING;
        boolean paused = phase == Phase.PAUSED;
        boolean review = phase == Phase.REVIEW;
        int accent = phase==Phase.SUCCESS ? 0xff68f4d6 : phase==Phase.ERROR ? 0xffff817c : review ? 0xffffd38a : paused ? 0xffffad99 : listening ? 0xff68f4d6 : 0xffc4b4ff;
        c.save();
        c.scale(getWidth()/52f, getHeight()/52f);
        energy += (level - energy) * (level > energy ? .6f : .2f);
        level *= .84f;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2);
        paint.setColor(accent);
        if (listening) {
            paint.setAlpha(animate ? 120 + (int)(130 * energy) : 225);
            c.drawCircle(26, 26, animate ? 21 + 3 * energy : 22, paint);
        } else if (phase == Phase.COUNTDOWN && animate) {
            c.drawArc(3, 3, 49, 49, -90, 360 * Math.max(0f, 1f - (float)elapsed / BuddyRoute.COUNTDOWN_MS), false, paint);
        } else if (busy) {
            c.drawArc(3, 3, 49, 49, -90 + t * 245, 110, false, paint);
        }
        c.rotate(dragging ? 9 : -7, 26, 26);
        if (busy) c.translate(0, (float)Math.sin(t*5)*1.3f);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(accent);
        if (!review && !listening && !paused && phase!=Phase.SUCCESS && phase!=Phase.ERROR) paint.setShader(shell);
        c.drawRoundRect(7, 10, 45, 42, 14, 14, paint);
        paint.setShader(null);
        paint.setColor(0xff191532);
        c.drawRoundRect(10, 13, 42, 39, 12, 12, paint);
        paint.setColor(0xfffaf8ff);
        long cycle = elapsed % 4500;
        if (phase==Phase.SUCCESS || phase==Phase.ERROR || executing) {
            paint.setStrokeWidth(3);
            if(executing){
                float x=24+(float)Math.sin(t*6)*4;
                c.drawLine(x-3,20,x+4,26,paint);
                c.drawLine(x+4,26,x-3,32,paint);
            }else if(phase==Phase.SUCCESS){
                c.drawLine(18,26,24,32,paint);
                c.drawLine(24,32,35,20,paint);
            }else{
                c.drawLine(20,20,32,32,paint);
                c.drawLine(20,32,32,20,paint);
            }
        } else if (review) {
            // Static hourglass: a real tap is pending, not work in progress.
            paint.setStrokeWidth(2);
            c.drawLine(20,20,32,20,paint);c.drawLine(20,32,32,32,paint);
            c.drawLine(20,20,32,32,paint);c.drawLine(32,20,20,32,paint);
        } else if (busy) {
            for (int i=0; i<3; ++i)
                c.drawCircle(18+i*8,26-(float)Math.sin(t*7-i)*2,2.4f,paint);
        } else if (listening) {
            for (int i=-2; i<=2; ++i) {
                float h = 2 + (3-Math.abs(i)) * (animate ? .75f + energy * 1.9f : 1.6f);
                c.drawRoundRect(24.5f+i*5,26-h,27.5f+i*5,26+h,1.5f,1.5f,paint);
            }
        } else {
            float h = paused ? 1.2f : Math.min(5,1+Math.abs(cycle-4390)/18f);
            c.drawRoundRect(17,26-h,22,26+h,2.5f,2.5f,paint);
            c.drawRoundRect(30,26-h,35,26+h,2.5f,2.5f,paint);
        }
        c.restore();
        if (animate && isAttachedToWindow() && getWindowVisibility()==VISIBLE && !paused) {
            // Sleep between blinks. No permanent idle animation loop at display refresh rate.
            if (executing || busy || listening || (phase == Phase.COUNTDOWN && elapsed < BuddyRoute.COUNTDOWN_MS))
                postDelayed(tick, 33);
            else if (phase == Phase.IDLE)
                postDelayed(tick, cycle < 4310 ? 4310-cycle : 30);
        }
    }
}
