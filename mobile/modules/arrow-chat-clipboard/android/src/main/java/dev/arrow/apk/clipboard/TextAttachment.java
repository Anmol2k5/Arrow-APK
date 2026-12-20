package dev.arrow.apk.clipboard;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/** Raw UTF-8 plain text only. The size advertised by a picker is never trusted. */
public final class TextAttachment {
  static final int MAX_BYTES=16_000, MAX_CHARS=4_000;
  public static String decode(InputStream stream) throws IOException {
    ByteArrayOutputStream out=new ByteArrayOutputStream(); byte[] buf=new byte[2048];
    while(out.size()<=MAX_BYTES){
      int n=stream.read(buf,0,Math.min(buf.length,MAX_BYTES+1-out.size()));
      if(n<0)break;
      if(n==0)throw new IOException("Unexpected empty read.");
      out.write(buf,0,n);
    }
    if(out.size()>MAX_BYTES)throw new IOException("File exceeds the byte limit.");
    String text=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
      .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(out.toByteArray())).toString();
    if(text.startsWith("\ufeff"))text=text.substring(1);
    if(text.length()>MAX_CHARS || text.trim().isEmpty())throw new IOException("File exceeds draft limits or is blank.");
    for(int i=0;i<text.length();i++){
      char c=text.charAt(i);
      if((Character.isISOControl(c)&&c!='\t'&&c!='\r'&&c!='\n') || c=='\u202e' || c=='\u202d' || c=='\u202b' || c=='\u202a' || c=='\u202c' || (c>='\u2066'&&c<='\u2069'))
        throw new IOException("Unsupported text controls.");
    }
    return text;
  }
}
