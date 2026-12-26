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
        boolean authorized=current(now,id,stop)&&ready;
        close();
        return authorized&&(WakeConversation.stop(words)||WakeCommand.cancelled(words)||BuddySession.cancelWord(words));
    }
    void close(){live=false;ready=false;}
}
