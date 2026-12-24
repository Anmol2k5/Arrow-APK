import {parseScene,validateScene,publicSceneText,type UniversalScene} from './universalScene.ts';
export type CameraBookmark={version:1;projection:'perspective'|'orthographic';view:number[]};
export type SceneProject={id:string;name:string;updated:number;scene:UniversalScene;thumbnail?:string;bookmarks?:CameraBookmark[]};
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
export type SceneShelf={version:1;projects:SceneProject[];draft:UniversalScene|null};
const MAX=12;
const LIMIT=1_700_000;
export const emptyUniversalShelf=():SceneShelf=>({version:1,projects:[],draft:null});
export function encodeUniversalShelf(s:SceneShelf):string {
  const str=JSON.stringify(s);
  if(str.length>LIMIT)throw Error('Scene library is full. Export or remove a project first.');
  return str;
}
export function parseUniversalShelf(raw:string|null):SceneShelf {
  if(raw===null)return emptyUniversalShelf();
  if(typeof raw!=='string'||raw.length>LIMIT)throw Error('Saved scene library is invalid.');
  const x=JSON.parse(raw);
  if(!x||x.version!==1||!Array.isArray(x.projects)||x.projects.length>MAX||
     Object.keys(x).some(k=>!['version','projects','draft'].includes(k)))throw Error('Saved scene library is invalid.');
  const ids=new Set<string>();
  const projects=x.projects.map((p:SceneProject)=>{
    if(!p||Object.keys(p).some(k=>!['id','name','updated','scene','thumbnail','bookmarks'].includes(k))||
       typeof p.id!=='string'||!/^project-[a-z0-9-]{1,80}$/.test(p.id)||ids.has(p.id)||
       !publicSceneText(p.name,80)||!Number.isSafeInteger(p.updated)||p.updated<0)throw Error('Invalid project.');
    ids.add(p.id);
    if(p.bookmarks!==undefined&&(!Array.isArray(p.bookmarks)||p.bookmarks.length>3))throw Error('Invalid bookmarks.');
    return {id:p.id,name:p.name,updated:p.updated,scene:validateScene(p.scene,512),
      ...(p.thumbnail!==undefined?{thumbnail:checkThumbnail(p.thumbnail)}:{}),
      ...(p.bookmarks!==undefined?{bookmarks:p.bookmarks.map(parseCameraBookmark)}:{})};
  });
  return {version:1,projects,draft:x.draft===null?null:validateScene(x.draft,512)};
}
export function saveUniversalProject(s:SceneShelf,scene:UniversalScene,name:string,updated:number,id:string,preview?:{thumbnail?:string;bookmarks?:CameraBookmark[]}):SceneShelf {
  if(!publicSceneText(name.trim(),80)||!Number.isSafeInteger(updated)||!/^project-[a-z0-9-]{1,80}$/.test(id))throw Error('Use a valid project name.');
  const old=s.projects.find(p=>p.id===id),same=old&&JSON.stringify(old.scene)===JSON.stringify(scene);
  const thumb=preview?.thumbnail??(same?old.thumbnail:undefined);
  const bookmarks=preview?.bookmarks??(same?old.bookmarks:undefined);
  if(bookmarks&&bookmarks.length>3)throw Error('Save up to three camera bookmarks.');
  const project={id,name:name.trim(),updated,scene:validateScene(scene,512),
    ...(thumb?{thumbnail:checkThumbnail(thumb)}:{}),...(bookmarks?{bookmarks:bookmarks.map(parseCameraBookmark)}:{})};
  const result={...s,projects:[project,...s.projects.filter(p=>p.id!==id)]};
  if(result.projects.length>MAX)throw Error('Save up to 12 projects. Export or remove one first.');
  encodeUniversalShelf(result);return result;
}
export function removeUniversalProject(s:SceneShelf,id:string):SceneShelf{return {...s,projects:s.projects.filter(p=>p.id!==id)};}
export function importUniversalJson(raw:string,budget=256):UniversalScene{return parseScene(raw,budget);}
