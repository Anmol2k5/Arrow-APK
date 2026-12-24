// Scene construction in dimensionless teaching units, with independent mesh and assembly transforms.
// Unlike a scene-name dictionary, chassis, payload, support and finish are composed independently.
import {validateScene,type UniversalNode,type UniversalScene,type Vec3} from './universalScene.ts';
type Shape=UniversalNode['shape']; type Finish=NonNullable<UniversalNode['finish']>;
const ink='#344151',rubber='#283239',metal='#9AAFC1',amber='#F7AA45',glass='#9DDBEF',white='#E6EDF1',teal='#438E91';
const paints:Record<string,string>={red:'#DD514B',blue:'#527DB6',green:'#659766',orange:'#EA893B',white,gold:amber,purple:'#956CB1',yellow:'#E2B54F',black:'#333E48',silver:metal};
class Kit{
 nodes:UniversalNode[]=[];steps:NonNullable<UniversalScene['steps']>=[]; paint:string;
 constructor(c:string){this.paint=c;}
 part(id:string,name:string,shape:Shape,c:string,pos:Vec3,size:Vec3,parent?:string,rot:Vec3=[0,0,0],finish:Finish='paint',extras:Pick<Partial<UniversalNode>,'spin'|'opacity'>={}){
  this.nodes.push({id,name,shape,color:c,position:pos,scale:size,rotation:rot,visible:true,opacity:1,finish,...(parent?{parentId:parent}:{}),...extras});return id;
 }
 rod(id:string,name:string,a:Vec3,b:Vec3,width:number,c:string,parent?:string,finish:Finish='alloy'){
  const [x,y,z]=b.map((v,i)=>v-a[i]),length=Math.hypot(x,y,z);if(length<.001)throw Error('Zero-length member');
  return this.part(id,name,'cylinder',c,a.map((v,i)=>(v+b[i])/2) as Vec3,[width,length,width],parent,[Math.atan2(z,Math.hypot(x,y))*180/Math.PI,0,Math.atan2(-x,y)*180/Math.PI],finish);
 }
 step(caption:string,...targets:string[]){this.steps.push({caption,targets});}
}
type Dock={id:string;p:Vec3};type Base=(k:Kit)=>Dock;
function wheel(k:Kit,id:string,at:Vec3,r:number,width:number,parent:string,spokes=6){
 const hub=k.part(id,id+' axle hub','cylinder',metal,at,[r*.34,width*1.12,r*.34],parent,[90,0,0],'alloy');
 k.part(id+'Tire',id+' rubber tire','tire',rubber,[0,0,0],[2*r,width,2*r],hub,[0,0,0],'rubber');
 for(let i=0;i<spokes;i++){const a=2*Math.PI*i/spokes;k.rod(id+'Spoke'+i,id+' radial spoke '+(i+1),[.1*Math.cos(a),0,.1*Math.sin(a)],[.82*r*Math.cos(a),0,.82*r*Math.sin(a)],r*.09,metal,hub);}
 return hub;
}
function rover(k:Kit,count:number,car:boolean):Dock{
 const base=k.part('chassis',car?'Passenger car body':'Mobile rover chassis','fairing',k.paint,[0,.08,0],[4.6,.85,2.0]);
 for(let i=0;i<count/2;i++)for(const s of [-1,1])wheel(k,(s<0?'left':'right')+'Axle'+(i+1),[-1.5+3*i/(count/2-1),-.39,s*1.02],.55,.29,base,5);
 if(car){k.part('cabin','Passenger cabin glazing','fairing',glass,[.04,.65,0],[2.3,.85,1.68],base,[0,0,0],'glass',{opacity:.85});k.part('roof','Cabin roof','box',k.paint,[.12,1.05,0],[1.46,.1,1.46],base);}
 if(car)for(const sign of [-1,1]){
  const side=sign<0?'L':'R',z=sign*.73;
  for(const [label,x,dx] of [['A',-.99,.44],['B',0,0],['C',.99,-.34]] as const)
   k.rod(side+label+'Pillar','Cabin '+label+' pillar',[x,.47,z],[x+dx,1.02,z*.88],.09,k.paint,base);
  k.part('mirror'+side,'Side mirror','fairing',k.paint,[-.78,.59,sign*.95],[.30,.15,.20],base);
  k.part('handle'+side,'Door handle','box',metal,[.2,.40,sign*.95],[.27,.065,.06],base,[0,0,0],'alloy');
 }
 else k.part('deck','Instrument deck','box',metal,[0,.47,0],[3.3,.15,1.68],base,[0,0,0],'alloy');
 for(const s of [-1,1])k.part('lamp'+(s<0?'L':'R'),'Front headlamp','sphere',amber,[-2.12,.12,s*.62],[.24,.22,.45],base,[0,0,0],'glass');
 k.step('Follow one wheel from its tire through the spokes to the axle and chassis.','leftAxle1Tire','leftAxle1','chassis');
 return {id:base,p:[0,car?1.11:.55,0]};
}
function cycle(k:Kit,powered:boolean):Dock{
 const f=k.part('frame','Seat tube joint','sphere',k.paint,[0,0,0],[.23,.23,.23]);
 const a:Vec3=[-1.8,-.56,0],b:Vec3=[1.8,-.56,0],seat:Vec3=[.28,1.01,0],crank:Vec3=[.05,-.52,0],head:Vec3=[-1.24,.85,0];
 wheel(k,'front',a,.80,powered?.31:.14,f,8);wheel(k,'rear',b,.80,powered?.38:.14,f,8);
 const lines:[string,Vec3,Vec3][]=[['fork',a,head],['topTube',head,seat],['downTube',head,crank],['seatTube',crank,seat],['chainStay',crank,b],['seatStay',seat,b]];
 for(const [id,x,y] of lines)k.rod(id,id.replace(/([A-Z])/g,' $1'),x,y,powered?.18:.12,k.paint,f);
 k.part('saddle','Saddle','fairing',rubber,[.38,1.20,0],[powered?1.27:.73,.20,.48],f,[0,0,0],'rubber');
 k.rod('stem','Steering stem',head,[-1.38,1.37,0],.13,metal,f);k.rod('bars','Handlebars',[-1.38,1.37,-.54],[-1.38,1.37,.54],.12,ink,f);
 k.part('chainring','Drive chainring','gear',metal,crank,[.59,.14,.59],f,[90,0,0],'alloy');
 if(powered){k.rod('exhaustPipe','Curved exhaust outlet',[.1,-.17,.30],[.68,-.67,.37],.12,metal,f);k.rod('silencer','Exhaust silencer',[.68,-.67,.37],[1.58,-.49,.40],.22,metal,f);k.part('frontLamp','Headlight','sphere',amber,[-1.30,.99,0],[.42,.38,.40],f,[0,0,0],'glass');
 k.part('engine','Engine case','box',metal,[.05,.04,0],[.83,.73,.61],f,[0,0,0],'alloy');k.part('tank','Fuel tank','fairing',k.paint,[-.49,.90,0],[1.18,.56,.74],f);}
 else {k.rod('crank','Pedal crank arm',[.05,-.52,.18],[.38,-.69,.22],.11,metal,f);k.part('pedal','Pedal platform','box',rubber,[.38,-.69,.36],[.34,.10,.34],f,[0,0,0],'rubber');}
 k.step('The triangulated frame joins two wheels. The front fork turns with the handlebars.','fork','bars','front','rear');return {id:f,p:[-.98,1.36,0]};
}
function helicopter(k:Kit):Dock{
 const f=k.part('fuselage','Civilian helicopter cabin','sphere',k.paint,[0,0,0],[3.65,1.65,1.70]);
 k.part('canopy','Cockpit glazing','sphere',glass,[-.95,.16,0],[1.98,1.34,1.50],f,[0,0,0],'glass',{opacity:.86});
 k.rod('boom','Tail boom',[1.25,.03,0],[4.23,.56,0],.32,metal,f);k.part('fin','Vertical stabilizer','airfoil',k.paint,[4.10,.76,0],[.7,.75,.16],f);
 k.rod('shaft','Rotor mast',[0,.64,0],[0,1.42,0],.16,metal,f);
 const hub=k.part('mainRotor','Main rotor hub','sphere',metal,[0,1.42,0],[.44,.21,.44],f,[0,0,0],'alloy',{spin:[0,65,0]});
 for(let i=0;i<4;i++){const a=i*Math.PI/2;k.part('blade'+i,'Main rotor blade '+(i+1),'airfoil',ink,[1.62*Math.cos(a),0,-1.62*Math.sin(a)],[3.14,.10,.30],hub,[0,i*90,0],'matte');}
 const tail=k.part('tailRotor','Tail rotor hub','sphere',metal,[4.20,.58,.20],[.22,.22,.22],f,[0,0,0],'alloy',{spin:[0,0,110]});
 for(let i=0;i<3;i++){const a=i*Math.PI*2/3;k.part('tailBlade'+i,'Tail rotor blade '+(i+1),'box',amber,[.34*Math.cos(a),.34*Math.sin(a),0],[.65,.12,.07],tail,[0,0,i*120]);}
 for(const s of [-1,1]){const t=s<0?'Left':'Right';k.rod('skid'+t,t+' landing skid',[-1.55,-1.16,s*.70],[1.42,-1.16,s*.70],.13,metal,f);for(const [i,x] of [-.72,.72].entries())k.rod('post'+t+i,'Skid strut',[x,-.56,s*.39],[x,-1.16,s*.70],.11,metal,f);}
 k.step('The main blades rotate around the mast; the smaller rotor turns at the tail. The skids support the cabin when parked.','mainRotor','shaft','tailRotor','skidLeft');return {id:f,p:[-1.05,-.7,0]};
}
function tripod(k:Kit):Dock{
 const top=k.part('tripodHead','Tripod mount','cylinder',ink,[0,.78,0],[.56,.26,.56],undefined,[0,0,0],'alloy');
 for(let i=0;i<3;i++){const a=Math.PI*2*i/3;k.rod('leg'+i,'Tripod leg '+(i+1),[0,0,0],[1.3*Math.cos(a),-2.35,1.3*Math.sin(a)],.14,metal,top);}
 return {id:top,p:[0,.15,0]};
}
function optics(k:Kit,d:Dock|undefined,id:string,scope:boolean,s=1){
 const parent=d?.id,pos=d?.p??[0,0,0];const camera=k.part(id,scope?'Telescope cradle':'Camera body',scope?'saddle':'box',scope?metal:k.paint,pos,[1.08*s,.78*s,.64*s],parent,[0,0,0],scope?'alloy':'paint');
 const obj=k.part(id+'Barrel',scope?'Optical tube':'Lens barrel','tube',ink,[0,.23*s,(scope?.28:.44)*s],[(scope?.83:.64)*s,(scope?3.7:.76)*s,(scope?.83:.64)*s],camera,[90,0,0],'matte');
 k.part(id+'Lens','Curved objective lens','lens',glass,[0,(scope?1.86:.39)*s,0],[(scope?.76:.55)*s,.16*s,(scope?.76:.55)*s],obj,[0,0,0],'glass',{opacity:.76});
 if(scope)k.part(id+'Eye','Eyepiece','tube',metal,[0,-2.08*s,0],[.32*s,.48*s,.32*s],obj,[0,0,0],'alloy');
 else{k.part(id+'Shutter','Shutter release','cylinder',amber,[.33*s,.43*s,0],[.18*s,.08*s,.18*s],camera);k.part(id+'Finder','Viewfinder','box',ink,[-.27*s,.43*s,0],[.34*s,.18*s,.24*s],camera);}
 k.step(scope?'Light enters the objective and travels along the barrel toward the eyepiece.':'The lens directs light into the camera body; the shutter release is on top.',id+'Lens',obj,scope?id+'Eye':id+'Shutter');return {id:camera,p:[0,.5*s,0] as Vec3};
}
function robot(k:Kit):Dock{
 const trunk=k.part('torso','Robot torso','box',k.paint,[0,.15,0],[1.40,1.35,.80]);k.part('head','Sensor head','fairing',metal,[0,1.28,0],[1.05,.74,.70],trunk,[0,0,0],'alloy');
 for(const s of [-1,1]){const side=s<0?'Left':'Right';k.part('eye'+side,side+' optical sensor','sphere',glass,[s*.25,.07,.34],[.19,.19,.10],'head',[0,0,0],'glass');k.part('joint'+side,side+' shoulder','sphere',metal,[s*.85,.45,0],[.48,.48,.48],trunk);k.rod('arm'+side,side+' arm',[0,0,0],[s*.28,-.96,0],.34,k.paint,'joint'+side);k.part('hand'+side,side+' gripper palm','box',ink,[s*.28,-1.02,0],[.36,.28,.32],'joint'+side);
 k.rod('leg'+side,side+' leg',[s*.40,-.54,0],[s*.44,-1.61,0],.44,metal,trunk);k.part('foot'+side,side+' foot','box',ink,[s*.44,-1.7,.14],[.55,.26,.8],trunk);}
 k.step('The shoulder joints connect each arm to the torso. Two optical sensors sit on the head.','torso','jointLeft','armLeft','head');return {id:'head',p:[0,.46,0]};
}
function house(k:Kit):Dock{
 const shell=k.part('walls','House walls','box',k.paint,[0,0,0],[3.7,2.5,2.7]);
 k.part('roof','Gabled roof','gable',ink,[0,1.77,0],[4.17,1.08,3.16],shell);
 k.part('door','Front door','box','#845B44',[.62,-.49,1.38],[.80,1.51,.10],shell);
 for(const [i,x] of [-1,.0].entries()){k.part('window'+i,'Front window '+(i+1),'box',glass,[x,.17,1.39],[.60,.71,.10],shell,[0,0,0],'glass');}
 k.part('chimney','Chimney','box','#A36B57',[.95,2.19,-.54],[.49,.85,.50],shell);k.step('The two slopes meet at a ridge. The overhang extends beyond the exterior walls.','walls','roof','door');return {id:shell,p:[0,2.4,0]};
}
function pcb(k:Kit):Dock{
 const board=k.part('pcb','Motherboard substrate','box','#347D62',[0,0,0],[4.65,.17,3.25]);
 const chip=k.part('socket','Processor socket','box',metal,[-.44,.16,-.10],[1.13,.17,1.03],board,[0,0,0],'alloy');k.part('cpu','Processor package','box',ink,[0,.15,0],[.81,.15,.74],chip);
 for(let i=0;i<3;i++)k.part('dimm'+i,'Memory slot '+(i+1),'box',k.paint,[.55+i*.28,.20,-.42],[.13,.30,1.65],board);
 for(let i=0;i<3;i++)k.part('pcie'+i,'Expansion slot '+(i+1),'box','#E4CE85',[-1.05,.19,.68+i*.32],[1.66,.26,.13],board);
 for(let i=0;i<6;i++)k.part('cap'+i,'Capacitor '+(i+1),'cylinder',metal,[-1.55+.31*i,.26,-1.02],[.19,.35,.19],board,[0,0,0],'alloy');
 k.part('ports','Rear I/O connector bank','box',metal,[-2.03,.31,-.24],[.41,.46,1.56],board,[0,0,0],'alloy');k.step('The processor seats in its socket. Long memory slots and shorter expansion connectors attach to the board.','cpu','socket','dimm0','pcie0');return {id:board,p:[1.44,.15,0]};
}
function water(k:Kit):Dock{
 const atom=k.part('oxygen','Oxygen atom','sphere','#D45957',[0,0,0],[1.30,1.30,1.30]);for(const s of [-1,1]){
 const name=s<0?'Left':'Right',angle=104.5/2*Math.PI/180,end:Vec3=[1.45*s*Math.sin(angle),1.45*Math.cos(angle),0];
 k.rod('bond'+name,'O-H bond',[0,0,0],end,.17,metal,atom);k.part('hydrogen'+name,'Hydrogen atom','sphere',white,end,[.78,.78,.78],atom);}
 k.step('Two hydrogen atoms bond to oxygen at approximately 104.5 degrees in this bent molecule. Atom sizes and bond lengths are illustrative.','oxygen','hydrogenLeft','hydrogenRight');return {id:atom,p:[0,0,0]};
}
function power(k:Kit,wind:boolean):Dock{
 const stand=k.part('mount',wind?'Tower foundation':'Generator foot','box',metal,[0,-1.45,0],wind?[1.44,.23,1.44]:[3.3,.26,1.62]);
 if(wind){k.part('tower','Turbine tower','cylinder',white,[0,2.30,0],[.33,4.5,.33],stand);k.part('nacelle','Nacelle','fairing',k.paint,[0,4.54,0],[.68,.62,1.20],stand);
 const hub=k.part('rotor','Turbine rotor hub','sphere',metal,[0,4.54,.62],[.45,.45,.45],stand,[0,0,0],'alloy',{spin:[0,0,36]});
 for(let i=0;i<3;i++){const a=i*2*Math.PI/3;k.part('blade'+i,'Wind turbine blade '+(i+1),'airfoil',white,[-1.20*Math.sin(a),1.20*Math.cos(a),0],[.31,2.46,.16],hub,[0,0,i*120]);}
 k.step('Three blades share a hub in front of the nacelle. As wind passes, the rotor turns and drives the generator.','blade0','rotor','nacelle');}
 else{k.part('shaft','Drive shaft','cylinder',metal,[0,1.13,0],[.28,3.04,.28],stand,[0,0,90],'alloy');
 k.part('armature','Rotating armature','cylinder',ink,[0,1.13,0],[.85,1.89,.85],stand,[0,0,90],'alloy',{spin:[0,56,0]});
 k.part('coil','Copper winding','spring','#BB7945',[0,0,0],[1.07,1.61,1.07],'armature',[0,0,0],'copper');
 for(const s of [-1,1])k.part(s<0?'north':'south','Stator pole','box',s<0?'#B95551':'#497BAB',[0,1.13,s*.80],[1.7,.84,.26],stand);k.step('The rotating winding cuts magnetic flux between the stator poles. This cutaway illustrates induction, not an electrical simulation.','armature','coil','north','south');}
 return {id:stand,p:[0,.2,0]};
}
function panel(k:Kit,d:Dock){const plate=k.part('panel','Photovoltaic module','box',metal,d.p,[1.76,.09,1.20],d.id,[0,0,0],'alloy');for(let i=0;i<2;i++)for(let j=0;j<4;j++)k.part('cell'+i+j,'Solar cell '+(4*i+j+1),'box','#385789',[(j-1.5)*.40,.065,(i-.5)*.55],[.36,.02,.50],plate);k.step('The blue photovoltaic cells are held in a rigid metal frame.','panel','cell00');}
function spaceExhibit(k:Kit):Dock{
 const mast=k.part('exhibit','Space exhibition plinth','cylinder',ink,[0,-2,0],[2,.23,2]);k.part('body','Exhibition model body','cylinder',white,[0,1.93,0],[1.10,3.62,1.10],mast);
 k.part('top','Rounded display cap','sphere',k.paint,[0,1.75,0],[1.10,.90,1.10],'body');k.part('stripe','Decorative stripe','cylinder',k.paint,[0,.63,0],[1.12,.22,1.12],'body');k.part('window','Illustrated crew window','sphere',glass,[0,1.19,.53],[.44,.44,.14],'body',[0,0,0],'glass');
 k.step('This static museum exhibit shows a rounded crew capsule above a painted display body. It does not model propulsion or flight.','body','top','window');return {id:mast,p:[0,0,0]};
}
// Construct the silhouette from named proportions rather than scaling a canned mesh.
// The same numeric profile codec also accepts new, bounded provider-designed sections.
const turnedForms:Record<string,number[][]>={
 vase:[[.29,-.5],[.32,-.44],[.44,-.24],[.50,-.03],[.47,.16],[.29,.32],[.22,.43],[.28,.5]],
 bottle:[[.35,-.5],[.41,-.46],[.42,.19],[.39,.28],[.21,.39],[.17,.42],[.17,.5]],
 goblet:[[.38,-.5],[.38,-.46],[.10,-.39],[.09,-.13],[.17,-.05],[.34,.04],[.46,.22],[.48,.43],[.46,.5]],
 'lamp base':[[.45,-.5],[.45,-.41],[.33,-.38],[.29,-.23],[.37,-.03],[.35,.14],[.22,.24],[.13,.35],[.12,.5]]
};
function turnedForm(s:string,budget:number):UniversalScene|null{
 const m=/^(?:(red|blue|green|orange|white|gold|purple|yellow|black|silver) )?(?:(tall|short|wide|slender) )?(vase|bottle|goblet|lamp base)(?: with a (narrow|wide|flared) (neck|rim))?$/.exec(s);
 if(!m)return null;
 const [,paint,aspect,noun,style,where]=m;
 const p=turnedForms[noun].map(([r,y])=>[y>=.32&&style?(where==='rim'&&y<.43?r:Math.min(.5,r*(style==='narrow'?.62:style==='wide'?1.34:1+(y-.31)*3.4))):r,y] as [number,number]);
 const k=new Kit(paints[paint]??teal),w=aspect==='wide'?2.9:aspect==='slender'?1.28:2,h=aspect==='tall'?3.95:aspect==='short'?1.6:2.65;
 k.part('body',noun+' turned silhouette','lathe',k.paint,[0,0,0],[w,h,w],undefined,[0,0,0],noun==='goblet'?'glass':'paint');k.nodes[0].profile=p;
 k.step('The side outline is revolved around the vertical axis to form this exterior. This is a silhouette model; the interior is not hollowed.','body');
 return validateScene({version:1,id:'turned-'+[paint,aspect,noun.replace(' ','-'),style,where].filter(Boolean).join('-'),title:s,nodes:k.nodes,steps:k.steps},budget);
}
type BaseKey='car'|'rover'|'bicycle'|'motorcycle'|'helicopter'|'tripod'|'robot'|'house'|'motherboard'|'water molecule'|'wind turbine'|'generator'|'camera'|'telescope'|'space rocket';
const aliases:Record<string,BaseKey>={'car':'car','passenger car':'car','civilian car':'car','sedan':'car','rover':'rover','survey rover':'rover','bicycle':'bicycle','road bicycle':'bicycle','motorcycle':'motorcycle','motorbike':'motorcycle','helicopter':'helicopter','civilian helicopter':'helicopter','rescue helicopter':'helicopter','tripod':'tripod','robot':'robot','humanoid robot':'robot','house':'house','cottage':'house','motherboard':'motherboard','computer motherboard':'motherboard','water molecule':'water molecule','h2o molecule':'water molecule','wind turbine':'wind turbine','generator':'generator','electric generator':'generator','camera':'camera','digital camera':'camera','telescope':'telescope','optical telescope':'telescope','space rocket':'space rocket','civilian space rocket':'space rocket','museum rocket':'space rocket','rocket':'space rocket'};
const builders:Partial<Record<BaseKey,Base>>={bicycle:k=>cycle(k,false),motorcycle:k=>cycle(k,true),helicopter,tripod,robot,house,motherboard:pcb,'water molecule':water,'wind turbine':k=>power(k,true),generator:k=>power(k,false),'space rocket':spaceExhibit};
const payloads:Record<string,string>={camera:'camera','survey camera':'camera',telescope:'telescope','solar panel':'panel','solar panels':'panel'};
/** Strict, bounded language of civil educational assemblies. Unknown clauses go back to the
 * ordinary validated scene planner. A compound request is never silently reduced to its head. */
