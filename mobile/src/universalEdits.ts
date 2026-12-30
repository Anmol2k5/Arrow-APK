import {palette, publicSceneText, validateScene, sceneBudgets, universalShapes, universalFinishes, type UniversalScene,type UniversalNode,type Vec3} from './universalScene.ts';
import {refineLocalDetail} from './universalDetail.ts';
import {containedParts, transformNodes} from './universalTransforms.ts';
import type {UniversalFinish} from './universalScene.ts';
type PaintChange={id:string;before:string;after:string};
type RestoreTag={kind:'hide'|'delete';ids:string[]};
type Snapshot={restore?:RestoreTag;scene:UniversalScene;selection?:string;activeIds?:string[];explodedBase?:Record<string,Vec3>;explodedOffsets?:Record<string,Vec3>;isolationBase?:Record<string,{visible:boolean;opacity:number}>;selectionTrail?:string[];paint?:PaintChange[]};
export type SceneHistory={budget:number;scene:UniversalScene;selection?:string;activeIds?:string[];original:UniversalScene;past:Snapshot[];future:Snapshot[];explodedBase?:Record<string,Vec3>;explodedOffsets?:Record<string,Vec3>;isolationBase?:Record<string,{visible:boolean;opacity:number}>;selectionTrail?:string[]};
export type SceneChoice={history:SceneHistory;selectedId?:string;resume:string;candidates:{id:string;name:string}[]};
export type EditResult={choice?:SceneChoice;history:SceneHistory;kind:'edited'|'focus'|'clarify'|'unknown';message:string;targetId?:string};
const paints:Record<string,string>={...palette,grey:palette.gray,black:'#15181C',silver:'#B9C0C8',orange:'#F38640',yellow:'#FFD84A',pink:'#EE9DCB',brown:'#A36742',neela:palette.blue,nila:palette.blue,'नीला':palette.blue,laal:palette.red,lal:palette.red,'लाल':palette.red,hara:palette.green,'हरा':palette.green};
const norm=(text:string)=>text.normalize('NFKC').replace(/([a-z])([A-Z])/g,'$1 $2').toLowerCase().trim().replace(/[.!?।]+$/u,'').replace(/([\p{L}\d])[-_](?=[\p{L}\d])/gu,'$1 ').replace(/\s+/gu,' ');
function snap(h:SceneHistory):Snapshot{return {scene:h.scene,selection:h.selection,activeIds:h.activeIds,explodedBase:h.explodedBase,explodedOffsets:h.explodedOffsets,isolationBase:h.isolationBase,selectionTrail:h.selectionTrail};}
export function createSceneHistory(raw:UniversalScene,budget:number=sceneBudgets.medium):SceneHistory {
  const scene=validateScene(raw,budget);return {budget,scene,original:scene,past:[],future:[]};
}
function family(nodes:UniversalNode[],ids:Set<string>){
  let old=0;while(old!==ids.size){old=ids.size;for(const n of nodes)if(n.parentId&&ids.has(n.parentId))ids.add(n.id);}
  return ids;
}
function matches(n:UniversalNode,q:string,partial:boolean){
  const name=norm(n.name),id=norm(n.id);
  if(!partial)return name===q||id===q;
  const words=q.split(' ');return [name,id].some(label=>{
    const tokens=label.split(' ');return words.every(word=>tokens.includes(word)||tokens.includes(word.replace(/s$/,'')||word));
  });
}
export function resolveSceneTargets(scene:UniversalScene,query:string,selected?:string,trail:readonly string[]=[]):{ids:string[];ambiguous:boolean} {
  let q=norm(query).replace(/^(?:(?:the|a|an) )/,'');
  let many=false;
  if(/^(?:previous object|previous (?:one|selection)|last selected object)$/.test(q)){
    const id=trail.find(x=>x!==selected&&scene.nodes.some(n=>n.id===x));return id?{ids:[id],ambiguous:false}:{ids:[],ambiguous:true};
  }
  if(/^(?:it|this|that|that one|this one|selected(?: object| part)?|isko|इसे|इसको)$/.test(q)||q===''){
    return selected&&scene.nodes.some(n=>n.id===selected)?{ids:[selected],ambiguous:false}:!selected&&q==='it'&&scene.nodes.length===1?{ids:[scene.nodes[0].id],ambiguous:false}:{ids:[],ambiguous:true};
  }
  // Exact ID (no normalization) is the durable address; aliases are candidates, never authority.
  const raw=query.trim(),pinned=raw.startsWith('#')?scene.nodes.find(n=>n.id===raw.slice(1)):undefined;
  if(pinned)return {ids:[pinned.id],ambiguous:false};
  const groups=(scene.groups??[]).filter(g=>norm(g.name)===q||norm(g.id)===q);
  if(groups.length)return groups.length===1&&!scene.nodes.some(n=>matches(n,q,false))?{ids:groups[0].members.slice(),ambiguous:false}:{ids:[],ambiguous:true};
  if(/^(?:whole (?:scene|model)|everything|all parts|model)$/.test(q))return {ids:scene.nodes.map(n=>n.id),ambiguous:false};
  if(/^(?:all|both) /.test(q)){many=true;q=q.replace(/^(?:all|both) /,'');}
  const color=q.match(/^([a-z]+) (?:parts|objects)$/);
  if(color&&paints[color[1]])return {ids:scene.nodes.filter(n=>n.color===paints[color[1]]).map(n=>n.id),ambiguous:false};
  q=q.replace(/^(left|right) one$/,'$1').replace(/(?: we were looking at)$/,'').trim();
  const exact=scene.nodes.filter(n=>matches(n,q,false));
  const options=exact.length&&!many?exact:scene.nodes.filter(n=>matches(n,q,true));
  // Explicit plurals such as “the wings” may target multiple singular-labelled wings;
  // never interpret a singular word ending in s (e.g. glass/chassis) as a blanket edit.
  const words=q.split(' '),last=words.at(-1)!;
  if(options.length>1&&last.endsWith('s')&&!last.endsWith('ss')&&!last.endsWith('is')&&!last.endsWith('us')&&options.every(n=>[norm(n.name),norm(n.id)].some(k=>k.split(' ').includes(last.slice(0,-1)))))many=true;
  if(options.length<=1||many)return {ids:options.map(n=>n.id),ambiguous:false};
  if(selected&&options.some(n=>n.id===selected)&&query.includes('we were looking at'))return {ids:[selected],ambiguous:false};
  return {ids:[],ambiguous:true};
}
function trailFor(h:SceneHistory,id?:string){return [...new Set([id,h.selection,...(h.selectionTrail??[])].filter((x):x is string=>!!x))].slice(0,20);}
function lockConflict(old:UniversalScene,next:UniversalScene){
  const a=new Map(old.nodes.map(n=>[n.id,n])),b=new Map(next.nodes.map(n=>[n.id,n]));
  for(const id of old.lockedIds??[]){
    const from=a.get(id),to=b.get(id);
    if(!from||!to||JSON.stringify(from)!==JSON.stringify(to))return true;
    // Transforming/hiding/re-parenting a locked child's ancestor affects its world appearance.
    let p=from.parentId;while(p){const x=a.get(p)!,y=b.get(p);
      if(!y||x.parentId!==y.parentId||x.visible!==y.visible||JSON.stringify([x.position,x.rotation,x.spin])!==JSON.stringify([y.position,y.rotation,y.spin]))return true;
      p=x.parentId;
    }
  }return false;
}
function transact(h:SceneHistory,scene:UniversalScene,ids:string[],msg:string,explodedBase=h.explodedBase):EditResult {
  try{
    const next=validateScene(scene,h.budget);
    if(lockConflict(h.scene,next))return {kind:'clarify',message:'Unlock the affected component first. Nothing changed.',history:h};
    const selected=ids.length===1?ids[0]:ids.length>1?undefined:h.selection;
    const activeIds=ids.length>1?[...ids]:ids.length?undefined:h.activeIds?.every(id=>next.nodes.some(n=>n.id===id))?h.activeIds:undefined;
    return {kind:'edited',message:msg,history:{...h,scene:next,past:[...h.past.slice(-39),snap(h)],future:[],activeIds,selectionTrail:trailFor(h,selected).filter(x=>next.nodes.some(n=>n.id===x)),selection:next.nodes.some(n=>n.id===selected)?selected:undefined,explodedBase}};
  }catch{return {kind:'clarify',message:'That would exceed this scene’s limits. Nothing changed.',history:h};}
}

