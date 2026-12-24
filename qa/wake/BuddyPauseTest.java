package dev.arrow.apk;

import static dev.arrow.apk.BuddyPause.Decision.*;

public class BuddyPauseTest {
    public static void main(String[] args) {
        for (String text : new String[]{"Pause it","Hey Arrow, pause music!","pause karo","वीडियो रोको","now pause it","ab pause karo","अब वीडियो रोको"})
            assert BuddyPause.requested(WakeCommand.normalize(text));
        for (String bad : new String[]{"play","stop","pause and play","search for pause","pause YouTube","do not pause","ab pause karo aur play karo","now now pause it"})
            assert !BuddyPause.requested(WakeCommand.normalize(bad));
        BuddyPause p = new BuddyPause(100);
        assert p.sample(200,true,false)==WAIT;
        assert p.sample(1200,true,false)==WAIT;
        assert p.sample(1400,true,true)==WAIT;
        assert p.sample(1650,true,true)==SEND;
        assert p.sample(1900,true,false)==WAIT;
        assert p.sample(2150,true,true)==WAIT;
        assert p.sample(2400,true,false)==WAIT;
        assert p.sample(2900,true,false)==QUIET;
        assert p.sample(3000,true,true)==CANCELLED;
        p = new BuddyPause(0);
        assert p.sample(0,true,true)==WAIT && p.sample(1100,false,true)==CANCELLED;
        assert p.sample(1200,true,true)==CANCELLED;
        p = new BuddyPause(0);
        assert p.sample(0,true,false)==WAIT && p.sample(2800,true,false)==NO_MEDIA;
        p = new BuddyPause(0);
        assert p.sample(0,true,true)==WAIT && p.sample(1000,true,true)==SEND;
        assert p.sample(2000,true,true)==WAIT && p.sample(3500,true,true)==UNVERIFIED;
        System.out.println("Media pause: transient focus, cancellation, one-shot key and quiet checks passed.");
    }
}
