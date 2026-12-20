package dev.arrow.phone;

import java.util.HashSet;
import java.util.Set;

/** Local recipe checkpoints. A fresh import permits manual review; it is not proof of success. */
final class GuideProgress {
 static final long STEP_MS=5*60_000L, SESSION_MS=15*60_000L;
 enum Recipe {
  BLUETOOTH("Bluetooth headphones","Open Bluetooth Settings",new String[]{
   "Open Settings and find Bluetooth or Connected devices. फिर उस पेज का नया screenshot चुनें.",
   "Put the headphones in pairing mode and tap Pair new device yourself. नया screenshot चुनें, निजी जानकारी न जोड़ें.",
   "Select your headphones yourself. Check the device shows Connected, then choose a new screenshot of that result."
  }),
  BATTERY("Battery Saver","Open Battery Saver Settings",new String[]{
   "Open Settings and find Battery. Battery पेज का नया screenshot चुनें.",
   "Open Battery Saver yourself. Check the switch and decide whether to change it. नया screenshot चुनें.",
   "Check the final Battery Saver state yourself, then choose a new screenshot showing that state."
  }),
  DISPLAY("Display timeout · स्क्रीन टाइमआउट","Open Display Settings · डिस्प्ले सेटिंग्स",new String[]{
   "Open Display Settings. Find Screen timeout (sometimes called Sleep). Choose a fresh screenshot of the Display page. डिस्प्ले सेटिंग्स में स्क्रीन टाइमआउट या स्लीप ढूँढें और इस पेज का नया स्क्रीनशॉट चुनें।",
   "Open Screen timeout yourself and check the current value without changing it. Choose a different screenshot showing the options. स्क्रीन टाइमआउट खोलकर चुनी हुई अवधि देखें, उसे बदलें नहीं, और विकल्पों का नया स्क्रीनशॉट चुनें।"
  }),
  CLOCK_TIMER("Clock timer · घड़ी का टाइमर","Choose system Clock · सिस्टम घड़ी चुनें",new String[]{
   "Open your Clock app. Find Timer and choose a fresh screenshot. Use Find Timer tab in crop to locate it on the screenshot, then tap it yourself in Clock. घड़ी ऐप का नया स्क्रीनशॉट चुनें, टाइमर टैब ढूँढें और उसे घड़ी में खुद खोलें।",
   "Check the timer entry screen yourself. Choose a different screenshot showing it. Arrow doesn’t fill, start or verify a timer. टाइमर की स्क्रीन खुद जाँचें और नया स्क्रीनशॉट चुनें। Arrow टाइमर सेट या शुरू नहीं करता।"
  });
  final String title,settingsButton;
  final String[] steps;
  Recipe(String title,String settingsButton,String[] steps){
   this.title=title;this.settingsButton=settingsButton;this.steps=steps;
  }
 }
 enum ImportResult {ACCEPTED, REPEATED, STALE, INVALID}
 enum Advance {NEXT, DONE, WAITING, EXPIRED, STOPPED}
 private final Set<String> seen=new HashSet<>();
 private Recipe recipe;
 private int step;
 private long sessionStart,stepStart,sequence,activeImport;
 private boolean evidence,paused;
 Recipe recipe(){return recipe;}
 int step(){return step;}
 boolean ready(){return recipe!=null&&!paused&&evidence;}
 boolean paused(){return paused;}
 long remainingMs(long now){
  if(recipe==null||now<sessionStart||now<stepStart)return 0;
  return Math.max(0,Math.min(SESSION_MS-(now-sessionStart),STEP_MS-(now-stepStart)));
 }
 void start(Recipe recipe,long now){
  if(recipe==null)throw new IllegalArgumentException("recipe");
  stop();this.recipe=recipe;sessionStart=now;stepStart=now;
 }
 void stop(){recipe=null;step=0;activeImport=0;evidence=false;paused=false;seen.clear();}
 boolean expire(long now){
  if(recipe==null)return false;
  if(now<sessionStart||now<stepStart||now-sessionStart>=SESSION_MS||now-stepStart>=STEP_MS){
   stop();return true;
  }
  return false;
 }
 long beginImport(long now){
  if(expire(now)||recipe==null||paused)return 0;
  evidence=false;
  return activeImport=++sequence;
 }
 void discard(){evidence=false;activeImport=0;}
 boolean setPaused(boolean pause,long now){
  if(expire(now)||recipe==null||paused==pause)return false;
  discard();paused=pause;return true;
 }
 boolean previous(long now){
  if(expire(now)||recipe==null||paused||step==0)return false;
  discard();step--;stepStart=now;return true;
 }
 ImportResult finishImport(long ticket,String fingerprint,long now){
  if(expire(now)||recipe==null||paused||ticket==0||ticket!=activeImport)return ImportResult.STALE;
  activeImport=0;
  if(fingerprint==null||!fingerprint.matches("[0-9a-f]{64}"))return ImportResult.INVALID;
  if(!seen.add(fingerprint))return ImportResult.REPEATED;
  evidence=true;
  return ImportResult.ACCEPTED;
 }
 Advance advance(long now){
  if(expire(now))return Advance.EXPIRED;
  if(recipe==null)return Advance.STOPPED;
  if(paused||!evidence)return Advance.WAITING;
  discard();
  if(step+1==recipe.steps.length){stop();return Advance.DONE;}
  step++;stepStart=now;return Advance.NEXT;
 }
}
