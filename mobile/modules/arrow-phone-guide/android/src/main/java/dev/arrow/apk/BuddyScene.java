package dev.arrow.apk;

import java.util.Locale;
import java.util.regex.Pattern;

/** Speech stays in process. Intents contain only a fixed route, never the prompt or title. */
final class BuddyScene {
    private static final Pattern MARK = Pattern.compile("(?iu)(?<![\\p{L}\\p{M}\\p{N}])(?:three[ -]?(?:dimensional|d)|3[ -]?d|३डी|थ्री[ -]?डी|3डी)(?![\\p{L}\\p{M}\\p{N}])");
    private static final Pattern PRIVATE = Pattern.compile("(?iu)(?:^| )(?:otp|pin|password|passcode|cvv|token|secret|code|api key|private key|bearer|verification|cancel|stop|then|फिर|ओटीपी|पासवर्ड|पिन|कोड)(?: |$)|(?:[0-9०-९][ -]?){5}|(?:sk-|AIza)[a-z0-9-]{8,}");
    private static final Pattern EXTRA = Pattern.compile("(?iu)(?:^| )(?:and|aur|और) (?:open|send|share|pay|call|delete|खोलो|भेजो|हटाओ)(?: |$)");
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
            case "rocket","telescope","piston","spring","gears","cube","water" -> subject;
            case "water molecule" -> "water";
            case "transformer","transformers","ट्रांसफॉर्मर" -> "clarify";
            default -> title(subject);
        };
        // Unqualified requests are accepted only for named 3D teaching subjects, never draft arbitrary speech.
        if(!marked && (id==null || !id.matches("airplane|jetEngine|solar|heart|fourStroke|motor|power|attention|pendulum|parabola|wave|refraction|vectors|lattice|molecule|surface")))return null;
        if("clarify".equals(id))return id;
        return id==null?"draft|"+subject:(explain?"explain|":"make|")+id;
    }

    // Only these local identifiers can leave the native YouTube reader.
    static String title(String raw){
        if(raw==null||raw.length()>180)return null;
        String s=raw.toLowerCase(Locale.ROOT);
        // A title can suggest a lesson topic only, never the current timestamp/action or a transcript.
        if(s.matches(".*\\b(?:trailer|lyrics?|official music video|gameplay|walkthrough|reaction|fan edit|review unboxing)\\b.*"))return null;
        String match=null;
        String[][] themes={
            {"power","transformers?","electrical|electric|voltage|coils?|windings?|magnetic|step[ -](?:up|down)"},
            {"attention","transformers?","ai|llms?|gpt|attention|neural|deep learning|nlp|language models?"},
            {"jetEngine","jet engines?|turbofans?","works?|explained|airflow|compressor|turbine|thrust|bypass"},
            {"airplane","aeroplanes?|airplanes?|aircraft","wings?|lift|aerodynamics|control surfaces"},
            {"fourStroke","four[ -]stroke|4[ -]stroke","engine|combustion|piston|compression"},
            {"heart","(?:human )?heart","anatomy|chambers?|valves?|blood flow|circulation"},
            {"solar","solar system","planets?|orbits?|gravity|astronomy"},
            {"motor","electric motors?|induction motors?","stator|rotor|torque|electromagnetic|works?|explained"},
            {"pendulum","pendulum","oscillation|period|small angle|physics"},
            {"parabola","parabola|quadratic function","slope|derivative|tangent"},
            {"wave","sine waves?|wave propagation","phase|amplitude|frequency|wavelength"},
            {"refraction","refraction","light|optics|snell"},
            {"vectors","vector addition|vector sum","head[ -]to[ -]tail|resultant|components"},
            {"lattice","crystal lattice|cubic lattice","vertices|atoms|unit cell"},
            {"molecule","methane","tetrahedral|molecular geometry|bond angles?"},
            {"surface","hyperbolic paraboloid|saddle surface","plot|graph|curvature"}
        };
        for(String[] t:themes){
            if(s.matches(".*\\b(?:"+t[1]+")\\b.*") && s.matches(".*\\b(?:"+t[2]+")\\b.*")){
                if(match!=null)return null;
                match=t[0];
            }
        }
        return match;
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
