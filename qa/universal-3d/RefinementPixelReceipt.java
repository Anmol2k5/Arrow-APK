package dev.arrow.apk.drawing;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;
import org.json.JSONObject;

/** Real Arrow mesh/CPU raster/project export checks, never physical GPU evidence. */
public final class RefinementPixelReceipt {
    public static void main(String[] args) throws Exception {
        final Path in=Path.of(args[0]),out=Path.of(args[1]); int[] baseline=null;int priorTriangles=0;
        String baselineGlb="";
        JSONObject receipt=new JSONObject().put("scope","Desktop JVM; same fixed camera; actual local editor and CPU fallback. Not an Android GPU test.");
        // Inspect the nose landing wheel on the authored civil airliner; fixed camera and
        // identical viewport for all three images (no selection outline/highlight).
        UniversalOrbit cam=new UniversalOrbit();cam.frame(5.35,-.57,0,1.04,false);
        for(String name:List.of("before","refined","undo")){
            String raw=Files.readString(in.resolve("detail-"+name+".json"));var scene=new UniversalPrepared(raw,1);
            byte[] glb=UniversalGlb.encodeForExport(raw,1);var guarded=UniversalAssetGuard.inspect(glb);
            String digest=HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(glb));
            var frame=UniversalPixelsSelfTest.render(scene,cam,false,0);int[] pix=frame.pixels.clone();
            int hub=0,delta=0;for(int i=0;i<pix.length;i++){
                if(frame.hits[i]>=0&&scene.nodes[frame.hits[i]].id.equals("noseWheel-hub1"))hub++;
                if(baseline!=null&&baseline[i]!=pix[i])delta++;
            }
            if(name.equals("before")){baseline=pix;priorTriangles=guarded.triangles;baselineGlb=digest;}
            if(name.equals("refined")&&(hub<12||delta<40||guarded.triangles<=priorTriangles))throw new AssertionError("No observed wheel/hub mesh refinement: "+hub+"/"+delta);
            if(name.equals("undo")&&(delta!=0||!baselineGlb.equals(digest)))throw new AssertionError("Undo did not restore the first export and image.");
            int n=UniversalSoftware.SIZE;BufferedImage img=new BufferedImage(n,n,BufferedImage.TYPE_INT_RGB);
            img.setRGB(0,0,n,n,pix,0,n);if(!ImageIO.write(img,"PNG",out.resolve("detail-"+name+".png").toFile()))throw new AssertionError("PNG encoder unavailable");
            Files.write(out.resolve("detail-"+name+".glb"),glb);
            receipt.put(name,new JSONObject().put("triangles",guarded.triangles).put("hubPickPixels",hub).put("pixelsChanged",delta).put("glbSha256",digest));
        }
        Files.writeString(out.resolve("detail-receipt.json"),receipt.toString(2));System.out.println(receipt.toString(2));
    }
}