function tagRestore(result:EditResult,tag:RestoreTag):EditResult{
 if(result.kind==='edited'){const p=result.history.past;
  result.history={...result.history,past:[...p.slice(0,-1),{...p[p.length-1],restore:tag}]};}
 return result;
}
/** Invert only a user-recorded hide/removal. Never undo a different change on
 * a conversational pronoun; ambiguous selection, topology or ID reuse abstains. */
function restoreComponents(h:SceneHistory,explicitKind?:RestoreTag['kind']):EditResult{
 const fail=(message:string):EditResult=>({kind:'clarify',message,history:h});
 if(h.isolationBase)return fail('Exit isolation before restoring components.');
 const i=h.past.findLastIndex(s=>s.restore!==undefined&&(!explicitKind||s.restore.kind===explicitKind));if(i<0)return fail('No recorded component removal or hide to restore in this session.');
 const before=h.past[i],tag=before.restore!,after=h.past[i+1]?.scene??h.scene,ids=new Set(tag.ids);
 if(before.scene.id!==h.scene.id||after.id!==h.scene.id)return fail('That edit belongs to a different scene.');
 if(!explicitKind&&i<h.past.length-1)return fail('There have been other edits. Say “restore the last '+(tag.kind==='hide'?'hidden':'removed')+' part” to keep them.');
 const then=new Map(before.scene.nodes.map(n=>[n.id,n])),now=new Map(h.scene.nodes.map(n=>[n.id,n]));
 const same=(a:unknown,b:unknown)=>JSON.stringify(a)===JSON.stringify(b);
 if(tag.kind==='hide'){
   if(!tag.ids.every(id=>now.get(id)?.visible===false&&then.get(id)?.visible===true))return fail('Those components have already changed or been restored.');
   return transact(h,{...h.scene,nodes:h.scene.nodes.map(n=>ids.has(n.id)?{...n,visible:true}:n)},[],'Previously hidden components are visible again. Other edits were kept.');
 }
 if(tag.ids.some(id=>now.has(id)||!then.has(id)))return fail('A removed ID is already present. Nothing was overwritten.');
 if(!same(h.scene.steps,after.steps)||!same(h.scene.groups,after.groups))return fail('The lesson or group layout changed after removal. Nothing was overwritten.');
 const frame=(n:UniversalNode)=>[n.parentId,n.position,n.rotation,n.spin,n.scale];
 for(const id of ids){
   let parent=then.get(id)?.parentId;
   while(parent){
     const a=then.get(parent),b=now.get(parent);if(!a||(!ids.has(parent)&&(!b||!same(frame(a),frame(b))||h.scene.lockedIds?.includes(parent))))return fail('A parent was moved, locked or removed. No component was restored.');
     parent=a.parentId;
   }
 }
 // Reinsert each removed subtree at its original anchor, not at a fixed index:
 // unrelated freshly inserted components keep their current ordering.
 const list=[...h.scene.nodes];let anchor=list.length;
 for(let j=before.scene.nodes.length-1;j>=0;j--){const old=before.scene.nodes[j];
   if(ids.has(old.id))list.splice(anchor,0,old);else{const index=list.findIndex(n=>n.id===old.id);if(index>=0)anchor=index;}}
 const {groups:_groups,steps:_steps,...kept}=h.scene;
 return transact(h,{...kept,nodes:list,...(before.scene.groups?{groups:before.scene.groups}:{}),...(before.scene.steps?{steps:before.scene.steps}:{})},[],'Restored the removed components, group membership and lesson targets. Other edits were kept.');
}

