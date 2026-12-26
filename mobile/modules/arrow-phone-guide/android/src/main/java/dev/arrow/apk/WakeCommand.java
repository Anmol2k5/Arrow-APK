package dev.arrow.apk;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Closed, local grammar. A transcript is never used as an intent, package or URI. */
final class WakeCommand {
    private static final String SEARCH="(?:search|find|dhundo|dhoondho|khojo|सर्च|खोजो|ढूँढो|ढूंढो)";
    private static final String DO="(?:karo|kar do|करो|कर दो)";
    private static final String OPEN="(?:open|launch|start|ओपन)";
    private static final String KHOLO="(?:kholo|khol do|खोलो|खोल दो)";
    private static final String ON="(?:on|in|par|pe|mein|me|पर|पे|में)";
    private static final String AND="(?:and|aur|और)";
    private static final Pattern PRIVATE=pattern("(?<![\\p{L}\\p{M}])(?:otp|o t p|pin|pass ?word|passcode|cvv|verification code|security code|api key|recovery code|ओटीपी|पासवर्ड|पिन|सीवीवी)(?![\\p{L}\\p{M}])|\\p{N}{5}|[@:/]|(?:^| )\\p{N}(?:[ -]+\\p{N}){3}");
    private static final Pattern SECOND_ACTION=pattern(".*(?:^| )"+AND+" (?:then |फिर )?(?:open|send|post|share|buy|pay|delete|call|install|message|भेजो|खोलो|हटाओ|कॉल)(?: .*|$)");
    private static Pattern pattern(String s){return Pattern.compile(s,Pattern.CASE_INSENSITIVE|Pattern.UNICODE_CASE);}
    enum Target {
        YOUTUBE("YouTube",VoiceLaunchPolicy.YOUTUBE,"youtube","you tube","यूट्यूब","यू ट्यूब"),
        SOLAR_LESSON("Solar system lesson",null),
        CAMERA("Camera",null,"camera","कैमरा"),
        SETTINGS("Settings",null,"settings","phone settings","सेटिंग","सेटिंग्स"),
        WIFI("Wi-Fi settings",null,"wifi settings","wi-fi settings","wi fi settings","वाईफाई सेटिंग"),
        BLUETOOTH("Bluetooth settings",null,"bluetooth settings","ब्लूटूथ सेटिंग"),
        DISPLAY("Display settings",null,"display settings"),
        BATTERY("Battery settings",null,"battery settings"),
        CALCULATOR("Calculator",null,"calculator","कैलकुलेटर"),
        MAPS("Google Maps","com.google.android.apps.maps","maps","google maps","मैप्स","गूगल मैप्स"),
        WHATSAPP("WhatsApp","com.whatsapp","whatsapp","whats app","व्हाट्सएप","व्हाट्सऐप"),
        INSTAGRAM("Instagram","com.instagram.android","instagram","इंस्टाग्राम"),
        SPOTIFY("Spotify","com.spotify.music","spotify","स्पॉटिफाई"),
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
    static String normalize(String raw) {
        if(raw==null||raw.length()>160||raw.codePoints().anyMatch(c->Character.isISOControl(c)||
            Character.getType(c)==Character.FORMAT||Character.getType(c)==Character.LINE_SEPARATOR||
            Character.getType(c)==Character.PARAGRAPH_SEPARATOR||Character.getType(c)==Character.SURROGATE))return "";
        return raw.trim().replaceAll(" +"," ").replaceFirst("(?iu)^(?:hey arrow|हे एरो)[, ]+","")
            .replaceFirst("(?iu)^please +","").replaceFirst("[.।!?]+$","").trim();
    }
    static boolean cancelled(String text){
        return pattern("(?:stop|cancel|never mind|nevermind|ruk ja|रुक जा|रुको|रद्द)").matcher(normalize(text)).matches();
    }
    static boolean searchable(Target target) {
        return target==Target.YOUTUBE||target==Target.MAPS||target==Target.SPOTIFY||target==Target.CHROME;
    }
    static WakeCommand search(Target target,String q){
        if(!searchable(target)||q==null||q.isEmpty()||q.length()>100||!q.equals(q.trim())
            ||q.matches("(?iu)(?:for|karo|करो|cancel|stop|search|सर्च)")
            ||PRIVATE.matcher(q).find()||SECOND_ACTION.matcher(q).matches())return null;
        try { VoiceLaunchPolicy.youtubeURL(q);return new WakeCommand(target,q); }
        catch(IllegalArgumentException bad){return null;}
    }
    private static final class SearchGrammar {
        final Target target; final Pattern prefix, suffix, postfix, needs;
        SearchGrammar(Target t){
            target=t;
            String app="(?:"+String.join("|",t.names)+")";
            String qualified="(?:"+OPEN+" )?"+app+"(?: "+KHOLO+")?(?: "+AND+"| "+ON+")?";
            prefix=pattern("(?:"+qualified+" "+SEARCH+"(?: for)?|"+SEARCH+" "+app+"(?: for)?) (.+)");
            suffix=pattern(qualified+" (.+?) "+SEARCH+"(?: "+DO+")?");
            postfix=pattern(SEARCH+"(?: for)? (.+?) "+ON+" "+app);
            needs=pattern("(?:"+qualified+" "+SEARCH+"(?: "+DO+")?|"+SEARCH+" "+app+")(?: for)?");
        }
        String query(String text){
            for(Pattern form:new Pattern[]{postfix,suffix,prefix}){
                Matcher m=form.matcher(text);
                if(m.matches())return m.group(1).trim();
            }
            return null;
        }
    }
    private static final SearchGrammar[] SEARCHES={
        new SearchGrammar(Target.YOUTUBE),new SearchGrammar(Target.CHROME),
        new SearchGrammar(Target.MAPS),new SearchGrammar(Target.SPOTIFY)};
    private static final Pattern FOLLOW_PREFIX=pattern(SEARCH+"(?: for)? (.+)");
    private static final Pattern FOLLOW_SUFFIX=pattern("(.+?) "+SEARCH+"(?: "+DO+")?");
    static boolean isSearchPhrase(String raw){
        String text=normalize(raw).replaceFirst("(?iu)^(?:now|ab|अब) +","");
        if(pattern("(?:repeat|same|last|previous|pichli) search|पिछली सर्च").matcher(text).matches())return false;
        return FOLLOW_PREFIX.matcher(text).matches() || FOLLOW_SUFFIX.matcher(text).matches();
    }
    static WakeCommand resolve(String text,Target previous,boolean topic){
        String v=normalize(text);
        if(v.isEmpty()||cancelled(v)||WakeConversation.stop(v))return null;
        if(topic)return search(Target.YOUTUBE,v);
        if(pattern("(?:draw (?:a )?(?:simple )?solar system and explain it|solar system banao aur samjhao|सौर मंडल बनाओ और समझाओ)").matcher(v).matches())
            return new WakeCommand(Target.SOLAR_LESSON,"");
        for(Target target:Target.values())for(String name:target.names){
            if(v.equalsIgnoreCase("open "+name)||v.equalsIgnoreCase("launch "+name)||v.equalsIgnoreCase("start "+name)||
                v.equalsIgnoreCase(name+" kholo")||v.equalsIgnoreCase(name+" खोलो")||v.equalsIgnoreCase(name+" खोल दो")||
                v.equalsIgnoreCase("ओपन "+name))return new WakeCommand(target,"");
        }
        String noNow=v.replaceFirst("(?iu)^(?:now|ab|अब) +","");
        // Never treat an explicit app mention as a topic for the previous app.
        for(SearchGrammar g:SEARCHES){
            if(g.needs.matcher(noNow).matches())return null;
            String q=g.query(noNow);
            if(q!=null)return search(g.target,q);
        }
        if(searchable(previous)){
            for(Pattern f:new Pattern[]{FOLLOW_PREFIX,FOLLOW_SUFFIX}){
                Matcher m=f.matcher(noNow);
                if(m.matches())return search(previous,m.group(1));
            }
            // Retain only the documented language-qualifier shorthand, not arbitrary "now <action>".
            if(!noNow.equals(v)&&pattern("(?:Hindi|English|हिंदी|हिन्दी|अंग्रेजी) [\\p{L}\\p{M} -]{1,60}").matcher(noNow).matches())
                return search(previous,noNow);
        }
        return null;
    }
    /** A missing search argument binds to a destination explicitly named by the user.
     * This receipt contains no query/screen value, is one-use including rejection,
     * and can only live in the recognizer callback chain for this bounded turn. */
    static final class TopicPrompt {
        final Target app; private final long offered; private boolean used;
        private TopicPrompt(Target app,long now){this.app=app;offered=now;}
        boolean fresh(long now){return !used&&offered>=0&&now>=offered&&now-offered<35_000;}
        WakeCommand answer(String raw,long now){
            boolean accept=fresh(now);used=true;
            String text=normalize(raw);
            if(!accept||text.isEmpty()||cancelled(text)||WakeConversation.stop(text)||
               WakeConversation.pauseInput(text)||resolve(text,null,false)!=null||
               incompleteSearch(text,now)!=null||isSearchPhrase(text))return null;
            return search(app,text);
        }
    }
    static TopicPrompt incompleteSearch(String raw,long now){
        if(now<0)return null;
        String value=normalize(raw).replaceFirst("(?iu)^(?:now|ab|अब) +","");
        for(SearchGrammar grammar:SEARCHES)if(grammar.needs.matcher(value).matches())
            return new TopicPrompt(grammar.target,now);
        return null;
    }
    static boolean needsTopic(String text){
        // The existing visible topic prompt explicitly says YouTube; never silently bind a different app.
        return SEARCHES[0].needs.matcher(normalize(text)).matches();
    }
    static String parse(String text) {
        WakeCommand command=resolve(text,null,false);
        return command!=null&&command.target==Target.YOUTUBE?command.query:null;
    }
}
