package dev.arrow.phone;

/** Main-thread gate. Only activity request-code counters, never authorizations, survive recreation. */
final class CameraReviewGate {
    static final int FIRST = 0x4100, LAST = 0x7fff;
    static final long TIMEOUT_MS = 180_000;
    private int next, active = -1, generation;
    private long start;
    private boolean reviewing;

    CameraReviewGate(int next) {
        this.next = Math.max(FIRST, Math.min(next, LAST + 1));
    }
    int nextCode() { return next; }
    int begin(int scope, long now, boolean allowed) {
        if (!allowed || now < 0 || active != -1 || next > LAST) return -1;
        start = now;
        generation = scope;
        reviewing = false;
        return active = next++;
    }
    private boolean live(int scope, long now) {
        return active != -1 && scope == generation && now >= start && now - start < TIMEOUT_MS;
    }
    boolean matchesLaunch(int code) { return active == code && active >= FIRST && !reviewing; }
    boolean receive(int code, int scope, long now, boolean valid) {
        if (!matchesLaunch(code)) return false;
        if (!valid || !live(scope, now)) { clear(); return false; }
        reviewing = true;
        return true;
    }
    boolean canReview(int scope, long now) { return reviewing && live(scope, now); }
    boolean take(int scope, long now, boolean foreground) {
        boolean ok = foreground && canReview(scope, now);
        clear();
        return ok;
    }
    void clear() { active = -1; reviewing = false; }
    static boolean bounded(int width, int height, int bytes) {
        return width > 0 && height > 0 && width <= 2048 && height <= 2048
            && (long)width * height <= 1_048_576 && bytes > 0 && bytes <= 4_194_304;
    }
}
