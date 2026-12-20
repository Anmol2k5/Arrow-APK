package dev.arrow.apk.clipboard;

public final class ReadingCardSessionTest {
  private static void reject(ReadingCardSession s,String value){try{s.open(value,20);throw new AssertionError();}catch(IllegalArgumentException expected){}}
  public static void main(String[] args) {
    ReadingCardSession s=new ReadingCardSession();
    String first=s.open("Selected answer\nदूसरी पंक्ति", 12L);
    assert s.read("other",16L)==null && s.read(null,16L)==null;
    assert s.read(first,16L).startsWith("Selected");
    // A new view during orientation, split resizing or theme recreation reads the same exact session,
    // never consumes the ticket and never moves its original elapsed-time deadline.
    assert s.read(first,18L).equals(s.read(first,23L));
    assert s.remaining(first,23L)==ReadingCardSession.LIFETIME-11;
    String second=s.open("Use split screen",20L); assert !first.equals(second);
    s.close(first); assert s.read(first,20L)==null && s.read(second,20L)!=null;
    assert s.remaining(second,20L)==ReadingCardSession.LIFETIME;
    assert s.remaining(second,20L+ReadingCardSession.LIFETIME-1)==1;
    assert s.read(second,20L+ReadingCardSession.LIFETIME)==null;
    reject(s," ");reject(s,"xx\u0000xx");reject(s,"x".repeat(8_001));reject(s,"access_token = TEST_EXAMPLE");
    String last=s.open("A".repeat(8_000),40L);s.close(last);assert s.read(last,41L)==null;
    last=s.open("local",41L);assert s.read(last,40L)==null;
    assert new ReadingCardSession().read(last,41L)==null;
    System.out.println("Reading card ticket, expiry, replacement, clearing, input bounds and process reset passed.");
  }
}
