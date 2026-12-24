// Small reusable scientific-visualization grammar: line segments, vectors, bounded curves,
// analytic rays and small-angle pendulum. No formula evaluation from user/model text.
import {labLessonIds,labEntries,buildLabLesson,isLabLesson} from './universalTeachingLab.ts';
import {validateScene,type UniversalScene,type UniversalNode,type UniversalShape,type Vec3} from './universalScene.ts';
type SceneId='parabola'|'wave'|'pendulum'|'refraction'|'vectors'|'lattice'|'molecule'|'surface'|typeof labLessonIds[number];
export const scienceLessonIds=['parabola','wave','pendulum','refraction','vectors','lattice','molecule','surface',...labLessonIds] as const;
type Entry={aliases:string[];title:[string,string]};
const entries:Record<SceneId,Entry>={
 ...labEntries,
 parabola:{aliases:['parabola','parabola tangent','quadratic function','derivative','tangent line','परवलय'],title:['Parabola and tangent','परवलय और स्पर्शरेखा']},
 wave:{aliases:['wave','sine wave','wave propagation','तरंग'],title:['A travelling sine wave','गतिमान साइन तरंग']},
 pendulum:{aliases:['pendulum','simple pendulum','small angle pendulum','लोलक'],title:['A simple pendulum','सरल लोलक']},
 refraction:{aliases:['refraction','snell law','refraction of light','अपवर्तन'],title:['Light across an interface','प्रकाश का अपवर्तन']},
 vectors:{aliases:['vectors','vector addition','vector sum','सदिश योग'],title:['Head-to-tail vector addition','सदिशों का योग']},
 lattice:{aliases:['lattice','crystal lattice','cubic lattice','crystal structure','क्रिस्टल जालक'],title:['A simple cubic lattice','सरल घनीय जालक']},
 molecule:{aliases:['molecule','molecular geometry','methane molecule','methane','मीथेन'],title:['Tetrahedral methane','मीथेन की चतुष्फलकीय संरचना']},
 surface:{aliases:['surface','surface plot','saddle surface','hyperbolic paraboloid','तल का ग्राफ'],title:['Saddle surface','काठी के आकार का पृष्ठ']},
};
const zero=():Vec3=>[0,0,0];
type Opt={spin?:Vec3;turns?:number;position?:Vec3;scale?:Vec3;rotation?:Vec3;parentId?:string;opacity?:number};
export class Diagram{
 nodes:UniversalNode[]=[];steps:{caption:string;targets:string[]}[]=[];id:SceneId;hi:boolean;
 constructor(id:SceneId,hi:boolean){this.id=id;this.hi=hi;}
 n(id:string,name:string,shape:UniversalShape,color:string,opt:Opt={}){
  this.nodes.push({id,name,shape,color,visible:true,opacity:1,position:zero(),rotation:zero(),scale:[1,1,1],...opt});return id;
 }
 segment(id:string,name:string,a:Vec3,b:Vec3,c:string,w=.1){
  const {length,rotation}=segmentPose(a,b);
  this.n(id,name,'cylinder',c,{position:midpoint(a,b),scale:[w,length,w],rotation});return id;
 }
 arrow(id:string,name:string,a:Vec3,b:Vec3,c:string){
  const {rotation,length}=segmentPose(a,b);
  const neck=b.map((v,i)=>v-(v-a[i])*Math.min(.19,.4/length)) as Vec3;
  this.segment(id,name,a,neck,c,.12);
  this.n(id+'Head',name+' tip','cone',c,{position:midpoint(neck,b),scale:[.31,Math.hypot(...b.map((v,i)=>v-neck[i])),.31],rotation});return id;
 }
 axes(x=4,y=4,z=0){
  this.arrow('xAxis','X axis',[-x,0,0],[x,0,0],'#BD6161');
  this.arrow('yAxis','Y axis',[0,-.5*y,0],[0,y,0],'#6BAF77');
  if(z)this.arrow('zAxis','Z axis',[0,0,-z],[0,0,z],'#588EC2');
 }
 path(prefix:string,name:string,pts:Vec3[],color:string,width=.10){
  for(let i=1;i<pts.length;i++)this.segment(prefix+i,name+' segment '+i,pts[i-1],pts[i],color,width);
 }
 step(en:string,hi:string,targets:string[]){this.steps.push({caption:this.hi?hi:en,targets});}
 finish(){return validateScene({version:1,id:this.id,title:entries[this.id].title[this.hi?1:0],nodes:this.nodes,steps:this.steps},96);}
}
function midpoint(a:Vec3,b:Vec3):Vec3{return [(a[0]+b[0])*.5,(a[1]+b[1])*.5,(a[2]+b[2])*.5];}
export function segmentPose(a:Vec3,b:Vec3){
 const d=b.map((v,i)=>v-a[i]);const length=Math.hypot(...d);
 if(!a.every(Number.isFinite)||!b.every(Number.isFinite)||!Number.isFinite(length)||length<.001||length>1000)throw RangeError('Bounded, noncoincident endpoints required.');
 const rotation:Vec3=[Math.asin(Math.max(-1,Math.min(1,d[2]/length)))*180/Math.PI,0,Math.atan2(-d[0],d[1])*180/Math.PI];
 return {length,rotation};
}
export function sampleCurve(count:number,point:(t:number)=>Vec3):Vec3[]{
 if(!Number.isInteger(count)||count<1||count>64)throw RangeError('Curve exceeds local segment budget.');
 return Array.from({length:count+1},(_,i)=>{
  const p=point(i/count);if(!Array.isArray(p)||p.length!==3||p.some(v=>!Number.isFinite(v)||Math.abs(v)>100))throw RangeError('Invalid sample.');
  return [...p] as Vec3;
 });
}
export function refractionAngle(n1:number,n2:number,angleDeg:number){
 if(![n1,n2,angleDeg].every(Number.isFinite)||n1<1||n2<1||n1>5||n2>5||angleDeg<0||angleDeg>=90)throw RangeError('Invalid optical input.');
 const sine=n1/n2*Math.sin(angleDeg*Math.PI/180);return sine>1?null:Math.asin(sine)*180/Math.PI;
}
export function getScienceLesson(subject:string,language:'en'|'hi'='en'):UniversalScene|null{
 if(typeof subject!=='string'||subject.length>150)return null;
 const s=subject.normalize('NFKC').toLowerCase().replace(/[.!?।]+$/u,'').trim().replace(/^(?:make|show|draw|create|explain) (?:me )?(?:(?:a|an|the) )?(?:3d )?/,'').replace(/[-‐‑–—]/gu,' ').replace(/^(?:ek |एक )?(?:3d )/u,'').replace(/ (?:in 3d|banao|dikhao|samjhao|बनाओ|दिखाओ|समझाओ)$/u,'').trim();
 const id=scienceLessonIds.find(k=>k.toLowerCase()===s||entries[k].aliases.includes(s));if(!id)return null;
 const d=new Diagram(id,language==='hi'),blue='#5DBAE9',gold='#F8BB53',red='#C95A61',mint='#63CEAE';
 if(isLabLesson(id)){buildLabLesson(d,id);return d.finish();}
 switch(id){
  case 'parabola': {
   d.axes(3.7,4);
   d.path('curve','y = x² / 2',sampleCurve(30,t=>{const x=-2.75+5.5*t;return [x,x*x/2,0];}),blue);
   d.n('point','Tangent point at (1, 0.5)','sphere',gold,{position:[1,.5,.03],scale:[.22,.22,.22]});
   d.segment('tangent','Tangent y = x − 0.5',[-.8,-1.3,.04],[3,2.5,.04],gold);
   d.step('The blue curve is y = x² / 2. At x = 1 its height is 0.5.','नीला वक्र y = x² / 2 है। x = 1 पर ऊँचाई 0.5 है।',['curve16','point']);
   d.step('Its derivative is x. The tangent at x = 1 has slope 1 and equation y = x − 0.5.','इसका अवकलज x है। x = 1 पर ढाल 1 है और स्पर्शरेखा y = x − 0.5 है।',['point','tangent']);break;
  }
  case 'wave': {
   d.axes(4.6,2.1);const pts=sampleCurve(36,t=>[-4+8*t,Math.sin(2*Math.PI*t*2),0]);
   d.path('wave','Wave snapshot',pts,blue);
   d.n('phaseMarker','Travelling crest marker','sphere',gold,{position:[-3,1,0],scale:[.24,.24,.24]});
   d.arrow('wavelength','One wavelength',[-3,1.41,0],[1,1.41,0],mint);
   d.step('At time zero, y = sin(πx / 2). Peaks at x = −3 and x = 1 are four units apart, one wavelength.','समय शून्य पर y = sin(πx / 2) है। x = −3 और x = 1 पर शिखरों की दूरी चार इकाई, एक तरंगदैर्ध्य है।',['wavelength','wave5','wave23']);
   d.step('For y = sin(kx − ωt), a crest moves right. The gold marker shows phase travel against the frozen blue snapshot, not a material particle travelling with the wave.','y = sin(kx − ωt) में शिखर दाईं ओर बढ़ता है। सुनहरा बिंदु स्थिर नीले चित्र पर कला की गति दिखाता है, पदार्थ कण की नहीं।',['phaseMarker','xAxis']);break;
  }
  case 'pendulum':{
   d.n('support','Fixed support','box','#8190A1',{position:[0,2.7,0],scale:[2.0,.32,.42]});
   d.n('pivot','Hinge','cylinder',gold,{position:[0,2.55,0],scale:[.23,.23,.23]});
   d.n('pendulumSwing','Pendulum pivot carrier','sphere',gold,{position:[0,2.55,0],rotation:[0,0,12],scale:[.13,.13,.13]});
   d.n('string','Light string','cylinder','#D9E8EE',{position:[0,-1.5,0],scale:[.075,3,.075],parentId:'pendulumSwing'});
   d.n('bob','Bob','sphere',blue,{position:[0,-3,0],scale:[.68,.68,.68],parentId:'pendulumSwing'});
   d.step('This is an ideal one-metre pendulum starting twelve degrees from vertical. Gravity provides a restoring component along the arc.','यह एक मीटर का आदर्श लोलक है, जो ऊर्ध्वाधर से बारह डिग्री पर शुरू होता है। गुरुत्व का एक घटक इसे वापस खींचता है।',['pivot','string','bob']);
   d.step('At small angles, T ≈ 2π√(L/g). For L = 1 m and g = 9.81 m/s², T ≈ 2.01 s. The model neglects drag and assumes a rigid-length string.','छोटे कोण पर T ≈ 2π√(L/g)। L = 1 m और g = 9.81 m/s² पर T ≈ 2.01 s। मॉडल में वायु प्रतिरोध नहीं है।',['pendulumSwing','bob']);break;
  }
  case 'refraction':{
   const a=Math.PI/4,b=refractionAngle(1,1.5,45)!*Math.PI/180;
   d.n('glass','Glass region','box',blue,{position:[0,-1.7,-.3],scale:[7,3.4,.24],opacity:.22});
   d.segment('normal','Normal to surface',[0,-3,0],[0,3,0],mint,.04);
   d.arrow('incoming','Incident ray',[-3*Math.sin(a),3*Math.cos(a),.12],[0,0,.12],gold);
   d.arrow('outgoing','Transmitted ray',[0,0,.12],[3*Math.sin(b),-3*Math.cos(b),.12],red);
   d.step('The green line is the normal, perpendicular to the glass surface. Incident and refracted angles are measured from this line, not from the surface.','हरा अभिलंब काँच की सतह पर लंब है। आपतन और अपवर्तन कोण इसी रेखा से मापे जाते हैं, सतह से नहीं।',['incoming','normal','glass']);
   d.step('For air (n = 1.00) to glass (n = 1.50), Snell’s law n₁ sin θ₁ = n₂ sin θ₂ turns 45° into about 28.1°, toward the normal.','हवा (n = 1.00) से काँच (n = 1.50) में स्नेल के नियम से 45° का आपतन कोण लगभग 28.1° हो जाता है, अभिलंब की ओर।',['outgoing','normal']);break;
  }
  case 'vectors':{
   d.axes(4,4,3);const origin:Vec3=[0,0,0],a:Vec3=[2,1,-1],b:Vec3=[-1,2,2],r=a.map((v,i)=>v+b[i]) as Vec3;
   d.arrow('a','Vector A',origin,a,gold);d.arrow('b','Vector B from tip of A',a,r,mint);d.arrow('sum','Vector A + B',origin,r,blue);
   d.step('Start with A = (2, 1, −1). Place the tail of B = (−1, 2, 2) at the tip of A. Translation does not change B’s components.','A = (2, 1, −1) लें। B = (−1, 2, 2) का प्रारंभ A के सिरे पर रखें। खिसकाने से B के घटक नहीं बदलते।',['a','b']);
   d.step('Adding coordinates gives A + B = (1, 3, 1), the blue arrow from the origin to the final tip.','घटकों के योग से A + B = (1, 3, 1) मिलता है। नीला तीर मूल बिंदु से अंतिम सिरे तक है।',['sum','sumHead']);break;
  }
  case 'lattice':{
   const atom=(x:number,y:number,z:number):Vec3=>[2*x,2*y,2*z];
   for(let i=0;i<3;i++)for(let j=0;j<3;j++)for(let k=0;k<3;k++){
    const p=atom(i-1,j-1,k-1),name='a'+i+j+k;
    d.n(name,'Lattice point '+i+','+j+','+k,'sphere',i===1&&j===1&&k===1?gold:blue,{position:p,scale:[.42,.42,.42]});
    for(let axis=0;axis<3;axis++)if([i,j,k][axis]<2){const q=[...p] as Vec3;q[axis]+=2;d.segment(name+'link'+axis,'Nearest-neighbour guide',p,q,'#7191A8',.055);}
   }
   d.step('This is a simple cubic lattice: a repeating three-dimensional grid. Lines indicate nearest-neighbour directions, not chemical bonds of a particular material.','यह सरल घनीय जालक है: तीन दिशाओं में दोहराता ग्रिड। रेखाएँ निकटतम पड़ोसियों की दिशा दिखाती हैं, किसी खास पदार्थ के रासायनिक बंध नहीं।',['a111','a111link0','a111link1','a111link2']);
   d.step('An interior lattice point has six nearest neighbours: one in each positive and negative axial direction.','भीतरी बिंदु के छह निकटतम पड़ोसी हैं: हर अक्ष की धन और ऋण दिशा में एक।',['a111','a011','a211','a101','a121','a110','a112']);break;
  }
  case 'molecule':{
   d.n('carbon','Carbon atom','sphere','#515A71',{scale:[1.15,1.15,1.15]});
   const vertices:Vec3[]=[[1,1,1],[1,-1,-1],[-1,1,-1],[-1,-1,1]];
   vertices.forEach((p,i)=>{const v=p.map(x=>x*1.25) as Vec3;d.segment('bond'+i,'C–H bond '+(i+1),[0,0,0],v,blue,.15);d.n('hydrogen'+i,'Hydrogen '+(i+1),'sphere','#E7EFF9',{position:v,scale:[.71,.71,.71]});});
   d.step('A carbon atom sits in the centre; four hydrogen atoms point toward the four corners of a tetrahedron.','बीच में कार्बन है। चार हाइड्रोजन एक चतुष्फलक के चार कोनों की दिशा में हैं।',['carbon','hydrogen0','hydrogen1','hydrogen2','hydrogen3']);
   d.step('The ideal H–C–H bond angle is arccos(−1/3), about 109.5°. Sphere sizes and bond widths are illustrative.','आदर्श H–C–H कोण arccos(−1/3), लगभग 109.5° है। गोलों के आकार और बंधों की मोटाई सांकेतिक हैं।',['bond0','bond1','carbon']);break;
  }
  case 'surface':{
   d.axes(3,2.7,3);
   // 2 families of parabolic cross-sections. 7×7 samples -> 84 line
   // segments, + 6 axis parts = 90 nodes on low tier.
   for(let i=0;i<7;i++){const a=i*2/3-2;
    for(let k=0;k<2;k++)d.path('grid'+i+'d'+k,'Surface grid',sampleCurve(6,t=>{const b=-2+4*t,x=k?b:a,z=k?a:b;return [x,(x*x-z*z)/3,z];}),k?blue:mint,.058);
   }
   d.step('Plot y = (x² − z²)/3. Holding z at zero makes an upward-opening parabola, while x = 0 makes a downward-opening parabola.','y = (x² − z²)/3 का ग्राफ देखें। z = 0 पर ऊपर खुलता परवलय और x = 0 पर नीचे खुलता परवलय मिलता है।',['grid3d03','grid3d13','yAxis']);
   d.step('The origin has a horizontal tangent plane, but it is neither a local maximum nor a minimum: nearby values have both signs.','मूल बिंदु पर स्पर्श तल क्षैतिज है, फिर भी यह स्थानीय अधिकतम या न्यूनतम नहीं है क्योंकि पास में दोनों चिह्नों के मान मिलते हैं।',['xAxis','zAxis','grid3d04','grid3d14']);break;
  }
 }
 return d.finish();
}
