import { requireOptionalNativeModule } from 'expo';
import {useEffect,useRef,useState} from 'react';
import {AppState,Platform,Text,View} from 'react-native';
import {TeachButton} from './TeachingControls';
import {useArrowTheme} from './arrowTheme';

type Bridge={
  reviewCalendarReminder(title:string,day:string):Promise<string>;
  cancelCalendarReminder():Promise<void>;
  addListener?(event:'onAssistantEmergencyStop',fn:()=>void):{remove():void};
};
const native=Platform.OS==='android' && Number(Platform.Version)>=29
  ? requireOptionalNativeModule<Bridge>('ArrowPhoneGuide'):null;

/** Pass a saved and unfinished reminder, never an unsaved input or model response.
 * This UI requests one native dialog. Only the native positive button can launch the editor. */
export function CalendarReminderHandoff({title,day,disabled=false}:{title:string;day:string;disabled?:boolean}){
 const {colors:c}=useArrowTheme();
 const [busy,setBusy]=useState(false),[note,setNote]=useState('');
 const current=useRef({title,day,disabled}),revision=useRef(0),flight=useRef(0),mounted=useRef(false);
 current.current={title,day,disabled};
 function stop(cancelNative:boolean){
   revision.current++;const previous=flight.current;flight.current=0;
   if(previous && cancelNative)void native?.cancelCalendarReminder?.().catch(()=>{});
   if(mounted.current)setBusy(false);
 }
 useEffect(()=>{
   mounted.current=true;
   const sub=native?.addListener?.('onAssistantEmergencyStop',()=>{stop(false);setNote('Calendar review stopped. Previously saved events remain.');});
   return()=>{mounted.current=false;stop(true);sub?.remove();};
 },[]);
 useEffect(()=>{stop(true);setNote('');},[title,day,disabled]);
 if(!native?.reviewCalendarReminder||!native.cancelCalendarReminder)return null;
 async function open(){
   if(!mounted.current||flight.current||disabled||current.current.disabled||current.current.title!==title||current.current.day!==day||
     AppState.currentState!=='active')return;
   const id=++revision.current;flight.current=id;setBusy(true);setNote('');
   try{
     const status=await native!.reviewCalendarReminder(title,day);
     if(!mounted.current||flight.current!==id||revision.current!==id)return;
     setNote(status==='EXECUTED_UNVERIFIED'?'Android accepted the Calendar editor handoff. Review and save there; no event or alert has been verified.':
       status==='CANCELLED'?'Calendar review cancelled. No save was requested.':
       status==='UNSUPPORTED'?'A unique supported preinstalled Calendar editor was not found. Set the event in Calendar manually.':
       'Calendar editor unavailable. No saved event or alert was verified.');
   }catch{if(mounted.current&&flight.current===id)setNote('Calendar editor unavailable.');}
   finally{if(mounted.current&&flight.current===id){flight.current=0;setBusy(false);}}
 }
 return <View style={{gap:4}}>
  <TeachButton label={busy?'Waiting for Calendar review…':'Review in Calendar'} disabled={busy||disabled} onPress={()=>void open()}/>
  {!!note&&<Text accessibilityLiveRegion="polite" style={{color:c.muted}}>{note}</Text>}
 </View>;
}
