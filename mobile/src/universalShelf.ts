import {parseEditRecovery,type EditRecovery} from './universalEditRecovery.ts';
import {parseScene,validateScene,publicSceneText,type UniversalScene} from './universalScene.ts';
export type CameraBookmark={version:1;projection:'perspective'|'orthographic';view:number[]};
export type SceneEditorState={recovery?:EditRecovery;selectedId:string|null;step:number;speed:number;playing:boolean;projection:'perspective'|'orthographic'};
export function parseSceneEditor(raw:unknown,scene:UniversalScene):SceneEditorState {
  const v=raw as SceneEditorState;
  if(!v||Object.keys(v).some(k=>!['selectedId','step','speed','playing','projection','recovery'].includes(k))||!(v.selectedId===null||scene.nodes.some(n=>n.id===v.selectedId))||
    !Number.isSafeInteger(v.step)||v.step<0||v.step>=Math.max(1,scene.steps?.length??0)||
    typeof v.speed!=='number'||!Number.isFinite(v.speed)||v.speed<0.25||v.speed>4||typeof v.playing!=='boolean'||
    !['perspective','orthographic'].includes(v.projection))throw Error('Invalid saved editor state.');
  return {selectedId:v.selectedId,step:v.step,speed:v.speed,playing:v.playing,projection:v.projection,...(v.recovery===undefined?{}:{recovery:parseEditRecovery(v.recovery,scene,v.selectedId)})};
}
export type SceneProject={id:string;name:string;updated:number;scene:UniversalScene;thumbnail?:string;bookmarks?:CameraBookmark[];editor?:SceneEditorState};
export function parseCameraBookmark(value:unknown):CameraBookmark {
  const v=value as CameraBookmark;
  if(!v||Object.keys(v).length!==3||v.version!==1||!['perspective','orthographic'].includes(v.projection)||
     !Array.isArray(v.view)||v.view.length!==7||v.view.some(x=>typeof x!=='number'||!Number.isFinite(x)))throw Error('Invalid camera bookmark.');
  const [x,y,z,r,s,yaw,pitch]=v.view;
  if([x,y,z].some(n=>Math.abs(n)>1e7)||r<.0005||r>1e6||s<r*.025||s>r*50||Math.abs(yaw)>Math.PI||Math.abs(pitch)>1.52)throw Error('Invalid camera bookmark.');
  return {version:1,projection:v.projection,view:[...v.view]};
}
function checkThumbnail(t:unknown):string{
  if(typeof t!=='string'||t.length>32000||!/^\/9j\/[A-Za-z0-9+/]+={0,2}$/.test(t))throw Error('Invalid thumbnail.');
  return t;
}
export type SceneShelf={version:2;projects:SceneProject[];draft:UniversalScene|null;draftEditor?:SceneEditorState};
// Count UTF-8 without requiring TextEncoder on Hermes or allocating another full-sized buffer.
function utf8Size(s:string){let n=0;for(const c of s){const x=c.codePointAt(0)!;n+=x<128?1:x<2048?2:x<=65535?3:4;}return n;}
const MAX=12;
const LIMIT=1_700_000;
export const emptyUniversalShelf=():SceneShelf=>({version:2,projects:[],draft:null});
export function encodeUniversalShelf(s:SceneShelf):string {
  if(s.draftEditor!==undefined){if(!s.draft)throw Error('Recovery editor has no document.');parseSceneEditor(s.draftEditor,s.draft);}
  // Keep ordinary v2 documents readable by old clients. Version 3 is used
  // only when a recoverable explode/isolate/group session is actually saved.
  const extended=s.draftEditor?.recovery||s.projects.some(p=>p.editor?.recovery);
  const str=JSON.stringify(extended?{...s,version:3}:s);
  if(str.length>LIMIT||utf8Size(str)>2_000_000)throw Error('Scene library is full. Export or remove a project first.');
  return str;
}
export function parseUniversalShelf(raw:string|null):SceneShelf {
  if(raw===null)return emptyUniversalShelf();
  if(typeof raw!=='string'||raw.length>LIMIT||utf8Size(raw)>2_000_000)throw Error('Saved scene library is invalid.');
  const x=JSON.parse(raw);
  if(!x||![1,2,3].includes(x.version)||!Array.isArray(x.projects)||x.projects.length>MAX||
     Object.keys(x).some(k=>!(x.version>=2?['version','projects','draft','draftEditor']:['version','projects','draft']).includes(k)))throw Error('Saved scene library is invalid.');
  // Version is an integrity marker rather than a hint. Do not interpret
  // unknown extensions on old shelves, or a damaged extensionless v3 as v2.
  const extended=!!(x.draftEditor&&Object.hasOwn(x.draftEditor,'recovery'))||
    x.projects.some((p:SceneProject|null)=>p?.editor&&Object.hasOwn(p.editor,'recovery'));
  if((x.version===3)!==extended)throw Error('Saved scene library version does not match its editor format.');
  const ids=new Set<string>();
  const projects=x.projects.map((p:SceneProject)=>{
    if(!p||Object.keys(p).some(k=>!['id','name','updated','scene','thumbnail','bookmarks',...(x.version>=2?['editor']:[])].includes(k))||
       typeof p.id!=='string'||!/^project-[a-z0-9-]{1,80}$/.test(p.id)||ids.has(p.id)||
       !publicSceneText(p.name,80)||!Number.isSafeInteger(p.updated)||p.updated<0)throw Error('Invalid project.');
    ids.add(p.id);
    if(p.bookmarks!==undefined&&(!Array.isArray(p.bookmarks)||p.bookmarks.length>3))throw Error('Invalid bookmarks.');
    const scene=validateScene(p.scene,512);
    return {id:p.id,name:p.name,updated:p.updated,scene,...(p.editor!==undefined?{editor:parseSceneEditor(p.editor,scene)}:{}),
      ...(p.thumbnail!==undefined?{thumbnail:checkThumbnail(p.thumbnail)}:{}),
      ...(p.bookmarks!==undefined?{bookmarks:p.bookmarks.map(parseCameraBookmark)}:{})};
  });
  const draft=x.draft===null?null:validateScene(x.draft,512);
  if(x.draftEditor!==undefined&&!draft)throw Error('Recovery editor has no document.');
  return {version:2,projects,draft,...(x.draftEditor!==undefined&&draft?{draftEditor:parseSceneEditor(x.draftEditor,draft)}:{})};
}
export function saveUniversalProject(s:SceneShelf,scene:UniversalScene,name:string,updated:number,id:string,preview?:{thumbnail?:string;bookmarks?:CameraBookmark[];editor?:SceneEditorState}):SceneShelf {
  if(!publicSceneText(name.trim(),80)||!Number.isSafeInteger(updated)||updated<0||!/^project-[a-z0-9-]{1,80}$/.test(id))throw Error('Use a valid project name.');
  const old=s.projects.find(p=>p.id===id),same=old&&JSON.stringify(old.scene)===JSON.stringify(scene);
  const thumb=preview?.thumbnail??(same?old.thumbnail:undefined);
  const bookmarks=preview?.bookmarks??(same?old.bookmarks:undefined);
  if(bookmarks&&bookmarks.length>3)throw Error('Save up to three camera bookmarks.');
  const checked=validateScene(scene,512),editor=preview?.editor??(same?old.editor:undefined);
  const project={id,name:name.trim(),updated,scene:checked,...(editor?{editor:parseSceneEditor(editor,checked)}:{}),
    ...(thumb?{thumbnail:checkThumbnail(thumb)}:{}),...(bookmarks?{bookmarks:bookmarks.map(parseCameraBookmark)}:{})};
  const result={...s,projects:[project,...s.projects.filter(p=>p.id!==id)]};
  if(result.projects.length>MAX)throw Error('Save up to 12 projects. Export or remove one first.');
  encodeUniversalShelf(result);return result;
}
export function removeUniversalProject(s:SceneShelf,id:string):SceneShelf{return {...s,projects:s.projects.filter(p=>p.id!==id)};}
export function importUniversalJson(raw:string,budget=256):UniversalScene{return parseScene(raw,budget);}

