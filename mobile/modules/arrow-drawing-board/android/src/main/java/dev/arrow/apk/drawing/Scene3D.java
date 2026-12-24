package dev.arrow.apk.drawing;

import static java.lang.Math.*;

/** Small bounded mesh rasterizer. Camera looks down -Z, with +Y up. */
public final class Scene3D {
    public static final int SIZE = 448;
    private final int[] pixels = new int[SIZE * SIZE];
    private final float[] depth = new float[pixels.length];
    private double cy, sy, cp, sp, focal;
    private static final int STEEL=0xABC5DA, GOLD=0xFFA62A, BLUE=0x428CFF, DARK=0x384F72;

    static final class V {
        final double x,y,z;
        V(double x,double y,double z){this.x=x;this.y=y;this.z=z;}
        V plus(V b){return new V(x+b.x,y+b.y,z+b.z);}
        V minus(V b){return new V(x-b.x,y-b.y,z-b.z);}
        V times(double f){return new V(x*f,y*f,z*f);}
        double dot(V b){return x*b.x+y*b.y+z*b.z;}
        V cross(V b){return new V(y*b.z-z*b.y,z*b.x-x*b.z,x*b.y-y*b.x);}
        V unit(){return times(1/sqrt(dot(this)));}
    }
    V view(V p){
        double z=cy*p.z-sy*p.x;
        return new V(cy*p.x+sy*p.z,cp*p.y-sp*z,sp*p.y+cp*z);
    }
    private V project(V p){
        double inv=1/(7-p.z);
        return new V(SIZE*.5+p.x*focal*inv,SIZE*.5-p.y*focal*inv,inv);
    }
    private static int channel(int base,double diffuse,double highlight){
        return min(255,(int)((base&255)*diffuse+highlight));
    }
    private static final V LIGHT=new V(-.45,.72,.63).unit(), HALF=LIGHT.plus(new V(0,0,1)).unit();
    void face(V a,V b,V c,int color){
        V n=b.minus(a).cross(c.minus(a));
        if(n.dot(n)<1e-14)return;
        n=n.unit();
        if(n.dot(new V(-a.x,-a.y,7-a.z))<0)n=n.times(-1);
        double diffuse=.44+.62*max(0,n.dot(LIGHT)),shine=54*pow(max(0,n.dot(HALF)),24);
        int rgb=0xff000000 | channel(color>>16,diffuse,shine)<<16 |
            channel(color>>8,diffuse,shine)<<8 | channel(color,diffuse,shine);
        raster(project(a),project(b),project(c),rgb);
    }
    // Reciprocal camera depth is affine across a projected triangle.
    void raster(V a,V b,V c,int rgb){
        double ux=b.x-a.x,uy=b.y-a.y,vx=c.x-a.x,vy=c.y-a.y;
        double det=ux*vy-uy*vx;
        if(abs(det)<1e-7)return;
        int l=max(0,(int)ceil(min(a.x,min(b.x,c.x)))),r=min(SIZE-1,(int)floor(max(a.x,max(b.x,c.x))));
        int t=max(0,(int)ceil(min(a.y,min(b.y,c.y)))),bottom=min(SIZE-1,(int)floor(max(a.y,max(b.y,c.y))));
        double du=vy/det,dv=-uy/det;
        for(int y=t;y<=bottom;y++){
            double u=((l-a.x)*vy-(y-a.y)*vx)/det,v=((y-a.y)*ux-(l-a.x)*uy)/det;
            for(int x=l;x<=r;x++,u+=du,v+=dv){
                if(u< -1e-7||v< -1e-7||u+v>1.0000001)continue;
                int i=y*SIZE+x;
                float z=(float)(a.z+(b.z-a.z)*u+(c.z-a.z)*v);
                if(z>depth[i]){pixels[i]=rgb;depth[i]=z;}
            }
        }
    }
    private void quad(V a,V b,V c,V d,int color){
        face(a,b,c,color);face(a,c,d,color);
    }
    private void cylinder(V a,V b,double r,int color){
        V axis=b.minus(a).unit();
        V u=axis.cross(abs(axis.z)<.9?new V(0,0,1):new V(0,1,0)).unit().times(r);
        V v=axis.cross(u),av=view(a),bv=view(b),prev=null,last=null;
        for(int i=0;i<=32;i++){
            double angle=2*PI*i/32;
            V delta=u.times(cos(angle)).plus(v.times(sin(angle)));
            V p=view(a.plus(delta)),q=view(b.plus(delta));
            if(i>0){quad(prev,p,q,last,color);face(av,p,prev,color);face(bv,last,q,color);}
            prev=p;last=q;
        }
    }
    private void sphere(V center,double r,int color){
        V[] previous=new V[29];
        for(int j=0;j<=16;j++){
            double lat=PI*(j/16.0-.5);
            V left=null,aboveLeft=null;
            for(int i=0;i<=28;i++){
                double a=2*PI*i/28;
                V p=view(center.plus(new V(cos(lat)*cos(a),sin(lat),cos(lat)*sin(a)).times(r)));
                if(j>0&&i>0)quad(aboveLeft,previous[i],p,left,color);
                left=p;aboveLeft=previous[i];previous[i]=p;
            }
        }
    }
    private void cube(){
        V[] p=new V[8];
        for(int i=0;i<8;i++)p[i]=view(new V((i&1)*2-1,(i&2)-1,(i&4)*.5-1));
        quad(p[0],p[1],p[3],p[2],0x9D7BFF);quad(p[4],p[5],p[7],p[6],BLUE);
        quad(p[0],p[1],p[5],p[4],0xED647F);quad(p[2],p[3],p[7],p[6],GOLD);
        quad(p[0],p[2],p[6],p[4],0x3ACFB7);quad(p[1],p[3],p[7],p[5],0x53D5EE);
    }
    private void water(){
        V oxygen=new V(0,-.35,0);
        double a=toRadians(104.5/2);
        for(int side:new int[]{-1,1}){
            V h=oxygen.plus(new V(side*sin(a),cos(a),0).times(1.43));
            cylinder(oxygen,h,.115,STEEL);sphere(h,.46,0xE5F4FF);
        }
        sphere(oxygen,.74,0xFB405F);
    }
    static final double R=.55, L=1.65, BASE=-.95;
    static double pistonHeight(double angle){
        double x=R*sin(angle);
        return BASE+R*cos(angle)+sqrt(L*L-x*x);
    }
    private void shaft(double x,double y,double start,double end,double radius,int color){
        cylinder(new V(x,y,start),new V(x,y,end),radius,color);
    }
    private void piston(double angle){
        double x=R*sin(angle),y=BASE+R*cos(angle),h=pistonHeight(angle);
        shaft(0,BASE,-.83,-.38,.20,STEEL);
        shaft(0,BASE,-.44,-.22,.78,BLUE);
        shaft(0,BASE,-.225,-.20,.63,DARK);
        shaft(0,BASE,-.2,-.16,.19,STEEL);
        shaft(x,y,-.21,.22,.17,GOLD);
        cylinder(new V(x,y,0),new V(0,h,0),.115,STEEL);
        shaft(x,y,-.12,.15,.24,STEEL);shaft(x,y,.15,.19,.13,GOLD);
        cylinder(new V(0,h-.24,0),new V(0,h+.34,0),.51,STEEL);
        for(double dy:new double[]{.09,.19,.29})
            cylinder(new V(0,h+dy,0),new V(0,h+dy+.038,0),.52,DARK);
        shaft(0,h,-.52,.52,.11,GOLD);
    }
    // Tooth corners and helical centerline adapted from OpenClicky figure3d.js
    // (3893bf7d, MIT, see assets/licenses/OpenClicky-MIT.txt). Native triangles
    // replace Three.js extrusion and tubes. Both wheels share a tooth pitch.
    private static final double[] CORNER={0,.15,.45,.60};
    private void gear(double center,int teeth,double angle,int color){
        double pitch=teeth*.05, bore=pitch*.25;
        V outer=null,inner=null,backOuter=null,backInner=null;
        for(int i=0;i<=teeth*4;i++){
            int k=i%4;
            double a=angle+(i/4+CORNER[k]-.30)*2*PI/teeth;
            double r=pitch+((k==1||k==2)?.075:-.09);
            double x=cos(a),y=sin(a);
            V p=view(new V(center+r*x,r*y,.13)),q=view(new V(center+bore*x,bore*y,.13));
            V u=view(new V(center+r*x,r*y,-.13)),v=view(new V(center+bore*x,bore*y,-.13));
            if(i>0){
                quad(outer,p,q,inner,color);
                quad(backOuter,u,v,backInner,color);
                quad(outer,p,u,backOuter,color);
                quad(inner,q,v,backInner,DARK);
            }
            outer=p;inner=q;backOuter=u;backInner=v;
        }
        shaft(center+pitch*.65*cos(angle),pitch*.65*sin(angle),.129,.145,.065,0xF3F7FF);
    }
    static double drivenAngle(double phase){return PI/24-phase/2;}
    private void gears(double phase){
        gear(-1.2,12,phase,GOLD);
        gear(.6,24,drivenAngle(phase),BLUE);
    }

