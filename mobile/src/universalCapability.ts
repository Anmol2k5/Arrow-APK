// Local, foreground-only interface for trusted in-process callers. It is not an
// IPC endpoint, deep link, remote tool server, or substitute for provider consent.
import {publicSceneText,universalFinishes,type UniversalFinish,type Vec3,type UniversalScene} from './universalScene.ts';
export const sceneToolOperations=['createScene','explainScene','editScene','inspectScene','focusComponent','animateComponent','pauseScene','resumeScene','exportScene','closeScene','cancelGeneration','updateScene','addObject','removeObject','selectObject','editObject','focusObject','rotateObject','scaleObject','changeMaterial','explodeScene','assembleScene','startAnimation','pauseAnimation','resumeAnimation','stopAnimation','explainObject','startLesson','nextLessonStep','previousLessonStep','saveProject','loadProject','exportProject','undo','redo'] as const;
export type SceneToolOperation=typeof sceneToolOperations[number];
export type SceneToolState='accepted'|'generating'|'rendered'|'needsClarification'|'needsConsent'|'unavailable'|'failed'|'cancelled';
export type SceneToolOutcome={status:Exclude<SceneToolState,'rendered'>;message?:string;
 /** Host only: accepted create/edit that does not replace scene geometry (e.g. camera focus). */
 viewOnly?:boolean};
export type SceneToolRequest={
 sessionId:string;requestId:string;operation:SceneToolOperation;instruction?:string;sceneId?:string;
 targetObjectId?:string;expectedRevision?:number;language?:'en'|'hi';format?:'json'|'glb'|'png';
 // Single-use, opaque reference to a subject reviewed locally. Never accept raw screen data.
 subjectContextId?:string;
 vector?:Vec3;finish?:UniversalFinish;projectId?:string;
};
export type SceneToolCommand=Readonly<Omit<SceneToolRequest,'subjectContextId'> & {subject?:string}>;
export type SceneToolSnapshot={scene?:UniversalScene;selectedId?:string;step?:number;playing:boolean;generationPending?:boolean;presented?:'hardware'|'software'};
export type SceneToolHost={
 owns():boolean;snapshot():SceneToolSnapshot;
 perform(req:SceneToolCommand,signal:AbortSignal):SceneToolOutcome|Promise<SceneToolOutcome>;
 cancel():void;
};
export type SceneToolSummary={subject:string;sceneId:string;revision:number;components:{id:string;name:string;shape:string;visible:boolean}[];
 componentCount:number;truncated:boolean;selectedObjectId?:string;playing:boolean;teachingStep?:number;renderer?:'hardware'|'software';operations:SceneToolOperation[]};
