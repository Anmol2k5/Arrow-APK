import {useEffect,useMemo,useRef,useState} from 'react';
import {AccessibilityInfo,Alert,Image,Platform,Text,TextInput,View} from 'react-native';
import {requireOptionalNativeModule} from 'expo';
import {Surface} from './DrawingBoard';
import {TeachButton} from './TeachingControls';
import {useArrowTheme} from './arrowTheme';
import {useSketchForeground} from './SketchForeground';
import {useIslandActivity} from './ActivityIsland';
import {AssistantVoice,type VoiceControls} from './AssistantVoice';
import {SceneVoiceSession} from './SceneVoiceSession';
import {InteractiveFloatButton} from './InteractiveFloatButton';
import {useUniversalCapabilityBinding} from './UniversalCapabilityBinding';
import {UniversalAIRequest,disableUniversalAI,universalAIEnabled} from './UniversalAIRequest';
import {createSceneHistory,applySceneCommand,replaceSceneInHistory,type SceneHistory} from './universalEdits';
import {migrateAssembly,validateScene,type UniversalScene} from './universalScene';
import {getUniversalLesson,lessonDetail,lessonIdFor,universalLessonIds,tuneUniversalLesson,localizedLessonCaption} from './universalLessons';
import {localParts} from './parts3d';
import {localCatalogForSubject,proceduralSceneForPrompt} from './universalPlanner';
import {scienceLessonIds} from './universalScience';
import {emptyUniversalShelf,encodeUniversalShelf,parseUniversalShelf,saveUniversalProject,removeUniversalProject,importUniversalJson,parseCameraBookmark,type CameraBookmark,type SceneShelf} from './universalShelf';

type ShelfModule={load():Promise<string|null>;save(json:string):Promise<void>;importScene():Promise<string|null>};
type AssetEntry={id:string;bytes:number;meshes?:number;triangles?:number;title?:string};
type AssetModule={pickAsset():Promise<AssetEntry|null>;openCatalogAsset?(id:string):Promise<AssetEntry|null>;listAssets():Promise<AssetEntry[]>;clearAssets():Promise<void>;cancel?():void};
type PipModule={available():Promise<boolean>;open(json:string):Promise<boolean>;stop():Promise<boolean>};
const pip=Platform.OS==='android'?requireOptionalNativeModule<PipModule>('ArrowUniversalPip'):null;
const assets=Platform.OS==='android'?requireOptionalNativeModule<AssetModule>('ArrowUniversalAsset'):null;
type ExportModule={universalNodeBudget?():number;captureUniversalPreview?(json:string):Promise<{bookmark:string;thumbnail:string}|null>;restoreUniversalCamera?(json:string,bookmark:string):Promise<boolean>;exportUniversalScene(json:string,format:'json'|'glb'|'png'):Promise<boolean>};
const shelfModule=Platform.OS==='android'?requireOptionalNativeModule<ShelfModule>('ArrowUniversalShelf'):null;
const drawing=Platform.OS==='android'?requireOptionalNativeModule<ExportModule>('ArrowDrawingBoard'):null;
function deviceBudget(){try{const n=drawing?.universalNodeBudget?.();return n===96||n===256||n===512?n:256;}catch{return 256;}}
function javaHash(s:string){let h=0;for(let i=0;i<s.length;i++)h=(Math.imul(h,31)+s.charCodeAt(i))|0;return h;}
export const universalCanvasAvailable=!!shelfModule&&!!Surface;
const row={flexDirection:'row' as const,flexWrap:'wrap' as const,gap:6,alignItems:'center' as const};
function local(subject:string,language:'en'|'hi'='en'):UniversalScene|null{
  const lesson=getUniversalLesson(subject,{language});
  if(lesson)return lesson;
  const procedural=proceduralSceneForPrompt(subject);if(procedural)return procedural;
  const parts=localParts('show '+subject);
  return parts?migrateAssembly(parts,'localModel',subject):null;
}
function initialRequest(request:string){
  const [mode,subject='']=request.split('|',2);
  return {subject,explain:mode==='explain'||mode==='topic',scene:local(subject),catalog:localCatalogForSubject(subject),ambiguous:mode==='clarify'||mode==='context'};
}

/** One scene owner and one edit history. Native geometry changes only when the
 * validated scene changes; frame/picking/motion stay in the native view. */
