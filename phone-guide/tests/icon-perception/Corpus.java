package dev.arrow.phone;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

public final class Corpus {
 public static void main(String[] args) throws Exception {
    int positive=0,correct=0,negative=0,falseLabels=0,wrong=0; java.util.ArrayList<Long> timings=new java.util.ArrayList<>();
    if(args.length==0) throw new AssertionError("No fixture images supplied");
    for(String path:args){
        File file=new File(path);
        String expected=file.getName().split("-")[0].toUpperCase(java.util.Locale.ROOT);
        BufferedImage glyph=ImageIO.read(file);
        if(glyph==null) throw new AssertionError("Not a decoded image: "+path);
        for(int size:new int[]{20,32})for(boolean dark:new boolean[]{false,true}){
            int pad=5;int w=size+2*pad;
            BufferedImage src=new BufferedImage(w,w,BufferedImage.TYPE_INT_RGB);
            Graphics2D g=src.createGraphics();g.setColor(Color.WHITE);g.fillRect(0,0,w,w);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(glyph,pad,pad,size,size,null);g.dispose();
            int[] pixels=src.getRGB(0,0,w,w,null,0,w);
            if(dark) for(int i=0;i<pixels.length;i++)pixels[i]^=0x00ffffff;
            IconPerception.Result r=IconPerception.classify(pixels,w,w);
            // Warm class initialization and omit decode/render. Not an end-to-end phone benchmark.
            for(int repeat=0;repeat<6;repeat++){
                long start=System.nanoTime();
                IconPerception.Result timed=IconPerception.classify(pixels,w,w);
                timings.add(System.nanoTime()-start);
                if(timed.glyph!=r.glyph)throw new AssertionError("Unstable classification");
            }
            if(expected.equals("UNKNOWN")){negative++;if(r.glyph!=IconPerception.Glyph.UNKNOWN)falseLabels++;}
            else{positive++;if(expected.equals(r.glyph.name()))correct++;else if(r.glyph!=IconPerception.Glyph.UNKNOWN)wrong++;}
            System.out.printf("%s %dpx %s => %s (%d%%)%n",file.getName(),size,dark?"dark":"light",r.glyph,r.similarity);
        }
    }
    System.out.printf("Positive: %d/%d correctly labelled; wrong labels: %d. Reject set: %d/%d abstained.%n",correct,positive,wrong,negative-falseLabels,negative);
    java.util.Collections.sort(timings);
    System.out.printf(java.util.Locale.ROOT,"Host classifier-only timing: %d samples, p50 %.3f ms, p95 %.3f ms (not a phone measurement).%n",
        timings.size(),timings.get(timings.size()/2)/1e6,timings.get((95*timings.size()-1)/100)/1e6);
    if(correct<positive*.60||wrong!=0||falseLabels!=0||positive<Integer.getInteger("icon.expectedPositive",24)||negative<24)throw new AssertionError("Quality floor not met");
 }
}
