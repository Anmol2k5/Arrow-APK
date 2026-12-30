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
    public enum Glyph { UNKNOWN, SEARCH, BACK, CLOSE, ADD, PAUSE, PLAY, MENU, MORE, CHECK, MICROPHONE,
        HOME, CAMERA, SHUTTER, SWITCH_CAMERA, NEXT, PREVIOUS, SETTINGS, ATTACHMENT, GALLERY, SHARE,
        SEND, DELETE, EDIT, SAVE, DOWNLOAD, REFRESH, TAB, FULLSCREEN, EXIT_FULLSCREEN, PROFILE }
    public static final class Result {
        public final Glyph glyph;
        public final int similarity;
        Result(Glyph glyph, double score) { this.glyph=glyph; this.similarity=(int)Math.round(score*100); }
    }
    private static final Result UNKNOWN=new Result(Glyph.UNKNOWN,0);
    private static final class Prototype {
        final Glyph glyph;
        final long[] mask;
        Prototype(Glyph g,boolean[] m) {glyph=g;mask=pack(m);}
    }
    private static long[] pack(boolean[] shape) {
        long[] bits=new long[N*N/64];
        for(int i=0;i<shape.length;i++)if(shape[i])bits[i/64]|=1L<<(i%64);
        return bits;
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
        int[] contrast=new int[w*h];int peak=0;
        try {
            for(int i=0;i<contrast.length;i++) {
                if(argb[i]>>>24!=255) return UNKNOWN;
                contrast[i]=diff(argb[i],bg);
                peak=Math.max(peak,contrast[i]);
            }
            if(peak>=74) return stable(contrast,w,h,51,62,74,0);
            // Muted flat-color themes: only consider a clearly separated, repeatable
            // foreground tone, never tiny antialias residue or busy scene texture.
            // Classify at three contrast-relative thresholds; require a stronger
            // agreement than ordinary high-contrast crops. No probability or tap.
            if(peak<44 || off!=0)return UNKNOWN;
            int flat=0,core=0;
            for(int value:contrast){if(value<=4)flat++;else if(value>=peak-5)core++;}
            if(flat*100<contrast.length*57 || core<10 || core*100>contrast.length*36)return UNKNOWN;
            return stable(contrast,w,h,(peak*37+50)/100,(peak*49+50)/100,(peak*62+50)/100,76);
        } finally {Arrays.fill(contrast,0);}
    }
    /** Input: one declared BUTTON with an additional two-pixel border on all sides.
     * Returns measured percent of blue face pixels, 0 if not blue, -1 if inconclusive.
     * Detects solid high-chroma blue fills, not border accents, blue captions, images
     * or all-blue screen backgrounds. This is read-only location evidence. */
    public static int blueButtonFace(int[] crop,int w,int h) {
        if(w<16||h<16||w>516||h>260||crop==null||crop.length!=w*h)return -1;
        int l=2+(w-4)/8, r=w-l, t=2+(h-4)/8,b=h-t;
        int outer=0,outerBlue=0,inside=0,blue=0;
        int[] quadrant=new int[4],total=new int[4];
        for(int y=0;y<h;y++)for(int x=0;x<w;x++) {
            int c=crop[y*w+x]; if(c>>>24!=255)return -1;
            int red=c>>>16&255,green=c>>>8&255,bl=c&255;
            // In HSV degrees, a blue fill from ~206 through 254 degrees.
            int range=bl-Math.min(red,green);
            boolean match=range>=48 && bl>=75 && 3*range>=bl &&
                60*(red-green)>=-34*range && 60*(red-green)<=14*range;
            if(x<2||y<2||x>=w-2||y>=h-2){outer++;if(match)outerBlue++;}
            else if(x>=l&&x<r&&y>=t&&y<b) {
                int q=(x>=w/2?1:0)+(y>=h/2?2:0);inside++;total[q]++;
                if(match){blue++;quadrant[q]++;}
            }
        }
        if(blue*100<inside*32)return 0;
        if(outerBlue*100>outer*12 || blue*100<inside*77)return -1;
        for(int q=0;q<4;q++)if(total[q]==0 || quadrant[q]*100<total[q]*59)return -1;
        return blue*100/inside;
    }
    private static Result stable(int[] contrast,int w,int h,int lo,int mid,int hi,int minimum) {
        Result center=match(contrast,w,h,mid);
        if(center.glyph==Glyph.UNKNOWN || center.similarity<minimum)return UNKNOWN;
        Result lower=match(contrast,w,h,lo);if(lower.glyph!=center.glyph || lower.similarity<minimum)return UNKNOWN;
        Result upper=match(contrast,w,h,hi);
        if(upper.glyph!=center.glyph || upper.similarity<minimum)return UNKNOWN;
        return new Result(center.glyph,Math.min(center.similarity,Math.min(lower.similarity,upper.similarity))/100.);
    }
    private static Result match(int[] contrast,int w,int h,int threshold) {
        boolean[] mask=new boolean[w*h];
        for(int i=0;i<mask.length;i++)mask[i]=contrast[i]>=threshold;
        boolean[] norm=normalize(mask,w,h,true);
        // The ordinary area floor intentionally rejects sparse marks. Three tiny,
        // isolated glyph dots in a large public icon-button can be legitimate though.
        // Do not lower that floor for any other class; require a complete independent
        // ellipsis geometry fit before using the normalized sparse silhouette at all.
        boolean sparse=norm==null;
        double dots=sparse?fitDots(mask,w,h):0;
        if(sparse){
            if(dots<.84)return UNKNOWN;
            norm=normalize(mask,w,h,false);
            if(norm==null)return UNKNOWN;
        }
        int pieces=componentCount(mask,w,h);
        boolean bust=pieces==2 && separatedBust(norm);
        long[] bits=pack(norm);
        double[] scores=new double[Glyph.values().length];
        for(Prototype proto:TEMPLATES){
            if(proto.glyph==Glyph.PROFILE && !bust)continue;
            if((proto.glyph==Glyph.NEXT||proto.glyph==Glyph.PREVIOUS)&&pieces!=2)continue;
            if(proto.glyph==Glyph.PLAY&&pieces!=1)continue;
            if(proto.glyph==Glyph.PAUSE&&pieces!=2|| (proto.glyph==Glyph.MENU||proto.glyph==Glyph.MORE)&&pieces!=3)continue;
            if(proto.glyph==Glyph.CHECK&&pieces!=1||proto.glyph==Glyph.MICROPHONE&&pieces>2)continue;
            int intersect=0,union=0;
            for(int i=0;i<bits.length;i++) {
                intersect+=Long.bitCount(bits[i]&proto.mask[i]);
                union+=Long.bitCount(bits[i]|proto.mask[i]);
            }
            if(union>0) scores[proto.glyph.ordinal()]=Math.max(scores[proto.glyph.ordinal()],intersect/(double)union);
        }
        // A lens + handle has a measurable topology independent of theme/stroke
        // width. Fit the shape to the observed enclosed background, never a label or
        // location on the screen. A conflicting class/negative exemplar still vetoes it.
        if(pieces==1 && scores[Glyph.SEARCH.ordinal()]>=.50) {
            double lens=fitLens(norm);
            if(lens>=.80)scores[Glyph.SEARCH.ordinal()]=Math.max(scores[Glyph.SEARCH.ordinal()],lens);
        }
        if(pieces==3 && scores[Glyph.MORE.ordinal()]>=.46) {
            if(!sparse)dots=fitDots(mask,w,h);
            if(dots>=.84)scores[Glyph.MORE.ordinal()]=Math.max(scores[Glyph.MORE.ordinal()],dots);
        }
        int winner=0;double second=0;
        for(int i=1;i<scores.length;i++) {
            if(scores[i]>scores[winner]){second=scores[winner];winner=i;}
            else second=Math.max(second,scores[i]);
        }
        // A similar rejected exemplar (e.g. a crossed-out camera) vetoes a close match.
        if(winner==0 || sparse && (winner!=Glyph.MORE.ordinal() || dots<.84))return UNKNOWN;
        Glyph glyph=Glyph.values()[winner];
        double floor=(glyph==Glyph.MORE||glyph==Glyph.MENU||glyph==Glyph.MICROPHONE||glyph==Glyph.CHECK)?.72:.69;
        if(glyph==Glyph.PROFILE)floor=.81; // A person silhouette is guidance, never an identity.
        return scores[winner]>=floor && scores[winner]-second>=(scores[winner]>.86?.055:.10) ? new Result(glyph,scores[winner]) : UNKNOWN;
    }
    /** Match three distinct, compact, nearly equal dots with regular pitch on a
     * horizontal or vertical axis. Measured on the original pixels, not stretched
     * to fill a template. Any fourth speck, drag-handle grid, long bar, clipped
     * border, skewed centre, uneven spacing or strongly mismatched component rejects.
     * Returns actual disk-mask IoU; describes an overflow-like shape, not a button's
     * guaranteed meaning. The existing template margin/negative exemplars still apply. */
    private static double fitDots(boolean[] mask,int w,int h) {
        int minX=w,minY=h,maxX=-1,maxY=-1;
        for(int i=0;i<mask.length;i++)if(mask[i]){
            int x=i%w,y=i/w;minX=Math.min(minX,x);maxX=Math.max(maxX,x);
            minY=Math.min(minY,y);maxY=Math.max(maxY,y);
        }
        int xSpan=maxX-minX+1,ySpan=maxY-minY+1;
        int major=Math.max(xSpan,ySpan),minor=Math.min(xSpan,ySpan);
        if(minX<2||minY<2||maxX>w-3||maxY>h-3||major<10||minor<2||
            major<minor*3.1||major>minor*9.5)return 0;
        boolean vertical=ySpan>xSpan;
        boolean[] seen=new boolean[mask.length];int[] q=new int[mask.length];
        // Dot descriptor: centre along major/minor axes, diameter, area, bbox.
        double[][] ds=new double[3][4]; int found=0,total=0;
        for(int i=0;i<mask.length;i++)if(mask[i]&&!seen[i]){
            if(found>=3)return 0;
            int size=1,l=w,r=-1,t=h,b=-1;long sx=0,sy=0;
            q[0]=i;seen[i]=true;
            for(int head=0;head<size;head++){
                int k=q[head],x=k%w,y=k/w;sx+=x;sy+=y;
                l=Math.min(l,x);r=Math.max(r,x);t=Math.min(t,y);b=Math.max(b,y);
                for(int yy=Math.max(0,y-1);yy<=Math.min(h-1,y+1);yy++)
                    for(int xx=Math.max(0,x-1);xx<=Math.min(w-1,x+1);xx++){
                        int next=yy*w+xx;
                        if(mask[next]&&!seen[next]){seen[next]=true;q[size++]=next;}
                    }
            }
            int dw=r-l+1,dh=b-t+1;
            if(dw<2||dh<2||Math.max(dw,dh)>Math.min(dw,dh)*1.5||size<4||
                size<dw*dh*.62)return 0;
            double diameter=(dw+dh)*.5;
            ds[found++]=new double[]{(vertical?sy:sx)/(double)size,(vertical?sx:sy)/(double)size,diameter,size};
            total+=size;
        }
        if(found!=3)return 0;
        Arrays.sort(ds,java.util.Comparator.comparingDouble(a->a[0]));
        double a=ds[1][0]-ds[0][0],b=ds[2][0]-ds[1][0];
        double dmin=Double.POSITIVE_INFINITY,dmax=0,amin=Double.POSITIVE_INFINITY,amax=0;
        for(double[] d:ds){dmin=Math.min(dmin,d[2]);dmax=Math.max(dmax,d[2]);
            amin=Math.min(amin,d[3]);amax=Math.max(amax,d[3]);}
        if(dmax>dmin*1.4||amax>amin*1.75||Math.min(a,b)<dmax*1.15||
            Math.max(a,b)>dmin*4.3||Math.abs(a-b)>Math.max(1,(a+b)*.077))return 0;
        for(double[] d:ds)if(Math.abs(d[1]-ds[1][1])>Math.max(.55,dmin*.23))return 0;
        double best=0;
        for(double scale:new double[]{.90,1,1.12}){
            int intersection=0,union=total;
            for(int y=minY-1;y<=maxY+1;y++)for(int x=minX-1;x<=maxX+1;x++){
                boolean expected=false;
                for(double[] d:ds){
                    double u=(vertical?y:x)-d[0],v=(vertical?x:y)-d[1],r=d[2]*.5*scale;
                    if(u*u+v*v<=r*r){expected=true;break;}
                }
                if(expected){if(mask[y*w+x])intersection++;else union++;}
            }
            best=Math.max(best,intersection/(double)union);
        }
        return best;
    }
    /** Returns an overlap score only for a single enclosed, near-circular counter with
     * a diagonal stroke extending materially beyond its annulus. Crops are normalized
     * to 24x24; there is no model initialization, image or feature retention. */
    private static double fitLens(boolean[] bits) {
        boolean[] seen=new boolean[N*N];int[] q=new int[N*N];int holes=0;
        int xl=0,xr=0,yt=0,yb=0;
        for(int i=0;i<bits.length;i++)if(!bits[i]&&!seen[i]){
            int count=1,l=N,r=-1,t=N,b=-1;boolean edge=false;
            seen[i]=true;q[0]=i;
            for(int head=0;head<count;head++){
                int k=q[head],x=k%N,y=k/N;
                edge|=x==0||x==N-1||y==0||y==N-1;
                l=Math.min(l,x);r=Math.max(r,x);t=Math.min(t,y);b=Math.max(b,y);
                if(x>0&&!bits[k-1]&&!seen[k-1]){seen[k-1]=true;q[count++]=k-1;}
                if(x+1<N&&!bits[k+1]&&!seen[k+1]){seen[k+1]=true;q[count++]=k+1;}
                if(y>0&&!bits[k-N]&&!seen[k-N]){seen[k-N]=true;q[count++]=k-N;}
                if(y+1<N&&!bits[k+N]&&!seen[k+N]){seen[k+N]=true;q[count++]=k+N;}
            }
            if(!edge){
                if(++holes>1 || count<21)return 0;
                int w=r-l+1,h=b-t+1;
                if(Math.max(w,h)>Math.min(w,h)*1.3 || count<(w*h)*.64 || count>(w*h)*.93)return 0;
                xl=l;xr=r;yt=t;yb=b;
            }
        }
        if(holes!=1)return 0;
        double cx=(xl+xr)*.5,cy=(yt+yb)*.5,inner=((xr-xl+1)+(yb-yt+1))*.25;
        int left=N,top=N,far=-1;double dist=0;
        for(int k=0;k<bits.length;k++)if(bits[k]){
            int x=k%N,y=k/N;left=Math.min(left,x);top=Math.min(top,y);
            double d=(x-cx)*(x-cx)+(y-cy)*(y-cy);
            if(d>dist){dist=d;far=k;}
        }
        double rx=cx-left+.5,ry=cy-top+.5,outer=(rx+ry)*.5;
        if(Math.abs(rx-ry)>1.7 || outer-inner<1 || outer-inner>outer*.65 || far<0)return 0;
        double dx=far%N-cx,dy=far/N-cy,len=Math.sqrt(dist);
        if(dx<=0 || dy<=0 || dx/dy<.65 || dx/dy>1.55 ||
            len<outer*1.46 || len>outer*2.65)return 0;
        double ux=dx/len,uy=dy/len,best=0;
        for(double dr:new double[]{-.5,0,.5})for(double factor:new double[]{.46,.62,.81}){
            double width=(outer-inner)*factor,ro=outer+dr;
            if(width<.75)continue;
            int intersection=0,union=0;
            for(int k=0;k<bits.length;k++){
                double x=k%N-cx,y=k/N-cy,r2=x*x+y*y,along=x*ux+y*uy,across=x*uy-y*ux;
                boolean expected=r2<=ro*ro && r2>=inner*inner ||
                    along>=ro-width && along<=len && Math.abs(across)<=width;
                if(expected && bits[k])intersection++;
                if(expected || bits[k])union++;
            }
            best=Math.max(best,intersection/(double)union);
        }
        return best;
    }
    // A small, round, centered head and a separate, wider shoulder silhouette. Reject
    // near-neighbour shapes (microphones, pins, stacked bars) independently of template IoU.
    // All measurements are on the normalized local mask; never inspect a person's photo.
    private static boolean separatedBust(boolean[] mask){
        int[] left={N,N},right={-1,-1},top={N,N},bottom={-1,-1};
        int band=0; boolean gap=false;
        for(int y=0;y<N;y++){
            int l=N,r=-1;
            for(int x=0;x<N;x++)if(mask[y*N+x]){l=Math.min(l,x);r=x;}
            if(r<l){if(bottom[band]>=0)gap=true;continue;}
            if(gap){if(++band>1)return false;gap=false;}
            left[band]=Math.min(left[band],l);right[band]=Math.max(right[band],r);
            top[band]=Math.min(top[band],y);bottom[band]=y;
        }
        if(band!=1)return false;
        int hw=right[0]-left[0]+1, hh=bottom[0]-top[0]+1, sw=right[1]-left[1]+1, sh=bottom[1]-top[1]+1;
        return hw>=4 && hh>=4 && hw*4>=hh*3 && hh*4>=hw*3 &&
            5*hw>=2*sw && 5*hw<=4*sw && sh>=hh/2 &&
            top[1]-bottom[0]<=hh/2+1 &&
            Math.abs((left[0]+right[0])-(left[1]+right[1]))<=Math.max(2,sw/4);
    }
    private static int componentCount(boolean[] mask,int w,int h) {
        // Count 8-connected blobs on the original crop. A check inside a solid circle
        // cannot pass as two bars, even when the normalized silhouette overlaps.
        boolean[] seen=new boolean[mask.length]; int[] queue=new int[mask.length]; int count=0;
        for(int i=0;i<mask.length;i++)if(mask[i]&&!seen[i]){
            seen[i]=true; queue[0]=i; int tail=1;
            for(int head=0;head<tail;head++){
                int p=queue[head],x=p%w,y=p/w;
                for(int yy=Math.max(0,y-1);yy<=Math.min(h-1,y+1);yy++)for(int xx=Math.max(0,x-1);xx<=Math.min(w-1,x+1);xx++){
                    int q=yy*w+xx;if(mask[q]&&!seen[q]){seen[q]=true;queue[tail++]=q;}
                }
            }
            if(tail>=2&&++count>3)return count;
        }
        return count;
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
        if(reject && (l==0||r==w-1||t==0||b==h-1||gw<3||gh<3||Math.max(gw,gh)<7||
           gw*8<gh||gh*8<gw||gw*gh<w*h*.028||area<gw*gh*.14||area>gw*gh*.91)) return null;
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
        for(String item:IconExemplars.DATA) {
            int sep=item.indexOf(':');
            byte[] packed=java.util.Base64.getDecoder().decode(item.substring(sep+1));
            boolean[] mask=new boolean[N*N];
            for(int i=0;i<mask.length;i++)mask[i]=(packed[i/8] & (1<<(i%8)))!=0;
            result.add(new Prototype(Glyph.valueOf(item.substring(0,sep)),mask));
        }
        java.util.EnumSet<Glyph> shapes=java.util.EnumSet.range(Glyph.SEARCH,Glyph.MICROPHONE);
        shapes.add(Glyph.HOME);
        shapes.add(Glyph.CAMERA);
        shapes.add(Glyph.EDIT);
        shapes.add(Glyph.PROFILE);
        for(Glyph g:shapes)for(double weight:new double[]{.04,.055,.075,.095,.115,.135})
            for(int style=0;style<3;style++){
                int side=72;boolean[] mask=new boolean[side*side];
                for(int j=0;j<side;j++)for(int i=0;i<side;i++){
                    double x=(i+.5)/side,y=(j+.5)/side;
                    double pos=style==0?.38:.42,rad=style==0?.27:.31;
                    boolean ink;
                    switch(g){
                    case PROFILE:
                        // Original circle + rounded shoulder construction, not a vendor icon.
                        double head=Math.hypot(x-.5,y-.235);
                        double horizontal=Math.abs((x-.5)/.39), vertical=(y-.88)/.38;
                        double torso=horizontal*horizontal+vertical*vertical;
                        boolean body=y>=.50 && y<=.88 && torso<=1;
                        if(style==0)ink=head<=.178 || body;
                        else if(style==1)ink=Math.abs(head-.162)<weight*.6 ||
                            body && (torso>=1-3*weight || y>=.88-weight);
                        else ink=head<=.178 || (y>=.50 && y<=.90 &&
                            Math.abs(x-.5)<=Math.min(.36, .17+Math.sqrt(Math.max(0,y-.50))*.43));
                        break;
                    case CAMERA:
                        double offset=Math.abs(x-.5), border=weight*1.6;
                        double roof=offset<(style==1?.19:.16)?.10:.18;
                        ink=(offset<=.44 && y>=roof && y<=.90 &&
                            (offset>.44-border || y<roof+border || y>.90-border)) ||
                            Math.hypot(x-.5,y-.54)<(style==2?.14:.176);break;
                    case HOME:
                        double edge=Math.abs(x-.5), pitch=style==0?.4:.34;
                        ink=segment(edge,y,0,.08,.36,.08+pitch)<weight ||
                            (y>=pitch+.08 && y<=.90 && Math.abs(edge-.36)<weight) ||
                            (edge<.36 && Math.abs(y-.9)<weight) ||
                            (edge<=.12 && y>.52 && y<=.90);break;
                    case EDIT:
                        double width=style==0?.14:.17;
                        ink=segment(x,y,.22,.78,.77,.23)<width &&
                            segment(x,y,.32,.68,.65,.35)>weight*.6;break;
                    case SEARCH: ink=Math.abs(Math.hypot(x-pos,y-pos)-rad)<weight||
                        segment(x,y,pos+rad*.70,pos+rad*.70,.89,.89)<weight;break;
                    case BACK: ink=segment(x,y,.12,.50,.52,.1)<weight||segment(x,y,.12,.50,.52,.90)<weight||
                        (style==0&&segment(x,y,.15,.50,.88,.50)<weight); break;
                    case CLOSE: ink=segment(x,y,.15,.15,.85,.85)<weight||segment(x,y,.15,.85,.85,.15)<weight;break;
                    case ADD: ink=segment(x,y,.10,.50,.90,.50)<weight||segment(x,y,.5,.10,.5,.90)<weight;break;
                    case PAUSE: ink=y>.12&&y<.88&&(Math.abs(x-.30)<weight*1.4||Math.abs(x-.70)<weight*1.4);break;
                    case PLAY:
                        ink=x>=.17&&x<=.85&&Math.abs(y-.50)<=((.85-x)/.68)*(style==0?.40:.32)
                            +(style==2?.07:0);break;
                    case MENU: double spread=style==0?.27:style==1?.22:.32;
                        ink=x>=.10&&x<=.90&&(Math.abs(y-(.50-spread))<weight*.72||Math.abs(y-.50)<weight*.72||
                            Math.abs(y-(.50+spread))<weight*.72);break;
                    case MORE: double u=style==0?x:y,v=style==0?y:x;
                        ink=Math.min(Math.hypot(u-.18,v-.5),Math.min(Math.hypot(u-.50,v-.5),Math.hypot(u-.82,v-.5)))<weight;break;
                    case CHECK: double q=style==0?.38:style==1?.42:.32, y0=style==0?.46:style==1?.56:.48;
                        ink=segment(x,y,.12,y0,q,.77)<weight||segment(x,y,q,.77,.89,.21)<weight;break;
                    case MICROPHONE:
                        double stemRadius=style==0?.128:.15;
                        boolean capsule=segment(x,y,.50,style==0?.19:.16,.50,style==0?.48:.47)<stemRadius;
                        double c=style==0?.245:.30, cy=style==2?.46:.51;
                        boolean cradle=(y>=cy&&Math.abs(Math.hypot(x-.50,y-cy)-c)<weight*.56) ||
                            (y>=(style==2?.33:.42)&&y<cy&&Math.abs(Math.abs(x-.50)-c)<weight*.56);
                        ink=capsule||cradle||segment(x,y,.50,.70,.50,.94)<weight*.64||
                            (style==0&&segment(x,y,.36,.90,.64,.90)<weight*.58);break;
                    default: ink=false;
                    }
                    mask[j*side+i]=ink;
                }
                result.add(new Prototype(g,normalize(mask,side,side,false)));
            }
        return result;
    }
}
