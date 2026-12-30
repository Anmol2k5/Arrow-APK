import {useEffect,useMemo,useRef,useState} from 'react';
import {AccessibilityInfo,Alert,Dimensions,Image,Platform,Text,TextInput,View} from 'react-native';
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
import {createSceneHistory,applySceneCommand,applySceneEdit,answerSceneChoice,replaceSceneInHistory,type SceneChoice,type SceneEdit,type EditResult,type SceneHistory} from './universalEdits';
import {answerTeachingQuestion} from './universalTeachingQuestions';
import {projectOpenIntent,findSavedProject,type ProjectOpen} from './universalProjectIntent';
import {solidMeasure} from './universalSolidLesson';
import {captionTokenRange} from './universalNarrationCore';
import {useUniversalNarration} from './useUniversalNarration';
import {migrateAssembly,validateScene,type UniversalScene} from './universalScene';
import {getUniversalLesson,lessonDetail,lessonIdFor,universalLessonIds,tuneUniversalLesson,localizedLessonCaption} from './universalLessons';
import {localParts} from './parts3d';
import {localCatalogForSubject,proceduralSceneForPrompt} from './universalPlanner';
import {scienceLessonIds} from './universalScience';
import {sceneCameraCommand,type SceneCameraAction} from './universalCameraCommands';
import {captureEditRecovery,restoreEditRecovery} from './universalEditRecovery';
import {encodeUniversalShelf,readUniversalLibrary,saveUniversalProject,renameUniversalProject,duplicateUniversalProject,removeUniversalProject,importUniversalJson,parseCameraBookmark,type CameraBookmark,type SceneEditorState,type SceneShelf} from './universalShelf';

type ShelfModule={load():Promise<string|null>;loadRecovery?():Promise<string|null>;save(json:string):Promise<void>;importScene():Promise<string|null>};
type AssetEntry={id:string;bytes:number;meshes?:number;triangles?:number;title?:string};
type AssetModule={pickAsset():Promise<AssetEntry|null>;openCatalogAsset?(id:string):Promise<AssetEntry|null>;listAssets():Promise<AssetEntry[]>;clearAssets():Promise<void>;cancel?():void};
type PipModule={available():Promise<boolean>;open(json:string):Promise<boolean>;stop():Promise<boolean>};
const pip=Platform.OS==='android'?requireOptionalNativeModule<PipModule>('ArrowUniversalPip'):null;
const assets=Platform.OS==='android'?requireOptionalNativeModule<AssetModule>('ArrowUniversalAsset'):null;
type ExportModule={universalNodeBudget?():number;captureUniversalPreview?(json:string):Promise<{bookmark:string;thumbnail:string}|null>;restoreUniversalCamera?(json:string,bookmark:string):Promise<boolean>;moveUniversalCamera?(scene:string,move:SceneCameraAction):Promise<boolean>;exportUniversalScene(json:string,format:'json'|'glb'|'png'):Promise<boolean>;shareUniversalScene?(json:string,format:'json'|'glb'|'png'):Promise<boolean>};
const shelfModule=Platform.OS==='android'?requireOptionalNativeModule<ShelfModule>('ArrowUniversalShelf'):null;
const drawing=Platform.OS==='android'?requireOptionalNativeModule<ExportModule>('ArrowDrawingBoard'):null;
export function universalDeviceBudget(){try{const n=drawing?.universalNodeBudget?.();return n===96||n===256||n===512?n:256;}catch{return 256;}}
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
  if(mode==='library')return {subject,explain:false,scene:null,catalog:null,ambiguous:true};
  return {subject,explain:mode==='explain'||mode==='topic',scene:local(subject),catalog:localCatalogForSubject(subject),ambiguous:mode==='clarify'||mode==='context'};
}

/** One scene owner and one edit history. Native geometry changes only when the
 * validated scene changes; frame/picking/motion stay in the native view. */
