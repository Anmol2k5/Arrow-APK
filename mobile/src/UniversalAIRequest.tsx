import {useEffect,useRef,useState} from 'react';
import {Text,TextInput,View} from 'react-native';
import {requireOptionalNativeModule} from 'expo';
import {useArrowTheme} from './arrowTheme';
import {TeachButton} from './TeachingControls';
import {useIslandActivity} from './ActivityIsland';
import {useSketchForeground} from './SketchForeground';
import {planNotice} from './plan3d';
import {SceneGeneration,SceneTargetClarification,planSceneRequest,proceduralSceneForPrompt} from './universalPlanner';
import type {UniversalScene} from './universalScene';

type NativePlan={available():Promise<boolean>;sceneModels():Promise<string[]>;loginScene(handle:string):Promise<string[]>;
 sceneConsent(model:string):Promise<string>;sceneConsentOnce?(model:string,prompt:string):Promise<string>;sceneConsentValid(handle:string):Promise<boolean>;askScene(handle:string,prompt:string):Promise<string>;
 stopScene(handle:string):Promise<void>;revokeScene(handle:string):Promise<void>;};
const plan=requireOptionalNativeModule<NativePlan>('ArrowChatGptPlan');
type Scope={handle:string;model:string;until:number};
// Only an opaque 3D capability is kept in JS memory, never account IDs/tokens. The
// native authority independently rejects expiry, account changes, background and stale handles.
let cached:Scope|null=null;let connectSerial=0;
function drop(s:Scope|null){
 if(!s)return;
 if(cached?.handle===s.handle)cached=null;
 void plan?.revokeScene(s.handle).catch(()=>{});
}
export function disableUniversalAI(){drop(cached);}
export function universalAIEnabled(){return !!cached&&cached.until>Date.now();}
export function UniversalAIRequest({active,initial,source,selectedId,budget,accept,close,oneShot=false}:{oneShot?:boolean;active:boolean;initial:string;source?:UniversalScene;selectedId?:string;budget?:number;accept(scene:UniversalScene):void;close():void}){
  const {colors:c}=useArrowTheme();const [idea,write]=useState(initial);
  const [models,list]=useState<string[]>([]),[index,select]=useState(0),model=models[index]??'';
  const [available,avail]=useState(false),[busy,setBusy]=useState(''),[notice,say]=useState('');
  const [enabled,setEnabled]=useState(false),[review,setReview]=useState(false);
  type ExactReview={prompt:string;time:number};
  const single=useRef<Scope|null>(null),currentReview=useRef<ExactReview|null>(null),[reviewed,setReviewed]=useState<ExactReview|null>(null);
  const run=useRef(new SceneGeneration()),ticket=useRef(0),mount=useRef(false);
  const locking=useRef(false),login=useRef<string|null>(null),usedAuto=useRef(false);
  function stop(){
    ticket.current++;currentReview.current=null;locking.current=false;run.current.stop();if(single.current){drop(single.current);single.current=null;}
    if(login.current){void plan?.stopScene(login.current).catch(()=>{});login.current=null;}
    setBusy('');setReview(false);
  }
  function disable(){stop();disableUniversalAI();setEnabled(false);say('Automatic generation off.');}
  const fg=useSketchForeground(active,()=>{
    // Login is the sole request allowed to survive the expected browser handoff.
    if(login.current)return;
    stop();if(!oneShot)disableUniversalAI();setEnabled(false);
  });
  useIslandActivity(busy==='Generating your scene…'?'drawing':null,()=>{stop();disableUniversalAI();setEnabled(false);say('Stopped. Your previous model is unchanged.');},undefined,undefined,active);
  useEffect(()=>{mount.current=true;
    return ()=>{mount.current=false;ticket.current++;currentReview.current=null;locking.current=false;run.current.stop();if(single.current){drop(single.current);single.current=null;}if(login.current)void plan?.stopScene(login.current).catch(()=>{});login.current=null;};
  },[]);
  useEffect(()=>{
    if(!fg.ready||!plan)return;let live=true;
    void (async()=>{try{
      const ok=await plan.available();if(!live)return;avail(ok);if(!ok)return;
      const names=await plan.sceneModels();if(!live)return;list(names);
      if(oneShot){setEnabled(false);return;}
      const s=cached;
      const valid=s&&s.until>Date.now()&&names.includes(s.model)&&await plan.sceneConsentValid(s.handle);
      if(!live||s!==cached)return;
      if(s&&valid){select(names.indexOf(s.model));setEnabled(true);}
      else{drop(s);setEnabled(false);}
    }catch{if(live)avail(false);}})();
    return ()=>{live=false;};
  },[fg.ready,oneShot]);
  async function connect(){
    if(!plan||!fg.owns()||locking.current)return;
    disableUniversalAI();setEnabled(false);setReview(false);
    const t=++ticket.current;locking.current=true;const handle='scene-login:'+Date.now().toString(36)+'-'+(++connectSerial).toString(36);login.current=handle;setBusy('Connecting…');say('');
    try{const names=await plan.loginScene(handle);if(ticket.current!==t||!mount.current)return;list(names);select(0);if(!names.length)say('No eligible model returned.');}
    catch(e){if(ticket.current===t&&mount.current)say(planNotice(e,true));}
    finally{if(ticket.current===t&&mount.current){locking.current=false;login.current=null;setBusy('');}}
  }
  async function generate(scope:Scope){
    if(!fg.owns()||!plan||locking.current||scope!==(oneShot?single.current:cached)||scope.until<=Date.now())return;
    const t=++ticket.current;locking.current=true;setBusy('Generating your scene…');say('');setReview(false);
    const owns=()=>mount.current&&ticket.current===t&&scope===(oneShot?single.current:cached)&&scope.until>Date.now()&&fg.owns();
    try{
      const result=await run.current.run({ask:prompt=>plan.askScene(scope.handle,prompt),stop:()=>{void plan.stopScene(scope.handle).catch(()=>{});}},
        {idea,source,selectedId,budget},owns,oneShot?1:2);
      if(!owns())return;
      // A foreground account sign-out/model change may have invalidated native
      // consent while the provider was responding. Never publish a stale reply.
      const valid=await plan.sceneConsentValid(scope.handle);
      if(!owns())return;
      if(!valid){drop(scope);setEnabled(false);say('3D consent changed. Previous scene was kept.');return;}
      if(result.kind==='scene'){accept(result.scene);}
      else say(result.message);
    }catch(e){
      if(!mount.current||ticket.current!==t)return;
      const code=e&&typeof e==='object'&&'code' in e?e.code:null;
      if(code==='PLAN_LOGIN'){drop(scope);setEnabled(false);}
      say(code?planNotice(e,false):'No valid model was produced. Keep your previous scene or try a more specific description.');
    }finally{if(oneShot&&single.current===scope){drop(scope);single.current=null;}if(mount.current&&ticket.current===t){locking.current=false;setBusy('');}}
  }
  async function enable(){
    if(!review||!plan||!fg.owns()||locking.current||!model||(oneShot&&(!reviewed||currentReview.current!==reviewed)))return;
    const t=++ticket.current;locking.current=true;setBusy('Enabling…');
    try{
      const reviewedAt=reviewed?.time??null;currentReview.current=null;
      if(oneShot&&(reviewedAt===null||performance.now()<reviewedAt||performance.now()-reviewedAt>=30_000)){setReview(false);say('3D review expired. Nothing sent.');return;}
      const payload=oneShot?planSceneRequest({idea,source,selectedId,budget}).prompt:null;
      if(oneShot&&(!reviewed||reviewed.prompt!==payload||!plan.sceneConsentOnce)){setReview(false);say('3D request changed or unavailable. Nothing sent.');return;}
      const handle=oneShot?await plan.sceneConsentOnce!(model,payload!):await plan.sceneConsent(model);
      if(!mount.current||ticket.current!==t||!fg.owns()){void plan.revokeScene(handle).catch(()=>{});return;}
      const s={model,handle,until:Date.now()+(oneShot?60_000:15*60_000)-1500};
      drop(cached);if(oneShot)single.current=s;else {cached=s;setEnabled(true);}setReview(false);
      locking.current=false;setBusy('');usedAuto.current=true;
      if(idea.trim())await generate(s);
    }catch{if(mount.current&&ticket.current===t){say('Could not enable this model. Reconnect and try again.');setReview(false);}}
    finally{if(mount.current&&ticket.current===t){locking.current=false;setBusy('');}}
  }
  // Offline component composition runs before any provider call or account lookup result.
  const localUsed=useRef(false);
  useEffect(()=>{
    if(!fg.ready||source||localUsed.current||!initial.trim())return;
    localUsed.current=true;const local=proceduralSceneForPrompt(initial,budget);
    if(local&&fg.owns()){usedAuto.current=true;accept(local);}
  },[fg.ready,source,initial,budget]);
  // Only voice-routed creation is automatic. Shared project edits always start with a visible action.
  useEffect(()=>{
    if(!oneShot&&initial.trim()&&!source&&enabled&&cached&&fg.ready&&!usedAuto.current&&!locking.current&&idea===initial){
      usedAuto.current=true;void generate(cached);
    }
  },[enabled,fg.ready,initial,source,idea]);
  function request(){
    if(!fg.owns()||locking.current)return;
    const local=source?null:proceduralSceneForPrompt(idea,budget);if(local){accept(local);return;}
    try{const payload=planSceneRequest({idea,source,selectedId,budget}).prompt;if(oneShot){const r={prompt:payload,time:performance.now()};currentReview.current=r;setReviewed(r);setReview(true);return;}}catch(error){say(error instanceof SceneTargetClarification?error.message:'Use a short subject without private details, links or credentials.');return;}
    if(enabled&&cached&&cached.until>Date.now()&&cached.model===model)void generate(cached);
    else {drop(cached);setEnabled(false);setReview(true);say('');}
  }
  return <View style={{gap:8}}>
    <Text accessibilityRole="header" style={{color:c.text,fontWeight:'700',fontSize:19}}>{source?'AI scene edit':'Create a 3D model'}</Text>
    {!busy&&<TextInput accessibilityLabel="3D subject or change" value={idea} editable={!review} maxLength={320}
      onChangeText={v=>{write(v);say('');}} placeholder="A wind-powered water pump" placeholderTextColor={c.muted}
      style={{color:c.text,borderColor:c.border,borderWidth:1,borderRadius:10,padding:10}}/>}
    {busy?<><Text accessibilityLiveRegion="polite" style={{color:c.text}}>{busy}</Text>
      <TeachButton label={login.current?"Cancel sign-in":"Stop generation"} onPress={()=>{stop();say('Stopped.');}}/></>:
      review?<>{oneShot?<><Text style={{color:c.text}}>Send this exact 3D request to {model} once? There is no automatic retry, screen capture, or project file upload.</Text><Text selectable style={{color:c.muted}}>{reviewed?.prompt}</Text></>:<Text style={{color:c.text}}>Enable automatic 3D generation with {model} for this foreground session (up to 15 minutes)? Arrow sends your spoken or typed 3D description and schema instructions. For scene edits it also sends visible shape types and colours, not names or project files. No screen, audio or private media is sent. An invalid reply can be retried once.</Text>}
        <TeachButton label={oneShot?"Send this 3D request once":"Enable automatic AI 3D"} primary onPress={()=>void enable()}/>
        <TeachButton label="Not now" onPress={()=>{currentReview.current=null;setReview(false);}}/></>:
      <>{model?<><TeachButton label={'Model: '+model} disabled={models.length<2} onPress={()=>{disable();select((index+1)%models.length);}}/>
        <TeachButton label={enabled?(source?'Apply AI edit':'Generate model'):'Review AI generation'} primary disabled={!fg.ready||!idea.trim()} onPress={request}/></>
        :available?<TeachButton label="Connect ChatGPT" disabled={!fg.ready} onPress={()=>void connect()}/>
        :<Text style={{color:c.muted}}>AI generation requires the supported Overlay build and an eligible connected provider. Offline lessons still work.</Text>}</>}
    {enabled&&<TeachButton label="Turn automatic AI 3D off" onPress={disable}/>}
    {!!notice&&<Text accessibilityLiveRegion="polite" style={{color:c.muted}}>{notice}</Text>}
    <TeachButton label="Back to model" onPress={()=>{stop();close();}}/>
  </View>;
}
