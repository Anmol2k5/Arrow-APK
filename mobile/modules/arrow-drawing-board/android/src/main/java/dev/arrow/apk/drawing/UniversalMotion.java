package dev.arrow.apk.drawing;

/** Small closed set of illustrative motions for the bundled models. Pure, no per-frame allocation.
 * Call with arrays of 3 floats, in scene units and Euler degrees. On false callers use rest pose.
 * No executable scene commands. Engine uses its own playback clock and can suspend it on pause. */
final class UniversalMotion {
    private UniversalMotion() {}
    private static final double R=1.15, L=3.35, OY=-2.7;
    // Outside the cell only. Restarts at the positive terminal after a traversal;
    // no claim about drift speed or microscopic transport inside the source.
    private static final double[][] DC_LOOP={{-2,.35},{-2,1.45},{2,1.45},{2,-1.45},{-2,-1.45},{-2,-.35}};
    private static final double[][] CIRCULATION={
        {-2.02,3.4,.1}, {-2.02,2.2,.1}, {-1.41,1.0,.42}, {-1.27,.25,1.25}, {-.92,-1.03,.64},
        {-.46,.78,1.47}, {-.15,1.57,1.26}, {-.8,2.45,.73}, {-3.68,2.50,-.42},
        {-.5,1.46,-1.1}, {1.18,1.12,-.51}, {1.24,.23,.53}, {1.09,-1.19,0},
        {.49,1.49,.41}, {.32,2.64,-.24}, {1.29,.86,-1.33}, {2.8,-3.7,-.6},
        {-3.1,-2.9,-1.4}, {-3.5,3.9,-1.25}
    };
    private static double start(String s){
        if("fourStroke".equals(s)) return 90;
        final String prefix="fourStrokeP";
        if(s==null||!s.startsWith(prefix)||s.length()==prefix.length()||s.length()>prefix.length()+6) return -1;
        int v=0;
        for(int i=prefix.length();i<s.length();i++){char c=s.charAt(i);if(c<'0'||c>'9')return -1;v=10*v+c-'0';}
        return v<720000?v/1000.0:-1;
    }
    private static double pos(double v,double period){return ((v%period)+period)%period;}
    /** Map a narrated cue onto only its physical phase; hold the final pose while
     * long speech continues. Not a clock: foreground playback owns elapsed time.
     * Non-phased scenes, edited extra steps and free play keep their normal phase. */
    static double lessonTime(String scene,int step,double elapsed,double freeTime){
        if(step<0||step>3||!Double.isFinite(elapsed)||elapsed<0)return freeTime;
        double initial=start(scene);
        if(initial>=0){
            double corner=step*180;
            double startSeconds=pos(corner-initial,720)/90;
            // Stop just before the next valve phase, never show a different stroke.
            return startSeconds+Math.min(elapsed,1.999999);
        }
        if("heart".equals(scene)){
            int from=step==0?0:step==1?4:step==2?8:12;
            int to=step==0?4:step==1?8:step==2?12:16;
            double secondsPerPoint=12.0/CIRCULATION.length;
            return from*secondsPerPoint+Math.min(elapsed,(to-from)*secondsPerPoint);
        }
        return freeTime;
    }
    static boolean applies(String scene,String node){
        if(scene==null||node==null)return false;
        if("attention".equals(scene))return "dataPulse".equals(node);
        if("jetEngine".equals(scene))return "coreFlow".equals(node)||"bypassFlow".equals(node);
        if("heart".equals(scene))return "bloodTracer".equals(node);
        if("pendulum".equals(scene))return "pendulumSwing".equals(node);
        if("wave".equals(scene))return "phaseMarker".equals(node);
        if("power".equals(scene))return "voltageCursor".equals(node)||"fluxSign".equals(node);
        switch(scene){
            case "induction":return "movingMagnet".equals(node)||"needle".equals(node);
            case "circuit":return "chargeMarker".equals(node);
            case "lever":return "pivot".equals(node);
            case "inclinedPlane":return "block".equals(node);
            case "pulley":return "wheel".equals(node)||"handle".equals(node)||"load".equals(node);
            case "flightControls":
                return "leftAileron".equals(node)||"rightAileron".equals(node)||"leftElevator".equals(node)||"rightElevator".equals(node)||"rudder".equals(node);
        }
        if(start(scene)<0)return false;
        switch(node){
            case "piston":case "wrist":case "rod":case "crankpin":case "crankweb":case "flywheel":
            case "intakeValve":case "exhaustValve":return true;
            default:return false;
        }
    }
    private static double yWrist(double x,double y){return y+Math.sqrt(L*L-x*x);}
    private static double valve(double d,int stage){return (int)(d/180)==stage?.4*Math.sin(Math.toRadians(d%180)):0;}
    static boolean pose(String scene,String node,double seconds,float[] deltaPos,float[] deltaRot){
        if(deltaPos==null||deltaRot==null||deltaPos.length<3||deltaRot.length<3||!applies(scene,node)||!Double.isFinite(seconds)||seconds<0)return false;
        for(int i=0;i<3;i++){deltaPos[i]=0;deltaRot[i]=0;}
        final double phase=2*Math.PI*pos(seconds,6)/6;
        switch(scene){
            case "induction":
                if("movingMagnet".equals(node))deltaPos[0]=(float)(.74*(1-Math.cos(phase)));
                else deltaRot[2]=(float)(-36*Math.sin(phase)); // sign of velocity, schematic scale
                return true;
            case "lever":deltaRot[2]=(float)(14*Math.sin(phase));return true;
            case "inclinedPlane":{
                double t=(1-Math.cos(phase))*.5;
                deltaPos[0]=(float)(4*t);deltaPos[1]=(float)(3*t);return true;
            }
            case "pulley":{
                double rise=.38*Math.sin(phase);
                if("wheel".equals(node))deltaRot[2]=(float)-Math.toDegrees(rise/.88);
                else deltaPos[1]=(float)("load".equals(node)?rise:-rise);
                return true;
            }
            case "flightControls":{
                float a=(float)(22*Math.sin(phase));
                if("rudder".equals(node))deltaRot[1]=a;
                else deltaRot[2]="leftAileron".equals(node)?-a:a;
                return true;
            }
            case "circuit":{
                double remaining=pos(seconds,6)*13.1/6; // length of open exterior path
                for(int i=1;i<DC_LOOP.length;i++){
                    double[] a=DC_LOOP[i-1],b=DC_LOOP[i];double x=b[0]-a[0],y=b[1]-a[1],len=Math.abs(x)+Math.abs(y);
                    if(remaining<=len||i==DC_LOOP.length-1){
                        double t=Math.min(1,remaining/len);
                        deltaPos[0]=(float)(a[0]+x*t-DC_LOOP[0][0]);deltaPos[1]=(float)(a[1]+y*t-DC_LOOP[0][1]);break;
                    }
                    remaining-=len;
                }
                return true;
            }
        }
        if("pendulum".equals(scene)){deltaRot[2]=(float)(12*(Math.cos(Math.sqrt(9.81)*seconds)-1));return true;}
        if("wave".equals(scene)){deltaPos[0]=(float)pos(seconds,6);return true;}
        if("power".equals(scene)){
            double t=pos(seconds,6)/6;
            if("voltageCursor".equals(node))deltaPos[0]=(float)(6.8*t);
            else deltaRot[2]=Math.cos(2*Math.PI*t)>=0?0:180;
            return true;
        }
        if("attention".equals(scene)){deltaPos[1]=(float)(8.55*pos(seconds,5.5)/5.5);return true;}
        if("jetEngine".equals(scene)){
            double t=pos(seconds,"coreFlow".equals(node)?4.2:3.2)/("coreFlow".equals(node)?4.2:3.2);
            deltaPos[0]=(float)(-11.6*t);
            if("coreFlow".equals(node))deltaPos[1]=(float)(-.27*Math.sin(Math.PI*t));
            return true;
        }
        if("heart".equals(scene)){
            double t=pos(seconds,12)/12*CIRCULATION.length;
            int i=Math.min(CIRCULATION.length-1,(int)t);double f=t-i;
            double[] a=CIRCULATION[i],b=CIRCULATION[(i+1)%CIRCULATION.length],origin=CIRCULATION[0];
            for(int k=0;k<3;k++)deltaPos[k]=(float)((1-f)*a[k]+f*b[k]-origin[k]);
            return true;
        }
        double d0=start(scene),d=pos(d0+pos(seconds,8)*90,720);
        double a0=Math.toRadians(d0),a=Math.toRadians(d);
        double x0=R*Math.sin(a0),x=R*Math.sin(a);
        double y0=OY+R*Math.cos(a0),y=OY+R*Math.cos(a);
        double w0=yWrist(x0,y0),w=yWrist(x,y);
        switch(node){
            case "piston":case "wrist": deltaPos[1]=(float)(w-w0);break;
            case "rod":
                deltaPos[0]=(float)((x-x0)*.5);
                deltaPos[1]=(float)((w+y-w0-y0)*.5);
                deltaRot[2]=(float)Math.toDegrees(Math.atan2(x,w-y)-Math.atan2(x0,w0-y0));break;
            case "crankpin":deltaPos[0]=(float)(x-x0);deltaPos[1]=(float)(y-y0);break;
            case "crankweb":deltaPos[0]=(float)((x-x0)*.5);deltaPos[1]=(float)((y-y0)*.5);deltaRot[2]=(float)(d0-d);break;
            case "flywheel":deltaRot[2]=(float)(d0-d);break;
            case "intakeValve":deltaPos[1]=(float)(valve(d0,0)-valve(d,0));break;
            case "exhaustValve":deltaPos[1]=(float)(valve(d0,3)-valve(d,3));break;
            default:return false;
        }
        return true;
    }
}
