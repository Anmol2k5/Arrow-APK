package dev.arrow.apk.drawing;

public final class UniversalOrbitSelfTest {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        UniversalOrbit o=new UniversalOrbit();o.frame(11,-3,4,10,false);
        for(double ratio:new double[]{.2,1,3}){
            check(o.distance(ratio)*Math.sin(UniversalOrbit.halfFov(ratio))>=o.radius);
            double[] eye=new double[3];o.eye(ratio,eye);check(Math.abs(Math.hypot(Math.hypot(eye[0]-11,eye[1]+3),eye[2]-4)-o.distance(ratio))<1e-6);
        }
        double s=o.span;o.zoom(2);check(o.span==s/2);o.zoom(Double.NaN);check(o.span==s/2);o.zoom(1e12);check(o.span==o.radius*.025);
        o.orbit(0,1e7);check(o.pitch<Math.PI/2);o.pan(8,8,500,400);check(o.x!=11);
        o.frame(1,2,3,1,true);for(int i=0;i<300;i++)o.advance(.016);
        check(!o.moving&&o.x==1&&o.y==2&&o.z==3);o.frame(Double.NaN,0,0,1,false);check(o.x==1);
        System.out.println("UniversalOrbit camera fitting, zoom, focus and pan passed.");
    }
}
