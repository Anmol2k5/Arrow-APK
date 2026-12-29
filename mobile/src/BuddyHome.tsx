import {useEffect,useRef,useState} from 'react';
import {AppState,Platform,Pressable,StyleSheet,Text,View} from 'react-native';
import {requireOptionalNativeModule} from 'expo';
import {BuddyPortrait} from './BuddyPortrait';
import {hydrateBuddyMusic} from './buddyPreferredMusic';
import {useArrowTheme} from './arrowTheme';

type Status={manualVoice?:boolean;accessHint?:string;backgroundRestricted?:boolean;supported:boolean;speech:boolean;systemSpeech?:boolean;usingSystemSpeech?:boolean;running:boolean;state:string;message?:string;handsFree?:boolean;followUp?:boolean;canVerify?:boolean;videoTopics?:boolean;screenReady?:boolean};
type Bridge={setManualVoice?(enabled:boolean):Promise<boolean>;setBuddyVideoTopics?(enabled:boolean):Promise<boolean>;openBuddySystemSpeechSetup?(verify:boolean):Promise<string>;openAgentSettings():Promise<void>;setBuddyFollowUp(enabled:boolean):Promise<boolean>;buddyStatus():Promise<Status>;startBuddy(verify:boolean,followUp:boolean):Promise<string>;startBuddySession?(verify:boolean,followUp:boolean,handsFree:boolean):Promise<string>;stopWake():Promise<void>;openAssistantWakeSettings():Promise<void>};
const bridge=Platform.OS==='android'?requireOptionalNativeModule<Bridge>('ArrowPhoneGuide'):null;

