import { useEffect, useRef, useState } from 'react';
import { AppState, Text, TextInput, View } from 'react-native';
import { requireOptionalNativeModule } from 'expo';
import { useArrowTheme } from './arrowTheme';
import { TeachButton } from './TeachingControls';
import { AGENT_INPUT_LIMIT, type AgentStep } from './phoneAgentPlan';
import { draftRoute, learnedState, routeTitle, shortcutName, type LearningState } from './learnedRouteCore';

type Bridge={
  learnedRoutes?(pkg:string):Promise<unknown>;
  changeLearnedRoutes?(pkg:string,op:string):Promise<boolean>;
};
const native=requireOptionalNativeModule<Bridge>('ArrowPhoneGuide');

export function LearnedRoutes({pkg,canDraft,onDraft}:{pkg:string;canDraft:boolean;onDraft:(steps:readonly AgentStep[])=>void}){
  const {colors:c}=useArrowTheme();
  const [state,setState]=useState<LearningState|null>(null);
  const [query,setQuery]=useState(''),[note,setNote]=useState('');
  const [naming,setNaming]=useState(''),[name,setName]=useState('');
  const [busy,setBusy]=useState(false),[clear,setClear]=useState(false);
  const revision=useRef(0),pending=useRef(false),focused=useRef(true);
  async function update(op?:string,shape?:string){
    if(!native?.learnedRoutes||!native.changeLearnedRoutes||pending.current||!focused.current||AppState.currentState!=='active')return;
    const id=++revision.current;
    pending.current=true;setBusy(true);setClear(false);setNote('');
    try{
      if(op&&!await native.changeLearnedRoutes(pkg,op))throw Error();
      if(revision.current!==id)return;
      // Recheck version, expiry, and deletion immediately before creating the draft.
      const fresh=learnedState(await native.learnedRoutes(pkg));
      if(revision.current!==id||!focused.current||AppState.currentState!=='active')return;
      if(!fresh)throw Error();
      setState(fresh);
      if(op){setQuery('');setNaming('');setName('');}
      if(shape){
        if(!fresh.routes.includes(shape)){setNote('This shortcut is no longer available.');return;}
        const steps=draftRoute(pkg,fresh,shape,query);
        if(!steps){setNote('Enter fresh, non-sensitive search words without numbers or links.');return;}
        setQuery('');onDraft(steps);
      }
    }catch{
      if(id===revision.current){setState(null);setNote('Could not access local shortcuts.');}
    }finally{
      if(id===revision.current){pending.current=false;setBusy(false);}
    }
  }
  useEffect(()=>{
    if(!native?.learnedRoutes||!native.changeLearnedRoutes)return;
    function hide(){focused.current=false;++revision.current;pending.current=false;setBusy(false);setState(null);setClear(false);setQuery('');setNaming('');setName('');}
    function show(){focused.current=true;void update();}
    const blur=AppState.addEventListener('blur',hide);
    const focus=AppState.addEventListener('focus',show);
    const changed=AppState.addEventListener('change',v=>v==='active'?show():hide());
    show();
    return ()=>{focused.current=false;++revision.current;blur.remove();focus.remove();changed.remove();};
  },[pkg]);
  if(!state&&!note)return null;
  return <View style={{gap:8}}>
    <Text style={{fontWeight:'700',color:c.text}}>Learned shortcuts</Text>
    <Text style={{color:c.muted}}>Learn up to four verified sequences of 2–6 scrolls and at most one Search entry in this app. Only the pattern stays on this phone for 30 days. Search words are never saved. Tab names are excluded unless you enable them below. Each use needs a new review.</Text>
    {state&&!state.enabled&&<TeachButton label="Learn verified sequences in this app" disabled={busy} onPress={()=>void update('enable')}/>}
    {state?.enabled&&<>
      <Text style={{color:c.muted}}>Optional: remember approved navigation to Videos, Library, Photos, Albums, Music, Explore, Trending or Downloads as part of a verified sequence. Never records other taps, account names or content.</Text>
      <TeachButton label={state.publicTabs?'Forget public-tab sequences and stop learning tabs':'Also learn these eight public tab names'} disabled={busy}
        onPress={()=>void update(state.publicTabs?'forgetTabs':'enableTabs')}/>
      {!state.routes.length&&<Text style={{color:c.muted}}>Learning on. Complete a search and a scroll to save your first shortcut.</Text>}
      {canDraft&&state.routes.some(s=>s.includes('Q'))&&<TextInput accessibilityLabel="Fresh shortcut search words"
        placeholder="New search words" importantForAutofill="no" autoComplete="off" editable={!busy}
        value={query} onChangeText={setQuery} maxLength={AGENT_INPUT_LIMIT} autoCorrect={false}
        style={{borderWidth:1,borderColor:c.border,padding:12,borderRadius:12,color:c.text}} placeholderTextColor={c.muted}/>}
      {state.routes.map((shape,i)=><View key={shape} style={{gap:4}}>
        <Text style={{color:c.text}}>{i+1}. {state.names[shape]?state.names[shape]+': ':''}{routeTitle(shape)}</Text>
        {canDraft&&<TeachButton label={'Draft shortcut '+(i+1)} onPress={()=>void update(undefined,shape)} disabled={busy||(shape.includes('Q')&&!query.trim())}/>}
        {naming===shape?<View style={{gap:4}}>
          <Text style={{color:c.muted}}>Choose two words: Morning, Evening, Daily, Quick, Weekend, Project or My; then Study, Music, Browse, Research, Search, Review, Routine or Practice. Only this nickname is saved.</Text>
          <TextInput accessibilityLabel="Shortcut nickname" placeholder="Daily Study" value={name} onChangeText={setName}
            maxLength={24} editable={!busy} importantForAutofill="no" autoComplete="off" autoCorrect={false}
            style={{borderWidth:1,borderColor:c.border,padding:10,color:c.text}}/>
          <TeachButton label="Save nickname" disabled={busy||!shortcutName(name)||state.routes.some(other=>other!==shape&&state.names[other]===shortcutName(name))}
            onPress={()=>{const safe=shortcutName(name);if(safe)void update('name:'+shape+':'+safe);}}/>
          {state.names[shape]&&<TeachButton label="Remove nickname" disabled={busy} onPress={()=>void update('name:'+shape+':')}/>}
          <TeachButton label="Cancel naming" disabled={busy} onPress={()=>{setName('');setNaming('');}}/>
        </View>:<TeachButton label={'Name shortcut '+(i+1)} disabled={busy} onPress={()=>{setName(state.names[shape]||'');setNaming(shape);}}/>}
        <TeachButton label={'Forget shortcut '+(i+1)} onPress={()=>void update('delete:'+shape)} disabled={busy}/>
      </View>)}
      <TeachButton label="Disable and forget learned shortcuts for this app" disabled={busy} onPress={()=>void update('disable')}/>
    </>}
    {clear?<><TeachButton label="Confirm disable and clear learning in every app" disabled={busy} onPress={()=>void update('clearAll')}/>
      <TeachButton label="Cancel clearing" onPress={()=>setClear(false)}/></>:
      <TeachButton label="Manage clearing across apps" disabled={busy} onPress={()=>setClear(true)}/>}
    {!!note&&<Text accessibilityLiveRegion="polite" style={{color:c.error}}>{note}</Text>}
  </View>;
}
