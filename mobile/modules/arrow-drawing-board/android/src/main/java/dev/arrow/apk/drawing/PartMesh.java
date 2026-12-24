package dev.arrow.apk.drawing;

import static java.lang.Math.*;
import java.util.ArrayList;
import dev.arrow.apk.drawing.Scene3D.V;

/** Bounded, indexed part geometry. Only numeric recipes cross the native boundary.
 * A static scene builds once, then the camera projects its cached vertices. */
final class PartMesh {
    private static final int[] COLORS={0x5B9BFF,0xED5860,0x38BF91,0xFFB334,0xB692FF,0xE9F5FF,0x42536F,0x32CBDE};
    private final ArrayList<V> vertices=new ArrayList<>();
    private final ArrayList<int[]> faces=new ArrayList<>();
    private V[] camera;
    private int[] part;
    private int base;
    private double sx,cx,sy,cy,sz,cz;
    private static final int MAX_PARTS=18;

    static PartMesh read(String packet){
        if(packet.length()>1600||!packet.startsWith("parts;"))return null;
        String[] lines=packet.split(";",-1);
        if(lines.length<2||lines.length>MAX_PARTS+1)return null;
        PartMesh mesh=new PartMesh();
        try{
            for(int j=1;j<lines.length;j++){
                String[] values=lines[j].split(":",-1);
                if(values.length!=11)return null;
                int[] p=new int[11];
                for(int i=0;i<11;i++){
                    if(values[i].length()>4)return null;
                    int v=Integer.parseInt(values[i]);
                    int min=i<2?0:i<5?-100:i<8?1:-360;
                    int max=i==0?9:i==1?COLORS.length-1:i<5?100:i<8?200:360;
                    if(v<min||v>max)return null;
                    p[i]=v;
                }
                mesh.add(p);
            }
        }catch(NumberFormatException e){return null;}
        mesh.fit();
        return mesh;
    }
    private void vertex(double x,double y,double z){
        x*=part[5];y*=part[6];z*=part[7];
        double u=y*cx-z*sx,v=y*sx+z*cx;
        double w=x*cy+v*sy;
        vertices.add(new V(w*cz-u*sz+part[2],w*sz+u*cz+part[3],v*cy-x*sy+part[4]));
    }
    private void quad(int a,int b,int c,int d){
        int color=COLORS[part[1]];
        faces.add(new int[]{base+a,base+b,base+c,color});
        faces.add(new int[]{base+a,base+c,base+d,color});
    }
    private void add(int[] p){
        part=p;base=vertices.size();
        sx=sin(toRadians(p[8]));cx=cos(toRadians(p[8]));
        sy=sin(toRadians(p[9]));cy=cos(toRadians(p[9]));
        sz=sin(toRadians(p[10]));cz=cos(toRadians(p[10]));
        if(p[0]==0||p[0]==6){
            for(int i=0;i<8;i++){
                double half=p[0]==6&&(i&2)!=0?0:.5;
                vertex((i&1)==0?-half:half,(i&2)==0?-.5:.5,(i&4)==0?-half:half);
            }
            quad(0,1,3,2);quad(4,5,7,6);quad(0,1,5,4);
            quad(2,3,7,6);quad(0,2,6,4);quad(1,3,7,5);
            return;
        }
        // Each row is a ring, except for the open mathematical surface.
        int columns=20,rows;
        switch(p[0]){
            case 1:rows=12;break; // ellipsoid
            case 2:rows=3;break; // capped cylinder
            case 3:rows=2;break; // cone
            case 4:rows=10;break; // torus
            case 5:rows=4;break; // hollow tube
            case 7:rows=13;break; // capsule
            case 8:rows=16;columns=16;break; // saddle
            default:rows=16;columns=10; // elbow
        }
        for(int j=0;j<=rows;j++){
            double t=(double)j/rows,r=.5,h=t-.5;
            switch(p[0]){
                case 1:r=.5*sin(PI*t);h=-.5*cos(PI*t);break;
                case 2:r=j==0||j==3?0:.5;h=j<2?-.5:.5;break;
                case 3:r=j==1?.5:0;h=j==2?.5:-.5;break;
                case 4:r=.36+.14*cos(2*PI*t);h=.5*sin(2*PI*t);break;
                case 5:r=j==0||j>=3?.34:.5;h=j==2||j==3?.5:-.5;break;
                case 7:
                    double a=PI*(j<=6?j:j-1)/12;
                    r=.5*sin(a);h=(j<=6?-.25:.25)-.25*cos(a);break;
            }
            for(int i=0;i<=columns;i++){
                double u=(double)i/columns,angle=2*PI*u;
                if(p[0]==8){
                    double x=u-.5,z=t-.5;
                    vertex(x,2*(x*x-z*z),z);
                }else if(p[0]==9){
                    double bend=t*PI/2,rad=.8+.2*cos(angle);
                    vertex(rad*cos(bend)-.5,rad*sin(bend)-.5,.5*sin(angle));
                }else vertex(r*cos(angle),h,r*sin(angle));
                if(i>0&&j>0){
                    int at=j*(columns+1)+i;
                    quad(at-columns-2,at-columns-1,at,at-1);
                }
            }
        }
    }
    private void fit(){
        double l=300,b=300,f=300,r=-300,t=-300,k=-300;
        for(V p:vertices){
            l=min(l,p.x);r=max(r,p.x);b=min(b,p.y);t=max(t,p.y);f=min(f,p.z);k=max(k,p.z);
        }
        V center=new V((l+r)/2,(b+t)/2,(f+k)/2);
        double radius=0;
        for(V p:vertices){V q=p.minus(center);radius=max(radius,q.dot(q));}
        double scale=1.84/sqrt(max(radius,.0001));
        for(int i=0;i<vertices.size();i++)vertices.set(i,vertices.get(i).minus(center).times(scale));
        camera=new V[vertices.size()];
    }
    void draw(Scene3D engine){
        for(int i=0;i<camera.length;i++)camera[i]=engine.view(vertices.get(i));
        for(int[] f:faces)engine.face(camera[f[0]],camera[f[1]],camera[f[2]],f[3]);
    }
}
