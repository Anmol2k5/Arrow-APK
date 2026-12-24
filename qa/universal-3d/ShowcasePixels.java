package dev.arrow.apk.drawing;

import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.*;
import java.util.Arrays;
import javax.imageio.ImageIO;
import org.json.JSONObject;

/** HOST ONLY. Exercise the actual app's projection, mesh, transform and fallback pixels for
 * each bundled lesson. Not Android UI, not Filament, not a physical-device benchmark. */
public final class ShowcasePixels {
    private static void check(boolean cond,String problem) { if(!cond)throw new AssertionError(problem); }
    public static void main(String[] argv) throws Exception {
        Path source=Paths.get(argv[0]),dest=Paths.get(argv[1]);Files.createDirectories(dest);
        File[] scenes=source.toFile().listFiles(f->f.getName().matches("[a-zA-Z][a-zA-Z0-9]*[.]json"));
        check(scenes!=null && scenes.length>=16,"showcase fixtures missing");
        Arrays.sort(scenes);
        final int card=250, header=70, row=280, cols=4;
        BufferedImage sheet=new BufferedImage(card*cols,header+row*((scenes.length+cols-1)/cols)+22,BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g=sheet.createGraphics();
        g.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING,java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(new java.awt.Color(0x121A28));g.fillRect(0,0,sheet.getWidth(),sheet.getHeight());
        g.setColor(new java.awt.Color(0xF0F4FB));g.setFont(new java.awt.Font("SansSerif",java.awt.Font.BOLD,23));
        g.drawString("Arrow 3D  |  Offline teaching scenes",14,32);
        g.setFont(new java.awt.Font("SansSerif",java.awt.Font.PLAIN,14));g.setColor(new java.awt.Color(0xB5C4D9));
        g.drawString("Actual app software-renderer pixels, captured on a desktop JVM. Not Android GPU screenshots.",14,54);
        int cell=0;org.json.JSONArray metrics=new org.json.JSONArray();
        for(File input:scenes) {
            String raw=Files.readString(input.toPath()),id=new JSONObject(raw).getString("id");
            long prepareStart=System.nanoTime();
            UniversalPrepared scene=new UniversalPrepared(raw,1);long prepareNs=System.nanoTime()-prepareStart;
            UniversalOrbit orbit=new UniversalOrbit();
            orbit.frame(scene.center[0],scene.center[1],scene.center[2],scene.radius,false);
            // Exercise the same public pose, camera transform, and CPU raster used in the app.
            UniversalSoftware pixels=UniversalPixelsSelfTest.render(scene,orbit,false,0);
            int n=UniversalSoftware.SIZE,seen=0; java.util.Set<Integer> colors=new java.util.HashSet<>();
            for(int i=0;i<n*n;i++)if(pixels.hits[i]>=0){seen++; colors.add(pixels.pixels[i]);}
            check(seen>50 && colors.size()>=4,id+" rendered blank/monochrome");
            BufferedImage pic=new BufferedImage(n,n,BufferedImage.TYPE_INT_RGB);
            pic.setRGB(0,0,n,n,pixels.pixels,0,n);
            check(ImageIO.write(pic,"PNG",dest.resolve(id+".png").toFile()),"no PNG writer");
            int x=12+card*(cell%cols),y=header+row*(cell/cols);cell++;
            g.drawImage(pic,x,y,null);g.setColor(new java.awt.Color(0xF0F4FB));
            g.setFont(new java.awt.Font("SansSerif",java.awt.Font.BOLD,14));
            g.drawString(new JSONObject(raw).getString("title"),x,y+n+20);
            g.setColor(new java.awt.Color(0xB5C4D9));g.setFont(new java.awt.Font("SansSerif",java.awt.Font.PLAIN,13));
            g.drawString(scene.nodes.length+" scene parts",x,y+n+39);
            // Six fixed poses on precisely the shipped renderer. Measurements include Java
            // raster-buffer allocation, not screen presentation. No FPS/device or heap claims.
            long[] samples=new long[6];
            for(int k=0;k<samples.length;k++){
                long started=System.nanoTime();
                UniversalSoftware sample=UniversalPixelsSelfTest.render(scene,orbit,false,k*.1);
                samples[k]=System.nanoTime()-started;
                check(sample.pixels.length==n*n,id+" raster size");
            }
            Arrays.sort(samples);
            long exportStart=System.nanoTime();
            byte[] glb=UniversalGlb.encodeForExport(raw,1);
            Files.write(dest.resolve(id+".glb"),glb);
            long exportNs=System.nanoTime()-exportStart;long reopenStart=System.nanoTime();
            // Round-trip every displayed model through the exact guarded Android picker ingress.
            UniversalAssetGuard.Verified reopened=UniversalAssetGuard.inspect(Files.readAllBytes(dest.resolve(id+".glb")));
            long reopenNs=System.nanoTime()-reopenStart;
            check(reopened.meshes>0&&reopened.triangles>0&&UniversalAssetGuard.inspect(reopened.glb).triangles==reopened.triangles,id+" export round-trip failed");
            metrics.put(new JSONObject().put("scene",id).put("parts",scene.nodes.length).put("meshes",reopened.meshes)
                .put("triangles",reopened.triangles).put("glb_bytes",glb.length).put("prepare_us",prepareNs/1000)
                .put("raster_six_sample_middle_pair_mean_us",(samples[2]+samples[3])/2000)
                .put("raster_six_sample_max_us",samples[5]/1000).put("encode_and_write_glb_us",exportNs/1000)
                .put("read_and_validate_glb_us",reopenNs/1000));
            System.out.printf("Host CPU fallback %-12s nodes=%3d coveredPixels=%5d colors=%4d exportedGlbBytes=%d%n",id,scene.nodes.length,seen,colors.size(),glb.length);
        }
        Files.writeString(dest.resolve("scene-complexity-host.json"),new JSONObject()
            .put("scope","single host JVM, medium detail, bundled synthetic scenes; six CPU raster poses; not Android FPS, GPU, RAM peak, or physical storage timings")
            .put("scenes",metrics).toString(2)+"\n");
        g.dispose();
        check(ImageIO.write(sheet,"PNG",dest.resolve("showcase-cpu-fallback.png").toFile()),"no PNG writer");
    }
}
