// Portable, data-only inverses for the two reversible view modes. No general
// undo log, transient input, screenshots, narration, or executable operations.
import type {SceneHistory} from './universalEdits.ts';
import type {UniversalScene,Vec3} from './universalScene.ts';
export type EditRecovery={
 exploded?:{id:string;origin:Vec3;offset:Vec3}[];
 isolated?:{id:string;wasVisible:boolean;opacity:number}[];
 groupSelection?:string[];
};
function fail():never{throw new Error('Invalid saved view recovery.');}
function object(v:unknown,keys:string[]):v is Record<string,unknown>{
 return v!==null&&typeof v==='object'&&!Array.isArray(v)&&Object.keys(v).every(k=>keys.includes(k));
}
function vector(v:unknown):Vec3{
 if(!Array.isArray(v)||v.length!==3||!v.every(n=>typeof n==='number'&&Number.isFinite(n)&&Math.abs(n)<=1000))fail();
 return [...v] as Vec3;
}
export function parseEditRecovery(v:unknown,scene:UniversalScene,selectedId:string|null):EditRecovery{
 if(!object(v,['exploded','isolated','groupSelection'])||!Object.keys(v).length)fail();
 const result:EditRecovery={},ids=new Set(scene.nodes.map(n=>n.id));
 const entries=(input:unknown,atLeast=1):unknown[]=>{if(!Array.isArray(input)||input.length<atLeast||input.length>ids.size)fail();return input;};
 const checkId=(input:unknown,seen:Set<string>):string=>{
  if(typeof input!=='string'||!ids.has(input)||seen.has(input))fail();seen.add(input);return input;
 };
 if('exploded'in v){
  const seen=new Set<string>();result.exploded=entries(v.exploded).map(x=>{
   if(!object(x,['id','origin','offset']))fail();
   return {id:checkId(x.id,seen),origin:vector(x.origin),offset:vector(x.offset)};
  });
 }
 if('isolated'in v){
  const seen=new Set<string>();result.isolated=entries(v.isolated).map(x=>{
   if(!object(x,['id','wasVisible','opacity'])||typeof x.wasVisible!=='boolean'||typeof x.opacity!=='number'||!Number.isFinite(x.opacity)||x.opacity<0||x.opacity>1)fail();
   return {id:checkId(x.id,seen),wasVisible:x.wasVisible,opacity:x.opacity};
  });
 }
 if('groupSelection'in v){
  if(selectedId!==null)fail();const seen=new Set<string>();result.groupSelection=entries(v.groupSelection,2).map(x=>checkId(x,seen));
 }
 return result;
}
export function captureEditRecovery(h:SceneHistory):EditRecovery|undefined{
 if(!h.explodedBase&&!h.isolationBase&&!(h.activeIds&&h.activeIds.length>1))return;
 const raw:EditRecovery={};const ids=h.scene.nodes.map(n=>n.id);
 const exploded=ids.filter(id=>h.explodedBase&&Object.hasOwn(h.explodedBase,id)&&h.explodedOffsets&&Object.hasOwn(h.explodedOffsets,id))
  .map(id=>({id,origin:h.explodedBase![id],offset:h.explodedOffsets![id]}));
 if(exploded.length)raw.exploded=exploded;
 const isolated=ids.filter(id=>h.isolationBase&&Object.hasOwn(h.isolationBase,id)).map(id=>({id,wasVisible:h.isolationBase![id].visible,opacity:h.isolationBase![id].opacity}));
 if(isolated.length)raw.isolated=isolated;
 if(!h.selection&&h.activeIds&&h.activeIds.length>1&&h.activeIds.every(id=>ids.includes(id)))raw.groupSelection=[...h.activeIds];
 return Object.keys(raw).length?parseEditRecovery(raw,h.scene,h.selection??null):undefined;
}
export function restoreEditRecovery(h:SceneHistory,recovery:EditRecovery|undefined):SceneHistory{
 if(!recovery)return h;
 const s=parseEditRecovery(recovery,h.scene,h.selection??null),next={...h};
 if(s.exploded){next.explodedBase=Object.create(null);next.explodedOffsets=Object.create(null);
  for(const {id,origin,offset} of s.exploded){next.explodedBase![id]=origin;next.explodedOffsets![id]=offset;}
 }
 if(s.isolated){next.isolationBase=Object.create(null);for(const {id,wasVisible,opacity} of s.isolated)next.isolationBase![id]={visible:wasVisible,opacity};}
 if(s.groupSelection)next.activeIds=s.groupSelection;
 return next;
}
