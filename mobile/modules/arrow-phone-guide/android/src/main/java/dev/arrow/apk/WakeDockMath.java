package dev.arrow.apk;

final class WakeDockMath {
    static int bound(int offset,int room){return Math.max(0,Math.min(offset,room));}
    static boolean drag(float dx,float dy,int slop){return dx*dx+dy*dy>slop*slop;}
    static boolean right(int x,int room,boolean previous){
        return room<=0 ? previous : x>=room/2f;
    }
}