export function BuddyHome({active,voice,tools,toggle,guide,optionsRequest}:{active:boolean;voice:()=>void;tools:boolean;toggle:()=>void;guide?:()=>void;optionsRequest?:number}){
  const {colors:c}=useArrowTheme();
  const [info,setInfo]=useState<Status>(),[error,setError]=useState(''),[busy,setBusy]=useState(false);
  const [help,setHelp]=useState(false),[options,setOptions]=useState(false),[handsFree,setHandsFree]=useState(false);
  const [verify,setVerify]=useState(false),[nextTurn,setNextTurn]=useState(false);
  const epoch=useRef(0),lock=useRef(false),visible=useRef(false);
  const schedule=useRef<((hot:boolean)=>void)|null>(null);
  async function refresh(){
    if(!visible.current||!bridge?.buddyStatus||AppState.currentState!=='active')return;
    const ticket=++epoch.current;
    const current=()=>ticket===epoch.current&&visible.current&&AppState.currentState==='active';
    try{
      const state=await bridge.buddyStatus();
      if(current()){
        setInfo(state);
        // An explicit Start/Stop updates the schedule too. Do not enumerate
        // Android speech providers every second while the mic/session is off.
        schedule.current?.(state.running||state.state!=='off');
      }
    }catch{
      if(current()){
        setError('Could not check Buddy. Try again.');
        schedule.current?.(false);
      }
    }
  }
  useEffect(()=>{
    if(!active)return;
    visible.current=true;
    let timer:ReturnType<typeof setTimeout>|undefined;
    schedule.current=hot=>{
      if(timer!==undefined)clearTimeout(timer);
      timer=setTimeout(()=>void refresh(),hot?1800:9000);
    };
    // Poll serially only after the previous status request has completed. A
    // slow Android provider enumeration must not starve the visible UI.
    void refresh();
    return ()=>{visible.current=false;epoch.current++;schedule.current=null;clearTimeout(timer);};
  },[active]);
  useEffect(()=>{if(active&&optionsRequest)setOptions(true);},[active,optionsRequest]);
  const supported=info?.supported, running=info?.running;
  const other=info&&!running&&['listening','interrupted','detected'].includes(info.state);
  const starting=info?.state==='starting';
  async function toggleFollowUp(video=false){
    if(!active||!running||!bridge||lock.current||AppState.currentState!=='active')return;
    lock.current=true;setBusy(true);setError('');
    try{
      const ok=video?await bridge.setBuddyVideoTopics?.(!info?.videoTopics):await bridge.setBuddyFollowUp(!info?.followUp);
      if(!ok)throw Error();
      await refresh();
    }catch{setError('Could not change Buddy options. Check Buddy and try again.');}
    finally{lock.current=false;setBusy(false);}
  }
  async function press(){
    if(!active||lock.current||AppState.currentState!=='active')return;
    if(!bridge||!supported){voice();return;}
    lock.current=true;setBusy(true);setError('');
    try{
      if(running||other)await bridge.stopWake();
      else if(!info.speech)setError('Install an offline speech service in Android settings.');
      else {
        // Older builds start the microphone immediately; do not silently offer
        // their behavior as the new private tap-only mode.
        // Storage hydration may be slow: it may populate a revocable preference, never
        // start/restart a service after a later Stop. Submit the actual Start immediately.
        void hydrateBuddyMusic(()=>visible.current&&AppState.currentState==='active');
        const result=bridge.startBuddySession
          ? await bridge.startBuddySession(!!info.canVerify&&verify,nextTurn,handsFree)
          : await bridge.startBuddy(!!info.canVerify&&verify,nextTurn);
        if(result==='blocked')setError('Close Camera or other recorders. Allow microphone and notifications in Android Settings → Apps → Arrow, check Bluetooth-only mode, then reopen Arrow and tap Start.');
        else if(result==='setup'||result==='started'){setVerify(false);setNextTurn(false);setHandsFree(false);setOptions(false);}
        else setError('Buddy did not start. Check microphone access.');
      }
      await refresh();
    }catch{setError(running||other?'Could not confirm Stop. Use Stop in the Buddy notification.':'Could not start Buddy. Check permissions and try again.');}
    finally{lock.current=false;setBusy(false);}
  }
  async function reviewSystemSpeech(){
    if(!active||!info?.systemSpeech||!bridge?.openBuddySystemSpeechSetup||running||other||lock.current||AppState.currentState!=='active')return;
    lock.current=true;setBusy(true);setError('');
    try{
      const status=await bridge.openBuddySystemSpeechSetup(!!info.canVerify&&verify);
      if(status==='setup'){setVerify(false);setHandsFree(false);setNextTurn(false);setOptions(false);}
      else setError('Android speech setup is unavailable.');
      await refresh();
    }catch{setError('Could not open Android speech setup.');}
    finally{lock.current=false;setBusy(false);}
  }
  const title=info?.state==='command'?info.message||'Working…':info?.state==='mic_idle'?'Microphone paused':info?.state==='ready'?'Ready to talk':info?.state==='interrupted'?'Mic paused':starting?'Starting…':running&&info.handsFree?'Listening for Hey Arrow':running?'Buddy is on':other?'Wake word is on':supported?'Arrow Buddy':'How can I help?';
  // Display only static interruption classes, never general recognizer output on this screen.
  const holdReason=info?.message?.startsWith('Headset changed')?'The headset changed.':
    info?.message?.startsWith('Media playing')?'Media is playing.':
    info?.message?.startsWith('Call audio')?'A call has the audio route.':
    info?.message?.startsWith('Mic busy')?'Another recorder may have the microphone.':
    info?.message==='Audio route unavailable'?'Android could not verify the audio route.':'';
  const caption=info?.accessHint||error||(info?.state==='error'?'Reopen Arrow, close competing recorders and tap Start. Keep Arrow visible until Buddy appears.':
    info?.state==='mic_idle'?((holdReason?holdReason+' ':'')+'Arrow is not listening. Tap Buddy for one turn. To turn automatic listening back on when ready, hold Buddy and tap Resume.'):
    info?.state==='interrupted'?'Close Camera or other recorders. If the microphone stays paused, restart Buddy from Arrow.':
    info?.state==='ready'?'Tap the floating face to speak. The microphone is off while Buddy waits.':
    info?.state==='command'?'Tap the face to cancel. Stop ends the session.':
    running?(info.handsFree?'Say “Hey Arrow” or tap the face. Drag Buddy to move it.':info.message||'Tap the face to talk.'):
    other?'Stop the current listener to start Buddy.':
    !supported?'Floating Buddy needs the Android Overlay build.':
    !info.speech?'Offline speech is unavailable. Install an offline speech service and language in Android settings.':
    bridge?.startBuddySession?'Tap Start, then tap Buddy and speak.':
    'Start listens immediately in this build. Wait for “Speak now”, then say “Open YouTube”.');
  return <View style={s.center}>
    <BuddyPortrait active={active} running={!!running} working={info?.state==='command'}/>
    <Text accessibilityRole="header" style={[s.title,{color:c.text}]}>{title}</Text>
    <Text accessibilityLiveRegion="polite" style={[s.hint,{color:error?c.error:c.muted}]}>{caption}</Text>
    <Pressable accessibilityRole="button" testID="buddy-primary" disabled={busy||(!running&&starting)||!!bridge?.buddyStatus&&!info&&!error}
      onPress={()=>void (!running&&!other&&supported&&!info?.speech&&info?.systemSpeech?reviewSystemSpeech():press())} style={({pressed})=>[s.main,{backgroundColor:running||other?c.hero:c.accent,opacity:pressed||busy?.7:1}]}>
      <Text style={{fontSize:18,fontWeight:'700',color:running||other?c.heroText:c.onAccent}}>
        {running||other?'Stop':!supported?'Open voice controls':info.speech?'Start':'Set up speech'}
      </Text>
    </Pressable>
    {supported&&typeof info?.manualVoice==='boolean'&&<Text style={[s.hint,{color:c.accent}]}>
      {info.manualVoice?'Mode A · Local commands · No AI key needed':'V12 navigation · Reviewed tasks'}
    </Text>}
    {options&&supported&&!!bridge?.setManualVoice&&!running&&!other&&!starting&&
      <Pressable accessibilityRole="switch" accessibilityState={{checked:!!info?.manualVoice}} disabled={busy} style={s.link}
        onPress={async()=>{
          if(!active||lock.current||AppState.currentState!=='active')return;
          lock.current=true;setBusy(true);
          try{await bridge.setManualVoice?.(!info?.manualVoice);await refresh();}
          catch{setError('Stop Buddy before changing modes.');}
          finally{lock.current=false;setBusy(false);}
        }}>
        <Text style={{color:c.accent,fontWeight:'600'}}>Mode A · One step at a time · {info?.manualVoice?'On':'Off'}</Text>
        <Text style={[s.hint,{color:c.muted}]}>{info?.manualVoice?'Turn off for V12 navigation. For taps and typing, start reviewed discovery in Phone Agent.':'Turn on for local, one-step commands. AI planning uses your configured provider.'}</Text>
      </Pressable>}
    {options&&supported&&!!info?.backgroundRestricted&&
      <Text style={[s.hint,{color:c.muted}]}>Android restricts background activity. Check Arrow → App info → Battery usage if Buddy stops when switching apps.</Text>}
    {options&&running&&!info.manualVoice&&bridge?.setBuddyVideoTopics&&(info.screenReady||info.videoTopics)&&
      <Pressable accessibilityRole="switch" accessibilityState={{checked:!!info.videoTopics}} disabled={busy}
        onPress={()=>void toggleFollowUp(true)} style={s.link}>
        <Text style={[s.hint,{color:c.text}]}>YouTube titles for 3D · {info.videoTopics?'On':'Off'}</Text>
        <Text style={{color:c.muted,textAlign:'center'}}>When you say “explain this in 3D”, match the visible video title on this phone. Ends when Buddy stops.</Text>
      </Pressable>}
    {options&&supported&&info?.speech&&info.systemSpeech&&!!bridge?.openBuddySystemSpeechSetup&&!running&&!other&&!starting&&<Pressable accessibilityRole="button"
      testID="buddy-system-speech" disabled={busy} style={s.link} onPress={()=>void reviewSystemSpeech()}>
      <Text style={{color:c.accent,fontWeight:'600',textAlign:'center'}}>Use Android speech for taps…</Text>
      <Text style={[s.hint,{color:c.muted}]}>Optional. The Android speech provider you select may process audio online. Review the provider before starting. No wake word or follow-up listening.</Text>
    </Pressable>}
    {options&&supported&&(info?.speech||info?.systemSpeech)&&!running&&!other&&!starting&&<>
      {info.canVerify?<Pressable accessibilityRole="switch" accessibilityState={{checked:verify}} disabled={busy}
        onPress={()=>setVerify(!verify)} style={s.link}>
        <Text style={[s.hint,{color:c.accent}]}>Verify launches and searches locally · {verify?'On':'Off'}</Text>
        {verify&&<Text style={[s.hint,{color:c.muted}]}>{info?.manualVoice?'Check the foreground app before a follow-up search. Say “Open Chrome”, then “Search Italian restaurants near me” on your next turn.':'Check the app after launch and before a follow-up search. Check results in approved YouTube, Spotify and Maps sequences. Checks stay on this phone. Say “Run plan, open Chrome then open Maps” for a 5-second countdown. Tap to cancel.'}</Text>}
      </Pressable>:<Text style={[s.hint,{color:c.muted}]}>Launch verification is unavailable. You can still open apps. Screen help explains setup.</Text>}
    </>}
    {supported&&(info?.speech||optionsRequest)&&!other&&!starting&&<Pressable accessibilityRole="button"
      accessibilityState={{expanded:options}} testID="buddy-options" style={s.link} onPress={()=>setOptions(!options)}>
      <Text style={{color:c.accent,fontWeight:'600'}}>Voice options</Text>
    </Pressable>}
    {options&&supported&&info?.speech&&!running&&!other&&!starting&&<>
      {!!bridge?.startBuddySession&&<Pressable accessibilityRole="switch" accessibilityState={{checked:handsFree}} disabled={busy}
        onPress={()=>setHandsFree(!handsFree)} style={s.link}>
        <Text style={{color:c.accent}}>Hands-free · {handsFree?'On':'Off'}</Text>
        <Text style={[s.hint,{color:c.muted}]}>{handsFree?'Listen on-device for “Hey Arrow” this session. Stop turns the microphone off.':'Tap-to-talk does not need wake-word enrollment.'}</Text>
      </Pressable>}
      <Pressable accessibilityRole="switch" accessibilityState={{checked:nextTurn}} disabled={busy}
        onPress={()=>setNextTurn(!nextTurn)} style={s.link}>
        <Text style={{color:c.accent}}>Keep talking · {nextTurn?'On':'Off'}</Text>
        {nextTurn&&<Text style={[s.hint,{color:c.muted}]}>Normally up to 6 turns or 3 minutes. For longer on-device conversations, enable the option in Buddy speech settings. Silence ends the conversation. Say “Stop” to turn Buddy off.</Text>}
      </Pressable>
    </>}
    {options&&running&&!info.usingSystemSpeech&&<Pressable accessibilityRole="switch" accessibilityState={{checked:!!info.followUp}}
      disabled={busy} onPress={()=>void toggleFollowUp()} style={s.link}>
      <Text style={[s.hint,{color:c.text}]}>{info.followUp?'Keep talking · On':'Keep talking · Off'}</Text>
      <Text style={{color:c.accent,fontWeight:'600',textAlign:'center'}}>{info.followUp?'Turn off':'Turn on for this session'}</Text>
    </Pressable>}
    {options&&supported&&<Text style={[s.hint,{color:c.muted}]}>Tap the floating face to talk. Hold it for Pause or Resume. Stop ends this session.</Text>}
    {!!supported&&<>
      <Pressable accessibilityRole="button" accessibilityState={{expanded:help}} style={s.link} onPress={()=>setHelp(!help)}>
        <Text style={{color:c.accent,fontWeight:'600'}}>Screen help</Text>
      </Pressable>
      {help&&<>
        <Text style={[s.hint,{color:c.muted}]}>{info?.manualVoice?'Start reviewed discovery in Phone Agent for the current app. Try “Tap Reviews”, “Scroll down” or “Go back”. Check each highlighted target before approval. Only empty supported Search fields accept typing.':'In a supported app, ask Buddy “Where is Search?” or “Describe this screen”. Tap the prompt to allow up to 10 seconds of on-device reading. For example: “Search kahan hai?” Tap the face to cancel.'}</Text>
        {guide&&<Pressable style={s.link} accessibilityRole="button" onPress={()=>{if(active&&AppState.currentState==='active')guide();}}>
          <Text style={{color:c.accent}}>Open Guide for a local control tour</Text>
          <Text style={[s.hint,{color:c.muted}]}>Choose a supported app, start Guide, then select “Explore visible controls locally”. The 45-second tour points and explains; it does not tap.</Text>
        </Pressable>}
        {!info.screenReady&&<Pressable style={s.link} accessibilityRole="button"
          onPress={()=>void bridge?.openAgentSettings().catch(()=>setError('Open Accessibility settings and enable Arrow Phone Agent.'))}>
          <Text style={{color:c.accent}}>Enable Arrow Phone Agent</Text>
        </Pressable>}
      </>}
    </>}
    <View style={s.actions}>
      <Pressable accessibilityRole="button" accessibilityState={{expanded:tools}} style={s.link} onPress={toggle}>
        <Text style={{color:c.accent,fontWeight:'600'}}>{tools?'Hide tools':'Phone tools'}</Text>
      </Pressable>
    </View>
  </View>;
}
const s=StyleSheet.create({
  center:{alignItems:'center',paddingTop:28,gap:14},
  title:{fontSize:30,fontWeight:'700',letterSpacing:-1},
  hint:{textAlign:'center',lineHeight:21,fontSize:15,maxWidth:315},
  main:{minHeight:60,marginTop:10,borderRadius:30,width:'100%',maxWidth:320,alignItems:'center',justifyContent:'center'},
  actions:{flexDirection:'row',gap:10},link:{minHeight:48,justifyContent:'center',paddingHorizontal:15},
});
