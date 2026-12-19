package dev.arrow.apk.clipboard;

import java.util.UUID;
import java.util.regex.Pattern;

/** One in-process plain-text answer. No raw answer goes in the Intent, Bundle, disk, logs or clipboard. */
public final class ReadingCardSession {
  static final long LIFETIME = 5 * 60_000L;
  private static final Pattern SECRET = Pattern.compile(
    "(?i)-----BEGIN [^\\n-]{0,40}PRIVATE KEY-----|\\b(?:sk-(?:proj-|ant-)?[a-z0-9_-]{20,}|gh[pousr]_[a-z0-9_]{20,}|github_pat_[a-z0-9_]{20,}|AIza[a-z0-9_-]{30,})|\\bBearer[ \\t]+[a-z0-9_~.+/=:-]{16,}|(?:password|passcode|otp|api[_ -]?key|access[_ -]?token)\\s*[:=]\\s*\\S+"
  );
  private String token;
  private String text;
  private long created;
  public synchronized String open(String value, long now) {
    if (value == null || value.length() > 8_000 || value.trim().isEmpty() || now < 0 ||
        SECRET.matcher(value).find()) throw new IllegalArgumentException("This answer cannot be opened as a reading card.");
    for (int i=0; i<value.length(); i++) {
      char c=value.charAt(i);
      if (Character.isISOControl(c) && c!='\n' && c!='\r' && c!='\t') throw new IllegalArgumentException("Unsupported text.");
    }
    token = UUID.randomUUID().toString(); text=value; created=now; return token;
  }
  public synchronized String read(String candidate, long now) {
    if (now < created || now-created >= LIFETIME) { clear(); return null; }
    return token != null && token.equals(candidate) ? text : null;
  }
  public synchronized long remaining(String candidate, long now) {
    return read(candidate, now) != null ? LIFETIME-(now-created) : 0;
  }
  public synchronized void close(String candidate) {
    if (token != null && token.equals(candidate)) clear();
  }
  private void clear() { token=null; text=null; created=0; }
}
