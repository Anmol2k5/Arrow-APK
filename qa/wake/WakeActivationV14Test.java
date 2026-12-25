package dev.arrow.apk;

/** Tests actual policies used on the production recognizer and verification paths. */
final class WakeActivationV14Test {
    private static void yes(boolean v){if(!v)throw new AssertionError();}
    public static void main(String[] args){
        WakeHandoff.Window tap=new WakeHandoff.Window(0,true,true,false,true,false);
        yes(tap.followUp&&!tap.requiresWakeModel());
        yes(!tap.immediate);
        yes(new WakeHandoff.Window(0,true,true,false,true,false,true).immediate);
        yes(!new WakeHandoff.Window(0,true,true,false,true,true,true).immediate);
        yes(new WakeHandoff.Window(0,true,true,false,false,true).requiresWakeModel());
        yes(new WakeHandoff.Window(0,true).requiresWakeModel());
        yes(WakeHandoff.canTap("ready",true,true,true));
        for(boolean[] env:new boolean[][]{{false,true,true},{true,false,true},{true,true,false}})
            yes(!WakeHandoff.canTap("ready",env[0],env[1],env[2]));
        for(boolean tapChoice:new boolean[]{false,true})for(boolean wake:new boolean[]{false,true})
            for(boolean follow:new boolean[]{false,true})for(boolean chosen:new boolean[]{false,true})
                yes(WakeHandoff.providerAllowed(tapChoice,wake,follow,chosen)==(tapChoice&&!wake&&!follow&&chosen));
        WakeHandoff.InputHold hold=new WakeHandoff.InputHold();
        yes(!hold.held() && hold.automatic(true) && !hold.automatic(false));
        hold.interrupt();hold.interrupt();
        for(int i=0;i<6;i++)yes(hold.held()&&!hold.automatic(true));
        // A manual talk request is still gated by visible, unlocked, permitted UI;
        // it is intentionally independent of re-enabling automatic listening.
        yes(WakeHandoff.canTap("mic_idle",true,true,true)&&hold.held());
        yes(!WakeHandoff.canTap("mic_idle",true,false,true));
        yes(!WakeHandoff.canTap("mic_idle",false,true,true));
        yes(!WakeHandoff.canTap("mic_idle",true,true,false));
        hold.resumeFromControls();
        yes(hold.automatic(true)&&!hold.automatic(false));
        WakeSpeechTurn turn=new WakeSpeechTurn(7);
        yes(!turn.result(7));yes(turn.waiting(7));yes(!turn.ready(8));
        yes(turn.ready(7));yes(!turn.ready(7));yes(!turn.end(8));
        yes(turn.end(7));yes(!turn.end(7));yes(!turn.result(8));yes(turn.result(7));
        yes(!turn.fail(7));yes(!turn.result(7));
        WakeSpeechTurn failed=new WakeSpeechTurn(8);
        yes(failed.fail(8));yes(!failed.ready(8));yes(!failed.result(8));
        BuddyWindowProof p=new BuddyWindowProof(1000);
        yes(!p.sample(1200,2));yes(!p.sample(1400,2));yes(!p.sample(1500,-1));
        yes(!p.sample(1600,2));yes(!p.sample(1900,4));yes(p.sample(2200,4));
        yes(!p.sample(5000,4));yes(!p.sample(999,4));
        System.out.println("Tap-only enrollment isolation, granted input, stale/duplicate callbacks and bounded stable window: passed");
    }
}
