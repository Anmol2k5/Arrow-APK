package dev.arrow.phone;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** Independent test art, evaluated after the targeted matcher is fixed.
 * Focused MORE-vs-confounders evaluation, not whole-classifier accuracy. */
public final class MoreHoldout {
    public static void main(String... args) throws Exception {
        for(String path:args){
            File file=new File(path);
            BufferedImage asset=ImageIO.read(file);
            if(asset==null)throw new IllegalArgumentException("Unreadable fixture");
            String expected=file.getName().startsWith("MORE-")?"MORE":"NOT_MORE";
            for(int size:new int[]{17,26,39})for(boolean dark:new boolean[]{false,true})for(boolean muted:new boolean[]{false,true}){
                int pad=size/2+5,w=size+2*pad,h=w+4;
                BufferedImage canvas=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);
                Graphics2D painter=canvas.createGraphics();
                painter.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                painter.drawImage(asset,pad+1,pad-2,size,size,null);painter.dispose();
                int[] pixels=canvas.getRGB(0,0,w,h,null,0,w);
                int bg=dark?0xff25282c:0xfff0efeb;
                int ink=muted?(dark?0xff64676a:0xffb1b0ab):(dark?0xffe9e4d9:0xff252629);
                for(int i=0;i<pixels.length;i++){
                    int alpha=pixels[i]>>>24;
                    int rgb=0xff000000;
                    for(int shift=0;shift<24;shift+=8){
                        int a=(bg>>>shift)&255,b=(ink>>>shift)&255;
                        rgb|=((a*(255-alpha)+b*alpha+127)/255)<<shift;
                    }
                    pixels[i]=rgb;
                }
                var r=IconPerception.classify(pixels,w,h);
                System.out.printf("%s|%s|%s|%s%n",file.getName(),size+(dark?"_dark":"_light")+(muted?"_muted":"_strong"),expected,r.glyph.name());
            }
        }
    }
}
