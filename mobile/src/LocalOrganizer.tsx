import {useEffect,useRef,useState} from 'react';
import {AppState,Text,TextInput,View} from 'react-native';
import {useArrowTheme} from './arrowTheme';
import {TeachButton} from './TeachingControls';
import {OrganizerVoiceDraft} from './OrganizerVoiceDraft';
import {CalendarReminderHandoff} from './CalendarReminderHandoff';
import {OrganizerReminderAlert,reminderStopEvents,type AlertChange} from './OrganizerReminderAlert';
import {OrganizerTimer,type TimerChange} from './OrganizerTimer';
import {takeBuddyOrganizerDraft,discardBuddyOrganizerDraft} from './buddyOrganizerDraft';
import {cleanMemoryText,type AssistantLocalMutation,type AssistantLocalState} from './assistantLocalDataCore';
import {MAX_ORGANIZER_TITLE,organizerBrief,organizerDay,organizerKinds,searchOrganizerNotes,type OrganizerEntry,type OrganizerKind} from './organizerCore';

export function LocalOrganizer({state,busy,commit,changeAlert,changeTimer,buddyOrganizerRequest}:{state:AssistantLocalState;busy:boolean;commit(op:AssistantLocalMutation,notice:string):Promise<boolean>;changeAlert(entry:OrganizerEntry,action:AlertChange):Promise<boolean>;changeTimer(action:TimerChange):Promise<boolean>;buddyOrganizerRequest?:number}){
 const {colors:c}=useArrowTheme();const [kind,setKind]=useState<OrganizerKind>('note'),[title,setTitle]=useState(''),[due,setDue]=useState('');
 const [edit,setEdit]=useState<OrganizerEntry|null>(null),[review,setReview]=useState<'save'|'remove'|'disable'|null>(null),[error,setError]=useState('');
 const [searching,setSearching]=useState(false),[query,setQuery]=useState('');
 const [draftTime,setDraftTime]=useState(''),[suggestion,setSuggestion]=useState<{id:number;time:string}|null>(null);
 const consumed=useRef<number|undefined>(undefined),draftEpoch=useRef(0),current=useRef({busy,edit,review,title,searching,state,request:buddyOrganizerRequest});current.current={busy,edit,review,title,searching,state,request:buddyOrganizerRequest};
 const [day,setDay]=useState(()=>organizerDay());const reset=()=>{draftEpoch.current++;setTitle('');setDue('');setKind('note');setEdit(null);setReview(null);setError('');setDraftTime('');setSuggestion(null);};
 useEffect(()=>{const sub=AppState.addEventListener('change',s=>{if(s==='active')setDay(organizerDay());else{reset();setSearching(false);setQuery('');}});const timer=setInterval(()=>setDay(organizerDay()),30_000);return()=>{sub.remove();clearInterval(timer);};},[]);
 useEffect(()=>{const stop=reminderStopEvents?.addListener?.('onAssistantEmergencyStop',()=>{draftEpoch.current++;setReview(null);setDraftTime('');setSuggestion(null);void discardBuddyOrganizerDraft();});return()=>stop?.remove();},[]);
 useEffect(()=>{
   if(buddyOrganizerRequest===undefined||consumed.current===buddyOrganizerRequest)return;
   consumed.current=buddyOrganizerRequest;const generation=++draftEpoch.current;
   const available=()=>{const x=current.current;return AppState.currentState==='active'&&x.request===buddyOrganizerRequest&&!!x.state.organizer&&x.state.memoryEnabled&&!x.state.privacyMode&&!x.busy&&!x.edit&&!x.review&&!x.title.trim()&&!x.searching;};
   if(!available()){void discardBuddyOrganizerDraft();return;}
   let alive=true;void takeBuddyOrganizerDraft().then(d=>{if(!alive||generation!==draftEpoch.current||!d||!available())return;setKind(d.kind);setTitle(d.title);setDue(d.due);setDraftTime(d.time);setError('Review the editable Buddy draft. Nothing has been saved or scheduled.');});
   return()=>{alive=false;draftEpoch.current++;};
 },[buddyOrganizerRequest]);
 if(state.privacyMode||!state.memoryEnabled)return null;
 const org=state.organizer,brief=organizerBrief(org,day),matching=searching?searchOrganizerNotes(org,query):null;
 async function confirm(){if(busy||AppState.currentState!=='active'||!review)return;
   try{let op:AssistantLocalMutation;
     if(review==='disable')op={kind:'organizer',operation:'disable'};
     else if(review==='remove'&&edit)op={kind:'organizer_remove',expected:edit};
     else if(review==='save'){
       const entry={kind,title:cleanMemoryText(title),due:kind==='reminder'?due:null};
       op=edit?{kind:'organizer_update',expected:edit,entry}:{kind:'organizer_add',entry};
     }else return;
     const suggested=review==='save'&&kind==='reminder'&&draftTime?{id:edit?.id??org!.nextId,time:draftTime}:null;
     if(await commit(op,'Organizer updated on this phone.')){reset();if(suggested)setSuggestion(suggested);}
   }catch {setError('Check the title and date.');}
 }
 const label=(e:OrganizerEntry)=>e.kind==='routine'?`${e.title} · ${e.doneOn===day?'Done today':'Not done today'}`:e.kind==='reminder'?`${e.title} · ${e.due}${e.doneOn?' · Done':''}`:e.title;
 return <View style={{borderColor:c.border,borderWidth:1,borderRadius:14,padding:12,gap:8}}>
   <Text accessibilityRole="header" style={{fontWeight:'700',color:c.text}}>My local organizer</Text>
   <Text style={{color:c.muted}}>Notes, dated reminders and daily routines stay on this phone. You can separately review an inexact Android notification or open Calendar. No data goes to a model. Turning off local memory cancels alerts and erases the organizer.</Text>
   {!org?<TeachButton label="Enable local organizer" disabled={busy} onPress={()=>{void commit({kind:'organizer',operation:'enable'},'Local organizer enabled.');}}/>:<>
     <Text accessibilityRole="header" style={{color:c.text,fontWeight:'700'}}>Today · {day}</Text>
     <Text accessibilityLiveRegion="polite" style={{color:c.text}}>{brief.due.length} reminders due or overdue · {brief.remaining} daily routine items remaining.</Text>
     <OrganizerTimer disabled={busy||!!review} change={changeTimer}/>
     {brief.due.map(e=><Text key={'due'+e.id} style={{color:c.muted}}>{e.due} · {e.title}</Text>)}
     {org.items.some(e=>e.kind==='note')&&<TeachButton label={searching?'Close note search':'Find notes'} disabled={busy||!!review} onPress={()=>{setSearching(!searching);setQuery('');}}/>}
     {searching&&<><TextInput accessibilityLabel="Search local notes" value={query} onChangeText={setQuery} maxLength={MAX_ORGANIZER_TITLE} editable={!busy} placeholder="Search words" placeholderTextColor={c.muted} style={{color:c.text,borderColor:c.border,borderWidth:1,padding:8}}/>
       {!query&&<OrganizerVoiceDraft disabled={busy||!!review} purpose="search" onDraft={setQuery}/>}
       {!matching?.length&&<Text style={{color:c.muted}}>No matching notes.</Text>}
     </>}
     {(matching??org.items).map(e=><View key={e.id} style={{gap:4,padding:6,borderColor:c.border,borderBottomWidth:1}}>
       <Text selectable style={{color:c.text}}>{label(e)}</Text>
       {e.kind!=='note'&&<TeachButton label={(e.kind==='routine'?e.doneOn===day:!!e.doneOn)?'Mark item not done':'Mark item done'} disabled={busy||!!review} onPress={()=>{void commit({kind:'organizer_done',expected:e,done:!(e.kind==='routine'?e.doneOn===day:!!e.doneOn),day},'Checklist updated.');}}/>}
       {e.kind==='reminder'&&e.due&&!e.doneOn&&<>
         <OrganizerReminderAlert entry={e} disabled={busy||!!review} change={changeAlert} initialTime={suggestion?.id===e.id?suggestion.time:undefined}/>
         <CalendarReminderHandoff key={e.id} title={e.title} day={e.due} disabled={busy||!!review}/>
       </>}
       <TeachButton label={'Edit '+e.kind+' '+e.id} disabled={busy||!!review} onPress={()=>{setEdit(e);setKind(e.kind);setTitle(e.title);setDue(e.due??'');setDraftTime('');setError('');}}/>
     </View>)}
     {review?<><Text style={{color:c.text}}>{review==='disable'?'Erase all organizer items?':review==='remove'?'Delete '+edit?.title+'?':`Save ${kind}: ${title}${kind==='reminder'?' · '+due:''}?`}</Text>
       <TeachButton label="Confirm organizer change" disabled={busy} onPress={()=>void confirm()}/><TeachButton label="Cancel review" disabled={busy} onPress={()=>setReview(null)}/>
     </>:<>
       <View style={{flexDirection:'row',flexWrap:'wrap',gap:6}}>{organizerKinds.map(k=><TeachButton key={k} selected={kind===k} label={k} disabled={busy} onPress={()=>{setKind(k);setDue(k==='reminder'?day:'');setDraftTime('');}}/>)}</View>
       {kind==='note'&&!searching&&!title&&!edit&&<OrganizerVoiceDraft disabled={busy} onDraft={t=>setTitle(prev=>prev||t)}/>}
       <TextInput accessibilityLabel="Organizer title" value={title} editable={!busy} maxLength={MAX_ORGANIZER_TITLE} onChangeText={setTitle} placeholder="Short item" placeholderTextColor={c.muted} autoComplete="off" style={{minHeight:44,borderWidth:1,borderColor:c.border,color:c.text,padding:8}}/>
       {kind==='reminder'&&!!draftTime&&<Text style={{color:c.muted}}>Suggested alert time: {draftTime}. Review it after saving.</Text>}
       {kind==='reminder'&&<TextInput accessibilityLabel="Reminder date" value={due} editable={!busy} maxLength={10} onChangeText={setDue} placeholder="YYYY-MM-DD" placeholderTextColor={c.muted} style={{minHeight:44,borderWidth:1,borderColor:c.border,color:c.text,padding:8}}/>}
       <TeachButton label="Review organizer item" disabled={busy||!title.trim()} onPress={()=>{try{setTitle(cleanMemoryText(title));setReview('save');setError('');}catch{setError('Use a short non-sensitive title.');}}}/>
       {edit&&<><TeachButton label="Review item deletion" disabled={busy} onPress={()=>setReview('remove')}/><TeachButton label="Cancel item edit" disabled={busy} onPress={reset}/></>}
       <TeachButton label="Turn off and erase organizer" disabled={busy} onPress={()=>setReview('disable')}/>
     </>}
     {!!error&&<Text style={{color:c.error}} accessibilityLiveRegion="polite">{error}</Text>}
   </>}
 </View>;
}
