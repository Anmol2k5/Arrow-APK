// Intrinsic mathematical volume of ONE validated editable component, not the volume
// or capacity of an assembly. Curved authored profiles are ideal solids; Android
// tessellates them by LOD. A model unit is deliberately not metres or centimetres.
import {resolveSceneTargets} from './universalEdits.ts';
import type {UniversalNode,UniversalScene} from './universalScene.ts';
const fmt=(n:number)=>Number(n.toPrecision(5)).toString();
type Solid={volume:number;en:string;hi:string};
export function solidMeasure(n:UniversalNode):Solid|null{
 const [x,y,z]=n.scale;
 if(![x,y,z].every(v=>Number.isFinite(v)&&v>0))return null;
 const xyz=x*y*z,coeff={box:1,cutBox:.75,cylinder:Math.PI/4,cutCylinder:3*Math.PI/16,
   cone:Math.PI/12,sphere:Math.PI/6,cutSphere:Math.PI/8,pyramid:1/3,gable:.5} as const;
 const formula:Record<keyof typeof coeff,[string,string]>={
   box:['width × height × depth','चौड़ाई × ऊँचाई × गहराई'],
   cutBox:['three quarters of the full box','पूरे घनाभ का तीन चौथाई'],
   cylinder:['elliptical base area × height','दीर्घवृत्ताकार आधार का क्षेत्रफल × ऊँचाई'],
   cutCylinder:['three quarters of the full cylinder','पूरे बेलन का तीन चौथाई'],
   cone:['elliptical base area × height / 3','दीर्घवृत्ताकार आधार का क्षेत्रफल × ऊँचाई / 3'],
   sphere:['4π/3 times the three semi-axes','तीनों अर्ध-अक्षों का गुणनफल × 4π/3'],
   cutSphere:['three quarters of the full ellipsoid','पूरे दीर्घवृत्ताभ का तीन चौथाई'],
   pyramid:['base area × height / 3','आधार का क्षेत्रफल × ऊँचाई / 3'],
   gable:['triangular profile area × depth','त्रिकोणीय क्षेत्रफल × गहराई']};
 if(Object.hasOwn(coeff,n.shape)){const k=n.shape as keyof typeof coeff;return {volume:xyz*coeff[k],en:formula[k][0],hi:formula[k][1]};}
 if(n.shape==='extrusion'&&n.profile&&n.profile.length>=3){const a=n.profile;
   let twice=0;for(let i=0;i<a.length;i++){const p=a[i],q=a[(i+1)%a.length];twice+=p[0]*q[1]-p[1]*q[0];}
   // UniversalGeometry.Builder normalizes each primitive to its own unit bounding
   // box before the scene node's scale. A profile need not span [-.5,.5].
   const xs=a.map(p=>p[0]),ys=a.map(p=>p[1]),footprint=(Math.max(...xs)-Math.min(...xs))*(Math.max(...ys)-Math.min(...ys));
   if(!(footprint>0))return null;
   return {volume:Math.abs(twice)*.5*xyz/footprint,en:'the area of its drawn polygon × extrusion depth',hi:'खींचे हुए बहुभुज का क्षेत्रफल × उभार की गहराई'};
 }
 if(n.shape==='lathe'&&n.profile&&n.profile.length>=2){
   let sum=0;for(let i=1;i<n.profile.length;i++){const [r,h]=n.profile[i-1],[s,k]=n.profile[i];sum+=Math.PI*(k-h)*(r*r+r*s+s*s)/3;}
   const extentY=n.profile.at(-1)![1]-n.profile[0][1],diameter=2*Math.max(...n.profile.map(p=>p[0]));
   if(!(extentY>0&&diameter>0))return null;
   return {volume:xyz*sum/(extentY*diameter*diameter),en:'the sum of the turned profile’s frustum volumes',hi:'घुमाई हुई रूपरेखा के शंकु-खंडों के आयतनों का योग'};
 }
 return null;
}
export function solidQuestion(scene:UniversalScene,q:string,selected:string|undefined,hi:boolean,step:number){
 const named=/^(?:what is|what's|show|calculate) (?:the )?volume of (.{1,80})$/u.exec(q);
 const how=/^(?:what is its volume|what's its volume|what is the volume|measure its volume|iska volume kitna hai|इसका आयतन कितना है)$/u.test(q);
 const twice=/^(?:what if i double (?:its|the) (depth|dimensions)|what if i double all (?:three )?dimensions|sab dimensions double karu to|सभी आयाम दोगुने हों तो क्या होगा|गहराई दोगुनी हो तो क्या होगा)$/u.exec(q);
 const quiz=/^(?:quiz me (?:about|on) its volume|ask about its volume|आयतन का सवाल पूछो)$/u.test(q);
 const guess=/^(?:my volume answer is|mera volume answer|आयतन का मेरा उत्तर) (\d+(?:\.\d+)?)(?: cubic (?:model )?units| घन इकाइयाँ)?$/u.exec(q.replace(/[०-९]/gu,c=>String(c.charCodeAt(0)-0x966)));
 if(!named&&!how&&!twice&&!quiz&&!guess)return null;
 const r=named?resolveSceneTargets(scene,named[1],selected):{ids:selected?[selected]:scene.nodes.length===1?[scene.nodes[0].id]:[],ambiguous:false};
 const n=r.ids.length===1&&!r.ambiguous?scene.nodes.find(x=>x.id===r.ids[0]):undefined;
 if(!n)return {step,targets:[],caption:hi?'एक स्पष्ट हिस्सा चुनें। पूरी असेंबली का आयतन जोड़ने से एक-दूसरे के भीतर आए हिस्से दो बार गिने जा सकते हैं।':'Choose one distinct component. Adding an assembly’s volumes can count overlapping parts twice.'};
 const result=solidMeasure(n);
 if(!result)return {step,targets:[n.id],caption:hi?'इस हिस्से की रूपरेखा के लिए अभी सत्यापित आयतन सूत्र नहीं है। बाहरी आकार से अनुमान नहीं लगाया गया।':'There is no verified volume formula for this component shape. Its bounding box is not a volume measurement.'};
 const v=fmt(result.volume);
 const extra=()=>{
  if(n.shape==='extrusion')return hi?` खींचे हुए आधार का क्षेत्रफल ${fmt(result.volume/n.scale[2])} वर्ग इकाइयाँ है।`:` Its drawn base area is ${fmt(result.volume/n.scale[2])} square units.`;
  if(n.shape==='lathe'&&n.profile){const diameter=2*Math.max(...n.profile.map(p=>p[0])),bottom=n.profile[0][1],height=n.profile.at(-1)![1]-bottom;
    const pairs=n.profile.map(([r,y])=>`(${fmt(r/diameter)},${fmt((y-bottom)/height)})`).join(', ');
    return hi?` सामान्यीकृत (त्रिज्या, ऊँचाई): ${pairs}। आयामों का गुणनफल लागू करें।`:` Normalized (radius,height) pairs: ${pairs}. Multiply the normalized volume by all three dimensions.`;}
  return '';
 };
 if(quiz)return {step,targets:[n.id],caption:hi?`${n.name} के मॉडल आयाम ${n.scale.map(fmt).join(' × ')} हैं।${extra()} ${result.hi} का प्रयोग करें। लगभग कितना आयतन है? कहें: आयतन का मेरा उत्तर, फिर संख्या।`:
    `${n.name} has local dimensions ${n.scale.map(fmt).join(' × ')}.${extra()} Use ${result.en}. Estimate its volume; say “my volume answer is” and the number.`};
 if(guess){const num=Number(guess[1]),correct=Number.isFinite(num)&&Math.abs(num-result.volume)<=Math.max(Number.EPSILON,result.volume*.02);
   return {step,targets:[n.id],caption:hi?`${correct?'सही।':'फिर देखें।'} ${n.name}: ${result.hi}। मॉडल के लिए लगभग ${v} घन इकाइयाँ।`:`${correct?'Correct.':'Try the shape formula rather than the whole bounding box.'} ${n.name}: use ${result.en}, giving about ${v} cubic model units.`};
 }
 if(twice){const all=twice[1]!=='depth'&&!q.includes('गहराई'),k=all?8:2;
   return {step,targets:[n.id],caption:hi?`${n.name}: ${all?'तीनों आयाम':'केवल गहराई'} दोगुने करने पर आयतन ${k} गुना होगा: ${v} से ${fmt(result.volume*k)} घन मॉडल इकाइयाँ। यह काल्पनिक तुलना है; मॉडल नहीं बदला।`:
    `${n.name}: doubling ${all?'all three dimensions':'only depth'} multiplies volume by ${k}: about ${v} → ${fmt(result.volume*k)} cubic model units. This is a comparison; the model has not changed.`};
 }
 return {step,targets:[n.id],caption:hi?`${n.name}: ${result.hi}। आदर्श आयतन लगभग ${v} घन मॉडल इकाइयाँ है। यह असली वस्तु की माप नहीं है।`:
   `${n.name}: use ${result.en}. Its ideal volume is about ${v} cubic model units, not a measurement of a physical object.`};
}
