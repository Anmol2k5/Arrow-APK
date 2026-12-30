import {localVideoFrameAvailable,readLocalVideoFrame} from './phoneGuide';
import {parseFrameReply,frameQuestion,type FrameLine} from './localVideoFrame';
import {showCueTime} from './approvedVideoExcerpt';
import { motionLesson } from './motionLesson';
import { useIslandActivity } from './ActivityIsland';
import { useEffect, useRef, useState } from 'react';
import { AccessibilityInfo, AppState, Platform, Pressable, Text, TextInput, View } from 'react-native';
import { useArrowTheme } from './arrowTheme';
import { DrawingBoard, DrawingDescription } from './DrawingBoard';
import { drawingDurationMs } from './drawingScene';
import { createTeachingNarrator } from './teachingNarration';
import {solarLesson} from './solarLesson';
import { SceneEditor } from "./SceneEditor";
import { parseTeachingLesson, demoTeachingLesson, editTeachingCaption, type TeachingLesson } from './teachingLesson';
import { createTeachingPlayback, teachingDrawingTime, type TeachingFrame, type TeachingSpeed, type TeachingLanguage } from './teachingPlayback';
import { TeachingRequestPanel } from './TeachingRequestPanel';
import { TeachingInkOverlay } from './TeachingInkOverlay';
import { TeachButton } from './TeachingControls';
import { DiagramBuilder } from './DiagramBuilder';
import { SavedLessonShelf } from './SavedLessonShelf';
import type { LessonOrigin } from './savedLessonCore';
import { keepInk, MAX_INK_LINES, type InkLine } from './teachingInk';

import {stepDuration as pace,type TeachingBookmark} from './teachingBookmark';

