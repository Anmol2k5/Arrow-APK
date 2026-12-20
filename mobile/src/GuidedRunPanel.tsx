import {IndependentCalculatorTask} from './IndependentCalculatorTask';
import { requireOptionalNativeModule } from 'expo';
import { useEffect, useRef, useState } from 'react';
import { AppState, Platform, Pressable, Text, View } from 'react-native';
import { useArrowTheme } from './arrowTheme';
import { ASSISTANT_PROVIDER_LABELS, streamAssistantChat, type AssistantProvider } from './assistantTransport';
import { createGuidedRun, type BatteryGoal, type GuidedSnapshot } from './GuidedRun';
import { openCooperativeFixture, getCooperativeFixtureResult } from './cooperativeFixture';

type Relay=Readonly<{provider:AssistantProvider; endpoint:string; token:string}>;
const device=Platform.OS==='android' ? requireOptionalNativeModule<{
  readBatterySaverState(): Promise<boolean>;
  openApprovedSetting(id:'battery-saver'): Promise<void>;
}>('ArrowPhoneGuide'):null;
const goals: Record<BatteryGoal,string>={inspect:'Check current state',on:'I want Battery Saver on',off:'I want Battery Saver off'};
const nextText = {
  expired:'The time limit was reached. No pending step is valid.',
  unavailable:'Android could not return a reading or open that page.',
  changed:'The reading or proposal expired or changed. Read again before proceeding.',
  'not-at-goal':'The requested setting is not in effect. Change it yourself before checking again.',
  'invalid-proposal':'The provider did not propose a valid step for this reading. Nothing was executed.',
  limit:'The maximum number of checks was reached. Start a new task if needed.',
};
type FixtureMode='guide'|'agent';
function Choice({title,onPress}:{title:string;onPress():void}) {
  const {colors}=useArrowTheme();
  return <Pressable accessibilityRole="button" onPress={onPress} style={({pressed})=>({
    minHeight:46,justifyContent:'center',alignSelf:'flex-start',paddingHorizontal:14,
    paddingVertical:8,backgroundColor:colors.soft,borderRadius:10,opacity:pressed ? 0.75 : 1})}>
    <Text style={{color:colors.text,fontWeight:'600'}}>{title}</Text></Pressable>;
}
function FixtureControls({active}:{active:boolean}) {
  const {colors}=useArrowTheme();
  const visible=useRef(active);visible.current=active;
  const [mode,setMode]=useState<FixtureMode|null>(null), [status,setStatus]=useState('');
  const launched=useRef<FixtureMode|null>(null), pending=useRef(false), generation=useRef(0);
  useEffect(()=>()=>{generation.current++;launched.current=null;},[]);
  useEffect(()=>{if(!active)setMode(null);},[active]);
  function choose(m:FixtureMode){
    if(!visible.current||pending.current||AppState.currentState!=='active')return;
    generation.current++;launched.current=null;setStatus('');setMode(m);
  }
  async function open(){
    if(!visible.current||!mode||pending.current||AppState.currentState!=='active')return;
    pending.current=true; const id=++generation.current;launched.current=null;
    try{
      await openCooperativeFixture(mode);
      if(id===generation.current){launched.current=mode;setStatus('Return here to check the native session result.');}
    }catch{if(id===generation.current)setStatus('The fixture could not open. No task was verified.');}
    finally{if(id===generation.current){pending.current=false;setMode(null);}}
  }
  async function check(){
    const m=launched.current;
    if(!visible.current||!m||pending.current||AppState.currentState!=='active')return;
    const id=++generation.current;pending.current=true;
    try{
      const r=await getCooperativeFixtureResult();
      if(id!==generation.current||!visible.current||AppState.currentState!=='active')return;
      if(r.mode!==m||r.outcome==='idle') setStatus('No result for this fixture session.');
      else if(r.outcome==='verified' && m==='agent' && r.verifiedSteps===2) setStatus('Verified by the fixture: both approved transitions reached their expected screens.');
      else if(r.outcome==='guided' && m==='guide') setStatus('Guide ended. Arrow highlighted controls and did not perform or verify actions.');
      else if(r.outcome==='running') setStatus('The task is still open; no verified final result yet.');
      else setStatus('The task stopped without a verified completion.');
    }catch{if(id===generation.current)setStatus('The native result is unavailable.');}
    finally{if(id===generation.current)pending.current=false;}
  }
  return <View style={{gap:8}}>
    <Text accessibilityRole="header" style={{color:colors.text,fontWeight:'700'}}>Practice on the companion fixture</Text>
    <Text style={{color:colors.muted}}>Uses only the separately installed Arrow test app. It cannot open personal apps, type into messages, or change phone settings.</Text>
    {!mode ? <>
      <Choice title="Guide me through the fixture" onPress={()=>choose('guide')}/>
      <Choice title="Try an approved two-step task" onPress={()=>choose('agent')}/>
      {launched.current && <Choice title="Check fixture result" onPress={()=>void check()}/>}
    </> : <>
      <Text style={{color:colors.text}}>{mode==='guide' ? 'Guide highlights the next control. You do the tapping.' :
        'Review each proposed step in the fixture. Arrow acts only after your approval; Stop ends the task.'}</Text>
      <Choice title="Open fixture review" onPress={()=>void open()}/>
      <Choice title="Back" onPress={()=>{if(!pending.current)setMode(null);}}/>
    </>}
    {!!status&&<Text accessibilityLiveRegion="polite" style={{color:colors.muted}}>{status}</Text>}
  </View>;
}

