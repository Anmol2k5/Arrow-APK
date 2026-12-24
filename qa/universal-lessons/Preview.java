package dev.arrow.apk.drawing;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import javax.imageio.ImageIO;
/** Reproducible host contact sheet from the *production* offline software rendering path.
 * This is intentionally not an Android screenshot or a Filament/GPU benchmark. */
public class Preview {
    private static final String[] IDS={"airplane","jetEngine","power","attention","solar","fourStroke","heart","motor",
        "parabola","wave","pendulum","refraction","vectors","lattice","molecule","surface"};
    private static final String[] NAMES={"Passenger airliner","Civil turbofan cutaway","AC transformer","Self-attention",
        "Solar system","Four-stroke mechanism","Heart circulation","Electric motor","Parabola and tangent","Wave phase",
        "Pendulum","Refraction","Vector addition","Cubic lattice","Methane","Saddle surface"};
    public static void main(String[] args)throws Exception{
        Path src=Path.of(args[0]),out=Path.of(args[1]);int size=UniversalSoftware.SIZE;
        BufferedImage sheet=new BufferedImage(4*size,4*(size+26)+34,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=sheet.createGraphics();g.setColor(new Color(0x111923));g.fillRect(0,0,sheet.getWidth(),sheet.getHeight());
        g.setColor(Color.WHITE);g.setFont(new Font("Dialog",Font.BOLD,15));g.drawString("Arrow 3D  |  Production software renderer on JVM  |  not a device screenshot",12,23);
        for(int j=0;j<IDS.length;j++){
            String id=IDS[j],json=Files.readString(src.resolve(id+".json"));
            UniversalPrepared model=new UniversalPrepared(json,0);model.evaluate(.2);
            UniversalOrbit orbit=new UniversalOrbit();orbit.frame(model.center[0],model.center[1],model.center[2],model.radius,false);
            orbit.zoom(1.10);
            if(id.equals("airplane"))orbit.pitch=.39;if(id.equals("solar"))orbit.pitch=.62;
            if(id.equals("heart")||id.equals("attention")||id.equals("fourStroke")){orbit.yaw=.28;orbit.pitch=.16;}
            float[] vp=new float[16];UniversalMatrices.camera(vp,new float[16],new float[16],orbit,1,.001,model.radius*64,false,new double[3]);
            float[][] clips=new float[model.nodes.length][16];for(int i=0;i<clips.length;i++)UniversalMatrices.multiply(clips[i],vp,model.nodes[i].world);
            UniversalSoftware raster=new UniversalSoftware();raster.render(model,clips);int seen=0;
            for(int hit:raster.hits)if(hit>=0)seen++;
            if(seen<size*size/500)throw new AssertionError(id+" rendered too few pixels: "+seen);
            BufferedImage tile=new BufferedImage(size,size,BufferedImage.TYPE_INT_RGB);tile.setRGB(0,0,size,size,raster.pixels,0,size);
            int x=(j%4)*size,y=34+(j/4)*(size+26);g.drawImage(tile,x,y,null);
            g.setColor(new Color(0xD6E7F4));g.setFont(new Font("Dialog",Font.PLAIN,13));g.drawString(NAMES[j],x+10,y+size+18);
            System.out.println(id+" "+model.nodes.length+" nodes; "+seen+" hittable pixels");
        }g.dispose(); ImageIO.write(sheet,"PNG",out.toFile());
    }
}
