import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.HashSet;
import javax.imageio.*;
import javax.imageio.stream.ImageInputStream;

/** Verify the synthetic PNG pulled from the disposable Android Downloads provider. No app decoder. */
class CheckExportPng {
    public static void main(String[] argv) throws Exception {
        Path file=Path.of(argv[0]);if(Files.size(file)>5_000_000L)throw new AssertionError("PNG byte limit");
        try(ImageInputStream in=ImageIO.createImageInputStream(file.toFile())) {
            var iter=ImageIO.getImageReadersByFormatName("png");var reader=iter.next();
            try{
                reader.setInput(in);int w=reader.getWidth(0),h=reader.getHeight(0);
                if(w<16||h<16||w>1280||h>1280)throw new AssertionError("unexpected PNG dimensions");
                BufferedImage image=reader.read(0);int bg=image.getRGB(0,0),different=0,opaque=0;
                var colors=new HashSet<Integer>();
                for(int y=0;y<h;y++)for(int x=0;x<w;x++){
                    int p=image.getRGB(x,y); if((p>>>24)==255)opaque++;
                    if(colors.size()<64)colors.add(p&0x00f8f8f8);
                    if(Math.abs((p&255)-(bg&255))+Math.abs(((p>>8)&255)-((bg>>8)&255))+
                       Math.abs(((p>>16)&255)-((bg>>16)&255))>48)different++;
                }
                if(colors.size()<=8||different<w*h/200||opaque<w*h/4)throw new AssertionError("blank/clipped exported model");
                System.out.printf("Independent ImageIO decoded PNG: %dx%d, changed pixels %d, opaque %d.%n",w,h,different,opaque);
            }finally{reader.dispose();}
        }
    }
}
