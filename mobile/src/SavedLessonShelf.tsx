import * as SecureStore from 'expo-secure-store';
import { useEffect, useRef, useState } from 'react';
import { AppState, Text, TextInput, View } from 'react-native';
import { useArrowTheme } from './arrowTheme';
import { savedLessonRepository, MAX_SAVED_LESSONS, type LessonOrigin, type LessonRow } from './savedLessonCore';
import type { LessonLocale, TeachingLesson } from './teachingLesson';
import { TeachButton } from './TeachingControls';

import type {TeachingBookmark} from './teachingBookmark';

const key=(id:number)=>'arrow.saved-lesson.v1.'+id;
const options={keychainAccessible:SecureStore.WHEN_UNLOCKED_THIS_DEVICE_ONLY};
const repository=savedLessonRepository({
  get:id=>SecureStore.getItemAsync(key(id),options),
  put:(id,raw)=>SecureStore.setItemAsync(key(id),raw,options),
  remove:id=>SecureStore.deleteItemAsync(key(id),options),
});

type Current={origin:LessonOrigin;locale:LessonLocale;lesson:TeachingLesson;bookmark?:TeachingBookmark};
const originName={demo:'Offline demo',ai:'AI lesson',diagram:'Offline diagram'};

export function SavedLessonShelf({current,foreground,onLoad,onRename}:{current:Current;foreground():boolean;onLoad(current:Current,name:string,id:number,savedAt:number):void;onRename(id:number,savedAt:number,name:string):void}){
  const {colors:c}=useArrowTheme(),[rows,setRows]=useState<LessonRow[]|null>(null),[notice,setNotice]=useState('');
  const [name,setName]=useState<string|null>(null),[renaming,setRenaming]=useState<(LessonRow&{kind:'lesson'})|null>(null),[deleting,setDeleting]=useState<number|null>(null),[busy,setBusy]=useState(false);
  const owner=useRef<object|null>(null),mounted=useRef(false);
  useEffect(()=>{mounted.current=true;void run(async next=>{const rows=await repository.list();if(owns(next))setRows(rows);});return ()=>{mounted.current=false;owner.current=null;};},[]);
  function owns(next:object){return owner.current===next&&mounted.current&&foreground()&&AppState.currentState==='active';}
  async function run(fn:(next:object)=>Promise<void>){
    if(owner.current||!mounted.current||!foreground())return;
    const next={};owner.current=next;setBusy(true);setNotice('');
    try{
      if(!await SecureStore.isAvailableAsync())throw Error('Local encrypted storage is not available.');
      if(owns(next))await fn(next);
    }catch(e){if(owns(next))setNotice(e instanceof Error && /^Use a visible|^Saved lessons are full|^This saved lesson is unavailable/.test(e.message)
      ? e.message : 'Couldn’t access encrypted lesson storage on this device.');}
    finally{if(owner.current===next){owner.current=null;if(mounted.current)setBusy(false);}}
  }
  function save(){
    if(name===null)return;
    const snapshot={...current,name},row=renaming;
    void run(async next=>{
      if(row===null)await repository.save(snapshot.name,snapshot.origin,snapshot.locale,snapshot.lesson,Date.now(),snapshot.bookmark);
      else {
        const renamed=await repository.rename(row.id,snapshot.name);
        if(owns(next))onRename(row.id,row.savedAt,renamed);
      }
      if(!owns(next))return;
      setName(null);setRenaming(null);
      const rows=await repository.list();
      if(owns(next)){setRows(rows);setNotice(row===null?'Lesson saved for offline playback.':'Saved lesson renamed.');}
    });
  }
  function open(row:LessonRow){
    if(row.kind!=='lesson'||deleting!==null||name!==null)return;
    void run(async next=>{
      const stored=await repository.load(row.id);
      if(owns(next))onLoad(stored,stored.name,row.id,stored.savedAt);
    });
  }
  function erase(id:number){
    if(deleting!==id)return;
    void run(async next=>{
      await repository.delete(id);
      if(!owns(next))return;
      setDeleting(null);
      const rows=await repository.list();
      if(owns(next)){setRows(rows);setNotice('Saved lesson deleted.');}
    });
  }
  return <View style={{gap:8}}>
    <Text accessibilityRole="header" style={{color:c.text,fontWeight:'700'}}>Saved lessons</Text>
    <Text style={{color:c.muted}}>Only lessons you name and save stay encrypted on this device. Reopen offline, paused at your saved place and speed. Your marks, quiz responses, and credentials aren’t saved.</Text>
    {rows&&<Text style={{color:c.muted}}>{rows.length} of {MAX_SAVED_LESSONS} slots used</Text>}
    {busy&&<Text accessibilityLiveRegion="polite" style={{color:c.muted}}>Updating saved lessons…</Text>}
    {!busy&&!rows&&<TeachButton label="Reload saved lessons" onPress={()=>void run(async next=>{const list=await repository.list();if(owns(next))setRows(list);})}/>}
    {name===null?<TeachButton label="Name and save current lesson" disabled={busy||deleting!==null||!rows||rows.length>=MAX_SAVED_LESSONS} onPress={()=>{
      if(foreground())setName(current.lesson.title.slice(0,60).replace(/[\ud800-\udbff]$/u,''));
    }}/>:<>
      <TextInput accessibilityLabel="Saved lesson name" value={name} onChangeText={setName} maxLength={60} editable={!busy}
        style={{color:c.text,borderColor:c.border,borderWidth:1,borderRadius:10,minHeight:44,paddingHorizontal:10}}/>
      <TeachButton label={renaming===null?"Save lesson on this device":"Save new lesson name"} primary disabled={busy||!name.trim()} onPress={save}/>
      <TeachButton label="Cancel lesson name edit" disabled={busy} onPress={()=>{setName(null);setRenaming(null);}}/>
    </>}
    {rows?.map(r=><View key={r.id} style={{borderColor:c.border,borderWidth:1,borderRadius:10,padding:9,gap:5}}>
      <Text style={{color:c.text,fontWeight:'700'}}>{r.kind==='lesson'?r.name:'Damaged lesson slot'}</Text>
      {r.kind==='lesson'&&<Text style={{color:c.muted}}>{originName[r.origin]} · {r.locale==='hi-IN'?'Hindi voice':'English voice'}</Text>}
      {deleting===r.id?<>
        <Text style={{color:c.muted}}>Delete this saved copy? This cannot be undone.</Text>
        <TeachButton label="Confirm delete saved lesson" disabled={busy} onPress={()=>erase(r.id)}/>
        <TeachButton label="Keep saved lesson" disabled={busy} onPress={()=>setDeleting(null)}/>
      </>:<>
        {r.kind==='lesson'&&<>
          <TeachButton label={'Open '+r.name+' offline'} disabled={busy||name!==null||deleting!==null} onPress={()=>open(r)}/>
          <TeachButton label={'Rename '+r.name} disabled={busy||name!==null||deleting!==null} onPress={()=>{if(foreground()){setRenaming(r);setName(r.name);}}}/>
        </>}
        <TeachButton label={r.kind==='lesson'?'Delete '+r.name:'Delete damaged slot'} disabled={busy||name!==null||deleting!==null} onPress={()=>{if(foreground())setDeleting(r.id);}}/>
      </>}
    </View>)}
    {!!notice&&<Text accessibilityLiveRegion="polite" style={{color:c.muted}}>{notice}</Text>}
  </View>;
}
