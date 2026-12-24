package dev.arrow.apk.drawing;

/** Small closed set of illustrative motions for the bundled models. Pure, no per-frame allocation.
 * Call with arrays of 3 floats, in scene units and Euler degrees. On false callers use rest pose.
 * No executable scene commands. Engine uses its own playback clock and can suspend it on pause. */
final class UniversalMotion {
    private UniversalMotion() {}
    private static final double R=1.15, L=3.35, OY=-2.7;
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
    static boolean applies(String scene,String node){
        if(scene==null||node==null)return false;
        if("attention".equals(scene))return "dataPulse".equals(node);
        if("jetEngine".equals(scene))return "coreFlow".equals(node)||"bypassFlow".equals(node);
        if("heart".equals(scene))return "bloodTracer".equals(node);
        if("pendulum".equals(scene))return "pendulumSwing".equals(node);
        if("wave".equals(scene))return "phaseMarker".equals(node);
        if("power".equals(scene))return "voltageCursor".equals(node)||"fluxSign".equals(node);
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
