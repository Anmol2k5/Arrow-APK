import {validateScene,type UniversalNode,type UniversalScene,type Vec3} from './universalScene.ts';

/** Closed, offline spatial grammar. A learner can compose arbitrary inventories of
 * supported teaching solids; unknown noun/modifier, excessive count or trailing
 * instructions reject the entire composition instead of silently dropping them. */
const solids={cube:'box',block:'box',sphere:'sphere',ball:'sphere',cylinder:'cylinder',cone:'cone',pyramid:'pyramid',ring:'torus'} as const;
const pigments={red:'#D74D4D',blue:'#497EC8',green:'#489A75',yellow:'#E6B54A',orange:'#DC8946',purple:'#9666C5',white:'#DDE4EC',silver:'#9CABBC'} as const;
const sizes={small:.8,medium:1.2,large:1.8} as const;
const number:Record<string,number>={a:1,an:1,one:1,two:2,three:3,four:4,five:5,six:6};
type Layout='stack'|'row'|'ring';
function caption(layout:Layout,step:number,n:number,hi:boolean){
 if(step===0)return hi?`इस रचना में ${n} अलग चुनने योग्य ठोस हैं।`:`This arrangement contains ${n} individually selectable solids.`;
 if(step!==1)return;
 return (hi?{stack:'नीचे से ऊपर चलें। हर ठोस की ऊँचाई अगले ठोस के केंद्र की जगह तय करती है। यह ज्यामितीय रचना है, संतुलन का अनुकरण नहीं।',row:'बाएँ से दाएँ चलें। आकार बदलने पर भी पड़ोसी ठोसों के बीच एक समान खाली अंतर रखा गया है।',ring:'हर केंद्र वृत्त पर बराबर कोण से रखा है। इसकी त्रिज्या सबसे बड़े ठोस के लिए पर्याप्त खाली जगह रखती है।'}:{stack:'Read from bottom to top. Each solid’s height determines the next center. This is a geometric arrangement, not a balance simulation.',row:'Read left to right. Adjacent solids have the same edge-to-edge gap even when their widths differ.',ring:'Centers are equally spaced by angle around a circle. Its radius allows clearance for the largest solid.'})[layout];
}
export function arrangementTranslation(scene:UniversalScene,step:number,hi:boolean):string|undefined{
 const m=/^arrangement-(stack|row|ring)-[a-z0-9]{1,9}$/.exec(scene.id);if(!m)return;
 const layout=m[1] as Layout,old=scene.steps?.[step]?.caption;
 // Never translate a user-authored caption by guessing from its ID.
 return old&&[caption(layout,step,scene.nodes.length,false),caption(layout,step,scene.nodes.length,true)].includes(old)?caption(layout,step,scene.nodes.length,hi):undefined;
}
export function composeArrangement(source:string,budget:number):UniversalScene|null{
 if(typeof source!=='string'||source.length>140||!Number.isInteger(budget)||budget<1||budget>512)return null;
 let text=source.trim().toLowerCase(),layout:Layout|undefined;
 const head=/^(?:a |an )?(stack|row|ring|circle) of (.+)$/.exec(text),tail=/^arrange (.+) in (?:a |an )?(row|ring|circle|stack)$/.exec(text);
 if(head){layout=(head[1]==='circle'?'ring':head[1]) as Layout;text=head[2];}else if(tail){layout=(tail[2]==='circle'?'ring':tail[2]) as Layout;text=tail[1];}else if(/^stack /.test(text)){layout='stack';text=text.slice(6);}else return null;
 const spec:string[]=[],nodes:UniversalNode[]=[];
 for(const clause of text.split(/,\s*(?:and\s+)?|\s+and\s+/u)){
  const item=/^(?:(a|an|one|two|three|four|five|six|[1-6]) )?(?:(small|medium|large) )?(?:(red|blue|green|yellow|orange|purple|white|silver) )?(cubes?|blocks?|spheres?|balls?|cylinders?|cones?|pyramids?|rings?)$/.exec(clause.trim());if(!item)return null;
  const qty=item[1]?(number[item[1]]??Number(item[1])):1,size=(item[2]??'medium') as keyof typeof sizes,color=(item[3]??'blue') as keyof typeof pigments;
  if(nodes.length+qty>Math.min(16,budget))return null;
  const noun=item[4].replace(/s$/,'') as keyof typeof solids,shape=solids[noun],k=sizes[size],scale:Vec3=noun==='block'?[1.5*k,.75*k,k]:noun==='ring'?[k,.32*k,k]:[k,k,k];
  for(let j=0;j<qty;j++){const idx=nodes.length+1;nodes.push({id:'solid'+idx,name:`${size} ${color} ${noun} ${idx}`,shape,color:pigments[color],scale:[...scale],position:[0,0,0],rotation:[0,0,0],visible:true,opacity:1,finish:color==='silver'?'alloy':'matte'});spec.push([size,color,noun].join('/'));}
 }
 if(nodes.length<2)return null;
 const gap=.35,n=nodes.length;
 if(layout==='ring'){
  const radius=(gap+Math.max(...nodes.map(s=>Math.hypot(s.scale[0],s.scale[2]))))/(2*Math.sin(Math.PI/n));
  nodes.forEach((s,i)=>s.position=[radius*Math.cos(i*2*Math.PI/n),s.scale[1]/2,radius*Math.sin(i*2*Math.PI/n)]);
 }else{const axis=layout==='stack'?1:0,pad=axis===1?0:gap,total=nodes.reduce((n,s)=>n+s.scale[axis],0)+(n-1)*pad;let p=-total/2;
   for(const s of nodes){if(axis===0)s.position[1]=s.scale[1]/2;s.position[axis]=p+s.scale[axis]/2;p+=s.scale[axis]+pad;}}
 let hash=2166136261;for(const c of spec.join('|'))hash=Math.imul(hash^c.charCodeAt(0),16777619);
 const targets=nodes.map(n=>n.id),half=Math.floor(n/2);
 return validateScene({version:1,id:`arrangement-${layout}-${(hash>>>0).toString(36)}`,title:`${n}-piece ${layout} of solids`,nodes,steps:[{caption:caption(layout,0,n,false)!,targets:targets.slice(0,8)},{caption:caption(layout,1,n,false)!,targets:[...new Set([targets[0],targets[half],targets[n-1]])]}]},budget);
}
