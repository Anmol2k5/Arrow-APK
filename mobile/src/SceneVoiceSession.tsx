import {requestAssistantEmergencyStop,useAssistantStopParticipant} from './assistantStop';
import {useEffect,useRef,useState} from 'react';
import {AppState,Platform,Text,View} from 'react-native';
import {requireOptionalNativeModule} from 'expo';
import {getRecordingPermissionsAsync,requestRecordingPermissionsAsync} from 'expo-audio';
import {createSceneVoiceLoop,type SceneVoiceState} from './sceneVoiceLoop';
import {TeachButton} from './TeachingControls';
import {useArrowTheme} from './arrowTheme';

type Voice={
  dictateScene(locale:'en-IN'|'hi-IN',id:number):Promise<string>;
  stopSceneRequest(id:number):Promise<void>;
  addListener(name:'onVoiceProgress',fn:(event:{id:number;phase:string})=>void):{remove():void};
};
type Guide={addListener(name:'onAssistantEmergencyStop',fn:()=>void):{remove():void}};
const supported=Platform.OS==='android'&&Number(Platform.Version)>=33;
const voice=supported?requireOptionalNativeModule<Voice>('ArrowLocalAssistantVoice'):null;
const guide=supported?requireOptionalNativeModule<Guide>('ArrowPhoneGuide'):null;
type Props={
  active:boolean;busy?:boolean;onCommand:(text:string)=>void;onStop:()=>void;
  beforeListen?:()=>void|Promise<void>;
};
/** No microphone on mount, resume, blur recovery or incoming scene route. */
export function SceneVoiceSession(props:Props){
  const {colors}=useArrowTheme();
  const current=useRef(props);current.current=props;
  const [locale,setLocale]=useState<'en-IN'|'hi-IN'>('en-IN');
  const lang=useRef(locale);lang.current=locale;
  const [state,set]=useState<SceneVoiceState>({phase:'idle',turn:0,notice:''});
  const [checking,check]=useState(false);
  const locked=useRef(false),session=useRef(0),focused=useRef(AppState.currentState==='active'),mounted=useRef(true);
  const allowed=()=>mounted.current&&focused.current&&current.current.active&&AppState.currentState==='active';
  const loop=useRef<ReturnType<typeof createSceneVoiceLoop>|null>(null);
  if(!loop.current)loop.current=createSceneVoiceLoop({
    now:()=>performance.now(),later:setTimeout,clear:clearTimeout,allowed,busy:()=>!!current.current.busy,
    listen:id=>voice!.dictateScene(lang.current,id),stopRequest:id=>voice!.stopSceneRequest(id),
    command:text=>current.current.onCommand(text),stopScene:()=>{current.current.onStop();void requestAssistantEmergencyStop();},state:s=>{if(mounted.current)set(s);},
  });
  function halt(notice?:string){session.current++;locked.current=false;if(mounted.current)check(false);loop.current!.stop(notice);}
  useAssistantStopParticipant(props.active,()=>{halt('Stopped. Tap Talk again when ready.');});
  useEffect(()=>{
    mounted.current=true;
    const leave=()=>{focused.current=false;halt();};
    const app=AppState.addEventListener('change',v=>{if(v==='active')focused.current=true;else leave();});
    const blur=AppState.addEventListener('blur',leave);
    const focus=AppState.addEventListener('focus',()=>{focused.current=AppState.currentState==='active';});
    const stop=guide?.addListener?.('onAssistantEmergencyStop',()=>{halt();current.current.onStop();});
    const progress=voice?.addListener?.('onVoiceProgress',e=>{if(e?.phase==='listening')loop.current?.progress(e.id);});
    return ()=>{mounted.current=false;halt();app.remove();blur.remove();focus.remove();stop?.remove();progress?.remove();};
  },[]);
  useEffect(()=>{if(!props.active)halt();else if(props.busy&&loop.current?.active())halt('Scene listening paused.');},[props.active,props.busy]);
  if(!voice?.dictateScene||!voice.stopSceneRequest)return null;
  async function begin(){
    if(!allowed()||locked.current||loop.current!.active())return;
    const tag=++session.current;locked.current=true;check(true);
    function valid(){return tag===session.current&&allowed();}
    try{
      const perm=await getRecordingPermissionsAsync();if(!valid())return;
      if(!perm.granted){
        const result=await requestRecordingPermissionsAsync();
        // First grant never rearms a request invalidated by the Android dialog/blur.
        if(valid())set({phase:'ended',turn:0,notice:result.granted?'Mic enabled. Tap Talk to start.':'Mic permission off. Use touch instead.'});
        return;
      }
      if(!valid())return;
      // This one tap may interrupt TTS; there is no hot microphone while narration runs.
      // Wait for native voice ownership release AND the current scene's React busy flag.
      let timeout:ReturnType<typeof setTimeout>|undefined;
      const deadline=performance.now()+900;
      try{
        const stopped=await Promise.race([
          Promise.resolve(current.current.beforeListen?.()).then(()=>true),
          new Promise<false>(r=>{timeout=setTimeout(()=>r(false),900);}),
        ]);
        if(!valid())return;
        if(!stopped){set({phase:'ended',turn:0,notice:'Narrator did not release audio in time. Tap again.'});return;}
        while(valid()&&current.current.busy&&performance.now()<deadline)await new Promise(r=>setTimeout(r,20));
      }finally{if(timeout!==undefined)clearTimeout(timeout);}
      if(!valid())return;
      if(current.current.busy){set({phase:'ended',turn:0,notice:'Voice is still busy. Tap Talk when ready.'});return;}
      loop.current!.start();
    }catch{if(valid())set({phase:'ended',turn:0,notice:'Offline voice is unavailable.'});}
    finally{if(tag===session.current){locked.current=false;if(mounted.current)check(false);}}
  }
  const running=state.phase==='listening'||state.phase==='starting'||state.phase==='applying';
  return <View style={{gap:5}}>
    <View style={{flexDirection:'row',gap:6,flexWrap:'wrap'}}>
      <TeachButton label={running?'Stop listening':'Talk to model · 45s'} onPress={()=>running?halt():void begin()} disabled={!props.active||checking}/>
      {!running&&<TeachButton label={locale==='en-IN'?'Language: English':'भाषा: हिंदी'} onPress={()=>setLocale(locale==='en-IN'?'hi-IN':'en-IN')} disabled={checking}/>}
    </View>
    <Text accessibilityLiveRegion="polite" style={{color:colors.muted,fontSize:12}}>{running?'Turn '+state.turn+' of 6 · '+state.notice:state.notice||'Offline follow-ups. Tap to start; no wake word needed.'}</Text>
  </View>;
}
