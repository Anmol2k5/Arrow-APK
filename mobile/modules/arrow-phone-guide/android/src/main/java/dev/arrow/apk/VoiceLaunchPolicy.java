package dev.arrow.apk;

import java.util.UUID;
import java.net.URLEncoder;
import java.io.UnsupportedEncodingException;

/** Only local, closed command IDs. A spoken/model-supplied package, URI or class is never an ID. */
public final class VoiceLaunchPolicy {
  static final long PREVIEW_MS=15_000;
  static final String SHARE="share:";
  static boolean isShareText(String text) {
    if(text==null||text.length()<1||text.length()>480||space(text.codePointAt(0))||space(text.codePointBefore(text.length())))return false;
    for(int i=0;i<text.length();) {
      int cp=text.codePointAt(i),type=Character.getType(cp);
      if(Character.isISOControl(cp)||type==Character.FORMAT||type==Character.LINE_SEPARATOR||
          type==Character.PARAGRAPH_SEPARATOR||type==Character.SURROGATE)return false;
      i+=Character.charCount(cp);
    }
    return true;
  }
  static final String YOUTUBE="com.google.android.youtube";
  // Current public app certificate hashes from youtube.com/.well-known/assetlinks.json.
  // Search uses no network to check pins and fails closed if YouTube changes signing identity.
  static boolean youtubeSigner(String sha) {
    return "3d7a1223019aa39d9ea0e3436ab7c0896bfb4fb679f4de5fe7c23f326c8f994a".equals(sha)
        || "7fd2cea30c3a6022eb29419ce8f6f92ce8a4bd35b0cc879ed3cca6cbf5e9992d".equals(sha)
        || "5aad2bee6db95d17e05a08d7d1e64c10a1511879154483916b6ae6c7fd9cb0c6".equals(sha);
  }
  private static boolean space(int c) {return Character.isWhitespace(c)||Character.isSpaceChar(c);}
  static final String CHROME="com.android.chrome";
  static String chromeURL(String query) {
    return "https://www.google.com/search?q="+encodedSearch(query);
  }
  static String youtubeURL(String query) {
    return "https://www.youtube.com/results?search_query="+encodedSearch(query);
  }
  private static String encodedSearch(String query) {
    if(query==null||query.isEmpty()||query.length()>100||space(query.codePointAt(0))||space(query.codePointBefore(query.length())))
      throw new IllegalArgumentException("Invalid search.");
    for(int i=0;i<query.length();) {
      int cp=query.codePointAt(i),type=Character.getType(cp);
      if(Character.isISOControl(cp)||type==Character.FORMAT||type==Character.LINE_SEPARATOR||
          type==Character.PARAGRAPH_SEPARATOR||type==Character.SURROGATE)throw new IllegalArgumentException("Invalid search.");
      i+=Character.charCount(cp);
    }
    try {return URLEncoder.encode(query,"UTF-8").replace("+","%20");}
    catch(UnsupportedEncodingException impossible) {throw new IllegalStateException(impossible);}
  }
  static final String PICKED="picked:", INFO="app-info:";
  static boolean appFilter(String name) {
    return name!=null && name.length()<=48 && name.matches("[\\p{L}\\p{N}][\\p{L}\\p{M}\\p{N} +'-]*")
        && name.equals(name.trim());
  }
  static boolean fixed(String target) {
    return "camera".equals(target) || "video-camera".equals(target) || "settings".equals(target)
        || "bluetooth-settings".equals(target) || "wifi-settings".equals(target)
        || "display-settings".equals(target) || "battery-settings".equals(target)
        || "youtube".equals(target) || "calculator".equals(target);
  }
  static String cleanLabel(CharSequence raw) {
    if(raw==null) return "";
    StringBuilder b=new StringBuilder();
    raw.toString().codePoints().limit(256).forEach(c->{
      if (Character.isISOControl(c) || Character.getType(c)==Character.FORMAT ||
          Character.isSpaceChar(c) || Character.isWhitespace(c)) {
        if(b.length()>0 && b.charAt(b.length()-1)!=' ' && b.length()<64) b.append(' ');
      } else if(b.length()+Character.charCount(c)<=64) b.appendCodePoint(c);
    });
    return b.toString().trim();
  }
  /** One chosen app for the current Arrow session; replacement revokes its old ID. */
  static final class Selection<T> {
    private String id;
    private T value;
    private final String prefix;
    Selection(){this(PICKED);}
    Selection(String prefix){this.prefix=prefix;}
    String set(T value) {
      if(value==null) throw new IllegalArgumentException();
      id=UUID.randomUUID().toString(); this.value=value; return prefix+id;
    }
    T get(String target) {
      return id!=null && ((prefix+id).equals(target)||(PICKED.equals(prefix)&&(INFO+id).equals(target))) ? value:null;
    }
    void clear() { id=null; value=null; }
  }
  /** In-memory one-use capability, tested without Android. Consume on every matching attempt. */
  static final class Tickets<T> {
    private String token; private T value; private Object owner; private long created;
    String issue(T value,Object owner,long now) {
      if(value==null||owner==null) throw new IllegalArgumentException();
      this.token=UUID.randomUUID().toString();this.value=value;this.owner=owner;this.created=now;
      return token;
    }
    T take(String candidate,Object activeOwner,long now) {
      if(token==null||!token.equals(candidate)) return null;
      T v=value; boolean valid=owner==activeOwner && now>=created && now-created<PREVIEW_MS;
      clear();return valid?v:null;
    }
    boolean matches(String candidate) {return token!=null&&token.equals(candidate);}
    void clear() {token=null;value=null;owner=null;created=0;}
  }
}
