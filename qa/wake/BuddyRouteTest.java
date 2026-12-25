package dev.arrow.apk;
import java.util.List;
import static dev.arrow.apk.BuddyRoute.Outcome.*;
public class BuddyRouteTest {
 public static void main(String[] args){
    BuddyRoute plan=BuddyRoute.spoken("Open YouTube and search for jazz then search Spotify for jazz");
    assert plan!=null && plan.size()==2 && plan.step(1).query.equals("jazz");
    assert !plan.voiceRun && plan.spoken;
    BuddyRoute linked=BuddyRoute.spoken("run plan search YouTube for jazz then search the same on Spotify then search it on Maps");
    assert linked!=null && linked.size()==3 && linked.spoken && !linked.voiceRun;
    assert linked.step(1).query.equals("jazz") && linked.step(2).query.equals("jazz");
    assert linked.step(2).target==WakeCommand.Target.MAPS;
    assert linked.priorSearchAt(0)==null&&linked.priorSearchAt(1)==WakeCommand.Target.YOUTUBE;
    assert linked.priorSearchAt(2)==WakeCommand.Target.SPOTIFY&&linked.priorSearchAt(3)==null;
    assert BuddyRoute.spoken("Open YouTube then search Spotify for jazz").priorSearchAt(1)==null;
    assert BuddyRoute.spoken("Search YouTube for jazz then search Spotify for piano").priorSearchAt(1)==null;
    assert BuddyRoute.proposed(List.of("YOUTUBE:jazz","SPOTIFY:jazz")).priorSearchAt(1)==null;
    assert BuddyRoute.spoken("Search YouTube for jazz phir Spotify par bhi wahi search karo").step(1).query.equals("jazz");
    assert BuddyRoute.spoken("Open YouTube then search it on Spotify")==null;
    assert BuddyRoute.spoken("Search it on Spotify then open Maps")==null;
    assert BuddyRoute.spoken("Search YouTube for jazz then search it on WhatsApp")==null;
    assert !BuddyRoute.proposed(List.of("YOUTUBE:jazz","SPOTIFY:jazz")).spoken;
    assert BuddyRoute.spoken("Hey Arrow run plan open Chrome then open Maps").voiceRun;
    assert !BuddyRoute.proposed(List.of("CHROME:","YOUTUBE:run plan")).voiceRun;
    assert BuddyRoute.spoken("Run plan open Chrome then call Alex")==null;
    assert BuddyRoute.spoken("Chrome kholo phir Maps par Delhi search karo")!=null;
    assert BuddyRoute.spoken("Open YouTube then open Spotify then open Chrome")!=null;
    assert BuddyRoute.proposed(List.of("CHROME:","MAPS:London"))!=null;
    assert BuddyRoute.proposed(List.of("YOUTUBE:","SPOTIFY:otp"))==null;
    assert BuddyRoute.proposed(List.of("YOUTUBE:","CAMERA:"))==null;
    assert BuddyRoute.spoken("Open YouTube then open YouTube")==null;
    assert BuddyRoute.spoken("Search Chrome for jazz then open Maps")==null;
    assert BuddyRoute.spoken("Open Chrome then delete messages")==null;
    // The production path can obtain the same relative query from two different
    // state holders. Neither should convert the remembered destination into consent.
    assert !BuddyRoute.dispatchTime(10,9) && !BuddyRoute.dispatchTime(-1,5000);
    assert !BuddyRoute.dispatchTime(10,5009) && BuddyRoute.dispatchTime(10,5010);
    assert BuddyRoute.dispatchTime(10,6210) && !BuddyRoute.dispatchTime(10,6211);
    WakeConversation talk=new WakeConversation();
    WakeConversation.RecentApp hint=new WakeConversation.RecentApp();
    WakeCommand yt=WakeCommand.resolve("YouTube kholo",null,false);
    talk.start(500); assert talk.advance(yt,600); hint.dispatched(yt,600);
    for(WakeCommand inferred: List.of(talk.resolve("search Ronnie Gaming",false),
                                      hint.takeSearch("search Ronnie Gaming",700))){
        assert inferred.target==WakeCommand.Target.YOUTUBE && inferred.query.equals("Ronnie Gaming");
        assert BuddyRoute.usesSearchContext(inferred,"search Ronnie Gaming",false,false);
    }
    assert hint.takeSearch("search privately",800)==null; // one-shot across manual turns
    WakeCommand search=WakeCommand.search(WakeCommand.Target.YOUTUBE,"Ronnie Gaming");
    assert BuddyRoute.usesSearchContext(search,"search Ronnie Gaming",false,false);
    assert BuddyRoute.usesSearchContext(search,"now in Hindi",false,false);
    assert BuddyRoute.usesSearchContext(search,"previous search",false,false);
    assert !BuddyRoute.usesSearchContext(search,"YouTube par Ronnie Gaming search karo",false,false);
    assert !BuddyRoute.usesSearchContext(search,"Ronnie Gaming",true,false);
    assert !BuddyRoute.usesSearchContext(search,"a saved search",false,true);
    assert BuddyRoute.searchGate(true,true,-1)==BuddyRoute.SearchGate.CANCEL;
    assert BuddyRoute.searchGate(true,true,5)==BuddyRoute.SearchGate.CURRENT_WINDOW;
    assert BuddyRoute.searchGate(true,false,5)==BuddyRoute.SearchGate.REVIEW;
    assert BuddyRoute.searchGate(false,true,-1)==BuddyRoute.SearchGate.EXPLICIT;
    BuddyRoute.Watch w=new BuddyRoute.Watch(plan.step(0),100);
    assert w.sample(300,5,false)==WAIT;
    assert w.sample(950,5,false)==WAIT;
    assert w.sample(1000,-1,false)==RECHECK;
    assert w.sample(1400,9,true)==WAIT;
    assert w.sample(2100,9,true)==VERIFIED;
    assert w.sample(2110,9,true)==END;
    w=new BuddyRoute.Watch(plan.step(1),0);
    assert !w.canProbe(100,8) && w.sample(100,8,false)==WAIT;
    assert !w.canProbe(550,8) && !w.canProbe(800,9) && w.canProbe(800,8);
    assert w.sample(800,8,false)==WAIT && w.sample(1300,8,true)==VERIFIED;
    assert !w.canProbe(1400,8) && w.sample(1500,8,true)==END;
    w=new BuddyRoute.Watch(plan.step(1),0);
    assert w.sample(100,8,false)==WAIT && w.sample(900,9,true)==RECHECK;
    assert !w.canProbe(950,9) && w.sample(12000,9,true)==END;
    w=new BuddyRoute.Watch(BuddyRoute.proposed(List.of("MAPS:London","CHROME:London")).step(1),0);
    assert w.sample(100,8,true)==WAIT && w.sample(800,8,true)==UNVERIFIED;
    w=new BuddyRoute.Watch(plan.step(0),0);
    assert w.sample(5500,-1,false)==RECHECK && w.sample(12000,8,true)==END;
 }
}
