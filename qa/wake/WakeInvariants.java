package dev.arrow.apk;
import java.util.*;import java.io.*;
/** No Android runtime or fixtures: owned extent, non-speech segmentation, malformed models, one-use handoff. */
class WakeInvariants{
 static void ok(boolean b){if(!b)throw new AssertionError();}
 static void bad(byte[] b)throws Exception{try{WakeAcoustic.Model.read(b);throw new AssertionError("invalid model accepted");}catch(IOException expected){}}
 public static void main(String[] args)throws Exception{
  WakeHandoff h=new WakeHandoff();ok(!h.take(0,true));h.detected(100);ok(!h.take(99,true));ok(!h.take(101,true));
  h.detected(100);ok(!h.take(15_100,true));h.detected(100);ok(!h.take(101,false));ok(!h.take(102,true));
  h.detected(100);ok(h.take(151,true));ok(!h.take(152,true));ok(h.returnAllowed(180_150));ok(!h.returnAllowed(180_151));h.clear();ok(!h.returnAllowed(200));
  h.detected(0);h.clear();ok(!h.take(1,true));h.detected(40);ok(h.take(40,true));h.detected(42);ok(!h.returnAllowed(42));ok(h.take(42,true));
  for(byte[] bytes:new byte[][]{new byte[0],new byte[30000],new byte[]{0x41,0x57,0x4b,0x31,0,0,0,11}})bad(bytes);
  WakeAcoustic.Model m=new WakeAcoustic.Model();ok(!m.enroll(new short[16000],16000));ok(!m.matches(new short[0],0,1));
  WakeAcoustic.Segmenter stream=new WakeAcoustic.Segmenter();int[] r={0};short[] silence=new short[160],tone=new short[160];Arrays.fill(tone,(short)800);
  for(int i=0;i<100;i++)stream.feed(silence,(a,n)->r[0]++);ok(r[0]==0);
  for(int i=0;i<250;i++)stream.feed(tone,(a,n)->r[0]++);for(int i=0;i<20;i++)stream.feed(silence,(a,n)->r[0]++);ok(r[0]==0); // continuous, overlong
  for(int i=0;i<40;i++)stream.feed(tone,(a,n)->r[0]++);stream.reset();for(int i=0;i<20;i++)stream.feed(silence,(a,n)->r[0]++);ok(r[0]==0); // cancelled
  for(int i=0;i<40;i++)stream.feed(tone,(a,n)->r[0]++);for(int i=0;i<20;i++)stream.feed(silence,(a,n)->r[0]++);ok(r[0]==1);
  ok(WakeAcoustic.Model.threshold(-2)==WakeAcoustic.Model.threshold(0));ok(WakeAcoustic.Model.threshold(20)==WakeAcoustic.Model.threshold(2));
  System.out.println("Wake privacy, one-use tickets, cancellation, stale/locked handoffs, silence, max audio, model format: passed");
 }
}
