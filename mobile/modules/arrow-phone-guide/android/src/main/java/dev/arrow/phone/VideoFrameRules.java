package dev.arrow.phone;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Pure bounds and evidence checks for a deliberately selected local file, not a screen capture. */
final class VideoFrameRules {
 static final long MAX_MS=2*60*60*1000L, MAX_BYTES=128L*1024L*1024L;
 static final int MAX_PREVIEW=960;
 private static final Pattern TIME=Pattern.compile("^(?:(\\d{1,2}):)?(\\d{1,2}):([0-5]\\d)(?:[.,](\\d{1,3}))?$");
 static long timeMs(String raw) {
   var m=TIME.matcher(raw==null?"":raw.strip());
   if(!m.matches()||(m.group(1)!=null&&Integer.parseInt(m.group(2))>=60))return -1;
   int h=m.group(1)==null?0:Integer.parseInt(m.group(1)),min=Integer.parseInt(m.group(2));
   int ms=m.group(4)==null?0:Integer.parseInt((m.group(4)+"00").substring(0,3));
   long time=((h*60L+min)*60L+Integer.parseInt(m.group(3)))*1000+ms;
   return time<MAX_MS?time:-1;
 }
 static String display(long ms){return String.format(Locale.ROOT,"%d:%02d.%03d",ms/60000,ms/1000%60,ms%1000);}
 static int[] size(int w,int h,int rotation,long duration,long t) {
   if(w<=0||h<=0||w>4096||h>4096||(long)w*h>4096L*2160L||
      duration<=0||duration>MAX_MS||t<0||t>=duration||rotation%90!=0||rotation<0||rotation>270) throw new IllegalArgumentException();
   int a=(rotation==90||rotation==270)?h:w,b=(rotation==90||rotation==270)?w:h;
   double factor=Math.min(1d,MAX_PREVIEW/(double)Math.max(a,b));
   return new int[]{Math.max(1,(int)Math.round(a*factor)),Math.max(1,(int)Math.round(b*factor))};
 }
 static List<String> lines(String transcript,List<ScreenTextTargets.Line> items,int w,int h){
   if(w<1||h<1||ScreenTextTargets.unsafeTranscript(transcript)||ScreenTextTargets.unsafeWindowText(items))return List.of();
   var result=new ArrayList<String>();
   for(var item:items){
     String text=item.text().strip();
     if(text.length()<1||text.length()>120||item.left()<0||item.top()<0||item.right()>w||item.bottom()>h||
        item.left()>=item.right()||item.top()>=item.bottom()||text.codePoints().noneMatch(Character::isLetter)||
        text.codePoints().anyMatch(c->Character.isISOControl(c)||Character.getType(c)==Character.FORMAT)||
        text.matches("(?iu).*(?:https?:|www\\.|@|[<>]|bearer\\s+|[A-Za-z_0-9-]{30,}).*"))continue;
     if(!result.contains(text))result.add(text);
     if(result.size()==12)break;
   }
   return List.copyOf(result);
 }
}
