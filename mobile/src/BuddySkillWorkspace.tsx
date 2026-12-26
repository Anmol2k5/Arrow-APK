import {useLayoutEffect,useMemo,useRef,useState} from 'react';
import {AppState,Platform,Text,View} from 'react-native';
import {requireOptionalNativeModule} from 'expo';
import {validateSkillDraft,localSkillProduct,type SkillDraft} from './buddySkillCore';
import type {SkillAccount} from './skillMatch';
import {BuddySkillMatch} from './BuddySkillMatch';
import {BuddyNoteLookup} from './BuddyNoteLookup';
import {UniversalCanvas,universalCanvasAvailable} from './UniversalCanvas';
import {SketchSession} from './SketchStudio';
import {BoardSession} from './TeachingWhiteboard';
import {TeachingRequestPanel} from './TeachingRequestPanel';
import {SketchGenerationPanel} from './SketchGenerationPanel';
import {TeachButton} from './TeachingControls';
import type {DrawingScene} from './drawingScene';
import type {TeachingLesson} from './teachingLesson';
import {useAssistantStopParticipant} from './assistantStop';
import {useArrowTheme} from './arrowTheme';

const bridge=Platform.OS==='android'?requireOptionalNativeModule<{takeBuddySkillDraft?(key:string):Promise<unknown>}>('ArrowPhoneGuide'):null;
export async function takeBuddySkillDraft(key:string){
  if(!/^[a-f0-9]{32}$/.test(key))return null;
  try{return validateSkillDraft(await bridge?.takeBuddySkillDraft?.(key));}catch{return null;}
}
/** Dedicated owner; never replaces an existing open document. No model call on
 * mount or local compile. Only the existing explicit send UI may contact a relay. */
