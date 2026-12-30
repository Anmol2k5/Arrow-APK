package dev.arrow.apk;

public class BuddySessionTest {
    static class Mock implements BuddySession.Events {
        int commands, cancels, pauses, resumes, approvals;
        String id;
        public void onVoiceCommand(String session, String words) {
            assert id == null || id.equals(session);
            id = session;
            commands++;
        }
        public void onCancel(String session) { cancels++; }
        public void onPause(String session) { pauses++; }
        public void onResume(String session) { resumes++; }
        public void onConfirmation(String session, boolean accepted) { if (accepted) approvals++; }
    }
    public static void main(String[] args) {
        BuddySession receipt=new BuddySession(new BuddySession.Events(){});
        long t=receipt.listen();assert receipt.submit(t,"show next");
        assert receipt.result(receipt.id,t,false);
        assert !receipt.result(receipt.id,t,true); // dispatch cannot be promoted by a late callback
        long t2=receipt.listen();assert t2>t&&receipt.submit(t2,"another task");
        assert !receipt.result(receipt.id,t,true)&&receipt.result(receipt.id,t2,true);
        assert receipt.listen()>t2;
        assert BuddyAccess.check(false,false,false,true)==BuddyAccess.PERMISSION;
        assert BuddyAccess.check(true,false,false,false)==BuddyAccess.NOTIFICATIONS;
        assert BuddyAccess.check(true,true,false,true)==BuddyAccess.CHANNEL;
        assert BuddyAccess.check(true,true,true,true)==BuddyAccess.MUTED;
        assert BuddyAccess.check(true,true,true,false)==BuddyAccess.READY;
        WakeHandoff.InputHold muteHold=new WakeHandoff.InputHold();
        for(BuddyAccess access:BuddyAccess.values()){
            assert access.mayKeepVisibleIdle()==(access==BuddyAccess.READY||access==BuddyAccess.MUTED);
        }
        muteHold.interrupt();
        assert BuddyAccess.check(true,true,true,true).mayKeepVisibleIdle()&&!muteHold.automatic(true);
        assert BuddyAccess.check(true,true,true,false)==BuddyAccess.READY&&!muteHold.automatic(true);
        muteHold.resumeFromControls();assert muteHold.automatic(true);
        assert !BuddyAccess.check(false,true,true,true).mayKeepVisibleIdle();
        Mock agent = new Mock();
        BuddySession session = new BuddySession(agent);
        long first = session.listen();
        assert session.submit(first,"open YouTube");
        assert !session.submit(first,"duplicate");
        assert session.update(session.id, first, BuddySession.State.EXECUTING);
        session.pause();
        assert session.listen() == -1;
        assert !session.update(session.id,first,BuddySession.State.SUCCESS);
        session.resume();
        long second = session.listen();
        assert !session.submit(first,"stale");
        assert session.submit(second,"अब मौसम दिखाओ");
        assert !session.update("wrong", second, BuddySession.State.SUCCESS);
        var review=session.beginReview(session.id,second,100);
        assert review!=null;
        assert session.confirm(review,750);
        assert !session.confirm(review,760);
        session.stop();
        session.stop();
        assert session.listen() == -1 && !session.submit(second,"late");
        assert agent.commands==2 && agent.cancels==2 && agent.pauses==1 && agent.resumes==1 && agent.approvals==1;
        assert !new BuddySession(agent).id.equals(session.id);
        for (int code : new int[]{3,8,11}) {
            assert BuddySession.retry(0,true,false,code)==750;
            assert BuddySession.retry(1,true,false,code)==2000;
            assert BuddySession.retry(2,true,false,code)<0;
            assert BuddySession.retry(0,true,true,code)<0;
            assert BuddySession.retry(0,false,false,code)<0;
        }
        assert BuddySession.retry(0,true,false,9)<0;
        // A backoff budget does not authorize a fresh microphone lease after contention/ready.
        for(int code:new int[]{3,8,9})
            for(int i=0;i<3;i++)assert BuddySession.recognizerRetry(i,true,false,code)<0;
        assert BuddySession.recognizerRetry(0,true,false,11)==750;
        assert BuddySession.recognizerRetry(1,true,false,11)==2000;
        assert BuddySession.recognizerRetry(2,true,false,11)<0;
        assert BuddySession.recognizerRetry(0,false,false,11)<0;
        assert BuddySession.recognizerRetry(0,true,true,11)<0;
        assert BuddySession.cancelWord("Cancel karo!") && BuddySession.cancelWord("रद्द करो");
        assert !BuddySession.cancelWord("search for cancel");
        for(String word:new String[]{"Cancel!","Arrow ruk ja","Arrow bas karo","ऐरो रोक दो","Hey Arrow cancel karo","Arrow, stop!","hey arrow, ruk ja","रुक जा।","bas karo","please stop","Cancel karo!","कैंसल करो","रद्द करो","रोक दो"})
            assert WakeConversation.stop(word);
        for(String words:new String[]{"play ruk ja","search stop signs","pause video","suno mat","Arrow search stop signs","अभी ऐरो रोक दो फिर भेजो","search for cancel","cancel my timer","don't stop","रद्द करने का तरीका समझाओ","search for cancel karo"})
            assert !WakeConversation.stop(words);
        assert BuddySession.timeout(-1)==12000 && BuddySession.timeout(20)==20000;
        // Actual two-turn parser binds only to an explicit public destination and never
        // falls back to YouTube for a Maps/Spotify/Chrome follow-up.
        for(String[] sequence:new String[][]{{"Spotify par search karo","SPOTIFY","Arijit Singh"},
                {"Open Chrome and search","CHROME","Delhi weather"},{"मैप्स पर सर्च करो","MAPS","कॉफी"},
                {"search YouTube","YOUTUBE","electric cars"}}){
            WakeCommand.TopicPrompt prompt=WakeCommand.incompleteSearch(sequence[0],10);
            assert prompt!=null&&prompt.app.name().equals(sequence[1]):sequence[0];
            WakeCommand resolved=prompt.answer(sequence[2],100);
            assert resolved!=null&&resolved.target==prompt.app&&resolved.query.equals(sequence[2]);
            assert prompt.answer("other query",120)==null;
        }
        for(String bad:new String[]{"ruk ja","Open WhatsApp","search YouTube","my OTP 123456","http://example.com","pause the mic"}){
            WakeCommand.TopicPrompt prompt=WakeCommand.incompleteSearch("search Maps",10);
            assert prompt.answer(bad,12)==null:bad;
            assert prompt.answer("coffee",15)==null;
        }
        assert WakeCommand.incompleteSearch("search Maps",10).answer("coffee",35010)==null;
        assert WakeCommand.incompleteSearch("search Maps",10).answer("coffee",9)==null;
        assert WakeCommand.incompleteSearch("search the thing",10)==null;
        // Exercise actual turn and conversation policies across mock app handoffs.
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (int i=0; i<100; i++) {
            Mock next = new Mock();
            BuddySession owner = new BuddySession(next);
            assert ids.add(owner.id);
            WakeConversation conversation = new WakeConversation();
            conversation.start(100);
            long initial = owner.listen();
            WakeSpeechTurn turn = new WakeSpeechTurn(initial);
            assert turn.ready(initial) && turn.end(initial) && turn.result(initial);
            assert owner.submit(initial, "Open YouTube");
            assert conversation.advance(conversation.resolve("Open YouTube", false), 200);
            owner.finishTurn();
            long followUp = owner.listen();
            assert !owner.update(owner.id, initial, BuddySession.State.ERROR);
            assert owner.submit(followUp, "now search for cricket");
            WakeCommand search = conversation.resolve("now search for cricket", false);
            assert search.target == WakeCommand.Target.YOUTUBE && search.query.equals("cricket");
            assert conversation.advance(search, 300);
            conversation.forgetDestination();
            assert conversation.advance(null, 310);
            assert conversation.following();
            assert conversation.resolve("search for football", false) == null;
            assert conversation.answer("last search").equals("No recent search.");
            assert conversation.resolve("Open YouTube", false).target == WakeCommand.Target.YOUTUBE;
            assert !conversation.active(310 + WakeConversation.WINDOW_MS);
            assert !conversation.advance(conversation.resolve("open camera", false), 400);
            assert !conversation.active(401);
            owner.finishTurn();
            long recording = owner.listen();
            owner.stop();
            assert !owner.submit(recording, "late speech") && next.commands==2 && next.cancels==1;
        }
        System.out.println("Voice session mock, interruptions, consent, timeout and recovery passed");
    }
}
