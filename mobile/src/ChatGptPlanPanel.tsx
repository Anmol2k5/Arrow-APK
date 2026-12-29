import {useEffect,useRef,useState} from 'react';
import {AppState,Platform,Text,View} from 'react-native';
import {requireOptionalNativeModule} from 'expo';
import {PhoneAgentPanel} from './PhoneAgentPanel';
import {HandsFree} from './HandsFree';
import {TeachButton} from './TeachingControls';
import {useArrowTheme} from './arrowTheme';

type GrantReview=Readonly<{model:string;expiresAt:number}>;
const GRANT_REVIEW_MS=30_000;

type PlanBridge={
  available():Promise<boolean>;
  login(change:boolean):Promise<string[]>;
  navigation?(model:string):Promise<boolean>;
  reviewSkillMatch?(model:string,prompt:string):Promise<string|null>;
  sendSkillMatch?(id:string):Promise<string>;
  cancelSkillMatch?(id:string):Promise<unknown>;
  askConversation(model:string,history:string):Promise<string>;
  ask(model:string,question:string):Promise<string>;
  stop():Promise<void>;
  clear():Promise<void>;
  signOut():Promise<boolean>;
};
const plan=Platform.OS==='android' ? requireOptionalNativeModule<PlanBridge>('ArrowChatGptPlan'):null;