export function UniversalCanvas({request,active,close}:{request:string;active:boolean;close():void}){
  const {colors:c}=useArrowTheme();
  const boot=useMemo(()=>initialRequest(request),[request]);
  const [history,setHistory]=useState<SceneHistory|null>(()=>boot.scene?createSceneHistory(boot.scene,deviceBudget()):null);
  const model=history?.scene;
  const modelRef=useRef(model);modelRef.current=model;
  const lastPresented=useRef<SceneHistory|null>(null);
  const [aiRequest,setAIRequest]=useState<string|null>(()=>!boot.scene&&!boot.catalog&&!boot.ambiguous?boot.subject:null);
  const [aiSource,setAISource]=useState<UniversalScene|undefined>();
  const aiOpen=useRef(aiRequest!==null);
  function openAI(text:string,source?:UniversalScene){aiOpen.current=true;setAISource(source);setAIRequest(text);}
  function closeAI(){aiOpen.current=false;setAIRequest(null);setAISource(undefined);}
  const [selected,select]=useState<string>();
  const [focus,setFocus]=useState<string>();
  const [projection,setProjection]=useState<'perspective'|'orthographic'>('perspective');
  const [reset,setReset]=useState(0), [speed,setSpeed]=useState(1);
  const [playing,setPlaying]=useState(false);
  const [canPip,setCanPip]=useState(false);
  const [step,setStep]=useState(0),[teaching,setTeaching]=useState(!!boot.scene&&boot.explain);
  const [language,setLanguage]=useState<'en'|'hi'>('en');
  const [captionOverride,setCaptionOverride]=useState<string>();
  const [reduceMotion,setReduceMotion]=useState(true);
  const [status,setStatus]=useState('loading');
  const [asset,setAsset]=useState<AssetEntry|null>(null),[assetList,setAssetList]=useState<AssetEntry[]>([]);
  const [menu,setMenu]=useState(false),[showParts,setShowParts]=useState(false),[library,setLibrary]=useState(false);
  const [command,setCommand]=useState(''),[notice,setNotice]=useState(boot.ambiguous?'Name the topic, or choose electrical or AI transformer.':'');
  const [shelf,setShelf]=useState<SceneShelf|null>(null),[projectName,setProjectName]=useState(''),[projectId,setProjectId]=useState<string>();
  const [autoSave,setAutoSave]=useState(false),[ioBusy,setIoBusy]=useState(false),[imported,setImported]=useState<UniversalScene|null>(null);
  const narrator=useRef<VoiceControls>(null), mounted=useRef(false), epoch=useRef(0), io=useRef(false), shelfRef=useRef<SceneShelf|null>(null);
  const speechGeneration=useRef(0), voiceReset=useRef(0),[voiceKey,setVoiceKey]=useState(0);
  const activeRef=useRef(active);activeRef.current=active;
  const ioCancel=useRef(0),failedRecovery=useRef('');
  const bootCatalog=useRef(false);
  const [bookmarkIndex,setBookmarkIndex]=useState(0);
  function pause(){
    ++speechGeneration.current;
    narrator.current?.stop();setTeaching(false);setPlaying(false);
  }
  function stop(){
    ++ioCancel.current;assets?.cancel?.();void pip?.stop().catch(()=>{});pause();disableUniversalAI();closeAI();setImported(null);setVoiceKey(++voiceReset.current);
    setNotice('Stopped. Your model is unchanged.');
  }
  const fg=useSketchForeground(active,()=>{
    ++epoch.current;pause();setVoiceKey(++voiceReset.current);
    // An explicit sign-in picker can background the app; its own scoped
    // provider session handles consent/cancellation. Nothing may auto-render on return.
  });
  useIslandActivity(fg.ready&&teaching?'teaching':fg.ready&&playing&&!reduceMotion?'drawing':null,stop);
  useEffect(()=>{
    mounted.current=true;
    const sub=AccessibilityInfo.addEventListener('reduceMotionChanged',setReduceMotion);
    void AccessibilityInfo.isReduceMotionEnabled().then(v=>{if(mounted.current)setReduceMotion(v);}).catch(()=>{});
    return ()=>{mounted.current=false;++epoch.current;++ioCancel.current;++speechGeneration.current;assets?.cancel?.();narrator.current?.stop();sub.remove();};
  },[]);
  useEffect(()=>{if(reduceMotion)setPlaying(false);},[reduceMotion]);
  useEffect(()=>{if(!fg.ready||!pip)return;let live=true;void pip.available().then(ok=>{if(live)setCanPip(ok);}).catch(()=>{});return()=>{live=false;};},[fg.ready]);
  useEffect(()=>{
    if(!fg.ready||!shelfModule||shelfRef.current||io.current)return;
    const token=epoch.current;
    void shelfModule.load().then(raw=>{
      if(mounted.current&&epoch.current===token&&activeRef.current&&!shelfRef.current){
        const data=parseUniversalShelf(raw);shelfRef.current=data;setShelf(data);
      }
    }).catch(()=>{if(mounted.current&&epoch.current===token)setNotice('Saved scenes could not be read. Existing files were left untouched.');});
  },[fg.ready]);
  const stepInfo=model?.steps?.[step];
  const localized=useMemo(()=>model?localizedLessonCaption(model,step,language):undefined,[model,step,language]);
  const caption=captionOverride??localized??stepInfo?.caption;
  const targets=stepInfo?.targets.filter(id=>model?.nodes.some(n=>n.id===id&&n.visible))??[];
  useEffect(()=>{
    if(!fg.ready||!teaching||!caption)return;
    const token=++speechGeneration.current;
    let live=true;
    const voice=narrator.current;
    void Promise.resolve(voice?.narrate?.(caption,language==='hi'?'hi-IN':'en-IN',speed<1?.85:speed>1?1.2:1)).then(ok=>{
      if(!live||!mounted.current||token!==speechGeneration.current||!fg.owns())return;
      if(!ok){setTeaching(false);setNotice('Read the caption, then tap Next. Offline narration is unavailable.');return;}
      setCaptionOverride(undefined);
      if(step+1<(model?.steps?.length??0))setStep(s=>s+1);else {setTeaching(false);setPlaying(false);}
    }).catch(()=>{if(live&&token===speechGeneration.current)setTeaching(false);});
    return ()=>{live=false;++speechGeneration.current;voice?.stop();};
  },[fg.ready,teaching,caption,step,model?.id,language,speed]);
  function loadModel(next:UniversalScene,explain=false,id?:string){
    let checked:UniversalScene;try{checked=validateScene(next,deviceBudget());}catch{setNotice('This model exceeds this device’s safe scene budget. Previous model preserved.');return;}
    pause();closeAI();setImported(null);
    setAsset(null);setHistory(createSceneHistory(checked,deviceBudget()));select(undefined);setFocus(undefined);setReset(x=>x+1);
    setStep(0);setCaptionOverride(undefined);setTeaching(explain&&!!checked.steps?.length);setPlaying(false);
    setProjectId(id);setProjectName(checked.title);setStatus('loading');setNotice('');setBookmarkIndex(0);
  }
  function speakCommand(raw:string){
    if(!fg.owns())return;
    const text=raw.trim();
    const cmd=text.toLowerCase().replace(/[.!?।]+$/u,'').trim();
    if(/^(?:stop|arrow stop|hey arrow stop|cancel|रुको|रोको|बंद करो|ruk jao|band karo)$/u.test(cmd)){stop();return;}
    if(/^(?:save this model|save model|save project|save this|model save karo|मॉडल सेव करो)$/u.test(cmd)){void saveCurrent(false);return;}
    if(/^(?:pause|pause lesson|pause animation|ठहरो|pause karo)$/u.test(cmd)){pause();return;}
    if(/^(?:next(?: step)?|agla step|अगला कदम)$/u.test(cmd)){narrator.current?.stop();setCaptionOverride(undefined);setStep(s=>Math.min((model?.steps?.length??1)-1,s+1));return;}
    if(/^(?:previous(?: step)?|back one step|पिछला कदम)$/u.test(cmd)){narrator.current?.stop();setCaptionOverride(undefined);setStep(s=>Math.max(0,s-1));return;}
    if(/^(?:explain how it works|explain it|start lesson|resume lesson|repeat|replay|samjhao|समझाओ)$/u.test(cmd)){
      if(!model?.steps?.length){setNotice('No teaching steps for this scene.');return;}
      if(cmd==='replay')setStep(0);
      setCaptionOverride(undefined);setTeaching(true);setPlaying(!reduceMotion);return;
    }
    if(/^(?:explain this part(?: in hindi)?|explain selected(?: part)?|is part ko(?: hindi mein)? samjhao|इस हिस्से को समझाओ)$/u.test(cmd)&&model){
      const node=model.nodes.find(n=>n.id===selected);
      if(!node){setNotice('Select a component first.');return;}
      const idx=model.steps?.findIndex(st=>st.targets.includes(node.id))??-1;
      if(idx<0){setNotice('No verified local explanation for this component.');return;}
      setFocus(node.id);setStep(idx);setCaptionOverride(undefined);
      if(cmd.includes('hindi')||cmd.includes('समझाओ'))setLanguage('hi');
      setTeaching(true);setPlaying(!reduceMotion);return;
    }
    if(/^(?:explain in hindi|hindi mein samjhao|हिंदी में समझाओ)$/u.test(cmd)){
      setLanguage('hi');setCaptionOverride(undefined);setTeaching(!!model?.steps?.length);return;
    }
    if(/^(?:explain more simply|give an example|show (?:the )?formula)$/u.test(cmd)&&model){
      const id=lessonIdFor(model.id);
      if(id){
        const detail=lessonDetail(id,step,language,cmd.includes('formula')?'formula':cmd.includes('example')?'example':'simpler');
        if(detail){narrator.current?.stop();setCaptionOverride(detail);setTeaching(true);return;}
      }
      setNotice('No additional local explanation for this step.');return;
    }
    if(/^(?:play|play animation|animate|resume animation|चलाओ)$/u.test(cmd)){if(!reduceMotion)setPlaying(true);else setNotice('Motion is disabled by your accessibility settings.');return;}
    if(/^(?:slow down|thoda slow karo|धीमा करो)$/u.test(cmd)){setSpeed(s=>Math.max(.25,s*.5));return;}
    if(/^(?:speed up|tez karo|तेज करो)$/u.test(cmd)){setSpeed(s=>Math.min(2,s*2));return;}
    if(/^(?:reset view|reset camera)$/u.test(cmd)){setFocus(undefined);setReset(x=>x+1);return;}
    const subject=cmd.replace(/^(?:hey arrow[, ]+)?(?:make|create|show|draw|build|explain) (?:a |an |the )?(?:3d )?/,'').replace(/ in 3d$/,'');
    const requested=/^(?:make|create|build|draw|show|explain) .*3d\b|^(?:make|create) /u.test(cmd);
    const catalog=localCatalogForSubject(requested?subject:cmd);
    if(catalog){void importAsset(catalog);return;}
    const next=local(requested?subject:cmd,language);
    if(next){loadModel(next,cmd.startsWith('explain'));return;}
    if(asset){setNotice('Imported assets support camera interaction and supported clip playback. Return to an editable scene to change components.');return;}
    if(history){
      const adjustment=tuneUniversalLesson(history.scene,text,language);
      if(adjustment.kind==='clarify'){setNotice(adjustment.message);return;}
      if(adjustment.kind==='edited'){
        try{validateScene(adjustment.scene,deviceBudget());}catch{setNotice('That lesson change exceeds this device’s scene budget.');return;}
        pause();setHistory(replaceSceneInHistory(history,adjustment.scene));setCaptionOverride(undefined);setNotice(adjustment.message);return;
      }
      const result=applySceneCommand(history,text,selected);
      if(result.kind!=='unknown'){
        try{validateScene(result.history.scene,deviceBudget());}catch{setNotice('This edit is too large for this device. Nothing changed.');return;}
        setHistory(result.history);select(result.history.selection);if(result.targetId)setFocus(result.targetId);
        setNotice(result.message);return;
      }
    }
    if(requested){pause();openAI(subject);return;}
    setNotice('Try “make it blue”, “focus left engine”, “undo”, or name another 3D model.');
  }
  function updateProjectData(next:SceneShelf){
    if(!shelfModule||!fg.owns()||io.current||!shelfRef.current)return;
    const token=epoch.current;let payload:string;try{payload=encodeUniversalShelf(next);}catch(e){setNotice(e instanceof Error?e.message:'Scene shelf is full.');failedRecovery.current=next.draft?JSON.stringify(next.draft):'';return;}
    io.current=true;setIoBusy(true);
    void shelfModule.save(payload).then(()=>{
      shelfRef.current=next;
      if(mounted.current&&token===epoch.current){setShelf(next);setNotice('Saved on this device.');}
    }).catch(()=>{failedRecovery.current=next.draft?JSON.stringify(next.draft):'';if(mounted.current&&token===epoch.current)setNotice('Could not save. Previous file is unchanged.');})
    .finally(()=>{io.current=false;if(mounted.current)setIoBusy(false);});
  }
  useEffect(()=>{
    if(!autoSave||!model||!shelf||!fg.ready||ioBusy)return;
    const copy={...shelf,draft:model};
    if(failedRecovery.current===JSON.stringify(model)||shelf.draft&&JSON.stringify(shelf.draft)===JSON.stringify(model))return;
    const timer=setTimeout(()=>{if(fg.owns()&&!io.current)updateProjectData(copy);},700);
    return ()=>clearTimeout(timer);
  },[autoSave,model,shelf,fg.ready,ioBusy]);
  async function importScene(){
    if(!shelfModule||!fg.owns()||io.current)return;
    io.current=true;setIoBusy(true);pause();const token=ioCancel.current;
    try{const raw=await shelfModule.importScene();if(raw!==null&&mounted.current&&activeRef.current&&token===ioCancel.current)setImported(importUniversalJson(raw,deviceBudget()));}
    catch{if(mounted.current)setNotice('The selected file is not a valid Arrow scene. Existing model unchanged.');}
    finally{io.current=false;if(mounted.current)setIoBusy(false);}
  }
  async function listAssets(){
    if(!assets||!fg.owns())return;
    try{const items=await assets.listAssets();if(mounted.current&&activeRef.current)setAssetList(items);}
    catch{if(mounted.current)setNotice('Could not read the local asset cache.');}
  }
  async function importAsset(catalog?:'rotation-axes'|'joint-animation'){
    if(!assets||!fg.owns()||io.current)return;
    io.current=true;setIoBusy(true);pause();closeAI();const token=ioCancel.current;
    try{const result=await (catalog&&assets.openCatalogAsset?assets.openCatalogAsset(catalog):assets.pickAsset());if(result&&mounted.current&&activeRef.current&&token===ioCancel.current){setAsset(result);setStatus('preparing');setFocus(undefined);setReset(x=>x+1);}}
    catch{if(mounted.current)setNotice('The selected model is invalid or unsupported. The last model was preserved.');}
    finally{io.current=false;if(mounted.current)setIoBusy(false);}
  }
  useEffect(()=>{
    if(fg.ready&&boot.catalog&&!bootCatalog.current){bootCatalog.current=true;void importAsset(boot.catalog);}
  },[fg.ready,boot.catalog]);
  async function clearAssetCache(){
    if(!assets||!fg.owns()||io.current)return;
    io.current=true;setIoBusy(true);
    try{await assets.clearAssets();if(mounted.current){setAsset(null);setAssetList([]);setNotice('Local imported asset cache cleared.');}}
    catch{if(mounted.current)setNotice('Could not clear imported assets.');}
    finally{io.current=false;if(mounted.current)setIoBusy(false);}
  }
  async function exportScene(format:'json'|'glb'|'png'){
    if(!model||!drawing?.exportUniversalScene||!fg.owns()||io.current)return;
    io.current=true;setIoBusy(true);pause();
    try{const ok=await drawing.exportUniversalScene(JSON.stringify(model),format);
      if(mounted.current)setNotice(ok?format.toUpperCase()+' exported to your selected file.':'Export canceled.');}
    catch{if(mounted.current)setNotice('Export not completed; no verified file was produced.');}
    finally{io.current=false;if(mounted.current)setIoBusy(false);}
  }
  async function saveCurrent(copy:boolean,bookmarkOnly=false){
    if(!model||asset||!shelfRef.current||io.current||!fg.owns()){setNotice('Open a rendered editable scene and wait for the saved library.');return;}
    if(bookmarkOnly&&!projectId){setNotice('Save this project before adding camera bookmarks.');return;}
    const snapshot=model,token=epoch.current,cancel=ioCancel.current,id=copy||!projectId?'project-'+Date.now().toString(36)+'-'+Math.random().toString(36).slice(2,8):projectId;
    const name=projectName||model.title;
    io.current=true;setIoBusy(true);let preview:{thumbnail?:string;bookmarks?:CameraBookmark[]}|undefined;
    try{
      const native=await drawing?.captureUniversalPreview?.(JSON.stringify(snapshot));
      if(native){
        const b=parseCameraBookmark(JSON.parse(native.bookmark));
        const prior=copy?undefined:shelfRef.current?.projects.find(p=>p.id===id);
        const existing=prior&&JSON.stringify(prior.scene)===JSON.stringify(snapshot)?prior.bookmarks??[]:[];
        preview={thumbnail:native.thumbnail,bookmarks:[b,...existing.filter(v=>JSON.stringify(v)!==JSON.stringify(b))].slice(0,3)};
      }
    }catch{/* scene save still possible without a preview */}
    finally{io.current=false;if(mounted.current)setIoBusy(false);}
    if(!mounted.current||!fg.owns()||epoch.current!==token||ioCancel.current!==cancel||modelRef.current!==snapshot||!shelfRef.current)return;
    if(bookmarkOnly&&!preview){setNotice('Wait for the current camera view to be rendered.');return;}
    try{const next=saveUniversalProject(shelfRef.current,snapshot,name,Date.now(),id,preview);updateProjectData(next);setProjectId(id);setBookmarkIndex(0);}
    catch(e){setNotice(e instanceof Error?e.message:'Unable to save.');}
  }
  async function restoreBookmark(bookmark:CameraBookmark){
    if(!model||asset||!fg.owns()||io.current||!drawing?.restoreUniversalCamera)return;
    const snapshot=model,token=epoch.current,cancel=ioCancel.current;
    // Restore on the exact presented stage. JS projection must agree with native.
    pause();setFocus(undefined);
    try{const ok=await drawing.restoreUniversalCamera(JSON.stringify(snapshot),JSON.stringify(bookmark));
      if(mounted.current&&fg.owns()&&epoch.current===token&&ioCancel.current===cancel&&modelRef.current===snapshot){
        if(ok){setProjection(bookmark.projection);setNotice('Camera bookmark restored.');}
        else setNotice('Render this model before restoring its camera.');
      }
    }catch{if(mounted.current)setNotice('Camera bookmark could not be restored.');}
  }
  useUniversalCapabilityBinding(fg.ready&&!asset,{
    owns:()=>fg.owns()&&!asset,
    snapshot:()=>({scene:model,selectedId:selected,step,playing,generationPending:aiRequest!==null,
      presented:model&&lastPresented.current?.scene===model&&(status==='ready'||status==='software')?(status==='ready'?'hardware':'software'):undefined}),
    cancel:stop,
    perform:(req,signal)=>{
      if(signal.aborted||!fg.owns())return {status:'cancelled'};
      if(io.current)return {status:'unavailable',message:'Wait for the current file operation.'};
      if(req.language)setLanguage(req.language);
      switch(req.operation){
        case 'createScene':{
          const subject=req.subject??req.instruction??'';
          const catalog=localCatalogForSubject(subject);if(catalog){void importAsset(catalog);return {status:'accepted',viewOnly:true};}
          const scene=local(subject,req.language??language);
          if(scene){loadModel(scene);return {status:'accepted'};}
          pause();openAI(subject);return {status:'needsConsent',message:'Review optional model generation in the viewer.'};
        }
        case 'editScene':{
          if(!history||!req.instruction)return {status:'needsClarification'};
          const result=applySceneCommand(history,req.instruction,req.targetObjectId??selected);
          if(result.kind==='unknown'||result.kind==='clarify')return {status:'needsClarification',message:result.message};
          setHistory(result.history);select(result.history.selection);if(result.targetId)setFocus(result.targetId);
          return {status:'accepted',viewOnly:result.kind==='focus'};
        }
        case 'focusComponent':select(req.targetObjectId);setFocus(req.targetObjectId);return {status:'accepted'};
        case 'animateComponent':{
          if(!model?.nodes.find(n=>n.id===req.targetObjectId)?.spin)return {status:'unavailable',message:'This component has no existing animation.'};
          if(reduceMotion)return {status:'unavailable',message:'Motion is disabled.'};
          select(req.targetObjectId);setFocus(req.targetObjectId);setPlaying(true);return {status:'accepted'};
        }
        case 'explainScene':{
          if(!model?.steps?.length)return {status:'unavailable',message:'No lesson for this scene.'};
          if(req.targetObjectId){
            const idx=model.steps.findIndex(st=>st.targets.includes(req.targetObjectId!));
            if(idx<0)return {status:'unavailable',message:'No verified local explanation for this component.'};
            setStep(idx);select(req.targetObjectId);setFocus(req.targetObjectId);
          }
          setCaptionOverride(undefined);setTeaching(true);setPlaying(!reduceMotion);return {status:'accepted'};
        }
        case 'pauseScene':pause();return {status:'accepted'};
        case 'resumeScene':if(reduceMotion)return {status:'unavailable',message:'Motion is disabled.'};setPlaying(true);return {status:'accepted'};
        case 'exportScene':if(!req.format||!drawing?.exportUniversalScene)return {status:'unavailable'};void exportScene(req.format);return {status:'accepted',message:'Choose a destination in Android Files.'};
        case 'closeScene':stop();close();return {status:'accepted'};
        default:return {status:'unavailable'};
      }
    }
  });
  const selectedNode=model?.nodes.find(n=>n.id===selected);
  const sceneJson=useMemo(()=>model?JSON.stringify(model):'',[model]);
  const nativeState=useMemo(()=>JSON.stringify({playing:playing&&fg.ready&&!reduceMotion,projection,reducedMotion:reduceMotion,
    ...(teaching&&targets.length?{focus:targets[0]}:focus?{focus}:{}),highlight:teaching?targets:selected?[selected]:[],reset,speed}),
    [playing,fg.ready,reduceMotion,projection,teaching,targets.join(','),focus,selected,reset,speed]);
  const showcaseLabels=useMemo(()=>[...universalLessonIds,...scienceLessonIds].map(id=>({id,title:getUniversalLesson(id)?.title??id})),[]);
  const statusText=status==='ready'?'Hardware 3D':status==='software'?'Software 3D fallback':status==='invalid'?'Scene rejected':status==='unavailable'?'3D renderer unavailable':'Preparing 3D…';
  // While the AI panel is in progress, keep the previous native scene and edit history.
  return <View testID="universal-3d-canvas" style={{gap:10}}>
    <View style={{flexDirection:'row',alignItems:'center',justifyContent:'space-between',gap:8}}>
      <Text accessibilityRole="header" style={{fontSize:22,fontWeight:'800',color:c.text,flex:1}}>{asset?(asset.title??'Imported 3D asset'):model?.title??'Interactive 3D'}</Text>
      <TeachButton label="More" selected={menu} onPress={()=>setMenu(x=>!x)}/>
      <TeachButton label="Close 3D" onPress={()=>{stop();close();}}/>
    </View>
    {(model||asset)&&Surface&&<View style={{aspectRatio:1.05,width:'100%',overflow:'hidden',borderRadius:18,backgroundColor:'#101827'}}>
      <Surface testID="universal-3d-surface" style={{width:'100%',height:'100%'}} key={asset?'asset-'+asset.id:'scene'} {...(asset?{universalAsset:asset.id}:{universalScene:sceneJson})} universalState={nativeState}
        onUniversalPick={event=>{const {id,revision}=event.nativeEvent;if(typeof revision==='number'&&revision!==javaHash(sceneJson))return;if(!asset&&fg.owns()&&model?.nodes.some(n=>n.id===id)){select(id);setFocus(id);}}}
        onUniversalStatus={event=>{
          if(!mounted.current)return;
          const {status:state,revision}=event.nativeEvent;
          if(typeof revision==='number'&&revision!==javaHash(asset?'asset:'+asset.id:sceneJson))return;
          setStatus(state);
          if(!asset&&history&&(state==='ready'||state==='software'))lastPresented.current=history;
          if((state==='invalid'||state==='busy'||state==='unavailable')&&!asset&&lastPresented.current&&lastPresented.current.scene!==history?.scene){
            setHistory(lastPresented.current);select(lastPresented.current.selection);setFocus(undefined);
            pause();setNotice('The renderer could not prepare that change. Previous scene restored.');
          }
        }}/>
    </View>}
    {request.startsWith('topic|')&&<Text style={{color:c.muted,fontSize:12}}>Topic-based explanation from the visible video title; not the current video frame.</Text>}
    {(!!model||!!asset)&&<Text accessibilityLiveRegion="polite" style={{fontSize:12,color:c.muted}}>{statusText}{selectedNode?' · '+selectedNode.name:''}</Text>}
    {asset&&<View style={row}><Text style={{color:c.muted}}>Local asset · {Math.round(asset.bytes/1024)} KiB. Orbit, pan and zoom.</Text><TeachButton label={playing?'Pause clip':'Play supported clip'} onPress={()=>playing?setPlaying(false):speakCommand('play')}/><TeachButton label="Stop" onPress={stop}/><TeachButton label="Return to editable scene"  onPress={()=>{pause();setAsset(null);setReset(x=>x+1);}}/></View>}
    {!asset&&!!caption&&<Text style={{color:c.text,fontSize:17,lineHeight:26}}>{step+1} / {model?.steps?.length} · {caption}</Text>}
    {!asset&&model&&<View style={row}>
      {model.steps?.length?<TeachButton primary label={teaching?'Pause explanation':'Explain'} onPress={()=>teaching?pause():speakCommand('start lesson')}/>:null}
      {model.steps?.length&&step>0?<TeachButton label="Previous" onPress={()=>speakCommand('previous')}/>:null}
      {model.steps?.length&&step<model.steps.length-1?<TeachButton label="Next" onPress={()=>speakCommand('next')}/>:null}
      <TeachButton label={playing?'Pause motion':'Animate'} onPress={()=>playing?setPlaying(false):speakCommand('play')}/>
      <TeachButton label="Stop" onPress={stop}/>
    </View>}
    {aiRequest!==null&&<UniversalAIRequest key={aiRequest} active={active&&fg.ready} initial={aiRequest} source={aiSource} selectedId={aiSource?selected:undefined} budget={deviceBudget()} accept={scene=>{
      if(!mounted.current||!fg.owns()||!aiOpen.current)return;
      if(aiSource&&history?.scene===aiSource){
        let checked:UniversalScene;try{checked=validateScene(scene,deviceBudget());}catch{setNotice('AI edit exceeds device limits. Previous model preserved.');return;}pause();closeAI();
        setHistory(replaceSceneInHistory(history,{...checked,id:history.scene.id}));
        select(undefined);setFocus(undefined);setNotice('AI edit applied. Undo restores the previous scene.');
      }else if(aiSource){closeAI();setNotice('The source scene changed. Stale AI edit refused.');}else loadModel(scene);
    }} close={closeAI}/>}
    {!model&&aiRequest===null&&<View style={row}>
      <TeachButton primary label="Electrical transformer" onPress={()=>{const s=local('power');if(s)loadModel(s,true);}}/>
      <TeachButton label="AI transformer" onPress={()=>{const s=local('attention');if(s)loadModel(s,true);}}/>
      <TeachButton label="Other model" onPress={()=>openAI('')}/>
    </View>}
    <AssistantVoice ref={narrator} active={fg.ready&&aiRequest===null} hidden dictationOnly reply="" onTranscript={()=>{}}/>
    {aiRequest===null&&<SceneVoiceSession key={voiceKey} active={fg.ready&&!ioBusy} busy={teaching} beforeListen={async()=>{pause();await narrator.current?.stopAndWait?.();}} onCommand={speakCommand} onStop={stop}/>}
    <View style={row}>
      <TextInput accessibilityLabel="3D command" placeholder="Edit or ask for another model" placeholderTextColor={c.muted}
        maxLength={180} value={command} onChangeText={setCommand} onSubmitEditing={()=>{speakCommand(command);setCommand('');}}
        style={{flex:1,minWidth:120,minHeight:44,color:c.text,borderWidth:1,borderColor:c.border,borderRadius:12,padding:10}}/>
      <TeachButton label="Apply" disabled={!command.trim()} onPress={()=>{speakCommand(command);setCommand('');}}/>
    </View>
    {!!notice&&<Text accessibilityLiveRegion="polite" style={{color:c.muted}}>{notice}</Text>}
    {menu&&<View style={{gap:9,padding:10,borderColor:c.border,borderWidth:1,borderRadius:12}}>
      <View style={row}>
        <TeachButton label={projection==='perspective'?'Orthographic':'Perspective'} onPress={()=>setProjection(p=>p==='perspective'?'orthographic':'perspective')}/>
        <TeachButton label="Reset camera" onPress={()=>speakCommand('reset view')}/>
        <TeachButton label="Undo" disabled={!history?.past.length} onPress={()=>speakCommand('undo')}/>
        <TeachButton label="Redo" disabled={!history?.future.length} onPress={()=>speakCommand('redo')}/>
        {canPip&&model&&!asset&&<TeachButton label="Prepare floating model" onPress={()=>{
          if(!fg.owns())return;
          Alert.alert('Prepare Android floating model?', 'Stage this model for 45 seconds. Return to a public YouTube video, hold Buddy and choose Float 3D, then tap Float over video in Arrow. Android picture-in-picture is user-controlled; no screen recording or microphone is started.',[{text:'Cancel',style:'cancel'},{text:'Prepare',onPress:()=>{if(!fg.owns())return;pause();void pip?.open(JSON.stringify(model)).then(ok=>setNotice(ok?'Within 45 seconds, return to your YouTube video, hold Buddy, tap Float 3D, then Float over video in Arrow.':'Floating viewer preparation failed.')).catch(()=>setNotice('Floating viewer is unavailable on this device.'));}}]);
        }}/> }
        {model&&!asset&&<InteractiveFloatButton model={model} active={fg.ready} owns={fg.owns} pause={pause} notice={setNotice}/>}
        <TeachButton label="Generate new model" onPress={()=>{pause();openAI('');}}/>
        {model&&<TeachButton label="Edit with AI" onPress={()=>{pause();openAI('',model);}}/>}
        {universalAIEnabled()&&<TeachButton label="Turn automatic AI off" onPress={()=>{disableUniversalAI();setNotice('Automatic AI generation off.');}}/>}
        <TeachButton label="Parts" selected={showParts} onPress={()=>setShowParts(x=>!x)}/>
        <TeachButton label="Saved scenes" selected={library} onPress={()=>{setLibrary(x=>!x);void listAssets();}}/>
      </View>
      <View style={row}>
        {showcaseLabels.map(({id,title})=><TeachButton key={id} label={title} onPress={()=>{const s=local(id,language);if(s)loadModel(s);}}/>)}
      </View>
      {showParts&&model&&<View style={row}>{model.nodes.map(node=><TeachButton key={node.id} label={node.name} selected={selected===node.id}
        onPress={()=>{select(node.id);setFocus(node.id);}}/>)}</View>}
      {library&&<View style={{gap:8}}>
        {model&&<View style={row}>
          <TextInput accessibilityLabel="Project name" value={projectName} maxLength={80} placeholder="Project name" placeholderTextColor={c.muted} onChangeText={setProjectName}
            style={{flex:1,minWidth:100,padding:10,color:c.text,borderWidth:1,borderColor:c.border,borderRadius:10}}/>
          <TeachButton label="Save project" disabled={!shelf||ioBusy} onPress={()=>void saveCurrent(false)}/>
          <TeachButton label="Save copy" disabled={!shelf||ioBusy} onPress={()=>void saveCurrent(true)}/>
          <TeachButton label="Add camera bookmark" disabled={!projectId||ioBusy||!drawing?.captureUniversalPreview} onPress={()=>void saveCurrent(false,true)}/>
          {shelf?.projects.find(p=>p.id===projectId&&JSON.stringify(p.scene)===JSON.stringify(model))?.bookmarks?.map((b,i)=>
            <TeachButton key={i} label={'Camera '+(i+1)} selected={bookmarkIndex===i} onPress={()=>{setBookmarkIndex(i);void restoreBookmark(b);}}/>)}
        </View>}
        <View style={row}>
          <TeachButton label={autoSave?'Recovery on':'Enable local recovery'} selected={autoSave} disabled={!shelf} onPress={()=>{failedRecovery.current='';setAutoSave(x=>!x);}}/>
          {shelf?.draft&&<><TeachButton label="Restore recovery" onPress={()=>loadModel(shelf.draft!)}/>
            <TeachButton label="Delete recovery" onPress={()=>Alert.alert('Delete recovery copy?','Named projects are kept.',[{text:'Cancel',style:'cancel'},{text:'Delete',style:'destructive',onPress:()=>{setAutoSave(false);updateProjectData({...shelf,draft:null});}}])}/></>}
          {assets?.openCatalogAsset&&<TeachButton label="Explore rotation axes" disabled={ioBusy} onPress={()=>void importAsset('rotation-axes')}/>}
          {assets?.openCatalogAsset&&<TeachButton label="Explore joint animation" disabled={ioBusy} onPress={()=>void importAsset('joint-animation')}/>}
          {assets&&<TeachButton label="Import GLB / glTF"  disabled={ioBusy} onPress={()=>void importAsset()}/>}
          {assets&&<TeachButton label="Clear imported assets" disabled={ioBusy} onPress={()=>Alert.alert('Clear imported asset cache?','Your original files and saved scenes remain.',[{text:'Cancel',style:'cancel'},{text:'Clear',style:'destructive',onPress:()=>void clearAssetCache()}])}/>}
          <TeachButton label="Import scene JSON" disabled={ioBusy} onPress={()=>void importScene()}/>
          {model&&(['json','glb','png'] as const).map(f=><TeachButton key={f} label={'Export '+f.toUpperCase()} disabled={ioBusy||!drawing?.exportUniversalScene} onPress={()=>void exportScene(f)}/>)}
        </View>
        {assetList.map(a=><View key={a.id} style={row}><Text style={{color:c.muted,flex:1}}>Cached model · {Math.round(a.bytes/1024)} KiB</Text><TeachButton label="Open cached asset" onPress={()=>{pause();closeAI();setAsset(a);setStatus('preparing');setReset(x=>x+1);}}/></View>)}
        {imported&&<View style={row}><Text style={{color:c.text}}>Open {imported.title}? Your named projects stay saved.</Text><TeachButton label="Open imported scene" onPress={()=>{if(fg.owns())loadModel(imported);}}/><TeachButton label="Cancel import" onPress={()=>setImported(null)}/></View>}
        {shelf?.projects.map(p=><View key={p.id} style={row}>
          {p.thumbnail&&<Image accessibilityLabel={'Saved preview of '+p.name} source={{uri:'data:image/jpeg;base64,'+p.thumbnail}} style={{width:54,height:54,borderRadius:8}}/>}
          <Text style={{flex:1,color:c.text}}>{p.name}</Text>
          <TeachButton label="Open" onPress={()=>{loadModel(p.scene,false,p.id);setProjectName(p.name);}}/>
          <TeachButton label="Delete" disabled={ioBusy} onPress={()=>Alert.alert('Delete '+p.name+'?','This removes the saved copy only.',[{text:'Cancel',style:'cancel'},
            {text:'Delete',style:'destructive',onPress:()=>{if(fg.owns()&&shelfRef.current){updateProjectData(removeUniversalProject(shelfRef.current,p.id));if(projectId===p.id)setProjectId(undefined);}}}])}/>
        </View>)}
      </View>}
    </View>}
  </View>;
}