const row={flexDirection:'row' as const,flexWrap:'wrap' as const,gap:7};
const initialFrame:TeachingFrame={index:0,timeMs:0,status:'ready'};
export function BoardSession({active,onClose,initial,origin,locale='en-IN'}:{
  active:boolean;onClose():void;initial?:TeachingLesson;origin?:LessonOrigin;locale?:TeachingLanguage;
}){
  const {colors:c}=useArrowTheme(),[lesson,setLesson]=useState<TeachingLesson>(()=>initial??demoTeachingLesson());
  const [source,setSource]=useState<LessonOrigin>(origin??(initial?'ai':'demo')),[language,setLanguage]=useState<TeachingLanguage>(locale);
  const [editing,setEditing]=useState(false);
  const [captionDraft,setCaptionDraft]=useState<string|null>(null),[captionError,setCaptionError]=useState('');
  const [speed,setSpeed]=useState<TeachingSpeed>(1);
  const [frame,setFrame]=useState<TeachingFrame>(initialFrame),[reduce,setReduce]=useState(false);
  const [ink,setInk]=useState(false),[lines,setLines]=useState<Record<number,readonly InkLine[]>>({});
  const [answers,setAnswers]=useState<Record<number,number>>({});
  const [form,setForm]=useState<'new'|'followup'|null>(null), [railWidth,setRailWidth]=useState(0);
  const [localPanel,setLocalPanel]=useState<'diagrams'|'library'|null>(null),[savedName,setSavedName]=useState<string|null>(null);
  const [savedRef,setSavedRef]=useState<{id:number;savedAt:number}|null>(null);
  const [last,setLast]=useState<{lesson:TeachingLesson;source:LessonOrigin;index:number;language:TeachingLanguage;name:string|null;ref:{id:number;savedAt:number}|null}|null>(null);
  const [frameLine,setFrameLine]=useState<FrameLine|null>(null),[frameNote,setFrameNote]=useState(''),[frameTopic,setFrameTopic]=useState('');
  const frameChoice=useRef<{line:FrameLine;until:number}|null>(null);
  const frameRead=useRef(0),frameOpening=useRef(false),mounted=useRef(false);
  useEffect(()=>{mounted.current=true;return()=>{mounted.current=false;frameChoice.current=null;frameRead.current++;};},[]);
  useEffect(()=>{if(!frameLine)return;const t=setTimeout(()=>{if(frameChoice.current?.line===frameLine){frameChoice.current=null;setFrameLine(null);}},60000);return()=>clearTimeout(t);},[frameLine]);
  const backTo=useRef<TeachingBookmark|null>(null);
  const clock=useRef<ReturnType<typeof createTeachingPlayback>|null>(null);
  const routeActive=useRef(active),windowFocused=useRef(AppState.currentState==='active');
  routeActive.current=active;
  const foreground=()=>routeActive.current&&windowFocused.current&&AppState.currentState==='active';
  async function openFrameReview(){
    if(!foreground()||frameOpening.current)return;
    clock.current?.pause();frameChoice.current=null;setFrameLine(null);setFrameNote('');setFrameTopic('');frameOpening.current=true;
    const generation=++frameRead.current;
    try{const got=parseFrameReply(await readLocalVideoFrame());
      // Native can return just before RN gets Android's foreground/window-focus events.
      // Do not show staged text unless that SAME board regains actual focus promptly.
      for(let n=0;n<10&&mounted.current&&generation===frameRead.current&&!foreground();n++)await new Promise(r=>setTimeout(r,50));
      if(mounted.current&&generation===frameRead.current&&foreground()){
        if(got){frameChoice.current={line:got,until:performance.now()+60000};setFrameLine(got);}else setFrameNote('No frame text was selected.');
      }
    }catch{if(mounted.current&&foreground())setFrameNote('Local video study is unavailable.');}
    finally{frameOpening.current=false;}
  }
  function suspend(){
    frameChoice.current=null;setFrameLine(null);setFrameNote('');setFrameTopic('');
    clock.current?.pause();setForm(null);setLocalPanel(null);setInk(false);setCaptionDraft(null);setCaptionError(''); // forget transient UI; retain only local lesson state
  }
  useEffect(()=>{if(!active)suspend();},[active]);
  useEffect(()=>{
    const onBlur=()=>{windowFocused.current=false;suspend();};
    const show=()=>{windowFocused.current=AppState.currentState==='active';}; // never auto-play
    const state=AppState.addEventListener('change',s=>{if(s!=='active')onBlur();else show();});
    const blur=Platform.OS==='android'?AppState.addEventListener('blur',onBlur):undefined;
    const focus=Platform.OS==='android'?AppState.addEventListener('focus',show):undefined;
    return ()=>{windowFocused.current=false;state.remove();blur?.remove();focus?.remove();};
  },[]);
  useEffect(()=>{
    let live=true;
    AccessibilityInfo.isReduceMotionEnabled().then(value=>{if(live)setReduce(value);}).catch(()=>{});
    const sub=AccessibilityInfo.addEventListener('reduceMotionChanged',setReduce);
    return ()=>{live=false;sub.remove();};
  },[]);
  useEffect(()=>{
    const narrator=createTeachingNarrator();
    const engine=createTeachingPlayback(lesson.steps.map(step=>({caption:step.caption,durationMs:pace(step)})),narrator,setFrame);
    clock.current=engine;
    if(backTo.current){engine.select(backTo.current.step,backTo.current.timeMs);backTo.current=null;}else setFrame(engine.get());
    return ()=>{clock.current=null;engine.dispose();narrator.dispose();};
  },[lesson]);
  const run=['playing','startingVoice','waitingVoice'].includes(frame.status);
  useIslandActivity(active&&run?'teaching':null,()=>{frameRead.current++;suspend();setEditing(false);},undefined,undefined,active);
  useEffect(()=>{
    if(!run)return;
    const handle=setInterval(()=>{if(foreground())clock.current?.tick();else clock.current?.pause();},50);
    return ()=>clearInterval(handle);
  },[run,lesson]);
  const i=Math.min(lesson.steps.length-1,frame.index),step=lesson.steps[i],duration=pace(step),
    beatDone=frame.timeMs>=duration, quiz=step.quiz,choice=answers[i],markings=lines[i]??[];
  const drawingClock=reduce?drawingDurationMs(step.scene):teachingDrawingTime(frame.timeMs,duration,drawingDurationMs(step.scene));
  const activeColor=c.accent, text={color:c.text}, body={color:c.muted,lineHeight:20};
  function select(index:number,time=0){if(!foreground())return;setInk(false);clock.current?.select(index,time);}
  function switchTo(next:TeachingLesson,kind:LessonOrigin,idx=0,name:string|null=null,voiceLocale=language,ref:{id:number;savedAt:number}|null=null,bookmark?:TeachingBookmark){
    if(!foreground())return;
    const pos=bookmark??{step:idx,timeMs:0,speed};
    // A previous lesson may refer to the very same document object; React
    // will not remount its clock in that case. Seek the live clock instead.
    if(next===lesson){clock.current?.select(pos.step,pos.timeMs);}
    else {clock.current?.dispose();backTo.current=pos;setFrame(initialFrame);}
    if(bookmark)setSpeed(bookmark.speed);
    setInk(false);setAnswers({});setLines({});setForm(null);setLocalPanel(null);setSavedName(name);setSavedRef(ref);setLanguage(voiceLocale);setSource(kind);setLesson(next);
  }
  function applyCaption(){
    if(!foreground()||captionDraft===null)return;
    try{
      const edited=editTeachingCaption(lesson,i,captionDraft);
      remember();
      switchTo(edited,source,i,null,language);
      setCaptionDraft(null);setCaptionError('');
    }catch(error){setCaptionError(error instanceof Error?error.message:'Unable to edit this caption.');}
  }
  function remember(){setLast({lesson,source,index:i,language,name:savedName,ref:savedRef});}
  function openLocalPanel(mode:'diagrams'|'library'){if(foreground()){clock.current?.pause();setInk(false);setLocalPanel(mode);}}
  function request(mode:'new'|'followup'){if(!foreground())return;frameChoice.current=null;setFrameTopic('');setFrameLine(null);clock.current?.pause();setInk(false);setForm(mode);}
  const status=frame.status==='voiceError'?'Offline narration unavailable or interrupted. Play silently or retry narration.':
    frame.status==='startingVoice'?'Waiting for the installed voice…':
    frame.status==='waitingVoice'?'Drawing complete. Finishing this sentence…':
    frame.status==='finished'?'Lesson complete. Choose a step to revisit.':
    frame.status==='playing'?'Playing':frame.status==='paused'?'Paused':'Ready';
  return <View style={{gap:12}}>
    {editing?<SceneEditor original={step.scene} caption={step.caption} cancel={()=>setEditing(false)} save={scene=>{
      if(!foreground())return false;
      try{
        const edited=parseTeachingLesson({...lesson,steps:lesson.steps.map((s,j)=>j===i?{...s,scene}:s)});
        remember();switchTo(edited,source,i);setLines(lines);setEditing(false);return true;
      }catch{return false;}
    }}/>:captionDraft!==null?<View style={{gap:8}}>
      <Text accessibilityRole="header" style={text}>Edit step {i+1} narration</Text>
      <Text style={body}>This edits a local copy of the lesson. It changes both the caption and the words read aloud; it does not replace any saved lesson. Save the copy from Saved lessons.</Text>
      <TextInput accessibilityLabel="Step narration text" value={captionDraft} maxLength={320} onChangeText={v=>{setCaptionDraft(v);setCaptionError('');}}
        selectTextOnFocus style={{...text,borderColor:c.border,borderWidth:1,minHeight:44,padding:10}}/>
      {!!captionError&&<Text accessibilityLiveRegion="polite" style={body}>{captionError}</Text>}
      <View style={row}>
        <TeachButton primary label="Apply caption to local copy" onPress={applyCaption}/>
        <TeachButton label="Cancel caption edit" onPress={()=>{setCaptionDraft(null);setCaptionError('');}}/>
      </View>
    </View>:form?<TeachingRequestPanel key={form} initialTopic={frameTopic} locale={language} diagram={form==='followup'?step.scene:undefined} contextCaption={form==='followup'?step.caption:undefined}
      onClose={()=>setForm(null)} onLesson={(next,kind='ai')=>{if(!foreground())return;remember();switchTo(next,kind);}}/>:localPanel?<>
      {localPanel==='library'?<SavedLessonShelf current={{lesson,origin:source,locale:language,bookmark:{step:i,timeMs:Math.floor(frame.timeMs),speed}}} foreground={foreground}
        onLoad={(entry,name,id,savedAt)=>{if(foreground()){remember();switchTo(entry.lesson,entry.origin,0,name,entry.locale,{id,savedAt},entry.bookmark);}}}
        onRename={(id,savedAt,name)=>{if(foreground()){
          if(savedRef?.id===id&&savedRef.savedAt===savedAt)setSavedName(name);
          setLast(prev=>prev?.ref?.id===id&&prev.ref.savedAt===savedAt?{...prev,name}:prev);
        }}}/>:
        <><TeachButton label="Velocity, integrals and gravity" onPress={()=>{if(foreground()){remember();switchTo(motionLesson(language),"diagram");}}}/>
        <DiagramBuilder active={active} buttonLabel="Open as offline lesson" onInsert={(_scene,next,spokenLocale)=>{
          if(foreground()){remember();switchTo(next,'diagram',0,null,spokenLocale);}
        }}/></>}
      <TeachButton label="Return to lesson" onPress={()=>setLocalPanel(null)}/>
    </>:<>
      <Text style={{color:c.accent,fontWeight:'700',letterSpacing:1}}>{savedName?'SAVED LESSON':source==='ai'?'AI-GENERATED LESSON':'OFFLINE LESSON'} · STEP {i+1} OF {lesson.steps.length}</Text>
      <Text accessibilityRole="header" style={{...text,fontSize:22,fontWeight:'700'}}>{savedName??lesson.title}</Text>
      {/* Keep playback controls in a stable location above animated content. The
          pause control remains mounted as captions/steps change, including on
          compact screens and with accessibility focus. */}
      <View style={row}>
        <TeachButton label="Play silently" primary disabled={run} onPress={()=>{if(foreground()){setInk(false);clock.current?.play(false,language,speed);}}}/>
        <TeachButton label="Pause lesson" primary disabled={!run} onPress={()=>clock.current?.pause()}/>
        <TeachButton label="Play with narration" disabled={run} onPress={()=>{if(foreground()){setInk(false);clock.current?.play(true,language,speed);}}}/>
      </View>
      <View style={row}><TeachButton label="Replay this step" onPress={()=>{select(i);if(foreground())clock.current?.play(false,language,speed,true);}}/>
        <TeachButton label="Show completed drawing" disabled={beatDone&&!run} onPress={()=>select(i,duration)}/></View>
      <Text accessibilityLiveRegion="polite" style={body}>{status}</Text>
      <View style={{width:'100%',aspectRatio:16/9,overflow:'hidden',borderRadius:12}}>
        <DrawingBoard scene={step.scene} timeMs={drawingClock}/>
        <TeachingInkOverlay key={i} enabled={ink&&!run} color={c.accent} lines={markings}
          onCommit={line=>{if(foreground())setLines(prev=>({...prev,[i]:keepInk(prev[i]??[],line)}));}}/>
      </View>
      <Text selectable accessibilityLabel={'Caption, step '+(i+1)+': '+step.caption} style={{...text,fontSize:17,lineHeight:24}}>{frame.word ? <>{step.caption.slice(0,frame.word[0])}<Text style={{fontWeight:'bold',color:c.accent}}>{step.caption.slice(frame.word[0],frame.word[1])}</Text>{step.caption.slice(frame.word[1])}</> : step.caption}</Text>
      <DrawingDescription scene={step.scene} timeMs={drawingClock}/>
      {localVideoFrameAvailable&&<TeachButton label="Study one frame from a local video" onPress={openFrameReview}/>}
      {!!frameNote&&<Text accessibilityLiveRegion="polite" style={body}>{frameNote}</Text>}
      {frameLine&&<View style={{gap:5}}>
        <Text selectable style={text}>Printed text near {showCueTime(frameLine.requestedMs)}: {frameLine.line}</Text>
        <TeachButton label="Use this printed line in a lesson draft" onPress={()=>{if(foreground()&&frameChoice.current?.line===frameLine&&performance.now()<frameChoice.current.until){frameChoice.current=null;setFrameTopic(frameQuestion(frameLine));setFrameLine(null);setForm('new');}}}/>
        <TeachButton label="Discard frame text" onPress={()=>{frameChoice.current=null;setFrameLine(null);}}/>
      </View>}
      <Pressable accessibilityRole="adjustable" accessibilityLabel="Step drawing position" accessibilityHint="Adjust by a quarter step or tap the timeline to seek."
        accessibilityValue={{min:0,max:100,now:Math.round(100*frame.timeMs/duration),text:Math.round(100*frame.timeMs/duration)+' percent'}}
        accessibilityActions={[{name:'increment'},{name:'decrement'}]}
        onAccessibilityAction={e=>select(i,frame.timeMs+(e.nativeEvent.actionName==='increment'?1:-1)*duration/4)}
        onLayout={e=>setRailWidth(e.nativeEvent.layout.width)} onPress={e=>{if(railWidth>0)select(i,duration*e.nativeEvent.locationX/railWidth);}}
        style={{height:44,justifyContent:'center'}}>
        <View pointerEvents="none" style={{height:7,borderRadius:4,backgroundColor:c.border}}>
          <View style={{height:7,borderRadius:4,width:(Math.min(100,frame.timeMs/duration*100)+'%') as `${number}%`,backgroundColor:activeColor}}/>
        </View>
      </Pressable>
      <View style={row}>
        <TeachButton label="Replay step with narration" onPress={()=>{select(i);if(foreground())clock.current?.play(true,language,speed,true);}}/>
        <TeachButton label="Replay entire lesson" onPress={()=>{select(0);if(foreground())clock.current?.play(false,language,speed);}}/>
      </View>
      <Text style={body}>Drawing and narration speed</Text>
      <View style={row}>{([0.85,1,1.2] as const).map(rate=><TeachButton key={rate} selected={speed===rate} disabled={run}
        label={rate+'×'} onPress={()=>{if(foreground()&&!run)setSpeed(rate);}}/>)}</View>
      <Text style={body}>Voice selection also sets the language for new AI lessons; it does not translate an existing caption. Narrated playback uses an installed offline voice. After a pause or seek, narration and drawing resume together from the selected word.</Text>
      <View style={row}>{(['en-IN','hi-IN'] as const).map(l=><TeachButton key={l} label={l==='hi-IN'?'Hindi voice':'English voice'} selected={l===language} disabled={run} onPress={()=>{if(foreground())setLanguage(l);}}/>)}</View>
      <Text accessibilityRole="header" style={{...text,fontWeight:'700'}}>Lesson steps</Text>
      <View style={row}>{lesson.steps.map((s,n)=><TeachButton key={n} selected={i===n} label={(n+1)+'. '+s.scene.title} onPress={()=>select(n)}/>)}</View>
      <View style={row}><TeachButton label={ink?'Finish marking':'Mark the drawing'} selected={ink} onPress={()=>{if(foreground()){clock.current?.pause();if(!ink&&!frame.timeMs)clock.current?.select(i,duration);setInk(!ink);}}}/>
        <TeachButton label="Undo my last mark" disabled={!markings.length} onPress={()=>{if(foreground())setLines(prev=>({...prev,[i]:(prev[i]??[]).slice(0,-1)}));}}/></View>
      {ink&&<Text style={body}>{markings.length>=MAX_INK_LINES?'This step is full. Undo a mark to draw another.':'Draw directly on the board. Finish marking to scroll on it again.'} Marks stay private to this session.</Text>}
      {quiz&&<View style={{borderRadius:12,padding:12,borderWidth:1,borderColor:c.border,gap:8}}>
        <Text accessibilityRole="header" style={{...text,fontWeight:'700'}}>Check your understanding</Text>
        <Text style={text}>{quiz.question}</Text>
        {quiz.choices.map((ch,n)=><TeachButton key={n} selected={choice===n} label={ch} onPress={()=>{if(!foreground())return;clock.current?.pause();setAnswers({...answers,[i]:n});}}/>)}
        {typeof choice==='number'&&<Text accessibilityLiveRegion="polite" style={body}>{choice===quiz.answerIndex?'Correct. ':'Not quite. '}{quiz.explanation}</Text>}
      </View>}
      <View style={row}><TeachButton label="Edit step narration" onPress={()=>{if(foreground()){clock.current?.pause();setInk(false);setCaptionDraft(step.caption);}}}/>
        <TeachButton label="Edit diagram objects" onPress={()=>{if(foreground()){clock.current?.pause();setInk(false);setEditing(true);}}}/>
        <TeachButton label="Ask about this step"  onPress={()=>request('followup')}/>
        <TeachButton label="Create an AI lesson" onPress={()=>request('new')}/>
        <TeachButton label="Build offline diagram" onPress={()=>openLocalPanel('diagrams')}/>
        <TeachButton label="Saved lessons" onPress={()=>openLocalPanel('library')}/>
        {last&&<TeachButton label="Back to previous lesson" onPress={()=>{switchTo(last.lesson,last.source,last.index,last.name,last.language,last.ref);setLast(null);}}/>}
        {(source!=='demo'||savedName)&&<TeachButton label="Open offline lesson" onPress={()=>{setLast(null);switchTo(demoTeachingLesson(),'demo',0,null,'en-IN');}}/>}
      </View>
    </>}
    <TeachButton label={initial&&!origin?'Return to my sketch':'Close teaching whiteboard'} onPress={onClose}/>
  </View>;
}
export function TeachingWhiteboard({active,requested,solarRequest}:{active:boolean;requested?:boolean;solarRequest?:number}){
  const {colors:c}=useArrowTheme(),[open,setOpen]=useState(false);
  const [solar,setSolar]=useState<{id:number;lesson:TeachingLesson}|null>(null),seen=useRef<number>(0);
  const [incoming,setIncoming]=useState<number|null>(null);
  function showSolar(id:number){
    setIncoming(null);setSolar({id,lesson:solarLesson('8').lesson});setOpen(true);
  }
  useEffect(()=>{if(requested&&active)setOpen(true);},[requested,active]);
  useEffect(()=>{
    if(active&&solarRequest!==undefined&&solarRequest!==seen.current){
      seen.current=solarRequest;
      // Never discard an open lesson, uncommitted caption, quiz answers or marks on a warm link.
      if(open)setIncoming(solarRequest);else showSolar(solarRequest);
    }
  },[active,solarRequest,open]);
  return <View style={{backgroundColor:c.paper,borderWidth:1,borderColor:c.border,borderRadius:16,padding:15,gap:10}}>
    <Text accessibilityRole="header" style={{fontWeight:'700',fontSize:18,color:c.text}}>Teaching whiteboard</Text>
    {incoming!==null&&open&&<View style={{gap:6}}>
      <Text style={{color:c.text}}>Open the solar system lesson instead? This closes the current session. Stay here to save the current lesson first.</Text>
      <TeachButton label="Keep current lesson" disabled={!active} onPress={()=>setIncoming(null)}/>
      <TeachButton label="Open solar system lesson" disabled={!active} onPress={()=>{if(active&&AppState.currentState==='active')showSolar(incoming);}}/>
    </View>}
    {open?<BoardSession key={solar?.id??'local'} active={active} initial={solar?.lesson} origin={solar?'diagram':undefined} onClose={()=>{setIncoming(null);setSolar(null);setOpen(false);}}/>:<>
      <Text style={{color:c.muted}}>Watch a diagram draw itself, hear each step, and try the question. Start with an offline lesson or create one from a topic.</Text>
      <TeachButton primary label="Open teaching whiteboard" disabled={!active} onPress={()=>{if(active&&AppState.currentState==='active')setOpen(true);}}/>
    </>}
  </View>;
}
