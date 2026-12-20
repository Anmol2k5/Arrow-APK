package dev.arrow.calccheck;

/** A short lived, single task receipt. No disk, generic expressions, snapshots, or personal data. */
public final class CalculatorReceipt {
    private String id;
    private String state = "idle";
    private long deadline;
    private static final long LIFETIME = 120_000L;

    public synchronized void start(String ticket, long now) {
        if (ticket == null || !ticket.matches("[0-9a-f-]{36}") || now < 0) throw new IllegalArgumentException();
        id = ticket;
        deadline = now + LIFETIME;
        state = "pending";
    }
    public synchronized String read(String ticket, long now) {
        if (ticket == null || !ticket.equals(id)) return "idle";
        if (now >= deadline || now < deadline - LIFETIME) {
            state = "expired";
        }
        return state;
    }
    public synchronized boolean pending(String ticket, long now) { return "pending".equals(read(ticket, now)); }
    public synchronized void finish(String ticket, long now, boolean valid, String expression, String displayed) {
        if (!pending(ticket, now)) return;
        state = valid && "125 × 8".equals(expression) && "1000".equals(displayed) ? "verified" : "unverified";
    }
    public synchronized void cancel(String ticket) {
        if (ticket != null && ticket.equals(id) && "pending".equals(state)) state = "cancelled";
    }
}
