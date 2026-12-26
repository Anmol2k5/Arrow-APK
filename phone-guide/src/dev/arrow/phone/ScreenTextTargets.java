package dev.arrow.phone;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Local, read-only text location. A result is a box, never an action target. */
final class ScreenTextTargets {
    static final int MAX_LINES = 128;
    private static final Pattern SENSITIVE = Pattern.compile(
        "(?iu)(?:\\b(?:otp|pin|pass(?:word|code)|verification code|security code|recovery code|"
            + "api key|cvv|cvc|one[- ]time code)\\b|ओटीपी|पासवर्ड|पिन कोड|\\p{Nd}{4,}|@)");
    record Line(String text, int left, int top, int right, int bottom) {}
    record Box(int left, int top, int right, int bottom) {}
    enum State { FOUND, NO_MATCH, AMBIGUOUS, INVALID }
    record Result(State state, Box box) {}
    private static final Set<String> TIMER_LABELS = Set.of("timer", "timers", "टाइमर", "टाइमर्स");
    private ScreenTextTargets() {}

    private static String clean(String value) {
        if (value == null || value.length() > 180
            || value.codePoints().anyMatch(c -> Character.isISOControl(c)
                || Character.getType(c) == Character.FORMAT)) return "";
        return Normalizer.normalize(value, Normalizer.Form.NFKC)
            .toLowerCase(Locale.ROOT).strip().replaceAll("(?U)\\s+", " ");
    }

    private static boolean safe(String value) {
        return !value.isEmpty() && !SENSITIVE.matcher(value).find()
            && value.codePoints().anyMatch(Character::isLetter);
    }

    static boolean validQuery(String input) { return safe(clean(input)); }

    static Result find(String input, List<Line> lines, int width, int height) {
        String query = clean(input);
        if (!safe(query)) return new Result(State.INVALID, null);
        return findCanonical(Set.of(query), lines, width, height);
    }

    // A one-shot Buddy visual lookup must fail closed for a whole protected
    // image, not merely skip a private OCR line and return a neighbouring icon.
    // Called only by the selected-window target lookup, not generic photo OCR.
    static boolean unsafeWindowText(List<Line> lines) {
        if(lines==null || lines.size()>MAX_LINES)return true;
        StringBuilder joined=new StringBuilder();
        for(Line line:lines){
            if(line==null || !appendSafe(joined,line.text()))return true;
        }
        return privateAcrossLines(joined);
    }
    // OCR implementations may omit bounding boxes for some recognized text.
    // Check the full transient transcript too, locally; never return or log it.
    static boolean unsafeTranscript(String text) {
        if(text==null || text.length()>16384)return true;
        String[] lines=text.split("\\R",-1);
        if(lines.length>MAX_LINES)return true;
        StringBuilder joined=new StringBuilder();
        for(String line:lines)if(!appendSafe(joined,line))return true;
        return privateAcrossLines(joined);
    }
    private static final Pattern PROTECTED=Pattern.compile("(?iu)\\b(?:sign in|log in|checkout|payment method|biometrics?|recovery phrase|passkey)\\b|भुगतान");
    private static boolean privateLine(String text) {
        if(text==null || text.length()>180)return true;
        String normalized=clean(text);
        return (!text.isBlank() && normalized.isEmpty()) ||
            SENSITIVE.matcher(normalized).find() || PROTECTED.matcher(normalized).find();
    }
    // OCR may wrap a private phrase or a group of digits across short lines.
    // Join normalized bounded fragments transiently; a match suppresses the whole hint.
    // No recognition strings, match contents or counts escape this class.
    private static boolean appendSafe(StringBuilder joined,String line) {
        if(privateLine(line) || joined.length()+line.length()+1>16384)return false;
        if(joined.length()>0)joined.append(' ');
        joined.append(clean(line));return joined.length()<=16384;
    }
    private static final Pattern SPACED_PRIVATE = Pattern.compile(
        "(?iu)(?<![\\p{L}\\p{N}])(?:\\p{Nd}[ \\-]*){3}\\p{Nd}|\\b(?:verification|security|recovery|one[ -]?time)[ ]+(?:code|phrase)\\b|"
        +"\\b(?:log|sign)[ ]+in\\b|\\b(?:account|card)[ ]+number\\b|ओ[ .-]*टी[ .-]*पी|पिन[ ]+कोड|सत्यापन[ ]+कोड");
    private static boolean privateAcrossLines(CharSequence text) {
        // Both are necessary: the first catches wrapped sensitive multiword terms
        // (e.g. API / key); the strict digit guard also covers spaced Unicode codes.
        return SENSITIVE.matcher(text).find() || PROTECTED.matcher(text).find() || SPACED_PRIVATE.matcher(text).find();
    }
    // Associate independent text and glyph hypotheses only if the text centre
    // is inside the same visual affordance. Do not rank one over another.
    static boolean sameRegion(Box text,Box icon) {
        if(text==null || icon==null || text.left>=text.right || text.top>=text.bottom ||
            icon.left>=icon.right || icon.top>=icon.bottom)return false;
        long x=(long)text.left+text.right, y=(long)text.top+text.bottom;
        if(2L*icon.left>x || x>=2L*icon.right || 2L*icon.top>y || y>=2L*icon.bottom)return false;
        // A broad caption spanning two controls can have its centre on one of them.
        // Require at least 80% of *each* OCR dimension inside that control.
        long overlapX=(long)Math.min(text.right,icon.right)-Math.max(text.left,icon.left);
        long overlapY=(long)Math.min(text.bottom,icon.bottom)-Math.max(text.top,icon.top);
        return overlapX*5>=4*((long)text.right-text.left) && overlapY*5>=4*((long)text.bottom-text.top);
    }

