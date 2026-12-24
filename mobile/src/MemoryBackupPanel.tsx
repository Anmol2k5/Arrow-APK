import {useEffect,useRef,useState} from 'react';
import {AppState,Button,Text,TextInput,View} from 'react-native';
import type {createArrowAccount} from './arrowAccount';
import {memorySlotLabels,type MemoryCards,type MemorySlot} from './assistantLocalDataCore';
import {backupPayload} from './memoryBackupCore';
import {previewMemoryBackup,restoreEmptyMemory} from './AssistantLocalData';
import {openMemory,sealMemory} from './sealedMemory';
type Backup={revision:string;envelope:string};
type Stage={kind:'review';cards:MemoryCards}|{kind:'key';cards:MemoryCards;envelope:string;key:string}|{kind:'stored';backup:Backup}|
  {kind:'restore';backup:Backup;cards:MemoryCards}|{kind:'delete';backup:Backup};
export function MemoryBackupPanel({account,color,disabled}:{account:ReturnType<typeof createArrowAccount>;color:string;disabled:boolean}){
  const [stage,S]=useState<Stage|null>(null),[key,K]=useState(''),[reveal,R]=useState(false),[busy,B]=useState(false),[note,N]=useState('');
  const epoch=useRef(0),lock=useRef(false);
  function dismiss(){epoch.current++;S(null);K('');R(false);N('');}
  useEffect(()=>{const state=AppState.addEventListener('change',v=>{if(v!=='active')dismiss();});
    const blur=AppState.addEventListener('blur',dismiss);return()=>{epoch.current++;state.remove();blur.remove();};},[]);
  useEffect(()=>{if(!stage)return;const timer=setTimeout(dismiss,120000);return()=>clearTimeout(timer);},[stage]);
  async function run(job:(live:()=>boolean)=>Promise<void>){
    if(lock.current||disabled||AppState.currentState!=='active')return;
    const n=epoch.current,live=()=>n===epoch.current&&AppState.currentState==='active';
    lock.current=true;B(true);N('');
    try{await job(live);}catch{if(live())N('Could not complete this step. Check memory settings, recovery key, connection and cloud snapshot before retrying.');}
    finally{lock.current=false;B(false);}
  }
  const locked=disabled||busy;
  const btn=(title:string,onPress:()=>void,off=false)=><Button title={title} onPress={onPress} disabled={locked||off}/>;
  return <View>
    <Text style={{color}}>Encrypted backup · optionally transfer your reviewed memory cards across devices. No background sync, screenshots, chat or activity.</Text>
    {!stage&&<>
      {btn('Preview my local memory cards',()=>void run(async live=>{
        const cards=await previewMemoryBackup();backupPayload(cards);
        if(live())S({kind:'review',cards});
      }))}
      {btn('Check for my encrypted cloud snapshot',()=>void run(async live=>{
        const backup=await account.readBackup();
        if(live()){if(backup)S({kind:'stored',backup});else N('No cloud backup.');}
      }))}
    </>}
    {stage&&'cards' in stage&&<Text selectable style={{color}}>{Object.entries(stage.cards).map(([k,v])=>memorySlotLabels[k as MemorySlot]+': '+v).join('\n')}</Text>}
    {stage?.kind==='review'&&btn('Encrypt these cards on this phone',()=>void run(async live=>{
      const result=await sealMemory(stage.cards);
      if(live())S({kind:'key',cards:stage.cards,...result});
    }))}
    {stage?.kind==='key'&&<>
      <Text style={{color}}>Save the recovery key somewhere private before uploading. Anyone with the key and snapshot can read these cards. Arrow cannot recover a lost key. Don’t reveal it while screen sharing.</Text>
      {btn(reveal?'Hide recovery key':'Reveal recovery key',()=>R(!reveal))}
      {reveal&&<Text selectable accessibilityLabel="Private recovery key" style={{color}}>{stage.key}</Text>}
      {btn('I saved the key · upload encrypted cards',()=>void run(async live=>{
        if(backupPayload(await previewMemoryBackup())!==backupPayload(stage.cards))throw Error();
        if(!live())return;
        await account.createBackup(stage.envelope);if(live()){dismiss();N('Encrypted cards uploaded. No existing backup was overwritten.');}
      }),!reveal)}
    </>}
    {stage?.kind==='stored'&&<>
      <Text style={{color}}>One cloud snapshot found. Type its recovery key for a local preview.</Text>
      <TextInput accessibilityLabel="Private backup recovery key" value={key} onChangeText={K} maxLength={64} secureTextEntry autoComplete="off"
        autoCorrect={false} autoCapitalize="none" importantForAutofill="no" editable={!locked} style={{color}}/>
      {btn('Decrypt and preview locally',()=>void run(async live=>{
        const cards=await openMemory(stage.backup.envelope,key);
        if(live()){K('');S({kind:'restore',backup:stage.backup,cards});}
      }),key.length!==64)}
      {btn('Review cloud backup deletion',()=>{K('');S({kind:'delete',backup:stage.backup});})}
    </>}
    {stage?.kind==='restore'&&btn('Restore these cards into empty local memory',()=>void run(async live=>{
      if(!live())return;await restoreEmptyMemory(stage.cards);
      if(live()){dismiss();N('Restored the reviewed cards. No existing cards were overwritten.');}
    }))}
    {stage?.kind==='delete'&&<>
      <Text style={{color}}>Delete this encrypted cloud snapshot permanently? Local cards remain unchanged.</Text>
      {btn('Confirm deletion of cloud backup',()=>void run(async live=>{
        await account.deleteBackup(stage.backup.revision);
        if(live()){dismiss();N('This cloud snapshot was deleted.');}
      }))}
    </>}
    {!!stage&&btn('Close backup review',dismiss)}
    {!!note&&<Text style={{color}} accessibilityLiveRegion="polite">{note}</Text>}
  </View>;
}
