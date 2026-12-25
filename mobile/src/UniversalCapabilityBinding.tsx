import {useEffect,useRef,useState} from 'react';
import {Platform} from 'react-native';
import {requireOptionalNativeModule} from 'expo';
import {bindForeground3D,getActive3DSessionId,interruptForeground3D,invoke3D,type SceneToolHost} from './universalCapability';
import {translateBuddyCue} from './buddySceneCue';
import {useAssistantStopParticipant} from './assistantStop';

type CueEvent={scope:string;id:string;cue:string};
type NativeCue={
 stageBuddySceneCue?(scope:string):Promise<boolean>;
 leaveBuddySceneCue?(scope:string):Promise<void>;
 consumeBuddySceneCue?(scope:string,id:string,cue:string):Promise<boolean>;
 addListener?(name:'onBuddySceneCue'|'onAssistantEmergencyStop',f:(e:CueEvent)=>void):{remove():void};
};
const native=Platform.OS==='android'?requireOptionalNativeModule<NativeCue>('ArrowPhoneGuide'):null;
let sequence=0;
// The registered host survives React rerenders, but a voice edit must match the
// exact foreground viewer, selection and scene visible when recognition started.
export function useUniversalCapabilityBinding(active:boolean,host:SceneToolHost){
 const latest=useRef(host);latest.current=host;const [notice,setNotice]=useState('');
 const stopSerial=useRef(0);
 const {scene,selectedId,step,playing,generationPending,presented}=host.snapshot();
 const interrupt=()=>{stopSerial.current++;interruptForeground3D();setNotice('');};
 useAssistantStopParticipant(active,interrupt);
 useEffect(()=>{if(!active)return;
  return bindForeground3D({owns:()=>latest.current.owns(),snapshot:()=>latest.current.snapshot(),
   perform:(r,s)=>latest.current.perform(r,s),cancel:()=>latest.current.cancel()});
 },[active]);
 useEffect(()=>{
  if(!active||!scene||!presented||generationPending||!native?.stageBuddySceneCue||!native.leaveBuddySceneCue||!native.consumeBuddySceneCue||!native.addListener)return;
  const sessionId=getActive3DSessionId();if(!sessionId)return;
  const scope='view-'+(++sequence).toString(36)+'-'+sessionId;
  let live=true;
  const current=()=>{
   if(!live||!latest.current.owns()||getActive3DSessionId()!==sessionId)return false;
   const now=latest.current.snapshot();
   return now.scene===scene&&now.selectedId===selectedId&&now.step===step&&now.playing===playing&&!now.generationPending&&!!now.presented;
  };
  async function receive(e:CueEvent){
   if(!e||e.scope!==scope||typeof e.cue!=='string'||e.cue.length>24||!/^cue-[1-9]\d{0,15}$/.test(e.id)||!current())return;
   const epoch=stopSerial.current;
   try{
    if(!await native!.consumeBuddySceneCue!(scope,e.id,e.cue)||epoch!==stopSerial.current||!current())return;
    const observed=await invoke3D({sessionId:sessionId!,requestId:'obs-'+e.id,operation:'inspectScene'});
    if(epoch!==stopSerial.current||!current())return;
    if(observed.status!=='rendered'||!observed.summary){setNotice('Wait for the current scene to render, then repeat.');return;}
    const command=translateBuddyCue(e.cue,observed.summary,scene!);
    if(typeof command==='string'){setNotice(command);return;}
    const r=await invoke3D({sessionId:sessionId!,requestId:'act-'+e.id,sceneId:observed.summary.sceneId,expectedRevision:observed.summary.revision,...command});
    // An accepted edit may replace this scene/scope. Never show its result in a different viewer.
    if(live&&epoch===stopSerial.current&&latest.current.owns()&&getActive3DSessionId()===sessionId)
      setNotice(r.status==='accepted'?'Buddy command accepted.':r.message??'Could not apply that command to this scene.');
   }catch{if(current())setNotice('Scene voice unavailable. Use the viewer controls.');}
  }
  const events=native.addListener('onBuddySceneCue',e=>{void receive(e);});
  const stop=native.addListener('onAssistantEmergencyStop',interrupt);
  void native.stageBuddySceneCue(scope).catch(()=>{});
  return ()=>{live=false;events.remove();stop.remove();void native.leaveBuddySceneCue!(scope).catch(()=>{});};
 },[active,scene,selectedId,step,playing,generationPending,presented]);
 return notice;
}
