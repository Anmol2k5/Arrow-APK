package dev.arrow.apk.drawing;

import java.util.Arrays;
import java.util.LinkedHashMap;

import static java.lang.Math.*;

/** Original indexed, UV-mapped Y-up unit meshes. Shapes have a unit bounding box; node
 * dimensions set real proportions. Seam/hard-edge vertices intentionally have separate normals.
 * No input controls subdivision directly. The shared arrays are read-only by contract. */
public final class UniversalGeometry {
    private UniversalGeometry() {}
    public static final String[] SHAPES = {"box","sphere","cylinder","cone","torus","tube","pyramid",
        "capsule","saddle","elbow","spring","gear","airfoil","ring","fairing","splitCollar","lens","tire","gable","cutBox","cutSphere","cutCylinder","lathe","extrusion"};
    public static final class Mesh {
        public final float[] positions, normals, uv;
        public final short[] indices;
        public final int byteSize;
        private Mesh(float[] p,float[] n,float[] t,short[] i) {
            positions=p; normals=n; uv=t; indices=i;
            byteSize=4*(p.length+n.length+t.length)+2*i.length;
        }
    }
    private static final int CACHE_BYTES=3*1024*1024;
    private static final LinkedHashMap<String,Mesh> CACHE=new LinkedHashMap<>(32,.75f,true);
    private static int bytes;
    public static synchronized void clearCache(){CACHE.clear();bytes=0;}
    public static synchronized int cacheBytes(){return bytes;}
    public static Mesh mesh(String shape,int quality){return mesh(shape,quality,5);}
    public static Mesh mesh(String shape,int quality,int turns){return mesh(shape,quality,turns,null);}
    public static synchronized Mesh mesh(String shape,int quality,int turns,double[][] profile) {
        if(quality<0||quality>2||shape==null||shape.length()>16||turns<1||turns>200||(!"spring".equals(shape)&&turns!=5))throw new IllegalArgumentException("Unsupported mesh");
        boolean turned="lathe".equals(shape),extruded="extrusion".equals(shape);
        if((turned||extruded)&&profile==null)profile=turned?new double[][]{{.3,-.5},{.5,0},{.2,.5}}:new double[][]{{-.45,-.5},{.45,-.5},{0,.5}};
        if(profile!=null)checkProfile(shape,profile);
        String key=shape+"/"+quality+"/"+turns+(profile==null?"":Arrays.deepToString(profile));
        Mesh hit=CACHE.get(key); if(hit!=null)return hit;
        int n=new int[]{12,24,40}[quality];
        Builder b=new Builder();
        switch(shape){
          case "sphere": ellipse(b,n,false); break;
          case "capsule":ellipse(b,n,true);break;
          case "cylinder": side(b,n,.5,-.5,.5,.5); cap(b,n,.5,-.5,false);cap(b,n,.5,.5,true);break;
          case "cone": side(b,n,.5,-.5,0,.5); cap(b,n,.5,-.5,false);break;
          case "tube":side(b,n,.5,-.5,.5,.5); side(b,n,.34,.5,.34,-.5);
              annulus(b,n,.34,.5,.5,true);annulus(b,n,.34,.5,-.5,false);break;
          case "torus":ring(b,n,max(8,n/2),false,false);break;
          case "ring":ring(b,n*2,8,false,true);break;
          case "spring":{
              // Every requested turn is present at every level. Bound both circumference
              // samples and tube cross-section independently to fit our 8192-vertex budget.
              int cross=max(4,min(max(8,n/2),7700/(turns*8)-1));
              int each=min(n,7700/((cross+1)*turns));
              ring(b,turns*each,cross,true,false,turns);break;}
          case "box": box(b);break;
          case "pyramid":pyramid(b);break;
          case "gear":gear(b,n);break;
          case "airfoil":airfoil(b,n);break;
          case "fairing":fairing(b,n);break;
          case "splitCollar":splitCollar(b,n);break;
          case "elbow":elbow(b,n);break;
          case "lens": // Closed biconvex section, including its short cylindrical rim.
              lathe(b,n,new double[][]{{0,-.5},{.21,-.45},{.35,-.34},{.44,-.20},{.5,-.055},{.5,.055},{.44,.20},{.35,.34},{.21,.45},{0,.5}});break;
          case "tire": // Hollow annular tire: rounded shoulder, flat tread and a real through bore.
              lathe(b,n,new double[][]{{.31,-.45},{.40,-.5},{.47,-.42},{.5,-.25},{.5,.25},{.47,.42},{.40,.5},{.31,.45},{.30,.30},{.30,-.30},{.31,-.45}});break;
          case "lathe":lathe(b,n,profile);
              if(profile[0][0]>0)cap(b,n,profile[0][0],profile[0][1],false);
              if(profile[profile.length-1][0]>0)cap(b,n,profile[profile.length-1][0],profile[profile.length-1][1],true);break;
          case "extrusion":extrude(b,profile);break;
          case "cutBox":quarterBox(b);break;
          case "cutSphere":quarterRound(b,n,true);break;
          case "cutCylinder":quarterRound(b,n,false);break;
          case "gable":gable(b);break;
          case "saddle":saddle(b,n);break;
          default:throw new IllegalArgumentException("Unknown mesh");
        }
        Mesh result=b.finish();
        while(bytes+result.byteSize>CACHE_BYTES&&!CACHE.isEmpty()) {
            String oldest=CACHE.keySet().iterator().next();bytes-=CACHE.remove(oldest).byteSize;
        }
        CACHE.put(key,result);bytes+=result.byteSize;return result;
    }
    interface Vertex { double[] at(double u,double v); }
    // Returns x,y,z,nx,ny,nz; duplicated UV seam. tri() checks orientation against outward normals.
    private static void grid(Builder b,int nu,int nv,Vertex points){
        int base=b.count;
        for(int j=0;j<=nv;j++)for(int i=0;i<=nu;i++){
            double u=(double)i/nu,v=(double)j/nv;
            double[] a=points.at(u,v);b.vertex(a[0],a[1],a[2],a[3],a[4],a[5],u,v);
            if(i>0&&j>0){
                int k=base+j*(nu+1)+i;
                b.tri(k-nu-2,k-nu-1,k);b.tri(k-nu-2,k,k-1);
            }
        }
    }
    private static void ellipse(Builder b,int n,boolean capsule){
        double r=capsule?.25:.5,sep=capsule?.25:0;
        for(int hemisphere=0;hemisphere<2;hemisphere++){
            final boolean top=hemisphere==1;
            grid(b,n,n/4,(u,v)->{
                double a=2*PI*u,p=(top?v:v-1)*PI/2,ca=cos(a),sa=sin(a),cp=cos(p),sp=sin(p);
                return new double[]{r*cp*ca,r*sp+(top?sep:-sep),r*cp*sa,cp*ca,sp,cp*sa};
            });
        }
        if(capsule)side(b,n,r,-sep,r,sep);
    }
    private static void side(Builder b,int n,double r0,double y0,double r1,double y1) {
        grid(b,n,1,(u,v)->{double a=2*PI*u,r=r0+(r1-r0)*v,c=cos(a),s=sin(a);
            return new double[]{r*c,y0+(y1-y0)*v,r*s,c*(y1-y0),r0-r1,s*(y1-y0)};
        });
    }
    static void checkProfile(String shape,double[][] p){
        boolean turn="lathe".equals(shape);if((!turn&&!"extrusion".equals(shape))||p.length<(turn?2:3)||p.length>16)throw new IllegalArgumentException("Profile size");
        double maxR=0;
        for(int i=0;i<p.length;i++){
            double[] a=p[i];if(a==null||a.length!=2||!Double.isFinite(a[0])||!Double.isFinite(a[1])||a[0]<(turn?0:-.5)||a[0]>.5||Math.abs(a[1])>.5)throw new IllegalArgumentException("Profile coordinates");
            if(turn&&i>0&&(a[1]-p[i-1][1]<.001||(i<p.length-1&&a[0]==0)))throw new IllegalArgumentException("Profile height");
            maxR=max(maxR,a[0]);
        }
        if(turn){if(maxR<.01||p[p.length-1][1]-p[0][1]<.01)throw new IllegalArgumentException("Empty profile");}
        else for(int i=0;i<p.length;i++){int j=(i+1)%p.length;double[] a=p[i],c=p[j];
            for(int k=0;k<p.length;k++)if(k!=i&&k!=j&&((c[0]-a[0])*(p[k][1]-a[1])-(c[1]-a[1])*(p[k][0]-a[0]))<.0001)throw new IllegalArgumentException("Nonconvex profile");
        }
    }
    private static void extrude(Builder b,double[][] p){
        for(int i=0;i<p.length;i++){
            double[] a=p[i],c=p[(i+1)%p.length];
            grid(b,1,1,(u,v)->new double[]{a[0]+u*(c[0]-a[0]),a[1]+u*(c[1]-a[1]),v-.5,c[1]-a[1],a[0]-c[0],0});
        }
        for(int e:new int[]{-1,1})for(int i=1;i<p.length-1;i++)
            flat(b,new double[]{p[0][0],p[0][1],e*.5},new double[]{p[i][0],p[i][1],e*.5},new double[]{p[i+1][0],p[i+1][1],e*.5},new double[]{0,0,e});
    }
    /** Revolve an ordered radial/height section with explicit seams. Sign of the height
     * derivative flips the normals on inner barrel walls. Profiles are bounded, app-owned data. */
    private static void lathe(Builder b,int n,double[][] profile){
        for(int i=1;i<profile.length;i++){double[] a=profile[i-1],z=profile[i];
            if(a[1]==z[1])annulus(b,n,min(a[0],z[0]),max(a[0],z[0]),a[1],a[0]>z[0]);
            else side(b,n,a[0],a[1],z[0],z[1]);
        }
    }
    // A genuine local cutaway. Full extents and pivot stay unchanged; the absent +X/+Z
    // quadrant is bounded by newly generated solid cross-section faces, not translucency.
    private static void quarterRound(Builder b,int n,boolean sphere){
        int around=3*n/4,vert=sphere?n/2:1;
        grid(b,around,vert,(u,v)->{
            double a=(.5+1.5*u)*PI, p=(v-.5)*PI, r=sphere?.5*cos(p):.5, y=sphere?.5*sin(p):v-.5;
            return new double[]{r*cos(a),y,r*sin(a),(sphere?cos(p):1)*cos(a),sphere?sin(p):0,(sphere?cos(p):1)*sin(a)};
        });
        if(!sphere)for(int e:new int[]{-1,1}){
            grid(b,around,1,(u,v)->{double a=(.5+1.5*u)*PI;
                return new double[]{.5*v*cos(a),e*.5,.5*v*sin(a),0,e,0};});
        }
        for(int e=0;e<2;e++){final boolean xFace=e==0;
            grid(b,1,vert,(u,v)->{double p=(v-.5)*PI,r=sphere?.5*cos(p):.5,y=sphere?.5*sin(p):v-.5;
                return new double[]{xFace?0:u*r,y,xFace?u*r:0,xFace?1:0,0,xFace?0:1};});
        }
    }
    private static void quarterBox(Builder b){
        double[][] loop={{-.5,-.5},{.5,-.5},{.5,0},{0,0},{0,.5},{-.5,.5}};
        for(int i=0;i<6;i++){double[] a=loop[i],c=loop[(i+1)%6];
            grid(b,1,1,(u,v)->new double[]{a[0]+u*(c[0]-a[0]),v-.5,a[1]+u*(c[1]-a[1]),c[1]-a[1],0,a[0]-c[0]});
        }
        for(int e:new int[]{-1,1})for(int half=0;half<2;half++){
            final boolean lower=half==0;
            grid(b,1,1,(u,v)->new double[]{-.5+u*(lower?1:.5),e*.5,(lower?-.5:0)+.5*v,0,e,0});
        }
    }
    /** Closed triangular roof cross section extruded along the ridge (Z). */
    private static void gable(Builder b){
        double[][] edge={{-.5,-.5},{.5,-.5},{0,.5}};
        for(int i=0;i<3;i++){double[] a=edge[i],c=edge[(i+1)%3];
            grid(b,1,1,(u,v)->new double[]{a[0]+u*(c[0]-a[0]),a[1]+u*(c[1]-a[1]),v-.5,c[1]-a[1],a[0]-c[0],0});
        }
        for(int sign:new int[]{-1,1}){
            double z=.5*sign;flat(b,new double[]{-.5,-.5,z},new double[]{.5,-.5,z},new double[]{0,.5,z},new double[]{0,0,sign});
        }
    }
    private static void cap(Builder b,int n,double r,double y,boolean top){annulus(b,n,0,r,y,top);}
    private static void annulus(Builder b,int n,double r0,double r1,double y,boolean top){
        grid(b,n,1,(u,v)->{double a=2*PI*u,r=r0+(r1-r0)*v;
            return new double[]{r*cos(a),y,r*sin(a),0,top?1:-1,0};
        });
    }
    // A tube swept in an orthonormal frame tangent to a closed ring or open helix.
    private static void ring(Builder b,int steps,int cross,boolean helix,boolean thin){ring(b,steps,cross,helix,thin,5);}
    private static void ring(Builder b,int steps,int cross,boolean helix,boolean thin,int turns){
        double R=thin?.493:helix?.40:.35,r=thin?.0065:helix?min(.042,.33/turns):.15,turn=helix?2*turns*PI:2*PI,rise=helix?.88:0;
        Vertex form=(u,v)->{
            double a=u*turn,t=2*PI*v,c=cos(a),s=sin(a),l=hypot(turn*R,rise);
            double nx=c*cos(t)-s*rise/l*sin(t),ny=-turn*R/l*sin(t),nz=s*cos(t)+c*rise/l*sin(t);
            return new double[]{R*c+r*nx,(u-.5)*rise+r*ny,R*s+r*nz,nx,ny,nz};
        };
        grid(b,steps,cross,form);
        if(helix)for(int end=0;end<2;end++){
            final int e=end;double a=e*turn,k=e==0?-1:1;
            double[] normal={-k*turn*R*sin(a),k*rise,k*turn*R*cos(a)};
            grid(b,cross,1,(u,v)->{double[] p=form.at(e,u);return new double[]{
                R*cos(a)+v*(p[0]-R*cos(a)),(e-.5)*rise+v*(p[1]-(e-.5)*rise),
                R*sin(a)+v*(p[2]-R*sin(a)),normal[0],normal[1],normal[2]};
            });
        }
    }
    private static void flat(Builder b,double[] a,double[] c,double[] d, double[] outward){
        double x=(c[1]-a[1])*(d[2]-a[2])-(c[2]-a[2])*(d[1]-a[1]);
        double y=(c[2]-a[2])*(d[0]-a[0])-(c[0]-a[0])*(d[2]-a[2]);
        double z=(c[0]-a[0])*(d[1]-a[1])-(c[1]-a[1])*(d[0]-a[0]);
        if(x*outward[0]+y*outward[1]+z*outward[2]<0){x=-x;y=-y;z=-z;}
        int k=b.count;b.vertex(a[0],a[1],a[2],x,y,z,0,0);b.vertex(c[0],c[1],c[2],x,y,z,1,0);
        b.vertex(d[0],d[1],d[2],x,y,z,1,1);b.tri(k,k+1,k+2);
    }
    // Star-shaped XZ polygon (CCW in its XZ plane) extruded along Y.
    private static void poly(Builder b,double[] x,double[] z,double height){
        double h=height/2;
        for(int i=0;i<x.length;i++){
            int j=(i+1)%x.length;
            double[] lo={x[i],-h,z[i]},hi={x[i],h,z[i]},lo2={x[j],-h,z[j]},hi2={x[j],h,z[j]};
            double[] out={z[j]-z[i],0,x[i]-x[j]};
            flat(b,lo,lo2,hi2,out);flat(b,lo,hi2,hi,out);
            flat(b,new double[]{0,-h,0},lo,lo2,new double[]{0,-1,0});
            flat(b,new double[]{0,h,0},hi,hi2,new double[]{0,1,0});
        }
    }
    private static void box(Builder b){
        for(int axis=0;axis<3;axis++)for(int sign=-1;sign<=1;sign+=2){
            final int face=axis,side=sign;
            grid(b,1,1,(u,v)->{double[] p=new double[6];p[face]=side*.5;
                p[(face+1)%3]=u-.5;p[(face+2)%3]=v-.5;p[face+3]=side;return p;});
        }
    }
    private static void gear(Builder b,int n){
        // Fixed twelve teeth at all LODs; changing quality never changes gear timing.
        int k=48;double[] x=new double[k],z=new double[k];
        for(int i=0;i<k;i++){double a=2*PI*i/k,rad=(i%4==1||i%4==2)?.5:.405;
            x[i]=rad*cos(a);z[i]=rad*sin(a);}
        poly(b,x,z,.16);
    }
    private static void pyramid(Builder b){
        double[][] p={{-.5,-.5,-.5},{.5,-.5,-.5},{.5,-.5,.5},{-.5,-.5,.5}};
        for(int i=0;i<4;i++){
            double[] a=p[i],d=p[(i+1)%4];flat(b,a,d,new double[]{0,.5,0},new double[]{a[0]+d[0],0,a[2]+d[2]});
        }
        flat(b,p[0],p[1],p[2],new double[]{0,-1,0});flat(b,p[0],p[2],p[3],new double[]{0,-1,0});
    }
    private static void elbow(Builder b,int n){
        double R=.72,r=.18;
        Vertex f=(u,v)->{double a=u*PI/2,t=v*2*PI,nx=cos(a)*cos(t),ny=sin(a)*cos(t),nz=sin(t);
            return new double[]{R*cos(a)+r*nx,R*sin(a)+r*ny,r*nz,nx,ny,nz};};
        grid(b,n/2,n,f);
        for(int end=0;end<2;end++){final int e=end;double a=e*PI/2,sign=e==0?-1:1;
            grid(b,n,1,(u,v)->{double[] p=f.at(e,u);
                return new double[]{R*cos(a)+v*(p[0]-R*cos(a)),R*sin(a)+v*(p[1]-R*sin(a)),v*p[2],-sign*sin(a),sign*cos(a),0};});}
    }
    // Generic X-axis streamlined shell, round core through midbody with smooth end tapers.
    private static void fairing(Builder b,int n){
        grid(b,2*n,n,(u,v)->{
            double x=2*u-1,center=x<0?.34:.58,reach=1-center,ax=abs(x);
            double t=max(0,(ax-center)/reach),r=sqrt(max(0,1-t*t)),a=2*PI*v;
            double dx=ax<=center?0:copySign(t/reach,x);
            return new double[]{x*.5,r*.5*cos(a),r*.5*sin(a),dx,r*cos(a),r*sin(a)};
        });
    }
    // 168-degree hollow contact shoe around the Y axis, with two closed insulating gap faces.
    private static void splitCollar(Builder b,int n){
        double start=PI/30,sweep=PI-2*start,inner=.35,outer=.5;
        for(int f=0;f<4;f++){final int side=f;
            grid(b,n,1,(u,v)->{double a=start+sweep*u,c=cos(a),s=sin(a);
                double r=side<2?(side==0?outer:inner):inner+(outer-inner)*v;
                double y=side<2?v-.5:side==2?.5:-.5,sgn=side==0?1:-1;
                return new double[]{r*c,y,r*s,side<2?sgn*c:0,side<2?0:side==2?1:-1,side<2?sgn*s:0};
            });
        }
        for(int end=0;end<2;end++){final double a=start+sweep*end,c=cos(a),s=sin(a),k=end==0?-1:1;
            grid(b,1,1,(u,v)->{double r=inner+(outer-inner)*u;return new double[]{r*c,v-.5,r*s,-k*s,0,k*c};});
        }
    }
    private static void saddle(Builder b,int n){
        grid(b,n,n,(u,v)->{double x=u-.5,z=v-.5;return new double[]{x,x*x-z*z,z,-2*x,1,2*z};});
    }
    // Closed, tapered/swept airfoil along +Z; cosine-spaced chord samples at the leading edge.
    private static void airfoil(Builder b,int n){
        double[][][] rim=new double[2][2*n][3];
        for(int k=0;k<2;k++)for(int i=0;i<2*n;i++){
            double t=(1-cos(PI*(i<=n?i:2*n-i)/n))/2;
            double thick=.75*(.2969*sqrt(t)-.126*t-.3516*t*t+.2843*t*t*t-.1036*t*t*t*t);
            double chord=k==0?1:.48;
            rim[k][i]=new double[]{(t-.5)*chord+.24*k,(i<=n?1:-1)*thick*chord,(k-.5)};
        }
        for(int i=0;i<2*n;i++){
            int j=(i+1)%(2*n);
            double[] a=rim[0][i],d=rim[0][j],c=rim[1][i],f=rim[1][j];
            double[] outward={a[1]-d[1],d[0]-a[0],0};
            flat(b,a,d,c,outward);flat(b,c,d,f,outward);
            flat(b,new double[]{-.15,0,-.5},a,d,new double[]{0,0,-1});
            flat(b,new double[]{.168,0,.5},c,f,new double[]{0,0,1});
        }
    }

