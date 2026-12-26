package dev.arrow.apk;

final class BuddyEndpointTest {
  static void ok(boolean value){if(!value)throw new AssertionError();}
  static long speaking(BuddyEndpoint ep){
    for(int i=0;i<4;i++)ok(!ep.sample(100L*i,-2f));
    ep.speechSignal();
    for(int i=4;i<10;i++)ok(!ep.sample(100L*i,8f));
    return 1000;
  }
  public static void main(String[] ignored){
    BuddyEndpoint e=new BuddyEndpoint();long t=speaking(e);
    for(int i=0;i<15;i++)ok(!e.sample(t+i*100,-1f));
    ok(e.sample(t+1500,-1f));ok(!e.sample(t+1600,-1f));
    // Unknown platform scaling, no signal, no pre-speech samples, or flat volume never trims.
    for(int variant=0;variant<3;variant++){
      e=new BuddyEndpoint();
      if(variant==1)e.speechSignal();
      for(int i=0;i<40;i++){
        if(variant==2 && i==4)e.speechSignal();
        ok(!e.sample(i*100,variant==2?4f:(i<4?-4f:i<12?8f:-3f)));
      }
    }
    e=new BuddyEndpoint();t=speaking(e);
    for(int i=0;i<12;i++)ok(!e.sample(t+i*100,-2f));
    e.speechSignal(); // late partial or renewed utterance, still wait
    ok(!e.sample(t+1200,-2f)); ok(!e.sample(t+1400,Float.NaN));
    ok(!e.sample(t+1500,-2f));ok(!e.sample(t+4500,-2f));
    for(int i=0;i<24;i++)ok(!e.sample(t+4600+i*100,-2f)); // missed observations
    e=new BuddyEndpoint();t=speaking(e);
    for(int i=0;i<10;i++)ok(!e.sample(t+i*100,-2f));
    ok(!e.sample(t+800,-2f)); // backwards clock invalidates quiet evidence
    for(int i=0;i<16;i++)ok(!e.sample(t+1000+i*100,-2f));
    System.out.println("PASS local per-turn RMS endpoint: sustained voice, quiet duration, gaps, out-of-order, flat and missing telemetry");
  }
}
