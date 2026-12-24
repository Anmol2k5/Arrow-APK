import {useEffect,useRef,useState} from 'react';
import {AppState,Button,Share,Text,TextInput,View} from 'react-native';
import {MemoryBackupPanel} from './MemoryBackupPanel';
import {loadAssistantLocalPreferences} from './AssistantLocalData';
import type {AccountProfile,createArrowAccount} from './arrowAccount';

export function AccountProfileControls({account,email,color,onDeleted,disabled}:{account:ReturnType<typeof createArrowAccount>;
  email:string;color:string;onDeleted:(cleared:boolean)=>void;disabled:boolean}){
  const [profile,setProfile]=useState<AccountProfile|null>(null),[name,setName]=useState('');
  const [locale,setLocale]=useState<AccountProfile['locale']>(null);
  const [preview,setPreview]=useState(''),[typed,setTyped]=useState(''),[confirm,setConfirm]=useState(false);
  const [message,setMessage]=useState(''),[busy,setBusy]=useState(false);
  const ticket=useRef(0),lock=useRef(false);
  function reset(){ticket.current++;setProfile(null);setPreview('');setTyped('');setConfirm(false);setName('');setLocale(null);setMessage('');}
  useEffect(()=>{
    const listener=AppState.addEventListener('change',state=>{if(state!=='active')reset();});
    return ()=>{ticket.current++;listener.remove();};
  },[]);
  async function run<T>(operation:()=>Promise<T>,done:(result:T)=>void){
    if(disabled||lock.current||AppState.currentState!=='active')return;
    lock.current=true;setBusy(true);const id=ticket.current;setMessage('');
    try{const result=await operation();if(id===ticket.current)done(result);}
    catch(e){if(id===ticket.current)setMessage(e instanceof Error?e.message:'Account action failed.');}
    finally{lock.current=false;setBusy(false);}
  }
  function show(p:AccountProfile){setProfile(p);setName(p.display_name??'');setLocale(p.locale);setPreview('');}
  const locked=disabled||busy;
  return <View>
    <Button title="Load my cloud profile" disabled={locked} onPress={()=>void run(()=>account.loadProfile(),show)}/>
    {profile&&<>
      <Text style={{color}}>Edit your cloud profile. Chats, screen captures and device memory are not synced.</Text>
      <TextInput value={name} onChangeText={v=>{setName(v);setPreview('');}} maxLength={80} accessibilityLabel="Profile display name" editable={!locked} style={{color}}/>
      <View>{([null,'en','hi','hinglish'] as const).map(l=><Button key={l??'none'} disabled={locked}
        title={(locale===l?'Selected: ':'')+(l??'No language preference')} onPress={()=>{setLocale(l);setPreview('');}}/>)}</View>
      <Button title="Preview language from guest preferences" disabled={locked} onPress={()=>void run(()=>loadAssistantLocalPreferences(),prefs=>{
        if(!prefs.language){setMessage('No local language preference is enabled. Nothing was uploaded.');return;}
        const l=({english:'en',hindi:'hi',hinglish:'hinglish'} as const)[prefs.language];
        setLocale(l);setPreview('');setMessage('Language copied to this edit only. Review and select Save profile to upload it. No notes or chats will be sent.');
      })}/>
      <Button title="Save profile to my account" disabled={locked} onPress={()=>void run(()=>account.saveProfile({display_name:name.trim()||null,locale}),p=>{show(p);setMessage('Cloud profile saved.');})}/>
    </>}
    <Button title="Preview account data export" disabled={locked} onPress={()=>void run(()=>account.exportProfile(),value=>{setPreview(value);setConfirm(false);setTyped('');})}/>
    {!!preview&&<><Text selectable style={{color}}>{preview}</Text>
      <Button title="Share this profile JSON…" disabled={locked} onPress={()=>void run(async()=>{const value=preview;setPreview('');await Share.share({message:value});},()=>{})}/>
      <Button title="Close export" onPress={()=>setPreview('')}/></>}
    <MemoryBackupPanel account={account} color={color} disabled={locked}/>
    {!confirm?<Button title="Review account deletion" disabled={locked} onPress={()=>{setConfirm(true);setPreview('');setTyped('');}}/>:<>
      <Text style={{color}}>Permanently delete this Arrow cloud account, profile and any encrypted cloud backup? Local chats and memory stay on this phone. Sign in again first if your session is older than five minutes. Type {email} to confirm.</Text>
      <TextInput accessibilityLabel="Email confirming account deletion" autoCapitalize="none" autoCorrect={false} editable={!locked} maxLength={254} value={typed} onChangeText={setTyped} style={{color}}/>
      <Button title="Permanently delete my Arrow account" disabled={locked||typed.trim().toLowerCase()!==email.toLowerCase()}
        onPress={()=>void run(()=>account.deleteAccount(typed),result=>{reset();onDeleted(result.localCleared);})}/>
      <Button title="Keep my account" disabled={locked} onPress={()=>{setConfirm(false);setTyped('');}}/>
    </>}
    {!!message&&<Text style={{color}} accessibilityLiveRegion="polite">{message}</Text>}
  </View>;
}