function requireProject(s:SceneShelf,id:string){const p=s.projects.find(p=>p.id===id);if(!p)throw Error('Project no longer exists.');return p;}
export function renameUniversalProject(s:SceneShelf,id:string,name:string,updated:number):SceneShelf {
  const p=requireProject(s,id);return saveUniversalProject(s,p.scene,name,updated,id,p);
}
export function duplicateUniversalProject(s:SceneShelf,sourceId:string,newId:string,name:string,updated:number):SceneShelf {
  const p=requireProject(s,sourceId);if(s.projects.some(other=>other.id===newId))throw Error('Copy needs a fresh project ID.');
  return saveUniversalProject(s,p.scene,name,updated,newId,p);
}

/** Try an independently written copy only if the primary cannot be decoded or validated.
 * No eager repair, overwrite or empty-library substitution on corruption. */
export async function readUniversalLibrary(store:{load:()=>Promise<string|null>;loadRecovery?:()=>Promise<string|null>}):Promise<{shelf:SceneShelf;recovered:boolean}> {
  let problem:unknown;
  try{
    const primary=await store.load();
    if(primary!==null)return {shelf:parseUniversalShelf(primary),recovered:false};
  }catch(e){problem=e instanceof Error?e:new Error('Saved library could not be read.');}
  const recovery=await store.loadRecovery?.();
  if(recovery!==undefined&&recovery!==null)return {shelf:parseUniversalShelf(recovery),recovered:true};
  if(problem!==undefined)throw problem;
  return {shelf:emptyUniversalShelf(),recovered:false};
}
