package dev.arrow.apk;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Memory for one burst of local voice turns. Only dispatched commands enter history. */
final class WakeConversation {
    static final int MAX_TURNS = 6;
    static final long WINDOW_MS = 180_000;
    static final int EXTENDED_TURNS = 16;
    static final long EXTENDED_MS = 480_000;
    private boolean extended;
    private long started = -1;
    private int turns;
    private WakeCommand last;
    private String earlier = "";

    /** One destination hint across manual mic turns. Never retain query text or a screen. */
    static final class RecentApp {
        private WakeCommand.Target target;
        private long sent;
        void clear() { target = null; }
        void dispatched(WakeCommand command, long now) {
            target = WakeCommand.searchable(command.target) ? command.target : null;
            sent = now;
        }
        WakeCommand takeSearch(String raw, long now) {
            WakeCommand.Target previous = target;
            clear();
            if (previous == null || sent < 0 || now < sent || now - sent >= 60_000) return null;
            // Explicit app requests and non-search phrases belong to normal routing.
            if (!WakeCommand.isSearchPhrase(raw) || WakeCommand.resolve(raw, null, false) != null) return null;
            WakeCommand result = WakeCommand.resolve(raw, previous, false);
            return result != null && result.target == previous && !result.query.isEmpty() ? result : null;
        }
    }

    void start(long now) {
        start(now,false);
    }

    /** Extended local sessions are explicitly requested before the first voice turn.
     * Neither a later preference change nor speech in an old session can extend its lease. */
    void start(long now, boolean extendedOptIn) {
        clear();
        extended=extendedOptIn;
        started = now;
    }

    void restrictToDefault(){extended=false;}

    void clear() {
        extended=false;
        started = -1;
        turns = 0;
        forgetDestination();
    }

    boolean active(long now) {
        return started >= 0 && now >= started && turns < (extended?EXTENDED_TURNS:MAX_TURNS) && now - started < (extended?EXTENDED_MS:WINDOW_MS);
    }

    boolean following() { return turns != 0; }

    // An installed app outside the built-in routes has no implicit search destination.
    // Keep the turn budget and original deadline, but never reuse the previous app's query.
    void forgetDestination() {
        last = null;
        earlier = "";
    }

    boolean advance(WakeCommand sent, long now) {
        if (!active(now) || (sent != null && sent.target == WakeCommand.Target.CAMERA)
                || ++turns >= (extended?EXTENDED_TURNS:MAX_TURNS)) {
            clear();
            return false;
        }
        if (sent != null && !sent.query.isEmpty() && !retainableQuery(sent.query)) {
            forgetDestination(); // Do not keep PIN-shaped spoken values as request history.
        } else if (sent != null) {
            // ASR often varies case between turns. A repeat does not create a
            // second distinct subject; switching apps must never carry the old one.
            if(sent.query.isEmpty() || last==null || last.target!=sent.target)earlier="";
            else if(!sent.query.equalsIgnoreCase(last.query))earlier=last.query;
            last = sent;
        }
        return true;
    }

    // Existing command validation rejects explicitly labelled credentials; memory also
    // conservatively drops standalone PIN-shaped values (including Unicode digits).
    private static final String DIGIT_TOKEN="(?:zero|oh|one|two|three|four|five|six|seven|eight|nine|shunya|ek|do|teen|char|chaar|paanch|panch|chhah|chhe|saat|aath|nau|शून्य|एक|दो|तीन|चार|पाँच|पांच|छह|सात|आठ|नौ|[\\p{Nd}])";
    private static final Pattern SPOKEN_DIGITS=Pattern.compile("(?iu)(?:"+DIGIT_TOKEN+"(?:[ -]+|$)){3,12}");
    // Streaming ASR often wraps a code in filler words. Never retain a sequence
    // of four digit tokens just because it wasn't the *entire* search phrase.
    private static final Pattern EMBEDDED_DIGITS=Pattern.compile("(?iu)(?<![\\p{L}\\p{M}\\p{N}])"+
        DIGIT_TOKEN+"(?:[ -]+"+DIGIT_TOKEN+"){3}(?![\\p{L}\\p{M}\\p{N}])");
    static boolean retainableQuery(String value){
        return value!=null&&value.length()<=100&&!SPOKEN_DIGITS.matcher(value).matches()&&!EMBEDDED_DIGITS.matcher(value).find()&&!value.matches("[\\p{Nd} -]+")&&
            WakeCommand.search(WakeCommand.Target.YOUTUBE,value)!=null;
    }

    private static String normalize(String raw) {
        if (raw == null || raw.length() > 160 || raw.codePoints().anyMatch(c ->
                Character.isISOControl(c) || Character.getType(c)==Character.FORMAT)) return "";
        return raw.trim().toLowerCase(Locale.ROOT).replaceAll(" +"," ")
            .replaceFirst("^(?:hey arrow|हे एरो)[, ]+","").replaceFirst("[.!?।]+$","").trim();
    }

