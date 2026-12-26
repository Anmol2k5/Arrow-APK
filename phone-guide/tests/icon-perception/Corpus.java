package dev.arrow.phone;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

public final class Corpus {
 public static void main(String[] args) throws Exception {
    java.util.Set<String> missed=new java.util.TreeSet<>();
    java.util.Set<String> hits=new java.util.HashSet<>();
    int positive=0,correct=0,negative=0,falseLabels=0,wrong=0; java.util.ArrayList<Long> timings=new java.util.ArrayList<>();
    if(args.length==0) throw new AssertionError("No fixture images supplied");
    for(String path:args){
        File file=new File(path);
        String expected=file.getName().split("-")[0].toUpperCase(java.util.Locale.ROOT);
        if(!"UNKNOWN".equals(expected))missed.add(expected);
        BufferedImage glyph=ImageIO.read(file);
        if(glyph==null) throw new AssertionError("Not a decoded image: "+path);
        boolean muted=Boolean.getBoolean("icon.mutedCorpus");
        for(int variant=0;variant<6;variant++){
            int size=(muted?new int[]{18,18,24,24,42,42}:new int[]{20,20,32,32,28,28})[variant];
            boolean dark=variant%2==1;
            boolean tint=muted||variant>=4;
            int pad=muted?Math.max(6,size/2):5;int w=size+2*pad;
            int h=w+(tint?5:0);
            BufferedImage src=new BufferedImage(w,h,muted?BufferedImage.TYPE_INT_ARGB:BufferedImage.TYPE_INT_RGB);
            Graphics2D g=src.createGraphics();
            if(!muted){g.setColor(Color.WHITE);g.fillRect(0,0,w,h);}
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(glyph,pad+(tint?1:0),pad+(tint?3:0),size,size,null);g.dispose();
            int[] pixels=src.getRGB(0,0,w,h,null,0,w);
            int bg=dark?0xff1d2431:0xfff9f6ec, fg=dark?0xfff0c98a:0xff185276;
            if(muted){bg=dark?0xff303236:0xffe7e8e5;fg=dark?0xff64645f:0xffb2b5b1;}
            if(tint)for(int i=0;i<pixels.length;i++){
                double a=muted?((pixels[i]>>>24)&255)/255.:1-(pixels[i]&255)/255.;
                int rgb=0xff000000;
                for(int shift=0;shift<24;shift+=8)
                    rgb|=(int)Math.round((fg>>shift&255)*a+(bg>>shift&255)*(1-a))<<shift;
                pixels[i]=rgb;
            } else if(dark) for(int i=0;i<pixels.length;i++)pixels[i]^=0x00ffffff;
            IconPerception.Result r=IconPerception.classify(pixels,w,h);
            // Warm class initialization and omit decode/render. Not an end-to-end phone benchmark.
            for(int repeat=0;repeat<6;repeat++){
                long start=System.nanoTime();
                IconPerception.Result timed=IconPerception.classify(pixels,w,h);
                timings.add(System.nanoTime()-start);
                if(timed.glyph!=r.glyph)throw new AssertionError("Unstable classification");
            }
            if(expected.equals("UNKNOWN")){negative++;if(r.glyph!=IconPerception.Glyph.UNKNOWN)falseLabels++;}
            else{positive++;if(expected.equals(r.glyph.name())){correct++;hits.add(expected);}else if(r.glyph!=IconPerception.Glyph.UNKNOWN)wrong++;}
            System.out.printf("%s %dpx %s => %s (%d%%)%n",file.getName(),size,(tint?"tinted-":"")+(dark?"dark":"light"),r.glyph,r.similarity);
        }
    }
    System.out.printf("Positive: %d/%d correctly labelled; wrong labels: %d. Reject set: %d/%d abstained.%n",correct,positive,wrong,negative-falseLabels,negative);
    java.util.Collections.sort(timings);
    System.out.printf(java.util.Locale.ROOT,"Host classifier-only timing: %d samples, p50 %.3f ms, p95 %.3f ms (not a phone measurement).%n",
        timings.size(),timings.get(timings.size()/2)/1e6,timings.get((95*timings.size()-1)/100)/1e6);
    missed.removeAll(hits);
    if(!missed.isEmpty()){
        System.out.println("No match on this corpus for "+missed);
        if(Boolean.getBoolean("icon.requireCoverage"))throw new AssertionError("Missing classes "+missed);
    }
    if(correct<positive*(Boolean.getBoolean("icon.mutedCorpus")?.4:.60)||wrong!=0||falseLabels!=0||positive<Integer.getInteger("icon.expectedPositive",24)||negative<24)throw new AssertionError("Quality floor not met");
 }
}
