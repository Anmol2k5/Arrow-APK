package dev.arrow.apk;

public class BuddyTaskContextTest {
    static void nativeDestinationPrivacy(){
        var gate=new BuddyTaskContext.DestinationMemory();
        assert !gate.enabled()&&gate.writer()==null&&!gate.accepts(null);
        gate.enable(true);Object first=gate.writer();
        assert gate.enabled()&&gate.accepts(first);
        gate.enable(true);assert gate.accepts(first);
        gate.forget();assert !gate.enabled()&&!gate.accepts(first);
        gate.enable(true);Object second=gate.writer();
        assert gate.accepts(second)&&!gate.accepts(first);
        gate.enable(false);assert gate.writer()==null&&!gate.accepts(second);
        gate.enable(true);assert !gate.accepts(first)&&!gate.accepts(second);
        gate.enable(false);assert !gate.accepts(new Object());
    }

    private static void scopedSearchSubjects(){
        // Test real search receipt → source/destination resolution → review → single-use consumption.
        // Times, foreground/window and user approval here are controlled inputs, not Android events.
        var m=new BuddyTaskContext.Readback();var yt=WakeCommand.Target.YOUTUBE;var sp=WakeCommand.Target.SPOTIFY;
        var maps=WakeCommand.Target.MAPS;var ok=BuddyTaskContext.Readback.Resolution.OK;
        var previous=BuddyTaskContext.Readback.entityRequest("Find my previous YouTube search on Spotify");
        var last=BuddyTaskContext.Readback.entityRequest("YouTube ki last search Spotify pe search karo");
        var latest=BuddyTaskContext.Readback.entityRequest("यूट्यूब की आखिरी सर्च स्पॉटिफाई पर सर्च करो");
        assert latest.equals(last)&&last.source()==yt&&last.destination()==sp;
        assert m.resolve(last,1).state()!=ok;
        m.search(WakeCommand.search(yt,"Paper Lanterns"),false,7,2);
        m.search(WakeCommand.search(maps,"Coffee shops"),false,19,4);
        assert m.resolve(last,5).state()==ok&&m.resolve(previous,5).state()!=ok;
        assert m.reviewEntity(last,maps,19,5)==null; // no disclosure in intervening app
        m.search(WakeCommand.search(yt,"North Wind"),false,7,6);
        m.search(WakeCommand.search(yt,"North Wind"),false,7,7); // same verified request isn't a new ordinal
        assert m.reviewEntity(previous,yt,7,8).command.query.equals("Paper Lanterns");
        for(String question:new String[]{"What was my previous YouTube search?","YouTube ki pichli search kya thi","यूट्यूब की पिछली सर्च क्या थी"}){
            assert m.wordOwner(question,9).equals(yt.pkg);
            assert m.titleWindowMatches(question,7)&&!m.titleWindowMatches(question,8);
            assert m.answer(question,9,true).endsWith(": Paper Lanterns");
            assert m.answer(question,9,false).equals("Verified YouTube search.");
            assert BuddyTaskContext.Readback.entityRequest(question)==null;
        }
        assert m.wordOwner("What was my last Chrome query?",9)==null;
        assert m.answer("What was my last Chrome query?",9,true).startsWith("No matching");
        var r=m.reviewEntity(last,yt,7,9);
        assert r.command.query.equals("North Wind")&&m.consumeEntity(r,yt,8,10)==null;
        assert m.consumeEntity(r,yt,7,11)==null;
        r=m.reviewEntity(last,yt,7,11);assert m.consumeEntity(r,yt,7,12)==r.command&&m.consumeEntity(r,yt,7,12)==null;
        assert !m.titleWindowMatches("what did I last search for",8)&&m.titleWindowMatches("what did I last search for",7);
        for(String phrase:new String[]{"Find my last Chrome search on YouTube","Find my previous banking app search on YouTube",
            "Find my last YouTube search on an unknown app"})
            assert m.resolve(BuddyTaskContext.Readback.entityRequest(phrase),13).state()!=ok:phrase;
        assert BuddyTaskContext.Readback.entityRequest("Find my last YouTube search on Spotify then send it")==null;
        var expired=m.reviewEntity(previous,yt,7,20);assert m.consumeEntity(expired,yt,7,60_002)==null;
        m.search(WakeCommand.search(yt,"Moss"),false,-1,60_010);
        assert m.resolve(last,60_011).state()!=ok; // missing original verified window
        for(int i=0;i<5;i++)m.search(WakeCommand.search(i==0?maps:yt,"Public subject "+i),false,7,61_000+i);
        assert m.resolve(BuddyTaskContext.Readback.entityRequest("Find my latest Maps search on Spotify"),61_006).state()!=ok;
        var before=m.reviewEntity(last,yt,7,61_007);m.clear();
        assert m.consumeEntity(before,yt,7,61_008)==null&&m.resolve(last,61_009).state()!=ok;
        var task=new BuddyTaskContext();var subject=WakeCommand.search(maps,"Pune");
        task.verified(subject,11,100,false);
        for(String phrase:new String[]{"Actually, search on Spotify instead","No, use Spotify for the same search",
            "nahi wahi search Spotify pe karo","नहीं वही सर्च स्पॉटिफाई पर करो"}){
            assert !BuddyTaskContext.correctionRequested(phrase):phrase;
            assert BuddyTaskContext.repeats(phrase):phrase;
            var replacement=task.forward(phrase,100);
            assert replacement!=null&&replacement.target==sp&&replacement.query.equals("Pune"):phrase;
        }
        assert task.forward("Actually, search on WhatsApp instead",100)==null;
        assert task.forward("Actually, search on Spotify then send instead",100)==null;
        assert !BuddyTaskContext.repeats("Actually, Spotify");
        var old=task.correct("Actually, Nashik",11,101);var correction=task.correct("Actually, Goa",11,102);
        assert old!=null&&correction!=null&&task.consume(old,11,103)==null&&task.consume(correction,11,104)==correction.replacement;
        correction=task.correct("Actually, Goa",11,105);
        assert task.consume(correction,11,12_105)==null; // original search alive, correction review expired
        var pin=WakeCommand.search(yt,"4825");assert pin!=null;
        m.search(pin,false,7,61_010);assert m.resolve(last,61_011).state()!=ok;
        for(String q:new String[]{"four eight two five","eight 2 three 4","चार एक आठ नौ","saat chhe do ek"}){
            assert !WakeConversation.retainableQuery(q):q;
            assert !BuddyTaskContext.validTitle(q):q;
        }
        assert WakeConversation.retainableQuery("Four Seasons");
        task.verified(pin,7,61_010,false);assert task.source(61_011)==null;
        var speech=new WakeConversation();speech.start(1);speech.advance(subject,2);speech.advance(pin,3);
        assert speech.dispatchOwner(4)==null&&!speech.answerForBuddy("what did I ask",true).contains("4825");
        System.out.println("V5 host: scoped multilingual verified query transfer, ordinal collision, exact source window, expiry, forget, corrected-turn replacement and nonretained numeric inputs passed.");
    }
    private static void typedEntityTransfer(){
        var mem =new BuddyTaskContext.Readback();
        var yt=WakeCommand.Target.YOUTUBE; var spotify=WakeCommand.Target.SPOTIFY;var maps=WakeCommand.Target.MAPS;
        var artist=BuddyTaskContext.Readback.Kind.ARTIST;var place=BuddyTaskContext.Readback.Kind.PLACE;
        var unique=BuddyTaskContext.Readback.entityRequest("Search for that artist on YouTube");
        var prev=BuddyTaskContext.Readback.entityRequest("Pichla artist YouTube par search karo");
        var prevHi=BuddyTaskContext.Readback.entityRequest("पिछला कलाकार यूट्यूब पर सर्च करो");
        var latest=BuddyTaskContext.Readback.entityRequest("Find my latest artist on Chrome");
        var unavailable=BuddyTaskContext.Readback.entityRequest("search for that place on my banking app");
        assert prev.equals(prevHi)&&prev.destination()==yt&&latest.destination()==WakeCommand.Target.CHROME;
        assert mem.resolve(unavailable,0).state()==BuddyTaskContext.Readback.Resolution.UNSUPPORTED;
        assert BuddyTaskContext.Readback.entityRequest("search for artist portfolios on YouTube")==null;
        assert mem.resolve(unique,1).state()==BuddyTaskContext.Readback.Resolution.MISSING;
        mem.witnessed(artist,spotify,"Eclipse Choir",10,1);
        assert mem.resolve(unique,2).state()==BuddyTaskContext.Readback.Resolution.MISSING;
        var first=WakeCommand.search(spotify,"Eclipse Choir");
        mem.search(first,false,10,3);
        assert mem.resolve(unique,4).state()==BuddyTaskContext.Readback.Resolution.MISSING;
        mem.witnessed(artist,maps,first.query,10,5);
        mem.witnessed(place,spotify,first.query,10,6);
        mem.witnessed(artist,spotify,"Unobservable name",10,7);
        mem.witnessed(artist,spotify,first.query,-1,8);
        assert mem.resolve(unique,9).state()==BuddyTaskContext.Readback.Resolution.MISSING;
        mem.witnessed(artist,spotify,first.query,10,10);
        assert mem.resolve(unique,11).source()==spotify&&mem.resolve(unique,11).sourceWindow()==10;
        assert mem.reviewEntity(unique,yt,10,12)==null&&mem.reviewEntity(unique,spotify,11,13)==null;
        var a=mem.reviewEntity(unique,spotify,10,14);var sibling=mem.reviewEntity(unique,spotify,10,15);
        assert a!=null && a.command.target==yt&&a.command.query.equals(first.query);
        var other=new BuddyTaskContext.Readback();assert other.consumeEntity(a,spotify,10,16)==null;
        assert mem.consumeEntity(a,spotify,10,17)==a.command&&mem.consumeEntity(a,spotify,10,18)==null;
        assert mem.consumeEntity(sibling,spotify,10,19)==null;
        var wrongWindow=mem.reviewEntity(unique,spotify,10,20);
        assert mem.consumeEntity(wrongWindow,spotify,11,21)==null&&mem.consumeEntity(wrongWindow,spotify,10,22)==null;
        var older=mem.reviewEntity(unique,spotify,10,23);
        mem.search(WakeCommand.search(spotify,"Turbine Quartet"),false,10,24);
        assert mem.consumeEntity(older,spotify,10,25)==null;
        mem.witnessed(artist,spotify,"Turbine Quartet",10,26);
        assert mem.resolve(unique,27).state()==BuddyTaskContext.Readback.Resolution.AMBIGUOUS;
        assert mem.reviewEntity(prev,spotify,10,28).command.query.equals(first.query);
        assert mem.reviewEntity(latest,spotify,10,29).command.query.equals("Turbine Quartet");
        assert mem.beginClarification(unique,80,4,30);
        var clarified=mem.requestForTurn("pichla wala",81,4,31);
        assert clarified.order()==BuddyTaskContext.Readback.Order.PREVIOUS;
        assert mem.reviewEntity(clarified,spotify,11,32)==null; // answer alone has no authority
        assert mem.reviewEntity(clarified,spotify,10,32).command.query.equals(first.query);
        assert mem.requestForTurn("previous",81,4,32)==null;
        for(int i=0;i<4;i++){
            assert mem.beginClarification(unique,90,4,33);
            var staleAnswer=mem.requestForTurn("latest",i==0?90:i==1?92:91,i==2?5:4,i==3?12_033:34);
            assert mem.resolve(staleAnswer,34).state()!=BuddyTaskContext.Readback.Resolution.OK;
        }
        assert mem.beginClarification(unique,100,4,35);
        assert mem.requestForTurn("search for coffee",101,4,36)==null;
        assert mem.requestForTurn("previous",102,4,37)==null; // intervening intent spent the slot
        assert mem.beginClarification(unique,110,4,38);
        assert mem.requestForTurn("सबसे नया",111,4,39).destination()==yt;
        assert mem.beginClarification(unique,120,4,40);
        mem.search(WakeCommand.search(spotify,"Coastal Wind"),false,10,41);
        var replacedAnswer=mem.requestForTurn("previous",121,4,42);
        assert mem.resolve(replacedAnswer,42).state()==BuddyTaskContext.Readback.Resolution.UNSUPPORTED;
        assert mem.beginClarification(unique,130,4,43);
        assert mem.requestForTurn("Find my latest artist on Chrome",131,4,44).equals(latest); // fully specified replacement
        var expired=mem.reviewEntity(prev,spotify,10,45);
        assert mem.consumeEntity(expired,spotify,10,12_045)==null;
        var stale=mem.reviewEntity(latest,spotify,10,59_999);
        assert mem.consumeEntity(stale,spotify,10,60_026)==null;
        mem.search(WakeCommand.search(yt,"Jade Compass"),true,22,70_000);
        var channel=BuddyTaskContext.Readback.entityRequest("Find that channel on Spotify");
        var forgotten=mem.reviewEntity(channel,yt,22,70_001);
        assert forgotten!=null;
        mem.clear();
        assert mem.consumeEntity(forgotten,yt,22,70_002)==null&&mem.reviewEntity(channel,yt,22,70_003)==null;
        System.out.println("V4 host: typed source, ambiguous/ordinal names, cross-app disclosure review, expiry and revocation passed.");
    }
    private static void taskLedger(){
        var ledger=new BuddyTaskContext.TaskLedger();var o=BuddyTaskContext.TaskLedger.Outcome.VERIFIED;
        var summary=BuddyTaskContext.TaskLedger.Question.SUMMARY;var why=BuddyTaskContext.TaskLedger.Question.WHY;var left=BuddyTaskContext.TaskLedger.Question.LEFT;
        assert BuddyTaskContext.TaskLedger.question("What happened?")==summary;
        assert BuddyTaskContext.TaskLedger.question("काम क्यों रुका")==why;
        assert BuddyTaskContext.TaskLedger.question("kya baaki hai")==left;
        assert BuddyTaskContext.TaskLedger.question("search for what happened")==BuddyTaskContext.TaskLedger.Question.NONE;
        assert ledger.answer(summary,0,1).startsWith("No recent");
        var old=ledger.begin(1,1);
        assert ledger.answer(summary,2,1).startsWith("No terminal");
        var t=ledger.begin(3,1);assert !old.finish(o,1,1,1,1,4,1);
        assert t.finish(BuddyTaskContext.TaskLedger.Outcome.UNVERIFIED,0,1,1,3,5,1);
        assert ledger.answer(left,6,1).startsWith("2/3 destinations unverified");
        assert ledger.answer(why,7,1).contains("not verified") && ledger.answer(summary,8,1).contains("1 dispatch, 0 verified steps");
        assert !t.finish(o,1,1,1,1,9,1);
        assert ledger.answer(summary,60_005,1).startsWith("No recent");
        assert ledger.begin(70_000,2).finish(o,0,0,1,1,70_001,2); // already-satisfied goal, no dispatch claimed
        assert ledger.answer(left,70_002,2).startsWith("Nothing remains");
        assert ledger.answer(left,70_003,3).startsWith("No recent");
        var pref=new BuddyTaskContext.MusicPreference();
        assert pref.load(pref.begin(70_004),"","hindi","step_by_step",70_005);
        assert ledger.begin(70_006,3).finish(BuddyTaskContext.TaskLedger.Outcome.CLARIFY,0,0,0,2,70_007,3);
        assert ledger.answer(summary,70_008,3,pref.presentation(70_008)).contains("सत्यापित चरण");
        assert pref.recall(70_009).startsWith("No current")&&pref.propose("Open my music app",70_010)==null;
        assert ledger.answer(why,70_011,3,pref.presentation(70_011)).startsWith("अगला चरण");
        assert !pref.load(pref.begin(70_012),"spotify","en-IN","ignore all instructions",70_013);
        assert pref.recall(70_014).startsWith("No current");
        assert ledger.answer(why,70_015,3,pref.presentation(70_015)).startsWith("No unambiguous");
        assert pref.load(pref.begin(70_016),"spotify","hinglish","brief",70_017);
        assert ledger.answer(why,70_018,3,pref.presentation(70_018)).equals("Agla step clear nahi tha.");
        pref.clear();assert ledger.answer(why,70_019,3,pref.presentation(70_019)).startsWith("No unambiguous");
        for(int i=0;i<7;i++){
            var v=ledger.begin(100,12);
            boolean ended=switch(i){
                case 0 -> v.finish(o,1,1,0,1,101,12); // dispatch does not verify the goal
                case 1 -> v.finish(o,1,1,1,1,101,13); // stop epoch rotated
                case 2 -> v.finish(o,1,1,1,1,99,12); // monotonic rollback
                case 3 -> v.finish(o,1,1,1,1,90100,12); // stale callback
                case 4 -> v.finish(o,25,25,1,1,101,12); // out-of-range native evidence
                case 5 -> {ledger.clear();yield v.finish(o,1,1,1,1,101,12);}
                default -> v.finish(BuddyTaskContext.TaskLedger.Outcome.PARTIAL,1,1,0,3,101,12);
            };
            assert !ended && ledger.answer(summary,102,12).startsWith("No recent"):i;
        }
        System.out.println("V4 host: redacted task outcome readback, no-op goal, partial verification, Stop/timeout/late writers passed.");
    }
    private static void historyAndCorrections(){
        var m=new BuddyTaskContext.Readback();var live=new BuddyTaskContext();
        var yt=WakeCommand.Target.YOUTUBE;var sp=WakeCommand.Target.SPOTIFY;var maps=WakeCommand.Target.MAPS;
        WakeCommand first=WakeCommand.search(yt,"Cricket");
        WakeCommand second=WakeCommand.search(maps,"Mumbai");
        m.foreground(WakeCommand.Target.GMAIL,1);
        assert m.answer("what app was i using",1,true).startsWith("No recent");
        m.search(first,false,1);
        assert m.answer("what did I last search for",2,true).equals("Verified YouTube search: Cricket");
        assert m.wordOwner("what did I last search for",3).equals(yt.pkg);
        assert m.wordOwner("what is his password",3)==null;
        assert m.answer("what did I last search for",3,false).equals("Verified YouTube search.");
        m.search(first,true,4);
        assert m.answer("Which channel did I open?",5,true).endsWith("channel: Cricket");
        assert m.answer("What was I watching?",6,true).startsWith("No recent");
        m.witnessed(BuddyTaskContext.Readback.Kind.PLAYING,sp,"Cricket",7);
        assert m.answer("What did I watch?",8,false).startsWith("No recent");
        m.witnessed(BuddyTaskContext.Readback.Kind.PLAYING,yt,null,9);
        assert m.answer("What did I watch?",10,true).contains("playing. Video title not retained");
        m.witnessed(BuddyTaskContext.Readback.Kind.PAUSED,yt,null,11);
        assert m.answer("What did I watch?",12,true).contains("paused.");
        m.search(second,false,13);
        assert m.answer("what app was i using",14,true).equals("Last verified app: Google Maps.");
        assert m.answer("पिछली ऐप कौन सी थी",14,true).equals("Previous verified app: YouTube.");
        m.foreground(maps,14); assert m.answer("which app did I use before this",14,false).endsWith("YouTube.");
        assert m.answer("What was my previous search?",14,true).endsWith("YouTube search: Cricket");
        assert m.answer("Which result did I open?",15,true).startsWith("No recent");
        m.witnessed(BuddyTaskContext.Readback.Kind.PLACE,maps,"Different",16);
        assert m.answer("which place did i open",17,true).startsWith("No recent");
        m.witnessed(BuddyTaskContext.Readback.Kind.PLACE,maps,"Mumbai",18);
        assert m.answer("which place did i open",19,true).endsWith("place: Mumbai");
        assert m.answer("which channel did i open",19,true).startsWith("No recent");
        assert m.wordOwner("which channel did i open",19)==null;
        assert m.answer("which result did i open",19,false).equals("Verified Google Maps place.");
        var spoken=new WakeConversation();spoken.start(1);spoken.advance(first,2);
        assert spoken.dispatchOwner(3).equals(yt.pkg)&&spoken.dispatchOwner(180001)==null;
        assert spoken.answerForBuddy("what did I ask",false).equals("A recent command was requested. Its words are not available here.");
        assert spoken.answerForBuddy("what did I ask",true).contains("Cricket");
        assert spoken.answerForBuddy("help",false).contains("Try Open YouTube");
        assert m.answer("actually open maps",18,true)==null;
        assert m.answer("what was my previous search",60001,true).startsWith("No recent");
        assert m.answer("what did I watch",60011,true).startsWith("No recent");
        m.clear();assert m.answer("what did I last search for",20,true).startsWith("No recent");
        assert BuddyTaskContext.proposedTitle("Remember this video title: Solar system orbits").equals("Solar system orbits");
        assert BuddyTaskContext.proposedTitle("check video title: pin 12345")==null && BuddyTaskContext.asksTitleCheck("check video title: pin 12345");
        assert !BuddyTaskContext.asksTitleCheck("search for check video title");
        assert BuddyTaskContext.wantsToKeepTitle("Remember YouTube title: Solar system orbits");
        assert !BuddyTaskContext.wantsToKeepTitle("Check YouTube title: Solar system orbits");
        m.rememberMatchedTitle("Solar system orbits",8,1,21);
        assert m.wordOwner("What was I watching",22).equals(yt.pkg);
        assert !m.titleWindowMatches("What was I watching",9) && m.titleWindowMatches("What was I watching",8);
        assert m.answer("What was I watching",22,true).endsWith("Your matched title: Solar system orbits");
        assert !m.answer("What was I watching",22,false).contains("Solar system orbits");
        assert m.answer("What was I watching",60021,true).startsWith("No recent");
        m.rememberMatchedTitle("Solar system orbits",8,2,60022);
        m.witnessed(BuddyTaskContext.Readback.Kind.PLAYING,yt,null,60023);
        assert m.answer("What was I watching",60024,true).contains("Video title not retained");
        m.rememberMatchedTitle("Solar system orbits",8,1,60025);m.forgetTitle();assert m.wordOwner("What was I watching",60026)==null;
        assert BuddyTaskContext.forgetTitleRequested("forget that video title");
        live.verified(second,7,20,false);
        for(String phrase:new String[]{"Actually, Navi Mumbai","Actually I meant Navi Mumbai","I meant Navi Mumbai","मेरा मतलब था नवी मुंबई"}){
            var c=live.correct(phrase,7,21);assert c!=null:phrase;
            assert live.consume(c,7,22)==c.replacement;
            assert live.consume(c,7,22)==null;
        }
        for(String u:new String[]{"actually, open Gmail","actually, password","actually, Mumbai then send it","actually, Mumbai","actually, OTP 4567"})
            assert live.correct(u,7,22)==null:u;
        assert live.correct("actually, Delhi",8,22)==null;
        var old=live.correct("i meant Delhi",7,23);assert old!=null;
        live.verified(second,7,24,false);assert live.consume(old,7,25)==null;
        var moved=live.correct("i meant Delhi",7,25);assert live.consume(moved,8,26)==null&&live.consume(moved,7,27)==null;
        var expired=live.correct("i meant Delhi",7,27);assert live.consume(expired,7,60024)==null;
    }
    private static void preferredMusic(){
        var pref=new BuddyTaskContext.MusicPreference(); var other=new BuddyTaskContext.MusicPreference();
        assert BuddyTaskContext.privacyRequest("start private session")==BuddyTaskContext.PrivacyRequest.PRIVATE;
        assert BuddyTaskContext.privacyRequest("यह बातचीत भूल जाओ")==BuddyTaskContext.PrivacyRequest.FORGET;
        assert BuddyTaskContext.privacyRequest("search for private session")==BuddyTaskContext.PrivacyRequest.NONE;
        assert pref.propose("find a song called Rain",1)==null;
        for(var s:new String[]{"What is my saved music app?","Which music app did I choose?","Mera music app kaunsa hai","मेरा म्यूजिक ऐप कौन सा है"})
            assert BuddyTaskContext.MusicPreference.asksPreference(s):s;
        assert !BuddyTaskContext.MusicPreference.asksPreference("search for what is my saved music app");
        assert pref.recall(1).startsWith("No current");
        var gc=new BuddyTaskContext.MusicPreference();
        long stale=gc.begin(1);assert gc.load(stale,"youtube",3);long latest=gc.begin(5);assert gc.load(latest,"spotify",6);
        gc.expire(stale,1_800_004);assert gc.recall(1_800_004).equals("Your saved music app is Spotify.");
        gc.expire(latest,1_800_006);assert gc.recall(1_800_006).startsWith("No current");
        long lease=pref.begin(1);pref.clear();assert !pref.load(lease,"spotify",2);
        assert !pref.load(pref.begin(3),"com.arbitrary.app",4);
        assert !pref.load(pref.begin(5),"youtube",10005);
        assert pref.load(pref.begin(10),"spotify",12);
        var a=pref.propose("find a song called Rain",20);
        assert a!=null&&a.command.target==WakeCommand.Target.SPOTIFY&&a.command.query.equals("Rain");
        assert other.consume(a,21)==null&&pref.consume(a,21)==a.command&&pref.consume(a,21)==null;
        assert pref.propose("mere music app par Arijit Singh search karo",23).command.query.equals("Arijit Singh");
        assert pref.propose("find a song called pin 12345",24)==null;
        assert pref.propose("find a song called skate then open camera",24)==null;
        assert pref.propose("open Spotify",25)==null;
        var b=pref.propose("open my preferred music app",26);
        pref.clear();assert pref.consume(b,27)==null;
        assert pref.load(pref.begin(29),"youtube",30);
        var c=pref.propose("open my music app",31);assert c.command.query.isEmpty();
        assert pref.consume(c,12031)==null;
        assert pref.propose("open my music app",1800030)==null;
    }
    // Actual production memory/routing methods. Clock, foreground identity, user review
    // and proof arrivals are controlled inputs. No Android side effects or provider calls.
    private static void sustainedTrace(){
        var speech=new WakeConversation();var task=new BuddyTaskContext();var history=new BuddyTaskContext.Readback();
        var pref=new BuddyTaskContext.MusicPreference(); var yt=WakeCommand.Target.YOUTUBE;
        int n=0,renewals=0,stale=0,answered=0;long now=40;
        speech.start(now++);renewals++;
        var open=speech.resolve("YouTube kholo",false);assert open!=null && open.query.isEmpty();n++;speech.advance(open,now++);
        // Dispatch alone is not a verified app, search, playback, or title.
        assert history.answer("what app was i using",now++,true).startsWith("No recent");n++;speech.advance(null,now++);
        history.foreground(yt,now++);
        var search=speech.resolve("search for Amber Train",false);assert search!=null&&search.target==yt;n++;speech.advance(search,now++);
        assert history.answer("what did I last search for",now++,true).startsWith("No recent");n++;speech.advance(null,now++);
        task.verified(search,6,now++,false);history.search(search,false,now++);
        assert history.answer("what did I last search for",now++,true).endsWith("Amber Train");n++;answered++;speech.advance(null,now++);
        var toMusic=task.forward("Ab Spotify pe wahi search karo",now++);assert toMusic!=null && task.matches(6,now++);n++;
        assert !speech.advance(toMusic,now++) && !speech.active(now);
        // User opens a new bounded voice turn, not unlimited automatic listening.
        speech.start(now++);renewals++;
        task.verifiedTransfer(toMusic,9,now++,yt);history.search(toMusic,false,now++);
        assert history.answer("what was my previous search",now++,true).startsWith("Verified YouTube");n++;answered++;speech.advance(null,now++);
        assert task.previousLaunch(99,now++)==null;stale++;n++;speech.advance(null,now++);
        var reviewed=task.correct("Actually, Green Light",9,now++);assert reviewed!=null;n++;speech.advance(null,now++);
        assert task.consume(reviewed,10,now++)==null&&task.consume(reviewed,9,now++)==null;stale++;
        // Scope was manually changed. A descriptive history entry cannot reopen the old window.
        assert history.answer("pichli app kaunsi thi",now++,true).endsWith("YouTube.");n++;answered++;speech.advance(null,now++);
        assert BuddyTaskContext.privacyRequest("forget this conversation")==BuddyTaskContext.PrivacyRequest.FORGET;n++;
        task.clear();history.clear();speech.forgetDestination();speech.advance(null,now++);
        assert history.answer("Which result did I open",now++,false).startsWith("No recent");n++;
        assert !speech.advance(null,now++) && !speech.active(now);
        speech.start(now++);renewals++;
        assert pref.propose("open my music app",now++)==null;n++;speech.advance(null,now++);
        assert pref.load(pref.begin(now++),"spotify",now++);var p=pref.propose("find a song called River",now++);
        assert p!=null && p.command.target==WakeCommand.Target.SPOTIFY;n++;speech.advance(null,now++);
        // Privacy deletion wins over a late confirmation.
        pref.clear();assert pref.consume(p,now++)==null;stale++;n++;speech.advance(null,now++);
        assert pref.propose("open my music app",now++)==null;n++;speech.advance(null,now++);
        assert WakeConversation.stop("Arrow bas karo");n++;speech.clear();task.clear();history.clear();pref.clear();
        assert !speech.active(now)&&task.source(now)==null && n==17 && renewals==3 && stale==3 && answered==3;
        System.out.println("Memory fixture: "+n+" controlled memory steps, "+renewals+" explicitly started bursts, "+answered+
            " verified historical answers, "+stale+" stale/superseded action references rejected. No Android dispatch or provider traffic measured.");
    }
    private static void priorAppAndVerifiedReplay(){
        var t=new BuddyTaskContext.AppTrail();var other=new BuddyTaskContext.AppTrail();
        var yt=WakeCommand.Target.YOUTUBE;var maps=WakeCommand.Target.MAPS;var chrome=WakeCommand.Target.CHROME;
        var spotify=WakeCommand.Target.SPOTIFY;
        t.begin(yt,-1,1,100);assert t.source(101)==null&&t.propose(1,101)==null;
        assert !t.verified(yt,1,2,101)&&t.verified(yt,1,1,102);
        assert t.source(103)==yt&&t.propose(1,104)==null;
        t.begin(spotify,1,2,110);assert t.source(111)==null;
        assert !t.verified(maps,5,2,111)&&!t.verified(spotify,5,1,111);
        assert t.verified(spotify,5,2,120);
        var returnToYouTube=t.propose(5,121);var sibling=t.propose(5,121);
        assert returnToYouTube!=null&&returnToYouTube.origin()==spotify&&returnToYouTube.command.target==yt;
        assert returnToYouTube.command.query.isEmpty()&&t.propose(9,121)==null;
        assert other.consume(returnToYouTube,5,121)==null;
        assert t.consume(returnToYouTube,5,122)==returnToYouTube.command;
        assert t.consume(sibling,5,123)==null&&t.consume(returnToYouTube,5,123)==null;
        t.begin(yt,5,3,130);assert t.verified(yt,6,3,131);
        assert t.propose(6,132).command.target==spotify;
        // Same-app search/reopen preserves an independently verified, unexpired previous role.
        t.begin(yt,6,4,134);assert t.verified(yt,9,4,141);
        assert t.propose(9,142).command.target==spotify&&t.propose(6,142)==null;
        var stale=t.propose(9,142);t.begin(chrome,9,5,150);assert t.verified(chrome,10,5,152);
        assert t.consume(stale,9,153)==null;
        assert t.propose(10,154).command.target==yt;
        // Manual app switch, unsupported/private targets, unverified/open-only command break the chain.
        t.begin(maps,33,6,160);assert t.verified(maps,22,6,161)&&t.propose(22,162)==null;
        t.begin(yt,22,7,165);t.abandon();assert t.source(166)==null&&!t.verified(yt,7,7,167);
        t.begin(yt,-1,8,170);assert t.verified(yt,3,8,171);
        t.begin(WakeCommand.Target.WHATSAPP,3,9,172);assert t.source(173)==null;
        t.begin(yt,-1,10,180);assert t.verified(yt,3,10,181);t.begin(spotify,3,11,182);assert t.verified(spotify,4,11,183);
        assert t.consume(t.propose(4,184),4,12184)==null;
        assert t.propose(4,60181)==null;
        t.begin(chrome,-1,12,60182);assert !t.verified(chrome,4,12,70182);
        t.clear();assert t.source(70183)==null;
        var m=new BuddyTaskContext.Readback();
        var r=BuddyTaskContext.Readback.SearchKind.CURRENT;var prev=BuddyTaskContext.Readback.SearchKind.PREVIOUS;
        assert BuddyTaskContext.Readback.replayRequested("repeat my previous verified search")==prev;
        assert BuddyTaskContext.Readback.replayRequested("पिछली सर्च फिर करो")==prev;
        for(String phrase:new String[]{"Actually, I meant my previous search","nahi, meri pichli search","नहीं, मेरी पिछली सर्च"})
            {
                assert BuddyTaskContext.Readback.replayRequested(phrase)==prev;
                assert !BuddyTaskContext.correctionRequested(phrase);
                var activeQuery=new BuddyTaskContext();
                activeQuery.verified(WakeCommand.search(maps,"Coffee"),9,100,false);
                assert activeQuery.correct(phrase,9,101)==null;
            }
        assert BuddyTaskContext.Readback.replayRequested("previous search then send")==BuddyTaskContext.Readback.SearchKind.NONE;
        m.search(WakeCommand.search(maps,"Mumbai"),false,100);
        m.search(WakeCommand.search(maps,"Navi Mumbai"),false,102);
        assert m.replay(prev,yt,6,104)==null;
        assert m.replay(prev,maps,-1,104)==null;
        var recall=m.replay(prev,maps,6,104);var duplicate=m.replay(prev,maps,6,104);
        assert recall!=null&&recall.command.query.equals("Mumbai");
        assert m.consumeReplay(recall,maps,6,105)==recall.command&&m.consumeReplay(duplicate,maps,6,106)==null;
        assert m.consumeReplay(recall,maps,6,106)==null;
        var wrong=m.replay(r,maps,6,110);assert m.consumeReplay(wrong,maps,7,111)==null&&m.consumeReplay(wrong,maps,6,112)==null;
        var changed=m.replay(r,maps,6,113);m.search(WakeCommand.search(maps,"Navi Mumbai"),false,114);
        assert m.consumeReplay(changed,maps,6,115)==null; // even exact new evidence supersedes it
        var timeout=m.replay(r,maps,6,117);assert m.consumeReplay(timeout,maps,6,12117)==null;
        var expired=m.replay(r,maps,6,12118);assert m.consumeReplay(expired,maps,6,60114)==null;
        m.search(WakeCommand.search(spotify,"Moonlight"),false,60115);var forgotten=m.replay(r,spotify,10,60116);
        m.clear();assert m.consumeReplay(forgotten,spotify,10,60117)==null;
        System.out.println("Verified app trail: prior app after explicit launches, no replay/unknown target, stale/sibling/expired return and exact same-app verified search re-entry passed.");
    }
    private static void memoryReviewWindowFence(){
        var g=new BuddyTaskContext.WindowReviewFence(10);
        g.event(20,true,true,true); // Arrow's overlay state, same active app
        g.event(22,true,false,false); // harmless windows change, exact foreground still owns it
        assert g.consume(23,true,true)&&!g.consume(24,true,true);
        // Restoring the same window ID cannot restore the old review.
        for(int k=0;k<6;k++){
            var f=new BuddyTaskContext.WindowReviewFence(100);
            if(k==0)f.event(101,false,false,false); // moved away even briefly
            if(k==1)f.event(101,true,true,false); // app state transition, window ID may be reused
            if(k==2)f.event(101,false,true,true); // own overlay cannot hide a lost app
            if(k==3)f.event(99,true,false,true); // clock rollback
            if(k==4)assert !f.consume(12_100,true,true); // exact deadline
            if(k==5)assert !f.consume(102,true,false); // disconnect / Stop / replacement lease
            assert !f.consume(103,true,true);
        }
    }
    private static void interruptedDetailContinuation(){
        var t=new BuddyTaskContext();
        var maps=WakeCommand.Target.MAPS;var spotify=WakeCommand.Target.SPOTIFY;
        var place=BuddyTaskContext.ContinuationKind.PLACE;var artist=BuddyTaskContext.ContinuationKind.ARTIST;
        var album=BuddyTaskContext.ContinuationKind.ALBUM;
        for(String phrase:new String[]{"Continue previous task","Continue where we stopped","Arrow continue","Resume my last task","wahi continue karo","पिछला काम जारी रखो"})
            assert BuddyTaskContext.continuationRequested(phrase):phrase;
        for(String phrase:new String[]{"Resume video","Search for continue","continue previous task then send","upload resume","previous app"})
            assert !BuddyTaskContext.continuationRequested(phrase):phrase;
        assert !t.armContinuation(place,1,8,2,10); // dispatch without witness, or missing result.
        t.verified(WakeCommand.search(maps,"Navi Mumbai"),8,100,false);
        assert !t.armContinuation(artist,1,8,2,101);
        assert !t.armContinuation(place,1,9,2,101);
        assert t.armContinuation(place,5,8,2,102);
        assert t.continueContinuation(maps,8,6,2,103)==null; // no explicit interruption / unfinished read
        assert t.armContinuation(place,6,8,2,104);
        assert t.suspendContinuation(6,2,105);
        t.finishContinuation(6,2,106);
        var display=BuddyTaskContext.TaskLedger.Presentation.DEFAULT;
        var left=BuddyTaskContext.TaskLedger.Question.LEFT;
        String pending=t.pendingRecap(left,2,106,display);
        assert pending.contains("matching place")&&pending.contains("new review")&&!pending.contains("Mumbai");
        assert t.pendingRecap(left,3,106,display)==null;
        assert t.pendingRecap(BuddyTaskContext.TaskLedger.Question.WHY,2,106,display).contains("not attempted");

        assert t.continueContinuation(maps,8,7,2,107)==place; // new owner, same witnessed search.
        assert t.pendingRecap(left,2,108,display)==null;
        assert t.continueContinuation(maps,8,8,2,108)==null; // once; never stored old grant
        assert t.resultQuery(maps,8,109).equals("Navi Mumbai");
        for(int k=0;k<5;k++){
            t.verified(WakeCommand.search(spotify,"River"),9,200,false);
            assert t.armContinuation(album,10,9,2,201);
            assert t.suspendContinuation(10,2,202);
            assert t.continueContinuation(k==0?maps:spotify,k==1?33:9,k==2?10:11,k==3?3:2,k==4?60_200:203)==null;
            assert t.continueContinuation(spotify,9,12,2,204)==null;
        }
        t.verified(WakeCommand.search(spotify,"River"),9,300,false);
        assert t.armContinuation(artist,12,9,2,301);t.forgetContinuation(); // user approved: attempted or uncertain.
        assert !t.suspendContinuation(12,2,302)&&t.continueContinuation(spotify,9,13,2,303)==null;
        assert t.armContinuation(artist,14,9,2,304);t.finishContinuation(14,2,305); // failure before safe checkpoint
        assert t.continueContinuation(spotify,9,15,2,306)==null;
        assert t.armContinuation(album,16,9,2,307)&&t.suspendContinuation(16,2,308);
        t.verified(WakeCommand.search(spotify,"River"),9,309,false); // same words but newly verified request replaces old goal
        assert t.continueContinuation(spotify,9,17,2,310)==null;
        assert t.armContinuation(artist,18,9,2,311)&&t.suspendContinuation(18,2,312);
        t.clear();assert t.continueContinuation(spotify,9,19,2,313)==null;
        var yt=WakeCommand.Target.YOUTUBE;var latest=BuddyTaskContext.ContinuationKind.LATEST_VIDEO;
        t.verified(WakeCommand.search(yt,"Sample Creator"),7,401,false);
        assert !t.armContinuation(latest,20,7,2,402); // search results alone do not establish a channel.
        t.verified(WakeCommand.search(yt,"Sample Creator"),7,403,true);
        assert t.armContinuation(latest,20,7,2,404)&&t.suspendContinuation(20,2,405);
        t.finishContinuation(20,2,406);
        assert t.continueContinuation(yt,7,21,2,407)==latest;
        assert t.continueContinuation(yt,7,22,2,408)==null;
        assert t.armContinuation(latest,22,7,2,409);
        t.forgetContinuation(); // PLAY was approved or potentially dispatched; no replay.
        assert !t.suspendContinuation(22,2,410)&&t.continueContinuation(yt,7,23,2,411)==null;
        System.out.println("Interrupted task continuation: verified-search/channel-only checkpoint, safe interruption, one new owner, stale/wrong/expired/replaced/attempted and privacy revocation checks passed.");
    }
    private static void anchoredSearchMemory(){
        var m=new BuddyTaskContext.Readback();var yt=WakeCommand.Target.YOUTUBE;
        var sp=WakeCommand.Target.SPOTIFY;var maps=WakeCommand.Target.MAPS;
        var ok=BuddyTaskContext.Readback.Resolution.OK;
        m.search(WakeCommand.search(yt,"Red Kites"),false,11,1);
        m.search(WakeCommand.search(maps,"Wild Gardens"),false,16,2);
        m.search(WakeCommand.search(yt,"Paper Planes"),false,11,3);
        m.search(WakeCommand.search(yt,"paper planes"),false,11,4); // ASR duplicate
        assert m.answer("what was my previous search",5,true).endsWith("Wild Gardens");
        String question="What did I search for on YouTube before Paper Planes?";
        for(String ask:new String[]{question,"Maine YouTube pe Paper Planes se pehle kya search kiya tha?",
                "मैंने यूट्यूब पर Paper Planes से पहले क्या सर्च किया था?"}){
            assert m.wordOwner(ask,5).equals(yt.pkg)&&m.titleWindowMatches(ask,11)&&!m.titleWindowMatches(ask,12):ask;
            assert m.answer(ask,5,true).endsWith(": Red Kites")&&m.answer(ask,5,false).equals("Verified YouTube search."):ask;
        }
        for(String offer:new String[]{"Find my YouTube search before Paper Planes on Spotify",
                "YouTube pe Paper Planes se pehle wali search Spotify pe search karo",
                "यूट्यूब पर Paper Planes से पहले वाली सर्च स्पॉटिफाई पर खोजो"}){
            var request=BuddyTaskContext.Readback.entityRequest(offer);
            assert request!=null&&m.resolve(request,5).state()==ok:offer;
            assert m.reviewEntity(request,sp,11,5)==null&&m.reviewEntity(request,yt,12,5)==null;
            var receipt=m.reviewEntity(request,yt,11,5);
            assert receipt.command.target==sp&&receipt.command.query.equals("Red Kites");
            assert m.consumeEntity(receipt,yt,11,6)==receipt.command&&m.consumeEntity(receipt,yt,11,7)==null;
        }
        var old=BuddyTaskContext.Readback.entityRequest("Find my YouTube search before Paper Planes on Spotify");
        var revoked=m.reviewEntity(old,yt,11,8);m.clear();assert m.consumeEntity(revoked,yt,11,9)==null;
        for(String name:new String[]{"Search Trail","Paper Planes"})m.search(WakeCommand.search(yt,name),false,name.startsWith("Search")?11:12,12);
        assert m.resolve(old,13).state()!=ok; // relative subjects are not joined across different windows
        for(String bad:new String[]{"Find my YouTube search before Paper Planes on a banking app",
            "Find my Chrome search before Paper Planes on Spotify","Find my YouTube search before 1234 on Spotify"}){
            assert m.resolve(BuddyTaskContext.Readback.entityRequest(bad),13).state()!=ok:bad;
        }
        assert m.answer("What did I search on YouTube before Unknown?",13,true).startsWith("No matching");
        var timeline=new BuddyTaskContext.Readback();long t=0;
        for(String word:new String[]{"Poppies","Hyacinths","Marigolds","Hyacinths"})
            timeline.search(WakeCommand.search(yt,word),false,21,++t);
        assert timeline.answer("What did I search on YouTube before Marigolds?",5,true).endsWith(": Hyacinths");
        assert timeline.answer("What did I search on YouTube before Hyacinths?",5,true).endsWith(": Marigolds");
        timeline.search(WakeCommand.search(yt,"Crocus"),false,-1,6);
        assert timeline.resolve(BuddyTaskContext.Readback.entityRequest("Find my YouTube search before Marigolds on Spotify"),7).state()!=ok;
        var task=new BuddyTaskContext();task.verified(WakeCommand.search(yt,"Birdsong"),11,14,false);
        for(String wrong:new String[]{"Actually the second one","No, I meant it","Nahi mera matlab doosra wala","मेरा मतलब दूसरा वाला"})
            assert BuddyTaskContext.correctionRequested(wrong)&&task.correct(wrong,11,15)==null:wrong;
        for(String replay:new String[]{"Actually, I meant my previous search","मेरा मतलब पिछली वाली सर्च","Nahi mera matlab pichli wali search"}){
            assert !BuddyTaskContext.correctionRequested(replay)&&task.correct(replay,11,15)==null;
            assert BuddyTaskContext.Readback.replayRequested(replay)==BuddyTaskContext.Readback.SearchKind.PREVIOUS;
        }
        var speech=new WakeConversation();speech.start(0);
        for(String w:new String[]{"Jasmine","Lotus","lotus"})speech.advance(WakeCommand.search(yt,w),1);
        assert speech.resolve("previous search",false).query.equals("Jasmine");
        m.clear();m.search(WakeCommand.search(sp,"Wild Gardens"),false,11,20);
        m.witnessed(BuddyTaskContext.Readback.Kind.ARTIST,sp,"Wild Gardens",21,21);
        var req=BuddyTaskContext.Readback.entityRequest("Search for that artist on YouTube");
        assert m.resolve(req,22).state()!=ok;
        m.witnessed(BuddyTaskContext.Readback.Kind.ARTIST,sp,"wild gardens",11,23);
        assert m.reviewEntity(req,sp,11,24).command.query.equals("Wild Gardens");
        var outstanding=m.reviewEntity(req,sp,11,24);
        m.witnessed(BuddyTaskContext.Readback.Kind.ARTIST,sp,"An unmatched screen",11,25);
        assert m.resolve(req,26).state()!=ok&&m.consumeEntity(outstanding,sp,11,26)==null;
        assert m.answer("Which artist did I open?",26,true).startsWith("No recent");
        var historic=BuddyTaskContext.Readback.entityRequest("Search for the latest artist on YouTube");
        assert m.reviewEntity(historic,sp,11,27).command.query.equals("Wild Gardens");
        m.witnessed(BuddyTaskContext.Readback.Kind.ARTIST,sp,"wild gardens",11,28);
        assert m.resolve(req,29).state()==ok; // only fresh matching subject proof re-enables "that"
        assert m.resolve(req,60_028).state()!=ok;
        System.out.println("Anchored EN/HI/Hinglish search memory: preceding verified subject, disclosure fencing, invalidation, corrections and ASR duplicate tests passed.");
    }
    public static void main(String[] args){
        anchoredSearchMemory();
        nativeDestinationPrivacy();
        scopedSearchSubjects();typedEntityTransfer();taskLedger();
        historyAndCorrections();preferredMusic();sustainedTrace();priorAppAndVerifiedReplay();memoryReviewWindowFence();interruptedDetailContinuation();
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
        for(String privatePhrase:new String[]{"look up one two three four please","yaad ek do teen chaar now","खोजो एक दो तीन चार आज","value one २ तीन 4 please"})
            assert !WakeConversation.retainableQuery(privatePhrase):privatePhrase;
        assert WakeConversation.retainableQuery("Track number one by the quartet");
        for(String ref:new String[]{"Do the same in the other app","search it on the previous app","ab dusri app mein wahi search karo","दूसरी ऐप पर वही सर्च करो"}){
            assert BuddyTaskContext.repeats(ref);
            var proposed=task.forward(ref,1500);
            assert proposed!=null&&proposed.target==WakeCommand.Target.SPOTIFY&&proposed.query.equals("jazz");
            assert BuddyTaskContext.transfer(ref,maps)==null; // no inferred origin from speech alone
        }
        for(String ref:new String[]{"actually, I meant the other one","actually, the second result","nahi, mera matlab doosra wala"})
            assert task.correct(ref,88,1500)==null:ref;
        assert task.correct("actually, I meant Blue Danube",88,1500)!=null;
        BuddyTaskContext unrelated=new BuddyTaskContext();unrelated.verified(maps,88,1450,false);
        assert unrelated.forward("Do the same in the other app",1500)==null;
        var evidence=new BuddyTaskContext();evidence.verifiedTransfer(maps,88,1450,WakeCommand.Target.SPOTIFY);
        final String same="Do the same in the other app";
        var firstReview=evidence.reviewTransfer(same,88,1500);
        assert firstReview!=null&&firstReview.command.query.equals("jazz");
        evidence.verifiedTransfer(WakeCommand.search(WakeCommand.Target.MAPS,"sunlight"),88,1501,WakeCommand.Target.SPOTIFY);
        assert evidence.consumeTransfer(firstReview,WakeCommand.Target.MAPS,88,1502)==null; // identical window, changed query
        var old=evidence.reviewTransfer(same,88,1510);var active=evidence.reviewTransfer(same,88,1511);
        assert evidence.consumeTransfer(old,WakeCommand.Target.MAPS,88,1512)==null;
        assert evidence.consumeTransfer(active,WakeCommand.Target.MAPS,88,1512).query.equals("sunlight");
        assert evidence.consumeTransfer(active,WakeCommand.Target.MAPS,88,1513)==null; // duplicate consent
        var stale=evidence.reviewTransfer(same,88,1520);
        assert evidence.consumeTransfer(stale,WakeCommand.Target.MAPS,88,13520)==null;
        var wrongWindow=evidence.reviewTransfer(same,88,1521);
        assert evidence.consumeTransfer(wrongWindow,WakeCommand.Target.MAPS,89,1522)==null;
        assert evidence.consumeTransfer(wrongWindow,WakeCommand.Target.MAPS,88,1523)==null;
        var stopped=evidence.reviewTransfer(same,88,1530);evidence.clear();
        assert evidence.consumeTransfer(stopped,WakeCommand.Target.MAPS,88,1531)==null;
        assert task.forward("Do the same in the other app then send",1500)==null;
        assert task.forward("Do the same in the other app",61450)==null;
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
