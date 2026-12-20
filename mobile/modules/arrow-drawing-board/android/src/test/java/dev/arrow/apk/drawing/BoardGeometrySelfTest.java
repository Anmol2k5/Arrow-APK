package dev.arrow.apk.drawing;

/** No Android classes: exercise the same geometry the runtime Canvas calls. */
public final class BoardGeometrySelfTest {
  private static void approx(float a, float b) {
    if(Math.abs(a-b)>0.0001f || !Float.isFinite(a))throw new AssertionError(a+" != "+b);
  }
  public static void main(String[] args){
    approx(BoardGeometry.scale(0,360),0);
    approx(BoardGeometry.scale(640,0),0);
    for(int[] size:new int[][]{{640,360},{320,180},{1080,1920},{2560,1080},{1,1},{720,720}}){
      float scale=BoardGeometry.scale(size[0],size[1]),x=BoardGeometry.offsetX(size[0],scale),y=BoardGeometry.offsetY(size[1],scale);
      if(x<-.0001f||y<-.0001f)throw new AssertionError("clipped origin");
      approx(x*2+640*scale,size[0]); approx(y*2+360*scale,size[1]);
      approx((x+640*scale*.5f),size[0]/2f); approx((y+360*scale*.5f),size[1]/2f);
    }
    approx(BoardGeometry.labelTop(350,50),310);
    approx(BoardGeometry.labelTop(180,28),180);
    approx(BoardGeometry.labelTop(-100,28),0);
    approx(BoardGeometry.labelTop(300,450),0);
    approx(BoardGeometry.fraction(999,1000,800),0); approx(BoardGeometry.fraction(1000,1000,800),0);
    approx(BoardGeometry.fraction(1400,1000,800),.5f); approx(BoardGeometry.fraction(1800,1000,800),1);
    approx(BoardGeometry.fraction(1E8,1000,800),1); approx(BoardGeometry.fraction(1200,1000,800),.25f);
    approx(BoardGeometry.fraction(Double.NaN,1000,800),0); approx(BoardGeometry.fraction(1200,1000,0),0);
    System.out.println("Board Geometry: fit, letterboxing, label bounds and cursor boundaries passed.");
  }
}
