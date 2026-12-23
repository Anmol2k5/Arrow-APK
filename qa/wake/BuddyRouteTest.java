package dev.arrow.apk;
import java.util.List;
import static dev.arrow.apk.BuddyRoute.Outcome.*;
public class BuddyRouteTest {
 public static void main(String[] args){
    BuddyRoute plan=BuddyRoute.spoken("Open YouTube and search for jazz then search Spotify for jazz");
    assert plan!=null && plan.size()==2 && plan.step(1).query.equals("jazz");
    assert !plan.voiceRun;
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
    BuddyRoute.Watch w=new BuddyRoute.Watch(plan.step(0),100);
    assert w.sample(300,5,false)==WAIT;
    assert w.sample(950,5,false)==WAIT;
    assert w.sample(1000,-1,false)==RECHECK;
    assert w.sample(1400,9,true)==WAIT;
    assert w.sample(2100,9,true)==VERIFIED;
    assert w.sample(2110,9,true)==END;
    w=new BuddyRoute.Watch(plan.step(1),0);
    assert w.sample(100,8,false)==WAIT && w.sample(800,8,false)==WAIT && w.sample(1300,8,true)==VERIFIED;
    w=new BuddyRoute.Watch(BuddyRoute.proposed(List.of("MAPS:London","CHROME:London")).step(1),0);
    assert w.sample(100,8,true)==WAIT && w.sample(800,8,true)==UNVERIFIED;
    w=new BuddyRoute.Watch(plan.step(0),0);
    assert w.sample(5500,-1,false)==RECHECK && w.sample(12000,8,true)==END;
 }
}
