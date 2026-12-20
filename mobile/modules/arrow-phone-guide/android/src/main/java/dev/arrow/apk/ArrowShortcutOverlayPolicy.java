package dev.arrow.apk;

/** The window lease is temporary and monotonic; never restore it after process/task death. */
public final class ArrowShortcutOverlayPolicy {
    static final long MAX_MS = 10 * 60_000L;

    static boolean valid(long start, long now, boolean granted, boolean interactive, boolean locked) {
        return granted && interactive && !locked && start >= 0 && now >= start && now - start < MAX_MS;
    }

    static boolean mayShow(long start, long now, boolean granted, boolean interactive,
                           boolean locked, boolean arrowVisible) {
        return valid(start, now, granted, interactive, locked) && !arrowVisible;
    }
}
