package dev.arrow.apk;
import java.util.*;import java.io.*;
/** No Android runtime or fixtures: owned extent, non-speech segmentation, malformed models, one-use handoff. */
class WakeInvariants{
 static void ok(boolean b){if(!b)throw new AssertionError();}
 static void bad(byte[] b)throws Exception{try{WakeAcoustic.Model.read(b);throw new AssertionError("invalid model accepted");}catch(IOException expected){}}
 public static void main(String[] args)throws Exception{
   if(WakeHandoff.retryDelay(0,501)!=500||WakeHandoff.retryDelay(1,3000)!=2000||
      WakeHandoff.retryDelay(0,500)!=-1||WakeHandoff.retryDelay(2,Long.MAX_VALUE)!=-1)
     throw new AssertionError("Wake retries must respect the original window and cap");
  ok(!WakeDockMath.drag(3,4,5));
  ok(WakeDockMath.drag(-4,4,5));
  ok(!WakeDockMath.right(29,60,true));
  ok(WakeDockMath.right(30,60,false));
  ok(WakeDockMath.right(0,0,true));
  for(int room:new int[]{0,1,100,1800})for(int x:new int[]{-999,0,1,400,2400}){
    int clipped=WakeDockMath.bound(x,room);
    ok(clipped>=0 && clipped<=room && WakeDockMath.bound(clipped,room)==clipped);
  }
  ok(new WakeHandoff.Window(0,true,true).buddy);
  ok(!new WakeHandoff.Window(0,true,true).verifySearch);
  ok(!new WakeHandoff.Window(0,true,true).followUp);
  ok(new WakeHandoff.Window(0,true,true,true,false).verifySearch);
  ok(!new WakeHandoff.Window(0,true,false,true,true).followUp);
  ok(!new WakeHandoff.Window(0,true).buddy);
  ok(!new WakeHandoff.Window(0,false,true).buddy);
  ok(WakeHandoff.canTap("listening",true,true,true));
  for(String state:List.of("command","interrupted","off","starting","paused"))
    ok(!WakeHandoff.canTap(state,true,true,true));
  ok(!WakeHandoff.canTap("listening",true,false,true));
  ok(!WakeHandoff.canTap("listening",false,true,true));
  ok(!WakeHandoff.canTap("listening",true,true,false));
  ok(WakeHandoff.speechError(13).contains("offline"));
  ok(WakeHandoff.speechError(8).contains("busy"));
  ok(WakeHandoff.speechError(9).contains("microphone"));
  WakeHandoff h=new WakeHandoff();ok(!h.take(0,true));h.detected(100);ok(!h.take(99,true));ok(!h.take(101,true));
  h.detected(100);ok(!h.take(15_100,true));h.detected(100);ok(!h.take(101,false));ok(!h.take(102,true));
  h.detected(100);ok(h.take(151,true));ok(!h.take(152,true));ok(h.returnAllowed(180_150));ok(!h.returnAllowed(180_151));h.clear();ok(!h.returnAllowed(200));
  h.detected(0);h.clear();ok(!h.take(1,true));h.detected(40);ok(h.take(40,true));h.detected(42);ok(!h.returnAllowed(42));ok(h.take(42,true));
  WakeHandoff.Window timed=new WakeHandoff.Window(40,false),continuous=new WakeHandoff.Window(40,true);
  ok(timed.remaining(40)==1800000&&timed.remaining(1800039)==1&&!timed.valid(1800040));
  ok(!timed.valid(39)&&!continuous.valid(39)&&continuous.valid(86_400_000L));
  h.detected(50);ok(!h.reclaimUnused(timed,15050));ok(!h.reclaimUnused(continuous,15049));
  ok(h.reclaimUnused(continuous,15050));ok(!h.reclaimUnused(continuous,15051));
  ok(!h.take(52,true));ok(!h.returnAllowed(15052));
  h.detected(100);ok(h.take(110,true));ok(!h.reclaimUnused(continuous,15100));ok(h.returnAllowed(15100));
  h.detected(100);h.clear();ok(!h.reclaimUnused(continuous,15100));
  h.detected(100);ok(!h.take(101,false));ok(!h.reclaimUnused(continuous,15100));
  h.detected(100);ok(!h.take(15100,true));ok(!h.take(101,true));
  // Returning from ASR near the cutoff cannot extend the listening interval.
  h.detected(1800000);ok(h.take(1800010,true));ok(h.returnAllowed(1800040)&&!timed.valid(1800040));
  for(byte[] bytes:new byte[][]{new byte[0],new byte[30000],new byte[]{0x41,0x57,0x4b,0x31,0,0,0,11}})bad(bytes);
  WakeAcoustic.Model m=new WakeAcoustic.Model();ok(!m.enroll(new short[16000],16000));ok(!m.matches(new short[0],0,1));
  WakeAcoustic.Segmenter stream=new WakeAcoustic.Segmenter();int[] r={0};short[] silence=new short[160],tone=new short[160];Arrays.fill(tone,(short)800);
  // A short pause between Hey and Arrow must not split the phrase.
  for(int j=0;j<2;j++){
    for(int i=0;i<30;i++)stream.feed(tone,(a,n)->r[0]++);
    for(int i=0;i<22;i++)stream.feed(silence,(a,n)->r[0]++);
  }
  for(int i=0;i<40;i++)stream.feed(silence,(a,n)->r[0]++);
  if(r[0]!=1)throw new AssertionError("Expected one phrase, got "+r[0]);
  r[0]=0;stream.reset();
  for(int i=0;i<100;i++)stream.feed(silence,(a,n)->r[0]++);ok(r[0]==0);
  for(int i=0;i<250;i++)stream.feed(tone,(a,n)->r[0]++);for(int i=0;i<40;i++)stream.feed(silence,(a,n)->r[0]++);ok(r[0]==0); // continuous, overlong
  for(int i=0;i<40;i++)stream.feed(tone,(a,n)->r[0]++);stream.reset();for(int i=0;i<40;i++)stream.feed(silence,(a,n)->r[0]++);ok(r[0]==0); // cancelled
  for(int i=0;i<40;i++)stream.feed(tone,(a,n)->r[0]++);for(int i=0;i<40;i++)stream.feed(silence,(a,n)->r[0]++);ok(r[0]==1);
  ok(WakeAcoustic.Model.threshold(-2)==WakeAcoustic.Model.threshold(0));ok(WakeAcoustic.Model.threshold(20)==WakeAcoustic.Model.threshold(2));
  System.out.println("Timed and continuous wake grants, idle reclaims, privacy, one-use tickets, cancellation, stale/locked handoffs, silence, max audio, model format: passed");
 }
}
