import { requireOptionalNativeModule } from 'expo';
import { useEffect,useMemo,useRef,useState } from 'react';
import { AccessibilityInfo,Alert,AppState,Platform,Text,TextInput,View,type GestureResponderEvent } from 'react-native';
import { useArrowTheme } from './arrowTheme';
import { DrawingBoard, DrawingDescription } from './DrawingBoard';
import { DRAWING_COLORS, compileDrawingScene, drawingDurationMs, parseDrawingScene, type DrawingColor, type DrawingScene, type Point } from './drawingScene';
import { TeachButton } from './TeachingControls';
import { blankSketch, appendPoint, boardPoint, brushColors, editSketch, editor, eraseSketch, makeMark, nameSketch, redoSketch, undoSketch, type SketchTool } from './sketchEditor';
import { emptyShelf, readSketchShelf, removeNamedSketch, saveNamedSketch, type SavedSketch, type SketchShelf } from './sketchStorageCore';
import { SketchGenerationPanel } from './SketchGenerationPanel';
import { SketchVoiceEditPanel } from './SketchVoiceEditPanel';
import { BoardSession } from './TeachingWhiteboard';
import { TeachingRequestPanel } from './TeachingRequestPanel';
import type { TeachingLesson, LessonLocale } from './teachingLesson';
import { DiagramBuilder } from './DiagramBuilder';

type Native={
  loadSketchShelf():Promise<string|null>;
  storeSketchShelf(json:string):Promise<void>;
  exportSketch(packet:string,format:'png'|'svg'):Promise<boolean>;
};
const native=Platform.OS==='android'?requireOptionalNativeModule<Native>('ArrowDrawingBoard'):null;
const tools:ReadonlyArray<[SketchTool,string]>=[['pen','Pen'],['line','Line'],['arrow','Arrow'],['rect','Box'],
  ['ellipse','Oval'],['label','Label'],['erase','Object eraser']];
const row={flexDirection:'row' as const,flexWrap:'wrap' as const,gap:7};
const help:Record<SketchTool,string>={pen:'Draw on the board with your finger.',line:'Drag from one endpoint to the other.',
  arrow:'Drag from tail to tip.',rect:'Drag between opposite corners.',ellipse:'Drag to size the oval.',
  label:'Enter your label, then tap to place it.',erase:'Tap or sweep across marks to remove them as one undoable edit.'};
