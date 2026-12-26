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
        for(boolean silenced:new boolean[]{true,false})for(boolean normal:new boolean[]{true,false})for(boolean playback:new boolean[]{true,false}){
            String hold=WakeHandoff.automaticHold(silenced,normal,playback);
            yes((hold==null)==(!silenced&&normal&&!playback));
            if(silenced)yes("Microphone interrupted".equals(hold));
            else if(!normal)yes("Call audio in use".equals(hold));
            else if(playback)yes("Media playing · wake paused".equals(hold));
        }
        WakeHandoff.InputHold callHold=new WakeHandoff.InputHold();
        yes(WakeHandoff.allowPendingVoice(callHold,true)&&!callHold.held());
        yes(!WakeHandoff.allowPendingVoice(callHold,false)&&callHold.held());
        yes(WakeHandoff.allowPendingVoice(callHold,true)&&!callHold.automatic(true)); // no rearm when call ends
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
        WakeHandoff.HeadsetPorts ports=new WakeHandoff.HeadsetPorts();
        java.util.Set<Integer> two=new java.util.LinkedHashSet<>(java.util.Arrays.asList(11,42));
        yes(!ports.sample(two)); two.clear(); // reader cannot mutate checkpoint
        yes(!ports.sample(new java.util.LinkedHashSet<>(java.util.Arrays.asList(42,11))));
        yes(ports.sample(java.util.Set.of(42))); yes(!ports.sample(java.util.Set.of(42)));
        yes(ports.sample(java.util.Set.of())); yes(ports.sample(java.util.Set.of(7)));
        yes(ports.sample(null));yes(!ports.sample(java.util.Set.of(7)));
        ports.clear();yes(!ports.sample(java.util.Set.of(8)));
        WakeDockMath.Spot side=WakeDockMath.aside(292,40,true,300,600,100,64,8,310,51,350,74);
        yes(side!=null&&side.right&&side.x==292&&side.y==82);
        yes(WakeDockMath.aside(292,40,true,300,600,100,64,8,0,150,70,180)==null);
        yes(WakeDockMath.aside(0,0,false,100,100,100,100,8,0,0,200,200)==null);
        for(int w:new int[]{360,720,1280})for(int h:new int[]{320,640,1280})
          for(int y:new int[]{0,40,h/2,h-64}){
            int room=w-150,x=room-8;
            WakeDockMath.Spot at=WakeDockMath.aside(x,y,true,room,h-64,150,64,8,x+40,y+10,x+56,y+40);
            yes(at!=null&&at.x>=0&&at.y>=0&&at.x<=room&&at.y<=h-64);
            yes(at.x+150<=x+32||at.x>=x+64||at.y+64<=y+2||at.y>=y+48);
          }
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
        yes(p.completed());yes(!p.sample(2550,4));
        yes(!p.sample(5000,4));yes(!p.sample(999,4));
        System.out.println("Tap-only enrollment isolation, granted input, stale/duplicate callbacks and bounded stable window: passed");
    }
}
