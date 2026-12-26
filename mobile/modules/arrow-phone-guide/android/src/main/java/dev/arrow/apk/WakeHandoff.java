package dev.arrow.apk;

/** In-memory listening grant and one-use handoff. Neither one authorizes a command. */
final class WakeHandoff {
  static final long OFFER_MS=15_000, RETURN_MS=180_000;
  static String speechError(int code){
    switch(code){
      case 3: case 8:return "Mic busy · close Camera or recorders";
      case 6: case 7:return "No speech heard";
      case 9:return "Allow microphone in Arrow settings";
      case 12: case 13:return "Install offline speech for your language";
      default:return "Speech unavailable ("+code+")";
    }
  }
  /** Only the passive wake listener uses this gate. A user tap is a separate grant. */
  static String automaticHold(boolean recorderSilenced,boolean normalAudio,boolean mediaActive){
    if(recorderSilenced)return "Microphone interrupted";
    if(!normalAudio)return "Call audio in use";
    if(mediaActive)return "Media playing · wake paused";
    return null;
  }
  /** Polling/focus loss events may still be queued when a final result or review arrives. */
  static boolean allowPendingVoice(InputHold hold,boolean normalAudio){
    if(!normalAudio)hold.interrupt();
    return normalAudio;
  }
  static boolean canTap(String status,boolean visible,boolean unlocked,boolean granted){
    return ("ready".equals(status)||"mic_idle".equals(status)||"listening".equals(status))&&visible&&unlocked&&granted;
  }
  static boolean providerAllowed(boolean explicitTap,boolean handsFree,boolean followUp,boolean granted){
    return granted&&explicitTap&&!handsFree&&!followUp;
  }
  /** One visible service instance only. Ending a call, unlocking the phone, resuming an
   * Activity, or receiving a stale callback must never re-arm automatic microphone input. */
  static final class InputHold {
    private boolean held;
    void interrupt(){held=true;}
    void resumeFromControls(){held=false;}
    boolean held(){return held;}
    boolean automatic(boolean requested){return requested&&!held;}
  }
  /** Ephemeral audio-port topology, never device addresses, names or actual speech.
   * The recognizer's exact route is Android-owned and cannot be assumed or forced.
   * Changes during a granted session invalidate automatic input; initial enumeration,
   * repeated callback delivery, or reordered ports do not count as changes. */
  static final class HeadsetPorts {
    private java.util.Set<Integer> last;
    boolean sample(java.util.Set<Integer> ports) {
      if(ports==null) { last=null; return true; } // OS cannot establish continuity.
      java.util.Set<Integer> next=new java.util.HashSet<>(ports);
      boolean changed=last!=null&&!last.equals(next);
      last=next;
      return changed;
    }
    void clear(){last=null;}
  }
  static final class Window {
    private final long start;
    final boolean continuous,buddy,verifySearch,followUp,handsFree,immediate;
    Window(long now,boolean continuous){this(now,continuous,false);}
    Window(long now,boolean continuous,boolean buddy){
      this(now,continuous,buddy,false,false);
    }
    Window(long now,boolean continuous,boolean buddy,boolean verifySearch,boolean followUp){
      this(now,continuous,buddy,verifySearch,followUp,false);
    }
    Window(long now,boolean continuous,boolean buddy,boolean verifySearch,boolean followUp,boolean handsFree){
      this(now,continuous,buddy,verifySearch,followUp,handsFree,false);
    }
    Window(long now,boolean continuous,boolean buddy,boolean verifySearch,boolean followUp,boolean handsFree,boolean immediate){
      this.start=now;this.continuous=continuous;this.buddy=buddy&&continuous;
      this.verifySearch=this.buddy&&verifySearch;
      this.followUp=this.buddy&&followUp;
      this.handsFree=this.buddy&&handsFree;
      this.immediate=this.buddy&&!handsFree&&immediate;
    }
    boolean requiresWakeModel(){return !buddy||handsFree;}
    long remaining(long now){
      if(start<0||now<start)return 0;
      return continuous?Long.MAX_VALUE:Math.max(0,30*60_000L-(now-start));
    }
    boolean valid(long now){return remaining(now)>0;}
  }

  // Backoff applies only to a dead AudioRecord, within the same user-started window.
  static long retryDelay(int attempt,long remaining){
    if(attempt<0 || attempt>=2)return -1;
    long delay=attempt==0?500:2000;
    return remaining>delay?delay:-1;
  }

  private long detectedAt=-1, consumedAt=-1;
  synchronized void detected(long now){detectedAt=now;consumedAt=-1;}
  synchronized boolean take(long now,boolean unlocked){
    if(!unlocked){clear();return false;}
    if(!within(now,detectedAt,OFFER_MS)){if(detectedAt>=0)clear();return false;}
    detectedAt=-1;consumedAt=now;return true;
  }
  /** Only an unanswered offer in the same continuous session can return to passive KWS. */
  synchronized boolean reclaimUnused(Window window,long now){
    if(window==null||!window.continuous||!window.valid(now)||detectedAt<0||
        now<detectedAt||now-detectedAt<OFFER_MS)return false;
    clear();
    return true;
  }
  synchronized boolean returnAllowed(long now){return within(now,consumedAt,RETURN_MS);}
  synchronized void clear(){detectedAt=consumedAt=-1;}
  private static boolean within(long now,long start,long duration){return start>=0&&now>=start&&now-start<duration;}
}
