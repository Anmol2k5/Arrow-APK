package dev.arrow.apk;

import java.util.Locale;
import java.util.regex.Pattern;

/** Speech stays in process. Intents contain only a fixed route, never the prompt or title. */
final class BuddyScene {
    private static final Pattern MARK = Pattern.compile("(?iu)(?<![\\p{L}\\p{M}\\p{N}])(?:three[ -]?(?:dimensional|d)|3[ -]?d|३डी|थ्री[ -]?डी|3डी)(?![\\p{L}\\p{M}\\p{N}])");
    private static final Pattern PRIVATE = Pattern.compile("(?iu)(?:^| )(?:otp|pin|password|passcode|cvv|token|secret|code|api key|private key|bearer|verification|cancel|stop|then|फिर|ओटीपी|पासवर्ड|पिन|कोड)(?: |$)|(?:[0-9०-९][ -]?){5}|(?:sk-|AIza)[a-z0-9-]{8,}");
    private static final Pattern EXTRA = Pattern.compile("(?iu)(?:^| )(?:and|aur|और) (?:open|send|share|pay|call|delete|खोलो|भेजो|हटाओ)(?: |$)");
    // A library request may contain a user-chosen title; only the on-device recognizer
    // may place it in our one-shot in-process handoff. No strings in URI, logs or chip.
    static String project(String raw,boolean localRecognizer){
        if(!localRecognizer)return null;
        String text=WakeCommand.normalize(raw).toLowerCase(Locale.ROOT);
        if(text.length()>120||!text.matches("[a-z0-9 \\p{IsDevanagari}-]+")||PRIVATE.matcher(text).find()||
           text.matches(".*(?:^| )(?:send|delete|share|upload|call|भेजो|हटाओ)(?: |$).*"))return null;
        String part="(?: and (?:highlight|focus(?: on)?) (?:its |the )?[a-z0-9 -]{1,48}| (?:aur|और) [a-z0-9 \\p{IsDevanagari}-]{1,48})?";
        String last="(?:(?:open|reopen|load) (?:my |the )?(?:previous|last|latest|most recent) (?:saved )?(?:3d )?(?:project|model)|(?:mera )?(?:pichla|pichhla|aakhri) (?:saved )?(?:3d )?(?:project|model) kholo|(?:मेरा )?(?:पिछला|आखिरी) (?:सेव किया हुआ )?(?:3डी |3d )?(?:प्रोजेक्ट|मॉडल) खोलो)";
        String named="(?:open|load|reopen) (?:my |the )?(?:saved )?(?:3d )?(?:project|model) (?:named|called) [a-z0-9 \\p{IsDevanagari}-]{1,80}";
        if(!(text.matches(last+part)||text.matches(named+part))||text.matches(".* (?:and|aur|और) (?:open|pay|delete|send|share|upload|call|खोलो|भेजो|हटाओ)(?: |$).*"))return null;
        return "library|"+text;
    }
    static String parse(String raw) {
        String text=WakeCommand.normalize(raw).toLowerCase(Locale.ROOT);
        if(text.length()<3 || text.length()>120 || !text.matches("[a-z0-9 \\p{IsDevanagari}-]+") ||
           PRIVATE.matcher(text).find() || EXTRA.matcher(text).find()) return null;
        boolean marked=MARK.matcher(text).find();
        text=MARK.matcher(text).replaceAll(" ").replaceAll(" +"," ").trim();
        boolean explain=text.startsWith("explain ") || text.startsWith("samjhao ") ||
            text.matches(".* (?:samjhao|समझाओ|samjha do|समझा दो)") ||
            text.matches("(?:show|tell) me how .+ works?");
        if(!explain && !text.matches("(?:make|build|create|draw|show|generate) .*|.* (?:banao|बनाओ|dikhao|दिखाओ)"))return null;
        String subject=text.replaceFirst("^(?:show|tell) me how ","").replaceFirst(" works?$","")
            .replaceFirst("^(?:make|build|create|draw|show|generate|explain|samjhao) ","")
            .replaceFirst("(?:^| )(?:banao|बनाओ|dikhao|दिखाओ|samjhao|समझाओ|samjha do|समझा दो)$","")
            .replaceAll("(?<![\\p{L}\\p{M}\\p{N}])(?:in|a|an|the|me|of|model|realistic|mein|में|ek|एक)(?![\\p{L}\\p{M}\\p{N}])"," ")
            .replaceAll(" +"," ").trim();
        if(marked && explain && subject.matches("|this|it|this video|this topic|isko|ise|इसे|इसको"))return "context";
        if(subject.isEmpty())return null;
        String id=switch(subject){
            case "airplane","aeroplane","plane","aircraft","jet","passenger plane","हवाई जहाज","हवाईजहाज" -> "airplane";
            case "jet engine","जेट इंजन" -> "jetEngine";
            case "solar system","saur mandal","सौर मंडल","सौरमंडल" -> "solar";
            case "human heart","human dil","मानव हृदय","दिल","heart" -> "heart";
            case "car engine","four stroke engine","four-stroke engine","चार स्ट्रोक इंजन","कार इंजन" -> "fourStroke";
            case "electric motor","electrical motor","इलेक्ट्रिक मोटर","विद्युत मोटर" -> "motor";
            case "electromagnetic induction","electrical transformer","बिजली का ट्रांसफॉर्मर","विद्युत ट्रांसफार्मर","विद्युत ट्रांसफॉर्मर" -> "power";
            case "self attention","self-attention","attention architecture","एआई ट्रांसफॉर्मर" -> "attention";
            case "pendulum","simple pendulum","small angle pendulum","लोलक" -> "pendulum";
            case "parabola","parabola tangent","quadratic function","tangent line","परवलय" -> "parabola";
            case "sine wave","wave propagation","तरंग" -> "wave";
            case "refraction","refraction light","snell law","अपवर्तन" -> "refraction";
            case "vector addition","vector sum","vectors","सदिश योग" -> "vectors";
            case "crystal lattice","cubic lattice","crystal structure","क्रिस्टल जालक" -> "lattice";
            case "methane","methane molecule","मीथेन" -> "molecule";
            case "saddle surface","surface plot","hyperbolic paraboloid","तल का ग्राफ" -> "surface";
            // Existing offline UniversalCanvas lessons, not new provider calls.
            case "generator","electric generator","ac generator","alternator","जनरेटर","विद्युत जनित्र" -> "generator";
            case "wind turbine","windmill","pawan turbine","पवन टरबाइन","पवन चक्की" -> "windTurbine";
            case "basic circuit","simple circuit","series circuit","electric circuit","electrical circuit","bijli ka circuit","विद्युत परिपथ" -> "circuit";
            case "faraday law","faradays law","magnetic induction","विद्युतचुंबकीय प्रेरण" -> "induction";
            case "gear pair","meshing gears","gear ratio","दो गियर","गियर" -> "gears";
            case "lever","first class lever","seesaw","लीवर","उत्तोलक" -> "lever";
            case "inclined plane","inclined plane simple machine","आनत तल","ढलान" -> "inclinedPlane";
            case "pulley","fixed pulley","simple pulley","चरखी","स्थिर घिरनी" -> "pulley";
            case "aircraft control surfaces","airplane controls","flight controls","विमान के नियंत्रण" -> "flightControls";
            case "six simple machines","simple machines","छह सरल मशीनें","सरल मशीनें" -> "simpleMachines";
            case "rocket","telescope","piston","spring","gears","cube","water" -> subject;
            case "water molecule","h2o","paani ka molecule","पानी का अणु","जल अणु" -> "water";
            case "transformer","transformers","ट्रांसफॉर्मर" -> "clarify";
            default -> title(subject);
        };
        // Unqualified requests are accepted only for named 3D teaching subjects, never draft arbitrary speech.
        if(!marked && (id==null || !id.matches("airplane|jetEngine|solar|heart|fourStroke|motor|power|attention|pendulum|parabola|wave|refraction|vectors|lattice|molecule|surface|generator|windTurbine|circuit|induction|gears|lever|inclinedPlane|pulley|flightControls|simpleMachines|water")))return null;
        if("clarify".equals(id))return id;
        return id==null?"draft|"+subject:(explain?"explain|":"make|")+id;
    }

