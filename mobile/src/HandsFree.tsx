import { useEffect, useRef, useState } from 'react';
import { AppState, Platform, Text, View } from 'react-native';
import { requireOptionalNativeModule } from 'expo';
import { getRecordingPermissionsAsync, requestRecordingPermissionsAsync } from 'expo-audio';
import { ASSISTANT_PROVIDER_LABELS, streamAssistantChat, type AssistantProvider } from './assistantTransport';
import { converse, SESSION_MS, type VoiceStage } from './handsFreeCore';
import { nextPhoneSpeechId, stopPhoneSpeech } from './phoneSpeechOwner';
import { claimVoiceMic } from './voiceWakeLease';
import { AGENT_STEPS } from './phoneAgentPlan';
import { appendVoiceDraft, VOICE_DRAFT_MS } from './voiceDraftFollowUp';
import { type VoiceIntent } from './voiceIntent';
import { PhoneCommands } from './PhoneCommands';
import { PhoneAgentPanel } from './PhoneAgentPanel';
import { useArrowTheme } from './arrowTheme';
import { TeachButton } from './TeachingControls';
import { useIslandActivity } from './ActivityIsland';

type Speech={
  dictate(language:string,id:number):Promise<string>;
  dictateWithSilence?(language:string,id:number,silence:number):Promise<string>;
  speak(text:string,language:string,rate:number,name:null,id:number):Promise<boolean>;
  stopRequest(id:number):Promise<void>;
  addListener?(name:'onVoiceProgress',handler:(e:{id?:number;phase?:string;preview?:string;level?:number})=>void):{remove():void};
};
type Guide={
  openAgentMediaEntry?(entry:string):Promise<boolean>;
  assistantWakeStatus?():Promise<{available:boolean;state:string}>;
  consumeWakeDetection?():Promise<boolean>;
  resumeWakeAfterVoice?():Promise<boolean>;
  stopWake?():Promise<boolean>;
  stopAssistantParticipants?():Promise<boolean>;
  assistantStopEpoch?():Promise<number>;
  addListener?(name:'onAssistantEmergencyStop',listener:(event:{epoch:number})=>void):{remove():void};
};
type Relay={endpoint:string;token:string;provider:AssistantProvider};
const supported=Platform.OS==='android'&&Number(Platform.Version)>=33;
const voice=supported?requireOptionalNativeModule<Speech>('ArrowLocalAssistantVoice'):null;
const guide=supported?requireOptionalNativeModule<Guide>('ArrowPhoneGuide'):null;
const captions={
  wake:'Waiting for “Hey Arrow”',question:'Listening',follow:'Listening for a follow-up',
  waiting:'Waiting for a reply',speaking:'Reading aloud · microphone paused',
};
const sleep=(ms:number)=>new Promise<void>(resolve=>setTimeout(resolve,ms));

