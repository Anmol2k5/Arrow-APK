// A bounded, reversible local modeling operation, not a photorealism or CAD service.
import type {UniversalFinish,UniversalNode,UniversalScene,Vec3} from './universalScene.ts';

function inferredFinish(n:UniversalNode):UniversalFinish|undefined{
  const label=n.name.toLowerCase();
  if(n.shape==='lens'||/\b(?:glazing|lens|windowpane)\b/.test(label))return 'glass';
  if(n.shape==='tire'||/\b(?:rubber|tyre|tire)\b/.test(label))return 'rubber';
  if(/\b(?:copper|winding)\b/.test(label))return 'copper';
  if(n.shape==='gear'||/\b(?:steel|aluminum|aluminium|chrome|shaft|axle|strut|bolt)\b/.test(label))return 'alloy';
  return;
}
/** Refine identified materials and round, solid rubber wheels. Never invent
 * detail for an unknown shape, modify unrelated branches, or exceed the real
 * device budget. Stable IDs, parents, paints, groups, animation and lesson
 * references are preserved. Ring plus hub is atomic at a budget boundary. */
export function refineLocalDetail(scene:UniversalScene,budget:number,roots?:readonly string[]){
  const byId=new Map(scene.nodes.map(n=>[n.id,n])),chosen=roots?new Set(roots):undefined,locked=new Set(scene.lockedIds??[]);
  const used=new Set([...byId.keys(),...(scene.groups??[]).map(g=>g.id)]),hubs:UniversalNode[]=[];
  let materials=0,wheels=0;
  const nodes=scene.nodes.map(n=>{
    let cur:UniversalNode|undefined=n,inScope=!chosen,depth=0;
    while(cur){
      if(locked.has(cur.id)||!cur.visible)return n;
      if(chosen?.has(cur.id))inScope=true;
      cur=cur.parentId?byId.get(cur.parentId):undefined;++depth;
    }
    if(!inScope||!n.opacity)return n;
    let out=n;
    // Preserve explicitly authored specialty finishes. May refine a general
    // paint or legacy default where the component has a specific material cue.
    const finish=inferredFinish(n);
    if(finish&&(!n.finish||n.finish==='paint')){out={...out,finish};++materials;}
    if(n.shape==='cylinder'&&out.finish==='rubber'&&/\b(?:wheel|tire|tyre)\b/i.test(n.name)
       &&n.scale[0]>=.01&&n.scale[1]>=.01&&n.scale[2]>=.01
       &&Math.max(n.scale[0],n.scale[2])<=1.08*Math.min(n.scale[0],n.scale[2])
       &&depth<=16&&scene.nodes.length+hubs.length<budget){
      let i=0,id:string;do{id=n.id.slice(0,35)+'-hub'+(++i);}while(used.has(id));used.add(id);
      out={...out,shape:'tire'};
      hubs.push({id,parentId:n.id,name:(n.name.slice(0,69)+' alloy hub').trim(),shape:'cylinder',finish:'alloy',color:'#B9C0C8',
        position:[0,0,0],rotation:[0,0,0],scale:[n.scale[0]*.62,n.scale[1]*.86,n.scale[2]*.62] as Vec3,
        visible:true,opacity:n.opacity});++wheels;
    }
    return out;
  });
  return {scene:wheels||materials?{...scene,nodes:[...nodes,...hubs]}:scene,materials,wheels};
}