    static double springHeight(double phase){return 2.28+.65*cos(phase);}
    private void spring(double phase){
        final int coils=6,steps=coils*24,sides=10;
        double height=springHeight(phase),radius=.61,wire=.095;
        double low=-1.46,high=low+height;
        cylinder(new V(0,low-.17,0),new V(0,low-wire,0),.87,DARK);
        cylinder(new V(0,high+wire,0),new V(0,high+.19,0),.87,BLUE);
        V[] previous=new V[sides+1];
        for(int i=0;i<=steps;i++){
            double t=(double)i/steps,a=t*coils*2*PI;
            V radial=new V(cos(a),0,sin(a));
            V center=radial.times(radius).plus(new V(0,low+t*height,0));
            // Tilt the wire section to stay perpendicular to the changing helix.
            V tangent=new V(-radius*sin(a),height/(coils*2*PI),radius*cos(a));
            V cross=tangent.cross(radial).unit();
            V left=null,aboveLeft=null;
            for(int j=0;j<=sides;j++){
                double theta=j*2*PI/sides;
                V p=view(center.plus(radial.times(wire*cos(theta))).plus(cross.times(wire*sin(theta))));
                if(j>0){
                    if(i>0)quad(aboveLeft,previous[j],p,left,GOLD);
                    if(i==0||i==steps)face(view(center),left,p,GOLD);
                }
                aboveLeft=previous[j];previous[j]=p;left=p;
            }
        }
    }
    private String lastPacket;
    private PartMesh lastMesh;
    int[] pixels(){return pixels;}
    public int[] render(String model,double yaw,double pitch,double zoom,double phase){
        java.util.Arrays.fill(depth,0);
        java.util.Arrays.fill(pixels,0xff101A30);
        if(!Double.isFinite(yaw)||!Double.isFinite(pitch)||!Double.isFinite(zoom)||!Double.isFinite(phase))return pixels;
        cy=cos(yaw);sy=sin(yaw);cp=cos(pitch);sp=sin(pitch);
        focal=SIZE*1.60*max(.6,min(2.3,zoom));
        if(model.startsWith("parts;")){
            if(!model.equals(lastPacket)){
                lastMesh=PartMesh.read(model);
                lastPacket=lastMesh==null?null:model;
            }
            if(lastMesh!=null)lastMesh.draw(this);
            return pixels;
        }
        switch(model){
            case "water":water();break;
            case "piston":piston(phase);break;
            case "cube":cube();break;
            case "gears":gears(phase);break;
            case "spring":spring(phase);break;
        }
        return pixels;
    }
}
