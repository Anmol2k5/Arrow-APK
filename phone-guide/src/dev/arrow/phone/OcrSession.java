package dev.arrow.phone;

/** Main-thread-owned lifecycle policy. A canceled job can finish but never publish. */
final class OcrSession {
    private long next, active, publishable;

    long begin() {
        if (active != 0) return 0;
        active = ++next;
        publishable = active;
        return active;
    }

    void invalidate() { publishable = 0; }
    boolean busy() { return active != 0; }
    boolean visibleWork() { return publishable != 0; }

    boolean finish(long ticket) {
        if (ticket == 0 || active != ticket) return false;
        boolean publish = publishable == ticket;
        active = publishable = 0;
        return publish;
    }
}