export function HandsFree({active,relay,beforeStart,retainLocalDraft=false}:{active:boolean;relay:Relay|null;beforeStart:()=>void;retainLocalDraft?:boolean}){
  const {colors:c}=useArrowTheme();
  const [open,setOpen]=useState(false),[lang,setLang]=useState('en-IN');
  const [local,setLocal]=useState(!relay),[aloud,setAloud]=useState(false);
  const [duration,setDuration]=useState(SESSION_MS),[silence,setSilence]=useState(1600);
  const [stage,setStage]=useState<VoiceStage|null>(null),[note,setNote]=useState('');
  const [level,setLevel]=useState<number|undefined>(),[partial,setPartial]=useState('');
  const [turn,setTurn]=useState(['','']),[review,setReview]=useState<VoiceIntent|null>(null);
  const [draftVersion,setDraftVersion]=useState(0);
  const [contextUntil,setContextUntil]=useState(0);
  const [heardStep,setHeardStep]=useState(false);
  const canExtend=active&&contextUntil>0&&review?.kind==='agent'&&review.steps.length<AGENT_STEPS;
  const lease=useRef<AbortController|null>(null),id=useRef(0),interrupt=useRef(0),speaking=useRef(0);
  const mediaLock=useRef(false),mediaRevision=useRef(0);
  const state=useRef({active,relay});state.current={active,relay};
  function stop(message='Voice session stopped.',manual=false){
    const run=lease.current;lease.current=null;run?.abort();
    void stopPhoneSpeech(voice,id.current);id.current=0;speaking.current=0;interrupt.current=0;
    if(manual){
      ++mediaRevision.current;setContextUntil(0);setReview(null);
      // Voice Stop reaches the same native global stop as Settings/Island. Its
      // event subscriber only cancels this local lease and never sends Stop back.
      if(guide?.stopAssistantParticipants)void guide.stopAssistantParticipants().catch(()=>false);
      else void guide?.stopWake?.().catch(()=>false);
    }
    setStage(null);setHeardStep(false);setPartial('');setLevel(undefined);setNote(message);
  }
  function interruptReply(){
    const mine=speaking.current;
    if(mine && id.current===mine && lease.current){
      interrupt.current=mine;void stopPhoneSpeech(voice,mine);
    }
  }
  useIslandActivity(stage==='waiting'||stage==='speaking'?stage:stage?'listening':null,()=>stop(undefined,true),level);
  useEffect(()=>{
    function clear(){++mediaRevision.current;stop('');setOpen(false);setContextUntil(0);setReview(null);setTurn(['','']);}
    // In-app picker dialogs also blur Chat. Retain inert draft editors there;
    // the editors invalidate their own tickets. Never retain a live voice lease.
    const blur=AppState.addEventListener('blur',()=>{if(lease.current)clear();});
    const emergency=guide?.addListener?.('onAssistantEmergencyStop',()=>{
      ++mediaRevision.current;setContextUntil(0);setReview(null);stop('Emergency stop. Start again when ready.');
    });
    const change=AppState.addEventListener('change',v=>{if(v!=='active')clear();});
    const sub=voice?.addListener?.('onVoiceProgress',e=>{
      if(!lease.current||e?.phase!=='listening'||!e.id||e.id!==id.current||AppState.currentState!=='active')return;
      if(Number.isFinite(e.level))setLevel(Math.max(0,Math.min(1,e.level!)));
      if(e.preview)setPartial(e.preview.slice(0,160));
    });
    return ()=>{++mediaRevision.current;blur.remove();change.remove();emergency?.remove();sub?.remove();lease.current?.abort();lease.current=null;void stopPhoneSpeech(voice,id.current);};
  },[]);
  useEffect(()=>{
    ++mediaRevision.current;
    if(!active)stop('');
    if(!retainLocalDraft&&!active){setTurn(['','']);setContextUntil(0);setReview(null);setOpen(false);}
  },[active,retainLocalDraft]);
  useEffect(()=>{++mediaRevision.current;stop('');setTurn(['','']);setContextUntil(0);setReview(null);setOpen(false);},[relay]);
  useEffect(()=>{
    if(!contextUntil)return;
    const timer=setTimeout(()=>setContextUntil(0),Math.max(0,contextUntil-performance.now()));
    return ()=>clearTimeout(timer);
  },[contextUntil]);
  async function start(){
    const offline=local||!relay;
    if(!voice||!active||lease.current||AppState.currentState!=='active')return;
    const run=new AbortController();lease.current=run;
    const owns=()=>lease.current===run&&state.current.active&&state.current.relay===relay&&AppState.currentState==='active';
    function check(){if(!owns())throw Error('Inactive session');}
    const timer=setTimeout(()=>{if(owns())stop('Voice session time limit reached.');},duration);
    try{
      beforeStart();setStage('wake');setNote('');setContextUntil(0);setReview(null);setTurn(['','']);setPartial('');
      const epoch=await guide?.assistantStopEpoch?.();check();
      async function ensure(){
        check();if(epoch!==undefined && await guide?.assistantStopEpoch?.()!==epoch)throw Error('Emergency stop');
        check();
      }
      const perm=await getRecordingPermissionsAsync();check();
      if(!perm.granted){await requestRecordingPermissionsAsync();if(owns())stop('Tap Start again after granting microphone access.');return;}
      let fromKeyword=false;
      if(guide?.assistantWakeStatus && guide?.consumeWakeDetection){
        const claim=await claimVoiceMic({status:()=>guide.assistantWakeStatus!(),consume:()=>guide.consumeWakeDetection!(),check,pause:()=>sleep(500)});
        if(claim==='stopped'){stop('Wake session stopped or expired. Start again when ready.');return;}
        fromKeyword=claim==='keyword';
      }
      let handedOff=false;
      const result=await converse({
        signal:run.signal,token:relay?.token??'',skipWake:fromKeyword,localOnly:offline,readAloud:aloud,streamSpeech:aloud,
        listen:async()=>{await ensure();const mine=id.current=nextPhoneSpeechId();setLevel(undefined);setPartial('');
          return voice.dictateWithSilence?voice.dictateWithSilence(lang,mine,silence):voice.dictate(lang,mine);},
        say:async text=>{
          await ensure();const mine=id.current=nextPhoneSpeechId();speaking.current=mine;
          try{if(!await voice.speak(text,lang,1,null,mine))throw Error('Speech unavailable');}
          catch(err){if(interrupt.current!==mine||!owns())throw err;return 'interrupted' as const;}
          finally{if(speaking.current===mine)speaking.current=0;if(interrupt.current===mine)interrupt.current=0;}
        },
        ask:async(messages,onDelta)=>{await ensure();if(offline||!relay)throw Error('No relay session');
          return streamAssistantChat({...relay,messages,signal:run.signal,onDelta});},
        route:intent=>{check();handedOff=true;setReview(intent);setDraftVersion(v=>v+1);setContextUntil(intent.kind==='agent'?performance.now()+VOICE_DRAFT_MS:0);},
        stage:value=>{check();setStage(value);setPartial('');setLevel(undefined);},
        display:(q,a)=>{check();setTurn([q,a]);},pause:()=>sleep(500),
      });
      if(owns()){
        await ensure();
        const explicit=result==='Voice session stopped.';
        stop(result,explicit);
        if(fromKeyword&&!handedOff&&!explicit && (result==='Wake session ended.'||result==='Voice session ended.'))void guide?.resumeWakeAfterVoice?.().catch(()=>false);
      }
    }catch{if(owns())stop('Session interrupted. Check the installed offline language, microphone and selected connection.');}
    finally{clearTimeout(timer);if(lease.current===run)stop();}
  }
  async function captureFollowUp(){
    if(!voice||!canExtend||review?.kind!=='agent'||lease.current||AppState.currentState!=='active')return;
    const created=contextUntil-VOICE_DRAFT_MS;
    if(!Number.isFinite(created)||performance.now()>=contextUntil)return;
    const run=new AbortController();lease.current=run;
    const own=()=>lease.current===run&&state.current.active&&AppState.currentState==='active';
    const timer=setTimeout(()=>{if(own())stop('Follow-up window closed. Your earlier draft was not changed.');},Math.min(22_000,contextUntil-performance.now()));
    try{
      setHeardStep(true);setStage('question');setNote('');setPartial('');setLevel(undefined);
      const perm=await getRecordingPermissionsAsync();
      if(!own())return;
      if(!perm.granted){stop('Allow microphone access, then retry. Your earlier draft was not changed.');return;}
      const epoch=await guide?.assistantStopEpoch?.();if(!own())return;
      const mine=id.current=nextPhoneSpeechId();
      const phrase=await (voice.dictateWithSilence?voice.dictateWithSilence(lang,mine,silence):voice.dictate(lang,mine));
      if(!own())return;
      if(epoch!==undefined && await guide?.assistantStopEpoch?.()!==epoch){
        if(own())stop('Emergency stop. No draft step added.');return;
      }
      if(!own())return;
      const result=appendVoiceDraft(review.steps,phrase,created,performance.now());
      if(result.kind==='stop'){stop(undefined,true);return;}
      if(result.kind==='steps'){
        setReview({kind:'agent',steps:result.steps});setDraftVersion(v=>v+1);
        stop('Added a local draft step. Choose an app and review the complete plan.');
      }else stop(result.kind==='expired'?'Follow-up window closed. Your earlier draft was not changed.':'Try “then scroll down” or “phir search mein electric cars likho.” Your earlier draft was not changed.');
    }catch{if(own())stop('Could not hear the next step. Your earlier draft was not changed.');}
    finally{clearTimeout(timer);if(lease.current===run)stop();}
  }
  async function reviewMedia(entry:'capture'|'pick'|'review'|'front-camera'){
    if(!active||mediaLock.current||AppState.currentState!=='active')return;
    const ticket=++mediaRevision.current;mediaLock.current=true;
    try{
      const accepted=await guide?.openAgentMediaEntry?.(entry);
      if(mediaRevision.current===ticket&&state.current.active)setNote(accepted?'Photo review opened. No photo was taken, saved or shared.':'Photo review unavailable in this build.');
    }catch{if(mediaRevision.current===ticket)setNote('Could not open photo review.');}
    finally{mediaLock.current=false;}
  }
  if(!voice||(!active&&!retainLocalDraft))return null;
  return <View style={{gap:8}}>
    {!open?<TeachButton label="Hey Arrow · hands-free" onPress={()=>setOpen(true)}/>:<>
      <Text style={{color:c.text}}>Say “Hey Arrow” or “हे एरो”. Phone commands open a local review; voice alone never authorizes a phone action. Say “Arrow ruk ja” while listening, or tap Stop anytime.</Text>
      <Text style={{color:c.muted}}>Keep Chat open. Six turns maximum. Hindi, English and mixed speech depend on the installed offline recognizer. Nearby voices can trigger requests.</Text>
      <Text style={{color:c.text}}>{local||!relay?'Phone commands only. No relay or network speech fallback.':'Chat questions and recent turns auto-send to '+ASSISTANT_PROVIDER_LABELS[relay.provider]+' via '+relay.endpoint+'. No audio or screen is sent.'}</Text>
      {stage?<><Text accessibilityLiveRegion="polite" style={{color:c.text}}>{heardStep?'Listening for one local draft step':captions[stage]}</Text>
        {!!partial&&<Text style={{color:c.muted}}>Heard locally: {partial}</Text>}
        {stage==='speaking'&&<TeachButton label="Interrupt reply and listen" onPress={interruptReply}/>}
        <TeachButton primary label="Stop hands-free" onPress={()=>stop(undefined,true)}/></>:<>
        <TeachButton label={lang==='en-IN'?'English · switch to Hindi':'हिन्दी · switch to English'} onPress={()=>setLang(lang==='en-IN'?'hi-IN':'en-IN')}/>
        {relay&&<TeachButton label={local?'Phone commands only · switch to chat and commands':'Chat and commands · switch to phone only'} onPress={()=>setLocal(!local)}/>}
        {!local&&relay&&<TeachButton label={aloud?'Read replies aloud: on':'Read replies aloud: off'} onPress={()=>setAloud(!aloud)}/>}
        <TeachButton label={'Time limit: '+(duration/60000)+' min · change'} onPress={()=>setDuration(duration===60000?180000:60000)}/>
        <TeachButton label={'Silence hint: '+(silence/1000)+' s · change'} onPress={()=>setSilence(silence===900?1600:silence===1600?2600:900)}/>
        <TeachButton primary label={local||!relay?'Start hands-free phone commands':'Start hands-free with auto-send'} onPress={()=>void start()}/>
      </>}
      {!!note&&<Text style={{color:c.muted}}>{note}</Text>}
      {turn.map((line,i)=>line?<Text selectable key={i} style={{color:c.text}}>{line}</Text>:null)}
      {canExtend&&!stage&&<TeachButton label="Add a spoken draft step" onPress={()=>void captureFollowUp()}/>}
      {review?.kind==='launcher'&&!stage&&<PhoneCommands active={active} initialDraft={review.draft}/>}
      {review?.kind==='agent'&&!stage&&<><Text style={{color:c.muted}}>Requires the Overlay build and an app you choose. Review the steps below. If the panel is unavailable, nothing executes.</Text><PhoneAgentPanel key={draftVersion} active={active} initialSteps={review.steps} onAppPicked={()=>setContextUntil(0)}/></>}
      {review?.kind==='media'&&!stage&&<TeachButton label="Open local photo review" onPress={()=>void reviewMedia(review.entry)}/>}
      {!!review&&<TeachButton label="Discard voice request" onPress={()=>{++mediaRevision.current;setContextUntil(0);setReview(null);stop('Request discarded.');}}/>}
      <TeachButton label="Close hands-free" onPress={()=>{stop('');setOpen(false);setContextUntil(0);setReview(null);setTurn(['','']);}}/>
    </>}
  </View>;
}
