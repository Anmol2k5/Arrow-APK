package dev.arrow.phone;
import java.util.Arrays;
public final class Guards {
    static void unknown(int[] px,int w,int h){
        if(IconPerception.classify(px,w,h).glyph!=IconPerception.Glyph.UNKNOWN)throw new AssertionError("Unsafe crop not rejected");
    }
    public static void main(String[] args){
        unknown(null,20,20);unknown(new int[8],20,20);unknown(new int[9*9],9,9);
        unknown(new int[257*100],257,100);
        int w=48,h=48;int[] pixels=new int[w*h];Arrays.fill(pixels,0xffffffff);
        unknown(pixels,w,h); // blank screen
        for(int y=12;y<36;y++)for(int x=12;x<36;x++) {
            if((x>=21&&x<27)||(y>=21&&y<27))pixels[w*y+x]=0xff000000;
        }
        int[] unchanged=pixels.clone();
        if(IconPerception.classify(pixels,w,h).glyph!=IconPerception.Glyph.ADD)throw new AssertionError("Positive control");
        if(!Arrays.equals(pixels,unchanged))throw new AssertionError("Modified source image");
        pixels[23*w+23]=0x00000000;unknown(pixels,w,h); // transparent area
        pixels=unchanged.clone();
        for(int x=0;x<w;x++)pixels[x]=0xff000000;
        unknown(pixels,w,h); // clipped or nonuniform border
        for(int i=0;i<pixels.length;i++)pixels[i]=unchanged[i]==0xffffffff?0xffefefef:0xffeaeaea;
        unknown(pixels,w,h); // sub-threshold contrast
        int[] muted=new int[w*h];
        for(int i=0;i<muted.length;i++)muted[i]=unchanged[i]==0xffffffff?0xff303236:0xff64645f;
        if(IconPerception.classify(muted,w,h).glyph!=IconPerception.Glyph.ADD)throw new AssertionError("Muted positive control");
        for(int i=0;i<muted.length;i++)if(unchanged[i]==0xffffffff && i%5==0)muted[i]=0xff505054;
        unknown(muted,w,h); // textured flat-colour assumption invalid
        // Bare check marks can yield guidance, but a check enclosed in a filled button is unknown.
        Arrays.fill(pixels,0xffffffff);
        for(int y=9;y<39;y++)for(int x=9;x<39;x++) {
            double dx=x-24,dy=y-24;
            if(dx*dx+dy*dy<225 && !(x>=16&&x<=32&&Math.abs(y-(x<21?x+3:45-x))<=1)) pixels[y*w+x]=0xff000000;
        }
        unknown(pixels,w,h);
        // Two or four horizontal marks are not a three-line menu or three-dot overflow.
        Arrays.fill(pixels,0xffffffff);for(int y:new int[]{12,20,28,36})for(int x=12;x<35;x++)pixels[y*w+x]=0xff000000;
        unknown(pixels,w,h);
        assert ScreenReadRevision.fits(600,800,600,800,0,1,600,800);
        assert !ScreenReadRevision.fits(600,800,800,600,0,1,600,800);
        assert !ScreenReadRevision.fits(600,800,600,800,-1,1,600,800);
        assert !ScreenReadRevision.fits(600,800,600,800,0,1,601,800);
        assert !ScreenReadRevision.fits(600,800,600,800,0,1,0,800);
        ScreenReadRevision revision=new ScreenReadRevision();
        revision.begin(10,12);
        revision.changed(10,33,false);
        if(!revision.fresh(10))throw new AssertionError("Another unrelated window invalidated the read");
        revision.changed(10,12,false);
        if(revision.fresh(10))throw new AssertionError("Stale pixels after content revision");
        revision.changed(10,12,false); // same-looking screen returned
        if(revision.fresh(10))throw new AssertionError("Changed-and-returned window became fresh");
        revision.begin(11,12);revision.changed(10,12,true);
        if(revision.active(10)||!revision.fresh(11))throw new AssertionError("Wrong generation");
        revision.changed(11,-1,true);
        if(revision.fresh(11))throw new AssertionError("Transition with no window identity");
        System.out.println("Icon bounds, transparency, border, low contrast, blank input and immutability: passed");
    }
}
