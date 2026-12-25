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
        o.orbit(18,7);o.pan(1,2,400,800);o.zoom(1.3);double[] saved=o.bookmark();
        UniversalOrbit restored=new UniversalOrbit();check(restored.restore(saved));
        check(java.util.Arrays.equals(saved,restored.bookmark()));check(!restored.moving);
        check(!restored.restore(null)&&!restored.restore(new double[8]));
        for(int i=0;i<7;i++){
            double[] bad=saved.clone();bad[i]=Double.NaN;check(!restored.restore(bad));
            bad[i]=Double.POSITIVE_INFINITY;check(!restored.restore(bad));
        }
        for(double[] bad:new double[][]{{1e11,0,0,1,1,0,0},{0,0,0,0,1,0,0},{0,0,0,1,51,0,0},
            {0,0,0,1,.024,0,0},{0,0,0,1,1,6.28,0},{0,0,0,1,1,0,1.521}})check(!restored.restore(bad));
        check(java.util.Arrays.equals(saved,restored.bookmark())); // rejected inputs don't partially move camera
        check(o.moveFromPresented(saved,"front")&&o.yaw==0&&o.pitch==0);
        check(o.moveFromPresented(saved,"right")&&Math.abs(o.yaw-Math.IEEEremainder(saved[5]+Math.PI/8,2*Math.PI))<1e-7);
        check(o.moveFromPresented(saved,"in")&&Math.abs(o.span-Math.max(o.radius*.025,saved[4]/1.3))<1e-7);
        double[] now=o.bookmark();check(!o.moveFromPresented(saved,"javascript")&&java.util.Arrays.equals(o.bookmark(),now));
        check(!o.moveFromPresented(new double[3],"out")&&java.util.Arrays.equals(o.bookmark(),now));
        System.out.println("UniversalOrbit fitting, zoom, focus, pan, safe bookmark roundtrip and transactional invalid input rejection passed.");
    }
}