export function UniversalCanvas({request,active,close,localScene}:{request:string;active:boolean;close():void;localScene?:UniversalScene}){
  const {colors:c}=useArrowTheme();
  const boot=useMemo(()=>localScene?{subject:'',explain:false,scene:validateScene(localScene,universalDeviceBudget()),catalog:null,ambiguous:false}:initialRequest(request),[request,localScene]);
  const [history,setHistory]=useState<SceneHistory|null>(()=>boot.scene?createSceneHistory(boot.scene,universalDeviceBudget()):null);
  const model=history?.scene;
  const modelRef=useRef(model);modelRef.current=model;
  const liveHistory=useRef(history);liveHistory.current=history;
  const lastPresented=useRef<SceneHistory|null>(null);
  const [aiRequest,setAIRequest]=useState<string|null>(()=>!boot.scene&&!boot.catalog&&!boot.ambiguous?boot.subject:null);
  const [aiSource,setAISource]=useState<UniversalScene|undefined>();
  const aiOpen=useRef(aiRequest!==null);
  function openAI(text:string,source?:UniversalScene){aiOpen.current=true;setAISource(source);setAIRequest(text);}
  function closeAI(){aiOpen.current=false;setAIRequest(null);setAISource(undefined);}
  const [selected,select]=useState<string>();
  const [partChoice,setPartChoice]=useState<{choice:SceneChoice;until:number}|null>(null);
  useEffect(()=>{if(!partChoice)return;const t=setTimeout(()=>setPartChoice(v=>v===partChoice?null:v),Math.max(0,partChoice.until-Date.now()));return()=>clearTimeout(t);},[partChoice]);
  const [inspectIds,setInspectIds]=useState<string[]>([]),[groupName,setGroupName]=useState(''),[shelfLoad,setShelfLoad]=useState(0),[shelfError,setShelfError]=useState(false);
  const [spokenStep,setSpokenStep]=useState(-1),[speechTurn,setSpeechTurn]=useState(0),[oneStep,setOneStep]=useState(false);
  const [spokenTokens,setSpokenTokens]=useState<{caption:string;range:[number,number]}|null>(null);
  const narration=useUniversalNarration();
  function selectPart(id:string){if(!history)return;const result=applySceneEdit(history,{type:'select',id});setHistory(result.history);select(result.history.selection);setFocus(result.targetId);setInspectIds([id]);}
  function applyResult(result:EditResult){setPartChoice(result.choice?{choice:result.choice,until:Date.now()+30000}:null);setHistory(result.history);select(result.history.selection);if(result.targetId)setFocus(result.targetId);setNotice(result.message);}
  function editPart(action:SceneEdit){if(!history||!fg.owns())return;applyResult(applySceneEdit(history,action));}
  const [focus,setFocus]=useState<string>();
  const [projection,setProjection]=useState<'perspective'|'orthographic'>('perspective');
  const [reset,setReset]=useState(0), [speed,setSpeed]=useState(1);
  // A load is a new document owner, even when its JSON is byte-identical to the
  // open scene. Native setScene() deliberately deduplicates identical strings.
  const owner=useRef(0),[documentOwner,setDocumentOwner]=useState(0);
  const [playing,setPlaying]=useState(false);
  const [canPip,setCanPip]=useState(false);
  const [step,setStep]=useState(0),[teaching,setTeaching]=useState(!!boot.scene&&boot.explain);
  const [language,setLanguage]=useState<'en'|'hi'>('en');
  const [captionOverride,setCaptionOverride]=useState<string>();
  const [answerFocus,setAnswerFocus]=useState<{scene:UniversalScene;caption:string;targets?:string[]}|null>(null);
  const [reduceMotion,setReduceMotion]=useState(true);
  const [status,setStatus]=useState('loading'),[presentedRevision,setPresentedRevision]=useState<number>(),[presentedStamp,setPresentedStamp]=useState(-1);
  const pendingBookmark=useRef<{scene:UniversalScene;bookmark:CameraBookmark}|null>(null);
  const [asset,setAsset]=useState<AssetEntry|null>(null),[assetList,setAssetList]=useState<AssetEntry[]>([]);
  const liveAsset=useRef(asset);liveAsset.current=asset;
  const stage=useRef({model,asset,documentOwner,stamp:0});
  if(stage.current.model!==model||stage.current.asset!==asset||stage.current.documentOwner!==documentOwner)
    stage.current={model,asset,documentOwner,stamp:stage.current.stamp+1};
  const stamp=stage.current.stamp;
  const [largeCanvas,setLargeCanvas]=useState(false),[renameId,setRenameId]=useState<string>(),[renameName,setRenameName]=useState('');
  const [menu,setMenu]=useState(false),[showParts,setShowParts]=useState(false),[library,setLibrary]=useState(false);
  const [command,setCommand]=useState(''),[notice,setNotice]=useState(request.startsWith('library|')?'Opening local saved projects.':boot.ambiguous?'Name the topic, or choose electrical or AI transformer.':'');
  const [shelf,setShelf]=useState<SceneShelf|null>(null),[projectName,setProjectName]=useState(''),[projectId,setProjectId]=useState<string>();
  const [autoSave,setAutoSave]=useState(false),[ioBusy,setIoBusy]=useState(false),[imported,setImported]=useState<UniversalScene|null>(null);
  const narrator=useRef<VoiceControls>(null), mounted=useRef(false), epoch=useRef(0), io=useRef(false), shelfRef=useRef<SceneShelf|null>(null);
  const speechGeneration=useRef(0), voiceReset=useRef(0),[voiceKey,setVoiceKey]=useState(0);
  const activeRef=useRef(active);activeRef.current=active;
  const ioCancel=useRef(0),failedRecovery=useRef('');
  const bootCatalog=useRef(false),bootLibrary=useRef(request.startsWith('library|')?request.slice(8):null);
  const [bookmarkIndex,setBookmarkIndex]=useState(0);
  function pause(){
    ++speechGeneration.current;
    narration.stop();narrator.current?.stop();setSpokenTokens(null);setSpokenStep(-1);setTeaching(false);setPlaying(false);
  }
  function stop(){
    ++epoch.current;setPartChoice(null);
    bootLibrary.current=null;++ioCancel.current;assets?.cancel?.();void pip?.stop().catch(()=>{});pause();disableUniversalAI();closeAI();setImported(null);setVoiceKey(++voiceReset.current);
    setNotice('Stopped pending work. Completed model edits are kept.');
  }
  const fg=useSketchForeground(active,()=>{
    bootLibrary.current=null;++epoch.current;setPartChoice(null);pause();setVoiceKey(++voiceReset.current);
    // An explicit sign-in picker can background the app; its own scoped
    // provider session handles consent/cancellation. Nothing may auto-render on return.
  });
  useIslandActivity(fg.ready&&teaching?'teaching':fg.ready&&playing&&!reduceMotion?'drawing':null,stop,undefined,undefined,active);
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
    setShelfError(false);
    void readUniversalLibrary(shelfModule).then(({shelf:data,recovered})=>{
      if(mounted.current&&epoch.current===token&&activeRef.current&&!shelfRef.current){
        shelfRef.current=data;setShelf(data);if(recovered)setNotice('Recovered the saved library. Save to repair the primary copy.');
      }
    }).catch(()=>{if(mounted.current&&epoch.current===token){setShelfError(true);setNotice('Saved scenes could not be read. Existing files were left untouched.');}});
  },[fg.ready,shelfLoad]);
  const stepInfo=model?.steps?.[step];
  const localized=useMemo(()=>model?localizedLessonCaption(model,step,language):undefined,[model,step,language]);
  const staleAnswer=!!answerFocus&&answerFocus.caption===captionOverride&&answerFocus.scene!==model;
  const caption=staleAnswer?undefined:captionOverride??localized??stepInfo?.caption;
  useEffect(()=>{if(staleAnswer){pause();setCaptionOverride(undefined);setAnswerFocus(null);}},[staleAnswer]);
  const targets=(captionOverride&&answerFocus?.caption===captionOverride?answerFocus.targets??stepInfo?.targets??[]:stepInfo?.targets??[]).filter(id=>model?.nodes.some(n=>n.id===id&&n.visible));
  useEffect(()=>{
    if(!fg.ready||!teaching||!caption)return;
    const token=++speechGeneration.current;
    let live=true;
    setPlaying(false);setSpokenTokens(null);setSpokenStep(-1);
    void narration.narrate(caption,language==='hi'?'hi-IN':'en-IN',speed<1?.85:speed>1?1.2:1,()=>{
      if(!live||!mounted.current||token!==speechGeneration.current||!fg.owns())return;
      setSpokenStep(step);setPlaying(!reduceMotion);
    },(start,end)=>{
      if(!live||!mounted.current||token!==speechGeneration.current||!fg.owns())return;
      const range=captionTokenRange(caption,start,end);
      if(range)setSpokenTokens(old=>old?.caption===caption&&old.range[0]===range[0]&&old.range[1]===range[1]?old:{caption,range});
    }).then(result=>{
      if(!live||!mounted.current||token!==speechGeneration.current||!fg.owns())return;
      setSpokenStep(-1);setSpokenTokens(null);setPlaying(false);
      if(result!=='done'){setTeaching(false);if(result==='unavailable')setNotice('Read the caption, then tap Next. Offline narration is unavailable.');return;}
      setCaptionOverride(undefined);
      if(!oneStep&&step+1<(model?.steps?.length??0))setStep(s=>s+1);else setTeaching(false);
    }).catch(()=>{if(live&&token===speechGeneration.current){setTeaching(false);setPlaying(false);setSpokenStep(-1);}});
    return ()=>{live=false;++speechGeneration.current;narration.stop();};
  },[fg.ready,teaching,caption,step,model?.id,language,speed,reduceMotion,speechTurn,oneStep]);
  function loadModel(next:UniversalScene,explain=false,id?:string,editor?:SceneEditorState,bookmark?:CameraBookmark,focusOverride?:{id:string|null}){
    let checked:UniversalScene;try{checked=validateScene(next,universalDeviceBudget());}catch{setNotice('This model exceeds this device’s safe scene budget. Previous model preserved.');return false;}
    pause();closeAI();setImported(null);
    setDocumentOwner(++owner.current);lastPresented.current=null;setPartChoice(null);
    pendingBookmark.current=bookmark?{scene:checked,bookmark}:null;setPresentedRevision(undefined);
    const base=createSceneHistory(checked,universalDeviceBudget());let restored=restoreEditRecovery(editor?.selectedId?applySceneEdit(base,{type:'select',id:editor.selectedId}).history:base,editor?.recovery);
    if(focusOverride)restored=focusOverride.id?applySceneEdit(restored,{type:'select',id:focusOverride.id}).history:{...restored,selection:undefined,activeIds:undefined};
    setAsset(null);setHistory(restored);select(restored.selection);setInspectIds(restored.activeIds??(restored.selection?[restored.selection]:[]));setFocus(restored.selection);setReset(x=>x+1);
    setStep(editor?.step??0);setSpeed(editor?.speed??1);setProjection(editor?.projection??'perspective');setCaptionOverride(undefined);setTeaching(explain&&!!checked.steps?.length);setPlaying(false);
    setOneStep(false);setProjectId(id);setProjectName(checked.title);setStatus('loading');setNotice('');setBookmarkIndex(0);return true;
  }
  function openSpokenProject(intent:ProjectOpen){
    if(!fg.owns()||io.current||!shelfRef.current){setNotice('Wait for the local saved library, then repeat the request.');return;}
    // A voice command must not silently replace an unsaved edited document.
    const stored=shelfRef.current.projects.find(p=>p.id===projectId);
    if(history&&((stored&&JSON.stringify(stored.scene)!==JSON.stringify(history.scene))||(!stored&&history.scene!==history.original&&JSON.stringify(history.scene)!==JSON.stringify(history.original)))){
      setMenu(true);setLibrary(true);setNotice('This model has unsaved edits. Save it or explicitly open another model from Saved scenes.');return;
    }
    const match=findSavedProject(shelfRef.current,intent,projectId);
    if(match.status!=='match'){setMenu(true);setLibrary(true);setNotice(match.status==='ambiguous'?'Multiple saved projects match. Choose one in Saved scenes.':'No matching saved project on this device.');return;}
    const p=match.project;
    const newFocus=match.partId||match.unresolved?{id:match.partId??null}:undefined;
    // Persisted recovery can carry a multi-selection belonging to the old editor.
    // Restore its geometry, but only the explicitly resolved part is highlighted.
    if(!loadModel(p.scene,false,p.id,p.editor,newFocus?undefined:p.bookmarks?.[0],newFocus))return;
    setProjectName(p.name);
    if(match.unresolved){setShowParts(true);setMenu(true);setNotice('Opened the saved project. The requested part was missing, hidden or ambiguous. Choose a visible component.');}
    else setNotice(match.partId?'Opened the saved project and selected its matching component.':'Opened the saved project on this device.');
  }
  useEffect(()=>{if(!fg.ready||!shelf||bootLibrary.current===null)return;
    const raw=bootLibrary.current;bootLibrary.current=null;const intent=projectOpenIntent(raw);
    if(intent)openSpokenProject(intent);else{setMenu(true);setLibrary(true);setNotice('Choose a saved project on this device.');}
  },[fg.ready,shelf]);
  function speakCommand(raw:string){
    if(!fg.owns())return;
    const text=raw.trim();
    const cmd=text.toLowerCase().replace(/[.!?।]+$/u,'').trim();
    if(/^(?:stop|arrow stop|hey arrow stop|cancel|रुको|रोको|बंद करो|ruk jao|band karo)$/u.test(cmd)){stop();return;}
    const opening=projectOpenIntent(text);if(opening){setPartChoice(null);openSpokenProject(opening);return;}
    if(partChoice&&history){const answer=Date.now()<partChoice.until&&answerSceneChoice(history,partChoice.choice,text,selected);setPartChoice(null);if(answer){applyResult(answer);return;}}
    if(/^(?:save this model|save model|save project|save this|save it|ise save karo|इसे सेव करो|model save karo|मॉडल सेव करो)$/u.test(cmd)){void saveCurrent(false);return;}
    if(/^(?:pause|pause lesson|pause animation|ठहरो|pause karo)$/u.test(cmd)){pause();return;}
    if(/^(?:next(?: step)?|agla step|अगला कदम)$/u.test(cmd)){narration.stop();narrator.current?.stop();setPlaying(false);setSpokenStep(-1);setCaptionOverride(undefined);setStep(s=>Math.min((model?.steps?.length??1)-1,s+1));return;}
    if(/^(?:previous(?: step)?|back one step|पिछला कदम)$/u.test(cmd)){narration.stop();narrator.current?.stop();setPlaying(false);setSpokenStep(-1);setCaptionOverride(undefined);setStep(s=>Math.max(0,s-1));return;}
    if(/^(?:repeat(?: (?:this|the current) step)?|repeat (?:the )?previous step|pichla step dobara(?: batao)?|yeh step dobara|पिछला कदम दोहराओ|यह कदम दोहराओ)$/u.test(cmd)){
      if(!model?.steps?.length){setNotice('No teaching steps for this scene.');return;}
      // Invalidate a possibly late callback now; React effect cleanup alone
      // leaves a short window in which the old speech could advance the step.
      ++speechGeneration.current;narration.stop();setSpokenTokens(null);setPlaying(false);setSpokenStep(-1);
      if(/previous|pichla|पिछला/u.test(cmd))setStep(s=>Math.max(0,s-1));
      setCaptionOverride(undefined);setOneStep(true);setTeaching(true);setSpeechTurn(x=>x+1);return;
    }
    if(/^(?:explain how it works|explain it|start lesson|resume lesson|replay|samjhao|समझाओ)$/u.test(cmd)){
      if(!model?.steps?.length){setNotice('No teaching steps for this scene.');return;}
      if(cmd==='replay'){++speechGeneration.current;narration.stop();setStep(0);setSpeechTurn(x=>x+1);}
      setOneStep(false);setCaptionOverride(undefined);setTeaching(true);setPlaying(false);return;
    }
    if(/^(?:explain this part(?: in hindi)?|explain selected(?: part)?|is part ko(?: hindi mein)? samjhao|इस हिस्से को समझाओ)$/u.test(cmd)&&model){
      const node=model.nodes.find(n=>n.id===selected);
      if(!node){setNotice('Select a component first.');return;}
      const idx=model.steps?.findIndex(st=>st.targets.includes(node.id))??-1;
      if(idx<0){setNotice('No verified local explanation for this component.');return;}
      setFocus(node.id);setStep(idx);setOneStep(true);setCaptionOverride(undefined);
      if(cmd.includes('hindi')||cmd.includes('समझाओ'))setLanguage('hi');
      setTeaching(true);setPlaying(false);return;
    }
    if(/^(?:(?:explain in|switch to) (?:hindi|english)|(?:hindi|english) mein samjhao|(?:हिंदी|अंग्रेज़ी) में समझाओ)$/u.test(cmd)){
      setLanguage(/english|अंग्रेज़ी/u.test(cmd)?'en':'hi');setCaptionOverride(undefined);setTeaching(!!model?.steps?.length);return;
    }
    const answer=model&&!asset?answerTeachingQuestion(model,cmd,step,language,selected):null;
    if(answer){++speechGeneration.current;narration.stop();narrator.current?.stop();setPlaying(false);setSpokenTokens(null);setSpokenStep(-1);
      setStep(answer.step);setAnswerFocus(model?{scene:model,caption:answer.caption,targets:answer.targets}:null);setCaptionOverride(answer.caption);setOneStep(true);setTeaching(true);setSpeechTurn(x=>x+1);return;}
    if(/^(?:explain more simply|give an example|show (?:the )?formula)$/u.test(cmd)&&model){
      const id=lessonIdFor(model.id);
      if(id){
        const detail=lessonDetail(id,step,language,cmd.includes('formula')?'formula':cmd.includes('example')?'example':'simpler');
        if(detail){narration.stop();narrator.current?.stop();setCaptionOverride(detail);setOneStep(true);setTeaching(true);setSpeechTurn(x=>x+1);return;}
      }
      setNotice('No additional local explanation for this step.');return;
    }
    if(/^(?:play|play animation|animate|resume animation|चलाओ)$/u.test(cmd)){if(!reduceMotion)setPlaying(true);else setNotice('Motion is disabled by your accessibility settings.');return;}
    if(/^(?:slow down|thoda slow karo|धीमा करो)$/u.test(cmd)){setSpeed(s=>Math.max(.25,s*.5));return;}
    if(/^(?:speed up|tez karo|तेज करो)$/u.test(cmd)){setSpeed(s=>Math.min(2,s*2));return;}
    if(/^(?:reset view|reset camera)$/u.test(cmd)){setFocus(undefined);setReset(x=>x+1);return;}
    const camera=sceneCameraCommand(cmd,!!selected||!!history?.activeIds?.length);
    if(camera){void adjustView(camera);return;}
    const subject=cmd.replace(/^(?:hey arrow[, ]+)?(?:make|create|show|draw|build|explain) (?:a |an |the )?(?:3d )?/,'').replace(/ in 3d$/,'');
    const requested=/^(?:make|create|build|draw|show|explain) .*3d\b|^(?:make|create) /u.test(cmd);
    if(history&&!asset&&!requested){const edit=applySceneCommand(history,text,selected);if(edit.kind!=='unknown'){applyResult(edit);return;}}
    const catalog=localCatalogForSubject(requested?subject:cmd);
    if(catalog){void importAsset(catalog);return;}
    const next=local(requested?subject:cmd,language);
    if(next){loadModel(next,cmd.startsWith('explain'));return;}
    if(asset){setNotice('Imported assets support camera interaction and supported clip playback. Return to an editable scene to change components.');return;}
    if(history){
      const adjustment=tuneUniversalLesson(history.scene,text,language);
      if(adjustment.kind==='clarify'){setNotice(adjustment.message);return;}
      if(adjustment.kind==='edited'){
        try{validateScene(adjustment.scene,universalDeviceBudget());}catch{setNotice('That lesson change exceeds this device’s scene budget.');return;}
        try{const changed=replaceSceneInHistory(history,adjustment.scene);pause();setHistory(changed);setCaptionOverride(undefined);setNotice(adjustment.message);}catch(e){setNotice(e instanceof Error?e.message:'The edit was refused.');}return;
      }
      const result=applySceneCommand(history,text,selected);
      if(result.kind!=='unknown'){
        try{validateScene(result.history.scene,universalDeviceBudget());}catch{setNotice('This edit is too large for this device. Nothing changed.');return;}
        applyResult(result);return;
      }
    }
    if(requested){pause();openAI(subject);return;}
    setNotice('Try “make it blue”, “make it wider by 20%”, “focus a part”, or “undo”.');
  }
  function updateProjectData(next:SceneShelf,onCommitted?:()=>void){
    if(!shelfModule||!fg.owns()||io.current||!shelfRef.current)return;
    const token=epoch.current;let payload:string;try{payload=encodeUniversalShelf(next);}catch(e){setNotice(e instanceof Error?e.message:'Scene shelf is full.');failedRecovery.current=next.draft?JSON.stringify(next.draft):'';return;}
    io.current=true;setIoBusy(true);
    void shelfModule.save(payload).then(()=>{
      shelfRef.current=next;
      if(mounted.current&&token===epoch.current){setShelf(next);setNotice('Saved on this device.');onCommitted?.();}
    }).catch(()=>{failedRecovery.current=next.draft?JSON.stringify(next.draft):'';if(mounted.current&&token===epoch.current)setNotice('Could not save. Previous file is unchanged.');})
    .finally(()=>{io.current=false;if(mounted.current)setIoBusy(false);});
  }
  useEffect(()=>{
    if(!autoSave||!model||!shelf||!fg.ready||ioBusy)return;
    const copy={...shelf,draft:model,draftEditor:editorState()};
    if(failedRecovery.current===JSON.stringify(model)||shelf.draft&&JSON.stringify(shelf.draft)===JSON.stringify(model)&&JSON.stringify(shelf.draftEditor)===JSON.stringify(copy.draftEditor))return;
    const timer=setTimeout(()=>{if(fg.owns()&&!io.current)updateProjectData(copy);},700);
    return ()=>clearTimeout(timer);
  },[autoSave,history,model,shelf,fg.ready,ioBusy,selected,step,speed,playing,projection]);
  function editorState():SceneEditorState{const recovery=history?captureEditRecovery(history):undefined;return {...(recovery?{recovery}:{}),selectedId:selected??null,step:Math.max(0,Math.min(step,(model?.steps?.length??1)-1)),speed,playing,projection};}
  async function importScene(){
    if(!shelfModule||!fg.owns()||io.current)return;
    io.current=true;setIoBusy(true);pause();const token=ioCancel.current;
    try{const raw=await shelfModule.importScene();if(raw!==null&&mounted.current&&activeRef.current&&token===ioCancel.current)setImported(importUniversalJson(raw,universalDeviceBudget()));}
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
  // An imported asset is view-only. Its backing model is a *different*
  // document kept solely for Return. A stale control must not send that JSON,
  // including when the user returns and the model bytes are identical again.
  function ownsEditableOutput(){return !!model&&!asset&&!liveAsset.current&&mounted.current&&activeRef.current&&
    owner.current===documentOwner&&stage.current.stamp===stamp&&modelRef.current===model;}
  async function exportScene(format:'json'|'glb'|'png'){
    if(!model||!ownsEditableOutput()||!drawing?.exportUniversalScene||!fg.owns()||io.current)return;
    const cancel=ioCancel.current;
    io.current=true;setIoBusy(true);pause();
    try{const ok=await drawing.exportUniversalScene(JSON.stringify(model),format);
      if(ownsEditableOutput()&&ioCancel.current===cancel)setNotice(ok?format.toUpperCase()+' exported to your selected file.':'Export canceled.');}
    catch{if(ownsEditableOutput()&&ioCancel.current===cancel)setNotice('Export not completed; no verified file was produced.');}
    finally{io.current=false;if(mounted.current)setIoBusy(false);}
  }
  async function saveCurrent(copy:boolean,bookmarkOnly=false){
    if(!model||asset||!shelfRef.current||io.current||!fg.owns()){setNotice('Open a rendered editable scene and wait for the saved library.');return;}
    if(bookmarkOnly&&!projectId){setNotice('Save this project before adding camera bookmarks.');return;}
    const snapshot=model,token=epoch.current,cancel=ioCancel.current,id=copy||!projectId?'project-'+Date.now().toString(36)+'-'+Math.random().toString(36).slice(2,8):projectId;
    const name=projectName||model.title;
    io.current=true;setIoBusy(true);let preview:{thumbnail?:string;bookmarks?:CameraBookmark[];editor?:SceneEditorState}|undefined;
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
    try{const next=saveUniversalProject(shelfRef.current,snapshot,name,Date.now(),id,{...preview,editor:editorState()});updateProjectData(next,()=>{setProjectId(id);setBookmarkIndex(0);});}
    catch(e){setNotice(e instanceof Error?e.message:'Unable to save.');}
  }
  async function shareScene(format:'json'|'glb'|'png'){
    if(!model||!ownsEditableOutput()||!drawing?.shareUniversalScene||!fg.owns()||io.current)return;
    const cancel=ioCancel.current;io.current=true;setIoBusy(true);pause();
    try{const ok=await drawing.shareUniversalScene(JSON.stringify(model),format);if(ownsEditableOutput()&&ioCancel.current===cancel)setNotice(ok?'Android share chooser opened. Choose the recipient there.':'Share canceled.');}
    catch{if(ownsEditableOutput()&&ioCancel.current===cancel)setNotice('Share not completed. No recipient was selected by Arrow.');}
    finally{io.current=false;if(mounted.current)setIoBusy(false);}
  }
  async function adjustView(action:SceneCameraAction){
    if(!model||asset||!fg.owns()||!drawing?.moveUniversalCamera){setNotice('Camera controls need an open editable scene.');return;}
    const snapshot=model,token=epoch.current,cancel=ioCancel.current,scope=owner.current;
    try{const dispatched=await drawing.moveUniversalCamera(JSON.stringify(model),action);
      if(mounted.current&&fg.owns()&&token===epoch.current&&cancel===ioCancel.current&&scope===owner.current&&modelRef.current===snapshot)
        setNotice(dispatched?'Camera move requested.':'Wait for the current scene frame before moving the camera.');
    }catch{if(mounted.current&&fg.owns()&&scope===owner.current&&cancel===ioCancel.current)setNotice('The camera could not move. Your model was not changed.');}
  }
  async function restoreBookmark(bookmark:CameraBookmark){
    if(!model||asset||!fg.owns()||io.current||!drawing?.restoreUniversalCamera)return;
    const snapshot=model,token=epoch.current,cancel=ioCancel.current;
    // Restore on the exact presented stage. JS projection must agree with native.
    pause();
    try{const ok=await drawing.restoreUniversalCamera(JSON.stringify(snapshot),JSON.stringify(bookmark));
      if(mounted.current&&fg.owns()&&epoch.current===token&&ioCancel.current===cancel&&modelRef.current===snapshot){
        if(ok){setProjection(bookmark.projection);setNotice('Camera bookmark restored.');}
        else setNotice('Render this model before restoring its camera.');
      }
    }catch{if(mounted.current)setNotice('Camera bookmark could not be restored.');}
  }
  const buddyReceipt:unknown=useUniversalCapabilityBinding(fg.ready&&!asset,{
    owns:()=>fg.owns()&&!asset,
    snapshot:()=>({scene:model,selectedId:selected,step,playing,generationPending:aiRequest!==null,
      presented:model&&presentedStamp===stamp&&lastPresented.current?.scene===model&&(status==='ready'||status==='software')?(status==='ready'?'hardware':'software'):undefined}),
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
          if(scene)return loadModel(scene)?{status:'accepted'}:{status:'unavailable',message:'This scene exceeds the current device budget.'};
          pause();openAI(subject);return {status:'needsConsent',message:'Review optional model generation in the viewer.'};
        }
        case 'updateScene':case 'addObject':case 'editObject':case 'editScene':{
          if(!history||!req.instruction)return {status:'needsClarification'};
          if(req.operation==='addObject'&&!/^add\b/i.test(req.instruction))return {status:'needsClarification',message:'Provide a specific add-object instruction.'};
          const result=applySceneCommand(history,req.instruction,req.targetObjectId??selected);
          if(req.operation==='editObject'){const id=req.targetObjectId;const before=history.scene.nodes,after=result.history.scene.nodes;if(before.length!==after.length||before.some(n=>n.id!==id&&JSON.stringify(n)!==JSON.stringify(after.find(a=>a.id===n.id))))return {status:'needsClarification',message:'That edit affects another component. Use a scene-wide edit after review.'};}
          if(result.kind==='unknown'||result.kind==='clarify')return {status:'needsClarification',message:result.message};
          setHistory(result.history);select(result.history.selection);if(result.targetId)setFocus(result.targetId);
          return {status:'accepted',viewOnly:result.kind==='focus'};
        }
        case 'selectObject':case 'focusObject':case 'focusComponent':if(!req.targetObjectId)return {status:'needsClarification'};selectPart(req.targetObjectId);return {status:'accepted',viewOnly:true};
        case 'removeObject':case 'rotateObject':case 'scaleObject':case 'changeMaterial':case 'explodeScene':case 'assembleScene':case 'undo':case 'redo':{
          if(!history)return {status:'unavailable'};const ids=req.targetObjectId?[req.targetObjectId]:[];
          const a:SceneEdit|null=req.operation==='removeObject'?{type:'delete',ids}:req.operation==='rotateObject'&&req.vector?{type:'rotate',ids,value:req.vector}:req.operation==='scaleObject'&&req.vector?{type:'scale',ids,value:req.vector}:req.operation==='changeMaterial'&&req.finish?{type:'material',ids,finish:req.finish}:req.operation==='explodeScene'?{type:'explode'}:req.operation==='assembleScene'?{type:'reassemble'}:req.operation==='undo'?{type:'undo'}:req.operation==='redo'?{type:'redo'}:null;
          if(!a)return {status:'needsClarification'};const result=applySceneEdit(history,a);if(result.kind!=='edited')return {status:'needsClarification',message:result.message};applyResult(result);return {status:'accepted'};
        }
        case 'saveProject':if(!model||!shelfRef.current)return {status:'unavailable',message:'Open saved scenes and wait for the library.'};void saveCurrent(false);return {status:'accepted',viewOnly:true,message:'Save requested; wait for the on-device receipt.'};
        case 'loadProject':{const p=shelfRef.current?.projects.find(p=>p.id===req.projectId);if(!p)return {status:'needsClarification',message:'Choose a saved project in the viewer.'};if(!loadModel(p.scene,false,p.id,p.editor,p.bookmarks?.[0]))return {status:'unavailable',message:'This project exceeds the current device budget.'};setProjectName(p.name);return {status:'accepted'};}
        case 'nextLessonStep':case 'previousLessonStep':if(!model?.steps?.length)return {status:'unavailable'};speakCommand(req.operation==='nextLessonStep'?'next':'previous');return {status:'accepted',viewOnly:true};
        case 'stopAnimation':case 'pauseAnimation':pause();return {status:'accepted',viewOnly:true};
        case 'startAnimation':case 'resumeAnimation':if(reduceMotion)return {status:'unavailable',message:'Motion is disabled.'};setPlaying(true);return {status:'accepted',viewOnly:true};
        case 'animateComponent':{
          if(!model?.nodes.find(n=>n.id===req.targetObjectId)?.spin)return {status:'unavailable',message:'This component has no existing animation.'};
          if(reduceMotion)return {status:'unavailable',message:'Motion is disabled.'};
          selectPart(req.targetObjectId!);setPlaying(true);return {status:'accepted'};
        }
        case 'startLesson':case 'explainObject':case 'explainScene':{
          if(!model?.steps?.length)return {status:'unavailable',message:'No lesson for this scene.'};
          if(req.targetObjectId){
            const idx=model.steps.findIndex(st=>st.targets.includes(req.targetObjectId!));
            if(idx<0)return {status:'unavailable',message:'No verified local explanation for this component.'};
            setStep(idx);selectPart(req.targetObjectId);
          }
          setCaptionOverride(undefined);setOneStep(!!req.targetObjectId);setTeaching(true);setPlaying(false);return {status:'accepted',viewOnly:true};
        }
        case 'pauseScene':pause();return {status:'accepted'};
        case 'resumeScene':if(reduceMotion)return {status:'unavailable',message:'Motion is disabled.'};setPlaying(true);return {status:'accepted'};
        case 'exportProject':case 'exportScene':if(!req.format||!drawing?.exportUniversalScene)return {status:'unavailable'};void exportScene(req.format);return {status:'accepted',message:'Choose a destination in Android Files.'};
        case 'closeScene':stop();close();return {status:'accepted'};
        default:return {status:'unavailable'};
      }
    }
  });
  const buddyEditNotice=typeof buddyReceipt==='string'?buddyReceipt:'';
  const selectedNode=model?.nodes.find(n=>n.id===selected);
  const sceneJson=useMemo(()=>model?JSON.stringify(model):'',[model]);
  const nativeState=useMemo(()=>JSON.stringify({playing:playing&&fg.ready&&!reduceMotion,projection,reducedMotion:reduceMotion,
    ...(teaching&&targets.length?{focus:targets[0]}:focus?{focus}:{}),highlight:teaching?targets:selected?[selected]:[],reset,speed,teachingStep:spokenStep}),
    [playing,fg.ready,reduceMotion,projection,teaching,targets.join(','),focus,selected,reset,speed,spokenStep]);
  const showcaseLabels=useMemo(()=>[...universalLessonIds,...scienceLessonIds].map(id=>({id,title:getUniversalLesson(id)?.title??id})),[]);
  const expectedSurfaceRevision=javaHash(asset?'asset:'+asset.id:sceneJson);
  // A queued native event may still hold the previous render's callback. Comparing
  // against only that callback's revision would let an old pick undo a later edit.
  const ownsSurface=(revision:number|undefined)=>mounted.current&&fg.owns()&&owner.current===documentOwner&&
    stage.current.stamp===stamp&&liveAsset.current===asset&&modelRef.current===model&&Number.isInteger(revision)&&revision===expectedSurfaceRevision;
  const viewStatus=((status==='ready'||status==='software')&&(presentedStamp!==stamp||presentedRevision!==expectedSurfaceRevision))?'preparing':status;
  useEffect(()=>{const pending=pendingBookmark.current;if(!pending||!model||asset||!fg.ready||status!=='ready'||presentedStamp!==stamp||presentedRevision!==javaHash(sceneJson))return;
    if(JSON.stringify(pending.scene)!==sceneJson){pendingBookmark.current=null;return;}pendingBookmark.current=null;void restoreBookmark(pending.bookmark);
  },[model,asset,fg.ready,status,presentedStamp,stamp,presentedRevision,sceneJson]);
  const tokenRange=teaching&&spokenStep===step&&spokenTokens?.caption===caption?spokenTokens?.range:undefined;
  const statusText=viewStatus==='ready'?'Hardware 3D':viewStatus==='software'?'Software 3D fallback':status==='invalid'?'Scene rejected':status==='unavailable'?'3D renderer unavailable':'Preparing 3D…';
  // While the AI panel is in progress, keep the previous native scene and edit history.
  return <View testID="universal-3d-canvas" style={{gap:10}}>
    <View style={{flexDirection:'row',alignItems:'center',justifyContent:'space-between',gap:8}}>
      <Text accessibilityRole="header" style={{fontSize:22,fontWeight:'800',color:c.text,flex:1}}>{asset?(asset.title??'Imported 3D asset'):model?.title??'Interactive 3D'}</Text>
      <TeachButton label={largeCanvas?"Compact canvas":"Expand canvas"} selected={largeCanvas} onPress={()=>setLargeCanvas(v=>!v)}/>
      <TeachButton label="More" selected={menu} onPress={()=>setMenu(x=>!x)}/>
      <TeachButton label="Close 3D" onPress={()=>{stop();close();}}/>
    </View>
    {(model||asset)&&Surface&&<View style={{...(largeCanvas?{height:Math.max(300,Math.min(900,(Dimensions?.get('window')?.height??700)-132))}:{aspectRatio:1.05}),width:'100%',overflow:'hidden',borderRadius:18,backgroundColor:'#101827'}}>
      <Surface testID="universal-3d-surface" style={{width:'100%',height:'100%'}} key={asset?'asset-'+asset.id:'scene-'+documentOwner} {...(asset?{universalAsset:asset.id}:{universalScene:sceneJson})} universalState={nativeState}
        onUniversalPick={event=>{
          const {id,revision}=event.nativeEvent;const current=liveHistory.current;
          if(asset||!current||!ownsSurface(revision)||presentedStamp!==stamp||lastPresented.current?.scene!==current.scene||
            !current.scene.nodes.some(n=>n.id===id&&n.visible))return;
          const r=applySceneEdit(current,{type:'select',id});setHistory(r.history);select(r.history.selection);setFocus(r.targetId);setInspectIds([id]);
        }}
        onUniversalStatus={event=>{
          const {status:state,revision}=event.nativeEvent;
          if(!ownsSurface(revision))return;
          setStatus(state);setPresentedStamp(state==='ready'||state==='software'?stamp:-1);setPresentedRevision(state==='ready'||state==='software'?revision:undefined);
          if(!asset&&liveHistory.current&&(state==='ready'||state==='software'))lastPresented.current=liveHistory.current;
          if((state==='invalid'||state==='busy'||state==='unavailable')&&!asset&&lastPresented.current&&lastPresented.current.scene!==history?.scene){
            setHistory(lastPresented.current);select(lastPresented.current.selection);setFocus(undefined);
            pause();setNotice('The renderer could not prepare that change. Previous scene restored.');
          }
        }}/>
    </View>}
    {request.startsWith('topic|')&&<Text style={{color:c.muted,fontSize:12}}>Topic-based explanation from the visible video title; not the current video frame.</Text>}
    {(!!model||!!asset)&&<Text accessibilityLiveRegion="polite" style={{fontSize:12,color:c.muted}}>{statusText}{selectedNode?' · '+selectedNode.name:''}</Text>}
    {asset&&<View style={row}><Text style={{color:c.muted}}>Local asset · {Math.round(asset.bytes/1024)} KiB. View only. Return to the editable scene to export or share it.</Text><TeachButton label={playing?'Pause clip':'Play supported clip'} onPress={()=>playing?setPlaying(false):speakCommand('play')}/><TeachButton label="Stop" onPress={stop}/><TeachButton label="Return to editable scene"  onPress={()=>{pause();setAsset(null);setReset(x=>x+1);}}/></View>}
    {!asset&&!!caption&&<Text style={{color:c.text,fontSize:17,lineHeight:26}}>{model?.steps?.length?`${step+1} / ${model.steps.length} · `:''}{tokenRange?<>{caption.slice(0,tokenRange[0])}<Text testID="spoken-caption-token" style={{fontWeight:'bold',textDecorationLine:'underline'}}>{caption.slice(...tokenRange)}</Text>{caption.slice(tokenRange[1])}</>:caption}</Text>}
    {!asset&&model&&<View style={row}>
      {model.steps?.length?<TeachButton primary label={teaching?'Pause explanation':'Explain'} onPress={()=>teaching?pause():speakCommand('start lesson')}/>:null}
      {!!model.steps?.length&&!teaching&&step>0&&<TeachButton label="Resume lesson" onPress={()=>speakCommand('resume lesson')}/>}
      {(model.id==='power'||model.id==='laptop')&&!!model.steps?.length&&<TeachButton label={language==='hi'?'मुझसे सवाल पूछो':'Quiz me'} onPress={()=>speakCommand('quiz me')}/>}
      {!!model.steps?.length&&<TeachButton label="Repeat step" onPress={()=>speakCommand('repeat this step')}/>}
      {!!model.steps?.length&&<TeachButton label="Replay lesson" onPress={()=>speakCommand('replay')}/>}
      {model.steps?.length&&step>0?<TeachButton label="Previous" onPress={()=>speakCommand('previous')}/>:null}
      {model.steps?.length&&step<model.steps.length-1?<TeachButton label="Next" onPress={()=>speakCommand('next')}/>:null}
      {model.id==='laptop'&&<><TeachButton label={model.nodes.find(n=>n.id==='lidHinge')?.rotation[0]===88?'Open lid':'Close lid'} onPress={()=>speakCommand(model.nodes.find(n=>n.id==='lidHinge')?.rotation[0]===88?'open lid':'close lid')}/>
      <TeachButton label={model.nodes.find(n=>n.id==='keyboardDeck')?.visible?'Show laptop internals':'Hide laptop internals'} onPress={()=>speakCommand(model.nodes.find(n=>n.id==='keyboardDeck')?.visible?'show laptop internals':'hide laptop internals')}/></>}
      <TeachButton label={playing?'Pause motion':'Animate'} onPress={()=>playing?setPlaying(false):speakCommand('play')}/>
      <TeachButton label="Stop" onPress={stop}/>
    </View>}
    {aiRequest!==null&&<UniversalAIRequest key={aiRequest} oneShot={request.startsWith('skill|')} active={active&&fg.ready} initial={aiRequest} source={aiSource} selectedId={aiSource?selected:undefined} budget={universalDeviceBudget()} accept={scene=>{
      if(!mounted.current||!fg.owns()||!aiOpen.current)return;
      if(aiSource&&history?.scene===aiSource){
        let checked:UniversalScene;try{checked=validateScene(scene,universalDeviceBudget());}catch{setNotice('AI edit exceeds device limits. Previous model preserved.');return;}try{const edited=replaceSceneInHistory(history,{...checked,id:history.scene.id});pause();closeAI();setHistory(edited);select(edited.selection);setFocus(undefined);setNotice('AI edit applied. Undo restores the previous scene.');}catch(e){setNotice(e instanceof Error?e.message:'Unsafe edit refused.');}
      }else if(aiSource){closeAI();setNotice('The source scene changed. Stale AI edit refused.');}else loadModel(scene);
    }} close={closeAI}/>}
    {!model&&aiRequest===null&&<View style={row}>
      <TeachButton primary label="Electrical transformer" onPress={()=>{const s=local('power');if(s)loadModel(s,true);}}/>
      <TeachButton label="AI transformer" onPress={()=>{const s=local('attention');if(s)loadModel(s,true);}}/>
      <TeachButton label="Other model" onPress={()=>openAI('')}/>
    </View>}
    <AssistantVoice ref={narrator} active={fg.ready&&aiRequest===null} hidden dictationOnly reply="" onTranscript={()=>{}}/>
    {aiRequest===null&&<SceneVoiceSession key={voiceKey} active={fg.ready&&!ioBusy} busy={teaching} beforeListen={async()=>{pause();await narration.stopAndWait();await narrator.current?.stopAndWait?.();}} onCommand={speakCommand} onStop={stop}/>}
    <View style={row}>
      <TextInput accessibilityLabel="3D command" placeholder="Edit or ask for another model" placeholderTextColor={c.muted}
        maxLength={180} value={command} onChangeText={setCommand} onSubmitEditing={()=>{speakCommand(command);setCommand('');}}
        style={{flex:1,minWidth:120,minHeight:44,color:c.text,borderWidth:1,borderColor:c.border,borderRadius:12,padding:10}}/>
      <TeachButton label="Apply" disabled={!command.trim()} onPress={()=>{speakCommand(command);setCommand('');}}/>
    </View>
    {partChoice&&history===partChoice.choice.history&&(selected??history.selection)===partChoice.choice.selectedId&&<View style={row}>{partChoice.choice.candidates.map((candidate,index)=>
      <TeachButton key={candidate.id} label={(index+1)+'. '+candidate.name} onPress={()=>{
        if(!fg.owns()||Date.now()>=partChoice.until)return;
        const answer=answerSceneChoice(history,partChoice.choice,candidate.id,selected,true);if(answer)applyResult(answer);
      }}/>)}</View>}
    {!!buddyEditNotice&&<Text accessibilityLiveRegion="polite" style={{color:c.muted}}>{buddyEditNotice}</Text>}
    {!!notice&&<Text accessibilityLiveRegion="polite" style={{color:c.muted}}>{notice}</Text>}
    {menu&&<View style={{gap:9,padding:10,borderColor:c.border,borderWidth:1,borderRadius:12}}>
      <View style={row}>
        <TeachButton label={projection==='perspective'?'Orthographic':'Perspective'} onPress={()=>setProjection(p=>p==='perspective'?'orthographic':'perspective')}/>
        {!asset&&model&&<>{(['left','right','up','down','in','out'] as const).map(k=><TeachButton key={k} label={(k==='in'||k==='out'?'Zoom ':'Orbit ')+k} onPress={()=>void adjustView(k)}/>)}</>}
        <TeachButton label="Reset camera"  onPress={()=>speakCommand('reset view')}/>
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
        onPress={()=>selectPart(node.id)}/>)}</View>}
      {showParts&&model&&selected&&<View style={{gap:6}}>
        <Text style={{color:c.text,fontWeight:'700'}}>Selected component: {model.nodes.find(n=>n.id===selected)?.name}</Text>
        <View style={row}>{(['hide','show','lock','unlock','duplicate','isolate','section','unsection'] as const).map(type=><TeachButton key={type} label={type==='unsection'?'Restore solid':type==='section'?'Section':type[0].toUpperCase()+type.slice(1)} onPress={()=>editPart({type,ids:[selected]})}/>)}
        {selectedNode&&solidMeasure(selectedNode)&&<><TeachButton label={language==='hi'?'आयतन समझें':'Explain volume'} onPress={()=>speakCommand('what is its volume')}/><TeachButton label={language==='hi'?'आयतन अभ्यास':'Volume practice'} onPress={()=>speakCommand('quiz me about its volume')}/></>}
        <TeachButton label="Remove component" onPress={()=>Alert.alert('Remove selected component?','Undo can restore it.',[{text:'Cancel',style:'cancel'},{text:'Remove',style:'destructive',onPress:()=>editPart({type:'delete',ids:[selected]})}])}/>
        <TeachButton label="Rotate 90°" onPress={()=>editPart({type:'rotate',ids:[selected],value:[0,90,0]})}/>
        <TeachButton label="Scale up" onPress={()=>editPart({type:'scale',ids:[selected],value:[1.2,1.2,1.2]})}/>
        <TeachButton label="Move right" onPress={()=>editPart({type:'translate',ids:[selected],value:[.5,0,0]})}/>
        <TeachButton label="Red" onPress={()=>editPart({type:'color',ids:[selected],value:'#ED503B'})}/><TeachButton label="Transparent" onPress={()=>editPart({type:'opacity',ids:[selected],value:.35})}/>
        <TeachButton label="Restore visibility" onPress={()=>editPart({type:'unisolate'})}/>
        <TeachButton label="Separate assembly" onPress={()=>editPart({type:'explode'})}/><TeachButton label="Reassemble" onPress={()=>editPart({type:'reassemble'})}/></View>
        <Text style={{color:c.muted}}>Tap additional components to group them (exact IDs).</Text><View style={row}>{model.nodes.map(n=><TeachButton key={'group-'+n.id} label={'Group '+n.name} selected={inspectIds.includes(n.id)} onPress={()=>setInspectIds(ids=>ids.includes(n.id)?ids.filter(x=>x!==n.id):[...ids,n.id])}/>)}</View>
        <TextInput accessibilityLabel="Group name" value={groupName} onChangeText={setGroupName} maxLength={80} style={{color:c.text,borderColor:c.border,borderWidth:1,padding:8}}/><TeachButton label="Create group" disabled={inspectIds.length<2||!groupName.trim()} onPress={()=>editPart({type:'group',ids:inspectIds,name:groupName.trim()})}/>
        {model.groups?.map(g=><TeachButton key={g.id} label={'Ungroup '+g.name} onPress={()=>editPart({type:'ungroup',groupId:g.id})}/>)}
      </View>}
      {library&&<View style={{gap:8}}>
        {shelfError&&<TeachButton label="Retry loading saved scenes" onPress={()=>setShelfLoad(n=>n+1)}/>}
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
          {shelf?.draft&&<><TeachButton label="Restore recovery" onPress={()=>loadModel(shelf.draft!,false,undefined,shelf.draftEditor)}/>
            <TeachButton label="Delete recovery" onPress={()=>Alert.alert('Delete recovery copy?','Named projects are kept.',[{text:'Cancel',style:'cancel'},{text:'Delete',style:'destructive',onPress:()=>{setAutoSave(false);updateProjectData({...shelf,draft:null,draftEditor:undefined});}}])}/></>}
          {assets?.openCatalogAsset&&<TeachButton label="Explore rotation axes" disabled={ioBusy} onPress={()=>void importAsset('rotation-axes')}/>}
          {assets?.openCatalogAsset&&<TeachButton label="Explore joint animation" disabled={ioBusy} onPress={()=>void importAsset('joint-animation')}/>}
          {assets&&<TeachButton label="Import GLB / glTF"  disabled={ioBusy} onPress={()=>void importAsset()}/>}
          {assets&&<TeachButton label="Clear imported assets" disabled={ioBusy} onPress={()=>Alert.alert('Clear imported asset cache?','Your original files and saved scenes remain.',[{text:'Cancel',style:'cancel'},{text:'Clear',style:'destructive',onPress:()=>void clearAssetCache()}])}/>}
          <TeachButton label="Import scene JSON" disabled={ioBusy} onPress={()=>void importScene()}/>
          {model&&!asset&&(['json','glb','png'] as const).map(f=><TeachButton key={f} label={'Export '+f.toUpperCase()} disabled={ioBusy||!drawing?.exportUniversalScene} onPress={()=>void exportScene(f)}/>)}
          {model&&!asset&&drawing?.shareUniversalScene&&(['json','glb','png'] as const).map(f=><TeachButton key={'share-'+f} label={'Share '+f.toUpperCase()} disabled={ioBusy} onPress={()=>void shareScene(f)}/>)}
        </View>
        {assetList.map(a=><View key={a.id} style={row}><Text style={{color:c.muted,flex:1}}>Cached model · {Math.round(a.bytes/1024)} KiB</Text><TeachButton label="Open cached asset" onPress={()=>{pause();closeAI();setAsset(a);setStatus('preparing');setReset(x=>x+1);}}/></View>)}
        {imported&&<View style={row}><Text style={{color:c.text}}>Open {imported.title}? Your named projects stay saved.</Text><TeachButton label="Open imported scene" onPress={()=>{if(fg.owns())loadModel(imported);}}/><TeachButton label="Cancel import" onPress={()=>setImported(null)}/></View>}
        {shelf?.projects.map(p=><View key={p.id} style={row}>
          {p.thumbnail&&<Image accessibilityLabel={'Saved preview of '+p.name} source={{uri:'data:image/jpeg;base64,'+p.thumbnail}} style={{width:54,height:54,borderRadius:8}}/>}
          <Text style={{flex:1,color:c.text}}>{p.name}</Text>
          <TeachButton label="Open" onPress={()=>{if(loadModel(p.scene,false,p.id,p.editor,p.bookmarks?.[0]))setProjectName(p.name);}}/>
          <TeachButton label="Rename" disabled={ioBusy} onPress={()=>{setRenameId(p.id);setRenameName(p.name);}}/>
          {renameId===p.id&&<><TextInput accessibilityLabel="New project name" value={renameName} onChangeText={setRenameName} maxLength={80} style={{color:c.text,borderColor:c.border,borderWidth:1,minWidth:140,padding:8}}/><TeachButton label="Confirm rename" disabled={ioBusy||!renameName.trim()} onPress={()=>{if(!shelfRef.current)return;try{updateProjectData(renameUniversalProject(shelfRef.current,p.id,renameName,Date.now()),()=>{if(projectId===p.id)setProjectName(renameName.trim());setRenameId(undefined);});}catch(e){setNotice(String(e));}}}/><TeachButton label="Cancel rename" onPress={()=>setRenameId(undefined)}/></>}
          <TeachButton label="Duplicate" disabled={ioBusy} onPress={()=>{if(!shelfRef.current)return;try{updateProjectData(duplicateUniversalProject(shelfRef.current,p.id,'project-'+Date.now().toString(36)+'-'+Math.random().toString(36).slice(2,8),p.name.slice(0,74)+' copy',Date.now()));}catch(e){setNotice(String(e));}}}/>
          <TeachButton label="Delete" disabled={ioBusy} onPress={()=>Alert.alert('Delete '+p.name+'?','This removes the saved copy only.',[{text:'Cancel',style:'cancel'},
            {text:'Delete',style:'destructive',onPress:()=>{if(fg.owns()&&shelfRef.current){updateProjectData(removeUniversalProject(shelfRef.current,p.id),()=>{if(projectId===p.id)setProjectId(undefined);});}}}])}/>
        </View>)}
      </View>}
    </View>}
  </View>;
}
