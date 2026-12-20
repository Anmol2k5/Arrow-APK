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
