package dev.arrow.apk;

import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.Map;
import java.util.Objects;

/**
 * In-process control surface for *already running* assistant owners only. Not a broadcast,
 * intent, binder, grant or start API. An owner supplies immutable, non-text enum metadata.
 * Owner registration and UI commands run on Android's main thread. No persisted session.
 */
public final class ArrowIslandSessions {
    private ArrowIslandSessions() {}

    public enum Source { WAKE, VOICE, TASK }
    public enum Phase {
        STARTING("Starting"), WAKE_ENABLED("Wake word on"), LISTENING("Listening"), THINKING("Thinking"),
        SPEAKING("Speaking"), READING_SCREEN("Reading screen"), PLANNING("Planning"),
        EXECUTING("Running step"), VERIFYING("Checking result"), RECOVERING("Needs another route"),
        WAITING_CONFIRMATION("Waiting for review"), PAUSED("Paused"), COMPLETE("Plan steps finished");
        public final String label;
        Phase(String label) { this.label = label; }
    }
    public interface Controls {
        void stop();
        default void pause() {}
        default void resume() {}
    }
    private static final Map<Source, Lease> owners = new EnumMap<>(Source.class);
    private static long revision, stopEpoch;
    private static final Set<Runnable> stopListeners = new LinkedHashSet<>();
    /** Native-to-JS cancellation only. Never carries user content or starts a session. */
    public static synchronized void addStopListener(Runnable r) { stopListeners.add(Objects.requireNonNull(r)); }
    public static synchronized void removeStopListener(Runnable r) { stopListeners.remove(r); }
    public static synchronized long stopEpoch() { return stopEpoch; }
    private static boolean stopping;

    /** No service, permission or microphone is started here. Only owners may register. */
    public static synchronized Lease register(Source source, Phase phase, Controls controls, boolean canPause) {
        Objects.requireNonNull(source); Objects.requireNonNull(phase); Objects.requireNonNull(controls);
        if (stopping || owners.containsKey(source)) throw new IllegalStateException("Owner already active or stopping");
        Lease lease = new Lease(source, phase, controls, canPause);
        owners.put(source, lease); revision++;
        return lease;
    }
    /** Passive counters. Only actual lifecycle receipts populate these; these objects cannot
     * execute a step, acquire a grant or authorize input. No identifiers or text fields. */
    public static final class ReviewCounts {
        public final int proposed, approved, dispatched, verified;
        public ReviewCounts() { this(0,0,0,0); }
        private ReviewCounts(int p,int a,int d,int v) {
            if (p>3 || a>p || d>a || v>d || v<0) throw new IllegalArgumentException("Invalid review counts");
            proposed=p; approved=a; dispatched=d; verified=v;
        }
        public ReviewCounts proposed() { return new ReviewCounts(proposed+1,approved,dispatched,verified); }
        public ReviewCounts approved() { return new ReviewCounts(proposed,approved+1,dispatched,verified); }
        public ReviewCounts dispatched() { return new ReviewCounts(proposed,approved,dispatched+1,verified); }
        public ReviewCounts verified() { return new ReviewCounts(proposed,approved,dispatched,verified+1); }
        public String summary() { return proposed+" proposed · "+approved+" approved · "+dispatched+" dispatched · "+verified+" verified"; }
    }

    public static final class Lease implements AutoCloseable {
        private final Source source;
        private Phase phase;
        private int meter = -1;
        private ReviewCounts reviews;
        private Controls controls;
        private final boolean canPause;
        private Lease(Source source, Phase phase, Controls controls, boolean canPause) {
            this.source = source; this.phase = phase; this.controls = controls; this.canPause = canPause;
        }
        public void update(Phase value) {
            synchronized (ArrowIslandSessions.class) {
                if (owners.get(source) == this && value != phase) {
                    phase = Objects.requireNonNull(value); meter = -1; revision++;
                }
            }
        }
        /** Merely presentation. Makes no transition and does not invalidate a pending Stop. */
        public void reviews(ReviewCounts value) {
            synchronized (ArrowIslandSessions.class) {
                if (source == Source.TASK && owners.get(source) == this) reviews=value;
            }
        }
        /** Optional coarse energy of a *real* sample. Nothing retained after phase transition. */
        public void meter(int bands) {
            synchronized (ArrowIslandSessions.class) {
                if (owners.get(source) == this && (phase == Phase.WAKE_ENABLED || phase == Phase.LISTENING))
                    meter = bands >= 0 && bands <= 4 ? bands : -1;
            }
        }
        @Override public void close() {
            synchronized (ArrowIslandSessions.class) {
                if (owners.get(source) == this) { owners.remove(source); revision++; }
                meter = -1; reviews = null; controls = null;
            }
        }
    }
    /** Public presentation contains no task text, package names, recordings or captions. */
    public static final class Snapshot {
        public final Phase phase;
        public final boolean canPause;
        public final int active;
        public final int meter;
        public final ReviewCounts reviews;
        private final long revision;
        private final Lease owner;
        private Snapshot(Lease owner, int active, long revision) {
            this.owner = owner; this.active = active; this.revision = revision;
            phase = owner == null ? null : owner.phase;
            meter = owner == null ? -1 : owner.meter;
            reviews = owner == null ? null : owner.reviews;
            canPause = owner != null && owner.canPause;
        }
    }
    public static synchronized Snapshot snapshot() {
        Lease owner = owners.get(Source.TASK);
        if (owner == null) owner = owners.get(Source.VOICE);
        if (owner == null) owner = owners.get(Source.WAKE);
        return new Snapshot(owner, owners.size(), revision);
    }
    /** An old button may never pause/resume a replacement owner. Never assume a transition succeeded. */
    public static synchronized boolean setPaused(Snapshot seen, boolean pause) {
        if (seen == null || seen.owner == null || seen.revision != revision || stopping ||
                owners.get(seen.owner.source) != seen.owner || !seen.canPause ||
                (pause == (seen.phase == Phase.PAUSED))) return false;
        // Invalidate double taps even if the owner will acknowledge asynchronously.
        revision++;
        if (pause) seen.owner.controls.pause(); else seen.owner.controls.resume();
        return true;
    }
    /** Best effort across owners: a failing component cannot prevent cancellation of the others. */
    public static synchronized void stopAll() {
        if (stopping) return;
        stopping = true; revision++; stopEpoch++;
        try {
            // Snapshot live owners before callbacks: cancellation cannot affect a future owner.
            Lease[] active = owners.values().toArray(new Lease[0]);
            for (Runnable listener : stopListeners.toArray(new Runnable[0])) {
                try { listener.run(); } catch (RuntimeException ignored) {}
            }
            for (Lease lease : active) {
                Controls operation = lease.controls;
                // The owner acknowledges actual teardown with close(). A failed stop stays visible.
                if (operation != null) try { operation.stop(); } catch (RuntimeException ignored) {}
            }
        } finally { stopping = false; }
    }
}
