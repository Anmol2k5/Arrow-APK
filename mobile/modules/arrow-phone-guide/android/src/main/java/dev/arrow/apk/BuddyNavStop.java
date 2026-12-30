package dev.arrow.apk;

/** One short, local, opt-in recognition window. Never interprets a result as an
 * approval, navigation goal or retry. Closing the owner invalidates late callbacks. */
final class BuddyNavStop {
    static final long WINDOW_MS=8_000;
    /** Per-reviewed-navigation lease, never a microphone session of its own.
     * One owner/epoch, one active attempt, no recordings saved, no retry after speech,
     * mic/focus failure, route change, a withdrawn preference, or budget exhaustion. */
    static final class Coverage {
        static final long TASK_MS=90_000, GAP_MS=600;
        static final int MAX_WINDOWS=12;
        private final long start,owner,epoch;
        private final boolean extended;
        private long next;
        private int attempts;
        private boolean closed;
        private BuddyNavStop active;
        Coverage(long start,long owner,long epoch,boolean extended){
            this.start=start;this.owner=owner;this.epoch=epoch;this.extended=extended;this.next=start;
        }
        boolean consent(boolean extendedAllowed){return !extended||extendedAllowed;}
        boolean current(long now,long id,long stop){
            return !closed&&start>=0&&now>=start&&now-start<(extended?TASK_MS:WINDOW_MS)
                    &&owner==id&&epoch==stop;
        }
        BuddyNavStop acquire(long now,long id,long stop){
            if(active!=null||!current(now,id,stop)||now<next||attempts>=(extended?MAX_WINDOWS:1))return null;
            attempts++;
            return active=new BuddyNavStop(now,id,stop);
        }
        /** Only rearm after a ready, genuinely quiet local window. Error is terminal by default. */
        boolean end(BuddyNavStop window,boolean quiet,long now,long id,long stop){
            if(window==null||active!=window)return false;
            boolean again=current(now,id,stop)&&extended&&quiet&&window.ready&&!window.heard
                &&now>=window.started&&now-window.started>=1_000&&attempts<MAX_WINDOWS
                &&TASK_MS-(now-start)>GAP_MS;
            active=null;window.close();next=now+GAP_MS;
            if(!again)close();
            return again;
        }
        void close(){closed=true;if(active!=null)active.close();active=null;}
    }
    private final long started,owner,epoch;
    private boolean live=true,ready,heard;
    BuddyNavStop(long now,long owner,long epoch){started=now;this.owner=owner;this.epoch=epoch;}
    boolean current(long now,long id,long stop){
        return live&&started>=0&&id==owner&&stop==epoch&&now>=started&&now-started<WINDOW_MS;
    }
    void ready(long now,long id,long stop){if(current(now,id,stop))ready=true;}
    void speech(long now,long id,long stop){if(current(now,id,stop))heard=true;}
    boolean finish(String words,long now,long id,long stop){
        return finishInput(words,now,id,stop,false).kind==Kind.STOP;
    }
    enum Kind { IGNORE,STOP,HOLD,CORRECT }
    record Input(Kind kind,String replacement) {}
    private static final Input IGNORE=new Input(Kind.IGNORE,""),STOP=new Input(Kind.STOP,""),HOLD=new Input(Kind.HOLD,"");
    private static final java.util.regex.Pattern REPLACE=java.util.regex.Pattern.compile(
            "(?iu)^(?:actually|no[,]? instead|nahi|nahin|नहीं)[ ,]+(.{3,95})$");
    /** One FINAL utterance, from a visible on-device mic. With separate consent, a
     * correction can nominate a replacement review; this type never authorizes input. */
    Input finishInput(String raw,long now,long id,long stop,boolean corrections){
        boolean authorized=current(now,id,stop)&&ready;
        close();
        if(!authorized)return IGNORE;
        if(WakeConversation.stop(raw)||WakeCommand.cancelled(raw)||BuddySession.cancelWord(raw))return STOP;
        if(!corrections)return IGNORE;
        if(WakeConversation.waitHere(raw)||WakeConversation.pauseInput(raw))return HOLD;
        String words=WakeCommand.normalize(raw);
        var match=REPLACE.matcher(words);
        if(!match.matches())return IGNORE;
        return new Input(Kind.CORRECT,match.group(1).trim());
    }
    void close(){live=false;ready=false;}
}
