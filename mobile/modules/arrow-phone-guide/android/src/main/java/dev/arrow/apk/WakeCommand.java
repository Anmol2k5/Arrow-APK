package dev.arrow.apk;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Closed, local grammar. A transcript is never used as an intent, package or URI. */
final class WakeCommand {
    private static final String YT="(?:youtube|you tube|यूट्यूब|यू ट्यूब)";
    private static final String SEARCH="(?:search|सर्च|खोजो)";
    private static final Pattern OPEN=pattern("(?:open "+YT+"|"+YT+" (?:kholo|खोलो))");
    private static final Pattern PREFIX=pattern("(?:(?:open )?"+YT+"(?: (?:and|pe|par|पर|पे))? "+SEARCH+"(?: for)?|"+SEARCH+" "+YT+"(?: for)?) (.+)");
    private static final Pattern SUFFIX=pattern(YT+" (?:pe|par|पर|पे) (.+?) "+SEARCH+"(?: karo| करो)?");
    private static Pattern pattern(String s){return Pattern.compile(s,Pattern.CASE_INSENSITIVE|Pattern.UNICODE_CASE);}
    static boolean needsTopic(String text){
        return text!=null&&text.length()<=100&&pattern("(?:(?:open )?"+YT+"(?: (?:and|pe|par|पर|पे))? "+SEARCH+"(?: karo| करो)?|"+SEARCH+" "+YT+")(?: for)?[.?!।]?").matcher(text.trim()).matches();
    }
    static String parse(String text) {
        if(text==null || text.length()>160 || text.codePoints().anyMatch(c->Character.isISOControl(c)||Character.getType(c)==Character.FORMAT))return null;
        String value=text.trim().replaceAll(" +"," ").replaceFirst("[.।!?]$","").trim();
        if(OPEN.matcher(value).matches())return "";
        Matcher m=SUFFIX.matcher(value);
        if(!m.matches()){m=PREFIX.matcher(value);if(!m.matches())return null;}
        String q=m.group(1).trim();
        if(q.isEmpty()||q.length()>100||q.matches("(?iu)(?:for|karo|करो|cancel|stop|search|सर्च)")||
           Pattern.compile("(?iu)\\b(?:otp|pin|password|passcode|cvv|cancel|रद्द|पासवर्ड)\\b|\\p{N}{5}|[@:/]").matcher(q).find())return null;
        try { VoiceLaunchPolicy.youtubeURL(q);return q; }
        catch(IllegalArgumentException bad){return null;}
    }
}