    enum GuideState { PRIVATE, INCOMPLETE, AMBIGUOUS, CONFLICT, NO_MATCH, TEXT, SHAPE, BOTH }
    record Guide(GuideState state,Box box) {}
    /** Fuse independent hypotheses only for this single image. This has no input/action API.
     * A unique OCR line is not unique evidence if a matching line in the transient transcript
     * has no box, or if a crop cuts a second candidate in half. */
    static Guide fuse(String input,List<Line> lines,String transcript,int width,int height,Box shape,boolean multipleShapes) {
        if(unsafeWindowText(lines)||unsafeTranscript(transcript))return new Guide(GuideState.PRIVATE,null);
        if(multipleShapes)return new Guide(GuideState.AMBIGUOUS,null);
        String query=clean(input);
        if(!safe(query)||width<1||height<1)return new Guide(GuideState.INCOMPLETE,null);
        if(shape!=null && !inside(shape,width,height))return new Guide(GuideState.INCOMPLETE,null);
        int located=0;
        for(Line line:lines)if(query.equals(clean(line.text()))) {
            located++;
            if(!inside(new Box(line.left(),line.top(),line.right(),line.bottom()),width,height))
                return new Guide(GuideState.INCOMPLETE,null);
        }
        int reported=0;
        for(String row:transcript.split("\\R",-1))if(query.equals(clean(row)))reported++;
        if(reported!=located)return new Guide(GuideState.INCOMPLETE,null);
        Result text=findCanonical(Set.of(query),lines,width,height);
        return switch(text.state()) {
            case FOUND -> shape==null ? new Guide(GuideState.TEXT,text.box()) :
                sameRegion(text.box(),shape)?new Guide(GuideState.BOTH,text.box()):new Guide(GuideState.CONFLICT,null);
            case AMBIGUOUS -> new Guide(GuideState.AMBIGUOUS,null);
            case INVALID -> new Guide(GuideState.INCOMPLETE,null);
            case NO_MATCH -> new Guide(shape==null?GuideState.NO_MATCH:GuideState.SHAPE,shape);
        };
    }
    /** A color question needs measured button pixels on exactly this image. The words
     * "blue button" are neither evidence of color nor authorization. Never mark a
     * target on an OCR-only, conflicting, private, resized, or mismatched receipt. */
    static boolean colorRegion(Guide fused, Box face, int coverage,int seenWidth,int seenHeight,int width,int height) {
        if(fused==null || face==null || coverage<77 || coverage>100 || seenWidth!=width ||
            seenHeight!=height || !inside(face,width,height))return false;
        return switch(fused.state()) {
            case SHAPE -> face.equals(fused.box());
            case BOTH -> sameRegion(fused.box(),face);
            default -> false;
        };
    }

    private static boolean inside(Box box,int w,int h) {
        return box.left()>=0 && box.top()>=0 && box.right()<=w && box.bottom()<=h &&
            box.left()<box.right() && box.top()<box.bottom();
    }

    static Result findTimer(List<Line> lines, int width, int height) {
        return findCanonical(TIMER_LABELS, lines, width, height);
    }

    private static Result findCanonical(Set<String> queries, List<Line> lines, int width, int height) {
        if (lines == null || width < 1 || height < 1 || lines.size() > MAX_LINES) {
            return new Result(State.INVALID, null);
        }
        Box selected = null;
        for (Line line : lines) {
            if (line == null) continue;
            String normalized = clean(line.text);
            if (!safe(normalized) || !queries.contains(normalized)) continue;
            int left = Math.max(0, line.left), top = Math.max(0, line.top);
            int right = Math.min(width, line.right), bottom = Math.min(height, line.bottom);
            if (left >= right || top >= bottom) continue;
            Box candidate = new Box(left, top, right, bottom);
            if (selected == null) selected = candidate;
            else if (!selected.equals(candidate)) return new Result(State.AMBIGUOUS, null);
        }
        return selected == null ? new Result(State.NO_MATCH, null) : new Result(State.FOUND, selected);
    }
}
