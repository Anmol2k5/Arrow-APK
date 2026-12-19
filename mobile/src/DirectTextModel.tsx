import { useEffect, useMemo, useRef, useState } from 'react';
import { AppState, Platform, Pressable, StyleSheet, Text, TextInput, View } from 'react-native';
import { useArrowTheme } from './arrowTheme';
import { prepareDirectCatalog, listDirectModels, type CatalogReview, directReviewGate, DIRECT_MAX_TEXT, DirectModelError, prepareDirectText, sendDirectText, type DirectReview, type DirectResult } from './directTextModelCore';

function Action({label,disabled,onPress}:{label:string;disabled?:boolean;onPress():void}){
  const {colors}=useArrowTheme(),styles=useMemo(()=>makeStyles(colors),[colors]);
  return <Pressable accessibilityRole="button" accessibilityState={{disabled:!!disabled}} disabled={disabled} onPress={onPress}
    style={[styles.button,disabled&&styles.dim]}><Text style={styles.buttonText}>{label}</Text></Pressable>;
}
export function DirectTextModel({active}:{active:boolean}){
  const {colors}=useArrowTheme(),styles=useMemo(()=>makeStyles(colors),[colors]);
  const [open,setOpen]=useState(false),[url,setUrl]=useState(''),[model,setModel]=useState(''),[token,setToken]=useState('');
  const [text,setText]=useState(''),[review,setReview]=useState<DirectReview|CatalogReview|null>(null),[result,setResult]=useState<DirectResult|null>(null);
  const [modelIds,setModelIds]=useState<string[]>([]);
  const [busy,setBusy]=useState(false),[notice,setNotice]=useState('');const task=useRef<AbortController|null>(null);
  const form=useRef({url:'',model:'',text:'',token:''});
  const visible=useRef(false),gate=useRef(directReviewGate());visible.current=active&&open;
  function stop(){const old=task.current;task.current=null;old?.abort();setBusy(false);}
  function hide(){visible.current=false;stop();gate.current.clear();form.current={url:'',model:'',text:'',token:''};setOpen(false);setUrl('');setModel('');setModelIds([]);setToken('');setText('');setReview(null);setResult(null);setNotice('');}
  useEffect(()=>{if(!active)hide();},[active]);
  useEffect(()=>{const l=AppState.addEventListener('change',v=>{if(v!=='active')hide();});
    const blur=Platform.OS==='android'?AppState.addEventListener('blur',hide):null;
    return ()=>{l.remove();blur?.remove();visible.current=false;gate.current.clear();form.current={url:'',model:'',text:'',token:''};const c=task.current;task.current=null;c?.abort();};},[]);
  const fg=()=>visible.current&&AppState.currentState==='active';
  function prepare(probe:boolean|'catalog'=false){
    if(!fg()||task.current)return;
    try{const f=form.current;const r=probe==='catalog'?prepareDirectCatalog(f.url):prepareDirectText(f.url,f.model,probe?'Arrow connection check. Reply with OK.':f.text);gate.current.arm(r);
      setReview(r);setResult(null);setNotice('');}
    catch(e){setNotice(e instanceof DirectModelError?e.message:'Check the request.');}
  }
  function clearReview(){gate.current.clear();setReview(null);}
  function edit(field:'url'|'model'|'token'|'text',value:string){
    // A queued input event invalidates the pending decision synchronously, before a React re-render.
    gate.current.clear();setReview(null);
    if(task.current){stop();}
    const f=form.current;
    if(field==='url'){setModelIds([]);f.url=value;f.token='';setUrl(value);setToken('');}
    else if(field==='model'){f.model=value;setModel(value);}
    else if(field==='token'){setModelIds([]);f.token=value;setToken(value);}
    else {f.text=value;setText(value);}
    setResult(null);setNotice('');
  }
  async function send(){
    if(!fg()||!review||task.current||!gate.current.consume(review))return;
    const c=new AbortController();task.current=c;const approvedToken=form.current.token;setBusy(true);setNotice('Waiting for the model server…');
    try{if('catalog' in review){
        const ids=await listDirectModels(review,approvedToken,c.signal);
        if(task.current===c&&fg()){setModelIds(ids);setNotice(ids.length?'Choose a server-listed model below, or enter its ID.':'No supported model IDs were returned. You may still enter one.');}
        return;
      }
      const out=await sendDirectText(review,approvedToken,c.signal);
      if(task.current===c&&fg()){setResult(out);setNotice('Received a complete text answer.');}}
    catch(e){if(task.current===c&&fg())setNotice(e instanceof DirectModelError?e.message:'Model request failed.');}
    finally{if(task.current===c){task.current=null;setBusy(false);clearReview();}}
  }
  if(Platform.OS!=='android')return null;
  return <View style={styles.panel}><Text accessibilityRole="header" style={styles.heading}>Direct model server</Text>
    <Text style={styles.body}>Ask an Ollama, LM Studio or compatible text model on a server you trust. No Arrow relay is needed; this is not on-phone inference.</Text>
    <Action label={open?'Close and clear direct session':'Use my HTTPS model server'} disabled={!active} onPress={open?hide:()=>{if(active&&AppState.currentState==='active')setOpen(true);}} />
    {open&&<>
      {!review&&<>
        <Text style={styles.body}>Use a server you control. Only one reviewed prompt is sent. Closing or leaving this view forgets the server token and text.</Text>
        <TextInput value={url} accessibilityLabel="Direct HTTPS server" autoCapitalize="none" autoCorrect={false} autoComplete="off" importantForAutofill="no"
          keyboardType="url" maxLength={512} style={styles.input} placeholder="https://your-model-host" placeholderTextColor={colors.muted}
          onChangeText={v=>edit('url',v)}/>
        <TextInput value={model} accessibilityLabel="Direct server model ID" autoCapitalize="none" autoCorrect={false} autoComplete="off" importantForAutofill="no"
          maxLength={110} style={styles.input} placeholder="Exact model ID on this server" placeholderTextColor={colors.muted} onChangeText={v=>edit('model',v)} />
        <TextInput value={token} accessibilityLabel="Optional private model server token" autoCapitalize="none" autoCorrect={false} autoComplete="off"
          importantForAutofill="no" secureTextEntry maxLength={256} style={styles.input} placeholder="Optional server token (not a provider API key)"
          placeholderTextColor={colors.muted} onChangeText={v=>edit('token',v)} />
        <View style={styles.row}><Action label="Review server model lookup" disabled={!url.trim()} onPress={()=>prepare('catalog')}/></View>
        {!!modelIds.length&&<View style={styles.row}>{modelIds.map(id=><Action key={id} label={'Select '+id} onPress={()=>edit('model',id)}/>)}</View>}
        <TextInput value={text} accessibilityLabel="Direct model question" autoComplete="off" importantForAutofill="no" maxLength={DIRECT_MAX_TEXT}
          multiline style={styles.input} placeholder="One question; no history, screen or memory attached" placeholderTextColor={colors.muted} onChangeText={v=>edit('text',v)} />
        <View style={styles.row}><Action label="Review direct request" disabled={!text.trim()} onPress={()=>prepare()}/>
        <Action label="Review connection check" onPress={()=>prepare(true)} /></View>
      </>}
      {review&&<><Text style={styles.heading}>Review this transmission</Text>
        <Text selectable style={styles.body}>Server: {review.url}{'\n'}{'catalog' in review?'Request: available model IDs only':'Model: '+review.model}{'\n'}Server token: {token?'included for this destination':'none'}</Text>
        <Text selectable style={styles.body}>{'catalog' in review?'Read model IDs from this server. No prompt, history, device data or model download.':review.text}</Text>
        <View style={styles.row}>{busy?<Action label="Stop request" onPress={()=>{stop();clearReview();setNotice('Stopped waiting. Data already sent cannot be recalled.');}}/>:<>
          <Action label={'catalog' in review?'Request model IDs from this server':'Send this text to this server'} onPress={()=>void send()} /><Action label="Cancel review" onPress={clearReview}/></>}</View></>}
      {!!notice&&<Text accessibilityLiveRegion="polite" style={styles.body}>{notice}</Text>}
      {result&&<><Text accessibilityRole="header" style={styles.heading}>Answer</Text><Text selectable style={styles.body}>{result.text}</Text>
        <Text style={styles.body}>{result.usage?'Server-reported tokens: '+result.usage.input+' input · '+result.usage.output+' output':'Token usage not reported.'} No price estimate.</Text></>}
    </>}
  </View>;
}
const makeStyles=(c:ReturnType<typeof useArrowTheme>['colors'])=>StyleSheet.create({panel:{padding:14,gap:8,borderColor:c.border,borderWidth:1,borderRadius:14,backgroundColor:c.paper},
  body:{fontSize:14,color:c.muted},heading:{fontSize:16,fontWeight:'700',color:c.text},
  row:{flexDirection:'row',flexWrap:'wrap',gap:8},input:{minHeight:44,padding:10,borderWidth:1,borderColor:c.border,borderRadius:10,color:c.text},
  button:{backgroundColor:c.soft,minHeight:44,justifyContent:'center',borderRadius:10,padding:10},buttonText:{fontWeight:'700',color:c.navy},dim:{opacity:0.55}});
