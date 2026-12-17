package dev.arrow.phone;
import java.util.Random;
public class GuideCoreTest {
 static void near(float a,float b){assert Math.abs(a-b)<.0001f:a+" vs "+b;}
 public static void main(String[] a){
  float[] rect=GuideCore.fit(1080,2400,360,480);
  near(rect[0],72);near(rect[1],0);near(rect[2],216);near(rect[3],480);
  assert GuideCore.hit(rect,20,240)==null;
  assert GuideCore.hit(rect,Float.NaN,0)==null;
  assert GuideCore.fit(0,100,100,100)==null;
  float[] point=GuideCore.hit(rect,234,120);
  near(point[0],.75f);near(point[1],.25f);
  float[] rotated=GuideCore.fit(1080,2400,640,360);
  near(rotated[0]+point[0]*rotated[2],360.5f);near(rotated[1]+point[1]*rotated[3],90);
  assert GuideCore.firstMistake(4)==0;
  assert GuideCore.firstMistake(4,"98,30,4")==0;
  assert GuideCore.firstMistake(4,"98,304")==1;
  assert GuideCore.firstMistake(4,"98,304","6,291,456")==2;
  assert GuideCore.firstMistake(4,"98,304","6,291,456","12,582,912","12.58 MB")==3;
  assert GuideCore.firstMistake(4,"98,304","6,291,456","12,582,912","12 MiB")==4;
  assert GuideCore.firstMistake(8,"196608","12582912","25165824","24")==4;
  assert GuideCore.firstMistake(8,"98,304")==0;
  assert GuideCore.firstMistake(4,"NaN")==0;
  for(float[] edge:new float[][]{{0,0},{1,1},{0,1},{1,0}}){
   int[] b=GuideCore.crop(1920,1080,edge[0],edge[1]);
   assert b[0]>=0&&b[1]>=0&&b[2]<=1920&&b[3]<=1080&&b[0]<b[2]&&b[1]<b[3];
  }
  Random rng=new Random(97);
  for(int i=0;i<100_000;i++){
   int w=1+rng.nextInt(16000),h=1+rng.nextInt(16000);
   float x=rng.nextFloat(),y=rng.nextFloat();
   int[] r=GuideCore.crop(w,h,x,y);
   int px=Math.round(x*(w-1)),py=Math.round(y*(h-1));
   assert r[0]>=0&&r[1]>=0&&r[2]<=w&&r[3]<=h;
   assert r[0]<=px&&px<r[2]&&r[1]<=py&&py<r[3];
  }
  System.out.println("PASS: 100,000 randomized crops, fit/hit, rotation, and staged lesson grading.");
 }
}
