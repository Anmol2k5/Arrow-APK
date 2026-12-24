package dev.arrow.apk;

import android.Manifest;import android.app.*;import android.content.pm.PackageManager;import android.os.*;import android.view.ViewGroup;import android.view.WindowManager;
import android.widget.*;import java.util.Arrays;

/** Enrollment + arming surface. No network, tracking, invisible launch or persisted opt-in. */
public final class WakeSetupActivity extends Activity {
 private Button speakNow;
 private Button grant,overlay;private boolean buddy,handsFree,asked,providerSetup;private android.content.ComponentName selectedProvider;
 private TextView state,instructions;private Button record,arm;private CheckBox continuous;private WakeAcoustic.Model draft;
 private final Handler main=new Handler(Looper.getMainLooper());private final Object io=new Object();
 private volatile long generation;private WakeMic mic;private boolean recording,foreground;
 private final Runnable refresh=new Runnable(){public void run(){if(!foreground)return;render();main.postDelayed(this,500);}};
 @Override protected void onCreate(Bundle b){super.onCreate(b);getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
   LinearLayout layout=new LinearLayout(this);layout.setOrientation(LinearLayout.VERTICAL);int p=(int)(20*getResources().getDisplayMetrics().density);layout.setPadding(p,p,p,p);
   ScrollView scroll=new ScrollView(this);scroll.setFilterTouchesWhenObscured(true);scroll.addView(layout);setContentView(scroll);setTitle("Hey Arrow · Local wake word");
   TextView title=text(layout,"Hey Arrow");title.setTextSize(24);
   buddy=getIntent().getBooleanExtra("buddy",false);
   new BuddyPreferences(this).addTo(layout);
   if(buddy){
     button(layout,"Gemini phone navigation · optional",v->geminiSettings());
     if(b==null && getIntent().getBooleanExtra("navigationSetup",false))geminiSettings();
     handsFree=getIntent().getBooleanExtra("handsFree",false);
     providerSetup=getIntent().getBooleanExtra("chooseSpeechProvider",false);
     if(providerSetup){
       handsFree=false;
       setTitle("Optional Android speech");title.setText("Use Android speech for taps?");
       text(layout,"Select a system speech service for this Buddy session. Each tap on Talk will send that one utterance to the selected service. It may process audio online under its own privacy policy. No wake word, automatic follow-up or background transcription. Stop ends your choice. To avoid sharing audio, go back and choose local speech.");
       RadioGroup providers=new RadioGroup(this);layout.addView(providers);
       for(android.content.ComponentName key:BuddySpeechProvider.choices(this)){
         RadioButton option=new RadioButton(this);option.setId(android.view.View.generateViewId());
         option.setSaveEnabled(false);option.setText(key.flattenToShortString());option.setContentDescription(key.flattenToShortString());
         option.setOnCheckedChangeListener((v,checked)->{if(checked){selectedProvider=key;render();}});
         providers.addView(option);
       }
       if(providers.getChildCount()==0)text(layout,"No eligible system speech provider was found. Install an offline speech service and try again.");
     }
     if(handsFree)text(layout,"Say “Hey Arrow” three times, one recording at a time. Only encrypted sound features stay on this phone.");
     state=text(layout,"");instructions=text(layout,"");
     grant=button(layout,"Allow mic and notifications",v->{
       BuddyAccess issue=WakeService.access(this);
       if(issue==BuddyAccess.NOTIFICATIONS || issue==BuddyAccess.CHANNEL || issue==BuddyAccess.MUTED){
         try{
           android.content.Intent settings=new android.content.Intent(issue==BuddyAccess.MUTED?
             android.provider.Settings.ACTION_PRIVACY_SETTINGS:issue==BuddyAccess.CHANNEL?
             android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS:android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS);
           settings.putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,getPackageName());
           settings.putExtra(android.provider.Settings.EXTRA_CHANNEL_ID,WakeService.CHANNEL);
           startActivity(settings);
         }catch(RuntimeException unavailable){instructions.setText(issue.message);}
         return;
       }
       if(asked){
         try{startActivity(new android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
           android.net.Uri.fromParts("package",getPackageName(),null)));}
         catch(RuntimeException e){instructions.setText("Open Android Settings → Apps → Arrow to allow microphone and notifications.");}
       }else{
         asked=true;
         requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO,Manifest.permission.POST_NOTIFICATIONS},6430);
       }
     });
     if("OnePlus".equalsIgnoreCase(Build.MANUFACTURER)){
       text(layout,"If OxygenOS closes Buddy after switching apps, open App info → Battery usage and allow background activity if available. Restart Buddy from Arrow.");
       button(layout,"Open Arrow app info",v->{
         try{startActivity(new android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
           android.net.Uri.fromParts("package",getPackageName(),null)));}
         catch(RuntimeException unavailable){instructions.setText("Long press Arrow and select App info.");}
       });
     }
     record=button(layout,"Record",v->sample());
     overlay=button(layout,"Allow Buddy over other apps",v->ArrowShortcutOverlayService.openPermissionSettings(this));
     arm=button(layout,providerSetup?"Start tap-to-talk with selected provider":"Start Arrow",v->{
       if(providerSetup?WakeService.startBuddyWithProvider(this,getIntent().getBooleanExtra("verifySearch",false),selectedProvider):WakeService.startBuddy(this,getIntent().getBooleanExtra("verifySearch",false),getIntent().getBooleanExtra("followUp",false),handsFree))instructions.setText("Starting…");
       else instructions.setText(providerSetup?"Could not start with this provider. Check mic and notification access and try again.":"Check offline speech, audio input and Bluetooth-only settings.");
     });
     if(!providerSetup&&!handsFree){
       speakNow=button(layout,"Start and listen now",v->{
         boolean started=WakeService.startLocalBuddy(this,getIntent().getBooleanExtra("verifySearch",false),
             getIntent().getBooleanExtra("followUp",false),false,true);
         instructions.setText(started?"Wait for the listening waveform.":"Check offline speech, microphone and notification access.");
       });
     }
     text(layout,handsFree?"Hey Arrow is on for this session. Say it, or tap Buddy, then wait for Speak now. Stop anytime in Buddy or the notification.":"Tap Start, then tap Buddy. Wait for Speak now before giving a command. No wake phrase or voice enrollment is needed. The microphone is idle between commands.");
     return;
   }
   text(layout,"Enroll your own pronunciation: say “Hey Arrow” (हे ऐरो) three times. Speak the entire phrase and pause. Short audio is processed on-device, then discarded. Only encrypted acoustic features are saved on this phone. This detects a sound, not your identity.");
   state=text(layout,"");instructions=text(layout,"Tap Finish / Back whenever you want to leave. Enrollment never runs outside this screen.");
   button(layout,"Allow microphone and notification",v->{if(Build.VERSION.SDK_INT>=33)requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO,Manifest.permission.POST_NOTIFICATIONS},6430);});
   record=button(layout,"Record wake phrase",v->sample());
   text(layout,"Sensitivity applies on the next start. A higher value can wake by accident.");
   RadioGroup group=new RadioGroup(this);layout.addView(group);int current=WakeModelStore.sensitivity(this);String[] labels={"Strict","Balanced","Sensitive"};
   for(int i=0;i<labels.length;i++){RadioButton r=new RadioButton(this);r.setId(201+i);r.setText(labels[i]);group.addView(r);if(i==current)group.check(r.getId());}
   group.setOnCheckedChangeListener((g,id)->{int n=id-201;if(n>=0&&n<3)getSharedPreferences("wake-local",0).edit().putInt("sensitivity",n).apply();});
   CheckBox headset=new CheckBox(this);headset.setText("Use only a connected Bluetooth microphone (may be unavailable on this device)");
   headset.setChecked(getSharedPreferences("wake-local",0).getBoolean("bluetoothOnly",false));layout.addView(headset);
   headset.setOnCheckedChangeListener((v,on)->{WakeService.stop(this);cancelSample();getSharedPreferences("wake-local",0).edit().putBoolean("bluetoothOnly",on).apply();instructions.setText("Input route changed; tap Start to re-arm. Arrow will not pair a headset or change call routing.");render();});
   continuous=new CheckBox(this);
   continuous.setSaveEnabled(false);
   continuous.setText("Listen until stopped instead of 30 minutes");
   layout.addView(continuous);
   text(layout,"For this start only. Continuous mode keeps the local wake microphone active across apps and while locked where Android allows, and resumes after ignored wake alerts. This may use more battery. Pause or Stop from the notification.");
   arm=button(layout,"Start local wake listening (30 min)",v->{
     if(WakeService.start(this,continuous.isChecked())){
       continuous.setChecked(false);
       instructions.setText("Arming microphone. Pause or Stop anytime from the notification.");
     }else instructions.setText("Could not arm. Check notification channel, mic permission, enrollment and lock state.");
     render();
   });
   continuous.setOnCheckedChangeListener((v,on)->arm.setText(on?"Start continuous wake listening":"Start local wake listening (30 min)"));
   button(layout,"Stop listening now",v->{WakeService.stop(this);cancelSample();instructions.setText("Wake listening stopped.");render();});
   button(layout,"Delete saved wake examples",v->new AlertDialog.Builder(this).setTitle("Delete wake enrollment?").setMessage("Stops listening and removes this phone’s encrypted phrase examples.").setNegativeButton("Cancel",null).setPositiveButton("Delete",(d,w)->{WakeService.stop(this);cancelSample();draft=null;try{WakeModelStore.clear(this);instructions.setText("Wake enrollment removed.");}catch(Exception e){instructions.setText("Could not remove enrollment.");}render();}).show());
   text(layout,"No boot startup. Notifications must remain enabled. A long continuous sentence may not wake Arrow; pause after the wake phrase. An interrupted microphone or locked device can limit response. Never use a wake phrase to confirm sending, purchases, or other actions.");
 }
 private TextView text(LinearLayout l,String s){TextView t=new TextView(this);t.setText(s);t.setPadding(0,8,0,8);l.addView(t);return t;}
 private void geminiSettings(){
   LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
   box.setFilterTouchesWhenObscured(true);
   text(box,"Use your own Gemini API key for 10 minutes. Approved text and public navigation choices go to Google. Free tier data may be used to improve Google products. Avoid private details. Stop Buddy to forget the key.");
   EditText model=new EditText(this);model.setSingleLine();model.setText("gemini-2.5-flash");
   model.setHint("Gemini model ID");box.addView(model);
   EditText key=new EditText(this);key.setSaveEnabled(false);key.setSingleLine();
   key.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
   key.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
   key.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
   key.setHint("Gemini API key");box.addView(key);
   AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Gemini navigation").setView(box)
       .setNegativeButton("Cancel",null).setNeutralButton("Forget key",(d,w)->BuddyPlanning.clear())
       .setPositiveButton("Enable",null).create();
   dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
   dialog.setOnDismissListener(d->key.getText().clear());
   dialog.show();
   Button enable=dialog.getButton(AlertDialog.BUTTON_POSITIVE);
   enable.setFilterTouchesWhenObscured(true);
   enable.setOnClickListener(v->{
      if(!BuddyPlanning.enable(key.getText().toString().trim(),model.getText().toString().trim())){
         key.setError("Check the key and Gemini model ID");return;
      }
      dialog.dismiss();
      Toast.makeText(this,"Gemini selected · tested on first approved request",Toast.LENGTH_LONG).show();
   });
 }
 private Button button(LinearLayout l,String s,android.view.View.OnClickListener click){Button b=new Button(this);b.setAllCaps(false);b.setText(s);b.setOnClickListener(click);l.addView(b,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));return b;}
 private void render(){if(state==null)return;String st=WakeService.state();boolean active="ready".equals(st)||"listening".equals(st)||"starting".equals(st)||"interrupted".equals(st)||"command".equals(st)||"detected".equals(st);
   BuddyAccess issue=WakeService.access(this);
   boolean has=(!handsFree&&buddy)||WakeModelStore.exists(this),allowed=issue==BuddyAccess.READY;int n=draft==null?0:draft.count();
   if(buddy){
     if(WakeService.buddyActive()){finish();return;}
     boolean ready=ArrowShortcutOverlayService.allowed(this);
     state.setText(!allowed?issue.message:!has?"Enroll Hey Arrow":!ready?"Allow floating Buddy":"Ready");
     grant.setText(switch(issue){
       case CHANNEL, NOTIFICATIONS -> "Open notification settings";
       case MUTED -> "Open privacy settings";
       default -> asked?"Open Arrow permissions":"Allow mic and notifications";
     });
     grant.setVisibility(!allowed?0:8);
     overlay.setVisibility(allowed&&has&&!ready?0:8);
     record.setVisibility(allowed&&!has?0:8);record.setEnabled(!recording&&!active);
     record.setText(recording?"Recording…":"Record example "+(n+1)+" of 3");
     if(speakNow!=null){speakNow.setVisibility(allowed&&has&&ready?0:8);speakNow.setEnabled(!recording&&!active);}
     arm.setVisibility(allowed&&has&&ready?0:8);arm.setEnabled(!recording&&!active&&(!providerSetup||selectedProvider!=null));
     return;
   }
   state.setText(!allowed?issue.message:"Wake status: "+st+WakeService.durationLabel()+" · "+(has?"saved enrollment":"not enrolled")+" · "+(allowed?"mic and notifications allowed":"permission or notification needed"));
   record.setText(recording?"Recording…":n>0?"Record example "+(n+1)+" of 3":has?"Replace enrollment: record first example":"Record first example");
   continuous.setVisibility(active?android.view.View.GONE:android.view.View.VISIBLE);
   arm.setVisibility(active?android.view.View.GONE:android.view.View.VISIBLE);
   continuous.setEnabled(!recording);
   record.setEnabled(!recording&&!active&&allowed);arm.setEnabled(!recording&&!active&&allowed&&has&&n==0);
 }
 private void sample(){
   if(!WakeService.visible(this)||!WakeService.allowed(this)||recording)return;String st=WakeService.state();
   if("ready".equals(st)||"listening".equals(st)||"starting".equals(st)||"interrupted".equals(st)||"command".equals(st)||"detected".equals(st)){instructions.setText("Stop wake listening before recording examples.");return;}
   if(draft==null)draft=new WakeAcoustic.Model();final long epoch=++generation;final WakeAcoustic.Model local=draft;recording=true;instructions.setText("Say “Hey Arrow” now, then pause.");render();
   new Thread(()->{
     boolean ok=false,saved=false;short[] result=new short[WakeAcoustic.MAX_SAMPLES],block=new short[WakeAcoustic.HOP];int pos=0;
     try{
       WakeMic r;synchronized(io){if(generation!=epoch)return;mic=r=WakeMic.open(this);}
       while(generation==epoch&&pos+block.length<=result.length){if(!r.block(block))break;System.arraycopy(block,0,result,pos,block.length);pos+=block.length;}
       synchronized(io){if(epoch!=generation)return;ok=local.enroll(result,pos);if(ok&&local.count()==3){WakeModelStore.save(this,local);saved=true;}}
     }catch(Exception ignored){}
     finally{Arrays.fill(result,(short)0);Arrays.fill(block,(short)0);synchronized(io){if(epoch==generation&&mic!=null){mic.close();mic=null;}}}
     final boolean accepted=ok,stored=saved;main.post(()->{if(epoch!=generation)return;recording=false;
       if(stored){draft=null;instructions.setText(buddy?"Voice examples saved.":"Three examples saved. Tap Start when you want wake listening.");}
       else if(accepted&&local.count()<3)instructions.setText("Example "+local.count()+" accepted. Tap Record for the next one.");
       else {if(local.count()>=3)draft=null;instructions.setText("Example not saved. Use a quiet room and say the same short phrase clearly.");}render();});
   },"ArrowWakeEnrollment").start();
 }
 private void cancelSample(){generation++;synchronized(io){if(mic!=null){mic.close();mic=null;}}recording=false;}
 @Override protected void onResume(){super.onResume();foreground=true;refresh.run();}
 @Override protected void onPause(){foreground=false;main.removeCallbacks(refresh);cancelSample();super.onPause();}
 @Override protected void onDestroy(){cancelSample();draft=null;super.onDestroy();}
}
