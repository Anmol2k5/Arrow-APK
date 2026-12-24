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
        assert BuddyAccess.check(false,false,false,true)==BuddyAccess.PERMISSION;
        assert BuddyAccess.check(true,false,false,false)==BuddyAccess.NOTIFICATIONS;
        assert BuddyAccess.check(true,true,false,true)==BuddyAccess.CHANNEL;
        assert BuddyAccess.check(true,true,true,true)==BuddyAccess.MUTED;
        assert BuddyAccess.check(true,true,true,false)==BuddyAccess.READY;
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
        assert session.update(session.id, second, BuddySession.State.AWAITING_CONFIRMATION);
        session.confirm(true);
        session.confirm(true);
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
        assert BuddySession.cancelWord("Cancel karo!") && BuddySession.cancelWord("रद्द करो");
        assert !BuddySession.cancelWord("search for cancel");
        assert BuddySession.timeout(-1)==12000 && BuddySession.timeout(20)==20000;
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
