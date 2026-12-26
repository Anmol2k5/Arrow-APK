package dev.arrow.phone;

import java.util.List;
public final class VideoFrameRulesTest {
 static void rejected(int w,int h,int r,long dur,long t){try{VideoFrameRules.size(w,h,r,dur,t);throw new AssertionError();}catch(IllegalArgumentException expected){}}
 public static void main(String[] args){
   assert VideoFrameRules.timeMs("1:03.025")==63025;assert VideoFrameRules.timeMs("1:02:03,4")==3723400;
   assert VideoFrameRules.timeMs("02:00:00")==-1;assert VideoFrameRules.timeMs("0:60")==-1;assert VideoFrameRules.timeMs("1:75:20")==-1;
   assert VideoFrameRules.display(65250).equals("1:05.250");
   assert java.util.Arrays.equals(VideoFrameRules.size(1920,1080,0,15000,14999),new int[]{960,540});
   assert java.util.Arrays.equals(VideoFrameRules.size(1920,1080,90,15000,0),new int[]{540,960});
   assert java.util.Arrays.equals(VideoFrameRules.size(640,480,180,15000,0),new int[]{640,480});
   rejected(1920,1080,0,15000,15000);rejected(1920,1080,0,7_200_001,0);rejected(0,1,0,1000,0);
   rejected(4096,4096,0,600,0);rejected(1280,720,45,2000,0);
   var line=new ScreenTextTargets.Line("Electrons move.",1,1,50,20);var invalid=new ScreenTextTargets.Line("Clipped",1,1,300,10);
   assert VideoFrameRules.lines("Electrons move.",List.of(line,line,invalid),100,32).equals(List.of("Electrons move."));
   assert VideoFrameRules.lines("Password\nprivate",List.of(line),100,32).isEmpty();
   assert VideoFrameRules.lines("Electrons move.",List.of(new ScreenTextTargets.Line("OTP",0,0,20,20),line),100,32).isEmpty();
   assert VideoFrameRules.lines("Electrons move.",null,100,32).isEmpty();
   System.out.println("Video frame time/size/rotation, whole-transcript privacy and bounded line review: passed");
 }
}
