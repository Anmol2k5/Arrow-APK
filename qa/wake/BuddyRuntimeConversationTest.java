package dev.arrow.apk;

/** Tests the production guard types, not an Android recognizer or acoustic benchmark. */
final class BuddyRuntimeConversationTest {
    private static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
    public static void main(String[] args){
        var turn=new BuddySession.MicContinuation(50,"A");
        check(turn.consume(3549,()->"A")&&!turn.consume(3549,()->"A"),"one new microphone turn on same screen");
        for(var f:new String[]{null,"other",""}) {
            var changed=new BuddySession.MicContinuation(50,"A");
            check(!changed.consume(51,()->f)&&!changed.consume(52,()->{throw new AssertionError("read after mismatch");}),"mismatch burns lease");
        }
        for(long t:new long[]{49,3550,8550}){
            var stale=new BuddySession.MicContinuation(50,"A");
            check(!stale.consume(t,()->{throw new AssertionError("read after expiry");})&&!stale.consume(150,()->"A"),"expiry or rollback");
        }
        var revoked=new BuddySession.MicContinuation(50,"A");
        check(!revoked.consume(60,()->{throw new SecurityException();}),"permission revocation fails closed");
        check(!revoked.consume(60,()->{throw new AssertionError("read after revocation");}),"one-shot on failure");
        var c=new WakeConversation();c.start(10);
        for(int i=1;i<6;i++)check(c.advance(null,10+i),"default turn "+i);
        check(!c.advance(null,16)&&!c.active(17),"six-turn default unchanged");
        c.start(100,true);
        for(int i=1;i<16;i++)check(c.advance(null,100+i),"explicit extended turn "+i);
        check(!c.advance(null,116),"finite extended turn count");
        c.start(100,true);
        check(c.active(480099)&&!c.active(480100)&&!c.active(99),"absolute extended deadline");
        c.start(100,true);for(int i=1;i<=7;i++)check(c.advance(null,100+i),"extended");
        c.restrictToDefault();check(!c.active(120)&&!c.advance(null,120),"revocation cannot rearm");
        c.start(100,true);c.clear();check(!c.advance(null,101),"stop");
        c.start(100);check(!c.active(180100),"old opt-in not reused by default session");
        c.start(100,true);check(!c.advance(WakeCommand.resolve("open camera",null,false),101),"camera cannot chain");
        for(int code:new int[]{3,8,9,11})check(BuddySession.micNeedsUser(code),"contention or access loss holds mic");
        check(!BuddySession.micNeedsUser(7),"silence is not contention");
        for(String words:new String[]{"wait","please hold on!","Hey Arrow, wait a moment","thoda ruko","एक मिनट रुको"})
            check(WakeConversation.waitHere(words),"local pause: "+words);
        for(String words:new String[]{"pause it","open Wait","search wait a moment","wait then send it","don't wait",null})
            check(!WakeConversation.waitHere(words),"must not consume a navigation, media or compound instruction");
        for(String speech:new String[]{"Actually, go to Books","Nahi, Books tab kholo","नहीं, चित्र पर जाओ"}){
            var w=new BuddyNavStop(10,3,5);w.ready(11,3,5);
            var result=w.finishInput(speech,22,3,5,true);
            check(result.kind()==BuddyNavStop.Kind.CORRECT&&!result.replacement().isBlank(),"review a stated correction");
            check(w.finishInput(speech,23,3,5,true).kind()==BuddyNavStop.Kind.IGNORE,"single-use correction");
            w=new BuddyNavStop(10,3,5);w.ready(11,3,5);
            check(w.finishInput(speech,22,3,5,false).kind()==BuddyNavStop.Kind.IGNORE,"off means Stop only");
        }
        for(String speech:new String[]{"approve","yes send it","search for actually","actually","actually, go to\nBooks","no don't stop"}){
            var w=new BuddyNavStop(10,3,5);w.ready(11,3,5);
            check(w.finishInput(speech,12,3,5,true).kind()==BuddyNavStop.Kind.IGNORE,"never accept an unrequested action");
        }
        for(long[] scope:new long[][]{{8010,3,5},{15,4,5},{15,3,6}}){
            var w=new BuddyNavStop(10,3,5);w.ready(11,3,5);
            check(w.finishInput("Actually, go to Books",scope[0],scope[1],scope[2],true).kind()==BuddyNavStop.Kind.IGNORE,
                    "expired/changed owner");
        }
        var interrupt=new BuddyNavStop(10,3,5);interrupt.ready(11,3,5);
        check(interrupt.finishInput("thoda ruko",12,3,5,true).kind()==BuddyNavStop.Kind.HOLD,"voluntary pause");
        var b=new BuddySession(new BuddySession.Events(){});long t=b.listen();check(b.submit(t,"go to books"),"final");
        var review=b.beginReview(b.id,t,0);check(b.waitingForReview(),"approval card has priority");
        check(!b.update(b.id,t,BuddySession.State.SUCCESS),"progress must not complete a review");
        var duringSpeech=b.currentReview();check(duringSpeech==review,"bind beginning of speech to exact active card");
        b.cancel();check(!b.confirm(review,1000)&&!b.waitingForReview(),"late callback rejected");
        long newer=b.beginReviewedRequest();var revised=b.beginReview(b.id,newer,1100);
        check(revised!=null&&!b.ownsReview(duringSpeech),"old speech/review cannot approve replacement");
        check(!b.confirm(revised,1200)&&b.confirm(revised,1800),"replacement needs its own fresh tap");

        var privacy=new BuddySession(new BuddySession.Events(){});var inputHold=new WakeHandoff.InputHold();
        var recorded=privacy.listen();check(privacy.submit(recorded,"find books"),"voice task live");
        var card=privacy.beginReview(privacy.id,recorded,20);inputHold.interrupt();privacy.pause();
        check(!privacy.confirm(card,1100)&&!privacy.update(privacy.id,recorded,BuddySession.State.EXECUTING)
                &&privacy.listen()<0&&!inputHold.automatic(true),"privacy revocation revokes the card/turn and mic");
        privacy.resume();check(!privacy.confirm(card,1200)&&!inputHold.automatic(true),"explicit new turn cannot revive old grant");
        System.out.println("V12 production microphone leases, conversation budgets, contention and review fences passed (host).");
    }
}
