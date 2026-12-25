package dev.arrow.apk.drawing;

import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;
import org.json.JSONObject;

/** Host CPU rendering and real GLB output, not an Android Filament or Files receipt. */
public final class AircraftColorReceipt {
    private static void check(boolean ok,String reason){if(!ok)throw new AssertionError(reason);}
    public static void main(String[] args)throws Exception{
        Path src=Path.of(args[0]),out=Path.of(args[1]);UniversalOrbit orbit=new UniversalOrbit();
        int[] base=null,ids=null;byte[] baseGlb=null;int triangles=0;
        JSONObject evidence=new JSONObject().put("scope","Host JVM; production editor/CPU rasterizer/GLB. No Android GPU or SAF claim.");
        for(String name:List.of("original","blue","undo")){
            String raw=Files.readString(src.resolve("aircraft-"+name+".json"));UniversalPrepared scene=new UniversalPrepared(raw,1);
            if(base==null)orbit.frame(scene.center[0],scene.center[1],scene.center[2],scene.radius,false);
            var frame=UniversalPixelsSelfTest.render(scene,orbit,false,0);
            byte[] glb=UniversalGlb.encodeForExport(raw,1);var asset=UniversalAssetGuard.inspect(glb);
            if(base==null){base=frame.pixels.clone();ids=frame.hits.clone();baseGlb=glb;triangles=asset.triangles;}
            int covered=0,changed=0,blue=0;
            for(int i=0;i<base.length;i++){
                check(frame.hits[i]==ids[i],"Paint changed geometry/visibility/object IDs");
                if(ids[i]<0){check(base[i]==frame.pixels[i],"Background changed instead of model");continue;}
                ++covered;int c=frame.pixels[i];if(c!=base[i])++changed;
                if((c&255)>((c>>8)&255)&&(c&255)>((c>>16)&255))++blue;
            }
            check(asset.triangles==triangles&&covered>300,"Geometry changed or too few visible pixels");
            if(name.equals("blue"))check(changed>covered/2&&blue>covered*0.9&&!Arrays.equals(baseGlb,glb),"Pixels/material failed to change");
            if(name.equals("undo"))check(changed==0&&Arrays.equals(baseGlb,glb),"Undo failed deterministic pixels and export");
            int n=UniversalSoftware.SIZE;var image=new BufferedImage(n,n,BufferedImage.TYPE_INT_RGB);image.setRGB(0,0,n,n,frame.pixels,0,n);
            check(ImageIO.write(image,"png",out.resolve("aircraft-"+name+".png").toFile()),"PNG encoder unavailable");
            Files.write(out.resolve("aircraft-"+name+".glb"),glb);
            evidence.put(name,new JSONObject().put("coveredPixels",covered).put("changedPixels",changed).put("blueDominantPixels",blue).put("triangles",triangles));
        }
        Files.writeString(out.resolve("aircraft-color-receipt.json"),evidence.toString(2));System.out.println(evidence.toString(2));
    }
}
