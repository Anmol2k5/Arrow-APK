package dev.arrow.apk.drawing;

/** Pure layout/timeline arithmetic shared with the real native drawing view. */
public final class BoardGeometry {
  private BoardGeometry() {}
  public static float scale(int w, int h) {
    return w <= 0 || h <= 0 ? 0f : Math.min(w/640f,h/360f);
  }
  public static float offsetX(int w, float scale){return (w-640f*scale)*.5f;}
  public static float offsetY(int h, float scale){return (h-360f*scale)*.5f;}
  public static float labelTop(float requestedY, int textHeight){
    return Math.max(0f,Math.min(requestedY,360f-Math.max(0,textHeight)));
  }
  public static float fraction(double timeMs, double startMs, double durationMs){
    if(!Double.isFinite(timeMs)||!Double.isFinite(startMs)||!Double.isFinite(durationMs)||durationMs<=0)return 0f;
    return (float)Math.max(0,Math.min(1,(timeMs-startMs)/durationMs));
  }
}
