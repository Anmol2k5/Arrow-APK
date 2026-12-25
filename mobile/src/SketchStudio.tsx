import {UniversalCanvas,universalCanvasAvailable,universalDeviceBudget} from './UniversalCanvas';
import {revolveSketchProfile,sketchToRelief,type ReliefBuild} from './sketchRelief';
import {Canvas3D} from './Canvas3D';
import { useIslandActivity } from './ActivityIsland';
import { requireOptionalNativeModule } from 'expo';
import { useEffect,useMemo,useRef,useState } from 'react';
import { AccessibilityInfo,Alert,AppState,Platform,Text,TextInput,View,type GestureResponderEvent } from 'react-native';
import { useArrowTheme } from './arrowTheme';
import { DrawingBoard, DrawingDescription } from './DrawingBoard';
import { DRAWING_COLORS, compileDrawingScene, drawingDurationMs, parseDrawingScene, type DrawingColor, type DrawingScene, type Point } from './drawingScene';
import { TeachButton } from './TeachingControls';
import { blankSketch, appendPoint, boardPoint, brushColors, editSketch, editor, eraseSketch, makeMark, nameSketch, fullBoard, panBoard, zoomBoard, viewToBoard, selectSketchMark, dragSketch, stackMark, smoothPen, redoSketch, undoSketch, type SketchTool } from './sketchEditor';
import { emptyShelf, readSketchShelf, removeNamedSketch, saveNamedSketch, type SavedSketch, type SketchShelf } from './sketchStorageCore';
import { prepareSketchEdit } from './SketchCore';
import { SketchGenerationPanel } from './SketchGenerationPanel';
import { draftRepository } from './sketchDraft';
import { SketchVoiceEditPanel } from './SketchVoiceEditPanel';
import { BoardSession } from './TeachingWhiteboard';
import { TeachingRequestPanel } from './TeachingRequestPanel';
import type { TeachingLesson, LessonLocale } from './teachingLesson';
import { DiagramBuilder } from './DiagramBuilder';

type Native={
  loadSketchDraft():Promise<string|null>;
  storeSketchDraft(json:string):Promise<void>;
  deleteSketchDraft():Promise<void>;
  loadSketchShelf():Promise<string|null>;
  storeSketchShelf(json:string):Promise<void>;
  exportSketch(packet:string,format:'png'|'svg'):Promise<boolean>;
};
const native=Platform.OS==='android'?requireOptionalNativeModule<Native>('ArrowDrawingBoard'):null;
const drafts=native?.loadSketchDraft?draftRepository(native):null;
type StudioTool=SketchTool|'select'|'smooth';
const tools:ReadonlyArray<[StudioTool,string]>=[['select','Select object'],['pen','Pen'],['smooth','Smooth pen'],['line','Line'],['arrow','Arrow'],['rect','Box'],
  ['ellipse','Oval'],['label','Label'],['erase','Object eraser']];
const row={flexDirection:'row' as const,flexWrap:'wrap' as const,gap:7};
const help:Record<StudioTool,string>={select:'Tap to select an object or drag it to move.',smooth:'Draw a softly rounded stroke.',pen:'Draw on the board with your finger.',line:'Drag from one endpoint to the other.',
  arrow:'Drag from tail to tip.',rect:'Drag between opposite corners.',ellipse:'Drag to size the oval.',
  label:'Enter your label, then tap to place it.',erase:'Tap or sweep across marks to remove them as one undoable edit.'};
