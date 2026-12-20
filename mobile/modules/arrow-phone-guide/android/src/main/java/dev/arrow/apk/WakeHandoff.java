package dev.arrow.apk;

/** Short-lived, single-use handoff only. Never stores speech; a wake is not an action grant. */
final class WakeHandoff {
  private long detectedAt=-1, consumedAt=-1;
  synchronized void detected(long now){detectedAt=now;consumedAt=-1;}
  synchronized boolean take(long now,boolean unlocked){
    if(!unlocked){clear();return false;}
    if(!within(now,detectedAt,15_000)){if(detectedAt>=0)clear();return false;}
    detectedAt=-1;consumedAt=now;return true;
  }
  synchronized boolean returnAllowed(long now){return within(now,consumedAt,180_000);}
  synchronized void clear(){detectedAt=consumedAt=-1;}
  private static boolean within(long now,long start,long duration){return start>=0&&now>=start&&now-start<duration;}
}
