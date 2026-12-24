import {useEffect,useRef,useState} from 'react';
import {Alert,Platform} from 'react-native';
import {requireOptionalNativeModule} from 'expo';
import {TeachButton} from './TeachingControls';
import type {UniversalScene} from './universalScene';
type Bridge={interactiveAvailable():Promise<boolean>;openInteractive(json:string):Promise<boolean>};
const bridge=Platform.OS==='android'?requireOptionalNativeModule<Bridge>('ArrowUniversalPip'):null;
/** Prepares one lease. The overlay opens only after a separate tap on the visible Buddy. */
export function InteractiveFloatButton({model,active,owns,pause,notice}:{model:UniversalScene;active:boolean;owns():boolean;pause():void;notice(message:string):void}){
  const [available,setAvailable]=useState(false);
  const current=useRef({active,model,owns,notice,pause});current.current={active,model,owns,notice,pause};
  const generation=useRef(0);
  useEffect(()=>{
    const id=++generation.current;setAvailable(false);
    if(active&&bridge?.interactiveAvailable)void bridge.interactiveAvailable().then(ok=>{if(id===generation.current)setAvailable(ok);}).catch(()=>{});
    return ()=>{generation.current++;};
  },[active,model]);
  if(!active||!available)return null;
  function offer(){
    if(!current.current.owns()||!bridge)return;
    const id=generation.current,snapshot=model;
    const valid=()=>id===generation.current&&current.current.model===snapshot&&current.current.active&&current.current.owns();
    Alert.alert('Interactive Arrow 3D card','Show this model in a movable, touchable Arrow card for up to 45 seconds over the supported YouTube watch screen you select. Touches outside it go to YouTube. No screenshots or microphone. To open it, return to the video, hold Buddy and tap Float 3D.',[
      {text:'Cancel',style:'cancel'},
      {text:'Prepare card',onPress:()=>{
        if(!valid())return;
        current.current.pause();
        void bridge.openInteractive(JSON.stringify(snapshot)).then(ok=>{if(valid())current.current.notice(ok?'Return to the video, hold Buddy, then tap Float 3D.':'The card was not prepared. Try in-app or Android PiP instead.');})
        .catch(()=>{if(valid())current.current.notice('The interactive card is unavailable. Use the in-app model.');});
      }},
    ]);
  }
  return <TeachButton label="Prepare interactive 3D card" onPress={offer}/>;
}
