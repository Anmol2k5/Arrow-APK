import {useEffect,useRef,useState} from 'react';
import {Text,TextInput,View} from 'react-native';
import {requireOptionalNativeModule} from 'expo';
import {useArrowTheme} from './arrowTheme';
import {TeachButton} from './TeachingControls';
import {AssistantVoice} from './AssistantVoice';
import {useIslandActivity} from './ActivityIsland';
import {useSketchForeground} from './SketchForeground';
import {PROBE_3D,planNotice,readModelAnswer,sceneRequest} from './plan3d';
import {Surface} from './DrawingBoard';
import {initial3D,modelFrame} from './scene3d';
import {encodeParts,type Assembly} from './parts3d';

type Plan={
  available():Promise<boolean>;
  login(change:boolean):Promise<string[]>;
  ask(model:string,text:string):Promise<string>;
  stop():Promise<void>;
  clear():Promise<void>;
};
const plan=requireOptionalNativeModule<Plan>('ArrowChatGptPlan');
type Request={probe?:boolean;shared?:Assembly|null;model:string;idea:string;prompt:string};

// A Canvas session is kept only while this view is mounted. Login can open the
// system browser. Generation and approvals cannot survive a focus change.
export function useCanvasPlan(){
  const [models,list]=useState<string[]>([]);
  const [index,select]=useState(0);
  const model=models[index]??'';
  const [verified,verify]=useState('');
  const [available,enable]=useState(false);
  const owns=useRef(false);
  useEffect(()=>{
    let alive=true;
    void plan?.available().then(ok=>{if(alive)enable(ok);}).catch(()=>{});
    return ()=>{alive=false;if(owns.current)void plan?.clear().catch(()=>{});};
  },[]);
  return {model,models,list,available,select,index,owns,verified,verify};
}

export function ModelRequest({session,initial,active,close,accept,source}:{
  source?:Assembly;session:ReturnType<typeof useCanvasPlan>;initial:string;active:boolean;
  close():void;accept(a:Assembly):void;
}){
  const {colors:c}=useArrowTheme();
  const [idea,write]=useState(initial);
  const [sample,setSample]=useState<Assembly|null>(null);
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
  useIslandActivity(busy==='Building…'||busy==='Checking…'?'drawing':null,cancel,undefined,undefined,active);
  async function start(request?:Request){
    if(!plan||!fg.owns()||flight.current)return;
    if(request&&(request!==approved.current||request.model!==session.model))return;
    approved.current=null;show(null);say('');setSample(null);session.verify('');
    const ticket=Symbol();flight.current=ticket;
    login.current=!request;
    display(request?.probe?'Checking…':request?'Building…':'Signing in…');
    try{
      if(!request){
        session.owns.current=true;
        session.list([]);session.select(0);
        const models=await plan.login(false);
        if(flight.current!==ticket)return;
        if(!models.length)throw Error();
        session.list(models);
      }else{
        const raw=await plan.ask(request.model,request.prompt);
        if(flight.current!==ticket||!fg.owns())return;
        const assembly=readModelAnswer(raw,!!request.probe);
        if(!assembly){
          say(request.probe?'ChatGPT replied, but the test shape did not match. Try another model.':
            'ChatGPT replied, but the 3D data was invalid. Try a simpler description.');
          return;
        }
        session.verify(request.model);
        if(request.probe){
          setSample(assembly);
          say('Live check passed · '+request.model+' returned the red sphere.');
          return;
        }
        flight.current=null;
        accept(assembly);
      }
    }catch(error){
      if(flight.current===ticket){
        say(planNotice(error,!request));
      }
    }finally{
      if(flight.current===ticket){flight.current=null;login.current=false;display('');}
    }
  }
  function prepare(){
    if(!fg.owns()||!session.model||flight.current)return;
    try{
      approved.current=sceneRequest(session.model,idea,source);
      show(approved.current);say('');
    }catch{say('Use a short description without credentials.');}
  }
  return <View style={{gap:10}}>
    <Text accessibilityRole="header" style={{color:c.text,fontWeight:'700'}}>{source?'Edit this model':'Build a 3D model'}</Text>
    {busy?<><Text style={{color:c.text}}>{busy}</Text><TeachButton label="Stop building" onPress={cancel}/></>:
      review?<><Text style={{color:c.text}}>Send this description{review.shared?', visible part geometry':''} and shape instructions to ChatGPT ({review.model})?</Text>
        <Text style={{color:c.text}}>{review.idea}</Text>
        {review.shared&&Surface&&<>
          <Surface pointerEvents="none" style={{width:180,height:180}} modelFrame={modelFrame(initial3D('custom'),encodeParts(review.shared))}/>
          <Text style={{color:c.muted}}>{review.shared.parts.length} visible parts at original size. Hidden parts stay in Previous model.</Text>
        </>}
        <TeachButton primary label="Send and build" onPress={()=>void start(review)}/>
        <TeachButton label="Edit description" onPress={revoke}/></>:
      <>
        <AssistantVoice active={fg.ready} reply="" dictationOnly onTranscript={text=>{
          if(!fg.owns()||flight.current||approved.current)return;
          if(text.length>320){say('Try a shorter description.');return;}
          write(text);say('');
        }}/>
        <TextInput accessibilityLabel="3D description" value={idea} maxLength={320}
          placeholder={source?'Add a second stage':'A blue telescope on a tripod'} placeholderTextColor={c.muted}
          style={{color:c.text,borderColor:c.border,borderWidth:1,borderRadius:12,padding:12}}
          onChangeText={v=>{if(!approved.current&&!flight.current)write(v);}}/>
        {!!session.model&&<>
          <TeachButton label={'Model · '+session.model} disabled={session.models.length<2}
            onPress={()=>{session.select((session.index+1)%session.models.length);session.verify('');setSample(null);say('');}}/>
          <Text style={{color:c.muted}}>Test sends only a fixed red sphere prompt to ChatGPT.</Text>
          <TeachButton label="Test 3D connection" disabled={!fg.ready} onPress={()=>{
            const test={model:session.model,idea:'',prompt:PROBE_3D,probe:true};
            if(flight.current||!fg.owns())return;
            approved.current=test;void start(test);
          }}/>
          {sample&&Surface&&<Surface pointerEvents="none" style={{width:112,height:112}}
            modelFrame={modelFrame(initial3D('custom'),encodeParts(sample))}/>}
        </>}
        {!!session.model&&<TeachButton primary label="Review 3D request" disabled={!idea.trim()} onPress={prepare}/>}
        <TeachButton label={session.model?'Reconnect ChatGPT':'Connect ChatGPT'} disabled={!fg.ready} onPress={()=>void start()}/>
      </>}
    {!!notice&&<Text accessibilityLiveRegion="polite" style={{color:c.muted}}>{notice}</Text>}
    <TeachButton label="Back to model" onPress={()=>{cancel();close();}}/>
  </View>;
}