export function GuidedRunPanel({active,relay,onClose}:{active:boolean;relay?:Relay|null;onClose():void}){
  const {colors}=useArrowTheme(), ctx=useRef(relay);ctx.current=relay;
  const visible=useRef(active);visible.current=active;
  const live=useRef(true), [,redraw]=useState(0);
  const controller=useRef<ReturnType<typeof createGuidedRun>|null>(null);
  if(!controller.current) controller.current=createGuidedRun({
    now:()=>performance.now(), foreground:()=>live.current&&visible.current&&AppState.currentState==='active',
    readPowerSaver:async()=>{if(!device)throw Error();return device.readBatterySaverState();},
    openPowerSettings:async()=>{if(!device)throw Error();await device.openApprovedSetting('battery-saver');},
    suggest:async(prompt,signal)=>{
      const dest=ctx.current;if(!dest)throw Error();
      return streamAssistantChat({...dest,messages:[{role:'user',content:prompt}],signal,timeoutMs:15000});
    },
  },()=>{if(live.current)redraw(n=>n+1);});
  const c=controller.current;
  useEffect(()=>{
    live.current=true;
    const a=AppState.addEventListener('change',s=>{if(s!=='active')c.pause();});
    const b=AppState.addEventListener('blur',c.pause);
    const t=setInterval(()=>c.tick(),500);
    return ()=>{live.current=false;c.cancel();a.remove();b.remove();clearInterval(t);};
  },[c]);
  useEffect(()=>{if(!active)c.pause();},[c,active]);
  useEffect(()=>{c.cancel();},[c,relay?.provider,relay?.token,relay?.endpoint]);
  const v:GuidedSnapshot=c.snapshot(), rev=v.rev, done=['idle','completed','failed','cancelled'].includes(v.phase);
  const status = v.reason ? nextText[v.reason] : ({
    idle:'Choose the result you want. Arrow checks the actual Android state; only you can change it.',
    permission:'Allow Arrow to read the on/off state for this task? No screen, text, or credentials are read.',
    observe:'Ready for a fresh local reading.', reading:'Reading Android’s power status…',select:'Choose how to propose the next step.',
    planning:'Waiting for the selected provider’s proposal…',
    approval:v.step==='verify' ? 'Preview: read Android’s state again. Complete only if the new reading supports your goal.' :
      'Preview: recheck the reading, then open Battery Saver settings. Only you can switch it on or off.',
    validating:'Rechecking the current Android state…', 'user-step':'Make the change yourself, then return here to verify.',
    paused:'Paused. Previous approvals and readings have expired. Resume to get new evidence.',
    recover:'A fresh reading is needed.', completed:'Verified by a fresh Android reading: Battery Saver is '+(v.reading?'on.':'off.'),
    failed:'The task ended without verification.', cancelled:'Stopped. No outstanding proposal will run.',
  }[v.phase]);
  return <View importantForAccessibility={active?'auto':'no-hide-descendants'} accessibilityElementsHidden={!active} style={{display:active?'flex':'none',gap:10,backgroundColor:colors.paper,padding:12,borderRadius:14}}>
    <Text accessibilityRole="header" style={{color:colors.text,fontSize:18,fontWeight:'700'}}>Verified tasks</Text>
    <Choice title="Close verified tasks" onPress={()=>{c.cancel();onClose();}}/>
    <Text style={{fontWeight:'700',color:colors.text}}>Battery Saver</Text>
    <Text accessibilityLiveRegion="polite" style={{color:colors.muted}}>{status}</Text>
    {done&& Object.entries(goals).map(([g,label])=><Choice key={g} title={label} onPress={()=>c.start(g as BatteryGoal)}/>)}
    {v.phase==='permission'&&<Choice title="Allow local reads for this task" onPress={()=>c.allow(rev)}/>}
    {['observe','recover','user-step'].includes(v.phase)&&<Choice title="Read Battery Saver now" onPress={()=>void c.observe(rev)}/>}
    {v.phase==='select'&&<>
      <Text style={{color:colors.text}}>Android reports {v.reading?'on':'off'}. Local planning works offline.</Text>
      <Choice title="Propose next step locally" onPress={()=>void c.plan(rev,'local')}/>
      {relay&&<>
        <Text style={{color:colors.muted}}>Optional: send only this goal, on/off state, and reading number to {ASSISTANT_PROVIDER_LABELS[relay.provider]} via {relay.endpoint}. No screenshot or chat history.</Text>
        <Choice title="Send these details for a proposal" onPress={()=>void c.plan(rev,'relay')}/>
      </>}
    </>}
    {v.phase==='approval'&&<Choice title={v.step==='verify'?'Approve verification':'Approve opening Battery Saver settings'} onPress={()=>void c.approve(rev)}/>}
    {v.phase==='paused'&&<Choice title="Resume with fresh evidence" onPress={()=>c.resume(rev)}/>}
    {!done&&<>
      {v.phase!=='paused'&&v.phase!=='permission'&&<Choice title="Pause task" onPress={c.pause}/>}
      <Choice title="Stop task now" onPress={c.cancel}/>
    </>}
    {!!v.journal.length&&<Text style={{color:colors.muted}}>Session steps: {v.journal.join(' · ')}</Text>}
    {done&&<><FixtureControls active={active}/><IndependentCalculatorTask active={active}/></>}
  </View>;
}
