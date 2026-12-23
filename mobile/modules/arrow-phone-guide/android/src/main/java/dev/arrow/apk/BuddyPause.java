package dev.arrow.apk;

import java.util.Locale;

/** One explicit media pause. Never toggle playback or retry after sending a key. */
final class BuddyPause {
    enum Decision { WAIT, SEND, QUIET, NO_MEDIA, UNVERIFIED, CANCELLED }
    private final long released;
    private long sent = -1, since = -1;
    private boolean ended;

    BuddyPause(long released) { this.released = released; }

    static boolean requested(String phrase) {
        if (phrase==null) return false;
        String command=phrase.toLowerCase(Locale.ROOT);
        for (String prefix : new String[]{"now ","ab ","अब "}) {
            if (command.startsWith(prefix)) { command=command.substring(prefix.length()); break; }
        }
        return switch (command) {
            case "pause", "pause it", "pause video", "pause the video", "pause music",
                 "pause playback", "pause media", "pause karo", "pause kar do",
                 "video pause karo", "गाना रोको", "वीडियो रोको", "पॉज़ करो", "पॉज करो" -> true;
            default -> false;
        };
    }

    Decision sample(long now, boolean allowed, boolean playing) {
        if (ended || !allowed || now < released || now < sent) return finish(Decision.CANCELLED);
        if (sent < 0) {
            // Speech focus can temporarily silence the player. Give it time to resume.
            if (now-released >= 2800) return finish(Decision.NO_MEDIA);
            if (!playing) since = -1;
            else if (since < 0) since = now;
            if (since < 0 || now-since < 200 || now-released < 1000) return Decision.WAIT;
            sent = now;
            since = -1;
            return Decision.SEND;
        }
        if (now-sent >= 2500) return finish(Decision.UNVERIFIED);
        if (playing) since = -1;
        else if (since < 0) since = now;
        else if (now-since >= 450) return finish(Decision.QUIET);
        return Decision.WAIT;
    }

    private Decision finish(Decision result) {
        ended = true;
        return result;
    }
}
