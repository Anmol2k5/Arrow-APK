import {useEffect,useState} from 'react';
import {AppState,Text,TextInput,View} from 'react-native';
import {useArrowTheme} from './arrowTheme';
import {TeachButton} from './TeachingControls';
import {OrganizerVoiceDraft} from './OrganizerVoiceDraft';
import {CalendarReminderHandoff} from './CalendarReminderHandoff';
import {cleanMemoryText,type AssistantLocalMutation,type AssistantLocalState} from './assistantLocalDataCore';
import {MAX_ORGANIZER_TITLE,organizerBrief,organizerDay,organizerKinds,type OrganizerEntry,type OrganizerKind} from './organizerCore';

export function LocalOrganizer({state,busy,commit}:{state:AssistantLocalState;busy:boolean;commit(op:AssistantLocalMutation,notice:string):Promise<boolean>}){
 const {colors:c}=useArrowTheme();const [kind,setKind]=useState<OrganizerKind>('note'),[title,setTitle]=useState(''),[due,setDue]=useState('');
 const [edit,setEdit]=useState<OrganizerEntry|null>(null),[review,setReview]=useState<'save'|'remove'|'disable'|null>(null),[error,setError]=useState('');
 const [day,setDay]=useState(()=>organizerDay());const reset=()=>{setTitle('');setDue('');setKind('note');setEdit(null);setReview(null);setError('');};
 useEffect(()=>{const sub=AppState.addEventListener('change',s=>{if(s==='active')setDay(organizerDay());else reset();});const timer=setInterval(()=>setDay(organizerDay()),30_000);return()=>{sub.remove();clearInterval(timer);};},[]);
 if(state.privacyMode||!state.memoryEnabled)return null;
 const org=state.organizer,brief=organizerBrief(org,day);
 async function confirm(){if(busy||AppState.currentState!=='active'||!review)return;
   try{let op:AssistantLocalMutation;
     if(review==='disable')op={kind:'organizer',operation:'disable'};
     else if(review==='remove'&&edit)op={kind:'organizer_remove',expected:edit};
     else if(review==='save'){
       const entry={kind,title:cleanMemoryText(title),due:kind==='reminder'?due:null};
       op=edit?{kind:'organizer_update',expected:edit,entry}:{kind:'organizer_add',entry};
     }else return;
     if(await commit(op,'Organizer updated on this phone.'))reset();
   }catch {setError('Check the title and date.');}
 }
 const label=(e:OrganizerEntry)=>e.kind==='routine'?`${e.title} · ${e.doneOn===day?'Done today':'Not done today'}`:e.kind==='reminder'?`${e.title} · ${e.due}${e.doneOn?' · Done':''}`:e.title;
 return <View style={{borderColor:c.border,borderWidth:1,borderRadius:14,padding:12,gap:8}}>
   <Text accessibilityRole="header" style={{fontWeight:'700',color:c.text}}>My local organizer</Text>
   <Text style={{color:c.muted}}>Notes, dated reminders and daily routines stay on this phone. This list does not schedule alerts or send data to a model. You may review a dated reminder in Android Calendar and save it there. Turning off local memory erases it.</Text>
   {!org?<TeachButton label="Enable local organizer" disabled={busy} onPress={()=>{void commit({kind:'organizer',operation:'enable'},'Local organizer enabled.');}}/>:<>
     <Text accessibilityRole="header" style={{color:c.text,fontWeight:'700'}}>Today · {day}</Text>
     <Text accessibilityLiveRegion="polite" style={{color:c.text}}>{brief.due.length} reminders due or overdue · {brief.remaining} daily routine items remaining.</Text>
     {brief.due.map(e=><Text key={'due'+e.id} style={{color:c.muted}}>{e.due} · {e.title}</Text>)}
     {org.items.map(e=><View key={e.id} style={{gap:4,padding:6,borderColor:c.border,borderBottomWidth:1}}>
       <Text selectable style={{color:c.text}}>{label(e)}</Text>
       {e.kind!=='note'&&<TeachButton label={(e.kind==='routine'?e.doneOn===day:!!e.doneOn)?'Mark item not done':'Mark item done'} disabled={busy||!!review} onPress={()=>{void commit({kind:'organizer_done',expected:e,done:!(e.kind==='routine'?e.doneOn===day:!!e.doneOn),day},'Checklist updated.');}}/>}
       {e.kind==='reminder'&&e.due&&!e.doneOn&&<CalendarReminderHandoff key={e.id} title={e.title} day={e.due} disabled={busy||!!review}/>}
       <TeachButton label={'Edit '+e.kind+' '+e.id} disabled={busy||!!review} onPress={()=>{setEdit(e);setKind(e.kind);setTitle(e.title);setDue(e.due??'');setError('');}}/>
     </View>)}
     {review?<><Text style={{color:c.text}}>{review==='disable'?'Erase all organizer items?':review==='remove'?'Delete '+edit?.title+'?':`Save ${kind}: ${title}${kind==='reminder'?' · '+due:''}?`}</Text>
       <TeachButton label="Confirm organizer change" disabled={busy} onPress={()=>void confirm()}/><TeachButton label="Cancel review" disabled={busy} onPress={()=>setReview(null)}/>
     </>:<>
       <View style={{flexDirection:'row',flexWrap:'wrap',gap:6}}>{organizerKinds.map(k=><TeachButton key={k} selected={kind===k} label={k} disabled={busy} onPress={()=>{setKind(k);setDue(k==='reminder'?day:'');}}/>)}</View>
       {kind==='note'&&!title&&!edit&&<OrganizerVoiceDraft disabled={busy} onDraft={t=>setTitle(prev=>prev||t)}/>}
       <TextInput accessibilityLabel="Organizer title" value={title} editable={!busy} maxLength={MAX_ORGANIZER_TITLE} onChangeText={setTitle} placeholder="Short item" placeholderTextColor={c.muted} autoComplete="off" style={{minHeight:44,borderWidth:1,borderColor:c.border,color:c.text,padding:8}}/>
       {kind==='reminder'&&<TextInput accessibilityLabel="Reminder date" value={due} editable={!busy} maxLength={10} onChangeText={setDue} placeholder="YYYY-MM-DD" placeholderTextColor={c.muted} style={{minHeight:44,borderWidth:1,borderColor:c.border,color:c.text,padding:8}}/>}
       <TeachButton label="Review organizer item" disabled={busy||!title.trim()} onPress={()=>{try{setTitle(cleanMemoryText(title));setReview('save');setError('');}catch{setError('Use a short non-sensitive title.');}}}/>
       {edit&&<><TeachButton label="Review item deletion" disabled={busy} onPress={()=>setReview('remove')}/><TeachButton label="Cancel item edit" disabled={busy} onPress={reset}/></>}
       <TeachButton label="Turn off and erase organizer" disabled={busy} onPress={()=>setReview('disable')}/>
     </>}
     {!!error&&<Text style={{color:c.error}} accessibilityLiveRegion="polite">{error}</Text>}
   </>}
 </View>;
}
