import {reliefTranslation} from './sketchRelief.ts';
import {arrangementTranslation} from './universalArrangement.ts';
// Original offline, schematic teaching scenes. Coordinates are illustrative, not engineering CAD.
import {getScienceLesson,segmentPose} from './universalScience.ts';
import {validateScene,type UniversalNode,type UniversalScene,type UniversalShape,type Vec3} from './universalScene.ts';

export type LessonId='airplane'|'jetEngine'|'power'|'attention'|'solar'|'fourStroke'|'heart'|'motor';
export type LessonLanguage='en'|'hi';
export type LessonLevel='beginner'|'school'|'college'|'advanced'|'engineering';
export type LessonOptions={language?:LessonLanguage;level?:LessonLevel;primaryTurns?:number;secondaryTurns?:number;inputVoltage?:number;crankDegrees?:number};
const C={ice:'#EAF2F8',navy:'#263C63',blue:'#338ADB',teal:'#24B6AC',mint:'#81D9A5',red:'#CD4545',pink:'#FF97A5',gold:'#F2AF47',copper:'#BE743F',steel:'#8190A1',dark:'#394654',violet:'#9775CD',sun:'#FFCA50'};
const zero=():Vec3=>[0,0,0];
const pi=Math.PI,rad=(d:number)=>d*pi/180,deg=(d:number)=>d*180/pi;
const clean=(v:number)=>Math.round(v*1e6)/1e6;
const aliases:Record<LessonId,string[]>={
 airplane:['aeroplane','airplane','plane','passenger plane','passenger aeroplane','aircraft','airliner','hawai jahaj','हवाई जहाज','हवाई जहाज़'],
 jetEngine:['jetengine','jet engine','turbofan','civil turbofan','जेट इंजन','jet ka engine'],
 power:['power','power transformer','electrical transformer','electrical transformers','electric transformer','electric transformers','step up transformer','step down transformer','बिजली का ट्रांसफार्मर'],
 attention:['attention','self attention','ai transformer','ai transformers','attention architecture','transformer architecture','ट्रांसफॉर्मर आर्किटेक्चर'],
 solar:['solar','solar system','our solar system','planets','saur mandal','सौर मंडल'],
 fourStroke:['fourstroke','four stroke','four stroke engine','4 stroke engine','four stroke car engine','car engine','piston engine','चार स्ट्रोक इंजन','गाड़ी का इंजन'],
 heart:['heart','human heart','dil','insani dil','दिल','मानव हृदय'],
 motor:['motor','electric motor','dc motor','electrical motor','बिजली की मोटर','विद्युत मोटर'],
};
const names:Record<LessonId,[string,string]>={
 airplane:['Passenger aeroplane','यात्री विमान'],jetEngine:['Inside a civil turbofan','यात्री विमान का टर्बोफैन'],power:['AC transformer','एसी ट्रांसफार्मर'],attention:['Inside a transformer block','सेल्फ अटेंशन'],solar:['Our solar system','हमारा सौर मंडल'],fourStroke:['Four-stroke engine','चार स्ट्रोक इंजन'],heart:['Two circuits through the heart','हृदय के दो रक्त परिपथ'],motor:['Electric motor','विद्युत मोटर']
};
function normalized(s:string){return s.normalize('NFKC').toLowerCase().replace(/[-‐‑–—]/gu,' ').replace(/[?!.।]+$/u,'').replace(/\s+/gu,' ').trim();}
export function lessonIdFor(input:string):LessonId|null{
 if(typeof input!=='string'||input.length>150)return null;
 let s=normalized(input).replace(/^(?:(?:hey )?arrow[, ]+)*/,'');
 s=s.replace(/^(?:make|create|generate|show|build|explain|draw) (?:(?:me|how|a|an|the|realistic|detailed|model of|3d|three dimensional) )*/,'').replace(/^ek (?:3d )?/,'').replace(/^3d /,'').replace(/ (?:in 3d|banao|dikhao|samjhao|बनाओ|दिखाओ|समझाओ|works)$/u,'');
 if(/^fourstrokep(?:0|[1-9][0-9]{0,5})$/.test(s)&&Number(s.slice(11))<720000)return 'fourStroke';
 return (Object.keys(aliases) as LessonId[]).find(id=>normalized(id)===s||aliases[id].includes(s))??null;
}
export const universalLessonIds=Object.freeze(Object.keys(aliases) as LessonId[]);
type Note=Partial<Pick<UniversalNode,'parentId'|'opacity'|'spin'|'finish'|'turns'>>;
class Build{
 nodes:UniversalNode[]=[];steps:{caption:string;targets:string[]}[]=[];
 readonly hi:boolean;readonly simple:boolean;
 readonly id:LessonId;readonly o:LessonOptions; constructor(id:LessonId,o:LessonOptions){this.id=id;this.o=o;this.hi=o.language==='hi';this.simple=o.level==='beginner'||o.level==='school';}
 n(id:string,name:string,shape:UniversalShape,color:string,position:Vec3,scale:Vec3,rotation:Vec3=zero(),extra:Note={}){
  const finish=color===C.copper?'copper':color===C.steel?'alloy':this.id==='heart'||this.id==='solar'||this.id==='attention'?'matte':'paint';
  this.nodes.push({id,name,shape,color,position,scale,rotation,visible:true,opacity:1,finish,...extra});return id;
 }
 link(id:string,name:string,a:Vec3,z:Vec3,color:string,width:number,extra:Note={}) {
  const pose=segmentPose(a,z);
  this.n(id,name,'cylinder',color,[(a[0]+z[0])/2,(a[1]+z[1])/2,(a[2]+z[2])/2],[width,pose.length,width],pose.rotation,extra);
 }
 step(en:string,hi:string,targets:string[],simple?:[string,string]){
  this.steps.push({caption:this.simple&&simple?simple[this.hi?1:0]:this.hi?hi:en,targets});
 }
 finish(){return validateScene({version:1,id:this.id,title:names[this.id][this.hi?1:0],nodes:this.nodes,steps:this.steps});}
}
function plane(b:Build){
 // Positive X is forward, +Y is up, positive Z is starboard.
 b.n('fuselage','Passenger fuselage','fairing',C.ice,[0,2,0],[17,2.2,2.45]);
 b.n('nose','Rounded nose','sphere',C.ice,[6.9,.02,0],[3.9,1.75,2],zero(),{parentId:'fuselage'});
 b.n('cockpit','Cockpit glazing','sphere',C.navy,[6.6,.47,0],[2.55,.80,1.99],zero(),{parentId:'fuselage',finish:'glass'});
 for(const [side,k] of [['left',-1],['right',1]] as const){
  for(let i=0;i<13;i++){
   const x=4.8-i*.79,u=x/8.5,c=u<0?.34:.58,t=Math.max(0,(Math.abs(u)-c)/(1-c)),z=k*1.225*Math.sqrt(Math.max(0,1-t*t-(.25/1.10)**2));
   b.n(side+'Window'+i,side+' cabin window '+(i+1),'sphere',C.blue,[x,.25,z],[.32,.34,.14],zero(),{parentId:'fuselage',finish:'glass'});
  }
  const w=side+'Wing',mount=side+'Pylon',eng=side+'Engine',fan=side+'Fan';
  b.n(w,side+' wing','airfoil',C.ice,[-.8,1.72,3.88*k],[4.0,.42,7.3],(k>0?[2,20,180]:[-2,200,0]));
  b.n(side+'Winglet',side+' wingtip','airfoil',C.navy,[-1.92,2.25,7.25*k],[1.1,.14,1.13],[-56*k,-21*k,0]);
  b.n(mount,side+' pylon','airfoil',C.steel,[.65,1.17,3.45*k],[1.55,.94,.29]);
  b.n(eng,side+' engine','tube',C.blue,[.22,-.83,0],[1.7,2.85,1.7],[0,0,-90],{parentId:mount});
  b.n(fan,side+' fan hub','sphere',C.steel,[0,1.05,0],[.45,.5,.45],zero(),{parentId:eng,spin:[0,135,0]});
  for(let j=0;j<9;j++){
   const a=j*2*pi/9;b.n(side+'Blade'+j,side+' fan blade '+(j+1),'airfoil',C.ice,[.40*Math.cos(a),0,.40*Math.sin(a)],[.46,.09,.14],[0,-deg(a)-14,0],{parentId:fan});
  }
  b.n(side+'InletLip',side+' intake lip','torus',C.steel,[0,1.40,0],[1.69,.16,1.69],zero(),{parentId:eng});
  b.n(side+'CoreShaft',side+' engine shaft','cylinder',C.steel,[0,0,0],[.20,1.93,.20],zero(),{parentId:eng});
  b.n(side+'Nozzle',side+' exhaust plug','cone',C.dark,[0,-1.05,0],[.76,.87,.76],[180,0,0],{parentId:eng});
  b.n(side+'Turbine',side+' turbine disc','gear',C.copper,[0,-.76,0],[1.04,.17,1.04],zero(),{parentId:eng,spin:[0,110,0]});
  b.n(side+'Stabilizer',side+' horizontal stabilizer','airfoil',C.navy,[-6.55,2.30,1.85*k],[2,.25,3.65],(k>0?[0,24,180]:[0,204,0]));
  for(let j=0;j<2;j++) b.n(side+'Wheel'+j,side+' main gear wheel '+(j+1),'cylinder',C.dark,[-1.24+j*.68,-.62,k*1.74],[.68,.23,.68],[90,0,0],{finish:'rubber'});
  b.n(side+'Strut',side+' main gear strut','cylinder',C.steel,[-1,.25,k*1.68],[.16,1.5,.16]);
 }
 b.n('fin','Vertical tail fin','airfoil',C.blue,[-6.63,3.74,0],[2.88,.27,3.0],[90,0,-16]);
 b.n('bulkheadA','Forward cabin pressure bulkhead','cylinder',C.steel,[5.34,0,0],[1.9,.09,2.05],[0,0,90],{parentId:'fuselage'});
 b.n('cabinFloor','Internal cabin floor','box',C.gold,[0,-.23,0],[10.7,.09,1.9],zero(),{parentId:'fuselage'});
 for(let i=0;i<4;i++)for(const k of [-1,1])b.n('seat'+i+(k<0?'L':'R'),'Seat row '+(i+1)+(k<0?' port':' starboard'),'box',C.teal,[3.16-2.03*i,-.02,.57*k],[.55,.35,.52],zero(),{parentId:'fuselage'});
 b.n('noseStrut','Nose gear strut','cylinder',C.steel,[5.3,.17,0],[.17,1.4,.17]);
 b.n('noseWheel','Nose wheel','cylinder',C.dark,[5.35,-.57,0],[.60,.29,.60],[90,0,0],{finish:'rubber'});
 b.step('Look along the swept wings. A pressure difference across each wing and the downward change in air momentum are two ways of describing its lift.','पीछे की ओर झुके पंखों को देखें। पंख के ऊपर और नीचे दबाव का अंतर और हवा का नीचे मुड़ना, लिफ्ट को समझने के दो तरीके हैं।',['leftWing','rightWing'],['Wings redirect air downward. The air pushes the plane upward.','पंख हवा को नीचे मोड़ते हैं। हवा विमान को ऊपर धकेलती है।']);
 b.step('Each nacelle holds a fan. The fan accelerates air toward the tail; the reaction on the engine is forward thrust.','हर इंजन के खोल में एक पंखा है। पंखा हवा को पीछे भेजता है और प्रतिक्रिया विमान को आगे धकेलती है।',['leftEngine','leftFan','rightEngine','rightFan']);
 b.step('The tail fin helps stabilize yaw. The horizontal tail and its moving surfaces help control pitch. Roll is mainly controlled at the wings, not by the fin.','खड़ी पूँछ दाएँ-बाएँ दिशा की स्थिरता में मदद करती है। क्षैतिज पूँछ नाक ऊपर या नीचे करती है। रोल मुख्यतः पंखों से नियंत्रित होता है।',['fin','leftStabilizer','rightStabilizer']);
}
function jet(b:Build){
 // Illustrative civil turbofan cutaway. No design parameters or manufacturing dimensions.
 b.n('shell','Outer nacelle','tube',C.steel,[0,0,0],[5.2,12,5.2],[0,0,-90],{opacity:.18});
 b.n('core','Core passage','tube',C.blue,[-.8,0,0],[2.8,8,2.8],[0,0,-90],{opacity:.25});
 b.n('shaft','Shaft','cylinder',C.gold,[0,0,0],[.25,10,.25],[0,0,-90]);
 const disc=(id:string,x:number,r:number,blades:number,col:string)=>{
  b.n(id,id+' hub','sphere',C.dark,[x,0,0],[r*.44,r*.45,r*.45],zero(),{spin:[90,0,0]});
  for(let i=0;i<blades;i++){const a=i*2*pi/blades;b.n(id+'Blade'+i,id+' blade '+(i+1),'airfoil',col,[0,.61*r*Math.cos(a),.61*r*Math.sin(a)],[.33,.72*r,.20],[deg(a),8,5],{parentId:id});}
 };
 disc('fan',4.72,2.36,12,C.ice);
 for(let j=0;j<3;j++)disc('compressor'+j,2.15-j*.83,1.36-j*.07,7,C.steel);
 b.n('combustor','Combustion region','torus',C.gold,[-1.28,0,0],[2.30,1.1,2.30],[0,0,-90]);
 disc('turbine',-2.85,1.18,8,C.copper);
 // Stationary guide vanes alternate with rotating compressors. The asymmetric lobe makes motion visible.
 for(let stage=0;stage<2;stage++){
  const x=1.76-.83*stage;
  for(let i=0;i<6;i++){const a=i*pi/3;
   b.n('stator'+stage+'Vane'+i,'Fixed guide vane '+(stage+1)+'-'+(i+1),'airfoil',C.gold,[x,.87*Math.cos(a),.87*Math.sin(a)],[.23,.55,.17],[deg(a),-9,-8]);}
 }
 b.n('inletCowl','Rounded inlet rim','torus',C.steel,[5.78,0,0],[5.18,.31,5.18],[0,0,-90]);
 b.n('innerSpool','Inner spool shaft','cylinder',C.copper,[-.30,0,0],[.49,6.6,.49],[0,0,-90]);
 b.n('nozzleRim','Exhaust rim','torus',C.dark,[-5.51,0,0],[2.9,.20,2.9],[0,0,-90]);
 b.n('exhaust','Core exhaust','cone',C.dark,[-4.6,0,0],[1.6,2.2,1.6],[0,0,90]);
 b.n('bypassFlow','Illustrative bypass airflow marker','sphere',C.teal,[5.8,1.94,0],[.31,.31,.31]);
 b.n('coreFlow','Illustrative core airflow marker','sphere',C.gold,[5.8,.77,.12],[.31,.31,.31]);
 b.step('At the front the fan moves air. Much of the flow passes around the core through the bypass duct. This cutaway shows the path, not measured flow conditions.','सामने का पंखा हवा चलाता है। इसका बड़ा हिस्सा बीच के कोर के चारों ओर बायपास मार्ग से जाता है। यह सांकेतिक कटाव है।',['fan','shell']);
 b.step('A smaller stream enters the core. The compressor raises its pressure, and fuel releases heat in the combustion region.','हवा का एक छोटा हिस्सा कोर में जाता है। कंप्रेसर उसका दबाव बढ़ाता है और दहन भाग में ईंधन से ऊष्मा निकलती है।',['compressor0','compressor1','compressor2','combustor']);
 b.step('Hot gas transfers energy to turbine blades. Through shafts this powers the fan and compressors; the remaining flow leaves at the exhaust.','गर्म गैस टरबाइन को ऊर्जा देती है। शाफ्ट के जरिए पंखे और कंप्रेसर चलते हैं। बाकी गैस निकास से बाहर जाती है।',['turbine','shaft','exhaust']);
}
export function idealTransformer(np:number,ns:number,vp:number){
 if(!Number.isInteger(np)||!Number.isInteger(ns)||np<1||np>200||ns<1||ns>200||!Number.isFinite(vp)||vp<0||vp>240)throw RangeError('Use 1–200 turns and 0–240 AC volts.');
 return {primaryTurns:np,secondaryTurns:ns,inputVoltage:vp,outputVoltage:clean(vp*ns/np),mode:ns>np?'step-up':ns<np?'step-down':'one-to-one'};
}
function power(b:Build){
 const t=idealTransformer(b.o.primaryTurns??8,b.o.secondaryTurns??4,b.o.inputVoltage??12);
 for(const [id,x] of [['primary',-3],['secondary',3]] as const){
  b.n(id+'Leg',id+' core limb','box',C.dark,[x,0,0],[1.06,5.5,1.38]);
  b.n(id+'Coil',id+' winding ('+(id==='primary'?t.primaryTurns:t.secondaryTurns)+' turns)','spring',id==='primary'?C.copper:C.blue,[x,0,0],[2.65,4.55,2.6],zero(),{turns:id==='primary'?t.primaryTurns:t.secondaryTurns});
  for(let j=0;j<2;j++){const fy=j?2.48:-2.48;
   b.link(id+'Lead'+j,id+' winding lead '+(j+1),[x+.98,j?2.14:-2.14,0],[x+(j?1:-1),fy,1.1],id==='primary'?C.copper:C.blue,.10);
   b.n(id+'Bushing'+j,id+' insulating bushing '+(j+1),'torus',C.ice,[x+(j?1:-1),fy,1.0],[.55,.14,.55],[90,0,0],{finish:'matte'});
  }
  for(let j=0;j<2;j++)b.n(id+'Terminal'+j,id+' terminal '+(j+1),'sphere',C.gold,[x+(j?1:-1),j?2.48:-2.48,1.1],[.42,.42,.42]);
 }
 for(const [key,y] of [['upper',3],['lower',-3]] as const){
  for(let i=0;i<5;i++)b.n(key+'Layer'+i,key+' laminated core layer '+(i+1),'box',i%2?C.steel:C.dark,[0,y,-.67+i*.335],[7.06,.70,.30]);
 }
 // RMS voltages share a vertical display scale. These ideal in-phase traces use the
 // same reference winding direction and dotted-terminal polarity; they are not measurements.
 const span=Math.max(1,t.inputVoltage,t.outputVoltage);
 for(const [key,volt,base,color] of [['primaryWave',t.inputVoltage,-5.05,C.copper],['secondaryWave',t.outputVoltage,-7.16,C.blue]] as const){
  b.n(key+'Axis',(key==='primaryWave'?'Primary AC voltage '+t.inputVoltage+' V RMS':'Secondary AC voltage '+t.outputVoltage+' V RMS'),'box',C.steel,[0,base,-.12],[7,.035,.04]);
  const point=(j:number):Vec3=>[-3.4+6.8*j/20,base+volt/span*.83*Math.sin(2*pi*j/20),0];
  for(let j=0;j<20;j++){const a=point(j),z=point(j+1),pose=segmentPose(a,z);
   b.n(key+j,key+' voltage segment '+(j+1),'cylinder',color,[(a[0]+z[0])/2,(a[1]+z[1])/2,0],[.1,pose.length,.1],pose.rotation);}
 }
 b.n('voltageCursor','AC graph time cursor','box',C.mint,[-3.4,-6.13,.07],[.054,4.25,.055]);
 if(t.inputVoltage>0)b.n('fluxSign','Magnetic flux direction indicator','cone',C.sun,[0,3,.94],[.28,1.25,.28],[0,0,-90]);
 b.step('Apply alternating voltage to the primary winding. The changing magnetic flux links both coils through the laminated core.','प्राथमिक कुंडली को एसी वोल्टेज दें। बदलता चुंबकीय फ्लक्स परतदार कोर से होकर दोनों कुंडलियों को जोड़ता है।',['primaryCoil','primaryLeg','upperLayer2']);
 b.step('The two copper circuits are electrically separate. An alternating flux induces voltage in the secondary winding. The helices have the chosen number of turns. Wire spacing and insulation are schematic.','दोनों विद्युत परिपथ अलग हैं। बदलते फ्लक्स से द्वितीयक कुंडली में वोल्टेज प्रेरित होता है। चित्र में चुने हुए चक्कर दिखते हैं। तार का अंतर और इन्सुलेशन सांकेतिक हैं।',['primaryCoil','secondaryCoil','secondaryLeg']);
 b.step(`Ideal turns ratio: Vs / Vp = Ns / Np. With ${t.primaryTurns} primary turns, ${t.secondaryTurns} secondary turns and ${t.inputVoltage} V AC input, the secondary is ${t.outputVoltage} V AC. This neglects losses.`,`आदर्श अनुपात: Vs / Vp = Ns / Np। प्राथमिक में ${t.primaryTurns} और द्वितीयक में ${t.secondaryTurns} चक्कर, इनपुट ${t.inputVoltage} वोल्ट एसी है, तो आउटपुट ${t.outputVoltage} वोल्ट एसी होगा। हानि शामिल नहीं है।`,['primaryCoil','secondaryCoil','primaryWave4','secondaryWave4','voltageCursor']);
}
export function attentionWeights(query:readonly number[],keys:readonly (readonly number[])[]):number[]{
 if(!Array.isArray(query)||query.length<1||query.length>64||keys.length<1||keys.length>32||query.some(v=>!Number.isFinite(v)||Math.abs(v)>1000)||keys.some(k=>k.length!==query.length||k.some(v=>!Number.isFinite(v)||Math.abs(v)>1000)))throw RangeError('Invalid attention vectors.');
 const z=keys.map(k=>query.reduce((sum,v,i)=>sum+v*k[i],0)/Math.sqrt(query.length));
 const max=Math.max(...z),ex=z.map(v=>Math.exp(v-max)),sum=ex.reduce((a,c)=>a+c,0);return ex.map(v=>v/sum);
}
function attention(b:Build){
 const x=[-3.4,0,3.4],words=['Birds','can','fly'];
 for(let i=0;i<3;i++){
  b.n('token'+i,'Token: '+words[i],'box',C.blue,[x[i],-4.2,0],[2.35,.55,1.1]);
  b.n('embedding'+i,words[i]+' embedding','box',C.teal,[x[i],-3,0],[2.18,.45,.9]);
  b.n('position'+i,'Position '+(i+1),'sphere',C.gold,[x[i]+.86,-2.6,0],[.38,.38,.38]);
 }
 const keys=[[1,0],[0,1],[1,1]];
 for(let j=0;j<3;j++){
  b.n('proj'+j,['Query projection','Key projection','Value projection'][j],'box',[C.violet,C.copper,C.mint][j],[x[j],-1.6,0],[2.55,.7,1.36]);
  const ws=attentionWeights(keys[j],keys);
  for(let i=0;i<3;i++)b.n('w'+j+i,words[j]+' attention to '+words[i]+': '+ws[i].toFixed(2),'box',C.blue,[x[i]*.51,.05+j*.54,0],[1.46,.42,ws[i]*3.4]);
 }
 // Show concrete value mixing for the first query, rather than just naming an FFN block.
 const values=[[1,0],[0,1],[1,1]],w=attentionWeights(keys[0],keys);
 const mix=values[0].map((_,c)=>values.reduce((sum,v,i)=>sum+w[i]*v[c],0));
 for(let c=0;c<2;c++)b.n('mix'+c,'First head output component '+(c+1)+': '+mix[c].toFixed(2),'box',C.copper,[-2.45+c*.75,2.65,0],[.42,.55,mix[c]*1.52]);
 for(let i=0;i<3;i++)b.link('embedLink'+i,'Embedding to projection '+(i+1),[x[i],-2.70,0],[x[i],-1.98,0],C.steel,.085);
 b.link('skipIn','Residual branch input',[3.37,-2.95,0],[5.39,-2.37,0],C.gold,.13);
 b.link('skipOut','Residual branch sum',[5.39,4.8,0],[3.4,4.37,0],C.gold,.13);
 b.n('dataPulse','Illustrative token passage','sphere',C.sun,[0,-4.2,1.05],[.31,.31,.31]);
 b.n('head1','Attention head one','box',C.teal,[-2,2.1,0],[3.4,.48,.95]);
 b.n('head2','Attention head two','box',C.mint,[2,2.1,0],[3.4,.48,.95]);
 b.n('residual','Residual path','tube',C.gold,[5.40,1.22,0],[.30,7.2,.30]);
 b.n('norm','Normalization','box',C.violet,[0,3.18,0],[6.8,.52,1.2]);
 b.n('ffn','Feed-forward network','box',C.ice,[0,4.35,0],[6.8,.72,1.5]);
 b.step('Each token starts with an embedding and positional information. A learned projection produces query, key and value vectors for each token.','हर टोकन की एम्बेडिंग और स्थिति होती है। सीखे हुए प्रक्षेपण हर टोकन के लिए क्वेरी, की और वैल्यू बनाते हैं।',['token0','token1','token2','embedding0','position1','proj0','proj1','proj2']);
 b.step('In this unmasked toy example, each attention row is softmax of scaled query–key dot products. Taller depth means more weight. Each row sums to one.','इस छोटे, बिना मास्क वाले उदाहरण में स्केल किए क्वेरी और की डॉट प्रोडक्ट पर सॉफ्टमैक्स लगता है। गहरी पट्टी का भार अधिक है। हर पंक्ति का योग एक है।',['w00','w01','w02','w10','w11','w12','w20','w21','w22']);
 b.step('Each head mixes value vectors with its own weights. The model combines heads, adds residual paths, applies normalization and transforms each position with a feed-forward network. Block order varies by architecture.','हर हेड अपने भार से वैल्यू मिलाता है। मॉडल हेड जोड़ता है और रेज़िड्युअल पथ, नॉर्मलाइज़ेशन तथा फीड-फॉरवर्ड परत इस्तेमाल करता है। क्रम मॉडल के अनुसार बदलता है।',['head1','head2','residual','norm','ffn']);
}
function solar(b:Build){
 b.n('sun','Sun','sphere',C.sun,[0,0,0],[2.5,2.5,2.5]);
 const planets=[
  ['Mercury',.24,1.9,C.steel,88],['Venus',.42,2.8,C.gold,225],['Earth',.47,3.7,C.blue,365],['Mars',.35,4.55,C.red,687],
  ['Jupiter',1.15,5.87,C.copper,4333],['Saturn',.94,7.63,C.gold,10759],['Uranus',.75,9.23,C.teal,30687],['Neptune',.72,10.6,C.navy,60190]
 ] as const;
 planets.forEach(([name,d,r,col,days],i)=>{
  const id=name.toLowerCase(),yaw=(i*89+17)%360;
  // Orbit as an invisible pivot with a *visible* narrow stem inside Sun;
  // avoiding visibility=false preserves child visibility in renderers with inheritance.
  b.n(id+'Orbit',name+' orbital pivot','sphere',C.sun,[0,0,0],[.02,.02,.02],[0,yaw,0],{spin:[0,9*365/days,0]});
  b.n(id+'Path',name+' schematic orbit','ring',C.steel,[0,-.03,0],[2*r,.035,2*r],zero(),{opacity:.60});
  b.n(id,name,'sphere',col,[r,0,0],[d,d,d],zero(),{parentId:id+'Orbit',spin:[0,i===1?-9:15,0]});
  if(id==='saturn')b.n('saturnRing','Saturn rings','torus',C.ice,[0,0,0],[1.70,.06,1.70],[18,0,22],{parentId:id});
  if(id==='jupiter')for(let j=0;j<3;j++){const h=(j-1)*.192,diam=2*Math.sqrt((d*.502)**2-h*h);
   b.n('jupiterBelt'+j,'Jovian cloud belt '+(j+1),'ring',j===1?C.ice:C.gold,[0,h,0],[diam,.054,diam],zero(),{parentId:id});}
  if(id==='earth'){
   b.n('lunarPivot','Lunar orbital frame','sphere',C.blue,[r,0,0],[.015,.015,.015],zero(),{parentId:'earthOrbit',spin:[0,9*365/27.3,0]});
   b.n('moon','Moon (enlarged)','sphere',C.steel,[.55,0,0],[.14,.14,.14],zero(),{parentId:'lunarPivot',finish:'matte'});
  }
  if(id==='earth')b.n('earthMark','Earth rotation marker','sphere',C.mint,[.193,.09,.10],[.095,.10,.07],zero(),{parentId:id});
 });
 b.step('The Sun is the central star. The inner rocky planets, in order, are Mercury, Venus, Earth and Mars. Sizes and distances use separate illustrative scales so that all planets remain visible.','सूर्य केंद्र में तारा है। भीतर के चट्टानी ग्रह क्रम से बुध, शुक्र, पृथ्वी और मंगल हैं। सभी ग्रह दिखाने के लिए आकार और दूरी अलग सांकेतिक पैमानों पर हैं।',['sun','mercury','venus','earth','mars']);
 b.step('Jupiter and Saturn are gas giants. Uranus and Neptune are ice giants. All eight planets revolve around the Sun.','बृहस्पति और शनि गैसीय दानव हैं। अरुण और वरुण बर्फीले दानव हैं। आठों ग्रह सूर्य की परिक्रमा करते हैं।',['jupiter','saturn','uranus','neptune']);
 b.step('The orbit pivots use approximate relative orbital periods; paths are circular and not to distance scale. Rotation is the spin about a planet’s own axis, distinct from its revolution.','यहाँ कक्षीय गति अनुमानित सापेक्ष परिक्रमण काल पर है। पथ गोल और सांकेतिक हैं। अक्ष पर घूमना घूर्णन है, सूर्य के चारों ओर घूमना परिक्रमण है।',['earth','earthMark','earthPath','neptunePath']);
}
export function sampleFourStroke(angle:number){
 if(!Number.isFinite(angle))throw RangeError('Finite crank angle required.');
 const d=(angle%720+720)%720,a=rad(d),r=1.15,l=3.35;
 const pinX=r*Math.sin(a),pinY=-2.7+r*Math.cos(a),wristY=pinY+Math.sqrt(l*l-pinX*pinX);
 const stage=Math.floor(d/180),cycle=rad(d%180);
 return {degrees:d,stage,stroke:['Intake','Compression','Power','Exhaust'][stage],
  pinX,pinY,wristY,rodAngle:deg(Math.atan2(pinX,wristY-pinY)),rodLength:l,
  intakeLift:stage===0?Math.sin(cycle)*.4:0,exhaustLift:stage===3?Math.sin(cycle)*.4:0,
  spark:d>=350&&d<370,camDegrees:d/2};
}
function piston(b:Build){
 const s=sampleFourStroke(b.o.crankDegrees??90);
 b.n('cylinder','Cutaway cylinder','tube',C.steel,[0,1.8,0],[3.1,4.3,3.1],zero(),{opacity:.14});
 b.n('piston','Piston','cylinder',C.ice,[0,s.wristY+.11,0],[2.48,.85,2.48]);
 b.n('ring','Piston ring','torus',C.dark,[0,.24,0],[2.5,.08,2.5],zero(),{parentId:'piston'});
 b.n('oilRing','Oil-control piston ring','torus',C.dark,[0,-.22,0],[2.50,.09,2.50],zero(),{parentId:'piston'});
 for(let i=0;i<3;i++)b.n('cylinderFin'+i,'Cooling fin '+(i+1),'torus',C.steel,[0,1.87+i*.45,0],[3.45,.14,3.45],zero(),{opacity:.32});
 b.n('wrist','Wrist pin','cylinder',C.steel,[0,s.wristY,0],[.38,1.65,.38],[90,0,0]);
 b.n('rod','Connecting rod','box',C.copper,[s.pinX/2,(s.pinY+s.wristY)/2,0],[.35,s.rodLength,.31],[0,0,s.rodAngle]);
 b.n('crankshaft','Crankshaft','cylinder',C.navy,[0,-2.7,0],[.45,2.3,.45],[90,0,0]);
 b.n('crankpin','Crank pin','cylinder',C.gold,[s.pinX,s.pinY,0],[.42,1.55,.42],[90,0,0]);
 b.n('crankweb','Crank web','box',C.blue,[s.pinX/2,(s.pinY-2.7)/2,-.39],[.56,1.15,.25],[0,0,-s.degrees]);
 b.n('flywheel','Flywheel','cylinder',C.steel,[0,-2.7,-.92],[2.9,.31,2.9],[90,0,-s.degrees]);
 b.n('flywheelMark','Flywheel reference mark','sphere',C.gold,[.98,-.18,0],[.23,.12,.23],zero(),{parentId:'flywheel'});
 for(const [id,x,lift,color] of [['intake',-.75,s.intakeLift,C.blue],['exhaust',.75,s.exhaustLift,C.red]] as const){
  b.n(id+'Valve',id+' valve head','cylinder',color,[x,3.74-lift,0],[.83,.13,.83]);
  b.n(id+'Stem',id+' valve stem','cylinder',C.steel,[0,.47,0],[.14,.89,.14],zero(),{parentId:id+'Valve'});
 }
 b.link('inletPort','Intake port',[-.76,4.01,0],[-2.05,4.44,0],C.blue,.55);
 b.link('exhaustPort','Exhaust port',[.76,4.01,0],[2.05,4.44,0],C.red,.55);
 b.n('sparkPlug','Spark plug','capsule',s.spark?C.sun:C.ice,[0,4.15,0],[.25,.86,.25]);
 b.step('Intake: the piston travels down as the intake valve opens. The diagram shows an ideal four-stroke cycle, with no valve overlap.','प्रवेश: इनटेक वाल्व खुलता है और पिस्टन नीचे जाता है। यह बिना वाल्व ओवरलैप का आदर्श चार स्ट्रोक चक्र है।',['intakeValve','piston','cylinder']);
 b.step('Compression: both valves close, and the piston moves up. Near the top, the spark plug ignites the compressed mixture.','संपीड़न: दोनों वाल्व बंद हैं। पिस्टन ऊपर जाकर मिश्रण दबाता है। ऊपरी सिरे के पास स्पार्क प्लग मिश्रण जलाता है।',['piston','sparkPlug']);
 b.step('Power: expansion pushes the piston down. The connecting rod transfers force to the crankshaft; the rod length stays constant.','पावर: फैलती गैस पिस्टन को नीचे धकेलती है। स्थिर लंबाई की कनेक्टिंग रॉड बल क्रैंकशाफ्ट तक पहुँचाती है।',['rod','crankpin','crankshaft']);
 b.step('Exhaust: the exhaust valve opens as the piston returns upward. One four-stroke cycle takes two crankshaft revolutions.','निकास: एग्जॉस्ट वाल्व खुलता है और पिस्टन ऊपर आता है। चार स्ट्रोक पूरे करने में क्रैंकशाफ्ट दो चक्कर लगाता है।',['exhaustValve','piston','flywheel']);
}
function heart(b:Build){
 // Anterior educational diagram: anatomical right appears at viewer left. Colors signify oxygen content.
 b.n('rightAtrium','Right atrium','sphere',C.blue,[-1.4,1.0,.42],[2.35,2.12,1.9],[0,0,-15]);
 b.n('rightVentricle','Right ventricle','sphere',C.blue,[-.92,-1.03,.64],[2.44,3.47,2.0],[0,0,18]);
 b.n('leftAtrium','Left atrium','sphere',C.pink,[1.18,1.12,-.51],[2.12,1.84,1.86]);
 b.n('leftVentricle','Left ventricle','sphere',C.red,[1.09,-1.19,0],[2.28,3.78,2.26],[0,0,18]);
 b.n('superiorCava','Superior vena cava','tube',C.navy,[-2.02,2.65,.1],[.78,2.45,.78],[0,0,-7]);
 b.n('inferiorCava','Inferior vena cava','tube',C.navy,[-2.14,-.66,-.47],[.76,2.65,.76],[0,0,4]);
 b.n('aorta','Aortic arch','elbow',C.red,[.32,2.64,-.24],[1.71,2.10,1.15],[0,0,110]);
 b.n('aorticLimb','Descending aorta','tube',C.red,[1.29,.86,-1.33],[.72,3.36,.72]);
 b.n('pulmonaryTrunk','Pulmonary trunk','tube',C.blue,[-.15,1.57,1.26],[.97,2.15,.97],[0,0,-18]);
 for(const [side,k] of [['left',1],['right',-1]] as const){
  b.n(side+'Artery',side+' pulmonary artery','tube',C.blue,[.3+1.1*k,2.45,.73],[.57,2.04,.57],[0,0,82*k]);
  for(let i=0;i<2;i++)b.n(side+'Vein'+i,side+' pulmonary vein '+(i+1),'tube',C.pink,[1.28+1.24*k,1.48-i*.48,-1.1],[.37,1.74,.37],[0,0,87*k]);
 }
 for(const [id,name,x,y,z,c] of [
  ['tricuspid','Tricuspid valve',-1.27,.25,1.25,C.mint],['pulmonic','Pulmonary valve',-.46,.78,1.47,C.gold],
  ['mitral','Mitral valve',1.24,.23,.53,C.mint],['aortic','Aortic valve',.49,1.49,.41,C.gold]
 ] as const)b.n(id,name,'torus',c,[x,y,z],[.87,.14,.87],[35,0,0]);
 // Systemic outflow branches and septum are schematic, not a diagnostic anatomical model.
 for(const [i,x] of [-.2,.20,.55].entries())b.link('archBranch'+i,['Brachiocephalic trunk','Left common carotid artery','Left subclavian artery'][i],[x,3.15,-.38],[x+.15*i,3.72+.08*i,-.38],C.red,.21);
 b.n('septum','Interventricular septum','sphere',C.pink,[.10,-1.08,.53],[.26,2.73,1.66],[0,0,15]);
 b.link('coronaryProx','Schematic coronary artery',[.38,1.59,1.18],[-.24,.33,1.67],C.red,.15);
 b.link('coronaryDist','Coronary artery, anterior branch',[-.24,.33,1.67],[.25,-1.71,1.40],C.red,.11);
 b.n('lungBed','Schematic lung circuit','sphere',C.mint,[-3.68,2.50,-.42],[.46,.46,.46]);
 b.n('bodyBed','Schematic body circuit','sphere',C.mint,[2.8,-3.7,-.6],[.46,.46,.46]);
 b.n('bloodTracer','Route of a blood cell','sphere',C.sun,[-2.02,3.4,.1],[.35,.35,.35]);
 b.step('Front view: the person’s right is on your left. Body blood enters the right atrium through the venae cavae, then passes through the tricuspid valve to the right ventricle. Blue marks lower oxygen, not actual blue blood.','सामने से देखने पर व्यक्ति की दाईं ओर आपकी बाईं तरफ है। शरीर से रक्त महाशिराओं से दाएँ आलिंद में आता है और त्रिकपर्दी वाल्व से दाएँ निलय में जाता है। नीला रंग कम ऑक्सीजन का संकेत है।',['superiorCava','inferiorCava','rightAtrium','tricuspid','rightVentricle']);
 b.step('The right ventricle ejects blood through the pulmonary valve and pulmonary arteries to the lungs. Arteries carry blood away from the heart, not necessarily oxygen-rich blood.','दायाँ निलय रक्त को फुफ्फुसीय वाल्व और धमनियों से फेफड़ों तक भेजता है। धमनी की पहचान हृदय से बाहर जाने की दिशा है, ऑक्सीजन की मात्रा नहीं।',['rightVentricle','pulmonic','pulmonaryTrunk','leftArtery','rightArtery']);
 b.step('From the lungs, oxygen-rich blood returns through pulmonary veins to the left atrium. It crosses the mitral valve into the left ventricle.','फेफड़ों से ऑक्सीजन युक्त रक्त फुफ्फुसीय शिराओं से बाएँ आलिंद में आता है और माइट्रल वाल्व से बाएँ निलय में जाता है।',['leftVein0','rightVein0','leftAtrium','mitral','leftVentricle']);
 b.step('The left ventricle sends blood through the aortic valve and aorta to the body. Both ventricles normally contract together; the step order traces a blood cell’s route, not alternating pumps.','बायाँ निलय एओर्टिक वाल्व और महाधमनी से रक्त शरीर तक भेजता है। दोनों निलय सामान्यतः साथ सिकुड़ते हैं। ये चरण रक्त का मार्ग बताते हैं।',['leftVentricle','aortic','aorta','aorticLimb']);
}
function motor(b:Build){
 b.n('stator','Stator housing','tube',C.steel,[0,0,0],[6.4,5.7,6.4],[90,0,0],{opacity:.18});
 b.n('north','North pole','box',C.red,[-2.38,0,0],[1,2,3.7]);
 b.n('south','South pole','box',C.blue,[2.38,0,0],[1,2,3.7]);
 b.n('rotorPivot','Rotor axial frame','sphere',C.dark,[0,0,0],[.02,.02,.02],[90,0,0]);
 b.n('rotor','Rotor','cylinder',C.dark,[0,0,0],[2.61,4.0,2.61],zero(),{parentId:'rotorPivot',spin:[0,90,0]});
 b.n('shaft','Output shaft','cylinder',C.ice,[0,0,0],[.5,7.6,.5],zero(),{parentId:'rotor'});
 b.n('winding','Armature winding','spring',C.copper,[0,0,0],[3.05,3.7,3.05],zero(),{parentId:'rotor'});
 b.n('commutator','Commutator insulator','cylinder',C.dark,[0,2.52,0],[.85,.8,.85],zero(),{parentId:'rotor',finish:'rubber'});
 for(let i=0;i<2;i++)b.n('contact'+i,'Copper commutator half '+(i+1),'splitCollar',C.copper,[0,0,(i?-.266:.266)],[1.1,.79,.53],[0,i?180:0,0],{parentId:'commutator'});
 for(let i=0;i<2;i++)b.n('bearing'+i,'Fixed shaft bearing '+(i+1),'torus',C.steel,[0,0,i?3.23:-2.76],[.96,.27,.96],[90,0,0]);
 b.n('mountFoot','Mounting foot','box',C.steel,[0,-3.25,0],[4.3,.32,3.65]);
 b.n('brushA','Brush A','box',C.dark,[.85,0,2.5],[.67,.42,.71]);
 b.n('brushB','Brush B','box',C.dark,[-.85,0,2.5],[.67,.42,.71]);
 for(let i=0;i<3;i++)b.n('field'+i,'Field direction arrow '+(i+1),'cone',C.gold,[-.1,1.8+i*.42,0],[.25,.78,.25],[0,0,-90]);
 b.step('This schematic shows a brushed DC motor. The fixed magnets establish a field from the north pole toward the south pole across the gap.','यह ब्रश वाली डीसी मोटर का सांकेतिक चित्र है। स्थिर चुम्बकों के बीच क्षेत्र हवा के अंतराल में उत्तर से दक्षिण की ओर है।',['north','south','field0','field1','field2']);
 b.step('Current in opposite sides of the rotor winding experiences opposite forces in the field. These forces create a torque about the shaft.','रोटर की कुंडली के विपरीत भागों की धारा पर विपरीत बल लगते हैं। इन बलों से शाफ्ट पर घूर्णन आघूर्ण बनता है।',['rotor','winding','shaft']);
 b.step('Brushes contact the rotating commutator, switching coil connections so the torque continues in the same direction. Rotation speed here is illustrative, not an electrical simulation.','ब्रश घूमते कम्यूटेटर को छूते हैं। वह कुंडली का संपर्क बदलता है ताकि आघूर्ण की दिशा बनी रहे। दिखाई गई गति केवल उदाहरण है।',['brushA','brushB','commutator']);
}
const builds:Record<LessonId,(b:Build)=>void>={airplane:plane,jetEngine:jet,power,attention,solar,fourStroke:piston,heart,motor};
export function getUniversalLesson(subject:string,options:LessonOptions={}):UniversalScene|null{
 const id=lessonIdFor(subject);if(!id)return getScienceLesson(subject,options.language??'en');
 const b=new Build(id,options);builds[id](b);
 if(options.level==='beginner')b.steps.forEach((s,i)=>{s.caption=lessonDetail(id,i,b.hi?'hi':'en','simpler')??s.caption;});
 if(options.level==='school'||options.level==='engineering'){
  const example=lessonDetail(id,b.steps.length-1,b.hi?'hi':'en','example');
  if(example)b.steps.push({caption:example,targets:[...b.steps[b.steps.length-1].targets]});
 }
 if(options.level==='advanced'||options.level==='engineering'){
  const formula=lessonDetail(id,0,b.hi?'hi':'en','formula');
  if(formula)b.steps.push({caption:formula,targets:[...b.steps[b.steps.length-1].targets]});
 }
 const scene=b.finish();
 if(id==='fourStroke'&&options.crankDegrees!==undefined){
  const m=Math.round(sampleFourStroke(options.crankDegrees).degrees*1000)%720000;
  scene.id=m===90000?'fourStroke':'fourStrokeP'+m;
 }
 return scene;
}

