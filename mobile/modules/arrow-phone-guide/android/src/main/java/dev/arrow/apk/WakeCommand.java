package dev.arrow.apk;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Closed, local grammar. A transcript is never used as an intent, package or URI. */
final class WakeCommand {
    private static final String YT="(?:youtube|you tube|यूट्यूब|यू ट्यूब)";
    private static final String SEARCH="(?:search|सर्च|खोजो)";
    private static final Pattern OPEN=pattern("(?:(?:open|ओपन) "+YT+"|"+YT+" (?:kholo|खोलो))");
    private static final Pattern PREFIX=pattern("(?:(?:open )?"+YT+"(?: (?:and|pe|par|पर|पे))? "+SEARCH+"(?: for)?|"+SEARCH+" "+YT+"(?: for)?) (.+)");
    private static final Pattern SUFFIX=pattern(YT+" (?:pe|par|पर|पे|kholo aur|खोलो और) (.+?) "+SEARCH+"(?: karo| करो)?");
    private static Pattern pattern(String s){return Pattern.compile(s,Pattern.CASE_INSENSITIVE|Pattern.UNICODE_CASE);}
    enum Target {
        YOUTUBE("YouTube",VoiceLaunchPolicy.YOUTUBE),
        CAMERA("Camera",null,"camera","कैमरा"),
        SETTINGS("Settings",null,"settings","phone settings","सेटिंग","सेटिंग्स"),
        WIFI("Wi-Fi settings",null,"wifi settings","wi-fi settings","wi fi settings","वाईफाई सेटिंग"),
        BLUETOOTH("Bluetooth settings",null,"bluetooth settings","ब्लूटूथ सेटिंग"),
        DISPLAY("Display settings",null,"display settings"),
        BATTERY("Battery settings",null,"battery settings"),
        CALCULATOR("Calculator",null,"calculator","कैलकुलेटर"),
        MAPS("Google Maps","com.google.android.apps.maps","maps","google maps","मैप्स"),
        WHATSAPP("WhatsApp","com.whatsapp","whatsapp","whats app","व्हाट्सएप","व्हाट्सऐप"),
        INSTAGRAM("Instagram","com.instagram.android","instagram","इंस्टाग्राम"),
        SPOTIFY("Spotify","com.spotify.music","spotify"),
        CHROME("Chrome","com.android.chrome","chrome","google chrome","क्रोम"),
        GMAIL("Gmail","com.google.android.gm","gmail","g mail"),
        TELEGRAM("Telegram","org.telegram.messenger","telegram"),
        PHOTOS("Google Photos","com.google.android.apps.photos","google photos");
        final String label,pkg;
        final String[] names;
        Target(String label,String pkg,String... names){this.label=label;this.pkg=pkg;this.names=names;}
    }
    final Target target;
    final String query;
    private WakeCommand(Target target,String query){this.target=target;this.query=query;}
    String preview(){return query.isEmpty()?"Open "+target.label:target.label+" · "+query;}
    static boolean cancelled(String text){
        return text!=null&&pattern("(?:stop|cancel|never mind|nevermind|ruk ja|रुक जा|रुको|रद्द)[.!।]?").matcher(text.trim()).matches();
    }
    static WakeCommand resolve(String text,Target previous,boolean topic){
        if(text==null||text.length()>160||cancelled(text)||
           text.codePoints().anyMatch(c->Character.isISOControl(c)||Character.getType(c)==Character.FORMAT))return null;
        String v=text.trim().replaceAll(" +"," ").replaceFirst("[.।!?]$","").trim();
        if(!topic){
            v=v.replaceFirst("(?iu)^(?:hey arrow|हे एरो)[, ]+","");
            for(Target target:Target.values())for(String name:target.names){
                if(v.equalsIgnoreCase("open "+name)||v.equalsIgnoreCase("launch "+name)||
                    v.equalsIgnoreCase(name+" kholo")||v.equalsIgnoreCase(name+" खोलो")||
                    v.equalsIgnoreCase("ओपन "+name))return new WakeCommand(target,"");
            }
            if(previous==Target.YOUTUBE&&parse(v)==null){
                if(pattern("(?:ab|अब|now) .+").matcher(v).matches()){
                    String replacement=v.substring(v.indexOf(' ')+1).replaceFirst("(?iu) (?:search karo|सर्च करो)$","");
                    if(cancelled(replacement))return null;
                    v="Search YouTube for "+replacement;
                }else if(pattern(SEARCH+"(?: for)? .+").matcher(v).matches())v="YouTube "+v;
                else if(pattern(".+ "+SEARCH+"(?: karo| करो)").matcher(v).matches())v="YouTube pe "+v;
            }
        }
        String q=parse(topic?"Search YouTube for "+v:v);
        return q==null?null:new WakeCommand(Target.YOUTUBE,q);
    }
    static boolean needsTopic(String text){
        return text!=null&&text.length()<=100&&pattern("(?:(?:open )?"+YT+"(?: (?:and|pe|par|पर|पे))? "+SEARCH+"(?: karo| करो)?|"+SEARCH+" "+YT+")(?: for)?[.?!।]?").matcher(text.trim().replaceFirst("(?iu)^(?:hey arrow|हे एरो)[, ]+","")).matches();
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
