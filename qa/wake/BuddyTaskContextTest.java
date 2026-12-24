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
        System.out.println("PASS verified context, scoped transfer, invalidation and expiry");
    }
}
