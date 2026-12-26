import { useIslandActivity } from './ActivityIsland';
import { useEffect, useRef, useState } from 'react';
import { AppState, Platform, Text, TextInput, View } from 'react-native';
import { useArrowTheme } from './arrowTheme';
import { assistantChatEndpoint, reviewedProviderNotice, ASSISTANT_PROVIDER_LABELS, ASSISTANT_PROVIDERS, type AssistantProvider } from './assistantTransport';
import { requestTeachingLesson, teachingRequestText, type TeachingLesson } from './teachingLesson';
import type { DrawingScene } from './drawingScene';
import {plotVideoEquation,videoEquation} from './videoEquation';
import {VideoExcerptPicker} from './VideoExcerptPicker';
import {buildCueConcept,cueConcepts,type CueConcept} from './videoCueConcept';
import {showCueTime,type VideoExcerpt} from './approvedVideoExcerpt';
import { TeachButton } from './TeachingControls';
import type { TeachingLanguage } from './teachingPlayback';
type Form={video?:VideoExcerpt;videoUntil?:number;flow?:boolean;topic:string;url:string;token:string;provider:AssistantProvider;context?:string;board?:DrawingScene};
type Review=Form&{locale:TeachingLanguage;prompt:string;endpoint:string};
const initial:Form={topic:'',url:'',token:'',provider:'openai'};
export function TeachingRequestPanel({locale,contextCaption,diagram,onLesson,onClose,initialTopic,requiredCue,ownsDraft}:{
  requiredCue?:'current'|'previous';ownsDraft?():boolean;initialTopic?:string;locale:TeachingLanguage;contextCaption?:string;diagram?:DrawingScene;onLesson(l:TeachingLesson,source?:'ai'|'diagram'):void;onClose():void;
}) {
  const {colors:c}=useArrowTheme(),[form,setForm]=useState<Form>(()=>({...initial,topic:initialTopic??''})),latest=useRef(form);
  const [review,setReview]=useState<Review|null>(null),approved=useRef<Review|null>(null);
  const [busy,setBusy]=useState(false),[notice,setNotice]=useState('');
  const [selectVideo,setSelectVideo]=useState(!!requiredCue);
  const flight=useRef<AbortController|null>(null),alive=useRef(true);
  function cancel(){const controller=flight.current;flight.current=null;controller?.abort();approved.current=null;}
  useEffect(()=>{
    alive.current=true;
    // Android blur precedes the parent rendering a hidden view. Revoke the review
    // and in-flight response immediately, not just when React unmounts the form.
    function revoke(){alive.current=false;cancel();latest.current=initial;setForm(initial);setReview(null);setBusy(false);setSelectVideo(false);}
    const sub=AppState.addEventListener('change',s=>{if(s!=='active')revoke();});
    const blur=Platform.OS==='android'?AppState.addEventListener('blur',revoke):undefined;
    return()=>{alive.current=false;cancel();latest.current=initial;sub.remove();blur?.remove();};
  },[]);
  function currentCue(f:Form){return !f.video||!!f.videoUntil&&performance.now()<f.videoUntil;}
  useEffect(()=>{
    if(!form.video||!form.videoUntil)return;
    const cue=form.video,timeout=setTimeout(()=>{
      if(latest.current.video!==cue)return;
      cancel();const next={...latest.current,video:undefined,videoUntil:undefined};latest.current=next;setForm(next);setReview(null);setBusy(false);
      setNotice('Video excerpt expired. Select it again.');
    },Math.max(0,form.videoUntil-performance.now()));
    return ()=>clearTimeout(timeout);
  },[form.video,form.videoUntil]);
  useIslandActivity(busy?'teaching':null,()=>{alive.current=false;cancel();latest.current=initial;setForm(initial);setSelectVideo(false);setBusy(false);setReview(null);onClose();},undefined,undefined,true);
  function edit(patch:Partial<Form>) {
    if(ownsDraft?.()===false||!alive.current||AppState.currentState!=='active')return;
    cancel();const next={...latest.current,...patch};latest.current=next;setForm(next);setReview(null);setBusy(false);setNotice('');
  }
  function prepare(){
    if(ownsDraft?.()===false||!alive.current||AppState.currentState!=='active'||flight.current)return;
    try{
      const f=latest.current;if(requiredCue&&!f.video)throw Error('Select a timed subtitle first. Without it the video moment is unknown.');if(!currentCue(f))throw Error('Video excerpt expired. Select it again.');
      const endpoint=assistantChatEndpoint(f.url),token=f.token.trim();
      if(!/^[A-Za-z0-9_-]{32,128}$/.test(token)||/^(?:sk-|AIza[A-Za-z0-9_-]{35}$|gh[pousr]_|github_pat_)/.test(token))
        throw Error('Enter a relay access token, not a provider API key.');
      const r:Review={...f,locale,token,endpoint,prompt:teachingRequestText(f.topic,locale,f.context,f.board,f.flow,f.video)};
      approved.current=r;setReview(r);setNotice('');
    }catch(e){setNotice(e instanceof Error?e.message:'Check your topic and relay settings.');}
  }
  async function send(r:Review) {
    if(ownsDraft?.()===false||!alive.current||AppState.currentState!=='active'||r!==approved.current||flight.current||locale!==r.locale)return;
    if(requiredCue&&!r.video||r.board&&r.board!==diagram||!currentCue(r)||r.video!==latest.current.video)return;
    try {
      if(teachingRequestText(r.topic,r.locale,r.context,r.board,r.flow,r.video)!==r.prompt)return;
    } catch { cancel();setReview(null);setNotice('The drawing changed. Review it again.');return; }
    approved.current=null;const abort=new AbortController();flight.current=abort;setBusy(true);setNotice('');
    try{const lesson=await requestTeachingLesson({topic:r.topic,flow:r.flow,context:r.context,video:r.video,board:r.board,locale:r.locale,endpoint:r.endpoint,
      provider:r.provider,token:r.token,signal:abort.signal,approved:true});
      if(ownsDraft?.()!==false&&alive.current&&flight.current===abort&&AppState.currentState==='active')onLesson(lesson);
    }catch(error){if(alive.current&&flight.current===abort)setNotice(reviewedProviderNotice(error,'No playable lesson was returned. Check your relay or try a narrower topic.')+' The previous board is unchanged.');}
    finally{if(alive.current&&flight.current===abort){flight.current=null;setBusy(false);setReview(null);}}
  }
  function plotSelected(cue:VideoExcerpt){
    if(ownsDraft?.()===false||!alive.current||AppState.currentState!=='active'||latest.current.video!==cue||!currentCue(latest.current)||flight.current)return;
    try{const lesson=plotVideoEquation(cue,locale);if(!lesson)return;
      cancel();latest.current=initial;setForm(initial);onLesson(lesson,'diagram');
    }catch{setNotice('Could not plot this equation. The previous board is unchanged.');}
  }
  function openCueExample(cue:VideoExcerpt,choice:CueConcept){
    if(ownsDraft?.()===false||!alive.current||AppState.currentState!=='active'||latest.current.video!==cue||!currentCue(latest.current)||flight.current)return;
    try{const example=buildCueConcept(cue,choice.kind,locale);if(!example)return;
      cancel();latest.current=initial;setForm(initial);onLesson(example,'diagram');
    }catch{setNotice('The local example could not be built. The previous board is unchanged.');}
  }
  const concepts=form.video?cueConcepts(form.video,locale):[];
  const interpreted=form.video?videoEquation(form.video):null;
  const input={color:c.text,borderColor:c.border,borderWidth:1,borderRadius:10,minHeight:44,padding:10};
  return <View style={{gap:8}}>
    <Text accessibilityRole="header" style={{fontSize:17,fontWeight:'700',color:c.text}}>{contextCaption?'Ask about this step':diagram?'Explain this sketch':'Create an AI lesson'}</Text>
    <Text style={{color:c.muted}}>Only the text you review goes to your relay and selected provider. Screenshots, microphone audio, quiz answers and chat history stay private.</Text>
    {selectVideo?<VideoExcerptPicker seek={requiredCue} ownsDraft={ownsDraft} close={()=>setSelectVideo(false)} pick={video=>{setSelectVideo(false);edit({video,videoUntil:performance.now()+300_000,
        topic:latest.current.topic||'Explain the selected video excerpt step by step.'});}}/>:!review?<>
      <TextInput style={input} accessibilityLabel="Teaching topic or question" placeholder={contextCaption?'What would you like to understand?':'e.g. Why do seasons change?'}
        placeholderTextColor={c.muted} multiline maxLength={280} value={form.topic} onChangeText={topic=>edit({topic})}/>
      {!contextCaption&&!diagram&&(form.video?<><Text selectable style={{color:c.text}}>Selected subtitle: {showCueTime(form.video.startMs)} – {showCueTime(form.video.endMs)}: {form.video.text}</Text>
        {interpreted&&<><Text style={{color:c.text}}>Local plot: {interpreted.formula}</Text>
          <TeachButton label="Plot this equation offline" onPress={()=>{if(form.video)plotSelected(form.video);}}/></>}
        {concepts.length>0&&<View style={{gap:5}}><Text style={{color:c.muted}}>The cue mentions these topics. Choose a separate offline example; its numbers are teaching defaults, not measurements from the video. The board will not contain your transcript.</Text>
          {concepts.map(choice=><View key={choice.kind}><Text style={{color:c.text}}>{choice.name} · example settings: {choice.exampleParameters}</Text>
            <TeachButton label={'Open offline example: '+choice.name} onPress={()=>{if(form.video)openCueExample(form.video,choice);}}/></View>)}</View>}
        <TeachButton label="Forget selected subtitle" onPress={()=>edit({video:undefined,videoUntil:undefined})}/></>:
        <TeachButton label="Use a timed video excerpt" onPress={()=>{if(alive.current&&AppState.currentState==='active')setSelectVideo(true);}}/>)}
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
