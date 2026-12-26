package dev.arrow.apk.drawing;

/** All dimensions are in available safe-window pixels, not always-on-top display pixels. */
final class UniversalCardGeometry {
    int left,top,width,height; final int w,h,button;
    private final float density;
    UniversalCardGeometry(int w,int h,float density){
        if(!Float.isFinite(density)||density<=0 || w<240*density || h<240*density)
            throw new IllegalArgumentException("insufficient safe display bounds");
        this.w=w;this.h=h;this.density=density;button=dp(48);resize(false,false);move(w-dp(12)-width,dp(12));
    }
    int dp(float n){return Math.round(n*density);}
    void resize(boolean compact,boolean large){
        width=Math.min(w,dp(compact?206:large?380:310));
        height=compact?button:Math.min((int)(h*.79f),dp(large?330:260));
        move(left,top);
    }
    void move(int x,int y){left=Math.max(0,Math.min(w-width,x));top=Math.max(0,Math.min(h-height,y));}
}
