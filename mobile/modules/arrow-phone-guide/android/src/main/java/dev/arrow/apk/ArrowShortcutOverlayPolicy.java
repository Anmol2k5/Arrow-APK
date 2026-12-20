package dev.arrow.apk;

/** The window lease is temporary and monotonic; never restore it after process/task death. */
public final class ArrowShortcutOverlayPolicy {
    static final long MAX_MS = 10 * 60_000L;

    static String remaining(long start, long now) {
        long seconds = Math.max(0, MAX_MS - Math.max(0, now - start) + 999) / 1000;
        return seconds / 60 + ":" + (seconds % 60 < 10 ? "0" : "") + seconds % 60;
    }

    static boolean valid(long start, long now, boolean granted, boolean interactive, boolean locked) {
        return granted && interactive && !locked && start >= 0 && now >= start && now - start < MAX_MS;
    }

    static boolean mayShow(long start, long now, boolean granted, boolean interactive,
                           boolean locked, boolean arrowVisible) {
        return valid(start, now, granted, interactive, locked) && !arrowVisible;
    }
}
