package dev.arrow.apk;

final class WakeDockMath {
    static int bound(int offset,int room){return Math.max(0,Math.min(offset,room));}
    static boolean drag(float dx,float dy,int slop){return dx*dx+dy*dy>slop*slop;}
    static boolean right(int x,int room,boolean previous){
        return room<=0 ? previous : x>=room/2f;
    }

    static final class Spot {
        final int x,y;final boolean right;
        Spot(int x,int y,boolean right){this.x=x;this.y=y;this.right=right;}
    }
    /** Local safe-area coordinates (not screen coordinates), only while an already approved
     * pointer is shown. Candidate boxes never cover the protected target or leave the usable
     * area. Prefer the present edge on ties; refuse rather than cover the Stop button. */
    static Spot aside(int x,int y,boolean right,int roomX,int roomY,int width,int height,
                      int margin,int left,int top,int targetRight,int bottom){
        if(width<1||height<1||margin<0||roomX<0||roomY<0||targetRight<=left||bottom<=top||
           width+((long)roomX)>100000||height+((long)roomY)>100000||margin>1000||
           left< -100000||top< -100000||targetRight>100000||bottom>100000)return null;
        int l=left-margin,t=top-margin,r=targetRight+margin,b=bottom+margin;
        if(!intersects(x,y,width,height,l,t,r,b))return null;
        long best=Long.MAX_VALUE;Spot result=null;
        for(boolean side:new boolean[]{right,!right}){
            int nx=side?Math.max(0,roomX-margin):Math.min(roomX,margin);
            for(int pos:new int[]{y,t-height,b,0,roomY}){
                int ny=bound(pos,roomY);
                if(intersects(nx,ny,width,height,l,t,r,b))continue;
                long dx=(long)nx-x,dy=(long)ny-y,d=dx*dx+dy*dy;
                if(d<best){best=d;result=new Spot(nx,ny,side);}
            }
        }
        return result;
    }
    private static boolean intersects(int x,int y,int w,int h,int l,int t,int r,int b){
        return x<r&&y<b&&(long)x+w>l&&(long)y+h>t;
    }
}