export function applySceneCommand(h:SceneHistory,raw:string,selectedId?:string):EditResult {
  const out=(kind:EditResult['kind'],message:string):EditResult=>({history:h,kind,message});
  if(!publicSceneText(raw,180))return out('unknown','Unrecognized scene command.');
  let command=norm(raw);const nodes=h.scene.nodes;
  command=command.replace(/^make (.+) spin$/,'spin $1').replace(/^slow it down$/,'slow down')
    .replace(/^show me inside$/,'show me inside it').replace(/^show all (?:components|parts) separately$/,'explode assembly')
    .replace(/^put everything back(?: together)?$/,'reassemble')
    .replace(/^show (?:me )?the inside$/,'show me inside it')
    .replace(/^show only (.+)$/,'isolate $1').replace(/^undo (?:the )?last (?:edit|change)$/,'undo');
  const chosen=selectedId??h.selection;
  if(h.scene.id==='laptop'){
    const lid=nodes.find(n=>n.id==='lidHinge'&&n.parentId==='base'&&n.shape==='box');
    const deck=nodes.find(n=>n.id==='keyboardDeck'&&n.parentId==='base'&&n.shape==='box');
    if(lid&&/^(?:open|close) (?:the |laptop )?lid$/.test(command)){
      const desired=command.startsWith('close')?88:-12;
      if(lid.rotation[0]===desired)return out('clarify','The lid is already in that position.');
      // Absolute local hinge angle, so repeated open/close never accumulates
      // changes to the children or breaks world transforms after rotating the base.
      return transact(h,{...h.scene,nodes:nodes.map(n=>n===lid?{...n,rotation:[desired,n.rotation[1],n.rotation[2]]}:n)},[lid.id],desired===88?'Closed the laptop lid.':'Opened the laptop lid.');
    }
    if(deck&&/^(?:show|hide)(?: the)? laptop internals$/.test(command))
      return applySceneEdit(h,{type:command.startsWith('show')?'hide':'show',ids:[deck.id]});
  }
  if(/^(?:make (?:it|the model|this model) more realistic|refine (?:the )?(?:materials|model detail)|isko aur realistic banao|इसे और वास्तविक बनाओ)$/u.test(command)){
    if(chosen&&!nodes.some(n=>n.id===chosen))return out('clarify','The selected part is no longer present.');
    // Explicitly requesting the model targets the entire document. Otherwise
    // respect the latest component/group selection and all object locks.
    const scope=/the model|this model|model detail/.test(command)?undefined:chosen?[chosen]:h.activeIds;
    const refined=refineLocalDetail(h.scene,h.budget,scope);
    if(refined.scene===h.scene)return out('clarify','No additional local material or wheel detail fits the current selection and device budget. Nothing changed.');
    return transact(h,refined.scene,[],`Refined ${refined.materials} material finishes and ${refined.wheels} wheel assemblies. Undo is available.`);
  }
  const resolve=(target:string)=>{
    if(!chosen&&h.activeIds?.length&&/^(?:it|this|that|them|those|these|the group|the selection|the selected parts)$/.test(norm(target))){
      return h.activeIds.every(id=>nodes.some(n=>n.id===id))?{ids:[...h.activeIds],ambiguous:false}:{ids:[],ambiguous:true};
    }
    return resolveSceneTargets(h.scene,target,chosen,h.selectionTrail);
  };
  const gm=/^group (.+?) (?:as|into) (.+)$/.exec(command);
  if(gm){const items=gm[1].split(/, ?| and /);const targets=items.map(resolve);
    if(targets.some(t=>t.ambiguous||!t.ids.length))return out('clarify','Choose unambiguous parts for the group.');
    return applySceneEdit(h,{type:'group',ids:targets.flatMap(t=>t.ids),name:gm[2]});
  }
  if(command.startsWith('ungroup ')){
    const q=command.slice(8).replace(/^the /,''),groups=(h.scene.groups??[]).filter(g=>norm(g.id)===q||norm(g.name)===q);
    return groups.length===1?applySceneEdit(h,{type:'ungroup',groupId:groups[0].id}):out('clarify','Choose one named group to ungroup.');
  }
  const cut=/^(?:cross[ -]?section|section|cut away) (.+)$/.exec(command),uncut=/^(?:end section|restore solid|unsection) (.+)$/.exec(command);
  if(cut||uncut){const r=resolve((cut??uncut)![1]);return r.ambiguous||!r.ids.length?out('clarify','Choose unambiguous components to section.'):applySceneEdit(h,{type:cut?'section':'unsection',ids:r.ids});}
  const lk=/^(lock|unlock) (.+)$/.exec(command);
  if(lk){const res=resolve(lk[2]);return res.ambiguous||!res.ids.length?out('clarify','Choose an unambiguous component to lock or unlock.'):applySceneEdit(h,{type:lk[1]==='lock'?'lock':'unlock',ids:res.ids});}
  if(/^(?:end isolation|exit isolation|unisolate|restore (?:previous )?visibility)$/.test(command))return applySceneEdit(h,{type:'unisolate'});
  if(/^(?:undo|revert) (?:the |last )?(?:colour|color|paint)(?: change)?$/.test(command)){
    // Invert only a recorded paint transaction: keep later geometry edits, visibility,
    // teaching steps and camera. Never resurrect a deleted object or clobber a newer colour.
    for(let i=h.past.length-1;i>=0;i--){
      const edits=h.past[i].paint;if(!edits?.length)continue;
      const current=new Map(nodes.map(n=>[n.id,n] as const));
      if(edits.every(e=>current.get(e.id)?.color===e.before))continue;
      if(edits.some(e=>current.get(e.id)?.color!==e.after))return out('clarify','That colour edit no longer matches the current parts. Nothing changed.');
      const revert=new Map(edits.map(e=>[e.id,e.before] as const));
      return transact(h,{...h.scene,nodes:nodes.map(n=>revert.has(n.id)?{...n,color:revert.get(n.id)!}:n)},[],'Reverted the previous colour change; later edits were kept.');
    }
    return out('clarify','No reversible colour change remains in this history.');
  }
  const restoreRequest=/^(?:put (?:it|that|them) back|bring (?:it|that|them) back|restore the last (?:removed|hidden) (?:part|parts|components?)|(?:isko|usko|ise) (?:wapas|vapas) (?:lagao|lao)|(?:इसे|उसको|इसको) वापस (?:लगाओ|लाओ))$/u;
  if(restoreRequest.test(command))return restoreComponents(h,command.startsWith('restore the last hidden')?'hide':command.startsWith('restore the last removed')?'delete':undefined);
  if(/^(?:undo(?: that)?|wapas karo|वापस करो)$/.test(command)){
    const s=h.past.at(-1);return s?{kind:'edited',message:'Undone.',history:{...h,...s,past:h.past.slice(0,-1),future:[...h.future,{...snap(h),paint:s.paint,restore:s.restore}]}}:out('clarify','Nothing to undo.');
  }
  if(/^(?:redo(?: that)?|dobara karo|दोबारा करो)$/.test(command)){
    const s=h.future.at(-1);return s?{kind:'edited',message:'Redone.',history:{...h,...s,past:[...h.past,{...snap(h),paint:s.paint,restore:s.restore}],future:h.future.slice(0,-1)}}:out('clarify','Nothing to redo.');
  }
  if(/^(?:restore original(?: scene| model)?|reset (?:model|scene))$/.test(command)){
    if(h.scene.lockedIds?.length)return out('clarify','Unlock the protected components before restoring the original model.');
    const r=transact(h,h.original,[],'Original model restored.');if(r.kind==='edited'){r.history.explodedBase=undefined;r.history.explodedOffsets=undefined;r.history.isolationBase=undefined;}return r;
  }
  if(/^(?:explode(?: assembly| model)?|separate (?:(?:the|its) )?(?:parts|components)|alag karo|अलग करो)$/.test(command)){
    if(h.explodedBase)return out('clarify','Parts are already separated.');
    const base:Record<string,Vec3>=Object.create(null);
    const offsets:Record<string,Vec3>=Object.create(null);
    const centres=new Map<string,number>();
    const centre=(n:UniversalNode)=>(n.parentId??'')+':'+n.position.join(',');
    for(const n of nodes){const k=centre(n);centres.set(k,(centres.get(k)??0)+1);}
    const altered=nodes.map((n,i)=>{
      base[n.id]=n.position;
      // Give concentric components distinct deterministic directions too.
      const nonzero=n.position.some(x=>Math.abs(x)>1e-8)&&centres.get(centre(n))===1,angle=i*2.3999632297;
      const k=Math.max(.15,Math.min(...n.scale)*.6);
      const delta:Vec3=nonzero?n.position.map(x=>x*.42) as Vec3:[k*Math.cos(angle),k*((i%3)-1)*.6,k*Math.sin(angle)];
      offsets[n.id]=delta;return {...n,position:n.position.map((x,k)=>x+delta[k]) as Vec3};
    });
    const r=transact(h,{...h.scene,nodes:altered},[],'Parts separated.',base);if(r.kind==='edited')r.history.explodedOffsets=offsets;return r;
  }
  if(/^(?:reassemble|assemble|restore assembly|put it (?:back )?together|जोड़ो)$/.test(command)){
    if(!h.explodedBase)return out('clarify','Parts are already assembled.');
    const r=transact(h,{...h.scene,nodes:nodes.map(n=>{
      const base=h.explodedBase?.[n.id],offset=h.explodedOffsets?.[n.id];if(!base)return n;
      return {...n,position:offset?n.position.map((x,i)=> x===base[i]+offset[i]?base[i]:Number((x-offset[i]).toFixed(10))) as Vec3:base};
    })},[],'Assembly restored.');
    if(r.kind==='edited'){r.history.explodedBase=undefined;r.history.explodedOffsets=undefined;}return r;
  }
  command=command.replace(/^(?:isko|इसे|इसको) (.+?) (?:kar do|karo|कर दो|करो)$/u,'make it $1')
    .replace(/^(?:thoda |थोड़ा )?(?:slow karo|धीमा करो)$/u,'slow down')
    .replace(/^(?:ab )?(.+?) ke andar zoom karo$/u,'show me inside the $1')
    .replace(/^iska andar ka part dikhao$/,'show me inside it');
  const selection=chosen;
  let op='',q='',arg='',m:RegExpExecArray|null,axis=1,amount=0;
  const add=/^(?:add|attach) (?:an? )?(?:([a-z]+) )?([a-z]+)(?: (?:to|on) (.+))?$/.exec(command);
  if(add){
    const color=add[1]?paints[add[1]]:palette.cyan;
    const shape=universalShapes.find(s=>s===add[2]);
    if(!color||!shape)return out('clarify','Name a supported shape and colour, for example “add a blue sphere”.');
    const match=add[3]?resolveSceneTargets(h.scene,add[3],selection):{ids:[],ambiguous:false};
    if(add[3]&&(match.ambiguous||match.ids.length!==1))return out('clarify','Choose a single parent for the new part.');
    const p=nodes.find(n=>n.id===match.ids[0]);
    const size=p?Math.min(100,Math.max(.01,Math.min(...p.scale)*.6)):1;
    const x=p?0:Math.max(0,...nodes.filter(n=>!n.parentId).map(n=>n.position[0]+n.scale[0]/2))+size*.6;
    let i=1;while(nodes.some(n=>n.id===shape+'-new'+i))i++;
    const next:UniversalNode={id:shape+'-new'+i,name:(add[1]?add[1]+' ':'')+shape+' '+i,shape,color,visible:true,opacity:1,
      position:[x,p?(p.scale[1]+size)*.5:0,0],scale:[size,size,size],rotation:[0,0,0],...(p?{parentId:p.id}:{})};
    return transact(h,{...h.scene,nodes:[...nodes,next]},[next.id],'Added '+next.name+'.');
  }
  if((m=/^(?:give|apply to) (.+?) (?:a |an )?(paint|alloy|copper|rubber|glass|matte) finish$/.exec(command))){q=m[1];op='finish';arg=m[2];}
  else if((m=/^set (.+?) to (\d{1,3}) turns$/.exec(command))){q=m[1];op='turnCount';amount=Number(m[2]);}
  else if((m=/^make (.+?) (wider|narrower|taller|shallower|deeper|longer|shorter)(?: by (\d{1,3}(?:\.\d{1,2})?) ?(?:percent|%))?$/.exec(command))){
    q=m[1];op='dimension';arg=m[2];
    const percent=m[3]===undefined?20:Number(m[3]);
    amount=1+percent/100*(['narrower','shallower','shorter'].includes(arg)?-1:1);
    if(!Number.isFinite(amount)||percent<=0||amount<.25||amount>4)return out('clarify','Choose a size change between 0.25× and 4× the current dimension.');
  }
  else if((m=/^(?:make|paint|colour|color) (.+?) (#[0-9a-f]{6}|[a-z\p{L}\p{M}]+)$/u.exec(command))){
    q=m[1];arg=m[2];op=(paints[arg]||/^#[0-9a-f]{6}$/.test(arg))?'paint':arg==='transparent'||arg==='opaque'?'opacity':arg==='bigger'||arg==='larger'||arg==='smaller'?'resize':'';
  } else if((m=/^(?:show me inside|show inside|inspect inside) (.+)$/.exec(command))){q=m[1];op='inside';}
  else if((m=/^(?:(?:zoom in|focus|zoom) (?:on |into )?|select )(.+)$/.exec(command))){q=m[1];op='focus';}
  else if((m=/^rotate (.+?) (?:by )?([+-]?\d{1,3}(?:\.\d{1,2})?) degrees?(?: (?:around|about|on) (?:the )?([xyz])(?: axis)?)?$/.exec(command))){
    op='turn';q=m[1];amount=Number(m[2]);axis=['x','y','z'].indexOf(m[3]??'y');
    if(Math.abs(amount)>360)return out('clarify','Use a rotation of at most 360 degrees.');
  }
  else if((m=/^move (.+?) (left|right|up|down|forward|back)(?: (?:by )?(\d{1,3}(?:\.\d{1,2})?)(?: units?)?)?$/.exec(command))){
    op='translate';q=m[1];axis=['left','right'].includes(m[2])?0:['up','down'].includes(m[2])?1:2;
    amount=(m[3]?Number(m[3]):1)*(['left','down','back'].includes(m[2])?-1:1);
  }
  else if((m=/^(?:scale|resize) (.+?) (?:by |to )?(\d+(?:\.\d+)?)x$/.exec(command))){
    op='scaleBy';q=m[1];amount=Number(m[2]);if(amount<.25||amount>4)return out('clarify','Choose a size from 0.25x to 4x.');
  }
  else if((m=/^replace (.+?) with (?:an? )?([a-z]+)$/.exec(command))){
    op='replace';q=m[1];arg=m[2];if(!universalShapes.some(s=>s===arg))return out('clarify','That replacement shape is not supported.');
  }
  else if((m=/^(hide|remove|delete|show|reveal|isolate|duplicate|rotate|animate|spin|resize) (.+)$/.exec(command))){op=m[1];q=m[2];}
  else if((m=/^(stop animating|stop animation on) (.+)$/.exec(command))){op='still';q=m[2];}
  else if(/^(?:slow down|speed up|stop animation)$/.test(command)){op=command;q='everything';}
  if(!op)return out('unknown','Try naming a component and change.');
  const res=resolve(q);
  if(res.ambiguous){
    // Only stage simple reversible operations. No removal, implicit blanket
    // choice, provider command or free-form text interpolation is allowed here.
    const resume=op==='focus'?'focus it':op==='inside'?'show me inside it':op==='show'?'show it':op==='paint'?'paint it '+arg:undefined;
    const term=norm(q).replace(/^(?:the|a|an) /,'');
    const best=nodes.filter(n=>matches(n,term,false));
    const options=best.length?best:nodes.filter(n=>matches(n,term,true));
    if(resume&&options.length>=2&&options.length<=6){
      const candidates=options.map(({id,name})=>({id,name}));
      return {kind:'clarify',history:h,message:'Which component? '+candidates.map(c=>c.name).join(', ')+'.',choice:{history:h,selectedId:chosen,resume,candidates}};
    }
    return out('clarify','Which component? Choose its name in the parts list.');
  }
  if(!res.ids.length)return out('clarify','I couldn’t find that component in this model.');
  const ids=new Set(res.ids);
  if(op==='turnCount'&&(amount<1||amount>200||nodes.some(n=>ids.has(n.id)&&n.shape!=='spring')))return out('clarify','Choose spring geometry and 1–200 turns.');
  if((op==='focus'||op==='inside')&&ids.size!==1)return out('clarify','Choose one component to inspect.');
  if(op==='show'&&res.ids.length===1){
    // For an already visible part, “show” means bring it into view. If a
    // parent is hidden, use the visibility edit instead so the result exists.
    const byId=new Map(nodes.map(n=>[n.id,n]));let n=byId.get(res.ids[0]),visible=n!==undefined&&n.opacity>0;
    while(n){if(!n.visible)visible=false;n=n.parentId?byId.get(n.parentId):undefined;}
    if(visible)op='focus';
  }
  if(op==='focus')return {kind:'focus',message:'Focused component.',targetId:res.ids[0],history:{...h,selection:res.ids[0],activeIds:undefined,selectionTrail:trailFor(h,res.ids[0])}};
  if(op==='remove'||op==='delete'||op==='duplicate'||op==='isolate'||op==='inside'||op==='hide'||op==='show'||op==='reveal')return applySceneEdit(h,{type:op==='remove'?'delete':op==='reveal'?'show':op,ids:res.ids});
  if(op==='dimension'){
    const dimension=arg==='longer'||arg==='shorter'?'longest':arg==='taller'?'height':arg==='deeper'||arg==='shallower'?'depth':'width';
    return applySceneEdit(h,{type:'dimension',ids:res.ids,dimension,factor:amount});
  }
  if(op==='translate'||op==='turn'||op==='rotate'||op==='scaleBy'||op==='resize'){
    const v:Vec3=[0,0,0];v[axis]=op==='rotate'?30:amount;
    if(op==='scaleBy'||op==='resize')v.fill(op==='resize'?(arg==='smaller'?.8:1.25):amount);
    return applySceneEdit(h,{type:op==='translate'?'translate':op==='turn'||op==='rotate'?'rotate':'scale',ids:res.ids,value:v});
  }
  if(op==='opacity')return applySceneEdit(h,{type:'opacity',ids:res.ids,value:arg==='transparent'?.25:1});
  if(op==='paint')return applySceneEdit(h,{type:'color',ids:res.ids,value:arg});
  const changed=nodes.map(n=>{
    if(!ids.has(n.id))return n;
    switch(op){
      case 'finish':return {...n,finish:universalFinishes.find(f=>f===arg)!};
      case 'turnCount':return {...n,turns:amount};
      case 'replace':{
        const next={...n,shape:universalShapes.find(s=>s===arg)!};
        // The optional turn count belongs only to spring geometry (newer v1
        // codecs). Preserve all unrelated material/semantic metadata on edits.
        if(next.shape!=='spring'&&'turns' in next)delete next.turns;
        return next;
      }
      case 'animate':case 'spin':return {...n,spin:n.spin?.some(x=>x!==0)?n.spin:[0,60,0] as Vec3};
      case 'still':case 'stop animation':return {...n,spin:[0,0,0] as Vec3};
      case 'slow down':case 'speed up':return n.spin?{...n,spin:n.spin.map(v=>Math.max(-720,Math.min(720,v*(op==='slow down'?.5:2)))) as Vec3}:n;
      default:return n;
    }
  });
  return transact(h,{...h.scene,nodes:changed},res.ids,'Updated model.');
}
/** Consume a local clarification only in the exact history and selection in
 * which it was asked. Ordinals refer to the visible, ordered choices. */
export function answerSceneChoice(h:SceneHistory,choice:SceneChoice,reply:string,selectedId?:string,byId=false):EditResult|null{
  if(choice.history!==h||(selectedId??h.selection)!==choice.selectedId||typeof reply!=='string'||reply.length>160)return null;
  let found:SceneChoice['candidates'][number]|undefined;
  if(byId)found=choice.candidates.find(c=>c.id===reply);
  else{
    const query=norm(reply).replace(/^the /,'').replace(/ (?:one|please)$/,'');
    const idx=['first','second','third','fourth','fifth','sixth'].indexOf(query);
    if(idx>=0)found=choice.candidates[idx];
    else {
      const exact=choice.candidates.filter(c=>[norm(c.name),norm(c.id)].includes(query));
      const loose=exact.length?exact:choice.candidates.filter(c=>query&&norm(c.name).split(' ').includes(query));
      if(loose.length===1)found=loose[0];
    }
  }
  if(!found||!h.scene.nodes.some(n=>n.id===found!.id))return null;
  return applySceneCommand(h,choice.resume,found.id);
}
/** Store an accepted provider/import edit as one undoable transaction. */
export function replaceSceneInHistory(history:SceneHistory,scene:UniversalScene):SceneHistory {
 const next=validateScene(scene,history.budget);
 if(JSON.stringify(history.scene.lockedIds??[])!==JSON.stringify(next.lockedIds??[])||lockConflict(history.scene,next))throw new Error('Unlock affected components before replacing this scene.');
 const result=transact(history,next,[],'Updated model.');
 if(result.kind!=='edited')throw new Error(result.message);return result.history;
}

export type SceneEdit =
 | {type:'select';id:string}
 | {type:'group';ids:string[];name:string}|{type:'ungroup';groupId:string}
 | {type:'translate'|'rotate'|'scale';ids:string[];value:Vec3}
 | {type:'dimension';ids:string[];dimension:'width'|'height'|'depth'|'longest';factor:number}
 | {type:'lock'|'unlock'|'hide'|'show'|'duplicate'|'delete'|'isolate'|'inside'|'section'|'unsection';ids:string[]}
 | {type:'color';ids:string[];value:string}|{type:'material';ids:string[];finish:UniversalFinish}|{type:'opacity';ids:string[];value:number}
 | {type:'undo'|'redo'|'explode'|'reassemble'|'unisolate'};

/** Exact-ID inspector boundary. No coordinate picking or fallback to the whole document. */
export function applySceneEdit(h:SceneHistory,a:SceneEdit):EditResult{
 const scene=h.scene,nodes=scene.nodes,byId=new Map(nodes.map(n=>[n.id,n])),groups=scene.groups??[],locked=new Set(scene.lockedIds??[]);
 const fail=(message:string):EditResult=>({kind:'clarify',message,history:h});
 if(a.type==='undo'||a.type==='redo'||a.type==='explode'||a.type==='reassemble')return applySceneCommand(h,a.type);
 if(a.type==='unisolate'){
   const before=h.isolationBase;if(!before)return fail('No isolation view to restore.');
   const r=transact(h,{...scene,nodes:nodes.map(n=>({...n,...before[n.id]}))},[],'Previous visibility restored.');
   if(r.kind==='edited')r.history.isolationBase=undefined;return r;
 }
 if(a.type==='select'){
   const n=byId.get(a.id);return n?{kind:'focus',targetId:n.id,message:'Focused '+n.name+'.',history:{...h,selection:n.id,activeIds:undefined,selectionTrail:trailFor(h,n.id)}}:fail('That selection is no longer in this scene.');
 }
 if(a.type==='ungroup'){
   const found=groups.find(g=>g.id===a.groupId);if(!found)return fail('That group is no longer in this scene.');
   if(found.members.some(id=>locked.has(id)))return fail('Unlock group members before ungrouping.');
   return transact(h,{...scene,groups:groups.filter(g=>g!==found)},[],'Ungrouped '+found.name+' without moving its parts.');
 }
 if(!('ids' in a)||!Array.isArray(a.ids)||!a.ids.length||a.ids.length>nodes.length||new Set(a.ids).size!==a.ids.length||a.ids.some(id=>!byId.has(id)))return fail('Select current, distinct components by ID.');
 const ids=new Set(a.ids),commit=(next:UniversalNode[],msg:string)=>transact(h,{...scene,nodes:next},a.ids,msg);
 if(a.type==='group'){
   if(ids.size<2||!publicSceneText(a.name,80)||a.name!==a.name.trim())return fail('Choose at least two different parts and a short group name.');
   if(groups.some(g=>g.members.some(id=>ids.has(id))||norm(g.name)===norm(a.name)||norm(g.id)===norm(a.name))||nodes.some(n=>matches(n,norm(a.name),false)))return fail('Choose ungrouped parts and a distinct group name.');
   if(a.ids.some(id=>locked.has(id)))return fail('Unlock the selected components before grouping.');
   let i=1,id:string;do{id='group-'+i++;}while(byId.has(id)||groups.some(g=>g.id===id));
   return transact(h,{...scene,groups:[...groups,{id,name:a.name,members:[...a.ids]}]},a.ids,'Grouped as '+a.name+'. Geometry and animation are unchanged.');
 }
 if(a.type==='lock'||a.type==='unlock'){
   if(a.ids.every(id=>locked.has(id)===(a.type==='lock')))return fail(a.type==='lock'?'Already locked.':'Already unlocked.');
   for(const id of ids){if(a.type==='lock')locked.add(id);else locked.delete(id);}
   return transact(h,{...scene,lockedIds:[...locked]},a.ids,a.type==='lock'?'Locked selected parts.':'Unlocked selected parts.');
 }
 // Change a specific local mesh dimension, not a group transform. Mesh scales do
 // not propagate to descendant translations. Refuse parent resizes rather than
 // implying attached geometry was stretched or its attachment point re-anchored.
 if(a.type==='dimension'){
   if(!['width','height','depth','longest'].includes(a.dimension)||!Number.isFinite(a.factor)||a.factor===1||a.factor<.25||a.factor>4)
     return fail('Choose a supported local dimension and a size change between 0.25× and 4×.');
   if(nodes.some(n=>n.parentId&&ids.has(n.parentId)))return fail('Choose a leaf component; resizing an assembly would require re-anchoring its attached parts.');
   const changed:UniversalNode[]=[];
   for(const n of nodes){
     if(!ids.has(n.id)){changed.push(n);continue;}
     const order=[0,1,2].sort((i,j)=>n.scale[j]-n.scale[i]);
     // Similar long dimensions make an unqualified "longer" ambiguous. Ask
     // instead of arbitrarily picking X or changing all axes.
     if(a.dimension==='longest'&&n.scale[order[1]]>=.97*n.scale[order[0]])return fail('Length is ambiguous on '+n.name+'. Choose wider, taller or deeper.');
     const axis=a.dimension==='longest'?order[0]:a.dimension==='width'?0:a.dimension==='height'?1:2;
     const scale=[...n.scale] as Vec3;scale[axis]*=a.factor;
     if(scale[axis]<.001||scale[axis]>1000)return fail('This change exceeds the scene dimension limits. Nothing changed.');
     changed.push({...n,scale});
   }
   return commit(changed,'Updated the local '+(a.dimension==='longest'?'length':a.dimension)+' of '+ids.size+' component'+(ids.size===1?'':'s')+'.');
 }
 if(a.type==='translate'||a.type==='rotate'||a.type==='scale'){
   if(!Array.isArray(a.value)||a.value.length!==3||!a.value.every(x=>typeof x==='number'&&Number.isFinite(x)&&(a.type==='rotate'?Math.abs(x)<=360:a.type==='scale'?x>=.01&&x<=100:Math.abs(x)<=1000)))return fail('Transform is outside the supported range.');
   const changed=transformNodes(nodes,ids,a.type,a.value);return typeof changed==='string'?fail(changed):commit(changed,'Transformed selected components.');
 }
 if(a.type==='color'){
   const value=typeof a.value==='string'?(paints[a.value.toLowerCase()]??a.value.toUpperCase()):'';
   if(!/^#[A-F0-9]{6}$/.test(value))return fail('Choose a supported colour or a six-digit hex value.');
   const r=commit(nodes.map(n=>ids.has(n.id)?{...n,color:value}:n),'Updated colour.');
   const changes=nodes.filter(n=>ids.has(n.id)&&n.color!==value).map(n=>({id:n.id,before:n.color,after:value}));
   if(r.kind==='edited'&&changes.length)r.history.past[r.history.past.length-1].paint=changes;
   return r;
 }
 if(a.type==='section'||a.type==='unsection'){
   const shapes:Record<string,string>=a.type==='section'?{box:'cutBox',sphere:'cutSphere',cylinder:'cutCylinder'}:{cutBox:'box',cutSphere:'sphere',cutCylinder:'cylinder'};
   const supported=new Map(universalShapes.map(s=>[String(s),s]));
   if(a.ids.some(id=>!supported.has(shapes[byId.get(id)!.shape])))return fail(a.type==='section'?'Quarter sections are available for solid boxes, spheres and cylinders.':'Select an existing quarter section to restore.');
   return commit(nodes.map(n=>ids.has(n.id)?{...n,shape:supported.get(shapes[n.shape])!}:n),a.type==='section'?'Cut away the local +X/+Z quarter and exposed its solid faces.':'Original solid restored.');
 }
 if(a.type==='material'){
   if(!universalFinishes.includes(a.finish))return fail('Choose a supported material.');
   return commit(nodes.map(n=>ids.has(n.id)?{...n,finish:a.finish}:n),'Material updated.');
 }
 if(a.type==='opacity'){
   if(h.isolationBase)return fail('Exit isolation before changing stored opacity.');
   if(!Number.isFinite(a.value)||a.value<0||a.value>1)return fail('Opacity must be between zero and one.');
   return commit(nodes.map(n=>ids.has(n.id)?{...n,opacity:a.value}:n),'Opacity updated.');
 }
 if(a.type==='delete'){
   family(nodes,ids);if(ids.size===nodes.length)return fail('Keep at least one part in the scene.');
   const next={...scene,nodes:nodes.filter(n=>!ids.has(n.id))};
   if([...ids].some(id=>locked.has(id)))return fail('Unlock the affected component first. Nothing changed.');
   if(scene.groups)next.groups=groups.map(g=>({...g,members:g.members.filter(id=>!ids.has(id))})).filter(g=>g.members.length>=2);
   if(scene.steps)next.steps=scene.steps.map(s=>({...s,targets:s.targets.filter(id=>!ids.has(id))}));
   return tagRestore(transact(h,next,[],'Removed the components and their descendants. Undo is available.'),{kind:'delete',ids:[...ids]});
 }
 if(a.type==='duplicate'){
   const roots=nodes.filter(n=>ids.has(n.id)&&!nodeSpaceUnder(n,ids,byId)),rootSet=new Set(roots.map(n=>n.id));family(nodes,ids);
   if(ids.size+nodes.length>h.budget)return fail('Duplicating would exceed this scene’s part budget.');
   const used=new Set([...byId.keys(),...groups.map(g=>g.id)]);
   function unique(id:string){let i=2,x:string;do{x=id.slice(0,38)+'-copy'+i++;}while(used.has(x));used.add(x);return x;}
   const rename=new Map([...ids].map(id=>[id,unique(id)]));
   const copies=nodes.filter(n=>ids.has(n.id)).map(n=>({...n,id:rename.get(n.id)!,name:n.name.slice(0,75)+' copy',
     ...(n.parentId?{parentId:rename.get(n.parentId)??n.parentId}:{})}));
   const newRoots=new Set([...rootSet].map(id=>rename.get(id)!));
   const newGroups=groups.filter(g=>g.members.every(id=>ids.has(id))).map(g=>({id:unique(g.id),name:g.name.slice(0,75)+' copy',members:g.members.map(id=>rename.get(id)!)}));
   const all=transformNodes([...nodes,...copies],newRoots,'translate',[Math.max(...roots.map(n=>n.scale[0]))*1.15,0,0]);
   if(typeof all==='string')return fail(all);
   return transact(h,{...scene,nodes:all,...(newGroups.length?{groups:[...groups,...newGroups]}:{})},[...newRoots],'Duplicated the selected components and their descendants.');
 }
 if(a.type==='hide'||a.type==='show'){
   if(h.isolationBase)return fail('Exit isolation before changing saved visibility.');
   // Showing a hidden child requires restoring its ancestor chain. Don't show unrelated siblings.
   if(a.type==='show')for(const id of a.ids){let p=byId.get(id)?.parentId;while(p){ids.add(p);p=byId.get(p)?.parentId;}}
   const changed=nodes.filter(n=>ids.has(n.id)&&n.visible!==(a.type==='show')).map(n=>n.id);
   const r=commit(nodes.map(n=>ids.has(n.id)?{...n,visible:a.type==='show'}:n),a.type==='show'?'Components visible.':'Components hidden.');
   return a.type==='hide'&&changed.length?tagRestore(r,{kind:'hide',ids:changed}):r;
 }
 if(a.type==='isolate'){
   const base=h.isolationBase??Object.fromEntries(nodes.map(n=>[n.id,{visible:n.visible,opacity:n.opacity}]));family(nodes,ids);const drawn=new Set(ids);
   // visible=false hides descendants at render time; keep transform-only ancestors enabled,
   // with zero mesh opacity, so the chosen part is not occluded by its own parent shell.
   for(const id of a.ids){let p=byId.get(id)?.parentId;while(p){ids.add(p);p=byId.get(p)?.parentId;}}
   const r=commit(nodes.map(n=>({...n,visible:ids.has(n.id),opacity:ids.has(n.id)&&!drawn.has(n.id)?0:(base[n.id]?.opacity??n.opacity)})),'Showing only selected components and their descendants. Say “exit isolation” to restore.');
   if(r.kind==='edited')r.history.isolationBase=base;return r;
 }
 if(a.type==='inside'){
   if(h.isolationBase)return fail('Exit isolation before changing the interior view.');
   if(a.ids.length!==1)return fail('Select one component for interior inspection.');
   const id=a.ids[0],inner=containedParts(nodes,id);
   if(!inner.size)return {...fail('No internal parts are modeled in this component. Use transparency to inspect its surface.'),targetId:id};
   const reveal=new Set([...inner,id]);for(const k of [...reveal]){let p=byId.get(k)?.parentId;while(p){reveal.add(p);p=byId.get(p)?.parentId;}}
   const r=commit(nodes.map(n=>n.id===id?{...n,visible:true,opacity:.22}:reveal.has(n.id)?{...n,visible:true}:n),'Outer surface made transparent to show '+inner.size+' modeled internal component(s).');
   if(r.kind==='edited')r.targetId=id;return r;
 }
 return fail('Unsupported component edit.');
}
function nodeSpaceUnder(n:UniversalNode,roots:Set<string>,map:Map<string,UniversalNode>){
 let p=n.parentId;while(p){if(roots.has(p))return true;p=map.get(p)?.parentId;}return false;
}