    private static Pattern wordPattern(String alternatives){
        // Java and Android must agree around combining marks used in Devanagari.
        return Pattern.compile("(?<![\\p{L}\\p{M}\\p{N}])(?:"+alternatives+")(?![\\p{L}\\p{M}\\p{N}])");
    }
    private static final Pattern entertainment=wordPattern("trailers?|lyrics?|official music video|gameplay|walkthrough|reaction|fan edit|review unboxing|ट्रेलर|गाना|गाने|गीत|लिरिक्स|गेमप्ले|रिएक्शन|फैन एडिट|संगीत वीडियो");
    private static final class Theme {
        final String id; final Pattern subject, evidence;
        Theme(String id,String subject,String evidence){this.id=id;this.subject=wordPattern(subject);this.evidence=wordPattern(evidence);}
    }
    // A standalone noun is not evidence of what the video teaches. Require both a
    // named subject and supporting technical words; reject competing subjects.
    private static final Theme[] TITLE_THEMES={
        new Theme("power","transformers?|ट्रांसफॉर्मर|ट्रांसफार्मर","electrical|electric|voltage|coils?|windings?|magnetic|step[ -](?:up|down)|विद्युत|वोल्टेज|कुंडली|चुंबकीय"),
        new Theme("attention","transformers?|ट्रांसफॉर्मर|ट्रांसफार्मर","ai|llms?|gpt|attention|neural|deep learning|nlp|language models?|एआई|अटेंशन|न्यूरल|भाषा मॉडल"),
        new Theme("jetEngine","jet engines?|turbofans?|जेट इंजन|टर्बोफैन","works?|explained|airflow|compressor|turbine|thrust|bypass|कंप्रेसर|टरबाइन|प्रणोद|वायु प्रवाह"),
        new Theme("airplane","aeroplanes?|airplanes?|aircraft|हवाई जहाज|हवाई जहाज़|विमान","wings?|lift|aerodynamics|control surfaces|पंख|उत्थापन|वायुगतिकी|लिफ्ट"),
        new Theme("fourStroke","four[ -]stroke|4[ -]stroke|चार स्ट्रोक","engine|combustion|piston|compression|इंजन|दहन|पिस्टन|संपीड़न"),
        new Theme("heart","(?:human )?heart|मानव हृदय|हृदय","anatomy|chambers?|valves?|blood flow|circulation|रक्त प्रवाह|कक्ष|वाल्व|परिसंचरण"),
        new Theme("solar","solar system|सौर मंडल|सौरमंडल","planets?|orbits?|gravity|astronomy|ग्रह|ग्रहों|कक्षा|कक्षाएँ|कक्षाएं|गुरुत्वाकर्षण|खगोल"),
        new Theme("motor","electric motors?|induction motors?|विद्युत मोटर|इलेक्ट्रिक मोटर","stator|rotor|torque|electromagnetic|works?|explained|स्टेटर|रोटर|बलाघूर्ण|टॉर्क"),
        new Theme("pendulum","pendulum|लोलक|पेंडुलम","oscillation|period|small angle|physics|दोलन|आवर्तकाल|आवर्त काल|भौतिकी"),
        new Theme("parabola","parabola|quadratic function|परवलय|द्विघात फलन","slope|derivative|tangent|ढाल|अवकलज|स्पर्श रेखा|स्पर्शरेखा"),
        new Theme("wave","sine waves?|wave propagation|साइन तरंग|तरंग प्रसार","phase|amplitude|frequency|wavelength|आयाम|तरंगदैर्ध्य|आवृत्ति|कला"),
        new Theme("refraction","refraction|अपवर्तन","light|optics|snell|प्रकाश|प्रकाशिकी|स्नेल"),
        new Theme("vectors","vector addition|vector sum|सदिश योग","head[ -]to[ -]tail|resultant|components|परिणामी|घटक"),
        new Theme("lattice","crystal lattice|cubic lattice|क्रिस्टल जालक","vertices|atoms|unit cell|परमाणु|एकक कोशिका|इकाई कोशिका"),
        new Theme("molecule","methane|मीथेन","tetrahedral|molecular geometry|bond angles?|चतुष्फलकीय|आणविक ज्यामिति|बंध कोण"),
        new Theme("surface","hyperbolic paraboloid|saddle surface|काठी पृष्ठ","plot|graph|curvature|ग्राफ|वक्रता")
    };
    // Only these local identifiers can leave the native YouTube reader.
    static String title(String raw){
        if(raw==null||raw.length()>180)return null;
        String s=java.text.Normalizer.normalize(raw,java.text.Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
        if(s.indexOf('\n')>=0 || s.indexOf('\r')>=0 || entertainment.matcher(s).find())return null;
        String match=null;
        for(Theme t:TITLE_THEMES){
            if(t.subject.matcher(s).find() && t.evidence.matcher(s).find()){
                if(match!=null)return null;
                match=t.id;
            }
        }
        return match;
    }

    private static String pending;
    private static long issued, generation;
    static synchronized void offer(String value,long now){pending=value;issued=now;generation++;}
    static synchronized long pendingVersion(long now){
        if(pending==null)return -1;
        if(now<issued||now-issued>=15000){clear();return -1;}
        return generation;
    }
    static synchronized String takeIf(long version,long now){
        if(version<0||pendingVersion(now)!=version)return null;
        String value=pending;clear();return value;
    }
    static synchronized String take(long now){return takeIf(pendingVersion(now),now);}
    static synchronized void clear(){pending=null;generation++;}
}

/** A local intent may reach React just before its selected Activity gains focus.
 * Wait only within the exact original Activity and Stop epoch, never on a
 * protected/locked screen and never for a replacement owner. */
final class OwnAppReceiptFocus {
    enum State { WAIT, READY, REJECT }
    private final long start,epoch;
    OwnAppReceiptFocus(long start,long epoch){this.start=start;this.epoch=epoch;}
    State state(long now,long currentEpoch,boolean sameOwner,boolean active,boolean focused,boolean locked){
        if(now<start||now-start>=600||currentEpoch!=epoch||!sameOwner||!active||locked)return State.REJECT;
        return focused?State.READY:State.WAIT;
    }
}
