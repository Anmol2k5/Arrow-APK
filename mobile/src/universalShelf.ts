import {parseScene,validateScene,publicSceneText,type UniversalScene} from './universalScene.ts';
export type SceneProject={id:string;name:string;updated:number;scene:UniversalScene};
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
    if(!p||Object.keys(p).some(k=>!['id','name','updated','scene'].includes(k))||
       typeof p.id!=='string'||!/^project-[a-z0-9-]{1,80}$/.test(p.id)||ids.has(p.id)||
       !publicSceneText(p.name,80)||!Number.isSafeInteger(p.updated)||p.updated<0)throw Error('Invalid project.');
    ids.add(p.id);
    return {id:p.id,name:p.name,updated:p.updated,scene:validateScene(p.scene,512)};
  });
  return {version:1,projects,draft:x.draft===null?null:validateScene(x.draft,512)};
}
export function saveUniversalProject(s:SceneShelf,scene:UniversalScene,name:string,updated:number,id:string):SceneShelf {
  if(!publicSceneText(name.trim(),80)||!Number.isSafeInteger(updated)||!/^project-[a-z0-9-]{1,80}$/.test(id))throw Error('Use a valid project name.');
  const project={id,name:name.trim(),updated,scene:validateScene(scene,512)};
  const result={...s,projects:[project,...s.projects.filter(p=>p.id!==id)]};
  if(result.projects.length>MAX)throw Error('Save up to 12 projects. Export or remove one first.');
  encodeUniversalShelf(result);return result;
}
export function removeUniversalProject(s:SceneShelf,id:string):SceneShelf{return {...s,projects:s.projects.filter(p=>p.id!==id)};}
export function importUniversalJson(raw:string):UniversalScene{return parseScene(raw,256);}