export type LessonContext={source:'youtube-title'|'user-subject';authorized:boolean;current:boolean;
 text:string;packageName?:string;field?:'player-title'|'recommendation'|'other';secure?:boolean};
export type LessonContextResult={kind:'topic';id:LessonId;basis:'title-only'|'user-subject'}|{kind:'clarify';choices:LessonId[]}|{kind:'none'};
/**
 * Local only. Callers must derive authorization/current/field from their own
 * session and native observation, not from a provider or the visible text.
 * Never returns text or claims to have observed a frame, caption or timestamp.
 */
export function resolveLessonContext(e:LessonContext):LessonContextResult{
 if(!e||e.authorized!==true||e.current!==true||e.secure===true||!['youtube-title','user-subject'].includes(e.source)||typeof e.text!=='string'||e.text.length>180||!e.text.trim())return {kind:'none'};
 if(e.source==='youtube-title'&&(e.packageName!=='com.google.android.youtube'||e.field!=='player-title'))return {kind:'none'};
 const t=normalized(e.text),basis=e.source==='youtube-title'?'title-only':'user-subject';
 const rules:[LessonId,RegExp][]=[
 ['airplane',/\b(?:passenger (?:plane|jet)|aeroplanes?|airplanes?|airliners?)\b|हवाई जहाज/u],
 ['jetEngine',/\b(?:jet engines?|turbofans?)\b|जेट इंजन/u],['fourStroke',/\b(?:four|4) stroke\b|चार स्ट्रोक/u],
 ['solar',/\b(?:solar system|planetary orbits?)\b|सौर मंडल/u],['heart',/\b(?:human heart|heart anatomy|cardiac circulation)\b|मानव हृदय/u],
 ['motor',/\b(?:electric(?:al)? motor|dc motor)\b|विद्युत मोटर/u],['attention',/\b(?:self attention|multi head attention)\b/u]];
 const hits=new Set<LessonId>();const exact=lessonIdFor(t);if(exact)hits.add(exact);
 for(const [id,pattern] of rules)if(pattern.test(t))hits.add(id);
 if(/\btransformers?\b|ट्रांसफ[ॉो]र्मर/u.test(t)){
  const electrical=/\b(?:electri(?:c|cal)|voltage|current|windings?|coils?|turns ratio|induction|magnetic|step (?:up|down))\b|कुंडली|वोल्टेज/u.test(t);
  const machine=/\b(?:ai|language models?|llms?|attention|nlp|embeddings?|tokens?|deep learning|neural|gpt)\b|अटेंशन/u.test(t);
  if(electrical)hits.add('power');if(machine)hits.add('attention');
  if(!electrical&&!machine&&!exact)return {kind:'clarify',choices:['power','attention']};
 }
 return hits.size===1?{kind:'topic',id:[...hits][0],basis}:hits.size?{kind:'clarify',choices:[...hits]}:{kind:'none'};
}
export type LessonDetailKind='simpler'|'example'|'formula';
const supplement:Record<LessonId,{example:[string,string];formula:[string,string]}> = {
 airplane:{example:['Hold a model level and point out the wings versus the tail: wings provide most of its lift, while the horizontal tail helps trim pitch.','मॉडल में पंख और पूँछ की तुलना करें। ज़्यादातर लिफ्ट पंख देते हैं; क्षैतिज पूँछ पिच संतुलित करती है।'],formula:['In steady, level, unaccelerated flight: lift approximately equals weight, L ≈ mg.','सीधी, समतल और अत्वरित उड़ान में लिफ्ट लगभग भार के बराबर है: L ≈ mg।']},
 jetEngine:{example:['When the engine is parked, the fan disk is visible at the inlet. The turbine is farther downstream, after the combustion region.','बंद इंजन के प्रवेश पर पंखा दिखाई देता है; टरबाइन दहन भाग के बाद, अंदर की ओर है।'],formula:['Energy transfer per unit time is power: P = W / Δt. The turbine transfers power to rotating machinery through shafts.','प्रति समय ऊर्जा का स्थानांतरण शक्ति है: P = W / Δt। टरबाइन शाफ्ट के जरिए घूमते भागों को शक्ति देती है।']},
 power:{example:['With 20 primary turns, 10 secondary turns and 12 V AC input, an ideal transformer gives 6 V AC output.','20 प्राथमिक चक्कर, 10 द्वितीयक चक्कर और 12 V एसी पर आदर्श आउटपुट 6 V एसी है।'],formula:['Ideal AC transformer: Vs / Vp = Ns / Np; at equal power, Is / Ip = Np / Ns.','आदर्श एसी ट्रांसफार्मर में Vs / Vp = Ns / Np; समान शक्ति पर Is / Ip = Np / Ns।']},
 attention:{example:['For two equal query–key scores, softmax assigns 0.5 to each value. Different scores change this mix.','दो बराबर स्कोर पर सॉफ्टमैक्स दोनों को 0.5 भार देता है। स्कोर बदलने पर मिश्रण बदलता है।'],formula:['Attention(Q,K,V) = softmax(QKᵀ / √dₖ)V, applied row by row.','Attention(Q,K,V) = softmax(QKᵀ / √dₖ)V। सॉफ्टमैक्स हर पंक्ति पर लगता है।']},
 solar:{example:['Earth goes around the Sun in about one year; Jupiter takes almost twelve Earth years.','पृथ्वी लगभग एक वर्ष में सूर्य का चक्कर लगाती है; बृहस्पति को लगभग बारह पृथ्वी वर्ष लगते हैं।'],formula:['For objects orbiting the same dominant mass, Kepler’s third law gives T² ∝ a³; T is period and a is semimajor axis.','एक ही प्रमुख द्रव्यमान की परिक्रमा में T² ∝ a³। T आवर्तकाल और a अर्ध-दीर्घ अक्ष है।']},
 fourStroke:{example:['After one turn the piston returns to the top, but the cycle is only halfway through. Two turns restore both piston and valve phase.','एक चक्कर बाद पिस्टन ऊपर लौटता है लेकिन चक्र आधा ही होता है। दो चक्करों में पिस्टन और वाल्व दोनों की अवस्था दोहरती है।'],formula:['One ideal four-stroke cycle spans 720 crank degrees. Cam speed is one half of crank speed.','एक आदर्श चार स्ट्रोक चक्र में क्रैंक 720 डिग्री घूमता है। कैम की चाल क्रैंक की आधी है।']},
 heart:{example:['Trace one red blood cell: body → right heart → lungs → left heart → body. The colours show oxygen content, not literal blood colour.','एक लाल रक्त कोशिका का रास्ता देखें: शरीर → दायाँ हृदय → फेफड़े → बायाँ हृदय → शरीर। रंग ऑक्सीजन का संकेत है।'],formula:['Cardiac output = heart rate × stroke volume. For example, 70 beats/min × 70 mL/beat = 4.9 L/min. This is an illustrative calculation, not a personal measurement.','कार्डियक आउटपुट = हृदय गति × प्रति धड़कन आयतन। उदाहरण: 70 × 70 mL प्रति मिनट = 4.9 L प्रति मिनट। यह केवल उदाहरण है।']},
 motor:{example:['Reverse the coil current with the magnetic field unchanged and the force on each active wire segment reverses.','चुंबकीय क्षेत्र समान रखते हुए कुंडली की धारा उलटें तो प्रत्येक सक्रिय तार पर बल की दिशा उलटती है।'],formula:['For an ideal flat coil in a uniform field, torque magnitude is N I A B sin θ. θ is between the coil normal and the field.','एकसमान क्षेत्र में आदर्श समतल कुंडली का आघूर्ण N I A B sin θ है। θ कुंडली के अभिलंब और क्षेत्र के बीच है।']}
};
const simpleSteps:Record<LessonId,[string,string][]> = {
 airplane:[['The wings lift the plane.','पंख विमान को ऊपर उठाते हैं।'],['The fans push air backward.','पंखे हवा पीछे धकेलते हैं।'],['The tail steadies the plane.','पूँछ विमान को स्थिर रखती है।']],
 jetEngine:[['The large fan moves air.','बड़ा पंखा हवा चलाता है।'],['The core compresses and heats part of the air.','कोर कुछ हवा को दबाता और गरम करता है।'],['The turbine spins the machinery.','टरबाइन घूमते भाग चलाती है।']],
 power:[['Changing current makes changing magnetic flux.','बदलती धारा बदलता चुंबकीय फ्लक्स बनाती है।'],['The core links the coils without joining their wires.','कोर दोनों कुंडलियों को तार जोड़े बिना जोड़ता है।'],['More secondary turns give a larger ideal output voltage.','द्वितीयक में अधिक चक्कर का अर्थ अधिक आदर्श आउटपुट वोल्टेज है।']],
 attention:[['Each word piece gets a number vector.','हर टोकन को संख्याओं का एक वेक्टर मिलता है।'],['Each token looks at other tokens with different weights.','हर टोकन दूसरे टोकन पर अलग भार से ध्यान देता है।'],['The model combines these weighted messages.','मॉडल इन भारित संदेशों को मिलाता है।']],
 solar:[['Four rocky planets orbit near the Sun.','चार चट्टानी ग्रह सूर्य के पास हैं।'],['Four giant planets orbit farther out.','चार विशाल ग्रह बाहर की ओर हैं।'],['A planet spins and also orbits.','ग्रह स्वयं घूमता है और परिक्रमा भी करता है।']],
 fourStroke:[['Intake: fill the cylinder.','प्रवेश: सिलिंडर भरता है।'],['Compression: squeeze the mixture.','संपीड़न: मिश्रण दबता है।'],['Power: expanding gas pushes the piston.','पावर: फैलती गैस पिस्टन धकेलती है।'],['Exhaust: push the burnt gas out.','निकास: जली गैस बाहर जाती है।']],
 heart:[['Blood from the body enters the right heart.','शरीर का रक्त दाएँ हृदय में आता है।'],['The right heart sends it to the lungs.','दायाँ हृदय इसे फेफड़ों तक भेजता है।'],['Blood from the lungs returns to the left heart.','फेफड़ों से रक्त बाएँ हृदय में लौटता है।'],['The left heart pumps it to the body.','बायाँ हृदय इसे शरीर में भेजता है।']],
 motor:[['The magnets make a magnetic field.','चुम्बक चुंबकीय क्षेत्र बनाते हैं।'],['Current in the coil makes it turn in the field.','कुंडली में धारा होने पर क्षेत्र उसे घुमाता है।'],['The commutator switches the connections as it turns.','घूमते समय कम्यूटेटर संपर्क बदलता है।']]
};
export function lessonDetail(subject:string,step:number,language:LessonLanguage='en',kind:LessonDetailKind='simpler'){
 const id=lessonIdFor(subject);if(!id||!Number.isInteger(step)||step<0||step>=simpleSteps[id].length||!['en','hi'].includes(language)||!['simpler','example','formula'].includes(kind))return null;
 return (kind==='simpler'?simpleSteps[id][step]:supplement[id][kind])[language==='hi'?1:0];
}

