// Data-only scene format. Transforms compose parent position + rotation; scale is
// each mesh's full local extent, not a multiplier on descendant translations.
import {paints, parseParts, type Assembly} from './parts3d.ts';

export const universalShapes = ['box','sphere','cylinder','cone','torus','tube','pyramid','capsule','saddle','elbow','spring','gear','airfoil','ring','fairing','splitCollar','lens','tire','gable','cutBox','cutSphere','cutCylinder','lathe','extrusion'] as const;
export type UniversalShape = typeof universalShapes[number];
export type Vec3 = [number,number,number];
export const universalFinishes=['paint','alloy','copper','rubber','glass','matte'] as const;
export type UniversalFinish=typeof universalFinishes[number];
export type UniversalNode = {id:string;name:string;parentId?:string;shape:UniversalShape;color:string;position:Vec3;rotation:Vec3;scale:Vec3;visible:boolean;opacity:number;finish?:UniversalFinish;turns?:number;profile?:[number,number][];spin?:Vec3};
export type UniversalStep = {caption:string;targets:string[]};
export type UniversalScene = {version:1;id:string;title:string;nodes:UniversalNode[];steps?:UniversalStep[];groups?:{id:string;name:string;members:string[]}[];lockedIds?:string[]};
export const sceneBudgets = {low:96,medium:256,high:512} as const;
export const SCENE_BYTES = 512*1024;
const own=(o:object,k:string)=>Object.prototype.hasOwnProperty.call(o,k);
function bad():never {throw new Error('Invalid or oversized 3D scene.');}
function record(v:unknown, keys:readonly string[], required:readonly string[]):Record<string,unknown> {
  if(!v||typeof v!=='object'||Array.isArray(v))return bad();
  const proto=Object.getPrototypeOf(v);
  if(proto!==Object.prototype&&proto!==null)return bad();
  if(Object.keys(v).some(k=>!keys.includes(k))||required.some(k=>!own(v,k)))return bad();
  return v as Record<string,unknown>;
}
export function publicSceneText(v:unknown,max:number):v is string {
  return typeof v==='string' && v.trim().length>0 && v.length<=max
    && !/[\u0000-\u001f\u007f-\u009f\u200b-\u200f\u2028-\u202e\u2066-\u2069\ufeff]/u.test(v)
    && !/(?:[a-z][a-z0-9+.-]*:\/\/|(?:javascript|data|file|content):|<\/?[a-z][a-z0-9-]*(?:\s|\/?>)|(?:bearer\s+|sk-|github_pat_|gh[pousr]_|AIza)[\w.-]{10,})/iu.test(v);
}
const str=(v:unknown,max:number)=>publicSceneText(v,max)?v:bad();
const id=(v:unknown)=>typeof v==='string'&&/^[a-zA-Z][a-zA-Z0-9_-]{0,47}$/.test(v)&&!['constructor','prototype','__proto__'].includes(v)?v:bad();
function number(v:unknown,min:number,max:number){return typeof v==='number'&&Number.isFinite(v)&&v>=min&&v<=max?(v===0?0:v):bad();}
function vec(v:unknown,min:number,max:number):Vec3 {
  if(!Array.isArray(v)||v.length!==3)return bad();
  return [number(v[0],min,max),number(v[1],min,max),number(v[2],min,max)];
}
/** Data-only, low-complexity construction. No raw indices, formulas, code or network references. */
export function sceneProfile(shape:UniversalShape,raw:unknown):[number,number][]|undefined {
  if(shape!=='lathe'&&shape!=='extrusion')return raw===undefined?undefined:bad();
  if(!Array.isArray(raw)||raw.length<(shape==='lathe'?2:3)||raw.length>16)return bad();
  const p=raw.map(pair=>{
    if(!Array.isArray(pair)||pair.length!==2)return bad();
    return [number(pair[0],shape==='lathe'?0:-.5,.5),number(pair[1],-.5,.5)] as [number,number];
  });
  if(shape==='lathe'){
    if(!p.some(pt=>pt[0]>=.01)||p.at(-1)![1]-p[0][1]<.01)return bad();
    for(let i=1;i<p.length;i++)if(p[i][1]-p[i-1][1]<.001||(p[i][0]===0&&i!==p.length-1))return bad();
  }else{
    // Every nonincident corner must be strictly left of every directed edge.
    // This rejects repeated points, inward dents, edge crossings and zero-area polygons.
    for(let i=0;i<p.length;i++){const j=(i+1)%p.length,[x,y]=p[i],[u,v]=p[j];
      for(let k=0;k<p.length;k++)if(k!==i&&k!==j&&((u-x)*(p[k][1]-y)-(v-y)*(p[k][0]-x))<.0001)return bad();
    }
  }
  return p;
}
const baseKeys=['id','name','shape','color','position','rotation','scale','visible','opacity'];
/** Returns a detached, normalized copy. Use only this copy at native/disk/AI boundaries. */
export function validateScene(value:unknown,budget:number=sceneBudgets.medium):UniversalScene {
  const d=record(value,['version','id','title','nodes','steps','groups','lockedIds'],['version','id','title','nodes']);
  if(!Number.isInteger(budget)||budget<1||budget>sceneBudgets.high||d.version!==1||!Array.isArray(d.nodes)||!d.nodes.length||d.nodes.length>budget)return bad();
  const nodes:UniversalNode[]=[], map=new Map<string,UniversalNode>();
  for(const raw of d.nodes){
    const n=record(raw,[...baseKeys,'parentId','spin','finish','turns','profile'],baseKeys);
    const nodeId=id(n.id);
    if(map.has(nodeId)||!universalShapes.includes(n.shape as UniversalShape)||typeof n.color!=='string'||!/^#[\da-f]{6}$/i.test(n.color)||typeof n.visible!=='boolean')return bad();
    const node:UniversalNode={id:nodeId,name:str(n.name,80),shape:n.shape as UniversalShape,color:n.color.toUpperCase(),
      position:vec(n.position,-1000,1000),rotation:vec(n.rotation,-3600,3600),scale:vec(n.scale,.001,1000),
      visible:n.visible,opacity:number(n.opacity,0,1)};
    const profile=sceneProfile(node.shape,n.profile);if(profile)node.profile=profile;
    if(own(n,'turns')){
      if(node.shape!=='spring'||typeof n.turns!=='number'||!Number.isInteger(n.turns)||n.turns<1||n.turns>200)return bad();
      node.turns=n.turns;
    }
    if(own(n,'finish')){
      if(!universalFinishes.includes(n.finish as UniversalFinish))return bad();
      node.finish=n.finish as UniversalFinish;
    }
    if(own(n,'parentId'))node.parentId=id(n.parentId);
    if(own(n,'spin'))node.spin=vec(n.spin,-720,720);
    nodes.push(node);map.set(node.id,node);
  }
  for(const n of nodes){
    let p=n;
    for(let depth=0;p.parentId!==undefined;depth++){
      if(depth>=16||p.parentId===n.id)return bad();
      const parent=map.get(p.parentId);
      if(!parent)return bad();
      p=parent;
    }
  }
  const scene:UniversalScene={version:1,id:id(d.id),title:str(d.title,100),nodes};
  function refs(v:unknown,min:number,used:Set<string>):string[]{
    if(!Array.isArray(v)||v.length<min||v.length>map.size)return bad();
    return v.map(x=>{const k=id(x);if(!map.has(k)||used.has(k))return bad();used.add(k);return k;});
  }
  if(own(d,'groups')){
    if(!Array.isArray(d.groups)||d.groups.length>Math.floor(map.size/2))return bad();
    const taken=new Set<string>(),members=new Set<string>();
    scene.groups=d.groups.map(v=>{
      const g=record(v,['id','name','members'],['id','name','members']),key=id(g.id);
      if(taken.has(key)||map.has(key))return bad();taken.add(key);
      return {id:key,name:str(g.name,80),members:refs(g.members,2,members)};
    });
  }
  if(own(d,'lockedIds'))scene.lockedIds=refs(d.lockedIds,0,new Set());
  if(own(d,'steps')){
    if(!Array.isArray(d.steps)||d.steps.length>32)return bad();
    scene.steps=d.steps.map(v=>{
      const s=record(v,['caption','targets'],['caption','targets']);
      if(!Array.isArray(s.targets)||s.targets.length>32)return bad();
      const targets=s.targets.map(t=>id(t));
      if(new Set(targets).size!==targets.length||targets.some(t=>!map.has(t)))return bad();
      return {caption:str(s.caption,600),targets};
    });
  }
  return scene;
}
export function parseScene(json:string,budget:number=sceneBudgets.medium){
  // JS code units bound allocations independently of native UTF-8 byte caps.
  if(typeof json!=='string'||json.length>SCENE_BYTES)return bad();
  return validateScene(JSON.parse(json),budget);
}
export const palette:Record<typeof paints[number],string>={blue:'#5B9BFF',red:'#ED5860',green:'#38BF91',gold:'#FFB334',purple:'#B692FF',white:'#E9F5FF',gray:'#42536F',cyan:'#32CBDE'};
export function migrateAssembly(assembly:Assembly,sceneId:string,title:string):UniversalScene {
  const checked=parseParts(JSON.stringify(assembly.parts));
  if(!Array.isArray(assembly.hidden)||assembly.hidden.some(i=>!Number.isInteger(i)||i<0||i>=checked.parts.length))return bad();
  return validateScene({version:1,id:sceneId,title,nodes:checked.parts.map(([shape,color,x,y,z,w,h,d,rx,ry,rz],i)=>({
    id:'part-'+(i+1),name:shape+' '+(i+1),shape,color:palette[color],position:[x,y,z],rotation:[rx,ry,rz],
    scale:[w,h,d],visible:!assembly.hidden.includes(i),opacity:1
  }))});
}