export function BuddySkillWorkspace({draft:incoming,active,close,onDocument,ownsDraft,account}:{account?:SkillAccount;draft:SkillDraft;active:boolean;close():void;onDocument?():void;ownsDraft?():boolean}){
  const [choice,setChoice]=useState<SkillDraft|null>(null);
  const draft=choice??incoming;
  const {colors:c}=useArrowTheme(),[mode,setMode]=useState<'review'|'model'|'sketch'|'lesson'|'scene3d'>('review');
  const [scene,setScene]=useState<DrawingScene>(),[lesson,setLesson]=useState<TeachingLesson>();
  const [kind,setKind]=useState<'diagram'|'ai'>('diagram'),[error,setError]=useState('');
  const fg=useRef(active);fg.current=active;
  const mounted=useRef(true),revoked=useRef(false),document=useRef(false);
  const [cancelled,setCancelled]=useState(false);
  const revoke=()=>{if(document.current)return;revoked.current=true;setCancelled(true);};
  // A committed document is not a pending receipt. Preserve it, but revoke an
  // unopened review at focus loss even before the parent's active prop changes.
  useLayoutEffect(()=>{
    mounted.current=true;
    const change=AppState.addEventListener('change',state=>{if(state!=='active')revoke();});
    const blur=Platform.OS==='android'?AppState.addEventListener('blur',revoke):null;
    return()=>{mounted.current=false;change.remove();blur?.remove();};
  },[]);
  useAssistantStopParticipant(active&&!document.current,revoke);
  const owns=()=>ownsDraft?.()!==false&&!revoked.current&&mounted.current&&fg.current&&AppState.currentState==='active';
  const dismiss=()=>{if(mounted.current&&(document.current||ownsDraft?.()!==false)){revoked.current=true;close();}};
  const claimDocument=()=>{if(!owns()||document.current)return false;document.current=true;onDocument?.();return true;};
  const draw=draft.skill==='drawing.review',excerpt=draft.skill==='teaching.excerpt';
  const previous=excerpt&&draft.topic.startsWith('previous-'),hindi=excerpt&&draft.topic.endsWith('-hi');
  const local=useMemo(()=>{try{return localSkillProduct(draft);}catch{return null;}},[draft]);
  if(cancelled)return <View><Text style={{color:c.muted}}>Skill request stopped. No further requests or changes will come from this review.</Text><TeachButton label="Close stopped request" onPress={dismiss}/></View>;
  if(draft.skill==='skill.match')return <BuddySkillMatch account={account} initial={draft.topic} owns={owns} close={dismiss} open={d=>{const checked=validateSkillDraft(d);if(owns()&&checked&&checked.skill!=='skill.match')setChoice(checked);}}/>;
  if(draft.skill==='organizer.find-note')return <BuddyNoteLookup query={draft.topic} owns={owns} close={dismiss}/>;
  if(draft.skill==='scene.review'){
    if(mode==='scene3d'&&document.current&&universalCanvasAvailable)return <UniversalCanvas request={'skill|'+draft.topic} active={active} close={dismiss}/>;
    return <View style={{gap:10,padding:12}}>
      <Text accessibilityRole="header" style={{color:c.text}}>Review 3D subject</Text><Text selectable style={{color:c.text}}>{draft.topic}</Text>
      <Text style={{color:c.muted}}>{universalCanvasAvailable?'Opens the local 3D editor and its project shelf. Supported subjects can be built offline. Other subjects need a separate model review. Nothing has been opened, saved or sent yet.':'The installed app does not contain the required 3D renderer.'}</Text>
      {universalCanvasAvailable&&<TeachButton label="Open editable 3D workspace" disabled={!active} onPress={()=>{if(universalCanvasAvailable&&claimDocument())setMode('scene3d');}}/>}
      <TeachButton label="Dismiss skill request" onPress={dismiss}/>
    </View>;
  }
  if(mode==='sketch'&&scene)return <SketchSession active={active} initialScene={scene} onClose={dismiss}/>;
  if(mode==='lesson'&&lesson)return <BoardSession active={active} initial={lesson} origin={kind} locale={hindi?'hi-IN':'en-IN'} onClose={dismiss}/>;
  if(mode==='model')return draw?<SketchGenerationPanel active={active} initialPrompt={draft.topic} ownsDraft={()=>owns()&&!document.current}
    onClose={dismiss} onScene={s=>{if(claimDocument()){setScene(s);setMode('sketch');}}}/>:
    <TeachingRequestPanel requiredCue={excerpt?(previous?'previous':'current'):undefined} ownsDraft={()=>owns()&&!document.current}
    initialTopic={excerpt?'Explain only the subtitle excerpt I select.':draft.topic} locale={hindi?'hi-IN':'en-IN'} onClose={dismiss}
    onLesson={(l,origin)=>{if(claimDocument()){setKind(origin==='diagram'?'diagram':'ai');setLesson(l);setMode('lesson');}}}/>;
  return <View style={{gap:10,padding:12}}>
    <Text accessibilityRole="header" style={{color:c.text,fontWeight:'700'}}>{draw?'Sketch idea':excerpt?'Explain a video excerpt':'Lesson topic'}</Text>
    <Text selectable style={{color:c.text}}>{excerpt?'I haven’t heard or watched that video. Choose a subtitle you can use and give the time you observed.':draft.topic}</Text>
    {local&&<><Text style={{color:c.muted}}>{local.label}</Text><TeachButton primary disabled={!active}
      label={draw?'Open editable sketch offline':'Open interactive lesson offline'}
      onPress={()=>{if(!owns())return;if(draw){if(!claimDocument())return;setScene(local.scene);setMode('sketch');}else if(local.lesson){if(!claimDocument())return;setLesson(local.lesson);setKind('diagram');setMode('lesson');}else setError('No matching offline lesson.');}}/></>}
    <TeachButton label={excerpt?(previous?'Choose the previous supplied subtitle':'Choose the current supplied subtitle'):'Review a model request instead'} disabled={!active} onPress={()=>{if(owns())setMode('model');}}/>
    <Text style={{color:c.muted}}>{error||'Nothing sent or saved. A model request needs separate review.'}</Text>
    <TeachButton label="Dismiss skill request" onPress={dismiss}/>
  </View>;
}
