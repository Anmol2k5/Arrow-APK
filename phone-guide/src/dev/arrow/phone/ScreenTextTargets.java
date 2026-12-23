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
        for(Line line:lines)if(line==null || privateLine(line.text()))return true;
        return false;
    }
    // OCR implementations may omit bounding boxes for some recognized text.
    // Check the full transient transcript too, locally; never return or log it.
    static boolean unsafeTranscript(String text) {
        if(text==null || text.length()>16384)return true;
        String[] lines=text.split("\\R",-1);
        if(lines.length>MAX_LINES)return true;
        for(String line:lines)if(privateLine(line))return true;
        return false;
    }
    private static final Pattern PROTECTED=Pattern.compile("(?iu)\\b(?:sign in|log in|checkout|payment method|biometrics?|recovery phrase|passkey)\\b|भुगतान");
    private static boolean privateLine(String text) {
        if(text==null || text.length()>180)return true;
        String normalized=clean(text);
        return (!text.isBlank() && normalized.isEmpty()) ||
            SENSITIVE.matcher(normalized).find() || PROTECTED.matcher(normalized).find();
    }
    // Associate independent text and glyph hypotheses only if the text centre
    // is inside the same visual affordance. Do not rank one over another.
    static boolean sameRegion(Box text,Box icon) {
        if(text==null || icon==null || text.left>=text.right || text.top>=text.bottom ||
            icon.left>=icon.right || icon.top>=icon.bottom)return false;
        long x=(long)text.left+text.right, y=(long)text.top+text.bottom;
        return 2L*icon.left<=x && x<2L*icon.right && 2L*icon.top<=y && y<2L*icon.bottom;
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
