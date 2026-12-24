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
        System.out.println("Voice session mock, interruptions, consent, timeout and recovery passed");
    }
}
