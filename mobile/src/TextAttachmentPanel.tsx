import { requireOptionalNativeModule } from 'expo';
import { useCallback, useEffect, useLayoutEffect, useRef, useState } from 'react';
import { AppState, Platform, Pressable, ScrollView, StyleSheet, Text, View } from 'react-native';
import { currentSelection, type SelectionOwner } from './textAttachmentCore';
import { useArrowTheme } from './arrowTheme';
const adapter=Platform.OS==='android'?requireOptionalNativeModule<{
  chooseTextAttachment?():Promise<string|null>;
  reviewTextAttachment?(ticket:string):Promise<string>;
  discardTextAttachment?(ticket:string):Promise<void>;
}>('ArrowChatClipboard'):null;
type Phase = 'idle'|'choosing'|'selected'|'reading'|'preview';
type Owner = SelectionOwner;
type Props = Owner & { active: boolean; onDraft(text:string):void };
const warning='Choose a local UTF-8 .txt file in Android Files or Downloads (16 KB and 4,000 characters maximum). No file is uploaded.';
function Action({label,press}:{label:string;press():void}){
  const {colors}=useArrowTheme();
  return <Pressable accessibilityRole="button" onPress={press} style={({pressed})=>[style.action,{backgroundColor:colors.soft,opacity:pressed?0.8:1}]}>
    <Text style={[style.label,{color:colors.navy}]}>{label}</Text></Pressable>;
}
/** Picking yields only an opaque ticket. Reading bytes and adding the exact preview are separate foreground taps. */
export function TextAttachmentPanel(props:Props){
  const {colors}=useArrowTheme();
  const [phase,renderPhase]=useState<Phase>('idle');const step=useRef<Phase>('idle');
  const phaseTo=(s:Phase)=>{step.current=s;renderPhase(s);};
  const [preview,setPreview]=useState('');const [notice,setNotice]=useState('');
  const ticket=useRef<string|null>(null);const version=useRef(0);
  const current=useRef(props);current.current=props;
  const valid=(marker:number, owner:Owner)=>currentSelection(marker,version.current,owner,current.current);
  const focused=()=>current.current.active && current.current.scope && AppState.currentState==='active';
  const invalidate=useCallback(()=>{
    ++version.current;
    const old=ticket.current; ticket.current=null;
    if(old)void adapter?.discardTextAttachment?.(old).catch(()=>{});
  },[]);
  const clear=useCallback(()=>{invalidate();step.current='idle';renderPhase('idle');setPreview('');setNotice('');},[invalidate]);
  useLayoutEffect(()=>{clear(); return invalidate;},[props.scope,props.relay,props.history,props.draft,clear,invalidate]);
  useEffect(()=>{
    function hide(){
      // The system document picker legitimately takes focus; retain no file contents during this phase.
      if(step.current!=='choosing')clear();
    }
    const sub=AppState.addEventListener('change',s=>{if(s!=='active')hide();});
    const blur=Platform.OS==='android'?AppState.addEventListener('blur',hide):null;
    return ()=>{sub.remove();blur?.remove();};
  },[clear]);
  useEffect(()=>{
    if(!props.active && (step.current==='preview'||step.current==='reading'))clear();
  },[props.active,clear]);
  useEffect(()=>{
    if(phase==='idle')return;
    const marker=version.current;
    const timer=setTimeout(()=>{if(marker===version.current)clear();},phase==='choosing'?120_000:60_000);
    return ()=>clearTimeout(timer);
  },[phase,clear]);

  async function choose(){
    if(!focused() || step.current!=='idle' || !adapter?.chooseTextAttachment)return;
    const owner=current.current,marker=++version.current;phaseTo('choosing');setNotice('');
    try {
      const key=await adapter.chooseTextAttachment();
      if(!valid(marker,owner)){if(key)void adapter.discardTextAttachment?.(key).catch(()=>{});return;}
      ticket.current=key; phaseTo(key?'selected':'idle');
    } catch {if(valid(marker,owner)){clear();setNotice(warning);}}
  }
  async function read(){
    const key=ticket.current;
    if(!focused() || step.current!=='selected' || !key || !adapter?.reviewTextAttachment)return;
    const owner=current.current,marker=++version.current;ticket.current=null;phaseTo('reading');
    try{
      const text=await adapter.reviewTextAttachment(key);
      if(!valid(marker,owner) || !focused())return;
      if(!text.trim() || text.length>4000)throw new Error();
      setPreview(text);phaseTo('preview');
    } catch{if(valid(marker,owner)){clear();setNotice('Selection expired or was not a supported local plain-text file.');}}
  }
  if(!props.active || !props.scope || !adapter?.chooseTextAttachment || !adapter.reviewTextAttachment)return null;
  return <View style={style.box}>
    <Text style={[style.body,{color:colors.muted}]}>{warning}</Text>
    {phase==='idle' && <Action label="Choose text attachment" press={()=>{void choose();}}/>}
    {phase==='choosing' && <Text accessibilityLiveRegion="polite" style={{color:colors.muted}}>Waiting for Android Files…</Text>}
    {phase==='selected' && <Action label="Review selected text on this phone" press={()=>{void read();}}/>}
    {phase==='reading' && <Text accessibilityLiveRegion="polite" style={{color:colors.muted}}>Reading the selected file…</Text>}
    {phase==='preview' && <>
      <Text accessibilityRole="header" style={[style.label,{color:colors.text}]}>Text attachment preview</Text>
      <ScrollView nestedScrollEnabled style={[style.preview,{borderColor:colors.border}]}><Text selectable style={[style.body,{color:colors.text}]}>{preview}</Text></ScrollView>
      <Text style={[style.body,{color:colors.muted}]}>Only this text will be placed in the editable Chat draft. Review for private information before choosing Send.</Text>
      <Action label="Use preview as unsent draft" press={()=>{
        if(step.current!=='preview'||!focused()||!preview)return;
        const text=preview;clear();props.onDraft(text);
      }}/>
    </>}
    {phase!=='idle' && <Action label="Discard attachment" press={clear}/>}
    {!!notice && <Text accessibilityLiveRegion="polite" style={{color:colors.error}}>{notice}</Text>}
  </View>;
}
const style=StyleSheet.create({box:{gap:6},action:{minHeight:48,borderRadius:12,padding:10,alignItems:'center',justifyContent:'center'},
  label:{fontSize:14,fontWeight:'700'},body:{fontSize:14,lineHeight:21},preview:{maxHeight:160,padding:8,borderWidth:1,borderRadius:8}});