export type SceneToolReceipt={sessionId:string;requestId:string;status:SceneToolState;completed?:boolean;requiresClarification?:boolean;requiresConfirmation?:boolean;message?:string;summary?:SceneToolSummary};
const token=(x:unknown):x is string=>typeof x==='string'&&/^[A-Za-z0-9][A-Za-z0-9_-]{0,79}$/.test(x);
const noSecret=(v:unknown,max:number)=>publicSceneText(v,max)&&!/(?:\b(?:password|passcode|otp|recovery code|private key|bearer)\b|\S+@\S+\.\S+|(?:\d[ -]?){13,19})/iu.test(v);
const fields: (keyof SceneToolRequest)[]=['sessionId','requestId','operation','instruction','sceneId','targetObjectId','expectedRevision','language','format','subjectContextId','vector','finish','projectId'];
function valid(v:unknown):v is SceneToolRequest{
 if(!v||typeof v!=='object'||Array.isArray(v))return false;
 const o=v as Record<string,unknown>,proto=Object.getPrototypeOf(v);if(proto!==Object.prototype&&proto!==null)return false;
 if(!Object.keys(o).every(k=>fields.includes(k as keyof SceneToolRequest))||!token(o.sessionId)||!token(o.requestId)||!sceneToolOperations.includes(o.operation as SceneToolOperation))return false;
 for(const k of ['targetObjectId','sceneId','subjectContextId','projectId'])if(k in o&&!token(o[k]))return false;
 if('instruction' in o&&!noSecret(o.instruction,320))return false;
 if('format' in o&&(!['glb','json','png'].includes(String(o.format))||!['exportScene','exportProject'].includes(String(o.operation))))return false;
 if('language' in o&&o.language!=='en'&&o.language!=='hi')return false;
 if('expectedRevision' in o&&(!Number.isSafeInteger(o.expectedRevision)||(o.expectedRevision as number)<1))return false;
 if('subjectContextId' in o&&o.operation!=='createScene')return false;
 if('vector' in o&&(!['rotateObject','scaleObject'].includes(String(o.operation))||!Array.isArray(o.vector)||o.vector.length!==3||o.vector.some(x=>typeof x!=='number'||!Number.isFinite(x)||(o.operation==='rotateObject'?Math.abs(x)>360:x<.01||x>100))))return false;
 if('finish' in o&&(o.operation!=='changeMaterial'||!universalFinishes.includes(o.finish as UniversalFinish)))return false;
 if('projectId' in o&&(o.operation!=='loadProject'||!/^project-[a-z0-9-]{1,80}$/.test(String(o.projectId))))return false;
 return true;
}
const mutation=(op:SceneToolOperation)=>op!=='inspectScene'&&op!=='cancelGeneration';
const safeStatuses:ReadonlySet<string>=new Set(['accepted','generating','needsClarification','needsConsent','unavailable','failed','cancelled']);
let serial=0;
const identifier=(prefix:string)=>prefix+'-'+Date.now().toString(36)+'-'+(++serial).toString(36);
export class SceneToolSession{
 readonly id=identifier('scene');
 private root:SceneToolHost;private live=true;private last:UniversalScene|undefined;private revision=0;
 private used=new Set<string>();private context?:{id:string;label:string;until:number};
 private awaitDocument?:{before:UniversalScene|undefined};
 private inflight?:{controller:AbortController;unlink:()=>void;pending:boolean;generating:boolean};
 constructor(host:SceneToolHost){this.root=host;}
 owns(){return this.live&&this.root.owns();}
 private read(){
  const s=this.root.snapshot();if(this.awaitDocument&&this.awaitDocument.before!==s.scene)this.awaitDocument=undefined;
  if(this.last!==s.scene){this.last=s.scene;this.revision++;}
  return s;
 }
 // Called only by a local trusted subject-review UI after a specific title is approved.
 reviewSubject(label:string){
  if(!this.owns()||!noSecret(label,100))return null;
  const id=identifier('subject');this.context={id,label,until:Date.now()+45000};return id;
 }
 private discardRun(cancel:boolean){
  const r=this.inflight;this.inflight=undefined;if(r){r.unlink();if(cancel)r.controller.abort();}
 }
 interrupt(){
    if(!this.live)return;
    const cancelHost=this.inflight?.pending||this.inflight?.generating;
    this.context=undefined;this.discardRun(true);
    // Dispatched document edits may already be committing. Keep the publication
    // fence until the document actually changes; Stop is not Undo.
    if(cancelHost){try{this.root.cancel();}catch{/* cancellation stays revoked */}}
 }
 revoke(){if(!this.live)return;this.live=false;const cancelHost=this.inflight?.pending||this.inflight?.generating;
    this.context=undefined;this.awaitDocument=undefined;this.discardRun(true);
    if(cancelHost){try{this.root.cancel();}catch{/* revoked scope stays revoked */}}
    this.used.clear();this.last=undefined;}
 private summary(s:SceneToolSnapshot):SceneToolSummary|undefined{
  const scene=s.scene;if(!scene)return;
  const selected=scene.nodes.find(n=>n.id===s.selectedId),first=scene.nodes.slice(0,48);
  if(selected&&!first.includes(selected))first[first.length-1]=selected;
  const byId=new Map(scene.nodes.map(n=>[n.id,n] as const));const visible=(id:string)=>{let n=byId.get(id);for(let depth=0;n&&depth<=16;depth++){if(!n.visible||(depth===0&&n.opacity<=0))return false;if(!n.parentId)return true;n=byId.get(n.parentId);}return false;};
  return {subject:scene.title,sceneId:scene.id,revision:this.revision,componentCount:scene.nodes.length,
    components:first.map(n=>({id:n.id,name:n.name,shape:n.shape,visible:visible(n.id)})),
    truncated:first.length<scene.nodes.length,...(selected?{selectedObjectId:selected.id}:{}),playing:s.playing,
    ...(s.step!==undefined&&s.step>=0&&s.step<(scene.steps?.length??0)?{teachingStep:s.step}:{}),...(s.presented?{renderer:s.presented}:{}),operations:[...sceneToolOperations]};
 }
 async invoke(input:unknown,signal?:AbortSignal):Promise<SceneToolReceipt>{
  const id=valid(input)?input.requestId:'invalid';
  const out=(status:SceneToolState,message?:string,summary?:SceneToolSummary):SceneToolReceipt=>({sessionId:this.id,requestId:id,status,completed:status==='rendered',requiresClarification:status==='needsClarification',requiresConfirmation:status==='needsConsent',...(message?{message}:{}),...(summary?{summary}:{})});
  if(!valid(input))return out('failed','Invalid 3D tool request.');
  const r={...input};if(r.sessionId!==this.id||!this.owns())return out('unavailable','No matching active 3D session.');
  if(signal?.aborted)return out('cancelled');
  // Never evict an ID and allow it to execute again in the same session.
  if(this.used.has(id))return out('failed','Request already handled. Inspect the current scene instead.');
  if(this.used.size>=512&&r.operation!=='cancelGeneration')return out('unavailable','3D session request limit reached. Reopen the viewer.');
  if(r.operation==='cancelGeneration'){this.discardRun(true);this.context=undefined;this.awaitDocument=undefined;this.root.cancel();if(this.used.size<512)this.used.add(id);return out('cancelled');}
  const s=this.read(),scene=s.scene;
  if(r.sceneId&&r.sceneId!==scene?.id||r.expectedRevision!==undefined&&r.expectedRevision!==this.revision)return out('needsClarification','Scene changed; inspect it again.');
  if(r.operation==='inspectScene'){
   this.used.add(id);if(this.awaitDocument)return out('generating','Waiting for the viewer to publish the edited scene.');
   return out(s.presented&&scene?'rendered':s.generationPending?'generating':scene?'accepted':'unavailable',undefined,this.summary(s));
  }
  if(this.awaitDocument&&r.operation!=='closeScene'&&r.operation!=='pauseScene')return out('unavailable','A scene update has not been observed yet.');
  if(this.inflight?.pending)return out('unavailable','A 3D operation is in progress.');
  if(!['createScene','loadProject','closeScene'].includes(r.operation)&&!scene)return out('unavailable','No editable scene.');
  if((!['createScene','closeScene','loadProject'].includes(r.operation)||r.operation==='loadProject'&&!!scene)&&(!r.sceneId||r.expectedRevision===undefined))return out('needsClarification','Provide the current scene ID and revision from inspectScene.');
  if(r.targetObjectId&&!scene?.nodes.some(n=>n.id===r.targetObjectId))return out('needsClarification','Component is no longer in the scene.');
  if(['focusComponent','animateComponent','selectObject','focusObject','removeObject','editObject','rotateObject','scaleObject','changeMaterial','explainObject'].includes(r.operation)&&!r.targetObjectId)return out('needsClarification','Choose a component by ID.');
  if(['editScene','updateScene','addObject','editObject'].includes(r.operation)&&!r.instruction||r.operation==='createScene'&&!r.subjectContextId&&!r.instruction)return out('needsClarification','Provide a 3D instruction.');
  if(['exportScene','exportProject'].includes(r.operation)&&!r.format)return out('needsClarification','Choose JSON, GLB or PNG.');
  if(['rotateObject','scaleObject'].includes(r.operation)&&!r.vector)return out('needsClarification','Specify a bounded three-axis transform.');
  if(r.operation==='changeMaterial'&&!r.finish)return out('needsClarification','Choose a supported material finish.');
  if(r.operation==='loadProject'&&!r.projectId)return out('needsClarification','Choose a saved project ID in the viewer.');
  let subject:string|undefined;
  if(r.subjectContextId){
   const ctx=this.context;if(!ctx||ctx.id!==r.subjectContextId||Date.now()>=ctx.until)return out('needsConsent','Review this subject in the foreground viewer.');
   this.context=undefined;subject=ctx.label;
  }
  this.used.add(id);this.discardRun(false);
  const ctl=new AbortController();
  const onAbort=()=>{if(this.inflight?.controller!==ctl)return;this.discardRun(true);if(this.owns())this.root.cancel();};
  signal?.addEventListener('abort',onAbort,{once:true});const entry={controller:ctl,unlink:()=>signal?.removeEventListener('abort',onAbort),pending:true,generating:false};this.inflight=entry;
  try{
    const {subjectContextId:_unused,...command}=r;
    const v=await this.root.perform({...command,...(subject?{subject}:{})},ctl.signal);
    if(ctl.signal.aborted||!this.owns())return out('cancelled');
    // Only inspectScene may report 'rendered', from the current native presentation receipt.
    if(!v||!safeStatuses.has(v.status))return out('failed','Invalid host result.');
    entry.generating=v.status==='generating';
    // React schedules scene publication. Don't accept a second mutation against
    // the same pre-edit revision in the gap between dispatch and commit.
    if((['editScene','createScene','updateScene','addObject','removeObject','editObject','rotateObject','scaleObject','changeMaterial','explodeScene','assembleScene','undo','redo','loadProject'].includes(r.operation))&&v.status==='accepted'&&!v.viewOnly&&this.root.snapshot().scene===scene){
      this.awaitDocument={before:scene};
    }
    return out(v.status,typeof v.message==='string'&&noSecret(v.message,180)?v.message:undefined);
  }catch{return out(ctl.signal.aborted||!this.owns()?'cancelled':'failed');}
  finally{entry.pending=false;if(!mutation(r.operation)||ctl.signal.aborted)entry.unlink();}
 }
}
let current:SceneToolSession|undefined;
// Single process, one visible owner; duplicate mounts cannot retain stale authority.
export function bindForeground3D(host:SceneToolHost){
 current?.revoke();const scoped=new SceneToolSession(host);current=scoped;
 return ()=>{scoped.revoke();if(current===scoped)current=undefined;};
}
export function getActive3DSessionId(){return current?.owns()?current.id:null;}
export function interruptForeground3D(){current?.interrupt();}
export function stageReviewed3DSubject(label:string){return current?.reviewSubject(label)??null;}
export function invoke3D(request:SceneToolRequest,signal?:AbortSignal):Promise<SceneToolReceipt>{
 if(current?.owns())return current.invoke(request,signal);
 return Promise.resolve({status:'unavailable',sessionId:'none',requestId:valid(request)?request.requestId:'invalid',message:'Open the 3D viewer to start a foreground session.'});
}
