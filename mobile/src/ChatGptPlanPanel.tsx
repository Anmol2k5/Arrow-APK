import {useEffect,useRef,useState} from 'react';
import {AppState,Platform,Text,TextInput,View} from 'react-native';
import {requireOptionalNativeModule} from 'expo';
import {HandsFree} from './HandsFree';
import {TeachButton} from './TeachingControls';
import {useArrowTheme} from './arrowTheme';

type PlanBridge={
  available():Promise<boolean>;
  login(change:boolean):Promise<string[]>;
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
  const [question,setQuestion]=useState(''),[answer,setAnswer]=useState(''),[note,setNote]=useState('');
  const [busy,setBusy]=useState(''),[change,setChange]=useState(false);
  const [talk,setTalk]=useState(false);
  const revision=useRef(0),pending=useRef(false);
  useEffect(()=>{
    let alive=true;
    void plan?.available().then(value=>{if(alive)setEnabled(value);}).catch(()=>{});
    return ()=>{alive=false;revision.current++;void plan?.clear().catch(()=>{});};
  },[]);
  if(!plan||!enabled)return null;
  const model=models[selected];
  function clear(){
    setTalk(false);setModels([]);setSelected(0);setQuestion('');setAnswer('');setNote('');setChange(false);
  }
  async function run(op:'login'|'ask'|'logout'){
    if(!plan||pending.current||AppState.currentState!=='active')return;
    const id=++revision.current;
    pending.current=true;setBusy(op);setNote('');setAnswer('');
    try{
      if(op==='login'){
        const list=await plan.login(change);
        if(revision.current===id){setModels(list);setSelected(0);setNote('Models received. Send a question to check access.');}
      }else if(op==='ask'&&model){
        const text=await plan.ask(model,question.trim());
        if(revision.current===id){setAnswer(text);setQuestion('');setNote('Reply received from '+model);}
      }else{
        clear();
        const revoked=await plan.signOut();
        if(revision.current===id)setNote(revoked?'Signed out.':'Local session cleared. Check connected apps in ChatGPT to revoke access.');
      }
    }catch{
      if(revision.current===id)setNote(op==='login'?'Sign-in or model access could not be verified. Check eligibility and return to Arrow after browser approval.':
        op==='ask'?'Could not verify a completed answer. Check plan limits or sign in again.':'Local session cleared. Check connected apps in ChatGPT to revoke access.');
    }finally{if(revision.current===id){pending.current=false;setBusy('');}}
  }
  function stop(){
    revision.current++;pending.current=false;setBusy('');
    if(busy==='login'){clear();void plan?.clear().catch(()=>{});}
    else void plan?.stop().catch(()=>{});
    setNote('Stopped.');
  }
  if(talk&&model)return <HandsFree active={active} relay={null} beforeStart={()=>{setAnswer('');setNote('');}}
    planChat={{model,askConversation:(name,history)=>plan.askConversation(name,history),
      stop:()=>plan.stop(),close:()=>setTalk(false)}}/>;
  if(!open)return <TeachButton label="ChatGPT plan · experimental" onPress={()=>setOpen(true)}/>;
  return <View style={{gap:8,paddingVertical:8}}>
    <Text style={{color:c.text}}>Personal session · OpenAI</Text>
    <Text style={{color:c.muted}}>Sign in through your browser and return to Arrow. OpenAI decides eligibility. Your plan limits apply. Leaving Settings clears the local session. A device registration ID stays on this phone.</Text>
    {!model&&!busy&&<>
      <TeachButton label={change?'Use existing registration':'Register for a different account'} onPress={()=>setChange(!change)}/>
      <TeachButton primary label={change?'Register with ChatGPT':'Continue with ChatGPT'} onPress={()=>void run('login')}/>
    </>}
    {!!model&&<>
      <Text style={{color:c.muted}}>Text sends one question to OpenAI. Voice chat includes recent replies.</Text>
      <TeachButton label={'Model · '+model} disabled={!!busy||models.length<2} onPress={()=>setSelected((selected+1)%models.length)}/>
      {Number(Platform.Version)>=33&&typeof plan.askConversation==='function'&&
        <TeachButton label="Talk to ChatGPT" disabled={!!busy} onPress={()=>setTalk(true)}/>}
      <TextInput accessibilityLabel="Question for ChatGPT" style={{color:c.text,borderColor:c.border,borderWidth:1,padding:12,borderRadius:10}} placeholder="Ask one question" placeholderTextColor={c.muted} multiline maxLength={4000} editable={!busy} value={question} onChangeText={setQuestion}/>
      <TeachButton primary label="Send using ChatGPT plan" disabled={!!busy||!question.trim()} onPress={()=>void run('ask')}/>
      {!!answer&&<Text selectable style={{color:c.text}}>{answer}</Text>}
      <TeachButton label="Sign out" disabled={!!busy} onPress={()=>void run('logout')}/>
    </>}
    {!!busy&&<Text accessibilityLiveRegion="polite" style={{color:c.text}}>{busy==='login'?'Waiting for browser sign-in…':busy==='ask'?'Waiting for reply…':'Signing out…'}</Text>}
    {busy&&busy!=='logout'?<TeachButton label="Cancel request" onPress={stop}/>:null}
    {!!note&&<Text accessibilityLiveRegion="polite" style={{color:c.muted}}>{note}</Text>}
    <TeachButton label="Close and clear session" disabled={!!busy} onPress={()=>{clear();setOpen(false);void plan.clear().catch(()=>{});}}/>
  </View>;
}
