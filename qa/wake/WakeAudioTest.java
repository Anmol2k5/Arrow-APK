import dev.arrow.apk.WakeAcoustic;
import java.io.*;import java.nio.*;import java.nio.file.*;import java.util.*;
public class WakeAudioTest{
 static short[] read(Path p)throws IOException {byte[] b=Files.readAllBytes(p);short[] x=new short[b.length/2];ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(x);return x;}
 public static void main(String[] args)throws Exception{
  Path d=Path.of(args[0]); WakeAcoustic.Model m=new WakeAcoustic.Model();
  for(int i=0;i<3;i++){short[] a=read(d.resolve("train"+i+".pcm"));if(!m.enroll(a,a.length))throw new AssertionError("enrollment "+i);}
  m=WakeAcoustic.Model.read(m.serialize());int positives=0,negatives=0; final List<String> errors=new ArrayList<>();
  for(String prefix:List.of("yes","no"))for(int i=0;;i++){Path path=d.resolve(prefix+i+".pcm");if(!Files.exists(path))break;short[] x=read(path);double score=m.score(x,x.length);
   final int[] hits={0};final double[] segmentScore={100};final WakeAcoustic.Model model=m; WakeAcoustic.Segmenter stream=new WakeAcoustic.Segmenter();
   for(int p=0;p<x.length+WakeAcoustic.RATE/2;p+=WakeAcoustic.HOP){short[] b=new short[WakeAcoustic.HOP];if(p<x.length)System.arraycopy(x,p,b,0,Math.min(b.length,x.length-p));stream.feed(b,(s,n)->{segmentScore[0]=Math.min(segmentScore[0],model.score(s,n));if(model.matches(s,n,1))hits[0]++;});}
   boolean yes=prefix.equals("yes");System.out.printf("%s%d: %.4f, streaming %.4f detections=%d%n",prefix,i,score,segmentScore[0],hits[0]);if(yes)positives++;else negatives++;
   if(hits[0]!=(yes?1:0))errors.add(prefix+i);
  }
  if(!errors.isEmpty())throw new AssertionError("Wrong detections: "+errors); if(positives<3||negatives<10)throw new AssertionError();
  if(m.matches(new short[8000],8000,2))throw new AssertionError("silence"); try{WakeAcoustic.Model.read(new byte[64]);throw new AssertionError("bad model");}catch(IOException expected){}
  System.out.printf("%d/%d held-out synthesized positives; %d/%d negative utterances rejected. No human/device accuracy claim.%n",positives,positives,negatives,negatives);
 }
}
