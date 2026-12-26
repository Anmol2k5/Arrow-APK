package dev.arrow.apk;

import java.util.ArrayList;
import java.util.List;
import static dev.arrow.apk.ArrowIslandSessions.*;
public final class IslandSessionTest {
    static class Participant implements Controls {
        Lease lease;
        final String name;
        final List<String> calls;
        Participant(String name, List<String> calls){ this.name=name;this.calls=calls; }
        public void stop(){ calls.add(name+" stop");lease.close(); }
        public void pause(){ calls.add(name+" pause");lease.update(Phase.PAUSED); }
        public void resume(){ calls.add(name+" resume");lease.update(Phase.WAKE_ENABLED); }
    }
    static void check(boolean value){ if(!value) throw new AssertionError(); }
    public static void main(String[] argv){
        List<String> calls=new ArrayList<>();
        Participant wake=new Participant("wake",calls);
        check(snapshot().phase==null && !snapshot().canPause && snapshot().active==0);
        wake.lease=register(Source.WAKE,Phase.WAKE_ENABLED,wake,true);
        Snapshot s=snapshot();
        check(s.meter==-1);wake.lease.meter(4);check(snapshot().meter==4);
        wake.lease.meter(75);check(snapshot().meter==-1);wake.lease.meter(2);
        // Audio energy updates are non-authoritative and cannot invalidate a control ticket.
        try{register(Source.WAKE,Phase.WAKE_ENABLED,wake,true);throw new AssertionError();}catch(IllegalStateException expected){}
        check(setPaused(s,true) && !setPaused(s,true));check(snapshot().phase==Phase.PAUSED && snapshot().meter==-1);
        wake.lease.meter(3);check(snapshot().meter==-1);
        check(!setPaused(snapshot(),true) && setPaused(snapshot(), false));
        Snapshot old=snapshot();
        Participant task=new Participant("task",calls);
        task.lease=register(Source.TASK,Phase.PLANNING,task,false);
        check(!setPaused(old,true) && snapshot().phase==Phase.PLANNING && snapshot().active==2);
        check(!setPaused(snapshot(),true));
        ReviewCounts empty=new ReviewCounts(), proposed=empty.proposed(), allowed=proposed.approved();
        task.lease.reviews(proposed);
        check(snapshot().reviews.proposed==1 && snapshot().reviews.approved==0 &&
            snapshot().reviews.dispatched==0 && snapshot().reviews.verified==0);
        task.lease.reviews(allowed);check(snapshot().reviews.dispatched==0);
        ReviewCounts sent=allowed.dispatched();
        task.lease.reviews(sent);check(snapshot().reviews.verified==0 && snapshot().reviews.dispatched==1);
        task.lease.reviews(sent.verified());check(snapshot().reviews.summary().equals("1 proposed · 1 approved · 1 dispatched · 1 verified"));
        for(Runnable invalid:List.<Runnable>of(()->empty.verified(),()->proposed.dispatched(),()->empty.approved(),
                ()->empty.proposed().proposed().proposed().proposed())){
            try {invalid.run(); throw new AssertionError("Counter accepted an impossible state");}
            catch(IllegalArgumentException expected){}
        }
        wake.lease.reviews(proposed);  // wrong source cannot publish phone action progress
        task.lease.close();check(snapshot().phase==Phase.WAKE_ENABLED && snapshot().reviews==null);
        task.lease.reviews(sent);check(snapshot().reviews==null);
        task.lease.update(Phase.EXECUTING);check(snapshot().phase==Phase.WAKE_ENABLED);
        task.lease=register(Source.TASK,Phase.EXECUTING,task,false);
        stopAll();stopAll();check(snapshot().active==0);
        check(calls.equals(List.of("wake pause","wake resume","wake stop","task stop")));
        final Lease bad=register(Source.WAKE,Phase.WAKE_ENABLED,new Controls(){public void stop(){throw new IllegalStateException();}},false);
        final Participant voice=new Participant("voice",calls);
        voice.lease=register(Source.VOICE,Phase.LISTENING,voice,false);
        stopAll();check(snapshot().phase==Phase.WAKE_ENABLED && snapshot().active==1);
        check(calls.get(calls.size()-1).equals("voice stop"));
        bad.close();
        long prior=stopEpoch();
        final int[] signals={0};
        Runnable metadataOnly=()->{signals[0]++;stopAll();}; // reentry never broadcasts twice
        Runnable failing=()->{throw new IllegalStateException();};
        addStopListener(failing);addStopListener(metadataOnly);addStopListener(metadataOnly);
        stopAll();check(signals[0]==1 && stopEpoch()==prior+1);
        removeStopListener(metadataOnly);removeStopListener(failing);
        stopAll();check(signals[0]==1 && stopEpoch()==prior+2);
        System.out.println("PASS real Island session controller: acknowledgements, stale controls, scoped pause, stop-all, failed stop, privacy by construction");
    }
}
