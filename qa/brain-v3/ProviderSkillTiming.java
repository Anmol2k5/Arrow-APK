package dev.arrow.apk;

import java.util.Arrays;
import java.util.Locale;

/** Optional host microbenchmark, not a device or network latency test. Run after
 * compiling the ordinary Buddy skill + reviewed voice-choice JVM fixtures. */
public final class ProviderSkillTiming {
  static final String[] PUBLIC = {"Where can I find my downloaded files?", "मेरी लाइब्रेरी कहाँ है?",
      "where is the search bar", "where are my albums", "where can i find my downloads and photos",
      "if photos are missing show me my downloads", "where is my passport", "दूसरा वाला खोलो"};
  static final String[] PRIVATE = {"draw a car","teach me about series circuit","plot y = 2x + 3","RC charging samjhao",
      "draw this video","draw my password 123456","read my messages","if brave is open teach me about music"};
  interface Call { Object route(String input); }
  static void time(String name,String[] inputs,Call call) {
    int n=2048;long[] times=new long[n];int offers=0;
    for(int i=0;i<512;i++)call.route(inputs[i%inputs.length]);
    for(int i=0;i<n;i++){
      String s=inputs[i%inputs.length];long start=System.nanoTime();
      Object result=call.route(s);times[i]=System.nanoTime()-start;
      if(result!=null)offers++;
    }
    Arrays.sort(times);
    if(offers==0||offers==n)throw new AssertionError("Expected both nominations and abstentions");
    System.out.printf(Locale.ROOT,"%s n=%d offered=%d abstained=%d p50_us=%.2f p95_us=%.2f%n",
        name,n,offers,n-offers,times[n/2]/1000d,times[(int)(n*0.95)]/1000d);
  }
  public static void main(String[] args){
    System.out.println("Scope: host JVM "+System.getProperty("java.version")+", local classification only, no network, screen or speech.");
    time("public_destination",PUBLIC,BuddyVoiceChoice::localDestination);
    time("local_creative",PRIVATE,BuddySkillRouter::creative);
  }
}
