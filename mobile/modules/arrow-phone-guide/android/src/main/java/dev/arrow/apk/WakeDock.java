package dev.arrow.apk;

import android.animation.ValueAnimator;
import android.graphics.Insets;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowMetrics;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Position relative to the usable display. The face stays on the outside
 * so expanding a caption at either edge cannot push it off screen. */
final class WakeDock implements View.OnTouchListener {
    private final WindowManager wm;
    private final WindowManager.LayoutParams params;
    private final LinearLayout bar;
    private final WakeFace face;
    private final TextView caption, stop;
    private final int slop, margin;
    private int roomX, roomY, originX, originY;
    private float downX, downY, vertical = -1;
    private boolean right = true, moved, tracking, longPressed;
    private final Runnable hold=this::held;
    private void held(){
        if(tracking&&!moved&&face.isAttachedToWindow())longPressed=face.performLongClick();
    }
    private ValueAnimator snap;

    WakeDock(WindowManager wm, WindowManager.LayoutParams params, LinearLayout bar,
             WakeFace face, TextView caption, TextView stop) {
        this.wm=wm;
        this.params=params;
        this.bar=bar;
        this.face=face;
        this.caption=caption;
        this.stop=stop;
        slop=ViewConfiguration.get(bar.getContext()).getScaledTouchSlop();
        margin=dp(8);
        params.gravity=Gravity.TOP|Gravity.LEFT;
        params.setFitInsetsTypes(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
        bar.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        face.setOnTouchListener(this);
        bar.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->resize());
        bar.setOnApplyWindowInsetsListener((v,insets)->{
            v.post(this::resize);
            return insets;
        });
        params.x=Math.max(0,wm.getCurrentWindowMetrics().getBounds().width()-dp(120));
        params.y=dp(64);
    }
    private int dp(int n){return Math.round(n*bar.getResources().getDisplayMetrics().density);}
    private void resize(){
        if(!bar.isAttachedToWindow())return;
        WindowMetrics metrics=wm.getCurrentWindowMetrics();
        Insets safe=metrics.getWindowInsets().getInsetsIgnoringVisibility(
            WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
        int width=metrics.getBounds().width()-safe.left-safe.right;
        int ime=metrics.getWindowInsets().getInsets(WindowInsets.Type.ime()).bottom;
        int height=metrics.getBounds().height()-safe.top-Math.max(safe.bottom,ime);
        int maxWidth=Math.min(dp(212),Math.max(0,width-face.getWidth()-stop.getWidth()-2*margin));
        if(caption.getMaxWidth()!=maxWidth)caption.setMaxWidth(maxWidth);
        int nextX=Math.max(0,width-bar.getWidth());
        int nextY=Math.max(0,height-bar.getHeight());
        if(nextX==roomX && nextY==roomY && vertical>=0)return;
        roomX=nextX;
        roomY=nextY;
        if(vertical<0)vertical=Math.min(1f,dp(64)/(float)Math.max(1,roomY));
        if(!tracking){
            cancelSnap();
            move(edge(),Math.round(vertical*roomY));
        }
    }
    private int edge(){return right?Math.max(0,roomX-margin):Math.min(roomX,margin);}
    private void move(int x,int y){
        int nextX=WakeDockMath.bound(x,roomX), nextY=WakeDockMath.bound(y,roomY);
        if(!bar.isAttachedToWindow() || (nextX==params.x && nextY==params.y))return;
        params.x=nextX;
        params.y=nextY;
        try{wm.updateViewLayout(bar,params);}
        catch(IllegalArgumentException | WindowManager.BadTokenException ignored){cancelSnap();}
    }
    boolean moveSide(){
        if(tracking||!bar.isAttachedToWindow()||roomX<=0)return false;
        cancelSnap();right=!right;
        bar.setLayoutDirection(right?View.LAYOUT_DIRECTION_RTL:View.LAYOUT_DIRECTION_LTR);
        move(edge(),params.y);return true;
    }
    void aside(int displayId,int left,int top,int rightBound,int bottom){
        if(tracking||!bar.isAttachedToWindow()||!bar.isShown()||bar.getDisplay()==null||
           bar.getDisplay().getDisplayId()!=displayId||caption.isPressed()||stop.isPressed()||face.isPressed())return;
        int[] at=new int[2];bar.getLocationOnScreen(at);
        // LayoutParams use the inset-adjusted overlay origin. Pointer bounds use screen pixels.
        int ox=at[0]-params.x,oy=at[1]-params.y;
        WakeDockMath.Spot target=WakeDockMath.aside(params.x,params.y,right,roomX,roomY,
            bar.getWidth(),bar.getHeight(),margin,left-ox,top-oy,rightBound-ox,bottom-oy);
        if(target==null)return;
        cancelSnap();right=target.right;
        bar.setLayoutDirection(right?View.LAYOUT_DIRECTION_RTL:View.LAYOUT_DIRECTION_LTR);
        if(roomY>0)vertical=target.y/(float)roomY;
        move(target.x,target.y);
    }
    private void cancelSnap(){
        if(snap!=null){snap.cancel();snap=null;}
    }
    void close(){
        face.removeCallbacks(hold);
        tracking=false;
        cancelSnap();
        face.setOnTouchListener(null);
    }
    private void dock(){
        right=WakeDockMath.right(params.x,roomX,right);
        bar.setLayoutDirection(right?View.LAYOUT_DIRECTION_RTL:View.LAYOUT_DIRECTION_LTR);
        if(roomY>0)vertical=params.y/(float)roomY;
        if(!ValueAnimator.areAnimatorsEnabled()){move(edge(),params.y);return;}
        snap=ValueAnimator.ofInt(params.x,edge());
        snap.setDuration(210);
        snap.addUpdateListener(a->move((int)a.getAnimatedValue(),params.y));
        snap.start();
    }
    @Override public boolean onTouch(View v, MotionEvent event){
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){
            cancelSnap();
            tracking=true;
            longPressed=false;
            moved=false;
            face.postDelayed(hold,ViewConfiguration.getLongPressTimeout());
            originX=params.x;originY=params.y;
            downX=event.getRawX();downY=event.getRawY();
            return true;
        }
        if(!tracking)return true;
        if(action==MotionEvent.ACTION_CANCEL || event.getPointerCount()!=1){
            face.removeCallbacks(hold);
            tracking=false;
            face.dragging(false);
            dock();
            return true;
        }
        float dx=event.getRawX()-downX,dy=event.getRawY()-downY;
        moved |= WakeDockMath.drag(dx,dy,slop);
        if(moved&&!longPressed){
            face.removeCallbacks(hold);
            face.dragging(true);
            move(originX+Math.round(dx),originY+Math.round(dy));
        }
        if(action==MotionEvent.ACTION_UP){
            face.removeCallbacks(hold);
            tracking=false;
            face.dragging(false);
            dock();
            if(!moved&&!longPressed)v.performClick();
            if(longPressed)bar.post(this::resize);
        }
        return true;
    }
}
