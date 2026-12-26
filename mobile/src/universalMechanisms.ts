// Original, dimensionless educational components. Ports and members compose;
// none of these recipes are specifications for construction or control.
import {validateScene, type UniversalNode, type UniversalScene, type Vec3} from './universalScene.ts';

type Kind='suspension'|'truss'|'span'|'rail'|'hoist'|'lift'|'pulley'|'gear'|'clock'|'pedal'|'hull'|'submersible';
type Part=UniversalNode['shape'];
const metal='#8297A6', dark='#344B59', copper='#CD8747', yellow='#F3BB54', teal='#4BADA6', glass='#85CBE4';
class Assembly{
 nodes:UniversalNode[]=[];steps:NonNullable<UniversalScene['steps']>=[];
 n(id:string,name:string,shape:Part,c:string,p:Vec3,s:Vec3,r:Vec3=[0,0,0],extra:Partial<Pick<UniversalNode,'parentId'|'spin'|'opacity'>>={}){
  this.nodes.push({id,name,shape,color:c,position:p,scale:s,rotation:r,visible:true,opacity:1,...extra});return id;
 }
 beam(id:string,name:string,a:Vec3,b:Vec3,thickness:number,c:string){
  const x=b[0]-a[0],y=b[1]-a[1],z=b[2]-a[2],len=Math.hypot(x,y,z);
  if(!len)throw Error('Invalid member');
  // Local +Y aligned to the member by X then Z rotation (Rz Ry Rx).
  return this.n(id,name,'cylinder',c,[(a[0]+b[0])/2,(a[1]+b[1])/2,(a[2]+b[2])/2],
    [thickness,len,thickness],[Math.atan2(z,Math.hypot(x,y))*180/Math.PI,0,Math.atan2(-x,y)*180/Math.PI]);
 }
 step(caption:string,...targets:string[]){this.steps.push({caption,targets});}
}
function span(b:Assembly,structure:'suspension'|'truss',rail:boolean){
 b.n('deck','Bridge deck','box',metal,[0,0,0],[12,.28,2.8]);
 for(const sign of [-1,1]){
  const side=sign<0?'left':'right';const z=sign*1.22;
  b.beam(side+'Edge',side+' edge girder',[-6,.08,z],[6,.08,z],.15,dark);
  if(rail)b.beam(side+'Rail',side+' rail',[-6,.22,z*.55],[6,.22,z*.55],.1,metal);
  if(structure==='suspension'){
   for(const end of [-1,1]){
    const id=side+(end<0?'West':'East');
    b.n(id+'Tower','Suspension tower','box',dark,[end*4,1.1,z],[.32,4.4,.32]);
    b.beam(id+'Anchor','Anchor cable',[end*4,3.3,z],[end*6,.18,z],.10,copper);
   }
   for(let i=0;i<8;i++){
    const x=i-4, y=.9+2.4*(x/4)**2, yy=.9+2.4*((x+1)/4)**2;
    b.beam(side+'Cable'+i,side+' cable segment '+(i+1),[x,y,z],[x+1,yy,z],.105,copper);
    if(i)b.beam(side+'Hanger'+i,side+' vertical hanger '+i,[x,.15,z],[x,y,z],.055,teal);
   }
  }else{
   b.beam(side+'Upper',side+' upper chord',[-5,1.8,z],[5,1.8,z],.13,yellow);
   for(let i=0;i<10;i++){const x=i-5;b.beam(side+'Web'+i,side+' diagonal brace '+(i+1),[x,i%2?.14:1.8,z],[x+1,i%2?1.8:.14,z],.12,teal);}
  }
 }
 b.step('The deck spans between supports and carries the illustrated load. This is a structural sketch, not a load calculation.','deck','leftEdge');
 if(structure==='suspension')b.step('The hangers transfer deck load to the curved main cables. The towers support the cable and the end stays carry tension toward the anchors.','leftCable4','leftHanger4','leftWestTower','leftWestAnchor');
 else b.step('The diagonal members form triangles with the top and bottom chords. Their shape provides a load path between supports.','leftWeb4','leftUpper','leftEdge');
}
function wheel(b:Assembly,id:string,x:number,y:number,radius:number,rate:number,kind:'gear'|'pulley'){
 b.n(id,id+' '+kind,kind==='gear'?'gear':'torus',yellow,[x,y,0],[2*radius,.42,2*radius],[90,0,0],{spin:[0,0,rate]});
 b.n(id+'Axle',id+' axle','cylinder',metal,[x,y,0],[.27,1.45,.27],[90,0,0]);
}
function gearing(b:Assembly,input:'pedal'|'clock'|'gear'){
 const r=[1.45,.75,1.1], pos=[-2.1,.1,1.95],rates=[16,-16*r[0]/r[1],16*r[0]/r[2]];
 b.n('frame','Transmission frame','box',dark,[0,0,-.7],[7,4,.35]);
 for(let i=0;i<3;i++)wheel(b,'stage'+(i+1),pos[i],0,r[i],rates[i],'gear');
 if(input==='pedal'){
  b.n('crank','Pedal crank','box',teal,[0,0,0],[2.15,.16,.16],[0,0,0],{parentId:'stage1'});
  b.n('pedal','Pedal platform','box',dark,[1.05,0,0],[.55,.28,.65],[0,0,0],{parentId:'crank'});
 }else if(input==='clock'){
  b.n('dial','Clock face','cylinder','#E1DFCF',[1.95,0,1.1],[2.9,.16,2.9],[90,0,0]);
  b.n('pointer','Illustrative clock hand','box',dark,[0,1.30,-.49],[.09,.1,1.04],[0,0,0],{parentId:'stage3'});
 }
 b.step('The first wheel supplies rotation. Neighbouring external gear wheels rotate in opposite directions.','stage1','stage2');
 b.step('The middle wheel carries motion to the final shaft. Rates illustrate relative wheel sizes; this is not a cut-tooth or timed escapement simulation.','stage2','stage3');
}
function hoist(b:Assembly,cabin:boolean,counter:boolean){
 b.n('beam','Overhead support','box',dark,[0,3.65,0],[5,.3,1.2]);
 wheel(b,'sheave',0,2.5,.9,24,'pulley');
 b.beam('liftLine','Load-side rope',[-.9,2.5,0],[-.9,-.45,0],.09,copper);
 b.beam('returnLine','Return-side rope',[.9,2.5,0],[.9,0,0],.09,copper);
 if(cabin){
  b.n('cabin','Elevator cabin','box',glass,[-.9,-1.45,0],[1.65,2.0,1.5],[0,0,0],{opacity:.35});
  b.n('cabinFloor','Cabin floor','box',dark,[0,-.94,0],[1.65,.1,1.5],[0,0,0],{parentId:'cabin'});
  for(const i of [-1,1])b.beam('guide'+(i<0?'Left':'Right'),'Vertical guide rail',[-.9+i*.94,-3.4,-.65],[-.9+i*.94,3.4,-.65],.1,metal);
 }else b.n('load','Suspended load','box',yellow,[-.9,-1,0],[1.1,1.1,.9]);
 if(counter)b.n('counterweight','Counterweight','box',metal,[.9,-.77,0],[.65,1.54,.7]);
 b.step('The rope changes direction over the sheave. The highlighted line supports the load. The moving wheel is illustrative; rope travel is not simulated.','sheave','liftLine',cabin?'cabin':'load');
 if(counter)b.step('The counterweight acts on the other side of the rope, reducing the imbalance across the drive.','counterweight','returnLine');
}
function underwater(b:Assembly){
 b.n('hull','Research submersible hull','capsule',teal,[0,0,0],[2.3,8,2.3],[0,0,90]);
 b.n('port','Observation dome','sphere',glass,[-3.3,0,0],[1.7,1.7,1.7],[0,0,0],{opacity:.6});
 b.n('pod','Research instrument housing','box',dark,[-.8,-1.2,0],[1.7,.4,.85]);
 b.n('rotor','Propeller hub','sphere',metal,[3.9,0,0],[.55,.42,.42],[0,0,0],{spin:[65,0,0]});
 for(let i=0;i<3;i++){const a=i*2*Math.PI/3;b.n('blade'+i,'Propeller blade '+(i+1),'airfoil',yellow,[0,.55*Math.cos(a),.55*Math.sin(a)],[.18,1.16,.30],[i*120,0,0],{parentId:'rotor'});}
 b.step('This civilian observation vehicle has an enclosed hull, an observation dome and an external science pod. Geometry is conceptual.','hull','port','pod');
 b.step('A rotating propeller moves water behind the vehicle. No hydrodynamic or pressure calculations are performed.','rotor','blade0');
}
// Strict noun/modifier grammar. Do not silently claim to satisfy unsupported details.
export function composeEngineeringScene(desc:string,budget:number):UniversalScene|null{
 const s=desc.replace(/^(?:(?:realistic|detailed|miniature|working|simple|small|educational)\s+)*/,'').replace(/ works$/,'').trim();
 const b=new Assembly();let kind:Kind,modifier='';
 if(/^(?:(?:railway|rail|pedestrian) )?(?:suspension|truss) (?:railway |rail |pedestrian )?bridge$/.test(s)){
  kind=s.includes('suspension')?'suspension':'truss';const rail=/\brail(?:way)?\b/.test(s);modifier=rail?'-rail':'-deck';span(b,kind,rail);
 }else if(/^(?:(?:bicycle|pedal|clock|mechanical) )?(?:gearbox|gear train|clock)$/.test(s)){
  kind=/bicycle|pedal/.test(s)?'pedal':/clock/.test(s)?'clock':'gear';gearing(b,kind);
 }else if(/^(?:(?:counterweighted|counterweight|cable|pulley|traction) )?(?:elevator|lift|hoist|pulley system)$/.test(s)){
  kind=/elevator|lift/.test(s)?'lift':'hoist';const count=kind==='lift'||s.includes('counterweight');modifier=count?'-counter':'';hoist(b,kind==='lift',count);
 }else if(/^(?:research |civilian |ocean research )?(?:submarine|submersible)$/.test(s)){
  kind='submersible';underwater(b);
 }else return null;
 try{return validateScene({id:'assembly-'+kind+modifier,version:1,title:s.slice(0,78)+' · schematic',nodes:b.nodes,steps:b.steps},budget);}catch{return null;}
}
