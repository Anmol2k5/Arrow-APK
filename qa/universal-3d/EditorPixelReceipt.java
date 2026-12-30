package dev.arrow.apk.drawing;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;
import org.json.JSONObject;
/** Host-only CPU fallback: rendered evidence of actual edit commands; no GPU/device assertion. */
public final class EditorPixelReceipt {
 record Frame(int[] pixels,Map<String,Integer> hits,int triangles,int bytes){}
 static void check(boolean b,String message){if(!b)throw new AssertionError(message);}
 public static void main(String[] args)throws Exception{
  Path work=Path.of(args[0]),out=Path.of(args[1]);Map<String,Frame> images=new LinkedHashMap<>();JSONObject report=new JSONObject();
  UniversalOrbit cam=new UniversalOrbit();cam.frame(.55,0,0,3.1,false);
  for(String state:List.of("original","section","isolate","restored","rotated","grouped","dimension","dimensionUndo")){
   String json=Files.readString(work.resolve(state+".json"));UniversalPrepared scene=new UniversalPrepared(json,1);
   var buffer=UniversalPixelsSelfTest.render(scene,cam,false,0);Map<String,Integer> hits=new TreeMap<>();
   for(int h:buffer.hits)if(h>=0)hits.merge(scene.nodes[h].id,1,Integer::sum);
   int n=UniversalSoftware.SIZE;BufferedImage pic=new BufferedImage(n,n,BufferedImage.TYPE_INT_RGB);
   pic.setRGB(0,0,n,n,buffer.pixels,0,n);check(ImageIO.write(pic,"PNG",out.resolve("edit-"+state+".png").toFile()),"PNG writer");
   byte[] bytes=UniversalGlb.encodeForExport(json,1);var accepted=UniversalAssetGuard.inspect(bytes);
   check(accepted.triangles>0,"roundtrip triangles missing");Files.write(out.resolve("edit-"+state+".glb"),bytes);
   images.put(state,new Frame(buffer.pixels.clone(),hits,accepted.triangles,bytes.length));
   report.put(state,new JSONObject().put("pickPixelsByStableId",new JSONObject(hits)).put("roundtripTriangles",accepted.triangles).put("exportBytes",bytes.length));
  }
  var base=images.get("original");var section=images.get("section");var isolated=images.get("isolate");
  check(base.hits.getOrDefault("core",0)==0&&base.hits.getOrDefault("marker",0)>10,"enclosed core/external marker");
  check(section.hits.getOrDefault("core",0)>20,"quarter section did not visibly expose internal core");
  check(isolated.hits.getOrDefault("core",0)>20&&isolated.hits.size()==1,"isolation did not change pick targets");
  for(String k:List.of("restored","grouped","dimensionUndo"))check(Arrays.equals(base.pixels,images.get(k).pixels),k+" changed original image");
  check(!Arrays.equals(base.pixels,images.get("rotated").pixels),"rigid group rotation did not move geometry");
  var stretched=images.get("dimension");
  check(stretched.hits.getOrDefault("marker",0)>base.hits.get("marker"),"widened mesh must cover additional actual CPU pick pixels");
  check(stretched.triangles==base.triangles,"scale-only edit must not allocate extra geometry");
  report.put("evidenceScope","Desktop JVM, production CPU fallback and guarded GLB round-trip; not Android GPU or touch verification");
  Files.writeString(out.resolve("edit-receipt.json"),report.toString(2));System.out.println(report.toString(2));
 }
}
