package dev.arrow.apk.drawing;
public final class UniversalCardGeometryTest {
 public static void main(String[] args){
   for(float density:new float[]{1,1.5f,3})for(int[] screen:new int[][]{{320,640},{640,320},{270,240}}){
     int w=Math.round(screen[0]*density),h=Math.round(screen[1]*density);
     UniversalCardGeometry g=new UniversalCardGeometry(w,h,density);
     for(boolean small:new boolean[]{false,true})for(boolean big:new boolean[]{false,true}){
       g.resize(small,big);
       assert g.width<=w&&g.height<h&&g.button>=48*density-.5;
       g.move(Integer.MIN_VALUE,Integer.MAX_VALUE);assert g.left==0&&g.top+g.height==h;
       g.move(Integer.MAX_VALUE,-1);assert g.left+g.width==w&&g.top==0;
       assert small?g.height==g.button:g.height>=g.button*3;
     }
   }
   for(float bad:new float[]{0,-1,Float.NaN,Float.POSITIVE_INFINITY}){try{new UniversalCardGeometry(500,700,bad);throw new AssertionError();}catch(IllegalArgumentException expected){}}
   try{new UniversalCardGeometry(230,600,1);throw new AssertionError();}catch(IllegalArgumentException expected){}
   System.out.println("PASS bounded interactive card placement/resizing for portrait and landscape");
 }
}
