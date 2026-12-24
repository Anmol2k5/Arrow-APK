package dev.arrow.apk.drawing;
/** Host/JVM verification; not GPU/AVD evidence. */
public final class UniversalMotionSelfTest {
  static void yes(boolean result){if(!result)throw new AssertionError();}
  static void near(double a,double b){if(!(Math.abs(a-b)<.00002))throw new AssertionError(a+" != "+b);}
  static float[] position(String scene,String node,double t){float[] p=new float[3];yes(UniversalMotion.pose(scene,node,t,p,new float[3]));return p;}
  public static void main(String[] args){
    yes(!UniversalMotion.applies(null,"piston"));yes(!UniversalMotion.applies("other","piston"));
    yes(!UniversalMotion.applies("fourStrokeP720000","rod"));yes(!UniversalMotion.applies("fourStrokePbad","rod"));
    yes(!UniversalMotion.applies("heart","shell"));yes(!UniversalMotion.pose("heart","bloodTracer",Double.NaN,new float[3],new float[3]));
    for(int phase:new int[]{0,90,180,270,360,450,540,630,719}){
      String scene=phase==90?"fourStroke":"fourStrokeP"+(phase*1000);
      double a0=Math.toRadians(phase),x0=1.15*Math.sin(a0),y0=-2.7+1.15*Math.cos(a0);
      double w0=y0+Math.sqrt(3.35*3.35-x0*x0);
      for(int i=0;i<=720;i+=5){
        double t=i/90.0;float[] c=position(scene,"crankpin",t),w=position(scene,"wrist",t),rod=position(scene,"rod",t);
        near(Math.hypot(x0+c[0],w0+w[1]-(y0+c[1])),3.35);
        near(Math.hypot(x0+c[0],y0+c[1]+2.7),1.15);
        near(rod[0],c[0]*.5);near(rod[1],(w[1]+c[1])*.5);
        float[] rot=new float[3];UniversalMotion.pose(scene,"rod",t,new float[3],rot);
        double angle=Math.atan2(x0,w0-y0)+Math.toRadians(rot[2]);
        near(3.35*Math.sin(angle),x0+c[0]);near(3.35*Math.cos(angle),w0+w[1]-(y0+c[1]));
      }
      for(String n:new String[]{"piston","wrist","rod","crankpin","crankweb","flywheel","intakeValve","exhaustValve"}){
        float[] p={1,2,3},r={4,5,6};yes(UniversalMotion.pose(scene,n,8,p,r));for(int j=0;j<3;j++){near(p[j],0);near(r[j],0);}
      }
    }
    near(position("fourStrokeP0","intakeValve",1)[1],-.4);near(position("fourStrokeP0","exhaustValve",1)[1],0);
    near(position("fourStrokeP0","exhaustValve",7)[1],-.4);near(position("fourStrokeP0","intakeValve",7)[1],0);
    near(position("heart","bloodTracer",12)[0],0);yes(position("heart","bloodTracer",4)[1]!=0);
    near(position("jetEngine","bypassFlow",1.6)[0],-5.8);near(position("jetEngine","coreFlow",2.1)[0],-5.8);
    float[] p=new float[3],r=new float[3];
    double period=2*Math.PI/Math.sqrt(9.81);
    yes(UniversalMotion.pose("pendulum","pendulumSwing",period*.5,p,r));near(r[2],-24);
    yes(UniversalMotion.pose("pendulum","pendulumSwing",period,p,r));near(r[2],0);
    near(position("wave","phaseMarker",1.75)[0],1.75);near(position("wave","phaseMarker",6)[0],0);
    near(position("power","voltageCursor",3)[0],3.4);
    yes(UniversalMotion.pose("power","fluxSign",0,p,r));near(r[2],0);
    yes(UniversalMotion.pose("power","fluxSign",3,p,r));near(r[2],180);
    yes(UniversalMotion.pose("power","fluxSign",6,p,r));near(r[2],0);
    System.out.println("Verified native kinematics at 1,305 crank poses, valve timing, airflow and blood tracers, pendulum period, wave and AC phase.");
  }
}
