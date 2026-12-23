import { useIslandActivity } from './ActivityIsland';
import { useEffect, useRef, useState } from 'react';
import { AppState, Platform, Text, TextInput, View } from 'react-native';
import { useArrowTheme } from './arrowTheme';
import { assistantChatEndpoint, ASSISTANT_PROVIDER_LABELS, ASSISTANT_PROVIDERS, type AssistantProvider } from './assistantTransport';
import { requestTeachingLesson, teachingRequestText, type TeachingLesson } from './teachingLesson';
import type { DrawingScene } from './drawingScene';
import { TeachButton } from './TeachingControls';
import type { TeachingLanguage } from './teachingPlayback';
type Form={flow?:boolean;topic:string;url:string;token:string;provider:AssistantProvider;context?:string;board?:DrawingScene};
type Review=Form&{locale:TeachingLanguage;prompt:string;endpoint:string};
const initial:Form={topic:'',url:'',token:'',provider:'openai'};
export function TeachingRequestPanel({locale,contextCaption,diagram,onLesson,onClose}:{
  locale:TeachingLanguage;contextCaption?:string;diagram?:DrawingScene;onLesson(l:TeachingLesson):void;onClose():void;
}) {
  const {colors:c}=useArrowTheme(),[form,setForm]=useState<Form>(initial),latest=useRef(form);
  const [review,setReview]=useState<Review|null>(null),approved=useRef<Review|null>(null);
  const [busy,setBusy]=useState(false),[notice,setNotice]=useState('');
  const flight=useRef<AbortController|null>(null),alive=useRef(true);
  function cancel(){const controller=flight.current;flight.current=null;controller?.abort();approved.current=null;}
  useEffect(()=>{
    alive.current=true;
    // Android blur precedes the parent rendering a hidden view. Revoke the review
    // and in-flight response immediately, not just when React unmounts the form.
    function revoke(){alive.current=false;cancel();latest.current=initial;setForm(initial);setReview(null);setBusy(false);}
    const sub=AppState.addEventListener('change',s=>{if(s!=='active')revoke();});
    const blur=Platform.OS==='android'?AppState.addEventListener('blur',revoke):undefined;
    return()=>{alive.current=false;cancel();latest.current=initial;sub.remove();blur?.remove();};
  },[]);
  useIslandActivity(busy?'teaching':null,()=>{cancel();setBusy(false);setReview(null);onClose();});
  function edit(patch:Partial<Form>) {
    if(!alive.current||AppState.currentState!=='active')return;
    cancel();const next={...latest.current,...patch};latest.current=next;setForm(next);setReview(null);setBusy(false);setNotice('');
  }
  function prepare(){
    if(!alive.current||AppState.currentState!=='active'||flight.current)return;
    try{
      const f=latest.current,endpoint=assistantChatEndpoint(f.url),token=f.token.trim();
      if(!/^[A-Za-z0-9_-]{32,128}$/.test(token)||/^(?:sk-|AIza[A-Za-z0-9_-]{35}$|gh[pousr]_|github_pat_)/.test(token))
        throw Error('Enter a relay access token, not a provider API key.');
      const r:Review={...f,locale,token,endpoint,prompt:teachingRequestText(f.topic,locale,f.context,f.board,f.flow)};
      approved.current=r;setReview(r);setNotice('');
    }catch(e){setNotice(e instanceof Error?e.message:'Check your topic and relay settings.');}
  }
  async function send(r:Review) {
    if(!alive.current||AppState.currentState!=='active'||r!==approved.current||flight.current||locale!==r.locale)return;
    if(r.board&&r.board!==diagram)return;
    try {
      if(teachingRequestText(r.topic,r.locale,r.context,r.board,r.flow)!==r.prompt)return;
    } catch { cancel();setReview(null);setNotice('The drawing changed. Review it again.');return; }
    approved.current=null;const abort=new AbortController();flight.current=abort;setBusy(true);setNotice('');
    try{const lesson=await requestTeachingLesson({topic:r.topic,flow:r.flow,context:r.context,board:r.board,locale:r.locale,endpoint:r.endpoint,
      provider:r.provider,token:r.token,signal:abort.signal,approved:true});
      if(alive.current&&flight.current===abort&&AppState.currentState==='active')onLesson(lesson);
    }catch{if(alive.current&&flight.current===abort)setNotice('No playable lesson was returned. Check your relay or try a narrower topic. The previous board is unchanged.');}
    finally{if(alive.current&&flight.current===abort){flight.current=null;setBusy(false);setReview(null);}}
  }
  const input={color:c.text,borderColor:c.border,borderWidth:1,borderRadius:10,minHeight:44,padding:10};
  return <View style={{gap:8}}>
    <Text accessibilityRole="header" style={{fontSize:17,fontWeight:'700',color:c.text}}>{contextCaption?'Ask about this step':diagram?'Explain this sketch':'Create an AI lesson'}</Text>
    <Text style={{color:c.muted}}>Only the text you review goes to your relay and selected provider. Screenshots, microphone audio, quiz answers and chat history stay private.</Text>
    {!review?<>
      <TextInput style={input} accessibilityLabel="Teaching topic or question" placeholder={contextCaption?'What would you like to understand?':'e.g. Why do seasons change?'}
        placeholderTextColor={c.muted} multiline maxLength={280} value={form.topic} onChangeText={topic=>edit({topic})}/>
      <TeachButton label="Build a step-by-step flowchart" selected={!!form.flow} onPress={()=>edit({flow:!form.flow})}/>
      {contextCaption&&<><Text style={{color:c.text}}>Current caption: {contextCaption}</Text>
        <TeachButton label={form.context?'Remove caption from request':'Include this caption in request'} selected={!!form.context}
          onPress={()=>edit({context:form.context?undefined:contextCaption.slice(0,320)})}/></>}
      {diagram&&<>
        <Text style={{color:c.muted}}>Optional drawing context includes colors, positions, label text and up to 12 points per stroke. Review it before sending.</Text>
        <TeachButton label={form.board?'Remove drawing from request':'Include drawing in request'} selected={!!form.board}
          onPress={()=>edit({board:form.board?undefined:diagram})}/>
      </>}
      <TextInput style={input} accessibilityLabel="Teaching relay HTTPS address" placeholder="https://your-relay" placeholderTextColor={c.muted}
        autoCapitalize="none" autoCorrect={false} autoComplete="off" keyboardType="url" maxLength={512} value={form.url}
        onChangeText={url=>edit({url,token:''})}/>
      <TextInput style={input} accessibilityLabel="Teaching relay access token" placeholder="Relay token, not a model API key" placeholderTextColor={c.muted}
        secureTextEntry autoCapitalize="none" autoCorrect={false} autoComplete="off" importantForAutofill="no" maxLength={128}
        value={form.token} onChangeText={token=>edit({token})}/>
      <Text style={{color:c.text}}>Model provider</Text><View style={{flexDirection:'row',flexWrap:'wrap',gap:5}}>
        {ASSISTANT_PROVIDERS.map(provider=><TeachButton key={provider} label={ASSISTANT_PROVIDER_LABELS[provider]} selected={form.provider===provider} onPress={()=>edit({provider})}/>)}</View>
      <TeachButton label="Review lesson request" disabled={!form.topic.trim()||!form.url.trim()||!form.token} onPress={prepare}/>
    </>:<>
      <Text selectable style={{color:c.text}}>To: {ASSISTANT_PROVIDER_LABELS[review.provider]} via {review.endpoint}{'\n'}Relay token: included for this address only</Text>
      <Text selectable style={{color:c.muted}}>{review.prompt}</Text>
      <TeachButton label={busy?'Generating lesson…':'Send reviewed lesson request'} primary disabled={busy} onPress={()=>void send(review)}/>
      {!busy&&<TeachButton label="Back to editing" onPress={()=>edit({})}/>}
    </>}
    {!!notice&&<Text accessibilityLiveRegion="polite" style={{color:c.error}}>{notice}</Text>}
    <TeachButton label={busy?'Stop waiting and return to board':'Return without sending'} onPress={()=>{cancel();onClose();}}/>
  </View>;
}