export function composeWorkshopScene(desc:string,budget:number):UniversalScene|null{
 const s=desc.replace(/^(?:(?:detailed|small|educational|simple|miniature|editable|realistic|civilian|3d) )*/,'').replace(/ model$/,'').trim();
 if(!Number.isInteger(budget)||budget<1||budget>512)return null;
 const turned=turnedForm(s,budget);if(turned)return turned;
 let [base,...extras]=s.split(/ (?:with|carrying|equipped with) /);if(extras.length>1)return null;
 const mount=base.match(/^(camera|telescope) (?:on|mounted on) (?:a |an |the )?tripod$/);
 if(mount){base='tripod';extras=[mount[1],...extras];}
 let color:string|undefined,count:number|undefined;
 // Prefixes may appear in either order; repeated/unknown modifiers are not ignored.
 for(let i=0;i<2;i++){const lead=base.match(/^(red|blue|green|orange|white|gold|purple|yellow|black|silver|four[- ]wheeled|six[- ]wheeled|4[- ]wheeled|6[- ]wheeled) (.+)$/);if(!lead)break;
 if(lead[1] in paints){if(color)return null;color=lead[1];}else{if(count)return null;count=/^(six|6)/.test(lead[1])?6:4;}base=lead[2];}
 const subject=Object.hasOwn(aliases,base)?aliases[base]:undefined;if(!subject||(count&&subject!=='rover'))return null;
 const attachments=extras.flatMap(e=>e.split(/ and |, /)).map(t=>t.replace(/^(?:an?|the) /,'')).map(t=>Object.hasOwn(payloads,t)?payloads[t]:null);
 if(attachments.length>2||attachments.some(x=>!x)||new Set(attachments).size!==attachments.length)return null;
 if(attachments.length&&!['car','rover','robot','tripod','house','helicopter','bicycle','motorcycle'].includes(subject))return null;
 const theme=color?paints[color]:teal,k=new Kit(theme);let dock:Dock;
 if(subject==='camera'||subject==='telescope')dock=optics(k,subject==='telescope'?tripod(k):undefined,'instrument',subject==='telescope');
 else if(subject==='rover'||subject==='car')dock=rover(k,count??4,subject==='car');else dock=builders[subject]!(k);
 for(const [i,attachment] of attachments.entries()){
  const spread=attachments.length>1?(i?1:-1)*.60:0;const d:Dock={id:dock.id,p:[dock.p[0]+spread,dock.p[1],dock.p[2]]};
  if(attachment==='panel')panel(k,d);else optics(k,d,attachment!,attachment==='telescope',subject==='tripod'?1:.62);
 }
 // Deterministic, stable id includes options, not free text. Hash only distinguishes equivalent assembly boundaries.
 const spec=[subject,count??4,color??'default',...attachments].join('|');let h=2166136261;for(const c of spec)h=Math.imul(h^c.charCodeAt(0),16777619);
 const title=(color?color+' ':'')+(count?count+'-wheel ':'')+subject+(attachments.length?' with '+attachments.map(a=>a==='panel'?'solar panel':a).join(' and '):'');
 try{return validateScene({version:1,id:'workshop-'+(h>>>0).toString(36),title,nodes:k.nodes,steps:k.steps},budget);}catch{return null;}
}
