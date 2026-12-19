package dev.arrow.phone;
import java.math.BigDecimal;
final class GuideCore {
 private GuideCore() {}
 static float[] fit(int iw,int ih,int w,int h) {
  if(Math.min(Math.min(iw,ih),Math.min(w,h))<=0) return null;
  float s=Math.min((float)w/iw,(float)h/ih), dw=iw*s,dh=ih*s;
  return new float[]{(w-dw)/2,(h-dh)/2,dw,dh};
 }
 static float[] hit(float[] fit,float x,float y) {
  if(fit==null || !Float.isFinite(x) || !Float.isFinite(y)) return null;
  float xx=(x-fit[0])/fit[2], yy=(y-fit[1])/fit[3];
  return xx<0 || yy<0 || xx>1 || yy>1? null:new float[]{xx,yy};
 }
 static int[] crop(int w,int h,float x,float y) {
  if(w<1||h<1||!Float.isFinite(x)||!Float.isFinite(y)||x<0||x>1||y<0||y>1) throw new IllegalArgumentException();
  int radius=Math.max(1,Math.round(Math.min(w,h)*.29f)), cx=Math.round(x*(w-1)),cy=Math.round(y*(h-1));
  return new int[]{Math.max(0,cx-radius),Math.max(0,cy-radius),Math.min(w,cx+radius+1),Math.min(h,cy+radius+1)};
 }
 static int[] region(int w,int h,float[] a,float[] b) {
  if(w<2||h<2||a==null||b==null||a.length!=2||b.length!=2)return null;
  for(float[] p:new float[][]{a,b})for(float n:p)if(!Float.isFinite(n)||n<0||n>1)return null;
  int l=Math.max(0,(int)Math.floor(Math.min(a[0],b[0])*w));
  int t=Math.max(0,(int)Math.floor(Math.min(a[1],b[1])*h));
  int r=Math.min(w,(int)Math.ceil(Math.max(a[0],b[0])*w));
  int d=Math.min(h,(int)Math.ceil(Math.max(a[1],b[1])*h));
  if(r-l<2||d-t<2)return null;
  return new int[]{l,t,r,d};
 }
 static int firstMistake(int heads,String... answers) {
  if(heads!=4 && heads!=8) throw new IllegalArgumentException();
  long v=2L*12*1024*heads, s=v*64,b=s*2;
  long[] expect={v,s,b,b/1048576L};
  for(int i=0;i<expect.length;i++){
   String a=answers==null||i>=answers.length||answers[i]==null?"":answers[i].trim();
   if(a.length()>40) return i;
   if(i==3) a=a.replaceFirst("(?i)\\s*mib$","").trim();
   if(!a.matches("(?:[0-9]+|[0-9]{1,3}(?:,[0-9]{3})+)(?:\\.[0-9]+)?")) return i;
   if(new BigDecimal(a.replace(",","")).compareTo(BigDecimal.valueOf(expect[i]))!=0) return i;
  }
  return 4;
 }
 static final String[] HINTS={"Count both K and V for each layer, token and KV head.","Multiply the vector count by 64 elements.","FP16 uses 2 bytes per element.","Divide bytes by 1,048,576, not 1,000,000."};
}
