import { useEffect, useRef, useState } from 'react';
import {AppState, Platform, Text, View} from 'react-native';
import {requireOptionalNativeModule} from 'expo';
import {getRecordingPermissionsAsync,requestRecordingPermissionsAsync} from 'expo-audio';
import {ASSISTANT_PROVIDER_LABELS,streamAssistantChat,type AssistantProvider} from './assistantTransport';
import {converse,SESSION_MS,type VoiceStage} from './handsFreeCore';
import {nextPhoneSpeechId,stopPhoneSpeech} from './phoneSpeechOwner';
import {useArrowTheme} from './arrowTheme';
import {TeachButton} from './TeachingControls';
import {useIslandActivity} from './ActivityIsland';

type Speech={
  dictate(language:string,id:number):Promise<string>;
  speak(text:string,language:string,rate:number,name:null,id:number):Promise<boolean>;
  stopRequest(id:number):Promise<void>;
};
type Relay={endpoint:string;token:string;provider:AssistantProvider};
const voice=Platform.OS==='android'&&Number(Platform.Version)>=33?requireOptionalNativeModule<Speech>('ArrowLocalAssistantVoice'):null;
const captions={
  wake:'Listening locally for “Hey Arrow”',
  question:'Listening for your question · auto-send on',
  follow:'Listening for a follow-up · auto-send on',
  waiting:'Waiting for your reply',
  speaking:'Reading aloud · microphone paused',
};

export function HandsFree({active,relay,beforeStart}:{active:boolean;relay:Relay|null;beforeStart:()=>void}){
  const {colors:c}=useArrowTheme();
  const [open,setOpen]=useState(false), [lang,setLang]=useState('en-IN');
  const [stage,setStage]=useState<VoiceStage|null>(null), [note,setNote]=useState('');
  const [turn,setTurn]=useState(['','']);
  const lease=useRef<AbortController|null>(null),id=useRef(0);
  const state=useRef({active,relay});state.current={active,relay};
  function stop(message='Voice session stopped.'){
    const run=lease.current;
    lease.current=null;
    run?.abort();
    void stopPhoneSpeech(voice,id.current);id.current=0;
    setStage(null);setNote(message);
  }
  useIslandActivity(stage==='waiting'||stage==='speaking'?stage:stage?'listening':null,()=>stop());
  useEffect(()=>{
    function clear(){stop('');setOpen(false);setTurn(['','']);}
    const blur=AppState.addEventListener('blur',clear);
    const change=AppState.addEventListener('change',v=>{if(v!=='active')clear();});
    return ()=>{blur.remove();change.remove();lease.current?.abort();lease.current=null;void stopPhoneSpeech(voice,id.current);};
  },[]);
  useEffect(()=>{stop('');setTurn(['','']);setOpen(false);},[active,relay]);

  async function start(){
    if(!voice||!relay||!active||lease.current||AppState.currentState!=='active')return;
    const run=new AbortController();lease.current=run;
    const owns=()=>lease.current===run&&state.current.active&&state.current.relay===relay&&AppState.currentState==='active';
    function check(){if(!owns())throw Error("Inactive session");}
    const timer=setTimeout(()=>{if(owns())stop('Three-minute voice session ended.');},SESSION_MS);
    try{
      beforeStart();setNote('');setTurn(['','']);
      const perm=await getRecordingPermissionsAsync();
      if(!owns())return;
      if(!perm.granted){
        await requestRecordingPermissionsAsync();
        if(owns())stop('Tap Start again after granting microphone access.');
        return;
      }
      const result=await converse({
        signal:run.signal,token:relay.token,
        listen:()=>{check();return voice.dictate(lang,id.current=nextPhoneSpeechId());},
        say:async text=>{check();if(!await voice.speak(text,lang,1,null,id.current=nextPhoneSpeechId()))throw Error();},
        ask:messages=>{check();return streamAssistantChat({...relay,messages,signal:run.signal});},
        stage:value=>{check();setStage(value);},display:(q,a)=>{check();setTurn([q,a]);},
        pause:()=>new Promise(resolve=>setTimeout(resolve,500)),
      });
      if(owns())stop(result);
    }catch{if(owns())stop('Session interrupted. Check the installed offline speech language, microphone and relay.');}
    finally{clearTimeout(timer);if(lease.current===run)stop();}
  }
  if(!voice||!active)return null;
  return <View style={{gap:8}}>
    {!open?<TeachButton label="Hey Arrow · hands-free" onPress={()=>setOpen(true)}/>:<>
      <Text style={{color:c.text}}>Say “Hey Arrow” followed by a question, or “हे एरो”. After each spoken reply, the next phrase sends automatically. Silence returns to wake mode. Say “Stop” while listening or tap Stop anytime.</Text>
      <Text style={{color:c.muted}}>Keep Chat open. Up to 3 minutes or 6 turns. Recognition stays on this phone. Anyone nearby can trigger it. Use a private place.</Text>
      <Text style={{color:c.text}}>{relay?'Questions and recent voice turns go to '+ASSISTANT_PROVIDER_LABELS[relay.provider]+' via '+relay.endpoint+'. No audio or screen is sent.':'Configure a chat relay first.'}</Text>
      {stage?<><Text accessibilityLiveRegion="polite" style={{color:c.text}}>{captions[stage]}</Text>
        <TeachButton primary label="Stop hands-free" onPress={()=>stop()}/></>:<>
        <TeachButton label={lang==='en-IN'?'English · switch to Hindi':'हिन्दी · switch to English'} onPress={()=>setLang(lang==='en-IN'?'hi-IN':'en-IN')}/>
        <TeachButton primary label="Start hands-free with auto-send" disabled={!relay} onPress={()=>void start()}/>
      </>}
      {!!note&&<Text style={{color:c.muted}}>{note}</Text>}
      {turn.map((line,i)=>line?<Text selectable key={i} style={{color:c.text}}>{line}</Text>:null)}
      <TeachButton label="Close hands-free" onPress={()=>{stop('');setOpen(false);setTurn(['','']);}}/>
    </>}
  </View>;
}
