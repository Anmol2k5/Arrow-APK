package dev.arrow.apk;

import java.util.Locale;

/** Speech stays in process. The intent contains only a route, never the prompt or title. */
final class BuddyScene {
    static String parse(String raw) {
        String text=WakeCommand.normalize(raw).toLowerCase(Locale.ROOT)
            .replaceAll("\\b(?:three|3)[ -]?(?:dimensional|d)\\b","3d");
        if(!text.matches("[a-z0-9 \\p{IsDevanagari}-]{3,120}")||!text.matches(".*\\b3d\\b.*")||
           text.matches(".*\\b(?:then|password|otp|pin|token|secret|cancel|stop)\\b.*"))return null;
        boolean explain=text.startsWith("explain ")||text.matches(".* (?:samjhao|समझाओ)");
        if(!explain&&!text.matches("(?:make|build|create|draw|show|generate) .*|.* (?:banao|बनाओ)"))return null;
        String subject=text.replaceFirst("^(?:make|build|create|draw|show|generate|explain) ","")
            .replaceFirst(" (?:banao|बनाओ|samjhao|समझाओ)$","")
            .replaceAll("\\b(?:in |a |an |the |me |of |model |3d\\b|mein\\b|में\\b)"," ").trim().replaceAll(" +"," ");
        if(explain&&subject.matches("|this|it|this video|this topic|isko|इसे|इसको"))return "context";
        if(subject.isEmpty())return null;
        String id=switch(subject){
            case "airplane","aeroplane","plane","aircraft","jet","हवाई जहाज" -> "airplane";
            case "rocket","telescope","piston","spring","gears","cube","water" -> subject;
            case "water molecule" -> "water";
            case "transformer","transformers" -> "clarify";
            default -> title(subject);
        };
        if("clarify".equals(id))return id;
        return id==null?"draft|"+subject:(explain?"explain|":"make|")+id;
    }

    // Only these local identifiers can leave the native YouTube reader.
    static String title(String raw){
        if(raw==null||raw.length()>180)return null;
        String s=raw.toLowerCase(Locale.ROOT);
        if(!s.matches(".*\\btransformers?\\b.*"))return null;
        boolean electrical=s.matches(".*\\b(electrical|electric|voltage|coils?|windings?|magnetic|step[ -](up|down))\\b.*");
        boolean ai=s.matches(".*\\b(ai|llms?|gpt|attention|neural|deep learning|nlp|language models?)\\b.*");
        return electrical==ai?null:electrical?"power":"attention";
    }

    private static String pending;
    private static long issued;
    static synchronized void offer(String value,long now){pending=value;issued=now;}
    static synchronized String take(long now){
        String value=pending;
        pending=null;
        return now>=issued&&now-issued<15000?value:null;
    }
    static synchronized void clear(){pending=null;}
}