function Studio({active,onClose}:{active:boolean;onClose():void}){
  const {colors:c}=useArrowTheme();
  const [state,setState]=useState(editor),[preview,setPreview]=useState<Point[]>([]),[brush,setBrush]=useState<DrawingColor>('ink');
  const [tool,setTool]=useState<SketchTool>('pen'),[width,setWidth]=useState(4),[label,setLabel]=useState(''),[selected,setSelected]=useState<string|null>(null);
  const [name,setName]=useState(''),[saveId,setSaveId]=useState<number|undefined>(),[shelf,setShelf]=useState<SketchShelf|null>(null);
  const [mode,setMode]=useState<'edit'|'generate'|'diagrams'|'explain'>('edit'),[replacement,setReplacement]=useState<DrawingScene|null>(null);
  const [language,setLanguage]=useState<LessonLocale>('en-IN');
  const [explanation,setExplanation]=useState<TeachingLesson|null>(null);
  const [oneMark,setOneMark]=useState(false);
  const [voice,setVoice]=useState(false),[library,setLibrary]=useState(false),[busy,setBusy]=useState(false),[notice,setNotice]=useState('');
  const [size,measure]=useState({width:0,height:0}), [cursor,setCursor]=useState<number|null>(null),[reduced,setReduced]=useState(false);
  const mounted=useRef(false), focus=useRef(AppState.currentState==='active'), route=useRef(active), lock=useRef(false);
  const live=useRef<Point[]|null>(null), generation=useRef(0),epoch=useRef(0), playback=useRef<ReturnType<typeof setInterval>|null>(null);
  route.current=active;
  const current=()=>route.current&&focus.current&&AppState.currentState==='active';
  const scene=state.scene, playing=cursor!==null;
  const pending=preview.length&&tool!=='erase'?makeMark(scene,tool,preview,brush,width,label):null;
  const shown=pending?{...scene,elements:[...scene.elements,pending]}:tool==='erase'&&preview.length?eraseSketch(scene,preview):scene;
  const mark=scene.elements.find(e=>e.id===selected);
  const context=useMemo(()=>oneMark&&mark?{...scene,elements:[mark]}:scene,[scene,oneMark,mark]);
  const t=cursor??drawingDurationMs(shown);
  function stopPlayback(){if(playback.current){clearInterval(playback.current);playback.current=null;}setCursor(null);}
  function cancelStroke(){live.current=null;setPreview([]);}
  function suspend(){generation.current++;cancelStroke();stopPlayback();setMode('edit');setExplanation(null);setVoice(false);setReplacement(null);}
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
    const p=boardPoint(event.nativeEvent.locationX,event.nativeEvent.locationY,size.width,size.height);
    if(!p)return;
    live.current=tool==='pen'||tool==='erase'?appendPoint(live.current,p):live.current.length?[live.current[0],p]:[p];
    setPreview(live.current);
  }
  function release(event:GestureResponderEvent) {
    if(!live.current||!current()){cancelStroke();return;}
    draw(event);
    const points=live.current??[];
    cancelStroke();setNotice('');
    if(tool==='erase'){setState(h=>editSketch(h,eraseSketch(h.scene,points)));setSelected(null);return;}
    if(tool==='label'&&!label.trim()){setNotice('Enter label text before tapping the sketch.');return;}
    const mark=makeMark(scene,tool,points,brush,width,label);
    if(!mark){setNotice('Use a larger gesture, or erase a mark if this drawing is full.');return;}
    setState(h=>editSketch(h,{...h.scene,elements:[...h.scene.elements,mark]}));setSelected(mark.id);
  }
  function previewReplacement(candidate:DrawingScene) {
    const v=parseDrawingScene(candidate);
    if(current()&&v){setReplacement(v);setVoice(false);}
  }
  function useReplacement(v:DrawingScene) {
    if(!current()||v!==replacement)return;
    setState(h=>editSketch(h,v));setMode('edit');setReplacement(null);setName(v.title.slice(0,72));setSaveId(undefined);setSelected(null);
  }
  async function operation(fn:()=>Promise<void>) {
    if(!current()||lock.current||!native)return;
    lock.current=true;setVoice(false);stopPlayback();setBusy(true);setNotice('');
    try{await fn();}catch(e){
      if(mounted.current)setNotice(e instanceof Error&&e.message.startsWith('Drawing ')?e.message:'Could not complete this drawing operation. Your current sketch is unchanged.');
    } finally {lock.current=false;if(mounted.current)setBusy(false);}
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
      epoch.current++;stopPlayback();setState(editor(saved.scene));setName(saved.name);setSaveId(saved.id);setSelected(null);setLibrary(false);};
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
  function replay(){
    if(!current()||reduced||!scene.elements.length||playback.current)return;
    const end=drawingDurationMs(scene),origin=performance.now();setVoice(false);setCursor(0);
    playback.current=setInterval(()=>{const age=performance.now()-origin;if(!current()||age>=end)stopPlayback();else setCursor(age);},50);
  }
  const header={color:c.text,fontWeight:'700' as const,fontSize:18}, body={color:c.muted,lineHeight:20};
  const input={color:c.text,borderColor:c.border,borderWidth:1,borderRadius:10,padding:10,minHeight:44};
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
    <Text accessibilityRole="header" style={header}>{mode==='edit'?scene.title:mode==='generate'?'Generate an animated sketch':'Graphs & diagrams'}</Text>
    {replacement?<><DrawingBoard scene={replacement} timeMs={drawingDurationMs(replacement)} />
      <Text style={body}>Replace the current board with this drawing? Undo will restore your current board.</Text>
      <View style={row}><TeachButton primary label="Replace current sketch" onPress={()=>useReplacement(replacement)}/>
        <TeachButton label="Keep current sketch" onPress={()=>{setReplacement(null);setMode('edit');}}/></View></>:
    mode==='generate'?<SketchGenerationPanel active={active&&focus.current} onScene={previewReplacement} onClose={()=>setMode('edit')}/>:
      mode==='diagrams'?<><DiagramBuilder active={active&&focus.current} onInsert={previewReplacement}/><TeachButton label="Back to sketch" onPress={()=>setMode('edit')}/></>:
    <>
      <View style={{width:'100%',aspectRatio:16/9,borderRadius:12,overflow:'hidden',backgroundColor:'#FFFCF7',justifyContent:'center'}}>
        {shown.elements.length?<DrawingBoard scene={shown} timeMs={t}/>:<Text style={{textAlign:'center',color:'#203047'}}>Blank sketch</Text>}
        <View style={{position:'absolute',top:0,bottom:0,left:0,right:0}} accessible={false} importantForAccessibility="no-hide-descendants"
          pointerEvents={active&&!playing&&!busy?'auto':'none'}
          onLayout={({nativeEvent:{layout:{width,height}}})=>measure({width,height})}
          onStartShouldSetResponder={()=>current()&&!playing&&!busy}
          onResponderGrant={e=>{if(current()){live.current=[];draw(e);}}}
          onResponderMove={draw} onResponderRelease={release} onResponderTerminate={cancelStroke}/>
      </View>
      {!!scene.elements.length&&<DrawingDescription scene={scene} timeMs={t}/>}
      <Text style={body}>{playing?'Replaying drawing order.':help[tool]}</Text>
      <View style={row}>{tools.map(([k,title])=><TeachButton key={k} label={title} selected={tool===k} disabled={busy||playing}
        onPress={()=>{if(current()){cancelStroke();setTool(k);}}}/>)}</View>
      {tool==='label'&&<TextInput accessibilityLabel="Drawing label text" value={label} maxLength={72} style={input}
        onChangeText={setLabel} placeholder="Text to place" placeholderTextColor={c.muted}/>}
      {tool!=='erase'&&<><Text style={body}>Brush color and size</Text><View style={row}>{brushColors.map(color=><View key={color} style={{borderBottomColor:DRAWING_COLORS[color],borderBottomWidth:3,borderRadius:12}}><TeachButton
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
          onApply={(v,nextId)=>{if(current()){setState(h=>h.scene===scene?editSketch(h,v):h);setSelected(nextId);}}}/></>}
      <Text accessibilityRole="header" style={header}>Save or export</Text>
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
      if(scene.elements.length)Alert.alert('Close Sketch Studio?','Unsaved changes will be discarded.',[{text:'Keep editing',style:'cancel'},{text:'Close studio',onPress:onClose}]);else onClose();
    }}/>
  </View>;
}
export function SketchStudio({active,requested}:{active:boolean;requested?:boolean}){
  const {colors:c}=useArrowTheme(),[open,setOpen]=useState(false);
  useEffect(()=>{if(requested&&active)setOpen(true);},[requested,active]);
  if(Platform.OS!=='android')return null;
  return <View style={{borderRadius:16,padding:14,backgroundColor:c.paper,borderColor:c.border,borderWidth:1,gap:10}}>
    <Text accessibilityRole="header" style={{color:c.text,fontWeight:'700',fontSize:18}}>Sketch Studio</Text>
    {open?<Studio active={active} onClose={()=>setOpen(false)}/>:<>
      <Text style={{color:c.muted}}>Draw or generate a diagram, edit its marks, then replay, save or export the sketch.</Text>
      <TeachButton primary label="Open Sketch Studio" disabled={!active} onPress={()=>{if(active&&AppState.currentState==='active')setOpen(true);}}/>
    </>}
  </View>;
}