    private static final class Builder {
        float[] p=new float[768],n=new float[768],uv=new float[512];short[] ix=new short[1024];int count,used;
        void vertex(double x,double y,double z,double a,double c,double d,double u,double v){
            if(count>=8192)throw new IllegalStateException("Vertex budget");
            if(3*count==p.length){p=Arrays.copyOf(p,p.length*2);n=Arrays.copyOf(n,n.length*2);uv=Arrays.copyOf(uv,uv.length*2);}
            double len=sqrt(a*a+c*c+d*d);if(!(len>1e-12))throw new IllegalStateException("Zero normal");
            int k=count*3;p[k]=(float)x;p[k+1]=(float)y;p[k+2]=(float)z;n[k]=(float)(a/len);n[k+1]=(float)(c/len);n[k+2]=(float)(d/len);
            uv[count*2]=(float)u;uv[count*2+1]=(float)v;count++;
        }
        void tri(int a,int b,int c){
            double x=p[3*b]-p[3*a],y=p[3*b+1]-p[3*a+1],z=p[3*b+2]-p[3*a+2];
            double i=p[3*c]-p[3*a],j=p[3*c+1]-p[3*a+1],k=p[3*c+2]-p[3*a+2];
            double nx=y*k-z*j,ny=z*i-x*k,nz=x*j-y*i;
            if(nx*nx+ny*ny+nz*nz<1e-20)return;
            double dot=nx*(n[3*a]+n[3*b]+n[3*c])+ny*(n[3*a+1]+n[3*b+1]+n[3*c+1])+nz*(n[3*a+2]+n[3*b+2]+n[3*c+2]);
            if(dot<0){int tmp=b;b=c;c=tmp;}
            if(used+3>ix.length)ix=Arrays.copyOf(ix,2*ix.length);
            ix[used++]=(short)a;ix[used++]=(short)b;ix[used++]=(short)c;
        }
        Mesh finish(){
            double[] lo={1e9,1e9,1e9},hi={-1e9,-1e9,-1e9};
            for(int i=0;i<count*3;i++){int j=i%3;lo[j]=min(lo[j],p[i]);hi[j]=max(hi[j],p[i]);}
            for(int i=0;i<count;i++){
                double len=0;for(int j=0;j<3;j++){int k=i*3+j;double w=hi[j]-lo[j];
                    if(!(w>1e-6))throw new IllegalStateException("Empty extent");
                    p[k]=(float)((p[k]-(lo[j]+hi[j])*.5)/w); n[k]*=(float)w;len+=n[k]*n[k];}
                for(int j=0;j<3;j++)n[i*3+j]/=(float)sqrt(len);
            }
            return new Mesh(Arrays.copyOf(p,3*count),Arrays.copyOf(n,3*count),Arrays.copyOf(uv,2*count),Arrays.copyOf(ix,used));
        }
    }
}
