import {useEffect,useRef,useState} from 'react';
import {AppState,PermissionsAndroid,Platform,Text,TextInput,View} from 'react-native';
import {useArrowTheme} from './arrowTheme';
import {TeachButton} from './TeachingControls';
import {organizerReminderNative,reminderStopEvents} from './OrganizerReminderAlert';
import {parseTimerSeconds,validTimerReceipt,type OrganizerTimerReceipt} from './reminderAlertCore';
export type TimerChange={kind:'schedule';seconds:number;token:string;stopEpoch:number}|{kind:'cancel';token:string;stopEpoch:number};
export function OrganizerTimer({disabled,change}:{disabled:boolean;change:(action:TimerChange)=>Promise<boolean>}){
 const {colors:c}=useArrowTheme();const [open,setOpen]=useState(false),[value,setValue]=useState('5'),[unit,setUnit]=useState<'seconds'|'minutes'>('minutes'),[timer,setTimer]=useState<OrganizerTimerReceipt|null>(null),[review,setReview]=useState<TimerChange|null>(null),[permission,setPermission]=useState(false),[ready,setReady]=useState(false),[stopEpoch,setStopEpoch]=useState(-1),[note,setNote]=useState('');
 const generation=useRef(0),live=useRef(false),checking=useRef(false),pending=useRef(false);
 async function refresh(){if(!organizerReminderNative||!live.current||checking.current||AppState.currentState!=='active')return;checking.current=true;const g=generation.current;
  try{const [allowed,result,stop]=await Promise.all([organizerReminderNative.notificationsEnabled(),organizerReminderNative.status('timer'),organizerReminderNative.stopEpoch()]);if(!live.current||g!==generation.current||AppState.currentState!=='active')return;
   if(result!==null&&!validTimerReceipt(result))throw Error();setPermission(allowed===true);setTimer(result as OrganizerTimerReceipt|null);setStopEpoch(stop);setReady(Number.isSafeInteger(stop)&&stop>=0);
  }catch{if(live.current&&g===generation.current){setReady(false);setNote('Timer state unavailable.');}}finally{checking.current=false;}}
 useEffect(()=>{if(!open)return;live.current=true;void refresh();const interval=setInterval(()=>void refresh(),1000);const sub=AppState.addEventListener('change',s=>{generation.current++;setReview(null);if(s==='active')void refresh();else setReady(false);});const stop=reminderStopEvents?.addListener?.('onAssistantEmergencyStop',()=>{generation.current++;setReview(null);setReady(false);void refresh();});return()=>{live.current=false;generation.current++;clearInterval(interval);sub.remove();stop?.remove();};},[open]);
 if(!organizerReminderNative)return null;
 async function allow(){if(disabled||AppState.currentState!=='active')return;if(Number(Platform.Version)>=33)try{await PermissionsAndroid.request(PermissionsAndroid.PERMISSIONS.POST_NOTIFICATIONS);}catch{}await refresh();}
 async function confirm(){if(!review||disabled||!ready||pending.current||AppState.currentState!=='active')return;pending.current=true;const action=review;setReview(null);try{const ok=await change(action);if(live.current)setNote(ok?(action.kind==='cancel'?'Timer cancelled.':'Android accepted the timer. Background delivery may be delayed.'): 'Timer changed or could not be started. Refresh and review again.');await refresh();}finally{pending.current=false;}}
 const second=timer?Math.ceil(timer.remainingMs/1000):0;
 return <View style={{gap:4}}><TeachButton label={open?'Hide timer':'Local timer'} disabled={disabled} onPress={()=>{setOpen(!open);setReview(null);setNote('');}}/>
 {open&&<View style={{gap:4,borderColor:c.border,borderWidth:1,borderRadius:8,padding:8}}>
  <Text style={{color:c.muted}}>Elapsed-time countdown on this phone, one timer at a time. Android can delay background alerts; reboot cancels this timer.</Text>
  <Text style={{color:c.text}} accessibilityLiveRegion="polite">{ready?(timer?`${Math.floor(second/60)}:${String(second%60).padStart(2,'0')} remaining${timer.handlePresent?'':' · system alarm handle missing'}`:'No active timer.'):'Checking timer…'}</Text>
  {ready&&!permission&&<TeachButton disabled={disabled} label="Enable timer notifications" onPress={()=>void allow()}/>}
  {ready&&timer&&!review&&<TeachButton disabled={disabled} label="Review timer cancellation" onPress={()=>setReview({kind:'cancel',token:timer.token,stopEpoch})}/>}
  {ready&&permission&&!review&&<><TextInput accessibilityLabel="Timer duration" value={value} onChangeText={setValue} maxLength={4} keyboardType="number-pad" editable={!disabled} style={{color:c.text,borderColor:c.border,borderWidth:1,padding:8}}/>
  <View style={{flexDirection:'row',gap:4}}>{(['seconds','minutes'] as const).map(u=><TeachButton key={u} selected={unit===u} label={u} disabled={disabled} onPress={()=>setUnit(u)}/>)}</View>
  <TeachButton label={timer?'Review timer replacement':'Review timer'} disabled={disabled} onPress={()=>{try{setReview({kind:'schedule',seconds:parseTimerSeconds(value,unit),token:timer?.token??'',stopEpoch});setNote('');}catch(e){setNote(e instanceof Error?e.message:'Invalid timer.');}}}/></>}
  {review&&<><Text style={{color:c.text}}>{review.kind==='schedule'?`${timer?'Replace':'Start'} timer for ${review.seconds} seconds?`:'Cancel this timer?'}</Text><TeachButton label="Confirm timer review" disabled={disabled} onPress={()=>void confirm()}/><TeachButton label="Cancel timer review" disabled={disabled} onPress={()=>setReview(null)}/></>}
  {!!note&&<Text style={{color:c.muted}}>{note}</Text>}
 </View>}</View>;
}
