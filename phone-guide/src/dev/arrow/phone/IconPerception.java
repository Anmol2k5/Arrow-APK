package dev.arrow.phone;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Local shape-template inference for a SINGLE user-cropped icon on a flat
 * background. No OCR, network, node access, retained pixels or executable coordinates.
 * The similarity is a pixel-overlap metric, not a probability about button behavior.
 */
public final class IconPerception {
    private IconPerception() {}
    static final int N = 24;
    private static final int SIDE = 256;
    public enum Glyph { UNKNOWN, SEARCH, BACK, CLOSE, ADD, PAUSE, PLAY }
    public static final class Result {
        public final Glyph glyph;
        public final int similarity;
        Result(Glyph glyph, double score) { this.glyph=glyph; this.similarity=(int)Math.round(score*100); }
    }
    private static final Result UNKNOWN=new Result(Glyph.UNKNOWN,0);
    private static final class Prototype {
        final Glyph glyph;
        final boolean[] mask;
        Prototype(Glyph g,boolean[] m) {glyph=g;mask=m;}
    }
    private static final List<Prototype> TEMPLATES=templates();

    /** 'argb' must be the exact reviewed crop, never a full live phone screen. */
    public static Result classify(int[] argb,int w,int h) {
        if(w<10||h<10||w>SIDE||h>SIDE||argb==null||argb.length!=w*h) return UNKNOWN;
        // Require an opaque, mostly uniform border so a complex scene does not become an icon.
        int[] border=new int[(w+h)*2-4]; int p=0;
        for(int x=0;x<w;x++){border[p++]=argb[x];border[p++]=argb[(h-1)*w+x];}
        for(int y=1;y<h-1;y++){border[p++]=argb[y*w];border[p++]=argb[y*w+w-1];}
        int[] channels=new int[p]; int bg=0xff000000;
        for(int shift=0;shift<=16;shift+=8) {
            for(int i=0;i<p;i++) channels[i]=(border[i]>>>shift)&255;
            Arrays.sort(channels); bg|=channels[p/2]<<shift;
        }
        int off=0;
        for(int value:border) if(value>>>24!=255||diff(value,bg)>24) off++;
        if(off>p/18) return UNKNOWN;
        boolean[] mask=new boolean[w*h];
        for(int i=0;i<mask.length;i++) {
            if(argb[i]>>>24!=255) return UNKNOWN;
            mask[i]=diff(argb[i],bg)>=62;
        }
        boolean[] norm=normalize(mask,w,h,true);
        if(norm==null) return UNKNOWN;
        double[] scores=new double[Glyph.values().length];
        for(Prototype proto:TEMPLATES){
            int intersect=0,union=0;
            for(int i=0;i<norm.length;i++) {
                if(norm[i]&&proto.mask[i]) intersect++;
                if(norm[i]||proto.mask[i]) union++;
            }
            if(union>0) scores[proto.glyph.ordinal()]=Math.max(scores[proto.glyph.ordinal()],intersect/(double)union);
        }
        int winner=0;double second=0;
        for(int i=1;i<scores.length;i++) {
            if(scores[i]>scores[winner]){second=scores[winner];winner=i;}
            else second=Math.max(second,scores[i]);
        }
        return scores[winner]>=.69 && scores[winner]-second>=.10 ? new Result(Glyph.values()[winner],scores[winner]) : UNKNOWN;
    }
    private static int diff(int a,int b) {
        return Math.max(Math.abs((a&255)-(b&255)),Math.max(Math.abs(((a>>>8)&255)-((b>>>8)&255)),
                Math.abs(((a>>>16)&255)-((b>>>16)&255))));
    }
    private static boolean[] normalize(boolean[] src,int w,int h,boolean reject) {
        int l=w,r=-1,t=h,b=-1,area=0;
        for(int y=0;y<h;y++)for(int x=0;x<w;x++)if(src[y*w+x]){
            l=Math.min(l,x);r=Math.max(r,x);t=Math.min(t,y);b=Math.max(b,y);area++;}
        int gw=r-l+1,gh=b-t+1;
        if(area==0||gw<1||gh<1)return null;
        if(reject && (l==0||r==w-1||t==0||b==h-1||gw<7||gh<7||
           gw*4<gh*2||gh*4<gw*2||gw*gh<w*h*.045||area<gw*gh*.14||area>gw*gh*.9)) return null;
        boolean[] out=new boolean[N*N];
        // Preserve aspect ratio with a symmetric letterbox.
        double side=Math.max(gw,gh);
        for(int y=0;y<N;y++)for(int x=0;x<N;x++){
            int sx=(int)Math.floor(l + (x+.5)*side/N - (side-gw)/2);
            int sy=(int)Math.floor(t + (y+.5)*side/N - (side-gh)/2);
            out[y*N+x]=sx>=l&&sx<=r&&sy>=t&&sy<=b&&src[sy*w+sx];
        }
        return out;
    }
    private static double segment(double x,double y,double ax,double ay,double bx,double by) {
        double xx=bx-ax, yy=by-ay;
        double u=Math.max(0,Math.min(1,((x-ax)*xx+(y-ay)*yy)/(xx*xx+yy*yy)));
        return Math.hypot(x-ax-u*xx,y-ay-u*yy);
    }
    private static List<Prototype> templates(){
        List<Prototype> result=new ArrayList<>();
        for(Glyph g:Glyph.values())if(g!=Glyph.UNKNOWN)for(double weight:new double[]{.055,.085,.115})
            for(int style=0;style<2;style++){
                int side=72;boolean[] mask=new boolean[side*side];
                for(int j=0;j<side;j++)for(int i=0;i<side;i++){
                    double x=(i+.5)/side,y=(j+.5)/side;
                    double pos=style==0?.38:.42,rad=style==0?.27:.31;
                    boolean ink;
                    switch(g){
                    case SEARCH: ink=Math.abs(Math.hypot(x-pos,y-pos)-rad)<weight||
                        segment(x,y,pos+rad*.70,pos+rad*.70,.89,.89)<weight;break;
                    case BACK: ink=segment(x,y,.12,.50,.52,.1)<weight||segment(x,y,.12,.50,.52,.90)<weight||
                        (style==0&&segment(x,y,.15,.50,.88,.50)<weight); break;
                    case CLOSE: ink=segment(x,y,.15,.15,.85,.85)<weight||segment(x,y,.15,.85,.85,.15)<weight;break;
                    case ADD: ink=segment(x,y,.10,.50,.90,.50)<weight||segment(x,y,.5,.10,.5,.90)<weight;break;
                    case PAUSE: ink=y>.12&&y<.88&&(Math.abs(x-.30)<weight*1.4||Math.abs(x-.70)<weight*1.4);break;
                    case PLAY: ink=x>=.17&&x<=.85&&Math.abs(y-.50)<=((.85-x)/.68)*(style==0?.40:.32);break;
                    default: ink=false;
                    }
                    mask[j*side+i]=ink;
                }
                result.add(new Prototype(g,normalize(mask,side,side,false)));
            }
        return result;
    }
}
