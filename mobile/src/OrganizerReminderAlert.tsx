import {requireOptionalNativeModule} from 'expo';
import {useEffect,useRef,useState} from 'react';
import {AppState,PermissionsAndroid,Platform,Text,TextInput,View} from 'react-native';
import {TeachButton} from './TeachingControls';
import {useArrowTheme} from './arrowTheme';
import type {OrganizerEntry} from './organizerCore';
import {formatReminderAlert,repeats,reminderTimeChoices,reminderEditFields,validReminderAlert,type ReminderAlert,type ReminderAlertDraft,type ReminderRepeat} from './reminderAlertCore';

type Native={stopEpoch():Promise<number>;notificationsEnabled():Promise<boolean>;status(id:string):Promise<unknown>;schedule(id:string,at:number,zone:string,repeat:ReminderRepeat,expectedToken:string,expectedEpoch:number):Promise<unknown>;scheduleTimer(seconds:number,expectedToken:string,expectedEpoch:number):Promise<unknown>;cancel(id:string,expectedToken:string|null,expectedEpoch:number|null):Promise<boolean>;cancelAll():Promise<void>};
const candidate=Platform.OS==='android'&&Number(Platform.Version)>=26?requireOptionalNativeModule<Native>('ArrowOrganizerReminder'):null;
export const organizerReminderNative=candidate&&['stopEpoch','notificationsEnabled','status','schedule','scheduleTimer','cancel','cancelAll'].every(k=>typeof candidate[k as keyof Native]==='function')?candidate:null;
export const reminderStopEvents=Platform.OS==='android'?requireOptionalNativeModule<{addListener?(name:'onAssistantEmergencyStop',callback:()=>void):{remove():void}}>('ArrowPhoneGuide'):null;
export type AlertChange={kind:'schedule';draft:ReminderAlertDraft;token:string;stopEpoch:number}|{kind:'cancel';token:string;stopEpoch:number};
export function OrganizerReminderAlert({entry,disabled,change,initialTime}:{entry:OrganizerEntry;disabled:boolean;initialTime?:string;change:(entry:OrganizerEntry,action:AlertChange)=>Promise<boolean>}){
 const {colors:c}=useArrowTheme();const [time,setTime]=useState(initialTime??'09:00'),[repeat,setRepeat]=useState<ReminderRepeat>('once');
 const [day,setDay]=useState(entry.due??''),[offsets,renderOffsets]=useState<ReminderAlertDraft[]>([]);
 const [current,setCurrent]=useState<ReminderAlert|null>(null),[ready,setReady]=useState(false),[stopEpoch,setStopEpoch]=useState(-1),[granted,setGranted]=useState(false),[review,renderReview]=useState<AlertChange|null>(null),[note,setNote]=useState('');
 useEffect(()=>{if(initialTime&&/^([01]\d|2[0-3]):[0-5]\d$/.test(initialTime))setTime(initialTime);},[initialTime]);
 const reviewOwner=useRef<AlertChange|null>(null),choiceOwner=useRef<ReminderAlertDraft[]>([]);
 function setReview(next:AlertChange|null){reviewOwner.current=next;renderReview(next);}
 function setOffsets(next:ReminderAlertDraft[]){choiceOwner.current=next;renderOffsets(next);}
 const mounted=useRef(false),epoch=useRef(0),inflight=useRef(false),latest=useRef({entry,disabled});latest.current={entry,disabled};
 async function refresh(){if(!organizerReminderNative||!mounted.current||AppState.currentState!=='active')return;const generation=++epoch.current;setReview(null);setOffsets([]);setReady(false);
  try{const [allowed,status,stop]=await Promise.all([organizerReminderNative.notificationsEnabled(),organizerReminderNative.status(String(entry.id)),organizerReminderNative.stopEpoch()]);
   if(!mounted.current||generation!==epoch.current||AppState.currentState!=='active')return;
   if(status!==null&&!validReminderAlert(status,entry.id))throw Error('Invalid reminder status.');const saved=status as ReminderAlert|null;
   if(saved){const fields=reminderEditFields(saved);setDay(fields.day);setTime(fields.time);setRepeat(fields.repeat);}
   setCurrent(saved);setGranted(allowed===true);setStopEpoch(stop);setReady(Number.isSafeInteger(stop)&&stop>=0);
  }catch{if(mounted.current&&generation===epoch.current)setNote('Reminder status unavailable. No alert has been verified.');}}
 useEffect(()=>{mounted.current=true;setDay(entry.due??'');void refresh();const sub=AppState.addEventListener('change',s=>{epoch.current++;setOffsets([]);setReview(null);if(s==='active')void refresh();else setReady(false);});const stop=reminderStopEvents?.addListener?.('onAssistantEmergencyStop',()=>{epoch.current++;setOffsets([]);setReview(null);setReady(false);void refresh();});return()=>{mounted.current=false;reviewOwner.current=null;choiceOwner.current=[];epoch.current++;sub.remove();stop?.remove();};},[entry.id,entry.title,entry.due]);
 if(!organizerReminderNative||entry.kind!=='reminder'||!entry.due||entry.doneOn!==null)return null;
 async function permission(){if(disabled||inflight.current||AppState.currentState!=='active')return;
  setReview(null);if(Number(Platform.Version)>=33){try{await PermissionsAndroid.request(PermissionsAndroid.PERMISSIONS.POST_NOTIFICATIONS);}catch{/* use Android settings */}}await refresh();}
 async function confirm(){if(!review||reviewOwner.current!==review||!mounted.current||!ready||disabled||latest.current.disabled||inflight.current||AppState.currentState!=='active')return;
  const requested=review;inflight.current=true;setReview(null);setNote('');
  try{const ok=await change(entry,requested);if(mounted.current){setNote(ok?(requested.kind==='schedule'?'Android accepted the inexact reminder schedule. Notification delivery depends on system settings, Doze and battery policy.':'Reminder alert cancelled.'): 'Alert changed or could not be saved. Refresh and review again.');await refresh();}}
  finally{inflight.current=false;}}
 return <View style={{gap:5,borderColor:c.border,borderWidth:1,borderRadius:8,padding:8}}>
  <Text style={{color:c.muted}}>{!ready?'Checking local alert…':current?(current.handlePresent?'Scheduled (inexact): ':'Last saved alert; system handle missing, review a new schedule: ')+formatReminderAlert(current):'No local alert scheduled.'}</Text>
  {ready&&!granted&&<><Text style={{color:c.muted}}>Arrow needs notification permission. If blocked, enable it in Android app notification settings.</Text><TeachButton label="Enable reminder notifications" disabled={disabled} onPress={()=>void permission()}/></>}
  {ready&&current&&<TeachButton label="Review alert cancellation" disabled={disabled||!!review} onPress={()=>setReview({kind:'cancel',token:current.token,stopEpoch})}/>}
  {ready&&granted&&!review&&<>
   <Text style={{color:c.muted}}>Next alert in {current?.zone??Intl.DateTimeFormat().resolvedOptions().timeZone}. Changing this date does not change the organizer item’s due date.</Text>
   <TextInput accessibilityLabel="Next reminder alert date" value={day} onChangeText={value=>{setOffsets([]);setDay(value);}} maxLength={10} editable={!disabled} placeholder="YYYY-MM-DD" style={{color:c.text,borderWidth:1,borderColor:c.border,padding:8}}/>
   <TextInput accessibilityLabel="Reminder alert time" value={time} onChangeText={value=>{setOffsets([]);setTime(value);}} maxLength={5} editable={!disabled} placeholder="HH:MM (24 hour)" placeholderTextColor={c.muted} style={{color:c.text,borderWidth:1,borderColor:c.border,padding:8}}/>
   <View style={{flexDirection:'row',flexWrap:'wrap',gap:4}}>{repeats.map(v=><TeachButton key={v} label={v} selected={v===repeat} disabled={disabled} onPress={()=>{setOffsets([]);setRepeat(v);}}/>)}</View>
   <TeachButton label={current?'Review changed alert':'Review local alert'} disabled={disabled} onPress={()=>{try{const choices=reminderTimeChoices(day,time,repeat,current?.zone??Intl.DateTimeFormat().resolvedOptions().timeZone);
     setOffsets(choices.length>1?choices:[]);if(choices.length===1)setReview({kind:'schedule',draft:choices[0],token:current?.token??'',stopEpoch});setNote('');}catch(e){setOffsets([]);setNote(e instanceof Error?e.message:'Invalid alert time.');}}}/>
   {offsets.length>1&&<><Text style={{color:c.text}}>That clock time occurs twice. Which occurrence do you mean?</Text>
     {offsets.map(draft=><TeachButton key={draft.at} label={'Review '+formatReminderAlert(draft)} disabled={disabled}
       onPress={()=>{if(!mounted.current||choiceOwner.current!==offsets||latest.current.disabled||AppState.currentState!=='active')return;
         setOffsets([]);setReview({kind:'schedule',draft,token:current?.token??'',stopEpoch});}}/>)}</>}
  </>}
  {review&&<><Text style={{color:c.text}}>{review.kind==='schedule'?`Schedule ${entry.title} at ${formatReminderAlert(review.draft)}? Android may deliver it late. Notification text is generic.${review.draft.repeat==='once'?'':' Later repeats keep this timezone; a skipped clock time shifts forward, and a repeated hour uses its earlier offset.'}`:`Cancel alert for ${entry.title}?`}</Text>
   <TeachButton label="Confirm local alert" disabled={disabled} onPress={()=>void confirm()}/><TeachButton label="Cancel alert review" disabled={disabled} onPress={()=>setReview(null)}/></>}
  {!!note&&<Text style={{color:c.muted}} accessibilityLiveRegion="polite">{note}</Text>}
 </View>;
}