    static boolean stop(String raw) {
        // Strip one optional assistant address only at the start of the emergency grammar.
        // This must not reinterpret song titles, search text or a playback/mic pause.
        String words=normalize(raw).replaceFirst("^(?:(?:hey|हे) )?(?:arrow|ऐरो|एरो)[, ]+","");
        return words.matches("(?:please )?(?:stop|stop listening|stop arrow|arrow stop|एरो स्टॉप|एरो रुको|end conversation|stop buddy|stop this task|cancel this task|stop this workflow|(?:ye|yeh|is) (?:kaam|task) (?:rok do|band karo)|(?:ये|यह|इस) (?:काम|टास्क) (?:रोक दो|बंद करो)|cancel|cancel task|cancel karo|कैंसल करो|कैंसल|रद्द करो|रद्द|stop karo|रोक दो|ruk ja|ruk jao|ruk jaa|रुक जा|रुक जाओ|bas karo|band karo|बस करो|बंद करो|स्टॉप|रुको)");
    }

    // A final whole-utterance microphone pause is deliberately not a global Stop
    // or playback pause. No spoken command can rearm automatic listening.
    static boolean pauseInput(String raw) {
        return normalize(raw).matches("(?:please )?(?:pause listening|pause the microphone|pause microphone|pause the mic|pause mic|mic pause karo|mic ko pause karo|sunna pause karo|माइक पॉज़ करो|माइक पॉज करो|माइक को पॉज़ करो|सुनना रोक दो)");
    }

    // A request to wait suspends the local input session. It is never permission
    // to pause someone else's media, dismiss a dialog, restart a task or record again.
    static boolean waitHere(String raw){
        String words=normalize(raw).replaceFirst("^(?:arrow|ऐरो|एरो)[, ]+","");
        return words.matches("(?:please )?(?:wait|wait a moment|hold on|pause this task|thoda ruko|ek minute ruko|थोड़ा रुको|एक मिनट रुको)");
    }

    String answer(String raw) {
        String text = normalize(raw);
        if (text.matches("what did i (?:last )?search(?: for)?|last search|maine kya search kiya|मैंने क्या सर्च किया"))
            return last == null || last.query.isEmpty() ? "No recent search." : "You asked for " + last.query;
        if (text.matches("what did i ask|what was my last command|last command|maine kya bola|मैंने क्या बोला"))
            return last == null ? "No recent command." : "You asked for " + last.preview();
        if (text.matches("help|what can you do|kya kar sakte ho|मदद"))
            return "Try Open YouTube, then Search for cricket. Or say Open Maps and search for nearby cafes.";
        return null;
    }

    // A dispatched command is history of a request, not proof of app or media state.
    // Never echo its words over a different window/package or a private session.
    static final String REDACTED_DISPATCH="A recent command was requested. Its words are not available here.";
    String dispatchOwner(long now){return active(now)&&last!=null?last.target.pkg:null;}
    String answerForBuddy(String raw,boolean userWordsAllowed){
        String answer=answer(raw);
        return !userWordsAllowed && answer!=null && answer.startsWith("You asked for ")
            ? REDACTED_DISPATCH : answer;
    }

    private static final Pattern FILTER = Pattern.compile(
        "(?:(?:ab|now|अब|aur|और) )?(?:in )?(hindi|english|हिंदी|हिन्दी|इंग्लिश|today|yesterday|aaj|kal|आज|कल)"+
        "(?: (?:wale|wala|ones|वाले|वाला|mein|me|में|ke|के))?(?: (?:dikhao|दिखाओ))?");
    private static final String LANGUAGE = "hindi|english|हिंदी|हिन्दी|इंग्लिश";
    private static final String DATE = "today|yesterday|aaj|kal|आज|कल";

    WakeCommand resolve(String raw, boolean topic) {
        String text = normalize(raw);
        if (text.isEmpty() || stop(raw) || pauseInput(raw) || WakeCommand.cancelled(text)) return null;
        if (topic) return WakeCommand.resolve(raw,null,true);
        Matcher filter = FILTER.matcher(text);
        boolean repeat = text.matches("repeat search|same search|phir se|फिर से");
        boolean back = text.matches("previous search|pichli search|पिछली सर्च");
        if (filter.matches() || repeat || back) {
            if (last == null || last.query.isEmpty()) return null;
            String query = back ? earlier : last.query;
            if (!repeat && !back) {
                String word = filter.group(1);
                boolean language = word.matches(LANGUAGE);
                String qualifier = language ? (word.matches("english|इंग्लिश") ? "English" : "Hindi")
                    : (word.matches("today|aaj|आज") ? "today" : "yesterday");
                String category = language ? LANGUAGE : DATE;
                query = query.replaceAll("(?iu)(?<!\\S)(?:"+category+")(?!\\S)","")
                    .trim().replaceAll(" +"," ");
                if (query.isEmpty()) return null;
                query += " " + qualifier;
            }
            // Run composed queries through exactly the same checks as new speech.
            return query.isEmpty() ? null : WakeCommand.search(last.target,query);
        }
        return WakeCommand.resolve(raw,last == null ? null : last.target,false);
    }
}