export function ChatGptPlanPanel({active}:{active:boolean}){
  const {colors:c}=useArrowTheme();
  const [enabled,setEnabled]=useState(false),[open,setOpen]=useState(false);
  const [models,setModels]=useState<string[]>([]),[selected,setSelected]=useState(0);
  const [note,setNote]=useState('');
  const [busy,setBusy]=useState(''),[change,setChange]=useState(false);
  const [navigation,setNavigation]=useState(false),[grant,setGrant]=useState<GrantReview|null>(null);
  const grantReview=useRef<GrantReview|null>(null);
  function dismissGrantReview(){grantReview.current=null;setGrant(null);}
  const [talk,setTalk]=useState(false),[skill,setSkill]=useState(false);
  const revision=useRef(0),pending=useRef(false);
  useEffect(()=>{
    let alive=true;
    void plan?.available().then(value=>{if(alive)setEnabled(value);}).catch(()=>{});
    return ()=>{alive=false;revision.current++;void plan?.clear().catch(()=>{});};
  },[]);
  useEffect(()=>{
    if(!active){dismissGrantReview();setSkill(false);}
  },[active]);
  useEffect(()=>{
    const blur=AppState.addEventListener('blur',dismissGrantReview);
    const background=AppState.addEventListener('change',s=>{if(s!=='active')dismissGrantReview();});
    return ()=>{blur.remove();background.remove();};
  },[]);
  useEffect(()=>{
    if(!grant)return;
    const timer=setTimeout(()=>{if(grantReview.current===grant)dismissGrantReview();},Math.max(0,grant.expiresAt-performance.now()));
    return ()=>clearTimeout(timer);
  },[grant]);
  if(!plan||!enabled)return null;
  const model=models[selected];
  function clear(){
    dismissGrantReview();setNavigation(false);setTalk(false);setSkill(false);setModels([]);setSelected(0);setNote('');setChange(false);
  }
  async function run(op:'login'|'logout'){
    if(!plan||pending.current||AppState.currentState!=='active')return;
    const id=++revision.current;
    pending.current=true;setBusy(op);setNote('');
    try{
      if(op==='login'){
        const list=await plan.login(change);
        if(revision.current===id){setModels(list);setSelected(0);setNote(list.length?'Choose a model for voice or reviewed navigation.':'Sign-in returned no eligible models.');}
      }else{
        clear();
        const revoked=await plan.signOut();
        if(revision.current===id)setNote(revoked?'Signed out.':'Local session cleared. Check connected apps in ChatGPT to revoke access.');
      }
    }catch{
      if(revision.current===id)setNote(op==='login'?'Sign-in or model access could not be verified. Check eligibility and return to Arrow after browser approval.':
        'Local session cleared. Check connected apps in ChatGPT to revoke access.');
    }finally{if(revision.current===id){pending.current=false;setBusy('');}}
  }
  async function toggleNavigation(ticket?:GrantReview){
    if(!plan?.navigation||pending.current||!active||AppState.currentState!=='active')return;
    if(!navigation && (!ticket || ticket!==grantReview.current || ticket.model!==model || performance.now()>=ticket.expiresAt))return;
    dismissGrantReview();
    const id=++revision.current;
    pending.current=true;setBusy('navigation');setNote('');
    try{
      const enabled=await plan.navigation(navigation?'':model);
      if(id===revision.current){setNavigation(enabled);if(!enabled)setNote(navigation?'AI navigation is off. Use Stop in the overlay to end any local phone session.':'Model access was not enabled. Sign in again.');}
    }catch{
      if(id===revision.current)setNote('Turn off API navigation first or reconnect ChatGPT.');
    }finally{
      if(id===revision.current){pending.current=false;setBusy('');}
    }
  }
  function stop(){
    revision.current++;pending.current=false;setBusy('');
    if(busy==='login'){clear();void plan?.clear().catch(()=>{});}
    else void plan?.stop().catch(()=>{});
    setNote('Stopped.');
  }
  // The account panel remains mounted as the exact session owner. A skill read
  // never borrows the independent navigation or 3D authorization.
  if(skill&&model&&active&&plan.reviewSkillMatch&&plan.sendSkillMatch&&plan.cancelSkillMatch){
    // Don't instantiate the native drawing/lesson surfaces merely to sign in.
    const {BuddySkillWorkspace}=require('./BuddySkillWorkspace') as typeof import('./BuddySkillWorkspace');
    return <BuddySkillWorkspace active={active} draft={{skill:'skill.match',topic:''}} close={()=>setSkill(false)}
      account={{model,review:(m,p)=>plan.reviewSkillMatch!(m,p),send:k=>plan.sendSkillMatch!(k),cancel:k=>plan.cancelSkillMatch!(k)}}/>;
  }
  if(talk&&model)return <HandsFree active={active} relay={null} beforeStart={()=>{setNote('');}}
    planChat={{model,askConversation:(name,history)=>plan.askConversation(name,history),
      stop:()=>plan.stop(),close:()=>setTalk(false)}}/>;
  if(!open)return <TeachButton label="ChatGPT plan · experimental" onPress={()=>setOpen(true)}/>;
  return <View style={{gap:8,paddingVertical:8}}>
    <Text style={{color:c.text}}>Personal session · OpenAI</Text>
    <Text style={{color:c.muted}}>Sign in through your browser and return to Arrow. OpenAI decides eligibility. Model access is not guaranteed. Leaving Settings clears the local session. A device registration ID stays on this phone.</Text>
    {!model&&!busy&&<>
      <TeachButton label={change?'Use existing registration':'Register for a different account'} onPress={()=>setChange(!change)}/>
      <TeachButton primary label={change?'Register with ChatGPT':'Continue with ChatGPT'} onPress={()=>void run('login')}/>
    </>}
    {!!model&&<>
      <Text style={{color:c.muted}}>Spoken questions and recent replies go to OpenAI after voice setup.</Text>
      <TeachButton label={'Model · '+model} disabled={navigation||!!busy||models.length<2} onPress={()=>{dismissGrantReview();setSelected((selected+1)%models.length);}}/>
      {Number(Platform.Version)>=33&&plan.navigation&&<>
        {!navigation&&grant?.model!==model&&<TeachButton label="Use for phone navigation" disabled={!!busy} onPress={()=>{
          if(!active||!model||pending.current||AppState.currentState!=='active')return;
          const ticket={model,expiresAt:performance.now()+GRANT_REVIEW_MS};grantReview.current=ticket;setGrant(ticket);
        }}/>}
        {!navigation&&grant&&grant.model===model&&<View style={{gap:8}}>
          <Text accessibilityRole="header" style={{color:c.text}}>Review model access</Text>
          <Text style={{color:c.muted}}>Make {model} available for reviewed navigation. This alone does not open an app, send a goal or approve an action. For each new goal you choose whether to share the destination, public control names and step outcomes with OpenAI. Screenshots, text fields and the app package stay on this phone.</Text>
          <TeachButton primary label="Enable this model for reviewed navigation" disabled={!!busy} onPress={()=>void toggleNavigation(grant)}/>
          <TeachButton label="Not now" disabled={!!busy} onPress={dismissGrantReview}/>
        </View>}
        {navigation&&<TeachButton label="Turn off AI navigation" disabled={!!busy} onPress={()=>void toggleNavigation()}/>}
        {navigation&&<>
          <Text style={{color:c.muted}}>Supported destinations: Search, Library, Videos, Albums and Downloads. In the selected app, choose AI navigation in the overlay. With Buddy already started, you can also say “Open Videos” or “Search kholo”. Stop cancels future actions; it cannot undo a tap.</Text>
          <PhoneAgentPanel key={model} active={active} discoveryModel={model}/>
          <HandsFree active={active} relay={null} beforeStart={()=>setNote('')}/>
        </>}
      </>}
      {!navigation&&plan.reviewSkillMatch&&plan.sendSkillMatch&&plan.cancelSkillMatch&&
        <TeachButton label="Choose an Arrow skill with this model" disabled={!!busy} onPress={()=>{if(active&&!pending.current)setSkill(true);}}/>}
      {!navigation&&Number(Platform.Version)>=33&&typeof plan.askConversation==='function'&&
        <TeachButton label="Talk to ChatGPT" disabled={!!busy} onPress={()=>setTalk(true)}/>}
      <TeachButton label="Sign out" disabled={!!busy} onPress={()=>void run('logout')}/>
    </>}
    {!!busy&&busy!=='navigation'&&<Text accessibilityLiveRegion="polite" style={{color:c.text}}>{busy==='login'?'Waiting for browser sign-in…':'Signing out…'}</Text>}
    {busy==='login'?<TeachButton label="Cancel request" onPress={stop}/>:null}
    {!!note&&<Text accessibilityLiveRegion="polite" style={{color:c.muted}}>{note}</Text>}
    <TeachButton label="Close and clear session" disabled={!!busy} onPress={()=>{clear();setOpen(false);void plan.clear().catch(()=>{});}}/>
  </View>;
}
