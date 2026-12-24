package dev.arrow.apk;

/** One explicit, foreground-only handoff. No URL, prompt, credentials or sharing grants. */
final class JoyrideGate {
    static final String PACKAGE = "inc.fun.joyride";
    static final String ACTIVITY = PACKAGE + ".MainActivity";
    // Public release v0.1.27, not the debug or a repackaged build. See docs/joyride.md.
    static final String SIGNER = "bf5430584f54e580650952a9a5a4607088b62db7576233024f5404924798f510";
    static final long TTL_MS = 30_000;

    static boolean trusted(String pkg, String name, String digest, long version, boolean usable) {
        return usable && version >= 28 && PACKAGE.equals(pkg) && ACTIVITY.equals(name) && SIGNER.equals(digest);
    }

    private final long issued, epoch, version;
    private final String token;
    private boolean spent;

    JoyrideGate(long issued, long epoch, long version, String token) {
        this.issued = issued;
        this.epoch = epoch;
        this.version = version;
        this.token = token;
    }

    boolean take(long now, long currentEpoch, long installed, String id, boolean foreground) {
        if (spent) return false;
        spent = true;
        return foreground && now >= issued && now - issued < TTL_MS && epoch == currentEpoch
            && installed >= 28 && installed == version && token.equals(id);
    }
}
