package dev.arrow.apk.clipboard;
import java.io.*;
import java.nio.charset.StandardCharsets;
public final class TextAttachmentTest {
  static String read(byte[] bytes) throws Exception {return TextAttachment.decode(new ByteArrayInputStream(bytes));}
  static void fail(byte[] bytes){try{read(bytes);throw new AssertionError("accepted invalid");}catch(Exception expected){}}
  public static void main(String[] args) throws Exception {
    assert read("\uFEFFनमस्ते\r\n  two\t".getBytes(StandardCharsets.UTF_8)).equals("नमस्ते\r\n  two\t");
    assert read("a".repeat(4000).getBytes(StandardCharsets.UTF_8)).length()==4000;
    fail(new byte[] {(byte)0xc0,(byte)0x80}); fail(new byte[] {(byte)0xff,(byte)0xfe,33,0});
    fail(new byte[16001]); fail("x".repeat(4001).getBytes(StandardCharsets.UTF_8));fail(" \t".getBytes());
    fail("hello\u0000there".getBytes());fail("\u202Ehidden".getBytes(StandardCharsets.UTF_8));
    System.out.println("Bounded text import: UTF-8, BOM, exact contents, caps, invalid and binary inputs verified.");
  }
}
