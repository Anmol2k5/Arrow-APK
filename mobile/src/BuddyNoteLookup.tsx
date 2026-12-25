import {useLayoutEffect,useRef,useState} from 'react';
import {AppState,Platform,Text,View} from 'react-native';
import {repository} from './assistantLocalRepository';
import {searchOrganizerNotes} from './organizerCore';
import {useArrowTheme} from './arrowTheme';
import {TeachButton} from './TeachingControls';
import {validateSkillDraft} from './buddySkillCore';

/** Read-only, foreground and explicitly reviewed. No note is sent to a model,
 * offered as executable instructions, spoken by Buddy or kept as task context. */
export function BuddyNoteLookup({query,owns,close}:{query:string;owns():boolean;close():void}){
  const {colors:c}=useArrowTheme();
  const [matches,setMatches]=useState<readonly string[]|null>(null),[notice,setNotice]=useState('');
  const live=useRef(false),generation=useRef(0),pending=useRef(false),approved=useRef(false),revoked=useRef(false);
  const permission=useRef(owns);permission.current=owns;
  useLayoutEffect(()=>{
    live.current=true;
    const revoke=()=>{
      generation.current++;revoked.current=true;pending.current=false;approved.current=false;
      setMatches(null);setNotice('The local review changed. Close this search and ask again.');
    };
    // A privacy/organizer change after reading also invalidates any visible result.
    // No automatic rescan, no read triggered by mount or repository subscription.
    const removed=repository.subscribe(revoke);
    const state=AppState.addEventListener('change',v=>{if(v!=='active')revoke();});
    const blur=Platform.OS==='android'?AppState.addEventListener('blur',revoke):null;
    return()=>{live.current=false;generation.current++;pending.current=false;approved.current=false;removed();state.remove();blur?.remove();};
  },[]);
  const valid=()=>!revoked.current&&live.current&&permission.current()&&AppState.currentState==='active';
  async function lookup(){
    if(!valid()||approved.current||pending.current||!validateSkillDraft({skill:'organizer.find-note',topic:query}))return;
    approved.current=true;pending.current=true;const ticket=++generation.current;
    setNotice('Searching saved notes locally…');
    try{
      const local=await repository.load();
      // Never render stale text after Stop, window loss or a privacy change.
      if(!valid()||ticket!==generation.current)return;
      if(local.privacyMode||!local.memoryEnabled||!local.organizer){
        setNotice('Saved notes are unavailable. Enable local memory and the organizer yourself if desired.');return;
      }
      const rows=searchOrganizerNotes(local.organizer,query);
      setMatches(rows.map(row=>row.title));setNotice(rows.length?'Matching saved notes on this phone.':'No matching saved notes on this phone.');
    }catch{
      if(valid()&&ticket===generation.current)setNotice('Could not read saved notes on this phone.');
    }finally{if(ticket===generation.current)pending.current=false;}
  }
  return <View style={{padding:12,gap:8}}>
    <Text accessibilityRole="header" style={{color:c.text,fontWeight:'700'}}>Find a saved note</Text>
    <Text selectable style={{color:c.text}}>Search words: {query}</Text>
    <Text style={{color:c.muted}}>Arrow reads saved notes only after you choose this local search. It does not change, speak or send them. Results stay in this view.</Text>
    <TeachButton label="Search saved notes once locally" disabled={approved.current||revoked.current} onPress={()=>void lookup()}/>
    {!!notice&&<Text accessibilityLiveRegion="polite" style={{color:c.text}}>{notice}</Text>}
    {matches?.map((text,i)=><Text selectable key={i} style={{color:c.text}}>{text}</Text>)}
    <TeachButton label="Close saved-note search" onPress={close}/>
  </View>;
}
