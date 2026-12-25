package dev.arrow.apk;

/** Production voice session with a synchronous observer; never accesses Android or a mic. */
public final class BuddyCancellationReentrancy {
    static final class Observer implements BuddySession.Events {
        final BuddySession owner=new BuddySession(this);
        int commands, cancels, pauses, resumes, approvals; long oldTicket; boolean nestedStop, throwsOnCancel, stopOnApproval; BuddySession.Review stale;
        @Override public void onVoiceCommand(String id,String text){commands++;}
        @Override public void onCancel(String id){
            cancels++;
            assert owner.listen()==-1;
            assert !owner.submit(oldTicket,"late command");
            owner.resume(); assert !owner.confirm(stale,1000);
            if(nestedStop)owner.stop();
            if(throwsOnCancel)throw new IllegalStateException("fixture listener failure");
        }
        @Override public void onConfirmation(String id,boolean approved){if(approved)approvals++;if(stopOnApproval)owner.stop();}
        @Override public void onPause(String id){
            pauses++; assert owner.listen()==-1; owner.resume();
        }
        @Override public void onResume(String id){resumes++;}
        void start(){oldTicket=owner.listen();assert oldTicket>0;}
    }
    public static void main(String[] args) {
        for(BuddySession.State during: new BuddySession.State[]{BuddySession.State.LISTENING,
                BuddySession.State.THINKING,BuddySession.State.EXECUTING,BuddySession.State.AWAITING_CONFIRMATION}){
            Observer stop=new Observer();stop.start();
            // Reach each tested state through the production transition API.
            if(during!=BuddySession.State.LISTENING){
                assert stop.owner.submit(stop.oldTicket,"fixture request");
                if(during==BuddySession.State.EXECUTING)
                    assert stop.owner.update(stop.owner.id,stop.oldTicket,during);
                if(during==BuddySession.State.AWAITING_CONFIRMATION){
                    stop.stale=stop.owner.beginReview(stop.owner.id,stop.oldTicket,100);
                    assert stop.stale!=null;
                }
            }
            stop.nestedStop=true; stop.owner.stop();stop.owner.stop();stop.owner.resume();
            assert !stop.owner.update(stop.owner.id,stop.oldTicket,BuddySession.State.LISTENING);
            assert stop.owner.listen()==-1 && stop.cancels==1 && stop.commands==(during==BuddySession.State.LISTENING?0:1) && stop.resumes==0;
        }
        Observer fenced=new Observer();fenced.start();
        assert fenced.owner.listen()==-1; // duplicate mic start while listening
        assert fenced.owner.submit(fenced.oldTicket,"Search Maps");
        assert fenced.owner.listen()==-1; // pending reasoning owns the turn
        long clarification=fenced.owner.listenClarification(fenced.oldTicket);
        assert clarification>fenced.oldTicket && fenced.owner.listenClarification(fenced.oldTicket)==-1;
        assert !fenced.owner.submit(fenced.oldTicket,"late duplicate");
        assert fenced.owner.submit(clarification,"coffee");
        var precise=fenced.owner.beginReview(fenced.owner.id,clarification,100);
        assert precise!=null;
        assert fenced.owner.listen()==-1 && fenced.owner.listenClarification(clarification)==-1;
        assert fenced.owner.confirm(precise,750);
        assert fenced.owner.update(fenced.owner.id,clarification,BuddySession.State.EXECUTING);
        assert fenced.owner.listen()==-1 && fenced.owner.listenClarification(clarification)==-1;
        assert fenced.owner.update(fenced.owner.id,clarification,BuddySession.State.SUCCESS);
        assert fenced.owner.listen()>clarification; // actual verified follow-up can continue

        Observer paused=new Observer();paused.start();paused.owner.pause();paused.owner.pause();
        assert paused.pauses==1 && paused.cancels==1 && paused.resumes==0 && paused.owner.listen()==-1;
        paused.owner.resume(); assert paused.resumes==1 && paused.owner.listen()>paused.oldTicket;
        Observer nested=new Observer();nested.start();nested.nestedStop=true;nested.owner.pause();
        assert nested.pauses==0 && nested.owner.listen()==-1 && nested.cancels==1;
        Observer broken=new Observer();broken.start();broken.throwsOnCancel=true;
        try{broken.owner.stop();throw new AssertionError("Fixture should throw");}catch(IllegalStateException expected){}
        assert broken.owner.listen()==-1 && !broken.owner.submit(broken.oldTicket,"late");
        // Late asynchronous progress must not revive a consumed speech ticket,
        // make a pending card disappear, or complete a newer task.
        Observer reviewed=new Observer();
        long external=reviewed.owner.beginReviewedRequest();assert external>0;
        assert reviewed.commands==0 && reviewed.owner.listen()==-1;
        assert reviewed.owner.beginReviewedRequest()==-1;
        assert !reviewed.owner.submit(external,"forged ASR");
        assert !reviewed.owner.update(reviewed.owner.id,external,BuddySession.State.LISTENING);
        assert !reviewed.owner.update(reviewed.owner.id,external,BuddySession.State.AWAITING_CONFIRMATION);
        var first=reviewed.owner.beginReview(reviewed.owner.id,external,1000); assert first!=null;
        assert reviewed.owner.beginReview(reviewed.owner.id,external,1001)==null;
        assert !reviewed.owner.update(reviewed.owner.id,external,BuddySession.State.EXECUTING);
        assert !reviewed.owner.update(reviewed.owner.id,external,BuddySession.State.SUCCESS);
        assert !reviewed.owner.confirm(first,999) && !reviewed.owner.confirm(first,1649);
        assert reviewed.owner.confirm(first,1650) && reviewed.approvals==1;
        assert reviewed.owner.update(reviewed.owner.id,external,BuddySession.State.EXECUTING);
        assert !reviewed.owner.update(reviewed.owner.id,external,BuddySession.State.THINKING);
        var another=reviewed.owner.beginReview(reviewed.owner.id,external,2000);assert another!=null;
        assert !reviewed.owner.confirm(first,2650);
        assert !reviewed.owner.confirm(another,14000); // blocked even if timeout Runnable not executed
        assert reviewed.owner.confirm(another,13999)&&reviewed.approvals==2;
        assert !reviewed.owner.confirm(another,13999);
        reviewed.owner.finishTurn();
        assert !reviewed.owner.ownsReview(another);
        long voice=reviewed.owner.listen();
        assert voice>external && reviewed.owner.submit(voice,"next command");
        var fresh=reviewed.owner.beginReview(reviewed.owner.id,voice,5000);assert fresh!=null;
        assert !reviewed.owner.confirm(another,5650);
        assert !reviewed.owner.update(reviewed.owner.id,external,BuddySession.State.SUCCESS);
        reviewed.stale=fresh;reviewed.oldTicket=voice;reviewed.owner.pause();
        assert !reviewed.owner.confirm(fresh,5650);
        reviewed.owner.resume();assert reviewed.owner.listen()>voice;
        assert !reviewed.owner.confirm(fresh,5650);
        Observer stopAfterReview=new Observer();
        long task=stopAfterReview.owner.beginReviewedRequest();
        var card=stopAfterReview.owner.beginReview(stopAfterReview.owner.id,task,1000);assert card!=null;
        stopAfterReview.stopOnApproval=true;
        assert !stopAfterReview.owner.confirm(card,1650); // listener synchronously stopped; no dispatch
        assert stopAfterReview.approvals==1 && stopAfterReview.owner.listen()==-1;
        System.out.println("PASS reentrant and throwing observers, terminal Stop across four voice states, pause and explicit resume; one-use review receipts require exact owner/card and 650–12000ms window");
    }
}
