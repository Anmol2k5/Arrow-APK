package dev.arrow.apk;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Typed local-only dispatcher for Buddy's reviewed, non-device skills. Selects
 * a handler, never grants execution. Speech can never select a URI, model, key,
 * package, relay or recipient. The Android/app owners still validate each use.
 */
final class BuddySkillRouter {
    enum Skill {
        MATCH("skill.match","local-dictation","prepare an on-device skill choice; no remote request or action"),
        NOTE_LOOKUP("organizer.find-note","local-dictation","one read of opted-in local notes; no mutation, narration or provider"),
        ORGANIZER("organizer.draft","local-dictation","review editable draft; no save or alarm"),
        SAVED_SCENE("scene.reopen","local-dictation","one-use local project lookup; viewer verifies revision"),
        THREE_D("scene.create-or-teach","spoken-subject","viewer checks exact scene and presentation"),
        DRAW("drawing.review","local-dictation","editable sketch; no file write or provider send"),
        EXCERPT("teaching.excerpt","local-dictation","user-supplied subtitle only; cannot read or capture the running video"),
        TEACH("teaching.review","local-dictation","open lesson draft; no narration or provider send");
        final String id,source,evidence;
        Skill(String id,String source,String evidence){this.id=id;this.source=source;this.evidence=evidence;}
    }
    static final class Request {
        final Skill skill;
        final String input;
        Request(Skill skill,String input){this.skill=skill;this.input=input;}
    }
    private static final Pattern DRAW=Pattern.compile("(?iu)^(?:(?:please |कृपया )?(?:draw|sketch|plot)(?: me)? (.{1,110})|(.{1,100}) (?:ka |ki |की |का )?(?:sketch|graph|ग्राफ|चित्र|स्केच) (?:banao|बनाओ))$");
    private static final Pattern TEACH=Pattern.compile("(?iu)^(?:(?:please |कृपया )?(?:teach me(?: about)?|explain|show me (?:a )?lesson (?:about|on)|समझाओ) (.{1,110})|(.{1,100}) (?:samjhao|समझाओ|समझा दो))$");
    private static final Pattern UNSAFE=Pattern.compile("(?iu)(?<![\\p{L}\\p{M}\\p{N}])(?:pass(?:word|code)|otp|pin|credential|secret|token|cvv|bearer|account number|ओटीपी|पासवर्ड|पिन|भुगतान|पासकोड|then|फिर|phir|send|share|upload|purchase|buy|call|pay|approve|delete|रोक|भेजो|भेज|कॉल|cancel|stop)(?![\\p{L}\\p{M}\\p{N}])|(?:[0-9०-९][ -]?){5}|(?:sk-|github_pat_|AIza|ghp_)|[a-z0-9_-]{32}");
    private static final Pattern NOTE_START=Pattern.compile("(?iu)^(?:please )?(?:(?:find|search|look for|show) (?:me )?(?:my |the )?(?:(?:saved|previous|last|old) )?notes?(?:\\s|$)|(?:mere|meri|मेरे|मेरी) (?:notes?|नोट्स?|नोट)(?:\\s|$))");
    private static final Pattern NOTE_QUERY=Pattern.compile("(?iu)^(?:please )?(?:(?:find|search|look for|show) (?:me )?(?:my |the )?(?:saved )?notes? (?:about|for|on|containing) (.{1,88})|(?:mere|meri|मेरे|मेरी) (?:notes?|नोट्स?|नोट) (?:me|mein|में|में से) (.{1,88}) (?:dhundo|dhoondo|khojo|ढूंढो|ढूँढो|खोजो))$");
    static boolean noteRequested(String raw){return raw!=null&&raw.length()<=140&&NOTE_START.matcher(raw.trim()).find();}
    private static String noteQuery(String raw){
        if(raw==null||raw.length()>140||raw.codePoints().anyMatch(c->Character.isISOControl(c)||Character.getType(c)==Character.FORMAT))return null;
        Matcher m=NOTE_QUERY.matcher(raw.trim());
        if(!m.matches())return null;
        String q=(m.group(1)!=null?m.group(1):m.group(2)).trim();
        return q.matches("[\\p{L}\\p{M}\\p{N} .,'’-]{1,88}")&&!UNSAFE.matcher(q).find()&&!q.matches("(?iu)(?:all|everything|this|that|it|previous|last|all of them|sab|सभी|सब|पिछला|वही)")?q:null;
    }
    static Request direct(String raw,boolean localRecognizer){
        if(raw==null||raw.length()>140)return null;
        if(noteRequested(raw)){
            String q=localRecognizer?noteQuery(raw):null;
            return q==null?null:new Request(Skill.NOTE_LOOKUP,q);
        }
        if(BuddyOrganizerDraft.requested(raw))return new Request(Skill.ORGANIZER,"");
        String saved=BuddyScene.project(raw,localRecognizer);
        return saved==null?null:new Request(Skill.SAVED_SCENE,saved);
    }
    static Request creative(String raw){
        if(raw==null||raw.length()>140||!raw.equals(raw.trim())||raw.codePoints().anyMatch(ch->Character.isISOControl(ch)||Character.getType(ch)==Character.FORMAT))return null;
        String spoken=raw.toLowerCase(Locale.ROOT).replaceFirst("[?.।]$",""),locale="en";
        if(spoken.endsWith(" in hindi")){spoken=spoken.substring(0,spoken.length()-9);locale="hi";}
        switch(spoken){
            case "explain the previous part", "explain the previous part of this video", "explain the previous video excerpt" :
                return new Request(Skill.EXCERPT,"previous-"+locale);
            case "what did he just say", "what did she just say", "explain this video excerpt", "explain the current video excerpt" :
                return new Request(Skill.EXCERPT,"current-"+locale);
            case "पिछला हिस्सा समझाओ","इस वीडियो का पिछला हिस्सा समझाओ","pichla hissa samjhao":
                return new Request(Skill.EXCERPT,"previous-hi");
            case "अभी क्या कहा","abhi kya kaha":return new Request(Skill.EXCERPT,"current-hi");
            default:break;
        }
        String scene=BuddyScene.parse(raw);
        if(scene!=null&&!scene.equals("clarify"))return new Request(Skill.THREE_D,scene);
        if(UNSAFE.matcher(raw).find())return null;
        Matcher draw=DRAW.matcher(raw),teach=TEACH.matcher(raw);
        boolean isDraw=draw.matches();Matcher hit;
        if(isDraw)hit=draw;else if(teach.matches())hit=teach;else return scene==null?null:new Request(Skill.THREE_D,scene);
        String topic=hit.group(1)!=null?hit.group(1):hit.group(2);
        topic=topic.trim().replaceFirst("(?iu)^(?:a |an |the )","").trim();
        // Preserve the user's input; don't manufacture a video topic or an object.
        if(!topic.matches("[\\p{L}\\p{M}\\p{N} .,+*^=()²³−-]{1,110}") ||
            topic.matches("(?iu)(?:this|that|it|isko|use|yeh|वह|इसे|यह|(?:this|that|my|the|previous|current) (?:video|screen|part|selection|image|drawing|model|step|lesson)|what (?:he|she) just said)(?: (?:in hindi|in english))?"))
            return null;
        if(topic.toLowerCase(Locale.ROOT).matches(".*(?:^| )(?:3d|three dimensional|थ्री डी)(?: |$).*"))return scene==null?null:new Request(Skill.THREE_D,scene);
        return new Request(isDraw?Skill.DRAW:Skill.TEACH,topic);
    }
    /** Only a terminal, unmatched on-device utterance may open the private, editable
     * chooser. It is not itself consent to a provider or to any selected skill. */
    static Request match(String raw, boolean local, boolean privateSession) {
        if (!local || privateSession || raw == null || raw.length() > 110) return null;
        String goal=raw.trim();
        if (goal.length() < 3 || !goal.matches("[\\p{L}\\p{M}\\p{N} .,'’?!+*^=()²³−-]{3,110}") ||
            UNSAFE.matcher(goal).find() || goal.matches("(?iu).*(?:[a-z0-9]\\.[a-z]{2,}|\\b(?:bank|account|private|login|unlock|permission|record|start recording|message|email|dial|purchase)\\b|अनुमति|खाता|बैंक|संदेश).*") ||
            !goal.matches("(?s).*\\p{L}.*")) return null;
        return new Request(Skill.MATCH,goal);
    }
    // When phone discovery is unavailable, offer a local creative review only
    // on affirmative creative/learning evidence. An unknown app or navigation
    // command must not be misrouted just because it is safe to display.
    private static final String WORD_LEFT="(?<![\\p{L}\\p{M}\\p{N}])", WORD_RIGHT="(?![\\p{L}\\p{M}\\p{N}])";
    private static final Pattern CREATIVE_ALTERNATIVE=Pattern.compile(
        "(?iu)"+WORD_LEFT+"(?:visual (?:help|aid|explanation|representation)|visuali[sz](?:e|ation)|illustrat(?:e|ion)|diagram(?:matic)?|sketch|drawing|graph(?:ical)?|interactive lesson|teach(?:ing)?|3d|three dimensional|samjha(?:o|na)|चित्र|आरेख|ग्राफ|समझाओ|समझाना|त्रिआयामी)"+WORD_RIGHT);
    private static final Pattern CREATIVE_INTENT=Pattern.compile(
        "(?iu)"+WORD_LEFT+"(?:show|help|need|want|please|could|can|make|create|generate|explain|about|of|mujhe|chahiye|bana(?:o|na)|क्या|चाहिए|मुझे|बनाओ|बनाना|का|की|के)"+WORD_RIGHT);
    private static final Pattern DEVICE_ALTERNATIVE=Pattern.compile(
        "(?iu)"+WORD_LEFT+"(?:not|do not|don.t|never|instead|if|unless|nahi|nahin|mat|नहीं|मत|अगर|वरना|open|launch|find|search|browse|tap|click|scroll|swipe|go back|home|navigate|press|select|type|keyboard|settings|app(?:lication)?s?|gallery|files|youtube|spotify|whatsapp|chrome|instagram|maps|email|phone|camera|contacts?|kholo|kholna|dhoond(?:o|na)|dhund(?:o|na)|chalao|kh[o]?j(?:o|na)|खोलो|खोलना|खोजो|ढूँढो|ढूंढो|चलाओ|फोन|ऐप|सेटिंग्स)"+WORD_RIGHT);
    static Request matchCreativeAlternative(String raw,boolean local,boolean privateSession){
        Request eligible=match(raw,local,privateSession);
        if(eligible==null)return null;
        String goal=java.text.Normalizer.normalize(eligible.input,java.text.Normalizer.Form.NFKC);
        return CREATIVE_ALTERNATIVE.matcher(goal).find()&&CREATIVE_INTENT.matcher(goal).find()&&!DEVICE_ALTERNATIVE.matcher(goal).find()?eligible:null;
    }
    private static Request pending;
    private static long opened,stop;
    private static String nonce;
    static final long TTL=30000;
    static synchronized String stage(Request r,long now,long epoch,String newNonce){
        clear();
        if(r==null||(r.skill!=Skill.MATCH&&r.skill!=Skill.DRAW&&r.skill!=Skill.TEACH&&r.skill!=Skill.EXCERPT&&r.skill!=Skill.NOTE_LOOKUP)||now<0||epoch<0||newNonce==null||!newNonce.matches("[a-f0-9]{32}"))return null;
        if(r.skill==Skill.MATCH && match(r.input,true,false)==null)return null;
        pending=r;opened=now;stop=epoch;nonce=newNonce;return nonce;
    }
    static synchronized Request take(String key,long now,long epoch,boolean visible){
        if(pending==null)return null;
        if(!visible||now<opened||now-opened>=TTL||epoch!=stop){clear();return null;}
        if(!nonce.equals(key))return null;
        Request value=pending;clear();return value;
    }
    static synchronized void clearExpired(long now){if(pending!=null&&(now<opened||now-opened>=TTL))clear();}
    static synchronized void clear(){pending=null;nonce=null;opened=stop=0;}
    private BuddySkillRouter(){}
}
