package dev.arrow.apk;

import java.text.Normalizer;
import java.util.regex.Pattern;

/** Inert, memory-only text transfer. Not an approval to send anything or control a phone. */
final class ReviewedVoiceGoal {
 static final ReviewedVoiceGoal LOCAL=new ReviewedVoiceGoal();
 static final long OWNER_MS=10*60_000, TEXT_MS=30_000;
 private String owner,words; private long epoch,opened,reviewed;
 private static final Pattern PRIVATE=Pattern.compile(
     "(?iu)\\b(?:password|passcode|credential|token|secret|otp|pin|cvv|bank|payment|bearer)\\b|@|://|\\p{N}(?:[ -]?\\p{N}){3}|पासवर्ड|ओटीपी|भुगतान|[\\p{Cc}\\p{Cf}\\p{Cs}\\p{Zl}\\p{Zp}]");
 static boolean safe(String text){return text!=null&&!text.trim().isEmpty()&&text.length()<=400
     && !PRIVATE.matcher(Normalizer.normalize(text,Normalizer.Form.NFKC)).find();}
 void open(String id,long stop,long now){clear();if(id==null||!id.matches("[a-f0-9]{32}")||now<0)return;owner=id;epoch=stop;opened=now;}
 boolean current(String id,long stop,long now){return owner!=null&&owner.equals(id)&&stop==epoch&&now>=opened&&now-opened<OWNER_MS;}
 boolean stage(String id,String text,long stop,long now){
    if(!current(id,stop,now)||words!=null||!safe(text))return false;
    words=text.trim();reviewed=now;return true;
 }
 String take(String id,long stop,long now){
    if(owner==null||!owner.equals(id))return null;
    String result=current(id,stop,now)&&now>=reviewed&&now-reviewed<TEXT_MS?words:null;
    clear();return result;
 }
 void drop(String id){if(owner!=null&&owner.equals(id))clear();}
 private void clear(){owner=null;words=null;epoch=opened=reviewed=-1;}
}
