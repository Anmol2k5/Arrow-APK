package dev.arrow.apk;

import java.util.Locale;
import java.util.regex.*;

/** A single final utterance. No screen data, cloud fallback, or executable coordinates. */
final class ManualVoiceStep {
    enum Kind { TAP, TYPE, BACK, HOME, SCROLL, ROUTE, INVALID }
    final Kind kind;
    final String value;
    private ManualVoiceStep(Kind kind,String value){this.kind=kind;this.value=value;}
    private static final Pattern ACTION=Pattern.compile("(?iu)^(tap|click|press|type|टैप|लिखो) +(.+)$");
    private static final Pattern ROW=Pattern.compile("(?iu)^(?:open|tap|click|select) (?:on )?(?:the )?(first|second|third|1st|2nd|3rd) (result|video)$");
    private static final Pattern CHAIN=Pattern.compile("(?iu)(?:^|[ ,])(?:then|फिर|phir|and (?:open|tap|click|send|type|scroll|press|search)) ");
    static ManualVoiceStep parse(String raw){
        String s=WakeCommand.normalize(raw);
        if(s.isBlank() || CHAIN.matcher(s).find())return new ManualVoiceStep(Kind.INVALID,"");
        String lower=s.toLowerCase(Locale.ROOT);
        switch(lower){
            case "back": case "go back": case "go back one screen": case "wapas jao": case "वापस जाओ":
                return new ManualVoiceStep(Kind.BACK,"");
            case "home": case "go home": case "home screen": case "go to home screen": case "होम स्क्रीन":
                return new ManualVoiceStep(Kind.HOME,"");
            case "scroll up": case "scroll down": case "ऊपर स्क्रॉल करो": case "नीचे स्क्रॉल करो":
            case "upar scroll karo": case "neeche scroll karo":
                return new ManualVoiceStep(Kind.SCROLL,s);
        }
        Matcher row=ROW.matcher(lower);
        if(row.matches()){
            String number=switch(row.group(1)){case "1st"->"first";case "2nd"->"second";case "3rd"->"third";default->row.group(1);};
            return new ManualVoiceStep(Kind.TAP,number+" "+row.group(2));
        }
        Matcher action=ACTION.matcher(s);
        if(action.matches()){
            boolean type=action.group(1).matches("(?iu)type|लिखो");
            String v=type?action.group(2):action.group(2).replaceFirst("(?iu)^on +","");
            return new ManualVoiceStep(v.isBlank()||v.length()>80?Kind.INVALID:type?Kind.TYPE:Kind.TAP,v);
        }
        return new ManualVoiceStep(Kind.ROUTE,s);
    }
}
