package dev.arrow.apk.drawing;

/**
 * UI-thread-owned receipt gate. Arrow owns the only producer and allows one outstanding
 * submission on this TextureView. This makes a *new native buffer* attributable even on
 * drivers which supply producer-defined timestamps instead of our EGL presentation tag.
 * TextureView notification alone is not proof: HWUI can latch on RenderThread after it.
 */
final class UniversalPresentation {
    static final long DEADLINE_NS=8_000_000_000L;
    static final int WAIT=0,OLD=1,CURRENT=2;
    private long epoch,submittedEpoch,tag,lastTag,baseline,firstAttempt=-1,returnedAt=-1;
    private boolean notified,seenStamp,tagOnly;
    // Keep an old in-flight buffer registered across scene, gesture and camera updates.
    // It must be retired, never reattributed to a new visual revision.
    void invalidate(){epoch++;firstAttempt=-1;}
    void newProducer(boolean freshTexture){
        // When replacing the producer on an EXISTING texture, a final old buffer may be
        // queued. Require an owned EGL tag until the first new frame is disambiguated.
        tagOnly=!freshTexture&&(inFlight()||tagOnly);returnedAt=-1;notified=seenStamp=false;invalidate();
    }
    boolean inFlight(){return returnedAt>=0;}
    void beginWait(long now){if(firstAttempt<0)firstAttempt=now;}
    long nextTag(long frameTime){return Math.max(frameTime,lastTag+1);}
    void accepted(long tag,long beforeStamp,long afterSubmit){
        if(inFlight()||tag<=lastTag)throw new IllegalStateException("Invalid GPU submission");
        this.tag=lastTag=tag;baseline=beforeStamp;returnedAt=afterSubmit;submittedEpoch=epoch;
        notified=seenStamp=false;firstAttempt=-1;
    }
    void textureUpdated(){if(inFlight())notified=true;}
    boolean needsLatchCheck(){return notified&&inFlight();}
    int observe(long stamp){
        if(!needsLatchCheck()||stamp<=0)return WAIT;
        seenStamp=true;
        // Never use >= Choreographer time: SurfaceTexture timestamps can use a different
        // producer timebase. On an exclusive surface a changed native buffer with one
        // outstanding frame unambiguously belongs to that frame, not the latest UI state.
        if(stamp==baseline||(tagOnly?stamp!=tag:(stamp!=tag&&stamp<baseline)))return WAIT;
        returnedAt=-1;firstAttempt=-1;tagOnly=false;return submittedEpoch==epoch?CURRENT:OLD;
    }
    String failure(long now){
        if(!inFlight())return firstAttempt>=0&&now-firstAttempt>=DEADLINE_NS?"GPU_SUBMIT_TIMEOUT":null;
        if(now-returnedAt<DEADLINE_NS)return null;
        if(!notified)return "GPU_PRESENT_NO_UPDATE";
        return seenStamp?"GPU_PRESENT_STALE_STAMP":"GPU_PRESENT_NO_STAMP";
    }
}
