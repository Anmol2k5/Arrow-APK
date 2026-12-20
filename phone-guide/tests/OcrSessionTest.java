package dev.arrow.phone;

public final class OcrSessionTest {
    public static void main(String[] args) {
        final OcrSession s = new OcrSession();
        check(!s.busy() && !s.visibleWork(), "initially idle");
        long first = s.begin();
        check(first != 0 && s.busy() && s.visibleWork(), "start first job");
        check(s.begin() == 0, "no second concurrent OCR job");
        check(!s.finish(0) && s.busy(), "invalid callback cannot release active work");
        check(!s.finish(first + 1) && s.busy(), "unrelated callback cannot release work");
        s.invalidate();  // Selection changed or activity paused.
        check(!s.visibleWork() && s.busy(), "stale job stays bounded until model callback");
        check(!s.finish(first) && !s.busy(), "stale result dropped and slot released");
        final long second = s.begin();
        check(second != 0 && second != first, "new request has a unique ticket");
        check(!s.finish(first) && s.busy(), "late duplicate must not affect a new crop");
        check(s.finish(second) && !s.busy(), "current crop result publishes once");
        check(!s.finish(second), "duplicate result is dropped");
        s.invalidate();
        check(s.begin() > second, "changing selection while idle allows a new read");
        System.out.println("OCR foreground, stale-selection, and duplicate callback policy passed.");
    }

    private static void check(boolean value, String description) {
        if (!value) throw new AssertionError(description);
    }
}
