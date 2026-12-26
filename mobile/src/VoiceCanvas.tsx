import {useEffect,useState} from 'react';
import {AccessibilityInfo,Text,View} from 'react-native';
import {scienceLessonIds} from './universalScience';
import {Canvas3D} from './Canvas3D';
import {UniversalCanvas,universalCanvasAvailable} from './UniversalCanvas';
import {localParts} from './parts3d';
import {lessonFor} from './voiceScenes';
import {speak3D,initial3D} from './scene3d';

// Mounted once for each consumed Buddy request, including repeated requests for the same subject.
export function VoiceCanvas({request,active,close}:{request:string;active:boolean;close():void}){
  const [opened,open]=useState(active);
  useEffect(()=>{if(active)open(true);},[active]);
  const [reduced,setReduced]=useState<boolean>();
  useEffect(()=>{
    let live=true;
    const sub=AccessibilityInfo.addEventListener('reduceMotionChanged',setReduced);
    AccessibilityInfo.isReduceMotionEnabled().then(v=>{if(live)setReduced(v);}).catch(()=>{if(live)setReduced(true);});
    return ()=>{live=false;sub.remove();};
  },[]);
  if(!opened||reduced===undefined)return null;
  const [mode,id]=request.split('|');
  const universalIds=['airplane','jetEngine','power','attention','solar','fourStroke','heart','motor',...scienceLessonIds];
  if(mode==='library'&&!universalCanvasAvailable)return <View><Text>Saved 3D projects are unavailable in this build.</Text><Text accessibilityRole="button" onPress={close}>Close</Text></View>;
  if(universalCanvasAvailable && (mode==='library'||mode==='draft'||universalIds.includes(id)))
    return <UniversalCanvas request={request} active={active} close={close}/>;
  const lesson=lessonFor(id);
  const assembly=lesson?{parts:lesson.parts,hidden:[],spread:false}:localParts('show '+id);
  const scene=assembly?initial3D('custom'):speak3D(initial3D(),'show '+id);
  if(!scene)return <Canvas3D active={active} reduced={reduced} close={close} draft={id}/>;
  const canvas=<Canvas3D active={active} reduced={reduced} close={close}
    start={{scene,assembly,lesson,explain:mode==='explain'||mode==='topic'}}/>;
  return mode==='topic'?<View><Text accessibilityLiveRegion="polite">Topic from visible video title, not the current video moment.</Text>{canvas}</View>:canvas;
}