/** Stored in public semantic names, surviving save/export/reopen without private metadata. */
export function transformerLessonOptions(scene:UniversalScene):Pick<LessonOptions,'primaryTurns'|'secondaryTurns'|'inputVoltage'>|null{
 if(scene.id!=='power')return null;
 function numberFrom(id:string,re:RegExp){const n=scene.nodes.find(n=>n.id===id);const m=n&&re.exec(n.name);return m?Number(m[1]):NaN;}
 const primaryTurns=numberFrom('primaryCoil',/^primary winding \((\d+) turns\)$/);
 const secondaryTurns=numberFrom('secondaryCoil',/^secondary winding \((\d+) turns\)$/);
 const inputVoltage=numberFrom('primaryWaveAxis',/^Primary AC voltage (\d+(?:\.\d+)?) V RMS$/);
 try{idealTransformer(primaryTurns,secondaryTurns,inputVoltage);return {primaryTurns,secondaryTurns,inputVoltage};}catch{return null;}
}
/** Translate only text known to our original lessons; never replace a user's new caption.
 * Infers the caption's level from the actual step rather than assuming "college".
 * In React, memoize on (scene, step, language); does not mutate or read outside the scene. */
export function localizedLessonCaption(scene:UniversalScene,step:number,language:LessonLanguage):string|undefined{
 const caption=scene.steps?.[step]?.caption;if(!caption||!Number.isInteger(step)||step<0)return;
 const relief=reliefTranslation(scene,step,language==='hi');if(relief)return relief;
 const arranged=arrangementTranslation(scene,step,language==='hi');if(arranged)return arranged;
 const isHi=/[\u0900-\u097F]/u.test(caption);if(isHi===(language==='hi'))return caption;
 const from:LessonLanguage=isHi?'hi':'en',id=lessonIdFor(scene.id);
 const options=transformerLessonOptions(scene)??{};
 if(!id){
  const a=getScienceLesson(scene.id,from)?.steps?.[step],b=getScienceLesson(scene.id,language)?.steps?.[step];
  return a?.caption===caption?b?.caption??caption:caption;
 }
 for(const level of ['college','beginner','school','advanced','engineering'] as const){
  const a=getUniversalLesson(id,{...options,language:from,level});
  if(a?.steps?.[step]?.caption===caption)return getUniversalLesson(id,{...options,language,level})?.steps?.[step]?.caption??caption;
 }
 return caption;
}
export type LessonTune={kind:'unknown'|'clarify';message:string}|{kind:'edited';scene:UniversalScene;message:string};
/** Parameter edits only affect the original parametric fields; do not resurrect removed components. */
export function tuneUniversalLesson(scene:UniversalScene,text:string,language:LessonLanguage='en'):LessonTune{
 const no:LessonTune={kind:'unknown',message:''},bad=(message:string):LessonTune=>({kind:'clarify',message});
 if(typeof text!=='string'||text.length>120)return no;
 if(/[-−]\s*\d/.test(text))return /(?:turns?|voltage)/i.test(text)?bad('Negative turns and voltages are outside this lesson.'):no;
 const str=normalized(text).replace(/[०-९]/g,d=>String(d.charCodeAt(0)-0x0966))
  .replace(/^प्राथमिक (?:चक्कर|फेरे) /u,'primary turns ').replace(/^द्वितीयक (?:चक्कर|फेरे) /u,'secondary turns ')
  .replace(/^इनपुट वोल्टेज /u,'input voltage ').replace(/ वोल्ट(?: करो| करें)?$/u,' volts').replace(/ (?:करो|करें)$/u,' karo');
 const level=/^(?:explain at|set (?:lesson )?level (?:to )?|teach (?:at )?)\s*(beginner|school|college|advanced|engineering)(?: level)?$/.exec(str);
 if(level){
  const id=lessonIdFor(scene.id);if(!id)return bad('Levels are available for the eight built-in showcase lessons.');
  const options=transformerLessonOptions(scene)??{};
  const template=getUniversalLesson(id,{...options,level:level[1] as LessonLevel,language});
  if(!template?.steps)return bad('No lesson available.');
  const members=new Set(scene.nodes.map(n=>n.id));
  const steps=template.steps.map(s=>({...s,targets:s.targets.filter(n=>members.has(n))}));
  if(steps.some(s=>!s.targets.length))return bad('A component needed by this lesson is absent; your edits are unchanged.');
  return {kind:'edited',scene:validateScene({...scene,steps}),message:'Lesson level: '+level[1]+'.'};
 }
 const turns=/^(?:set |change )?(primary|secondary)(?: winding)? turns (?:to )?(\d{1,3})(?: karo)?$/.exec(str);
 const volts=/^(?:set |change )?(?:input|primary) voltage (?:to )?(\d{1,3}(?:\.\d{1,2})?)(?: v| volts?)?(?: karo)?$/.exec(str);
 if(!turns&&!volts)return no;
 const original=transformerLessonOptions(scene);
 if(!original)return bad('Open the original electrical transformer to adjust its turns or input voltage.');
 const updated={...original,...(turns?turns[1]==='primary'?{primaryTurns:+turns[2]}:{secondaryTurns:+turns[2]}:{inputVoltage:+volts![1]})};
 try{
  const before=getUniversalLesson('power',{...original,language})!,after=getUniversalLesson('power',{...updated,language})!;
  const b=new Map(before.nodes.map(n=>[n.id,n])),a=new Map(after.nodes.map(n=>[n.id,n])),actual=new Map(scene.nodes.map(n=>[n.id,n]));
  const reserved=(id:string)=>/^(?:primaryWave|secondaryWave)(?:Axis|[0-9]+)$/.test(id)||id==='fluxSign'||id==='primaryCoil'||id==='secondaryCoil';
  for(const [id,old] of b){
   if(!reserved(id))continue;const cur=actual.get(id);
   if(!cur||cur.shape!==old.shape||cur.name!==old.name||cur.parentId!==old.parentId||(cur.turns!==undefined&&cur.turns!==old.turns)||
    JSON.stringify([cur.position,cur.rotation,cur.scale])!==JSON.stringify([old.position,old.rotation,old.scale]))
    return bad('A graph or winding was re-shaped. Its geometry was not overwritten.');
  }
  const nodes:UniversalNode[]=scene.nodes.flatMap(n=>{
   if(!reserved(n.id))return [n];const next=a.get(n.id);if(!next)return [];
   if(!b.has(n.id))throw Error('reserved');
   return [{...n,...(next.turns!==undefined?{turns:next.turns}:{}),name:next.name,position:next.position,rotation:next.rotation,scale:next.scale}];
  });
  for(const [id,v] of a)if(reserved(id)&&!b.has(id))nodes.push(v);
  const targetIds=new Set(nodes.map(n=>n.id));
  const numericCaptions=['en','hi'].map(l=>getUniversalLesson('power',{...original,language:l as LessonLanguage})!.steps![2].caption);
  const steps=(scene.steps??[]).map((s,i)=>({caption:i===2&&numericCaptions.includes(s.caption)?after.steps![2].caption:s.caption,targets:s.targets.filter(id=>targetIds.has(id))}));
  const t=idealTransformer(updated.primaryTurns!,updated.secondaryTurns!,updated.inputVoltage!);
  return {kind:'edited',scene:validateScene({...scene,nodes,steps}),message:`Ideal output: ${t.outputVoltage} V AC (${t.mode}).`};
 }catch{return bad('Use 1–200 whole turns and 0–240 V AC. Nothing changed.');}
}
