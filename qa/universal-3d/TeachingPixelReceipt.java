package dev.arrow.apk.drawing;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;
import org.json.JSONObject;

/** One fixed view across all three renders. The hypothetical must be pixel-identical;
 * an explicit winding edit must alter both exported geometry and winding pixels. */
public final class TeachingPixelReceipt {
 public static void main(String[] args) throws Exception {
  Path in=Path.of(args[0]),out=Path.of(args[1]);var camera=new UniversalOrbit();camera.frame(3,0,0,3.55,false);
  JSONObject result=new JSONObject().put("scope","Host JVM CPU renderer. Not a device GPU or spoken-audio test.");
  int[] baseline=null,priorHits=null;int priorId=-1;byte[] baseGlb=null;
  for(String tag:List.of("before","hypothetical","applied")){
   String raw=Files.readString(in.resolve("lesson-"+tag+".json"));var scene=new UniversalPrepared(raw,1);var frame=UniversalPixelsSelfTest.render(scene,camera,false,0);
   byte[] glb=UniversalGlb.encodeForExport(raw,1);var info=UniversalAssetGuard.inspect(glb);
   int id=-1;for(int i=0;i<scene.nodes.length;i++)if(scene.nodes[i].id.equals("secondaryCoil"))id=i;
   if(id<0)throw new AssertionError("Secondary coil missing");int changed=0,winding=0,coverage=0;
   for(int i=0;i<frame.pixels.length;i++){if(frame.hits[i]==id)coverage++;if(baseline!=null&&baseline[i]!=frame.pixels[i]){changed++;if(frame.hits[i]==id||priorHits[i]==priorId)winding++;}}
   if(tag.equals("before")){baseline=frame.pixels.clone();priorHits=frame.hits.clone();priorId=id;baseGlb=glb;}
   if(tag.equals("hypothetical")&&(changed!=0||!Arrays.equals(glb,baseGlb)))throw new AssertionError("Answer changed the scene");
   if(tag.equals("applied")&&(winding<20||Arrays.equals(glb,baseGlb)||scene.nodes[id].turns!=8))throw new AssertionError("Explicit parameter edit has no visible coil change");
   if(coverage<30)throw new AssertionError("No visible winding");int n=UniversalSoftware.SIZE;BufferedImage image=new BufferedImage(n,n,BufferedImage.TYPE_INT_RGB);image.setRGB(0,0,n,n,frame.pixels,0,n);if(!ImageIO.write(image,"PNG",out.resolve("lesson-"+tag+".png").toFile()))throw new AssertionError("PNG failed");
   Files.write(out.resolve("lesson-"+tag+".glb"),glb);result.put(tag,new JSONObject().put("visibleCoilPixels",coverage).put("coilPixelsChanged",winding).put("allPixelsChanged",changed).put("turns",scene.nodes[id].turns).put("triangles",info.triangles));
  }
  Files.writeString(out.resolve("lesson-receipt.json"),result.toString(2));System.out.println(result.toString(2));
 }
}
