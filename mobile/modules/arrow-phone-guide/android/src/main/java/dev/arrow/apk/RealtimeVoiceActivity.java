package dev.arrow.apk;
import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.media.*;
import android.os.*;
import android.text.InputFilter;
import android.text.InputType;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import java.io.*;
import java.util.concurrent.*;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

/** Private foreground audio surface. No native JS bridge, navigable web content, stored keys, or agent tools. */
public final class RealtimeVoiceActivity extends Activity {
 private static final String ORIGIN="https://arrow-rtc.invalid";
 private final Handler main=new Handler(Looper.getMainLooper());
 private final ExecutorService network=Executors.newSingleThreadExecutor();
 private final Object lock=new Object(); private volatile long ticket;
 private HttpsURLConnection signal; private ArrowIslandSessions.Lease island; private Object micLease;
 private WebView rtc; private LinearLayout layout; private TextView state,caption; private EditText key; private Spinner language;
 private Button start,stop,mute,interrupt,permission,captions,freeze,useDraft;
 private TextView interim; private EditText edited; private String draftOwner,lastWords="";private boolean transferred;
 private boolean draftCurrent(){return ReviewedVoiceGoal.LOCAL.current(draftOwner,ArrowIslandSessions.stopEpoch(),SystemClock.elapsedRealtime());}
 private void discardEdit(){if(edited!=null){edited.setText("");edited.setVisibility(View.GONE);useDraft.setVisibility(View.GONE);}}
 private void freezeDraft(){
  if(!inFront()||!sessionLive||!draftCurrent()||!ReviewedVoiceGoal.safe(lastWords))return;
  // Stop the stream before exposing the frozen candidate for manual correction/review.
  String text=lastWords;end("Microphone disconnected. Edit the transcript below; it is not a command yet.");
  edited.setText(text);edited.setVisibility(View.VISIBLE);useDraft.setVisibility(View.VISIBLE);
  start.setEnabled(false);stop.setEnabled(true);
  island=ArrowIslandSessions.register(ArrowIslandSessions.Source.VOICE,ArrowIslandSessions.Phase.WAITING_CONFIRMATION,
      ()->end("Emergency Stop: phone goal discarded."),false);
  main.postDelayed(()->{if(edited.isShown())end("Phone goal review expired. Nothing ran.");},ReviewedVoiceGoal.TEXT_MS);
 }
 private void acceptDraft(){
  if(!inFront()||!edited.isShown()||rtc!=null||!draftCurrent())return;
  String text=edited.getText().toString();
  if(!ReviewedVoiceGoal.LOCAL.stage(draftOwner,text,ArrowIslandSessions.stopEpoch(),SystemClock.elapsedRealtime())){
   state.setText("Use a short, non-private phone goal without codes, addresses or credentials.");return;
  }
  String id=draftOwner;new Handler(Looper.getMainLooper()).postDelayed(()->ReviewedVoiceGoal.LOCAL.drop(id),ReviewedVoiceGoal.TEXT_MS);
  transferred=true;discardEdit();finish();
 }
 private AudioFocusRequest focus;
 private boolean grantedToPage,resumed,sessionLive,muted,showCaptions;private String oneUse;
 private AudioManager routeManager; private AudioDeviceCallback routeCallback;
 private final WakeHandoff.HeadsetPorts routePorts=new WakeHandoff.HeadsetPorts();
 // Only ephemeral port IDs, never device addresses or names. A changed route closes
 // the explicitly authorized stream instead of silently switching microphone/speaker.
 private java.util.Set<Integer> headsetSnapshot(){
  if(routeManager==null)return null;
  try{
   java.util.Set<Integer> ids=new java.util.HashSet<>();
   for(AudioDeviceInfo port:routeManager.getDevices(AudioManager.GET_DEVICES_ALL)){
    switch(port.getType()){
     case AudioDeviceInfo.TYPE_WIRED_HEADSET: case AudioDeviceInfo.TYPE_WIRED_HEADPHONES:
     case AudioDeviceInfo.TYPE_USB_HEADSET: case AudioDeviceInfo.TYPE_BLUETOOTH_SCO:
     case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP: case AudioDeviceInfo.TYPE_BLE_HEADSET:
     case AudioDeviceInfo.TYPE_HEARING_AID: ids.add(port.getId());break;
     default:break;
    }
   }
   return ids;
  }catch(RuntimeException unavailable){return null;}
 }
 private boolean startRouteWatch(AudioManager manager,long id){
  routeManager=manager;routePorts.clear();
  if(routePorts.sample(headsetSnapshot()))return false;
  routeCallback=new AudioDeviceCallback(){
   private void changed(){
    if(routeCallback==this&&ticket==id&&routePorts.sample(headsetSnapshot()))
     end("Audio route changed. Live voice stopped; choose Start to reconnect.");
   }
   @Override public void onAudioDevicesAdded(AudioDeviceInfo[] ignored){changed();}
   @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] ignored){changed();}
  };
  try{manager.registerAudioDeviceCallback(routeCallback,main);return true;}
  catch(RuntimeException unavailable){routeCallback=null;return false;}
 }
 private void stopRouteWatch(){
  AudioDeviceCallback old=routeCallback;routeCallback=null;
  if(old!=null&&routeManager!=null)try{routeManager.unregisterAudioDeviceCallback(old);}catch(RuntimeException ignored){}
  routeManager=null;routePorts.clear();
 }
 private int pad(int x){return Math.round(x*getResources().getDisplayMetrics().density);}
 private TextView label(String text,int size){
  TextView v=new TextView(this);v.setText(text);v.setTextSize(size);v.setTextColor(Color.rgb(240,242,250));v.setPadding(0,pad(7),0,pad(7));layout.addView(v);return v;
 }
 private Button action(String name,Runnable run){
  Button b=new Button(this);b.setAllCaps(false);b.setText(name);b.setOnClickListener(v->run.run());layout.addView(b);return b;
 }
 @Override protected void onCreate(Bundle unused){
  super.onCreate(unused);
  draftOwner=getIntent().getStringExtra("draftOwner");
  // A recreated Activity cannot resume the reviewed input session.
  if(draftOwner!=null&&(unused!=null||!draftCurrent())){ReviewedVoiceGoal.LOCAL.drop(draftOwner);finish();return;}
  getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
  ScrollView scroll=new ScrollView(this);layout=new LinearLayout(this);layout.setOrientation(LinearLayout.VERTICAL);
  layout.setPadding(pad(20),pad(22),pad(20),pad(24));scroll.setBackgroundColor(Color.rgb(17,21,29));
  scroll.setOnApplyWindowInsetsListener((v,i)->{android.graphics.Insets x=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.ime()|WindowInsets.Type.displayCutout());v.setPadding(x.left,x.top,x.right,x.bottom);return i;});
  scroll.addView(layout);setContentView(scroll);
  label("Live voice · OpenAI",26);
  label("Optional online voice. While active, microphone audio goes directly to OpenAI. Speak naturally and interrupt replies. No screen, camera, tools, or saved conversation. Your API account may be charged. Use offline dictation in Chat instead if you don’t want to share live audio.",16);
  permission=action("Allow microphone on this phone",()->{
    if(rtc==null&&resumed&&hasWindowFocus()&&!hasMic())requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},1);
  });
  if(draftCurrent())label("Phone goal mode: OpenAI transcribes your microphone audio as well as answering. Additional provider charges may apply. Say only a public goal. Review and edit one finished utterance locally before importing it into Phone Agent. No app or screen content is shared.",16);
  label("Short-lived OpenAI Realtime client secret (ek_…)",16);
  key=new EditText(this);key.setHint("Short-lived client secret, not an API key");key.setSingleLine(true);
  key.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
  key.setSaveEnabled(false);key.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
  key.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
  key.setFilters(new InputFilter[]{new InputFilter.LengthFilter(503)});key.setTextColor(Color.WHITE);layout.addView(key);
  label("Preferred reply language",16);
  language=new Spinner(this);language.setContentDescription("Preferred live reply language");
  language.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"Match the speaker","English","Hindi","Hinglish"}));
  layout.addView(language);
  start=action(draftCurrent()?"Start live audio + input transcription with OpenAI":"Start live audio with OpenAI",this::begin);
  stop=action("Stop and disconnect",()->end("Disconnected. To reconnect, start a new session."));
  mute=action("Mute microphone",()->{if(rtc!=null&&sessionLive){muted=!muted;rtc.evaluateJavascript("window.arrowRtc?.mute("+muted+")",null);mute.setText(muted?"Unmute microphone":"Mute microphone");state.setText(muted?"Microphone muted. OpenAI audio may still play.":"Live: microphone audio is shared with OpenAI.");}});
  interrupt=action("Interrupt reply",()->{if(rtc!=null&&sessionLive)rtc.evaluateJavascript("window.arrowRtc?.interrupt()",null);});
  captions=action("Show reply captions",()->{if(rtc!=null&&sessionLive){showCaptions=!showCaptions;rtc.evaluateJavascript("window.arrowRtc?.captions("+showCaptions+")",null);captions.setText(showCaptions?"Hide reply captions":"Show reply captions");caption.setText("");caption.setVisibility(showCaptions?View.VISIBLE:View.GONE);}});
  interim=label("",15);interim.setSaveEnabled(false);interim.setVisibility(View.GONE);
  interim.setContentDescription("Your current live speech · preview only");
  freeze=action("Disconnect and review my last spoken goal",this::freezeDraft);
  freeze.setVisibility(draftCurrent()?View.VISIBLE:View.GONE);
  edited=new EditText(this);edited.setSaveEnabled(false);edited.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
  edited.setHint("Editable phone goal");edited.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
  edited.setFilters(new InputFilter[]{new InputFilter.LengthFilter(400)});layout.addView(edited);
  useDraft=action("Use these words in Phone Agent · no actions yet",this::acceptDraft);discardEdit();
  caption=label("",17);caption.setVisibility(View.GONE);caption.setSaveEnabled(false);caption.setContentDescription("Current spoken reply captions");
  state=label("Not connected. Allow the microphone, then enter a temporary client secret and choose Start.",16);
  state.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
  action("Back to Arrow",this::finish);controls();
 }
 private boolean hasMic(){return checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED;}
 private void controls(){
  if(freeze==null)return;
  freeze.setEnabled(sessionLive&&draftCurrent()&&ReviewedVoiceGoal.safe(lastWords));
  permission.setVisibility(hasMic()?View.GONE:View.VISIBLE);start.setEnabled(hasMic()&&rtc==null);
  language.setEnabled(rtc==null);captions.setEnabled(sessionLive);key.setEnabled(rtc==null);stop.setEnabled(rtc!=null||edited.isShown());mute.setEnabled(sessionLive);interrupt.setEnabled(sessionLive);
 }
 @Override public void onRequestPermissionsResult(int code,String[] perms,int[] result){
  super.onRequestPermissionsResult(code,perms,result);controls();if(code==1)state.setText(hasMic()?"Microphone allowed. Audio stays off until you choose Start.":"Microphone not allowed. Use text or return to offline features.");
 }
 private boolean inFront(){return resumed&&!isFinishing()&&!isDestroyed()&&hasWindowFocus();}
 private void begin(){
  if(rtc!=null||!inFront()||!hasMic()||(draftOwner!=null&&!draftCurrent()))return;discardEdit();
  String secret=key.getText().toString().trim();if(!RealtimeSignals.clientSecret(secret)){state.setText("Enter an unexpired ek_ client secret, not your normal API key.");key.setText("");return;}
  key.setText("");long id=++ticket;oneUse=secret;
  String pref=switch(language.getSelectedItemPosition()){case 1->"en";case 2->"hi";case 3->"mix";default->"auto";};
  try{
   final Object owner=new Object();
   if(!WakeService.prepareForegroundMic(this,owner)){end("Another Arrow audio session is active.");return;}
   micLease=owner;
   island=ArrowIslandSessions.register(ArrowIslandSessions.Source.VOICE,ArrowIslandSessions.Phase.THINKING,()->end("Emergency stop: live voice disconnected."),false);
   AudioManager audio=getSystemService(AudioManager.class);
   focus=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(
      new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
    .setOnAudioFocusChangeListener(change->{if(change<0 && ticket==id)end("Voice stopped because the phone’s audio focus changed.");},main).build();
   if(audio==null||audio.requestAudioFocus(focus)!=AudioManager.AUDIOFOCUS_REQUEST_GRANTED){end("Audio is busy. Try again when no other call is active.");return;}
   if(!startRouteWatch(audio,id)){end("Audio route unavailable. Live voice stayed off.");return;}
   WebView view=new WebView(this);rtc=view;view.setSaveEnabled(false);view.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
   view.setContentDescription("OpenAI live audio connection");layout.addView(view,new LinearLayout.LayoutParams(-1,pad(30)));
   WebSettings s=view.getSettings();s.setJavaScriptEnabled(true);s.setDomStorageEnabled(false);
   s.setAllowFileAccess(false);s.setAllowContentAccess(false);s.setAllowFileAccessFromFileURLs(false);s.setAllowUniversalAccessFromFileURLs(false);
   s.setCacheMode(WebSettings.LOAD_NO_CACHE);s.setBlockNetworkLoads(true);s.setGeolocationEnabled(false);
   s.setSupportMultipleWindows(false);s.setJavaScriptCanOpenWindowsAutomatically(false);s.setMediaPlaybackRequiresUserGesture(false);
   s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
   view.setWebChromeClient(new WebChromeClient(){
    @Override public void onPermissionRequest(PermissionRequest req){
     String[] res=req.getResources();
     if(rtc==view&&ticket==id&&inFront()&&hasMic()&&!grantedToPage&&ORIGIN.equals(req.getOrigin().toString().replaceFirst("/$",""))&&res.length==1&&PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(res[0])&&micLease==owner&&WakeService.prepareForegroundMic(RealtimeVoiceActivity.this,owner)){
      grantedToPage=true;req.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE});
     }else req.deny();
    }
    @Override public boolean onConsoleMessage(ConsoleMessage msg){return true;}
   });
   view.setWebViewClient(new WebViewClient(){
    @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest request){return true;}
    @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest req){return new WebResourceResponse("text/plain","UTF-8",new ByteArrayInputStream(new byte[0]));}
    @Override public void onPageFinished(WebView v,String url){
     if(rtc!=view||ticket!=id||!inFront())return;
     if(!(ORIGIN+"/").equals(url)){end("Local audio interface unavailable.");return;}
     view.evaluateJavascript("window.arrowRtc.start("+JSONObject.quote(pref)+","+draftCurrent()+");void 0",null);poll(id,view);
    }
    @Override public boolean onRenderProcessGone(WebView v,RenderProcessGoneDetail detail){if(rtc==view)end("Android audio interface closed.");return true;}
   });
   String js;try(InputStream in=getResources().openRawResource(dev.arrow.phoneguide.R.raw.arrow_realtime_rtc)){js=new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);}
   String doc="<!doctype html><meta charset=utf-8><meta http-equiv='Content-Security-Policy' content=\"default-src 'none'; script-src 'unsafe-inline'; media-src blob:; connect-src 'none'; form-action 'none'; base-uri 'none'\"><title>Arrow live audio</title><audio autoplay playsinline></audio><script>"+js+"</script>";
   state.setText("Connecting to OpenAI. Microphone is off until the audio-only session is verified.");controls();
   view.loadDataWithBaseURL(ORIGIN+"/",doc,"text/html","UTF-8",null);
   main.postDelayed(()->{if(ticket==id&&!sessionLive)end("Voice setup timed out. Nothing is listening.");},30000);
   main.postDelayed(()->{if(ticket==id)end("Ten-minute session ended. Microphone stopped.");},600000);
  } catch(Exception|LinkageError e){end("System WebView or audio setup unavailable. Use offline voice instead.");}
 }
 private void poll(long id,WebView view){
  if(id!=ticket||view!=rtc)return;
  if(!inFront()||!hasMic()||(draftOwner!=null&&!draftCurrent())){end("Voice stopped when Arrow lost focus or microphone access.");return;}
  if(routeCallback==null||routePorts.sample(headsetSnapshot())){end("Audio route changed. Live voice stopped; choose Start to reconnect.");return;}
  view.evaluateJavascript("window.arrowRtc.snapshot()",value->{
   if(id!=ticket||view!=rtc)return;
   try{
    JSONObject report=new JSONObject(value);String phase=report.getString("phase");
    if(phase.equals("failed")||phase.equals("stopped")){end("Audio session closed or unsupported. Check the client secret and Android audio support.");return;}
    if(phase.equals("offer")){
     String offer=report.getString("offer"),secret=oneUse;oneUse=null;
     if(secret==null||!RealtimeSignals.audioOffer(offer))throw new IOException();
     network.execute(()->{
      try{
       String answer=RealtimeSignals.exchange(secret,offer,c->{synchronized(lock){if(id!=ticket)return false;signal=c;return true;}});
       main.post(()->{if(id==ticket&&rtc==view&&inFront())view.evaluateJavascript("window.arrowRtc.answer("+JSONObject.quote(answer)+");void 0",null);});
      }catch(Exception error){main.post(()->{if(id==ticket)end("Couldn’t establish an OpenAI session. Check network access, credit and your temporary secret.");});}
      finally{synchronized(lock){if(id==ticket)signal=null;}}
     });
    }else if(phase.equals("live")&&!sessionLive){
     sessionLive=true;if(island!=null)island.update(ArrowIslandSessions.Phase.LISTENING);state.setText("Live: microphone audio is shared with OpenAI. Talk over a reply to interrupt it.");controls();
    }
    if(sessionLive&&draftCurrent()){
      String candidate=report.optString("userDraft","");
      String preview=report.optString("inputPreview","");
      String printable=ReviewedVoiceGoal.safe(preview)?preview:"";
      if(!printable.contentEquals(interim.getText()))interim.setText(printable);
      interim.setVisibility(printable.isEmpty()?View.GONE:View.VISIBLE);
      lastWords=ReviewedVoiceGoal.safe(candidate)?candidate:"";freeze.setEnabled(!lastWords.isEmpty());
    }
    if(sessionLive&&showCaptions&&report.has("caption")){String line=report.optString("caption","");if(line.length()<=500&&!line.contentEquals(caption.getText()))caption.setText(line);}
    main.postDelayed(()->poll(id,view),sessionLive?600:180);
   }catch(Exception e){end("Couldn’t initialize local WebRTC. Use offline voice instead.");}
  });
 }
 private void end(String reason){
  ++ticket;lastWords="";if(interim!=null){interim.setText("");interim.setVisibility(View.GONE);}discardEdit();showCaptions=false;oneUse=null;sessionLive=false;grantedToPage=false;muted=false;
  main.removeCallbacksAndMessages(null);stopRouteWatch();
  HttpsURLConnection c;synchronized(lock){c=signal;signal=null;}
  if(c!=null){Thread cleanup=new Thread(c::disconnect,"arrow-stop-signaling");cleanup.setDaemon(true);cleanup.start();}
  WebView v=rtc;rtc=null;
  if(v!=null){
   try{v.evaluateJavascript("window.arrowRtc?.stop()",null);}catch(RuntimeException ignored){}
   try{v.onPause();}catch(RuntimeException ignored){}
   if(v.getParent()==layout)layout.removeView(v);
   try{v.destroy();}catch(RuntimeException ignored){}
  }
  if(island!=null){island.close();island=null;}
  if(micLease!=null){WakeService.releaseForegroundMic(micLease);micLease=null;}
  if(focus!=null){AudioManager am=getSystemService(AudioManager.class);if(am!=null)am.abandonAudioFocusRequest(focus);focus=null;}
  if(state!=null){caption.setText("");caption.setVisibility(View.GONE);captions.setText("Show reply captions");mute.setText("Mute microphone");state.setText(reason);key.setText("");controls();}
 }
 @Override public void onWindowFocusChanged(boolean yes){super.onWindowFocusChanged(yes);if(!yes&&(rtc!=null||(edited!=null&&edited.isShown())))end("Voice stopped when Arrow lost focus.");}
 @Override protected void onResume(){super.onResume();resumed=true;if(permission!=null)controls();}
 @Override protected void onPause(){resumed=false;end("Not connected. Live voice only runs in the foreground.");super.onPause();}
 @Override protected void onDestroy(){if(!transferred)ReviewedVoiceGoal.LOCAL.drop(draftOwner);end("Stopped.");network.shutdownNow();super.onDestroy();}
}
