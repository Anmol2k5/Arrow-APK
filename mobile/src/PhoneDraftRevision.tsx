import { useEffect,useRef,useState } from 'react';
import { AppState,Text,TextInput,View } from 'react-native';
import { useArrowTheme } from './arrowTheme';
import { TeachButton } from './TeachingControls';
import { AGENT_REVIEW_MS,describeStep,type AgentStep } from './phoneAgentPlan';
import { applyPhoneCorrection,proposePhoneCorrection,revokePhoneCorrection,type PhoneCorrection } from './phoneDraftCorrection';

export function PhoneDraftRevision({app,steps,onChange}:{app:string;steps:readonly AgentStep[];
  onChange:(old:readonly AgentStep[],next:readonly AgentStep[])=>void}){
  const {colors:c}=useArrowTheme();
  const [open,setOpen]=useState(false),[text,setText]=useState(''),[note,setNote]=useState('');
  const [change,setChange]=useState<PhoneCorrection|null>(null);
  const current=useRef<PhoneCorrection|null>(null),focused=useRef(true),latest=useRef(steps);
  latest.current=steps;
  function revoke(){revokePhoneCorrection(current.current);current.current=null;setChange(null);}
  function clear(){revoke();setOpen(false);setText('');setNote('');}
  useEffect(()=>{
    clear();focused.current=AppState.currentState==='active';
    const blur=()=>{focused.current=false;clear();};
    const a=AppState.addEventListener('blur',blur),b=AppState.addEventListener('focus',()=>{focused.current=true;});
    const d=AppState.addEventListener('change',v=>{if(v!=='active')blur();else focused.current=true;});
    return ()=>{focused.current=false;revokePhoneCorrection(current.current);current.current=null;a.remove();b.remove();d.remove();};
  },[app,steps]);
  useEffect(()=>{
    if(!change)return;
    const t=setTimeout(()=>{if(current.current===change){revoke();setNote('Correction expired. Preview it again.');}},AGENT_REVIEW_MS);
    return ()=>clearTimeout(t);
  },[change]);
  function preview(){
    revoke();if(!focused.current||AppState.currentState!=='active'||steps!==latest.current)return;
    const outcome=proposePhoneCorrection(app,steps,text,performance.now());
    if(outcome.kind==='clarify'){setNote(outcome.message);return;}
    current.current=outcome.change;setChange(outcome.change);setNote('');
  }
  function use(){
    if(!change||current.current!==change||!focused.current||AppState.currentState!=='active')return;
    const next=applyPhoneCorrection(change,app,latest.current,performance.now());revoke();
    if(next){clear();onChange(steps,next);}else setNote('Draft changed or expired. Preview again.');
  }
  if(!open)return <TeachButton label="Revise these steps" onPress={()=>setOpen(true)}/>;
  return <View style={{gap:7}}>
    <Text style={{color:c.text}}>Change this draft only. Nothing runs until a new plan review.</Text>
    {!change?<><TextInput accessibilityLabel="Change to the draft" placeholder="Actually search for jazz instead"
      value={text} onChangeText={setText} maxLength={400} autoCorrect={false} autoComplete="off" importantForAutofill="no"
      style={{minHeight:44,borderColor:c.border,borderWidth:1,borderRadius:9,padding:10,color:c.text}}/>
      <Text style={{color:c.muted}}>Try “replace step 2 with scroll up”, “after step 1 add scroll down” or “remove last step”.</Text>
      <TeachButton label="Preview correction" onPress={preview}/></>:<>
        {change.steps.map((s,i)=><Text key={i} style={{color:c.text}}>{i+1}. {describeStep(s)}</Text>)}
        <TeachButton label="Use revised draft" onPress={use}/>
        <TeachButton label="Change the correction" onPress={revoke}/>
      </>}
    <TeachButton label="Cancel correction" onPress={clear}/>
    {!!note&&<Text accessibilityLiveRegion="polite" style={{color:c.text}}>{note}</Text>}
  </View>;
}
