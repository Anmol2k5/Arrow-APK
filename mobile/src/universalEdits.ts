import {palette, publicSceneText, validateScene, sceneBudgets, universalShapes, universalFinishes, type UniversalScene,type UniversalNode,type Vec3} from './universalScene.ts';
type PaintChange={id:string;before:string;after:string};
type Snapshot={scene:UniversalScene;selection?:string;explodedBase?:Record<string,Vec3>;paint?:PaintChange[]};
export type SceneHistory={budget:number;scene:UniversalScene;selection?:string;original:UniversalScene;past:Snapshot[];future:Snapshot[];explodedBase?:Record<string,Vec3>};
export type EditResult={history:SceneHistory;kind:'edited'|'focus'|'clarify'|'unknown';message:string;targetId?:string};
const paints:Record<string,string>={...palette,grey:palette.gray,black:'#15181C',silver:'#B9C0C8',orange:'#F38640',yellow:'#FFD84A',pink:'#EE9DCB',brown:'#A36742',neela:palette.blue,nila:palette.blue,'नीला':palette.blue,laal:palette.red,lal:palette.red,'लाल':palette.red,hara:palette.green,'हरा':palette.green};
const norm=(text:string)=>text.normalize('NFKC').replace(/([a-z])([A-Z])/g,'$1 $2').toLowerCase().trim().replace(/[.!?।]+$/u,'').replace(/([\p{L}\d])[-_](?=[\p{L}\d])/gu,'$1 ').replace(/\s+/gu,' ');
function snap(h:SceneHistory):Snapshot{return {scene:h.scene,selection:h.selection,explodedBase:h.explodedBase};}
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
export function resolveSceneTargets(scene:UniversalScene,query:string,selected?:string):{ids:string[];ambiguous:boolean} {
  let q=norm(query).replace(/^(?:(?:the|a|an) )/,'');
  let many=false;
  if(/^(?:that one|this one|previous object|the previous object)$/.test(q)&&!scene.nodes.some(n=>n.id===selected))return {ids:[],ambiguous:true};
  if(/^(?:it|this|that|that one|this one|the previous object|previous object|isko|इसे|इसको)$/.test(q)||q===''){
    return {ids:selected&&scene.nodes.some(n=>n.id===selected)?[selected]:scene.nodes.map(n=>n.id),ambiguous:false};
  }
  if(/^(?:whole (?:scene|model)|everything|all parts|model)$/.test(q))return {ids:scene.nodes.map(n=>n.id),ambiguous:false};
  if(/^(?:all|both) /.test(q)){many=true;q=q.replace(/^(?:all|both) /,'');}
  const color=q.match(/^([a-z]+) (?:parts|objects)$/);
  if(color&&paints[color[1]])return {ids:scene.nodes.filter(n=>n.color===paints[color[1]]).map(n=>n.id),ambiguous:false};
  q=q.replace(/^(left|right) one$/,'$1').replace(/(?: we were looking at)$/,'').trim();
  const exact=scene.nodes.filter(n=>matches(n,q,false));
  const options=exact.length&&!many?exact:scene.nodes.filter(n=>matches(n,q,true));
  if(options.length<=1||many)return {ids:options.map(n=>n.id),ambiguous:false};
  if(selected&&options.some(n=>n.id===selected)&&query.includes('we were looking at'))return {ids:[selected],ambiguous:false};
  return {ids:[],ambiguous:true};
}
function transact(h:SceneHistory,scene:UniversalScene,ids:string[],msg:string,explodedBase=h.explodedBase):EditResult {
  try{
    const next=validateScene(scene,h.budget);
    const selected=ids.length===1?ids[0]:h.selection;
    return {kind:'edited',message:msg,history:{...h,scene:next,past:[...h.past.slice(-11),snap(h)],future:[],selection:next.nodes.some(n=>n.id===selected)?selected:undefined,explodedBase}};
  }catch{return {kind:'clarify',message:'That would exceed this scene’s limits. Nothing changed.',history:h};}
}
export function applySceneCommand(h:SceneHistory,raw:string,selectedId?:string):EditResult {
  const out=(kind:EditResult['kind'],message:string):EditResult=>({history:h,kind,message});
  if(!publicSceneText(raw,180))return out('unknown','Unrecognized scene command.');
  let command=norm(raw);const nodes=h.scene.nodes;
  command=command.replace(/^make (.+) spin$/,'spin $1').replace(/^slow it down$/,'slow down')
    .replace(/^show me inside$/,'show me inside it').replace(/^show all (?:components|parts) separately$/,'explode assembly')
    .replace(/^put everything back together$/,'reassemble');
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
  if(/^(?:undo(?: that)?|wapas karo|वापस करो)$/.test(command)){
    const s=h.past.at(-1);return s?{kind:'edited',message:'Undone.',history:{...h,...s,past:h.past.slice(0,-1),future:[...h.future,{...snap(h),paint:s.paint}]}}:out('clarify','Nothing to undo.');
  }
  if(/^(?:redo(?: that)?|dobara karo|दोबारा करो)$/.test(command)){
    const s=h.future.at(-1);return s?{kind:'edited',message:'Redone.',history:{...h,...s,past:[...h.past,{...snap(h),paint:s.paint}],future:h.future.slice(0,-1)}}:out('clarify','Nothing to redo.');
  }
  if(/^(?:restore original(?: scene| model)?|reset (?:model|scene))$/.test(command)){
    const r=transact(h,h.original,[],'Original model restored.');if(r.kind==='edited')r.history.explodedBase=undefined;return r;
  }
  if(/^(?:explode(?: assembly| model)?|separate (?:the )?(?:parts|components)|alag karo|अलग करो)$/.test(command)){
    if(h.explodedBase)return out('clarify','Parts are already separated.');
    const base:Record<string,Vec3>=Object.create(null);
    // Geometry centers are local to their parent: increasing original offsets
    // separates the assembly without destroying proportions or rotating the camera.
    const altered=nodes.map(n=>{base[n.id]=n.position;return {...n,position:n.position.map(v=>v*1.42) as Vec3};});
    return transact(h,{...h.scene,nodes:altered},[],'Parts separated.',base);
  }
  if(/^(?:reassemble|assemble|restore assembly|put it (?:back )?together|जोड़ो)$/.test(command)){
    if(!h.explodedBase)return out('clarify','Parts are already assembled.');
    const r=transact(h,{...h.scene,nodes:nodes.map(n=>({...n,position:h.explodedBase?.[n.id]??n.position}))},[],'Assembly restored.');
    if(r.kind==='edited')r.history.explodedBase=undefined;return r;
  }
  command=command.replace(/^(?:isko|इसे|इसको) (.+?) (?:kar do|karo|कर दो|करो)$/u,'make it $1')
    .replace(/^(?:thoda |थोड़ा )?(?:slow karo|धीमा करो)$/u,'slow down')
    .replace(/^(?:ab )?(.+?) ke andar zoom karo$/u,'show me inside the $1')
    .replace(/^iska andar ka part dikhao$/,'show me inside it');
  const selection=selectedId??h.selection;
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
  const res=resolveSceneTargets(h.scene,q,selection);
  if(res.ambiguous)return out('clarify','Which component? Choose its name in the parts list.');
  if(!res.ids.length)return out('clarify','I couldn’t find that component in this model.');
  const ids=new Set(res.ids);
  if(op==='turnCount'&&(amount<1||amount>200||nodes.some(n=>ids.has(n.id)&&n.shape!=='spring')))return out('clarify','Choose spring geometry and 1–200 turns.');
  if((op==='focus'||op==='inside')&&ids.size!==1)return out('clarify','Choose one component to inspect.');
  if(op==='focus')return {kind:'focus',message:'Focused component.',targetId:res.ids[0],history:{...h,selection:res.ids[0]}};
  if(op==='remove'||op==='delete'){
    family(nodes,ids);const kept=nodes.filter(n=>!ids.has(n.id));
    if(!kept.length)return out('clarify','Keep at least one part in the scene.');
    const scene={...h.scene,nodes:kept};
    if(scene.steps)scene.steps=scene.steps.map(s=>({...s,targets:s.targets.filter(t=>!ids.has(t))}));
    return transact(h,scene,[],'Component removed. Undo is available.');
  }
  if(op==='duplicate'){
    if(ids.size!==1)return out('clarify','Choose one component to duplicate.');
    family(nodes,ids);const rename=new Map<string,string>();const used=new Set(nodes.map(n=>n.id));
    for(const n of nodes.filter(n=>ids.has(n.id))){
      const stem=n.id.slice(0,38);let i=2,x:string;do{x=stem+'-copy'+i++;}while(used.has(x));rename.set(n.id,x);used.add(x);
    }
    const root=res.ids[0];
    const copies=nodes.filter(n=>ids.has(n.id)).map(n=>({...n,id:rename.get(n.id)!,name:(n.name.slice(0,74)+' copy'),
      ...(n.parentId?{parentId:rename.get(n.parentId)??n.parentId}:{}),
      position:n.id===root?[n.position[0]+n.scale[0]*1.15,n.position[1],n.position[2]] as Vec3:n.position}));
    return transact(h,{...h.scene,nodes:[...nodes,...copies]},[rename.get(root)!],'Component duplicated.');
  }
  if(op==='isolate'){
    family(nodes,ids);for(const n of nodes.filter(n=>ids.has(n.id))){let parent=n.parentId;while(parent){ids.add(parent);parent=nodes.find(p=>p.id===parent)?.parentId;}}
  }
  const changed=nodes.map(n=>{
    if(op==='isolate')return {...n,visible:ids.has(n.id)};
    if(!ids.has(n.id))return n;
    switch(op){
      case 'finish':return {...n,finish:universalFinishes.find(f=>f===arg)!};
      case 'turnCount':return {...n,turns:amount};
      case 'paint':return {...n,color:paints[arg]??arg.toUpperCase()};
      case 'opacity':return {...n,opacity:arg==='transparent'?.25:1};
      case 'inside':return {...n,opacity:.22,visible:true};
      case 'hide':return {...n,visible:false};
      case 'reveal':case 'show':return {...n,visible:true};
      case 'resize':return {...n,scale:n.scale.map(v=>v*(arg==='smaller'?.8:1.25)) as Vec3};
      case 'rotate':return {...n,rotation:[n.rotation[0],(n.rotation[1]+30)%360,n.rotation[2]] as Vec3};
      case 'turn':{const r=[...n.rotation] as Vec3;r[axis]=(r[axis]+amount)%360;return {...n,rotation:r};}
      case 'translate':{const p=[...n.position] as Vec3;p[axis]+=amount;return {...n,position:p};}
      case 'scaleBy':return {...n,scale:n.scale.map(v=>v*amount) as Vec3};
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
  const result=transact(h,{...h.scene,nodes:changed},res.ids,'Updated model.');
  if(op==='paint'&&result.kind==='edited'){
    const after=new Map(result.history.scene.nodes.map(n=>[n.id,n.color] as const));
    const diff=nodes.filter(n=>after.get(n.id)!==n.color).map(n=>({id:n.id,before:n.color,after:after.get(n.id)!}));
    if(diff.length)result.history.past[result.history.past.length-1].paint=diff;
  }
  if(op==='inside'&&result.kind==='edited')result.targetId=res.ids[0];
  return result;
}
/** Store an accepted provider/import edit as one undoable transaction. */
export function replaceSceneInHistory(history:SceneHistory,scene:UniversalScene):SceneHistory {
 return transact(history,validateScene(scene,sceneBudgets.high),[],'Updated model.').history;
}
