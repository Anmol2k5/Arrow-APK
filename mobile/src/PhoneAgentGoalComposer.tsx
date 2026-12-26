import { useEffect, useRef, useState } from 'react';
import { AppState, Pressable, Text, TextInput, View } from 'react-native';
import { useAssistantStopParticipant } from './assistantStop';
import { useArrowTheme } from './arrowTheme';
import { ASSISTANT_PROVIDERS, ASSISTANT_PROVIDER_LABELS, reviewedProviderNotice, type AssistantProvider } from './assistantTransport';
import { prepareAgentGoal, requestAgentGoalOutcome, type GoalRequest } from './phoneAgentGoal';
import { describeStep, type AgentStep } from './phoneAgentPlan';
import { goalClarification, localAgentGoal } from './phoneAgentLocalGoal';

export function PhoneAgentGoalComposer({onDraft}:{onDraft:(steps:readonly AgentStep[])=>void}) {
  const {colors:c}=useArrowTheme();
  const [open,setOpen]=useState(false),[goal,setGoal]=useState(''),[endpoint,setEndpoint]=useState(''),[token,setToken]=useState('');
  const [provider,setProvider]=useState<AssistantProvider>('openai'),[review,setReview]=useState<GoalRequest|null>(null),[busy,setBusy]=useState(false),[note,setNote]=useState('');
  const pending=useRef<GoalRequest|null>(null),flight=useRef<AbortController|null>(null),alive=useRef(true),focused=useRef(true);
  type LocalReview={steps:readonly AgentStep[];goal:string;expires:number};
  const localOwner=useRef<LocalReview|null>(null),shown=useRef(false),sendUntil=useRef(0);
  const [local,setLocal]=useState<LocalReview|null>(null);
  const fg=()=>shown.current&&alive.current&&focused.current&&AppState.currentState==='active';
  function revoke(){pending.current=null;localOwner.current=null;sendUntil.current=0;const c=flight.current;flight.current=null;c?.abort();}
  function stop(){revoke();setReview(null);setLocal(null);setBusy(false);setToken('');}
  function close(){shown.current=false;stop();setOpen(false);setNote('');setGoal('');setEndpoint('');}
  useAssistantStopParticipant(open,close);
  useEffect(()=>{
    alive.current=true;
    const blur=AppState.addEventListener('blur',()=>{focused.current=false;stop();});
    const focus=AppState.addEventListener('focus',()=>{focused.current=true;});
    const phase=AppState.addEventListener('change',state=>{if(state!=='active'){focused.current=false;stop();}else focused.current=true;});
    return ()=>{alive.current=false;revoke();blur.remove();focus.remove();phase.remove();};
  },[]);
  useEffect(()=>{
    if(!local)return;
    const timer=setTimeout(()=>{if(localOwner.current===local){localOwner.current=null;setLocal(null);}},Math.max(0,local.expires-performance.now()));
    return ()=>clearTimeout(timer);
  },[local]);
  useEffect(()=>{
    if(!review)return;
    const timer=setTimeout(()=>{if(pending.current===review){stop();setNote('Request review expired. Nothing was sent.');}}, Math.max(0,sendUntil.current-performance.now()));
    return ()=>clearTimeout(timer);
  },[review]);
  function prepareLocal(){
    if(!fg()||flight.current||pending.current)return;
    const result=localAgentGoal(goal);
    if(result.kind==='clarify'){localOwner.current=null;setLocal(null);setNote(goalClarification(result.issue));return;}
    localOwner.current={steps:result.steps,goal,expires:performance.now()+30000};setLocal(localOwner.current);setNote('');
  }
  function applyLocal(){
    if(!local||localOwner.current!==local||!fg()||local.goal!==goal||performance.now()>=local.expires||flight.current||pending.current)return;
    const {steps}=local;close();onDraft(steps);
  }
  function prepare(){
    if(!fg()||flight.current||local)return;
    try {const request=prepareAgentGoal({goal,endpoint,token,provider});pending.current=request;sendUntil.current=performance.now()+30000;setReview(request);setNote('');}
    catch {setNote('Use a short non-private goal, a valid HTTPS relay and relay access token. Do not enter a provider API key.');}
  }
  async function send(request:GoalRequest){
    if(!fg()||flight.current||pending.current!==request)return;
    if(performance.now()>=sendUntil.current){stop();setNote('Request review expired. Nothing was sent.');return;}
    pending.current=null;const abort=new AbortController();flight.current=abort;setBusy(true);setNote('');
    try{
      const outcome=await requestAgentGoalOutcome(request,abort.signal);
      if(fg() && flight.current===abort){
        if(outcome.kind==='clarify')setNote(goalClarification(outcome.issue));
        else{close();onDraft(outcome.steps);}
      }
    }catch(error){if(fg()&&flight.current===abort)setNote(reviewedProviderNotice(error,'No usable draft returned.')+' Nothing ran. Try a simpler goal or add steps manually.');}
    finally{if(alive.current&&flight.current===abort)stop();}
  }
  const button=(label:string,fn:()=>void,selected=false)=> <Pressable key={label} accessibilityRole="button" accessibilityState={{selected}}
    onPress={fn} style={{padding:10,minHeight:44,borderRadius:9,justifyContent:'center',backgroundColor:selected?c.accent:c.soft}}>
    <Text style={{color:selected?c.onAccent:c.navy,fontWeight:'700'}}>{label}</Text></Pressable>;
  const input=(name:string,value:string,onChangeText:(s:string)=>void,n:number,secure=false)=><TextInput accessibilityLabel={name} placeholder={name}
    placeholderTextColor={c.muted} value={value} onChangeText={onChangeText} secureTextEntry={secure} autoCorrect={false} autoCapitalize="none"
    autoComplete="off" importantForAutofill="no" maxLength={n} style={{minHeight:46,color:c.text,borderColor:c.border,borderWidth:1,borderRadius:8,padding:8}}/>;
  if(!open)return button('Draft steps from a goal',()=>{if(alive.current&&focused.current&&AppState.currentState==='active'){shown.current=true;setOpen(true);}});
  return <View style={{gap:8,paddingVertical:6}}>
    <Text accessibilityRole="header" style={{color:c.text,fontWeight:'700'}}>Draft a phone task</Text>
    <Text style={{color:c.muted}}>Describe a search, scroll, or exact button label. Only the goal goes to the selected relay. No screen image, app inventory or screen text is attached.</Text>
    {local?<View style={{gap:8}}>
      <Text style={{color:c.muted}}>Draft made on this phone. No app has opened and nothing has run.</Text>
      {local.steps.map((step,index)=><Text key={index} style={{color:c.text}}>{index+1}. {describeStep(step)}</Text>)}
      {button('Use offline draft',applyLocal,true)}
      {button('Back to editing the goal',()=>{localOwner.current=null;setLocal(null);})}
    </View>:!review?<>
      {input('Goal, e.g. Search for electric cars, then scroll',goal,text=>{localOwner.current=null;setGoal(text);setLocal(null);setNote('');},400)}
      {button('Preview offline draft',prepareLocal,true)}
      <Text style={{color:c.muted}}>Optional: request a draft from your configured AI provider.</Text>
      {input('HTTPS relay address',endpoint,setEndpoint,512)}
      {input('Relay access token',token,setToken,128,true)}
      <View style={{flexDirection:'row',flexWrap:'wrap',gap:5}}>{ASSISTANT_PROVIDERS.map(p=>button(ASSISTANT_PROVIDER_LABELS[p],()=>setProvider(p),p===provider))}</View>
      {button('Review goal request',prepare)}
    </>:<>
      <Text selectable style={{color:c.text}}>{ASSISTANT_PROVIDER_LABELS[review.provider]} via {review.endpoint}{'\n'}{review.prompt}</Text>
      {!busy&&button('Send goal for an editable draft',()=>void send(review))}
      {busy&&<Text accessibilityLiveRegion="polite" style={{color:c.muted}}>Requesting draft…</Text>}
    </>}
    {button(busy?'Stop draft request':'Close goal draft',close)}
    {!!note&&<Text accessibilityLiveRegion="polite" style={{color:c.error}}>{note}</Text>}
  </View>;
}
