package dev.arrow.apk;

import java.util.ArrayDeque;
import java.util.Locale;
import java.util.regex.Pattern;

/** Only fixed outcomes and monotonic times live here. Never keep a transcript or app label. */
final class BuddyTurnLog {
    enum Outcome {
        OPEN("App opened","The app is open.","ऐप खुल गया है।","App खुल गया है।"),
        SEARCH("Results verified","I found matching results.","मिलते हुए नतीजे मिल गए।","Matching results मिल गए।"),
        ROUTE("Navigation verified","You're at the requested screen.","आप सही स्क्रीन पर हैं।","आप सही screen पर हैं।"),
        SENT("Request sent","I sent the request. Please check the app.","अनुरोध भेजा है। ऐप देख लें।","Request भेजी है। App देख लें।"),
        STOPPED("Task stopped","I couldn't verify that step.","इस कदम की पुष्टि नहीं हुई।","यह step verify नहीं हुआ।");
        final String label,en,hi,mix;
        Outcome(String label,String en,String hi,String mix){this.label=label;this.en=en;this.hi=hi;this.mix=mix;}
        String say(String language){return switch(language){case "hi" -> hi;case "mix" -> mix;default -> en;};}
    }
    private record Event(Outcome outcome,long time){}
    private final ArrayDeque<Event> events=new ArrayDeque<>();
    private static final Pattern MIX=Pattern.compile("(?iu)(?:^| )(?:karo|kholo|dikhao|mujhe|dhundo|isko|wahi|jao|batao|kahan|kaise)(?: |$)");
    static String language(String words,String fallback){
        if(words==null || words.isBlank())return fallback;
        if(words.codePoints().anyMatch(c->c>=0x900 && c<=0x97f && Character.isLetter(c)))return "hi";
        if(MIX.matcher(words).find())return "mix";
        return words.toLowerCase(Locale.ROOT).matches(".*[a-z].*")?"en":fallback;
    }
    void clear(){events.clear();}
    void record(Outcome outcome,long time){
        if(time<0)return;
        if(!events.isEmpty() && time<events.getFirst().time)clear();
        if(events.size()==4)events.removeLast();
        events.addFirst(new Event(outcome,time));
    }
    String recent(long now){
        events.removeIf(e->now<e.time || now-e.time>=180_000L);
        if(events.isEmpty())return "No recent tasks";
        StringBuilder text=new StringBuilder();
        for(Event e:events){
            if(text.length()>0)text.append('\n');
            text.append((now-e.time)/1000).append("s · ").append(e.outcome.label);
        }
        return text.toString();
    }
}
