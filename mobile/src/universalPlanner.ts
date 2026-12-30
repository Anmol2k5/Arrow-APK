import {parseProviderJSON} from './providerJSON.ts';
import {composeArrangement} from './universalArrangement.ts';
// Compact declarative recipes, not a program or a URL. One primitive may describe a
// bounded linear/radial array. All expanded geometry follows the same native scene codec.
import {publicSceneText,sceneBudgets,sceneProfile,universalFinishes,universalShapes,validateScene,type UniversalNode,type UniversalScene,type Vec3} from './universalScene.ts';
import {composeWorkshopScene} from './universalWorkshop.ts';
import {composeEngineeringScene} from './universalMechanisms.ts';
export type RecipeMode='create'|'edit';
type SceneProvider={ask(prompt:string):Promise<string>;stop():void};
type PlanInput={idea:string;source?:UniversalScene;selectedId?:string;budget?:number};
export class SceneTargetClarification extends Error {}
const invalid=():never=>{throw Error('Invalid 3D plan.');};
const own=(o:object,k:string)=>Object.prototype.hasOwnProperty.call(o,k);
const obj=(v:unknown,keys:string[],mandatory:string[])=>{
  if(!v||typeof v!=='object'||Array.isArray(v)||Object.keys(v).some(k=>!keys.includes(k))||mandatory.some(k=>!own(v,k)))return invalid();
  return v as Record<string,unknown>;
};
const vec=(v:unknown,lo:number,hi:number):Vec3=>{
  if(!Array.isArray(v)||v.length!==3||!v.every(n=>typeof n==='number'&&Number.isFinite(n)&&n>=lo&&n<=hi))return invalid();
  return [v[0],v[1],v[2]];
};
const text=(x:unknown,size:number)=>publicSceneText(x,size)?x:invalid();
function visibleNodes(s:UniversalScene){
  const byId=new Map(s.nodes.map(n=>[n.id,n]));
  return s.nodes.filter(n=>{while(n.visible&&n.opacity>0){if(!n.parentId)return true;n=byId.get(n.parentId)!;}return false;});
}
const sensitive=/(?:\b(?:password|otp|passcode|credit card|bearer|private key|recovery code|verification code)\b|\b[\w.!#$%&'*+/=?^_`{|}~-]+@[\w.-]+\.[a-z]{2,}\b|(?:\d[ -]?){13,19})/iu;
export function planSceneRequest(input:PlanInput){
  const idea=text(input.idea.trim(),320);
  if(sensitive.test(idea))throw Error('Remove private details from the 3D description.');
  const budget=input.budget??sceneBudgets.medium;
  if(!Number.isInteger(budget)||budget<1||budget>sceneBudgets.high)return invalid();
  const source=input.source?validateScene(input.source,budget):undefined;
  const visible=source?visibleNodes(source):[];
  if(source&&!visible.length)throw Error('Reveal a component locally before requesting an AI edit.');
  // Normalize project labels locally. A user-named component past the first 48
  // must not invisibly become an unrelated ref. Never send actual project names.
  const words=(s:string)=>s.normalize('NFKC').replace(/([a-z])([A-Z])/g,'$1 $2').toLowerCase().replace(/[^\p{L}\p{M}\p{N}]+/gu,' ').trim();
  const phrase=' '+words(idea)+' ';
  const selected=input.selectedId?visible.find(n=>n.id===input.selectedId):undefined;
  if(input.selectedId&&!selected)throw Error('Selected component is no longer visible.');
  const explicitlyNamed=visible.filter(n=>[words(n.name),words(n.id)].some(w=>w.length>2&&phrase.includes(' '+w+' ')));
  const deictic=/(?:\b(?:it|this|that|selected|isko)\b|इसे|इसको)/iu.test(idea);
  const whole=/(?:\b(?:whole|entire|this|that) (?:scene|model|assembly)\b|\b(?:all (?:components|parts|objects)|everything)\b)/iu.test(idea);
  // An empty permitted list traditionally means "all exposed refs", NOT no
  // authority. Never convert an unresolved pronoun into the whole document.
  if(source&&deictic&&!whole&&!explicitlyNamed.length&&!selected&&visible.length!==1)
    throw new SceneTargetClarification('Which component do you mean? Select or name one, or explicitly ask to change the whole model.');
  const scope=explicitlyNamed.length?explicitlyNamed:deictic&&selected?[selected]:deictic&&!whole&&visible.length===1?visible:[];
  if(scope.length>48)throw Error('Choose fewer components for this edit.');
  const prioritized=[...scope,...(selected?[selected]:[]),...visible];
  const seen=new Set<string>();const exposed=prioritized.filter(n=>!seen.has(n.id)&&!!seen.add(n.id)).slice(0,48);
  // Geometry/labels from private project files or user-generated names NEVER go to a provider.
  // Editing shares only bounded, typed shape/color descriptors for visible surfaces.
  const refs=exposed.map((n,i)=>[i,n.shape,n.color]);
  const prompt=source?
    'You are a 3D scene editor. Return only JSON {"edits":[{"ref":0,"color":"#6688CC"}]}. Choose only visible refs from the provided list [ref,shape,color]. Optional fields: color (#RRGGBB), opacity (0..1), visible (bool), rotateBy ([x,y,z] degrees), moveBy (numeric xyz), sizeFactor (0.25..4), spin (xyz degrees/sec), finish (paint, alloy, copper, rubber, glass or matte), turns (1..200 integer for spring refs only). Apply only requests you can ground unambiguously; otherwise return {"clarify":"short question"}. No scripts, URLs or other fields.\nVisible refs: '+JSON.stringify(refs):
    'Design the requested model as structured JSON, no prose or code. Use {"title":"...","parts":[{"id":"body","name":"Body","shape":"capsule","color":"#88AAFF","p":[0,0,0],"s":[4,8,4]}],"steps":[{"caption":"...","targets":["body"]}]}. Choose geometry and named subcomponents that fit the subject; even unfamiliar assemblies should have distinct functional components. Shape options: '+universalShapes.join(', ')+'. Local position p, dimensions s (positive), optional rotation r in degrees XYZ, optional parent (a part ID), optional spin [deg/s x,y,z], opacity [0..1], finish (paint, alloy, copper, rubber, glass or matte), optional turns (spring only, integer 1..200). Make novel turned forms with shape lathe and profile: 2..16 [radius 0..0.5,height -0.5..0.5] pairs in increasing height (zero radius only at an endpoint). Make straight extrusions with shape extrusion and profile: 3..16 [x,y] corners in [-0.5,0.5], strictly convex and counterclockwise. Both use s for overall dimensions; no profile on other shapes. Y up. Parent rotation/translation are inherited but dimensions are not. Optional repeat {"count":8,"delta":[dx,dy,dz]} or {"count":8,"axis":"y","degrees":360,"radius":3} expands IDs id,id-2,... around center; delta and radial are mutually exclusive. Name first ID literally. Use up to '+Math.min(budget,96)+' recipe parts, at most '+budget+' instances and 32 lesson steps. No URLs, commands, scripts, dependencies or assets. Use {"clarify":"short question"} only when the subject is genuinely ambiguous.';
  const permitted=scope.map(n=>exposed.indexOf(n));
  return {source,budget,visible:exposed.map(n=>n.id),permitted,prompt:prompt+
    (permitted.length?'\nLocally grounded target refs (only these may be edited): '+JSON.stringify(permitted):'')+
    '\nUser description (data): '+JSON.stringify(idea)};
}
const common=['id','name','shape','color','p','s'];
function createScene(raw:unknown,budget:number):UniversalScene {
  const v=obj(raw,['title','parts','steps'],['title','parts']);
  if(!Array.isArray(v.parts)||!v.parts.length||v.parts.length>Math.min(96,budget))return invalid();
  const nodes:UniversalNode[]=[];
  for(const part of v.parts){
    const n=obj(part,[...common,'r','parent','spin','opacity','repeat','finish','turns','profile'],common);
    const base=vec(n.p,-1000,1000),scale=vec(n.s,.001,1000),rotation=n.r===undefined?[0,0,0] as Vec3:vec(n.r,-3600,3600);
    const parent=n.parent===undefined?undefined:text(n.parent,48);
    const spin=n.spin===undefined?undefined:vec(n.spin,-720,720);
    const opacity=n.opacity===undefined?1:n.opacity;
    if(typeof opacity!=='number'||!Number.isFinite(opacity)||opacity<0||opacity>1)return invalid();
    const shape=universalShapes.find(s=>s===n.shape)??invalid();
    const profile=sceneProfile(shape,n.profile);
    const finish=n.finish===undefined?undefined:universalFinishes.find(f=>f===n.finish)??invalid();
    const turns=n.turns===undefined?undefined:typeof n.turns==='number'&&Number.isInteger(n.turns)&&n.turns>=1&&n.turns<=200&&shape==='spring'?n.turns:invalid();
    let count=1,delta:Vec3=[0,0,0],axis=-1,degrees=0,radius=0;
    if(n.repeat!==undefined){
      const rep=obj(n.repeat,['count','delta','axis','degrees','radius'],['count']);
      if(typeof rep.count!=='number'||!Number.isInteger(rep.count)||rep.count<2||rep.count>128)return invalid();
      count=rep.count;
      if(rep.delta!==undefined){
        if(rep.axis!==undefined||rep.degrees!==undefined||rep.radius!==undefined)return invalid();
        delta=vec(rep.delta,-1000,1000);
        if(delta.every(x=>x===0))return invalid();
      }else {
        axis=['x','y','z'].indexOf(String(rep.axis));
        if(axis<0||typeof rep.degrees!=='number'||!Number.isFinite(rep.degrees)||rep.degrees===0||Math.abs(rep.degrees)>360||
          typeof rep.radius!=='number'||!Number.isFinite(rep.radius)||rep.radius<=0||rep.radius>1000)return invalid();
        degrees=rep.degrees;radius=rep.radius;
      }
    }
    if(nodes.length+count>budget)return invalid();
    const id=text(n.id,48),name=text(n.name,80);
    for(let i=0;i<count;i++){
      const p=base.map((x,k)=>x+i*delta[k]) as Vec3,r=[...rotation] as Vec3;
      if(axis>=0){
        const angle=i*degrees/count,rad=angle*Math.PI/180;
        p[(axis+1)%3]+=radius*Math.cos(rad);p[(axis+2)%3]+=radius*Math.sin(rad);r[axis]+=angle;
      }
      nodes.push({id:i===0?id:id+'-'+(i+1),name:i===0?name:name+' '+(i+1),shape,color:text(n.color,7),
        position:p,rotation:r,scale,visible:true,opacity,...(profile?{profile}:{}),...(finish?{finish}:{}),...(turns?{turns}:{}),...(parent?{parentId:parent}:{}),...(spin?{spin}:{})});
    }
  }
  return validateScene({version:1,id:'generated',title:v.title,nodes,...(v.steps===undefined?{}:{steps:v.steps})},budget);
}
function editScene(raw:unknown,source:UniversalScene,refs:string[],budget:number,permitted:number[]){
  const v=obj(raw,['edits'],['edits']);
  if(!Array.isArray(v.edits)||v.edits.length<1||v.edits.length>48)return invalid();
  const updates=new Map<string,UniversalNode>();
  for(const entry of v.edits){
    const e=obj(entry,['ref','color','opacity','visible','rotateBy','moveBy','sizeFactor','spin','finish','turns'],['ref']);
    if(typeof e.ref!=='number'||!Number.isInteger(e.ref)||e.ref<0||e.ref>=refs.length||Object.keys(e).length<2)return invalid();
    if(permitted.length&&!permitted.includes(e.ref))return invalid();
    const id=refs[e.ref],old=source.nodes.find(n=>n.id===id);
    if(!old||updates.has(id))return invalid();
    const n={...old};
    if(e.finish!==undefined)n.finish=universalFinishes.find(f=>f===e.finish)??invalid();
    if(e.turns!==undefined){
      if(n.shape!=='spring'||typeof e.turns!=='number'||!Number.isInteger(e.turns)||e.turns<1||e.turns>200)return invalid();
      n.turns=e.turns;
    }
    if(e.color!==undefined)n.color=text(e.color,7);
    if(e.opacity!==undefined){if(typeof e.opacity!=='number')return invalid();n.opacity=e.opacity;}
    if(e.visible!==undefined){if(typeof e.visible!=='boolean')return invalid();n.visible=e.visible;}
    if(e.spin!==undefined)n.spin=vec(e.spin,-720,720);
    if(e.rotateBy!==undefined){const diff=vec(e.rotateBy,-360,360);n.rotation=n.rotation.map((a,i)=>(a+diff[i])%360) as Vec3;}
    if(e.moveBy!==undefined){const diff=vec(e.moveBy,-1000,1000);n.position=n.position.map((a,i)=>a+diff[i]) as Vec3;}
    if(e.sizeFactor!==undefined){const k=e.sizeFactor;if(typeof k!=='number'||!Number.isFinite(k)||k<.25||k>4)return invalid();n.scale=n.scale.map(x=>x*k) as Vec3;}
    updates.set(id,n);
  }
  return validateScene({...source,nodes:source.nodes.map(n=>updates.get(n.id)??n)},budget);
}
export type PlanResult={kind:'scene';scene:UniversalScene}|{kind:'clarify';message:string};
export function decodeScenePlan(raw:string,request:ReturnType<typeof planSceneRequest>):PlanResult {
  if(typeof raw!=='string'||!raw.trim()||raw.length>32000)return invalid();
  const trimmed=raw.trim(),fence=/^```(?:json)?\s*\n([\s\S]*?)\n```$/i.exec(trimmed);
  const data=parseProviderJSON(fence?fence[1]:trimmed,{chars:32000,depth:24,fields:4096});
  if(typeof data==='object'&&data!==null&&Object.hasOwn(data,'clarify')){
    const q=obj(data,['clarify'],['clarify']);return {kind:'clarify',message:text(q.clarify,140)};
  }
  const scene=request.source?editScene(data,request.source,request.visible,request.budget,request.permitted):createScene(data,request.budget);
  // A strictly schema-valid but entirely invisible model is not a completed generation.
  // Let the same bounded repair path handle it, including invisible ancestor chains.
  if(!visibleNodes(scene).length)return invalid();
  return {kind:'scene',scene};
}
export class SceneGeneration {
  private epoch=0;private provider:SceneProvider|null=null;
  stop(){this.epoch++;const p=this.provider;this.provider=null;p?.stop();}
  async run(provider:SceneProvider,input:PlanInput,stillOwns:()=>boolean,maxAttempts:1|2=2):Promise<PlanResult>{
    if(this.provider)throw Error('A scene request is already running.');
    let request:ReturnType<typeof planSceneRequest>;
    try{request=planSceneRequest(input);}catch(e){
      if(e instanceof SceneTargetClarification&&stillOwns())return {kind:'clarify',message:e.message};
      throw e;
    }
    const ticket=++this.epoch;
    const check=()=>{if(ticket!==this.epoch||!stillOwns())throw Error('Scene request stopped.');};
    check();this.provider=provider;
    try{
      let prompt=request.prompt;
      for(let attempt=0;attempt<maxAttempts;attempt++){
        check();const raw=await provider.ask(prompt);check();
        try{return decodeScenePlan(raw,request);}
        catch {if(attempt+1>=maxAttempts)throw Error('Invalid reply. Your previous scene was kept.');
          // One bounded repair, no echo of arbitrary provider text, no retry of transport errors.
          prompt=request.prompt+'\nThe previous reply failed validation. Use fewer parts, valid IDs, unique refs, and the exact JSON schema.';
        }
      }
      return invalid();
    }finally{if(this.epoch===ticket)this.provider=null;}
  }
}

// A tiny mechanical grammar, not a catalogue of complete models. Each reusable
// component has shaft ports along X, so independent source/load choices compose.
type Mechanism='wind'|'motor'|'gear'|'pump'|'fan'|'flywheel';
const terms:Record<Mechanism,readonly string[]>={
 wind:['wind','wind turbine','windmill','wind rotor'],motor:['motor','electric motor'],gear:['gear','gearbox','gear train'],
 pump:['pump','water pump','centrifugal pump'],fan:['fan','blower'],flywheel:['flywheel']};
function mechanism(label:string){
 const s=label.trim().replace(/^(?:a|an|the) /,'');
 return (Object.keys(terms) as Mechanism[]).find(k=>terms[k].includes(s));
}
export function proceduralSceneForPrompt(input:string,budget:number=sceneBudgets.medium):UniversalScene|null {
 if(!publicSceneText(input,140)||sensitive.test(input))return null;
 const desc=input.normalize('NFKC').toLowerCase().trim().replace(/[.!?]+$/,'')
  .replace(/^(?:hey arrow[, ]+)?(?:(?:make|show|create|build|draw|generate)\s+)?(?:me\s+)?(?:an?\s+)?(?:(?:3d|three dimensional)\s+)?(?:model of\s+)?(?:an?\s+)?/,'');
 const arrangement=composeArrangement(desc,budget);if(arrangement)return arrangement;
 const workshop=composeWorkshopScene(desc,budget);if(workshop)return workshop;
 const engineering=composeEngineeringScene(desc==='bridge'?'pedestrian truss bridge':desc,budget);if(engineering)return engineering;
 let a:Mechanism|undefined,b:Mechanism|undefined,stages:Mechanism[]=[];
 const sequence=desc.split(/ (?:driving|connected to|linked to|coupled to) /);
 if(sequence.length>2){
   if(sequence.length>4)return null;
   const units=sequence.map(mechanism);if(units.some(k=>!k)||units.some((k,i)=>i>0&&k===units[i-1]))return null;
   stages=units.slice(1,-1) as Mechanism[];a=units[0];b=units.at(-1);
 }
 const driven=/^(.+?)[ -](?:powered|driven) (.+)$/.exec(desc);
 const using=/^(.+?) (?:powered by|driven by|using) (.+)$/.exec(desc);
 const linked=/^(.+?) (?:connected to|driving|linked to|coupled to) (.+)$/.exec(desc);
 if(stages.length){/* already parsed as explicit port-connected units */}
 else if(using){a=mechanism(using[2]);b=mechanism(using[1]);}
 else if(driven){a=mechanism(driven[1]);b=mechanism(driven[2]);}
 else if(linked){a=mechanism(linked[1]);b=mechanism(linked[2]);}
 else return null;
 if(!a||!b||a===b)return null;
 const nodes:UniversalNode[]=[];
 function piece(id:string,name:string,shape:UniversalNode['shape'],color:string,p:Vec3,s:Vec3,r:Vec3=[0,0,0],parent?:string,spin?:Vec3){
   nodes.push({id,name,shape,color,position:p,scale:s,rotation:r,visible:true,opacity:1,...(parent?{parentId:parent}:{}),...(spin?{spin}:{})});
 }
 piece('frame','Schematic base','box','#344656',[0,-3.4,0],[12+stages.length*6.8,.4,6]);
 piece('link','Coupling shaft','cylinder','#BCC9D5',[0,0,0],[.48,7.8+stages.length*6.8,.48],[0,0,90]);
 function unit(kind:Mechanism,at:number,side:string){
   const group=side+'Hub';
   // A rotation about local Y rotates cylinder hubs; orient the mesh along
   // the common X shaft. Give blades a dedicated parent with world X spin.
   piece(group,side+' rotor hub','sphere','#7D93A2',[at,0,0],[.8,.8,.8],[0,0,0],undefined,[50,0,0]);
   piece(side+'support',side+' bearing stand','box','#596D7A',[at,-2,0],[.6,2.6,.8]);
   const blade=(n:number,length:number,shape:UniversalNode['shape'],colour:string)=>{
    for(let i=0;i<n;i++){const d=360*i/n,t=d*Math.PI/180;
      piece(side+'Blade'+(i+1),side+' blade '+(i+1),shape,colour,[0,length*.54*Math.cos(t),length*.54*Math.sin(t)],
        [.30,length,.46],[d,0,0],group);}
   };
   switch(kind){
    case 'wind':blade(3,2.8,'capsule','#F3F1E9');break;
    case 'fan':blade(6,1.9,'airfoil','#54ADA7');break;
    case 'motor':
      piece(side+'housing','Motor casing','tube','#348AB3',[at,0,0],[3,2.1,3],[0,0,90]);
      piece(side+'coil','Motor winding','spring','#CB8541',[at,0,0],[2.2,1.6,2.2],[0,0,90]);
      break;
    case 'gear':
      piece(side+'drive','Driving gear','gear','#DCAC58',[0,0,0],[2.6,.5,2.6],[0,0,90],group);
      piece(side+'idler','Idler gear','gear','#778C9D',[at,1.91,0],[1.32,.5,1.32],[0,0,90],undefined,[0,-100,0]);
      break;
    case 'pump':
      piece(side+'case','Pump casing','tube','#38AAB5',[at,0,0],[3.5,1.4,3.5],[0,0,90]);blade(6,1.25,'box','#F1BC65');
      piece(side+'out','Discharge pipe','elbow','#62C9D6',[at,2.18,0],[1.0,1.6,1.0]);break;
    case 'flywheel':piece(side+'rim','Flywheel rim','torus','#7D92A6',[0,0,0],[3.6,.7,3.6],[0,0,90],group);blade(5,1.6,'box','#7D92A6');break;
   }
   return group;
 }
 const left=-3.4*(stages.length+1),start=unit(a,left,'input');
 const middle=stages.map((type,i)=>unit(type,left+6.8*(i+1),'stage'+(i+2)));
 const end=unit(b,-left,'output');
 try{return validateScene({version:1,id:'assembly-'+[a,...stages,b].join('-'),title:desc.slice(0,90)+' · schematic',nodes,steps:[
  {caption:'The input assembly turns the shaft. This is an illustrative coupling, not a dimensioned engineering design.',targets:[start]},
  {caption:'The coupling transmits rotation between the input and output rotors.',targets:['link']},
  ...middle.map((id,i)=>({caption:'Intermediate module '+(i+1)+' shares the input shaft. This schematic shows the connected components, not efficiency or output power.',targets:[id,'link']})),
  {caption:b==='pump'?'The impeller transfers energy to water as it turns in the casing. Pressure and flow are not simulated.':'The output assembly rotates with the coupled shaft.',targets:[end]}
 ]},budget);}catch{return null;}
}

/** Closed offline catalog vocabulary. These are bundled, digest-checked native
 * keys, never URLs; a guard failure must not trigger a silent provider upload. */
export function localCatalogForSubject(input:string):'rotation-axes'|'joint-animation'|null{
 if(!publicSceneText(input,120))return null;
 const q=input.normalize('NFKC').toLowerCase().trim().replace(/[.!?।]+$/u,'').replace(/^hey arrow[, ]+/,'')
  .replace(/^(?:(?:show|open|load|display)(?: me)?|explore) (?:the |a |an )?/,'').replace(/[-_]+/g,' ').replace(/\s+/gu,' ');
 if(['rotation axes','orientation axes','coordinate axes','orientation test','xyz axes','निर्देशांक अक्ष'].includes(q))return 'rotation-axes';
 if(['joint animation','two joint ribbon','two joint ribbon animation','two joint rig','skeletal animation example','simple skin','skinning animation','दो जोड़ों वाला रिबन'].includes(q))return 'joint-animation';
 return null;
}
