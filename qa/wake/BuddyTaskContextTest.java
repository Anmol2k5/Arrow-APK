package dev.arrow.apk;

public class BuddyTaskContextTest {
    public static void main(String[] args){
        for(String voice:new String[]{"Open YouTube then search Ronnie Gaming","YouTube kholo, Ronnie Gaming search karo",
                "Open Spotify, then search Ronnie Gaming","open Maps then search Ronnie Gaming"})
            assert BuddyTaskContext.combinedSearch(voice).query.equals("Ronnie Gaming"):voice;
        for(String voice:new String[]{"open YouTube then search Maps for cricket","open camera then search cats",
                "open YouTube then search Moon then open Maps","open YouTube then search password"})
            assert BuddyTaskContext.combinedSearch(voice)==null:voice;
        assert BuddyTaskContext.videoSearch("search Ronnie Gaming",false)==null;
        assert BuddyTaskContext.videoSearch("search Ronnie Gaming",true).query.equals("Ronnie Gaming");
        assert BuddyTaskContext.videoSearch("open YouTube search Ronnie Gaming",false).query.equals("Ronnie Gaming");
        assert BuddyTaskContext.videoSearch("YouTube kholo Ronnie Gaming search karo",false).query.equals("Ronnie Gaming");
        assert BuddyTaskContext.videoSearch("search Maps for Ronnie Gaming",true)==null;
        BuddyTaskContext task=new BuddyTaskContext();
        WakeCommand query=WakeCommand.search(WakeCommand.Target.YOUTUBE,"Ronnie Gaming");
        assert task.forward("search it on Maps",10)==null;
        task.verified(query,7,10,false);
        assert task.matches(7,20)&&!task.matches(8,20)&&!task.onChannel(20);
        assert "Ronnie Gaming".equals(task.subject(30));
        assert task.forward("search the same thing on Spotify",40).target==WakeCommand.Target.SPOTIFY;
        assert task.forward("ab Maps par bhi wahi search karo",50).target==WakeCommand.Target.MAPS;
        assert task.forward("Chrome पर वही सर्च करो",60).query.equals(query.query);
        for(String bad:new String[]{"search that on WhatsApp","search it on Maps and pay","search it on youtube then open camera","search this on https://x","search it on Phone"})
            assert task.forward(bad,70)==null:bad;
        task.verified(query,7,100,true);
        assert task.onChannel(101);
        assert task.matches(7,60099);
        assert !task.matches(7,60100)&&task.subject(60101)==null;
        task.verified(query,7,100,true);
        assert !task.fresh(99);
        task.verified(query,7,100,true);
        task.clear();
        assert task.forward("search it on Spotify",101)==null;
        task.verified(query,-1,100,true);
        assert !task.fresh(101);
        task.verified(WakeCommand.resolve("open YouTube",null,false),7,100,true);
        assert !task.fresh(101);
        for(WakeCommand.Target source:new WakeCommand.Target[]{WakeCommand.Target.SPOTIFY,WakeCommand.Target.MAPS}){
            WakeCommand local=WakeCommand.search(source,"jazz");
            task.verified(local,7,100,false);
            assert task.source(101)==source && task.subject(101)==null;
            assert task.forward("search it on YouTube",102).query.equals("jazz");
            assert !task.matches(8,103) && task.source(60100)==null;
            task.verified(local,7,100,true);
            assert !task.fresh(101);
        }
        task.verified(WakeCommand.search(WakeCommand.Target.CHROME,"jazz"),7,100,false);
        assert !task.fresh(101);
        // Separate reviewed YouTube → Spotify → Maps handoffs. Intent dispatch does
        // not establish evidence, and only a one-off native result match can advance.
        var handoff=new BuddyCheckedTransfer(100);
        assert handoff.sample(200,-1)==BuddyCheckedTransfer.Gate.WAIT;
        assert handoff.sample(300,12)==BuddyCheckedTransfer.Gate.WAIT;
        assert handoff.sample(799,12)==BuddyCheckedTransfer.Gate.WAIT;
        assert handoff.sample(800,12)==BuddyCheckedTransfer.Gate.OPEN;
        assert handoff.sample(1150,12)==BuddyCheckedTransfer.Gate.CHECK;
        assert handoff.finish(1150,12);
        assert handoff.sample(1200,12)==BuddyCheckedTransfer.Gate.END;
        task.verifiedTransfer(WakeCommand.search(WakeCommand.Target.SPOTIFY,"jazz"),12,1200,WakeCommand.Target.YOUTUBE);
        assert task.resultQuery(WakeCommand.Target.SPOTIFY,12,1201).equals("jazz");
        assert task.resultQuery(WakeCommand.Target.SPOTIFY,13,1201)==null;
        assert task.resultQuery(WakeCommand.Target.MAPS,12,1201)==null;
        assert task.resultQuery(WakeCommand.Target.YOUTUBE,12,1201)==null;
        assert task.previousLaunch(13,1201)==null;
        assert task.previousLaunch(12,1201).target==WakeCommand.Target.YOUTUBE;
        WakeCommand maps=task.forward("search it on Maps",1201);
        assert maps.target==WakeCommand.Target.MAPS&&maps.query.equals("jazz");
        task.verifiedTransfer(maps,88,1450,WakeCommand.Target.SPOTIFY);
        assert task.previousLaunch(88,1500).target==WakeCommand.Target.SPOTIFY;
        assert task.previousLaunch(88,1500).query.isEmpty(); // never silently replay the previous search
        assert task.resultQuery(WakeCommand.Target.MAPS,88,1501).equals("jazz");
        assert task.resultQuery(WakeCommand.Target.MAPS,88,61450)==null;
        assert task.previousLaunch(88,61450)==null;
        for(String phrase:new String[]{"go back to the previous application","return to the last app","pichli app kholo","पिछली ऐप पर वापस जाओ"})
          assert BuddyTaskContext.previousRequested(phrase):phrase;
        for(String phrase:new String[]{"go back","return to previous app then send message","search for previous app","","last app"})
          assert !BuddyTaskContext.previousRequested(phrase):phrase;
        handoff=new BuddyCheckedTransfer(0);
        assert handoff.sample(10,3)==BuddyCheckedTransfer.Gate.WAIT;
        assert handoff.sample(510,3)==BuddyCheckedTransfer.Gate.OPEN;
        assert !handoff.finish(511,4); // replacement window never consumes the approval
        assert handoff.sample(512,3)==BuddyCheckedTransfer.Gate.END;
        handoff=new BuddyCheckedTransfer(0);handoff.sample(10,3);handoff.sample(510,3);
        assert handoff.sample(4510,3)==BuddyCheckedTransfer.Gate.END;
        handoff=new BuddyCheckedTransfer(0);assert handoff.sample(8000,3)==BuddyCheckedTransfer.Gate.END;
        task.verifiedTransfer(maps,2,100,WakeCommand.Target.MAPS);assert task.previousLaunch(2,101)==null;
        task.verifiedTransfer(maps,2,100,WakeCommand.Target.CAMERA);assert task.previousLaunch(2,101)==null;
        System.out.println("PASS verified context, scoped transfer, invalidation and expiry");
    }
}
