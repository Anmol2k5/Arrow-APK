package dev.arrow.apk;

/** Optional local speech endpoint from Android recognizer metadata, not an audio recorder.
 * An explicit speech signal, observed baseline, clear sustained speech, and continuous
 * return to measured quiet are all required. Unusable/missing telemetry leaves endpointing
 * to Android plus the existing per-turn upper bound. No transcript or samples are retained. */
final class BuddyEndpoint {
    static final long QUIET_MS=1450, MAX_GAP_MS=350, MIN_VOICE_MS=140;
    private int noiseCount, strongCount, quietCount;
    private float baseline, peak;
    private long last=-1, strongStart=-1, quietStart=-1;
    private boolean heard, voiced, ended;

    void speechSignal() {
        heard=true; // platform beginning-of-speech or a nonempty partial
        quietStart=-1;quietCount=0;
    }
    boolean sample(long now,float db) {
        if(ended||now<0||!Float.isFinite(db)||db < -80 || db > 80)return false;
        if(last>=0 && (now<=last || now-last>MAX_GAP_MS)){
            // Sparse or out-of-order callbacks are not observed silence.
            quietStart=strongStart=-1;quietCount=strongCount=0;voiced=false;
            if(now<=last)return false;
        }
        last=now;
        if(!heard){
            int divisor=Math.min(8,++noiseCount);
            baseline+=(db-baseline)/divisor;
            return false;
        }
        if(noiseCount<3)return false;
        if(db >= baseline+6f){
            if(strongStart<0)strongStart=now;
            peak=strongCount==0?db:Math.max(peak,db);
            if(++strongCount>=3&&now-strongStart>=MIN_VOICE_MS)voiced=true;
            quietStart=-1;quietCount=0;return false;
        }
        if(!voiced){strongCount=0;strongStart=-1;return false;}
        if(db>baseline+2f || db>peak-5f){quietStart=-1;quietCount=0;return false;}
        if(quietStart<0)quietStart=now;
        if(++quietCount>=6&&now-quietStart>=QUIET_MS){ended=true;return true;}
        return false;
    }
}
