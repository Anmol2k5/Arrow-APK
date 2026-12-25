package dev.arrow.apk;

/** Observation only after a named destination/query/result-check review. Permit just one
 * four-second verifier for the stable destination window; never resend an intent or
 * move the inspection into a replacement window. All time is monotonic milliseconds. */
final class BuddyCheckedTransfer {
 enum Gate { WAIT, OPEN, CHECK, END }
 private final long started;
 private int window=-1;
 private long seen=-1,opened=-1,latest;
 private boolean ended;
 BuddyCheckedTransfer(long at){started=latest=at;}
 Gate sample(long now,int id){
  if(ended||started<0||now<latest||now-started>=8000||opened>=0&&(now-opened>=4000||id!=window)){
   ended=true;return Gate.END;
  }
  latest=now;
  if(opened>=0)return Gate.CHECK;
  if(id<0||id!=window){window=id;seen=now;return Gate.WAIT;}
  if(seen<0||now-seen<500)return Gate.WAIT;
  opened=now;return Gate.OPEN;
 }
 boolean finish(long now,int id){boolean ok=sample(now,id)==Gate.CHECK;ended=true;return ok;}
}
