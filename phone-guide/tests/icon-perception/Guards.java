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
        // A colored pixel or the text "blue" is insufficient. Require solid blue coverage
        // across all four interior quadrants plus contrast against a nonblue surround.
        int bw=86,bh=33; int[] face=new int[bw*bh];
        for(int bg:new int[]{0xfffafafa,0xff252928})for(int fill:new int[]{0xff1761b7,0xff4772e8,0xff2d50a0}){
            Arrays.fill(face,bg);
            for(int y=2;y<bh-2;y++)for(int x=2;x<bw-2;x++)face[y*bw+x]=fill;
            for(int y=13;y<=17;y++)for(int x=31;x<=53;x++)face[y*bw+x]=0xfff0f0f0;
            int score=IconPerception.blueButtonFace(face,bw,bh);
            if(score<80 || score>=100)throw new AssertionError("Solid blue semantic face not detected: "+score);
            int[] tinted=face.clone();Arrays.fill(tinted,fill);
            if(IconPerception.blueButtonFace(tinted,bw,bh)!=-1)throw new AssertionError("Tinted whole surface");
            int[] mixed=face.clone();for(int y=2;y<bh-2;y++)for(int x=2;x<bw/2;x++)mixed[y*bw+x]=0xffbd241d;
            if(IconPerception.blueButtonFace(mixed,bw,bh)>0)throw new AssertionError("Mixed competing faces");
            face[4*bw+5]=0x002040aa;
            if(IconPerception.blueButtonFace(face,bw,bh)>0)throw new AssertionError("Transparent face");
        }
        for(int fill:new int[]{0xff306a30,0xffc84720,0xff7a8389,0xffc060d0,0xff0bbdc3}){
            Arrays.fill(face,0xffffffff);
            for(int y=2;y<bh-2;y++)for(int x=2;x<bw-2;x++)face[y*bw+x]=fill;
            if(IconPerception.blueButtonFace(face,bw,bh)!=0)throw new AssertionError("Nonblue face");
        }
        // Ring without a handle and a detached diagonal are not sufficient lens evidence.
        for(int offset:new int[]{0,7}){
            Arrays.fill(pixels,0xffffffff);
            for(int y=4;y<44;y++)for(int x=4;x<44;x++){
                double r=Math.hypot(x-18,y-18);
                if(Math.abs(r-11)<1.6 || offset!=0 && x>=35 && x<=41 && Math.abs(y-x)<=1)pixels[y*w+x]=0xff000000;
            }
            if(IconPerception.classify(pixels,w,h).glyph==IconPerception.Glyph.SEARCH)throw new AssertionError("Unqualified lens");
        }
        // Sparse glyphs in a generously padded icon hit area are legitimate;
        // their actual three-dot geometry is corroboration, not permission to tap.
        int side=96;int[] sparse=new int[side*side];
        for(boolean vertical:new boolean[]{false,true})for(int bg:new int[]{0xfff8f8f8,0xff242628}){
            int fg=bg==0xfff8f8f8?0xffb8b8b8:0xff67696b; // subdued but separated
            Arrays.fill(sparse,bg);
            for(int along:new int[]{40,48,56})for(int y=0;y<side;y++)for(int x=0;x<side;x++){
                double dx=x-(vertical?47.5:along-.5),dy=y-(vertical?along-.5:47.5);
                if(dx*dx+dy*dy<=2.1*2.1)sparse[y*side+x]=fg;
            }
            if(IconPerception.classify(sparse,side,side).glyph!=IconPerception.Glyph.MORE)
                throw new AssertionError("Sparse reviewed overflow glyph overlooked");
            // A fourth mark, bent row or two columns are NOT three-dot overflow.
            int[] fourth=sparse.clone();
            fourth[48*side+62]=fg;
            if(IconPerception.classify(fourth,side,side).glyph==IconPerception.Glyph.MORE)
                throw new AssertionError("Extra blob accepted as sparse overflow");
            for(int irregular:new int[]{1,2}){
                Arrays.fill(sparse,bg);
                for(int j=0;j<3;j++)for(int y=0;y<side;y++)for(int x=0;x<side;x++){
                    double majorAt=40+j*8-.5+(irregular==2&&j==2?5:0);
                    double minorAt=47.5+(irregular==1&&j==1?4:0);
                    double dx=x-(vertical?minorAt:majorAt),dy=y-(vertical?majorAt:minorAt);
                    if(dx*dx+dy*dy<=2.1*2.1)sparse[y*side+x]=fg;
                }
                if(IconPerception.classify(sparse,side,side).glyph==IconPerception.Glyph.MORE)
                    throw new AssertionError("Bent or unevenly spaced dots accepted");
            }
            Arrays.fill(sparse,bg);
            for(int j=0;j<3;j++)for(int i=0;i<2;i++)
                for(int y=40+j*8;y<43+j*8;y++)for(int x=40+i*8;x<43+i*8;x++)sparse[y*side+x]=fg;
            unknown(sparse,side,side);
        }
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
        // Two disconnected parts alone do not make a person icon. Use independent
        // raster primitives: reversed head/body order, a shifted head, a lone head, and
        // a third component. A person silhouette must never resolve the user's identity.
        for(int mode=0;mode<4;mode++){
            int bustSide=56;int[] near=new int[bustSide*bustSide];Arrays.fill(near,0xffffffff);
            for(int y=0;y<bustSide;y++)for(int x=0;x<bustSide;x++){
                int yy=mode==0?bustSide-1-y:y;double cx=mode==1?12:28;
                boolean circle=Math.hypot(x-cx,yy-14)<=6;
                boolean shoulders=yy>=28 && yy<=45 && Math.pow((x-28)/17.0,2)+Math.pow((yy-45)/17.0,2)<=1;
                if(circle || (shoulders && mode!=2) || mode==3 && x>=45 && x<=49 && yy>=8 && yy<=12)
                    near[y*bustSide+x]=0xff141414;
            }
            if(IconPerception.classify(near,bustSide,bustSide).glyph==IconPerception.Glyph.PROFILE)
                throw new AssertionError("Ambiguous profile near-neighbour: "+mode);
        }
        System.out.println("Icon bounds, transparency, border, low contrast, blank input and immutability: passed");
    }
}
