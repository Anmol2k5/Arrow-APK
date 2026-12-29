package dev.arrow.apk;

/** One short, local, opt-in recognition window. Never interprets a result as an
 * approval, navigation goal or retry. Closing the owner invalidates late callbacks. */
final class BuddyNavStop {
    static final long WINDOW_MS=8_000;
    private final long started,owner,epoch;
    private boolean live=true,ready;
    BuddyNavStop(long now,long owner,long epoch){started=now;this.owner=owner;this.epoch=epoch;}
    boolean current(long now,long id,long stop){
        return live&&started>=0&&id==owner&&stop==epoch&&now>=started&&now-started<WINDOW_MS;
    }
    void ready(long now,long id,long stop){if(current(now,id,stop))ready=true;}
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
