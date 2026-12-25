package dev.arrow.apk.drawing;
import java.nio.file.*;
import org.json.JSONObject;
/** Real size policy from the Android TextureView / CPU destination. Bounds on
 * app-owned bitmap pixels, not on GPU driver allocations, heap use or latency. */
public final class CaptureBoundsReceipt {
 private static void check(boolean ok){if(!ok)throw new AssertionError("Incorrect bitmap capture size");}
 public static void main(String[] args)throws Exception{
  for(int w:new int[]{1,51,160,239,721,970,1280,1281,2160,Integer.MAX_VALUE})for(int h:new int[]{1,63,160,277,923,1280,2249,Integer.MAX_VALUE})for(boolean thumb:new boolean[]{false,true}){
   var s=UniversalCaptureSize.of(w,h,thumb);int lim=thumb?160:1280;
   check(s.width>=1&&s.width<=Math.min(lim,w)&&s.height>=1&&s.height<=Math.min(lim,h));check(Math.max(s.width,s.height)==Math.min(Math.max(w,h),lim));
   if(Math.max(w,h)<=lim)check(s.width==w&&s.height==h);
  }
  check(UniversalCaptureSize.of(0,150,true)==null&&UniversalCaptureSize.of(190,0,false)==null);
  JSONObject r=new JSONObject().put("scope","Production size calculation, not measured Android memory or timing");
  for(int[] d:new int[][]{{1440,1440},{970,923},{96,72}}){
   var png=UniversalCaptureSize.of(d[0],d[1],false);var preview=UniversalCaptureSize.of(d[0],d[1],true);
   int old=png.width*png.height*4,thumb=preview.width*preview.height*4;
   // The old path also allocated the downscaled thumbnail for a larger source.
   int oldPeak=old+(png.width!=preview.width||png.height!=preview.height?thumb:0);
   r.put(d[0]+"x"+d[1],new JSONObject().put("pngWidth",png.width).put("pngHeight",png.height).put("thumbWidth",preview.width).put("thumbHeight",preview.height).put("oldAppBitmapBytes",oldPeak).put("newAppBitmapBytes",thumb).put("removedBytes",oldPeak-thumb));
  }
  Files.writeString(Path.of(args[0],"thumbnail-size-receipt.json"),r.toString(2));System.out.println(r.toString(2));
 }
}
