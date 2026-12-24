import {useEffect,useRef,useState} from 'react';
import {Text,TextInput,View} from 'react-native';
import {requireOptionalNativeModule} from 'expo';
import {useArrowTheme} from './arrowTheme';
import {TeachButton} from './TeachingControls';
import {AssistantVoice} from './AssistantVoice';
import {useIslandActivity} from './ActivityIsland';
import {useSketchForeground} from './SketchForeground';
import {buildPrompt,parseParts,type Assembly} from './parts3d';

type Plan={
  available():Promise<boolean>;
  login(change:boolean):Promise<string[]>;
  ask(model:string,text:string):Promise<string>;
  stop():Promise<void>;
  clear():Promise<void>;
};
const plan=requireOptionalNativeModule<Plan>('ArrowChatGptPlan');
type Request={model:string;idea:string;prompt:string};

// A Canvas session is kept only while this view is mounted. Login can open the
// system browser. Generation and approvals cannot survive a focus change.
export function useCanvasPlan(){
  const [model,select]=useState('');
  const [available,enable]=useState(false);
  const owns=useRef(false);
  useEffect(()=>{
    let alive=true;
    void plan?.available().then(ok=>{if(alive)enable(ok);}).catch(()=>{});
    return ()=>{alive=false;if(owns.current)void plan?.clear().catch(()=>{});};
  },[]);
  return {model,available,select,owns};
}

export function ModelRequest({session,initial,active,close,accept}:{
  session:ReturnType<typeof useCanvasPlan>;initial:string;active:boolean;
  close():void;accept(a:Assembly):void;
}){
  const {colors:c}=useArrowTheme();
  const [idea,write]=useState(initial);
  const [notice,say]=useState('');
  const [review,show]=useState<Request|null>(null);
  const approved=useRef<Request|null>(null);
  const [busy,display]=useState('');
  const flight=useRef<symbol|null>(null),login=useRef(false);
  function revoke(){
    approved.current=null;show(null);
    if(login.current)return;
    if(flight.current)void plan?.stop().catch(()=>{});
    flight.current=null;display('');
  }
  function cancel(){
    login.current=false;
    revoke();
    say('Stopped.');
  }
  useEffect(()=>()=>{if(flight.current)void plan?.stop().catch(()=>{});flight.current=null;},[]);
  const fg=useSketchForeground(active,revoke);
  useIslandActivity(busy==='Building…'?'drawing':null,cancel);
  async function start(request?:Request){
    if(!plan||!fg.owns()||flight.current)return;
    if(request&&(request!==approved.current||request.model!==session.model))return;
    approved.current=null;show(null);say('');
    const ticket=Symbol();flight.current=ticket;
    login.current=!request;
    display(request?'Building…':'Signing in…');
    try{
      if(!request){
        session.owns.current=true;
        const [model]=await plan.login(false);
        if(flight.current!==ticket)return;
        if(!model)throw Error();
        session.select(model);
      }else{
        const raw=await plan.ask(request.model,request.prompt);
        if(flight.current!==ticket||!fg.owns())return;
        const assembly=parseParts(raw);
        flight.current=null;
        accept(assembly);
      }
    }catch{
      if(flight.current===ticket){
        say(request?'No usable model returned. Try a simpler description or reconnect.':'No eligible ChatGPT model. Try again.');
      }
    }finally{
      if(flight.current===ticket){flight.current=null;login.current=false;display('');}
    }
  }
  function prepare(){
    if(!fg.owns()||!session.model||flight.current)return;
    try{
      approved.current={model:session.model,idea:idea.trim(),prompt:buildPrompt(idea)};
      show(approved.current);say('');
    }catch{say('Use a short description without credentials.');}
  }
  return <View style={{gap:10}}>
    <Text accessibilityRole="header" style={{color:c.text,fontWeight:'700'}}>Build a 3D model</Text>
    {busy?<><Text style={{color:c.text}}>{busy}</Text><TeachButton label="Stop building" onPress={cancel}/></>:
      review?<><Text style={{color:c.text}}>Send this description and shape instructions to ChatGPT ({review.model})?</Text>
        <Text style={{color:c.text}}>{review.idea}</Text>
        <TeachButton primary label="Send and build" onPress={()=>void start(review)}/>
        <TeachButton label="Edit description" onPress={revoke}/></>:
      <>
        <AssistantVoice active={fg.ready} reply="" dictationOnly onTranscript={text=>{
          if(!fg.owns()||flight.current||approved.current)return;
          if(text.length>320){say('Try a shorter description.');return;}
          write(text);say('');
        }}/>
        <TextInput accessibilityLabel="3D description" value={idea} maxLength={320}
          placeholder="A blue telescope on a tripod" placeholderTextColor={c.muted}
          style={{color:c.text,borderColor:c.border,borderWidth:1,borderRadius:12,padding:12}}
          onChangeText={v=>{if(!approved.current&&!flight.current)write(v);}}/>
        {session.model&&<TeachButton primary label="Review 3D request" disabled={!idea.trim()} onPress={prepare}/>}
        <TeachButton label={session.model?'Reconnect ChatGPT':'Connect ChatGPT'} disabled={!fg.ready} onPress={()=>void start()}/>
      </>}
    {!!notice&&<Text accessibilityLiveRegion="polite" style={{color:c.muted}}>{notice}</Text>}
    <TeachButton label="Back to model" onPress={()=>{cancel();close();}}/>
  </View>;
}
