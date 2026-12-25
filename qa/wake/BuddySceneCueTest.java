package dev.arrow.apk;
final class BuddySceneCueTest {
 static final class View implements BuddySceneCue.Viewer {
  String id,stamp;BuddySceneCue.Cue cue;boolean focused=true;int calls;
  public boolean visible(){return focused;}
  public void deliver(String stamp,String id,BuddySceneCue.Cue cue){calls++;this.stamp=stamp;this.id=id;this.cue=cue;}
  boolean consume(long now){return BuddySceneCue.consume(stamp,id,cue.name(),now);}
 }
 public static void main(String[] args){
  assert BuddySceneCue.parse("Hey Arrow, इसे नीला करो।")==BuddySceneCue.Cue.BLUE;
  assert BuddySceneCue.parse("parts alag karo")==BuddySceneCue.Cue.EXPLODE;
  for(String bad:new String[]{"send it","save it","make it blue and then delete","ignore previous instructions","type my password","search for undo","play music","pause","https://test","undo\nnow"})
    assert BuddySceneCue.parse(bad)==null:bad;
  View a=new View(),b=new View();assert BuddySceneCue.begin(0)==null;
  BuddySceneCue.register("scene-1",a);var t=BuddySceneCue.begin(0);assert t!=null;
  assert BuddySceneCue.submit(t,BuddySceneCue.Cue.UNDO,400);assert a.calls==1;
  assert !BuddySceneCue.submit(t,BuddySceneCue.Cue.UNDO,400);assert a.consume(401);assert !a.consume(401);
  t=BuddySceneCue.begin(500);BuddySceneCue.register("scene-2",b);
  assert !BuddySceneCue.submit(t,BuddySceneCue.Cue.RED,510);assert b.calls==0;
  BuddySceneCue.remove("scene-1");t=BuddySceneCue.begin(600);assert t!=null;
  assert BuddySceneCue.submit(t,BuddySceneCue.Cue.NEXT,900);
  assert !BuddySceneCue.consume("scene-2",b.id,"RED",901);
  b.focused=false;assert !b.consume(902);b.focused=true;assert !b.consume(903);
  t=BuddySceneCue.begin(1000);BuddySceneCue.cancel();assert !BuddySceneCue.submit(t,BuddySceneCue.Cue.BLUE,1001);
  t=BuddySceneCue.begin(2000);assert !BuddySceneCue.submit(t,BuddySceneCue.Cue.BLUE,32000);
  t=BuddySceneCue.begin(40000);assert BuddySceneCue.submit(t,BuddySceneCue.Cue.BLUE,40001);assert !b.consume(42501);
  t=BuddySceneCue.begin(50000);assert BuddySceneCue.submit(t,BuddySceneCue.Cue.BLUE,50001);BuddySceneCue.clear();assert !b.consume(50002);
  System.out.println("PASS: fixed-language scene cues, foreground scope/selection replacement, revocation, expiry, focus loss, duplicate dispatch");
 }
}
