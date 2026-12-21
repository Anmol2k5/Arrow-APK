package dev.arrow.apk;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Pure limits for untrusted camera and picker output. */
final class AgentMediaPolicy {
    static final int LIMIT = 24 * 1024 * 1024, SIDE = 2048;
    static final long REVIEW_MS = 180_000L;
    private int current;
    private long start;

    boolean begin(int code, long now) {
        if (current != 0 || code <= 0 || now < 0) return false;
        start = now;
        current = code;
        return true;
    }

    boolean receive(int code, long now) {
        if (current == 0 || code != current) return false;
        current = 0;
        return now >= start && now - start < REVIEW_MS;
    }

    // Voice/UI may suggest an entry point, never a shutter, save or send operation.
    static boolean knownEntry(String entry) {
        return "capture".equals(entry) || "front-camera".equals(entry) || "rear-camera".equals(entry) || "pick".equals(entry) || "review".equals(entry);
    }

    /** One photo, accepted only after the visible camera produces a preview and the user taps. */
    static final class LensCapture {
        private static final long LIVE_MS = 90_000L, SHOT_MS = 8_000L;
        private final long opened;
        private long expiry;
        private int lensEpoch;
        private int stage; // opening, live, shutter requested, image claimed, closed

        LensCapture(long now) { opened=now; expiry=now+LIVE_MS; }
        boolean live(long now) { return stage<4 && now>=opened && now<expiry; }
        long remaining(long now) { return Math.max(0,expiry-now); }
        int lensEpoch() { return lensEpoch; }
        boolean switchLens(long now) {
            if(stage!=1 || !live(now)) return false;
            // Switching consumes the live frame without extending the original deadline.
            stage=0; lensEpoch++; return true;
        }
        boolean previewFrame(int epoch,long now) {
            if(epoch!=lensEpoch || stage!=0 || !live(now)) return false;
            stage=1; return true;
        }
        boolean shutter(long now) {
            if(stage!=1 || !live(now)) return false;
            stage=2; expiry=Math.min(expiry,now+SHOT_MS); return true;
        }
        boolean claimImage(long now) {
            if(stage!=2 || !live(now)) return false;
            stage=3; return true;
        }
        boolean complete(long now) {
            if(stage!=3 || !live(now)) return false;
            stop(); return true;
        }
        void stop() { stage=4; }
    }

    // For JPEG, Camera2 uses clockwise rotation; Android Display returns the
    // opposite of OrientationEventListener's angle used in the camera docs.
    static int jpegRotation(boolean rear,int sensorDegrees,int displayDegrees) {
        return Math.floorMod(sensorDegrees+(rear?-displayDegrees:displayDegrees),360);
    }

    static int[] fitPreview(int sourceWidth,int sourceHeight,int maxWidth,int maxHeight,
        int sensorDegrees,int displayDegrees) {
        boolean swap=Math.floorMod(sensorDegrees-displayDegrees,180)!=0;
        int w=swap?sourceHeight:sourceWidth, h=swap?sourceWidth:sourceHeight;
        double scale=Math.min(maxWidth/(double)w,maxHeight/(double)h);
        return new int[]{Math.max(1,(int)Math.floor(w*scale)),Math.max(1,(int)Math.floor(h*scale))};
    }

    static boolean matchesCopy(InputStream input, byte[] expected) throws IOException {
        if (input == null || expected == null || expected.length == 0 || expected.length > LIMIT) return false;
        try (InputStream in = input) {
            byte[] chunk = new byte[32768];
            int at = 0, n;
            while ((n = in.read(chunk)) != -1) {
                if (n <= 0 || n > expected.length - at || Thread.currentThread().isInterrupted()) return false;
                for (int i = 0; i < n; i++) if (chunk[i] != expected[at+i]) return false;
                at += n;
            }
            return at == expected.length;
        }
    }

    static int[] target(int w, int h) throws IOException {
        if (w < 1 || h < 1 || (long) w * h > 100_000_000L || Math.max(w, h) > 20_000)
            throw new IOException("Unsupported dimensions");
        int longest = Math.max(w, h);
        if (longest <= SIDE) return new int[] {w, h};
        return new int[] {Math.max(1,w * SIDE / longest), Math.max(1,h * SIDE / longest)};
    }

    static byte[] read(InputStream in) throws IOException {
        if (in == null) throw new IOException("No image");
        try (InputStream stream = in) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buf = new byte[32768];
            int count;
            while ((count = stream.read(buf)) != -1) {
                if (count <= 0 || bytes.size() + count > LIMIT || Thread.currentThread().isInterrupted())
                    throw new IOException("Unreadable image");
                bytes.write(buf, 0, count);
            }
            if (bytes.size() == 0) throw new IOException("Empty image");
            return bytes.toByteArray();
        }
    }
}
