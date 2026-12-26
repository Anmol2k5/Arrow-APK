package dev.arrow.apk;

/** Real Kotlin clause parser -> Java launch grammar -> short-lived verified history. */
public final class BuddyPipelineTest {
    public static void main(String[] args) {
        assert java.util.Arrays.equals(BuddyRoute.clauses("Hey Arrow, open Forest then launch Atlas."),new String[]{"open Forest","launch Atlas"});
        assert java.util.Arrays.equals(BuddyRoute.clauses("Atlas kholo phir Clock kholo"),new String[]{"Atlas kholo","Clock kholo"});
        assert java.util.Arrays.equals(BuddyRoute.launchClauses("Open Atlas and select Trips tab"),new String[]{"Open Atlas","select Trips tab"});
        assert java.util.Arrays.equals(BuddyRoute.launchClauses("Atlas kholo aur Trips tab dikhao"),new String[]{"Atlas kholo","Trips tab dikhao"});
        assert BuddyRoute.launchClauses("open Atlas and open Notes and open Clock").length==1;
        for(WakeCommand.Target t:WakeCommand.Target.values())if(WakeCommand.searchable(t)){
            WakeCommand local=BuddyRoute.foregroundSearch("search Ronnie Gaming",t.pkg);
            assert local!=null&&local.target==t&&local.query.equals("Ronnie Gaming");
            assert BuddyRoute.foregroundSearch("ab Delhi search karo",t.pkg).target==t;
        }
        assert BuddyRoute.foregroundSearch("search YouTube for Rain",WakeCommand.Target.SPOTIFY.pkg)==null;
        assert BuddyRoute.foregroundSearch("search for Rain","org.example.other")==null;
        assert BuddyRoute.foregroundSearch("search for Rain",null)==null;
        assert BuddyRoute.foregroundSearch("search PIN 1234",WakeCommand.Target.YOUTUBE.pkg)==null;
        // Production resolves this neutral public word locally, without input data or launching any Intent.
        if(WakeCommand.search(WakeCommand.Target.MAPS,"Arrow")==null || WakeCommand.search(WakeCommand.Target.SPOTIFY,"Arrow")==null)
            throw new AssertionError("Owned search handler probe must be a valid launcher resolution");
        for(String speech:new String[]{
            "Hey Arrow, open YouTube and search Ronnie Gaming then open his channel then play his latest video.",
            "YouTube kholo, Ronnie Gaming search karo, uska channel kholo aur uski latest video chalao",
            "Open YouTube, search Ronnie Gaming, play the latest video",
            "YouTube kholo aur Ronnie Gaming search karo aur phir uski latest video play karo",
            "Search YouTube for Ronnie Gaming then play his latest video"
        }){
            var plan=AgentChannel.sequence(WakeCommand.normalize(speech));
            assert plan!=null && plan.getPlay():speech;
            var command=BuddyTaskContext.videoSearch(plan.getPrefix(),false);
            assert command!=null && command.query.equals("Ronnie Gaming"):plan.getPrefix();
            var memory=new BuddyTaskContext();
            assert memory.subject(0)==null;
            memory.verified(command,10,1,false);
            assert memory.matches(10,10)&&!memory.matches(11,10);
            assert memory.forward("search the same on Spotify",20).query.equals("Ronnie Gaming");
            for (String follow:new String[]{"ab same Spotify pe search karo","same cheez Spotify par search karo","अब वही चीज Spotify पर सर्च करो"}){
                assert BuddyTaskContext.repeats(follow):follow;
                WakeCommand transferred=memory.forward(follow,21);
                assert transferred!=null && transferred.target==WakeCommand.Target.SPOTIFY && transferred.query.equals(command.query);
            }
            assert memory.forward("same cheez Spotify par search karo then send",21)==null;
            assert memory.forward("same OTP Spotify par search karo",21)==null;
            assert memory.forward("same cheez NotSpotify par search karo",21)==null;
            assert memory.forward("same cheez Spotify pe search karo\nnext",21)==null;
            WakeCommand transferred=memory.forward("ab same Spotify pe search karo",22);
            memory.verifiedTransfer(transferred,15,23,command.target);
            assert BuddyTaskContext.previousRequested("previous app par wapas jao") && memory.previousLaunch(14,24)==null;
            WakeCommand back=memory.previousLaunch(15,24);assert back.target==command.target&&back.query.isEmpty();
            assert memory.previousLaunch(15,23+BuddyTaskContext.TTL)==null;

            memory.clear();
            assert !memory.matches(10,21);
        }
        for(String invalid:new String[]{
            "Search YouTube for OTP then open his channel",
            "Open Maps then search YouTube for Ronnie Gaming then play latest video",
            "Search YouTube for Ronnie Gaming then send a message then open his channel",
            "Search YouTube for Ronnie Gaming then open his channel and subscribe"
        }){
            var plan=AgentChannel.sequence(invalid);
            assert plan==null||BuddyTaskContext.videoSearch(plan.getPrefix(),true)==null:invalid;
        }
        // The Android result probe returns MATCH just once, after stable field and list evidence.
        for(String app:new String[]{"Spotify","Maps"}){
            var route=BuddyRoute.spoken("search YouTube for jazz then search it on "+app);
            var step=route.step(1);
            var watch=new BuddyRoute.Watch(step,0);
            assert watch.sample(450,1,false)==BuddyRoute.Outcome.WAIT;
            assert !watch.canProbe(900,1) && watch.canProbe(1350,1);
            var page=AgentV14RecoveryTestKt.routeListPage(step.target.pkg,1800,step.query);
            var probe=new AgentSearchResultCheck(step.target.pkg,1,page.getFrame(),step.query,1350);
            assert probe.sample(page,1800)==AgentSearchResultCheck.Result.WAIT;
            assert watch.sample(1800,1,false)==BuddyRoute.Outcome.WAIT;
            var second=AgentV14RecoveryTestKt.routeListPage(step.target.pkg,2250,step.query);
            boolean match=probe.sample(second,2250)==AgentSearchResultCheck.Result.MATCH;
            assert match && watch.sample(2250,1,match)==BuddyRoute.Outcome.VERIFIED;
            assert probe.sample(second,2700)==AgentSearchResultCheck.Result.UNVERIFIED;
            assert watch.sample(2700,1,true)==BuddyRoute.Outcome.END;
        }
        System.out.println("PASS mixed English/Hinglish Buddy plan and verified query handoff");
    }
}
