package dev.arrow.apk;

public final class BuddyTurnLogTest {
    public static void main(String[] args) {
        BuddyTurnLog log=new BuddyTurnLog();
        assert BuddyTurnLog.language("Open the gallery","hi").equals("en");
        assert BuddyTurnLog.language("gallery kholo","en").equals("mix");
        assert BuddyTurnLog.language("गैलरी खोलो","en").equals("hi");
        assert BuddyTurnLog.language(null,"hi").equals("hi");
        assert BuddyTurnLog.language("Kholopedia","en").equals("en");
        for(var outcome:BuddyTurnLog.Outcome.values()){
            for(String language:new String[]{"hi","mix","en"})assert !outcome.say(language).isBlank();
            log.record(outcome,outcome.ordinal()*1000L);
        }
        String recent=log.recent(5000);
        assert recent.startsWith("1s · Task stopped") && recent.lines().count()==4 && !recent.contains("App opened");
        assert log.recent(184000).equals("No recent tasks");
        log.record(BuddyTurnLog.Outcome.SEARCH,300000);
        assert log.recent(100).equals("No recent tasks");
        log.record(BuddyTurnLog.Outcome.OPEN,100);
        log.clear();
        assert log.recent(101).equals("No recent tasks");
        System.out.println("Buddy status language selection, fixed replies, bounded timeline, expiry and erasure passed");
    }
}