export function SketchSession({active,onClose,initialScene}:{active:boolean;onClose():void;initialScene?:DrawingScene}){
  const {colors:c}=useArrowTheme();
  const [state,setState]=useState(()=>editor(initialScene)),[preview,setPreview]=useState<Point[]>([]),[brush,setBrush]=useState<DrawingColor>('ink');
  const [tool,setTool]=useState<StudioTool>('pen'),[width,setWidth]=useState(4),[label,setLabel]=useState(''),[selected,setSelected]=useState<string|null>(null);
  const [name,setName]=useState(''),[saveId,setSaveId]=useState<number|undefined>(),[shelf,setShelf]=useState<SketchShelf|null>(null);
  const [mode,setMode]=useState<'edit'|'generate'|'diagrams'|'explain'|'3d'>('edit'),[replacement,setReplacement]=useState<DrawingScene|null>(null);
  const [relief,setRelief]=useState<(ReliefBuild&{turned?:boolean})|null>(null);
  const [turnAxis,setTurnAxis]=useState(false);
  const [language,setLanguage]=useState<LessonLocale>('en-IN');
  const [explanation,setExplanation]=useState<TeachingLesson|null>(null);
  const [oneMark,setOneMark]=useState(false),[viewport,setViewport]=useState(fullBoard);
  const [voice,setVoice]=useState(false),[library,setLibrary]=useState(false),[busy,setBusy]=useState(false),[notice,setNotice]=useState('');
  const [size,measure]=useState({width:0,height:0}), [cursor,setCursor]=useState<number|null>(null),[reduced,setReduced]=useState(false);
  const mounted=useRef(false), focus=useRef(AppState.currentState==='active'), route=useRef(active), lock=useRef(false);
  const drag=useRef<{scene:DrawingScene;id:string|null}|null>(null);
  const live=useRef<Point[]|null>(null), generation=useRef(0),epoch=useRef(0), playback=useRef<ReturnType<typeof setInterval>|null>(null);
  const [auto,setAuto]=useState(false),[recovery,setRecovery]=useState(''), autoSeq=useRef(0);
  route.current=active;
  const current=()=>route.current&&focus.current&&AppState.currentState==='active';
  const scene=state.scene, playing=cursor!==null;
  useEffect(()=>{
    if(!auto||!drafts)return;
    const sequence=++autoSeq.current;
    setRecovery('Saving recovery copy…');
    void drafts.save(scene).then(()=>{
      if(mounted.current&&sequence===autoSeq.current)setRecovery('Current drawing saved for recovery on this device.');
    },()=>{if(mounted.current&&sequence===autoSeq.current)setRecovery('Recovery copy not saved. Use Save named sketch before closing.');});
  },[auto,scene]);
  const pending=preview.length&&tool!=='select'&&tool!=='erase'?makeMark(scene,tool==='smooth'?'pen':tool,tool==='smooth'?smoothPen(preview):preview,brush,width,label):null;
  const shown=tool==='select'&&drag.current?.scene===scene?dragSketch(scene,drag.current.id,preview,viewport.zoom):pending?{...scene,elements:[...scene.elements,pending]}:tool==='erase'&&preview.length?eraseSketch(scene,preview):scene;
  const mark=scene.elements.find(e=>e.id===selected);
  const context=useMemo(()=>oneMark&&mark?{...scene,elements:[mark]}:scene,[scene,oneMark,mark]);
  const t=cursor??drawingDurationMs(shown);
  function stopPlayback(){if(playback.current){clearInterval(playback.current);playback.current=null;}setCursor(null);}
  useIslandActivity(active&&playing?'drawing':null,suspend,undefined,undefined,active);
  function cancelStroke(){drag.current=null;live.current=null;setPreview([]);}
  function suspend(){generation.current++;cancelStroke();stopPlayback();setMode(m=>m==='3d'?m:'edit');setExplanation(null);setVoice(false);setReplacement(null);}
  useEffect(()=>{
    mounted.current=true;
    const blur=()=>{focus.current=false;suspend();};
    const resume=()=>{focus.current=AppState.currentState==='active';};
    const stateChange=AppState.addEventListener('change',v=>v==='active'?resume():blur());
    const b=AppState.addEventListener('blur',blur),f=AppState.addEventListener('focus',resume);
    const sub=AccessibilityInfo.addEventListener('reduceMotionChanged',setReduced);
    AccessibilityInfo.isReduceMotionEnabled().then(value=>{if(mounted.current)setReduced(value);}).catch(()=>{});
    return ()=>{mounted.current=false;focus.current=false;live.current=null;generation.current++;epoch.current++;
      if(playback.current)clearInterval(playback.current);
      stateChange.remove();b.remove();f.remove();sub.remove();};
  },[]);
  useEffect(()=>{if(!active)suspend();},[active]);
  function draw(event:GestureResponderEvent){
    if(!current()||!live.current)return;
    const p0=boardPoint(event.nativeEvent.locationX,event.nativeEvent.locationY,size.width,size.height);
    if(!p0)return;
    const p=viewToBoard(viewport,p0);
    if(tool==='select'&&!live.current.length)drag.current={scene,id:selectSketchMark(scene,p)};
    live.current=tool==='pen'||tool==='smooth'||tool==='erase'?appendPoint(live.current,p):live.current.length?[live.current[0],p]:[p];
    setPreview(live.current);
  }
  function release(event:GestureResponderEvent) {
    if(!live.current||!current()){cancelStroke();return;}
    draw(event);
    const points=live.current??[];
    const start=drag.current;
    cancelStroke();setNotice('');
    if(tool==='select'){
      if(start?.scene!==scene)return;
      setSelected(start.id);
      const moved=dragSketch(scene,start.id,points,viewport.zoom);
      if(moved!==scene)setState(h=>h.scene===scene?editSketch(h,moved):h);
      return;
    }
    if(tool==='erase'){setState(h=>editSketch(h,eraseSketch(h.scene,points)));setSelected(null);return;}
    if(tool==='label'&&!label.trim()){setNotice('Enter label text before tapping the sketch.');return;}
    const mark=makeMark(scene,tool==='smooth'?'pen':tool,tool==='smooth'?smoothPen(points):points,brush,width,label);
    if(!mark){setNotice('Use a larger gesture, or erase a mark if this drawing is full.');return;}
    setState(h=>editSketch(h,{...h.scene,elements:[...h.scene.elements,mark]}));setSelected(mark.id);
  }
  function previewReplacement(candidate:DrawingScene) {
    const v=parseDrawingScene(candidate);
    if(current()&&v){setReplacement(v);setVoice(false);}
  }
  function useReplacement(v:DrawingScene) {
    if(!current()||v!==replacement)return;
    setViewport(fullBoard);setState(h=>editSketch(h,v));setMode('edit');setReplacement(null);setName(v.title.slice(0,72));setSaveId(undefined);setSelected(null);
  }
  async function operation(fn:()=>Promise<void>) {
    if(!current()||lock.current||!native)return;
    lock.current=true;setVoice(false);stopPlayback();setBusy(true);setNotice('');
    try{await fn();}catch(e){
      if(mounted.current)setNotice(e instanceof Error&&e.message.startsWith('Drawing ')?e.message:'Could not complete this drawing operation. Your current sketch is unchanged.');
    } finally {lock.current=false;if(mounted.current)setBusy(false);}
  }
  function startDraft(){
    if(!drafts||!current())return;
    const d=drafts,g=generation.current,base=scene;
    void operation(async()=>{
      const prior=await d.load();
      if(!current()||g!==generation.current)return;
      const start=(restore:boolean)=>{
        if(!current()||g!==generation.current)return;
        if(restore&&prior){setViewport(fullBoard);setState(h=>h.scene===base?editSketch(h,prior):h);setSelected(null);setSaveId(undefined);setName(prior.title);}
        setAuto(true);
      };
      if(prior)Alert.alert('Recovery copy found','Resume the saved copy, or replace it with your current canvas. Named projects are separate.',[
        {text:'Cancel',style:'cancel'},{text:'Replace recovery copy',style:'destructive',onPress:()=>start(false)},{text:'Resume copy',onPress:()=>start(true)}]);
      else start(false);
    });
  }
  function discardDraft(){
    if(!drafts||!current())return;
    const d=drafts,g=generation.current;
    Alert.alert('Delete recovery copy?','This turns off auto-save. Your open drawing and named projects stay unchanged.',[
      {text:'Keep',style:'cancel'},{text:'Delete recovery copy',style:'destructive',onPress:()=>{
        if(!current()||g!==generation.current)return;
        ++autoSeq.current;setAuto(false);
        void operation(async()=>{await d.clear();if(mounted.current)setRecovery('Recovery copy deleted.');});
      }}]);
  }
  function openLibrary(){
    if(!native)return;
    void operation(async()=>{
      const g=generation.current;
      const values=readSketchShelf(await native.loadSketchShelf());
      if(current()&&g===generation.current){setShelf(values);setLibrary(true);}
    });
  }
  function save(copy=false){
    if(!native)return;
    const saving=native,base=scene,n=name,id=copy?undefined:saveId,requestEpoch=epoch.current;
    void operation(async()=>{
      const g=generation.current;
      const old=readSketchShelf(await saving.loadSketchShelf());
      if(!current()||g!==generation.current||requestEpoch!==epoch.current)return;
      const {saved,next,json}=saveNamedSketch(old,base,n,id);
      await saving.storeSketchShelf(json);
      if(mounted.current){setShelf(next);if(g===generation.current&&requestEpoch===epoch.current)setSaveId(saved.id);setNotice('Saved on this device.');}
    });
  }
  function openSaved(saved:SavedSketch){
    if(!current()||busy)return;
    const g=generation.current;
    const load=()=>{if(!current()||g!==generation.current)return;
      epoch.current++;stopPlayback();setViewport(fullBoard);setState(editor(saved.scene));setName(saved.name);setSaveId(saved.id);setSelected(null);setLibrary(false);};
    if(scene.elements.length)Alert.alert('Open '+saved.name+'?','Save any current changes first. Opening a saved drawing starts a new undo history.',[{text:'Cancel',style:'cancel'},{text:'Open drawing',onPress:load}]);else load();
  }
  function removeSaved(saved:SavedSketch){
    const g=generation.current;
    Alert.alert('Delete saved drawing?',saved.name,[{text:'Keep',style:'cancel'},{text:'Delete',style:'destructive',onPress:()=>{
      if(!native||g!==generation.current)return;
      const storage=native;void operation(async()=>{
        const old=readSketchShelf(await storage.loadSketchShelf());
        if(!current()||g!==generation.current)return;
        const newShelf=removeNamedSketch(old,saved.id);
        await storage.storeSketchShelf(JSON.stringify(newShelf));
        if(mounted.current){setShelf(newShelf);if(saveId===saved.id)setSaveId(undefined);setNotice('Saved copy deleted.');}
      });
    }}]);
  }
  function exportFile(format:'png'|'svg'){
    const validated=parseDrawingScene(scene);
    if(!native||!validated)return;
    const exporter=native, packet=JSON.stringify(compileDrawingScene(validated));
    void operation(async()=>{
      const written=await exporter.exportSketch(packet,format);
      if(mounted.current)setNotice(written?format.toUpperCase()+' saved and verified in Android Files.':'Export cancelled; no drawing was written.');
    });
  }
  function replay(){playRange(scene,0);}
  function playRange(drawing:DrawingScene,start:number){
    if(!current()||reduced||!drawing.elements.length||playback.current)return;
    const end=drawingDurationMs(drawing),origin=performance.now()-start;setVoice(false);setCursor(start);
    playback.current=setInterval(()=>{const age=performance.now()-origin;if(!current()||age>=end)stopPlayback();else setCursor(age);},50);
  }
  const header={color:c.text,fontWeight:'700' as const,fontSize:18}, body={color:c.muted,lineHeight:20};
  const input={color:c.text,borderColor:c.border,borderWidth:1,borderRadius:10,padding:10,minHeight:44};
  function lift(id?:string){
    if(!current()||busy||playing)return;
    try{const copy=sketchToRelief(scene,universalDeviceBudget(),id);cancelStroke();setVoice(false);setRelief(copy);}
    catch(error){setNotice(error instanceof Error?error.message:'This drawing cannot be converted.');}
  }
  function turn(){
    if(!current()||busy||playing||!selected||!turnAxis)return;
    try{const turned=revolveSketchProfile(scene,universalDeviceBudget(),selected);cancelStroke();setVoice(false);setRelief({scene:turned,turned:true,converted:1,omittedLabels:0,solids:1,lineMarks:0});}
    catch(error){setNotice(error instanceof Error?error.message:'This profile cannot be revolved.');}
  }
  const axisX=(.5-viewport.left)*viewport.zoom*size.width;
  if(relief)return <View style={{gap:6}}><Text style={body}>{relief.turned?'Selected outline revolved around the board centreline. Your sketch is unchanged.':<>{relief.converted} marks in relief · {relief.omittedLabels} text labels left in 2D. Your sketch is unchanged.</>}</Text>
    <UniversalCanvas request="" localScene={relief.scene} active={active} close={()=>setRelief(null)}/></View>;
  if(mode==='3d')return <Canvas3D active={active} reduced={reduced} close={()=>setMode('edit')}/>;
  if(mode==='explain'){
    const back=()=>{setExplanation(null);setMode('edit');};
    if(explanation)return <BoardSession active={active} initial={explanation} locale={language} onClose={back}/>;
    return <View style={{gap:10}}>
      <DrawingBoard scene={context} timeMs={drawingDurationMs(context)}/>
      <View style={row}>
        <TeachButton label="English" selected={language==='en-IN'} onPress={()=>setLanguage('en-IN')}/>
        <TeachButton label="हिन्दी" selected={language==='hi-IN'} onPress={()=>setLanguage('hi-IN')}/>
        {mark&&<TeachButton label={oneMark?'Use full sketch':'Use selected mark only'} onPress={()=>setOneMark(!oneMark)}/>}
      </View>
      <TeachingRequestPanel key={language+String(oneMark)} diagram={context} locale={language}
        onClose={back} onLesson={lesson=>{if(current())setExplanation(lesson);}}/>
    </View>;
  }
  return <View style={{gap:10}}>
    <View style={{...row,alignItems:'center',justifyContent:'space-between'}}>
    <Text accessibilityRole="header" style={[header,{flexShrink:1}]}>{mode==='edit'?scene.title:mode==='generate'?'Generate an animated sketch':'Graphs & diagrams'}</Text>
    {mode==='edit'&&!replacement&&<TeachButton label="Canvas 3D" disabled={busy||playing}
      onPress={()=>{if(current()){cancelStroke();setVoice(false);setMode('3d');}}}/>}
    </View>
    {mode==='edit'&&!replacement&&universalCanvasAvailable&&scene.elements.length>0&&<View style={row}>
      <TeachButton label="Lift sketch to 3D" disabled={busy||playing} onPress={()=>lift()}/>
      {selected&&<TeachButton label="Lift selected mark to 3D" disabled={busy||playing} onPress={()=>lift(selected)}/>}
    </View>}
    {mode==='edit'&&!replacement&&universalCanvasAvailable&&<View style={row}>
      <TeachButton label={turnAxis?'Hide turning axis':'Show turning axis'} selected={turnAxis} disabled={busy||playing} onPress={()=>setTurnAxis(v=>!v)}/>
      {turnAxis&&<><TeachButton label="Revolve selected profile" disabled={busy||playing||!mark||!['stroke','line'].includes(mark.kind)} onPress={turn}/>
        <Text style={body}>Draw one open outline on one side of the centreline, moving steadily up or down. Select the line or stroke, then revolve it.</Text></>}
    </View>}
    {replacement?<><DrawingBoard scene={replacement} timeMs={drawingDurationMs(replacement)} />
      <Text style={body}>Replace the current board with this drawing? Undo will restore your current board.</Text>
      <View style={row}><TeachButton primary label="Replace current sketch" onPress={()=>useReplacement(replacement)}/>
        <TeachButton label="Keep current sketch" onPress={()=>{setReplacement(null);setMode('edit');}}/></View></>:
    mode==='generate'?<SketchGenerationPanel active={active&&focus.current} onScene={previewReplacement} onClose={()=>setMode('edit')}/>:
      mode==='diagrams'?<><DiagramBuilder active={active&&focus.current} onInsert={previewReplacement}/><TeachButton label="Back to sketch" onPress={()=>setMode('edit')}/></>:
    <>
      <View style={{width:'100%',aspectRatio:16/9,borderRadius:12,overflow:'hidden',backgroundColor:'#FFFCF7',justifyContent:'center'}}>
        {shown.elements.length?<View pointerEvents="none" style={{position:'absolute',left:-viewport.left*viewport.zoom*size.width,top:-viewport.top*viewport.zoom*size.height,width:`${100*viewport.zoom}%`}}><DrawingBoard scene={shown} timeMs={t}/></View>:<Text style={{textAlign:'center',color:'#203047'}}>Blank sketch</Text>}
        {turnAxis&&axisX>=0&&axisX<=size.width&&<View testID="sketch-turn-axis" pointerEvents="none" accessible={false} style={{position:'absolute',top:0,bottom:0,left:axisX,width:1,backgroundColor:'#7C3AED'}}/>}
        <View style={{position:'absolute',top:0,bottom:0,left:0,right:0}} accessible={false} importantForAccessibility="no-hide-descendants"
          pointerEvents={active&&!playing&&!busy?'auto':'none'}
          onLayout={({nativeEvent:{layout:{width,height}}})=>{cancelStroke();measure({width,height});}}
          onStartShouldSetResponder={()=>current()&&!playing&&!busy}
          onResponderGrant={e=>{if(current()){live.current=[];draw(e);}}}
          onResponderMove={draw} onResponderRelease={release} onResponderTerminate={cancelStroke}/>
      </View>
      <View style={row}>{([1,2,4] as const).map(z=><TeachButton key={z} label={z===1?'Fit canvas':`Zoom ${z}×`} selected={viewport.zoom===z} disabled={busy||playing}
        onPress={()=>{if(current()){cancelStroke();setViewport(v=>zoomBoard(v,z));}}}/>)}</View>
      {viewport.zoom>1&&<View style={row}>{([['left',-1,0],['right',1,0],['up',0,-1],['down',0,1]] as const).map(([label,x,y])=><TeachButton key={label} label={'Pan '+label} disabled={busy||playing}
        onPress={()=>{if(current()){cancelStroke();setViewport(v=>panBoard(v,x*.25/v.zoom,y*.25/v.zoom));}}}/>)}</View>}
      {!!scene.elements.length&&<DrawingDescription scene={scene} timeMs={t}/>}
      <Text style={body}>{playing?'Replaying drawing order.':help[tool]}</Text>
      <View style={row}>{tools.map(([k,title])=><TeachButton key={k} label={title} selected={tool===k} disabled={busy||playing}
        onPress={()=>{if(current()){cancelStroke();setTool(k);}}}/>)}</View>
      {tool==='label'&&<TextInput accessibilityLabel="Drawing label text" value={label} maxLength={72} style={input}
        onChangeText={setLabel} placeholder="Text to place" placeholderTextColor={c.muted}/>}
      {tool==='select'&&scene.elements.length>0&&<View style={{gap:7}}>
        <Text style={body}>{mark?'Selected: '+mark.id:'Choose an object. Frontmost objects are listed first.'}</Text>
        <View style={row}>{[...scene.elements].reverse().map(e=><TeachButton key={e.id} label={e.id+': '+(e.kind==='label'?e.text:e.kind)} selected={mark?.id===e.id} disabled={busy||playing} onPress={()=>setSelected(e.id)}/>)}</View>
        {mark&&<><View style={row}>{[['Left','move it left'],['Right','move it right'],['Up','move it up'],['Down','move it down'],['Larger','make it bigger'],['Smaller','make it smaller'],...(mark.kind==='label'?[]:[['Rotate left 90°','rotate left'],['Rotate right 90°','rotate right']]),['Duplicate object','duplicate it']].map(([label,cmd])=><TeachButton key={cmd} label={label} disabled={busy||playing} onPress={()=>{
          if(!current())return;
          try{const edit=prepareSketchEdit(scene,mark.id,cmd);setState(h=>h.scene===scene?editSketch(h,edit.result):h);setSelected(edit.nextId);setNotice('');}
          catch(e){setNotice(e instanceof Error?e.message:'This edit is unavailable.');}
        }}/>)}</View><View style={row}>{['Send to back','Bring to front'].map((label,i)=><TeachButton key={label} label={label} disabled={busy||playing||scene.elements[i?scene.elements.length-1:0].id===mark.id} onPress={()=>{
          if(current())setState(h=>h.scene===scene?editSketch(h,stackMark(scene,mark.id,!!i)):h);
        }}/>)}</View></>}
      </View>}
      {tool!=='erase'&&tool!=='select'&&<><Text style={body}>Brush color and size</Text><View style={row}>{brushColors.map(color=><View key={color} style={{borderBottomColor:DRAWING_COLORS[color],borderBottomWidth:3,borderRadius:12}}><TeachButton
        label={color} selected={brush===color} disabled={busy||playing} onPress={()=>setBrush(color)}/></View>)}</View>
        <View style={row}>{[[2,'Fine'],[4,'Medium'],[9,'Bold']].map(([n,title])=><TeachButton key={n} label={String(title)}
          selected={width===n} disabled={busy||playing} onPress={()=>setWidth(Number(n))}/>)}</View></>}
      <View style={row}><TeachButton label="Undo sketch edit" disabled={!state.past.length||busy||playing} onPress={()=>{if(current())setState(undoSketch);}}/>
        <TeachButton label="Redo sketch edit" disabled={!state.future.length||busy||playing} onPress={()=>{if(current())setState(redoSketch);}}/>
        <TeachButton label={playing?'Stop sketch replay':'Replay sketch'} disabled={!scene.elements.length||reduced||busy} onPress={playing?stopPlayback:replay}/>
        <TeachButton label="Clear board" disabled={!scene.elements.length||busy||playing} onPress={()=>{
          if(current()){setSelected(null);setState(h=>editSketch(h,{...h.scene,elements:[]}));}
        }}/></View>
      {!!scene.elements.length&&<View style={row}>
        <TeachButton label="Generate an animated sketch" disabled={busy||playing} onPress={()=>setMode('generate')}/>
        <TeachButton label="Build a graph or diagram" disabled={busy||playing} onPress={()=>setMode('diagrams')}/>
        <TeachButton label="Explain my sketch" disabled={busy||playing} onPress={()=>{
          if(current()){setOneMark(false);setVoice(false);setMode('explain');}
        }}/>
        <TeachButton label={voice?'Hide voice edit':'Edit sketch by voice'} disabled={busy||playing} onPress={()=>setVoice(!voice)}/>
      </View>}
      {!scene.elements.length&&<View style={row}><TeachButton label="Generate an animated sketch" disabled={busy} onPress={()=>setMode('generate')}/>
        <TeachButton label="Build a graph or diagram" disabled={busy} onPress={()=>setMode('diagrams')}/>
        <TeachButton label={voice?'Hide voice edit':'Draw by voice'} disabled={busy} onPress={()=>setVoice(!voice)}/></View>}
      {voice&&<>{!!scene.elements.length&&<><Text style={body}>Name a mark or select one below.</Text><View style={row}>
        {scene.elements.map((e,i)=><TeachButton key={e.id} label={e.kind==='label'?e.text:`Mark ${i+1}: ${e.kind}`}
          selected={selected===e.id} onPress={()=>setSelected(e.id)}/>)}</View></>}
        <SketchVoiceEditPanel active={active&&focus.current&&!playing&&!busy} scene={scene} selectedId={selected&&scene.elements.some(m=>m.id===selected)?selected:null}
          onApply={(v,nextId)=>{
            if(!current())return;
            setState(h=>h.scene===scene?editSketch(h,v):h);
            setSelected(nextId);
            if(v.elements.length>scene.elements.length+1)playRange(v,drawingDurationMs(scene));
          }}/></>}
      <Text accessibilityRole="header" style={header}>Save or export</Text>
      {!!drafts&&<><Text style={body}>Optional auto-save keeps one private working copy on this phone. It never replaces named projects.</Text>
        <View style={row}><TeachButton label={auto?'Pause draft auto-save':'Resume or start local draft'} disabled={busy||playing}
          onPress={()=>{if(auto){++autoSeq.current;setAuto(false);setRecovery('Auto-save paused. Last saved recovery copy retained.');}else startDraft();}}/>
        <TeachButton label="Delete local recovery copy" disabled={busy||playing} onPress={discardDraft}/></View>
        {!!recovery&&<Text accessibilityLiveRegion="polite" style={body}>{recovery}</Text>}</>}
      <TextInput accessibilityLabel="Saved sketch name" value={name} maxLength={72} style={input} editable={!busy}
        onChangeText={setName} placeholder="Name this drawing" placeholderTextColor={c.muted}/>
      <View style={row}><TeachButton label={saveId?'Update saved sketch':'Save named sketch'} disabled={!native||busy||!nameSketch(name)||!scene.elements.length} onPress={()=>save()}/>
        {saveId&&<TeachButton label="Save as new copy" disabled={busy||!nameSketch(name)||!scene.elements.length} onPress={()=>save(true)}/>}
        <TeachButton label={library?'Hide saved sketches':'Browse saved sketches'} disabled={!native||busy} onPress={()=>library?setLibrary(false):openLibrary()}/></View>
      {library&&<View style={{gap:7}}>
        {!shelf?.items.length&&<Text style={body}>No saved sketches yet.</Text>}
        {(shelf?.items??emptyShelf().items).map(saved=><View key={saved.id} style={row}>
          <TeachButton label={'Open '+saved.name} disabled={busy} onPress={()=>openSaved(saved)}/>
          <TeachButton label={'Delete '+saved.name} disabled={busy} onPress={()=>removeSaved(saved)}/>
        </View>)}
      </View>}
      <Text style={body}>Export saves a still image. Explain can send drawing details only when you include them and approve the request.</Text>
      <View style={row}>{(['png','svg'] as const).map(format=><TeachButton key={format} label={`Save ${format.toUpperCase()} to Android Files`}
        disabled={!native||busy||!scene.elements.length} onPress={()=>exportFile(format)}/>)}</View>
    </>}
    {!!notice&&<Text accessibilityLiveRegion="polite" style={body}>{notice}</Text>}
    <TeachButton label="Close Sketch Studio" disabled={busy} onPress={()=>{
      if(scene.elements.length)Alert.alert('Close Sketch Studio?',auto?'Auto-save keeps the last successful recovery copy. Return with Resume or start local draft.':'Unsaved changes will be discarded.',[{text:'Keep editing',style:'cancel'},{text:'Close studio',onPress:onClose}]);else onClose();
    }}/>
  </View>;
}
export function SketchStudio({active,requested}:{active:boolean;requested?:boolean}){
  const {colors:c}=useArrowTheme(),[open,setOpen]=useState(false);
  useEffect(()=>{if(requested&&active)setOpen(true);},[requested,active]);
  if(Platform.OS!=='android')return null;
  return <View style={{borderRadius:16,padding:14,backgroundColor:c.paper,borderColor:c.border,borderWidth:1,gap:10}}>
    <Text accessibilityRole="header" style={{color:c.text,fontWeight:'700',fontSize:18}}>Sketch Studio</Text>
    {open?<SketchSession active={active} onClose={()=>setOpen(false)}/>:<>
      <Text style={{color:c.muted}}>Draw or generate a diagram, edit its marks, then replay, save or export the sketch.</Text>
      <TeachButton primary label="Open Sketch Studio" disabled={!active} onPress={()=>{if(active&&AppState.currentState==='active')setOpen(true);}}/>
    </>}
  </View>;
}
