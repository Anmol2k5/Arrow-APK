import {useEffect,useRef,useState} from 'react';
import {AppState,Platform,Text,View} from 'react-native';
import {cleanMemoryText} from './assistantLocalDataCore';
import {TeachButton} from './TeachingControls';
import {useArrowTheme} from './arrowTheme';

type NoteSpeech={
 dictateOrganizerNote(locale:string,id:number):Promise<string>;
 stopOrganizerNote(id:number):Promise<void>;
 addListener(name:'onVoiceProgress',cb:(e:{id:number;phase:string})=>void):{remove():void};
};
type Guide={addListener(name:'onAssistantEmergencyStop',cb:()=>void):{remove():void}};
const expo=Platform.OS==='android'&&Number(Platform.Version)>=33?require('expo') as typeof import('expo'):null;
const speech=expo?.requireOptionalNativeModule<NoteSpeech>('ArrowLocalAssistantVoice');
const guide=expo?.requireOptionalNativeModule<Guide>('ArrowPhoneGuide');
let seq=0;
function draft(text:unknown){
 if(typeof text!=='string'||text.trim().length>100||
    /(?:\b(?:password|passcode|otp|verification code|pin code|api key|recovery code|access token|cvv)\b|पासवर्ड|ओटीपी|पिन कोड|(?:[0-9०-९][ -]?){5})/iu.test(text))throw Error();
 return cleanMemoryText(text);
}

/** Mount only for a blank note in the enabled organizer. No action on mount,
 * permission grant, focus or final beyond returning editable, in-memory text. */
export function OrganizerVoiceDraft({disabled,onDraft,purpose='note'}:{disabled:boolean;onDraft:(text:string)=>void;purpose?:'note'|'search'}){
 const {colors:c}=useArrowTheme(),[phase,set]=useState(''),[notice,say]=useState('');
 const props=useRef({disabled,onDraft});props.current={disabled,onDraft};
 const live=useRef(true),focused=useRef(AppState.currentState==='active'),request=useRef(0);
 const eligible=()=>live.current&&focused.current&&!props.current.disabled&&AppState.currentState==='active';
 function cancel(){
  const id=request.current;request.current=0;
  if(id)void speech?.stopOrganizerNote(id).catch(()=>{});
  if(live.current){set('');say('');}
 }
 useEffect(()=>{
  live.current=true;
  const leave=()=>{focused.current=false;cancel();};
  const app=AppState.addEventListener('change',s=>{if(s==='active')focused.current=true;else leave();});
  const blur=AppState.addEventListener('blur',leave),focus=AppState.addEventListener('focus',()=>{focused.current=AppState.currentState==='active';});
  const end=guide?.addListener?.('onAssistantEmergencyStop',cancel);
  const update=speech?.addListener?.('onVoiceProgress',e=>{
    if(!request.current||e.id!==request.current||!eligible())return;
    if(e.phase==='listening')set('Speak now.');else if(e.phase==='processing')set('Checking what you said…');
  });
  return ()=>{live.current=false;cancel();app.remove();blur.remove();focus.remove();end?.remove();update?.remove();};
 },[]);
 useEffect(()=>{if(disabled)cancel();},[disabled]);
 if(!speech?.dictateOrganizerNote||!speech.stopOrganizerNote||!guide?.addListener)return null;
 async function speak(locale:'en-IN'|'hi-IN'){
  if(!speech||!eligible()||request.current)return;
  seq=(seq%1_000_000)+1;
  const id=2_110_000_000+seq;request.current=id;set('Getting the microphone ready…');say('');
  const current=()=>request.current===id&&eligible();
  try{
   const result=await speech.dictateOrganizerNote(locale,id);
   if(!current())return;
   let text:string;try{text=draft(result);}catch{say('Use a short note without credentials or long numbers. Nothing was saved.');return;}
   props.current.onDraft(text);
  }catch(e){
   if(!current())return;
   const code=(e as {code?:unknown})?.code;
   say(code==='VOICE_BUSY'?'Stop other Arrow voice sessions first, or type your note.':
       code==='VOICE_MIC_PERMISSION'?'Allow microphone access in Android settings, then tap again, or type your note.':
       code==='VOICE_NO_LANGUAGE'?'Install the selected offline language in Android, or type your note.':'No note added. Tap to retry or type instead.');
  }finally{if(request.current===id){request.current=0;if(live.current)set('');}}
 }
 return <View style={{gap:4}}>
  <Text style={{color:c.muted}}>{purpose==='search'?'Speak a local note search. No query is saved.':'Dictate a private note on this phone. Edit the words before saving.'}</Text>
  {phase?<TeachButton label="Cancel note dictation" onPress={cancel}/>:<View style={{flexDirection:'row',gap:6,flexWrap:'wrap'}}>
   <TeachButton disabled={disabled} label={purpose==='search'?'Search notes by voice · English':'Dictate note · English'} onPress={()=>void speak('en-IN')}/>
   <TeachButton disabled={disabled} label={purpose==='search'?'नोट खोजें · हिन्दी':'नोट बोलें · हिन्दी'} onPress={()=>void speak('hi-IN')}/>
  </View>}
  {!!(phase||notice)&&<Text accessibilityLiveRegion="polite" style={{color:c.text}}>{phase||notice}</Text>}
 </View>;
}
