import {solidQuestion} from './universalSolidLesson.ts';
import type {UniversalScene} from './universalScene.ts';
import {idealTransformer,transformerLessonOptions,type LessonLanguage} from './universalLessons.ts';

/** Answer a question about this actual document. Never apply a hypothetical change,
 * infer dimensions, start a model request, or speak an ungrounded component name. */
export type SceneLessonAnswer={caption:string;step:number;targets?:string[]};
export function answerTeachingQuestion(scene:UniversalScene,raw:string,currentStep:number,lang:LessonLanguage='en',selectedId?:string):SceneLessonAnswer|null{
 if(typeof raw!=='string'||raw.length>150)return null;
 const q=raw.trim().toLowerCase().replace(/[?!.।]+$/u,'').trim(),hi=lang==='hi';
 const step=Number.isInteger(currentStep)?Math.max(0,Math.min((scene.steps?.length??1)-1,currentStep)):0;
 const measured=solidQuestion(scene,q,selectedId,hi,step);if(measured)return measured;
 if(!scene.steps?.length)return null;
 if(/^(?:which parts (?:are highlighted|does this step show)|what parts are highlighted|kaun se parts highlight hain|कौन से हिस्से हाइलाइट हैं)$/u.test(q)){
  const nodes=new Map(scene.nodes.map(n=>[n.id,n]));
  const visible=(id:string)=>{const seen=new Set<string>();let n=nodes.get(id);if(!n||n.opacity<=0)return false;while(n){if(!n.visible||seen.has(n.id))return false;seen.add(n.id);if(!n.parentId)return true;n=nodes.get(n.parentId);}return false;};
  const names=[...new Set(scene.steps[step].targets.filter(visible).map(id=>nodes.get(id)!.name))];
  if(!names.length)return {step,caption:hi?'इस कदम के कोई लक्षित हिस्से अभी दिखाई नहीं दे रहे हैं।':'No target components in this step are enabled for display.'};
  const first=names.slice(0,4).join(', '),extra=names.length-4;
  return {step,caption:hi?`इस मॉडल में इस कदम के लक्षित हिस्से हैं: ${first}${extra>0?` और ${extra} अन्य`:''}।`:`In the model, this step targets ${first}${extra>0?`, plus ${extra} more`:''}.`};
 }
 const quiz=/^(?:quiz me|ask me (?:a|one) question|mujhe sawal pucho|मुझसे सवाल पूछो)$/u.test(q);
 if(scene.id==='laptop'){
  const ref=scene.steps.findIndex(s=>['ram','ssd','cpu'].every(id=>s.targets.includes(id)));
  const intact=ref>=0&&[['ram','RAM module'],['ssd','Solid-state drive'],['cpu','CPU']].every(([id,name])=>scene.nodes.some(n=>n.id===id&&n.name===name));
  if(!intact)return null;
  if(quiz)return {step:ref,caption:hi?'लैपटॉप बंद होने के बाद आपकी सेव की हुई फ़ाइलें कौन रखता है: रैम या एसएसडी? कहें, मेरा उत्तर रैम या मेरा उत्तर एसएसडी।':'With this laptop powered off, which part keeps your saved files: RAM or the SSD? Say “my answer is RAM” or “my answer is SSD”.'};
  const choice=/^(?:my answer is|i think|mera answer|मेरा उत्तर) (?:the )?(ram|ssd|रैम|एसएसडी)(?: hai| है)?$/u.exec(q);
  const why=/^(?:why (?:the )?ssd|why not ram|what is the difference between ram and (?:the )?ssd|रैम क्यों नहीं|ram kyu nahi)$/u.test(q);
  if(!choice&&!why)return null;
  const correct=choice&&['ssd','एसएसडी'].includes(choice[1]);
  return {step:ref,caption:hi?(choice?(correct?'सही। ':'रैम काम के दौरान डेटा रखती है, सेव की हुई फ़ाइलें नहीं। '):'')+'बिजली बंद होने पर भी एसएसडी डेटा रखता है। बिजली हटने पर रैम का अस्थायी डेटा नहीं रहता। अंदर देखने के लिए Show laptop internals चुनें।':(choice?(correct?'Correct. ':'RAM is working memory, not persistent file storage. '):'')+'The SSD keeps stored data without power. RAM loses its temporary contents when power is removed. Choose Show laptop internals to inspect the two parts.'};
 }
 const doubles=/^what (?:if|happens if) i double (?:the )?(primary turns|secondary turns|input voltage)$/u.exec(q);
 const twice=doubles?.[1]??(/^(?:agar secondary turns double ho jaaye|द्वितीयक चक्कर दोगुने हों तो क्या होगा)$/u.test(q)?'secondary turns':null);
 const ratio=/^(?:why (?:does (?:the )?(?:secondary|output) voltage (?:differ|change)|is (?:the )?(?:output|secondary) voltage (?:lower|higher|different))|output voltage alag kyu hai|आउटपुट वोल्टेज अलग क्यों है)$/u.test(q);
 const guess=/^(?:i (?:think|get)|my answer is|is (?:the )?(?:output|answer)|मेरा उत्तर|mera answer)\s+(\d{1,6}(?:[.]\d{1,3})?)\s*(?:v(?:olts?)?|वोल्ट)(?: ac| एसी)?(?: hai| है)?$/u.exec(q.replace(/[०-९]/gu,c=>String(c.charCodeAt(0)-0x966)));

 const output=/^(?:what(?: is|'s) (?:the )?(?:secondary|output) voltage|output voltage kitna hai|आउटपुट वोल्टेज कितना है)$/u.test(q);
 if(!twice&&!output&&!ratio&&!guess&&!quiz)return null;
 const options=transformerLessonOptions(scene);if(!options)return null;
 const primary=options.primaryTurns!,secondary=options.secondaryTurns!,input=options.inputVoltage!;
 // Both coil geometry *and* axis metadata must still support the claimed numbers.
 if(!['primaryCoil','secondaryCoil'].every((id,i)=>scene.nodes.some(n=>n.id===id&&n.shape==='spring'&&n.turns===[primary,secondary][i])))return null;
 const idx=scene.steps.findIndex(s=>s.targets.includes('primaryCoil')&&s.targets.includes('secondaryCoil')&&s.targets.includes('voltageCursor'));
 if(idx<0)return null;
 const base=idealTransformer(primary,secondary,input).outputVoltage;
 if(quiz)return {step:idx,caption:hi?`प्राथमिक में ${primary} और द्वितीयक में ${secondary} चक्कर हैं। इनपुट ${input} वोल्ट एसी है। आदर्श आउटपुट कितना होगा? ऐसे बताएं: मेरा उत्तर, फिर संख्या और वोल्ट।`:`This model has ${primary} primary turns and ${secondary} secondary turns. With ${input} V AC input, what is the ideal output? Say “my answer is” followed by the number and volts.`};
 if(guess){
  const given=Number(guess[1]),ok=Math.abs(given-base)<.00051;
  const reversed=given!==base&&input>0&&Math.abs(given-input*primary/secondary)<.00051;
  const en=ok?'Correct.':reversed?'The turns ratio is inverted. Use secondary turns divided by primary turns.':'Not quite. Multiply the input by secondary turns divided by primary turns.';
  const hindi=ok?'सही।':reversed?'चक्करों का अनुपात उल्टा है। द्वितीयक चक्करों को प्राथमिक चक्करों से भाग दें।':'अभी सही नहीं। इनपुट को द्वितीयक और प्राथमिक चक्करों के अनुपात से गुणा करें।';
  return {step:idx,caption:hi?`${hindi} ${input} × ${secondary} / ${primary} = ${base} वोल्ट एसी।`:`${en} ${input} × ${secondary} / ${primary} = ${base} V AC.`};
 }
 if(ratio){const relationship=secondary===primary?['the same number of turns as','के बराबर चक्कर']:secondary<primary?['fewer turns than','से कम चक्कर']:['more turns than','से अधिक चक्कर'];return {step:idx,caption:hi?`दोनों कुंडलियों को वही बदलता फ्लक्स जोड़ता है। द्वितीयक में प्राथमिक ${relationship[1]} हैं, इसलिए आदर्श अनुपात ${secondary} / ${primary} है। ${input} वोल्ट एसी पर आउटपुट ${base} वोल्ट एसी है।`:`The same changing flux links both coils. The secondary has ${relationship[0]} the primary, so the ideal voltage ratio is ${secondary} / ${primary}. At ${input} V AC input, the output is ${base} V AC.`};}
 if(!twice)return {step:idx,caption:hi?`इस आदर्श मॉडल में ${input} × ${secondary} / ${primary} = ${base} वोल्ट एसी है। हानि शामिल नहीं है।`:`In this ideal model the output is ${input} × ${secondary} / ${primary} = ${base} V AC. This ignores losses.`};
 const p=twice==='primary turns'?primary*2:primary,s=twice==='secondary turns'?secondary*2:secondary,v=twice==='input voltage'?input*2:input;
 if(p>200||s>200||v>240)return {step:idx,caption:hi?'यह बदलाव इस मॉडल की सीमा से बाहर है। मॉडल बदला नहीं है।':'That comparison exceeds this lesson’s validated range. The model is unchanged.'};
 const projected=idealTransformer(p,s,v).outputVoltage;
 return {step:idx,caption:hi?`मान लें कि बदलाव करते हैं। बाकी मान स्थिर रखने पर इस आदर्श मॉडल में ${v} × ${s} / ${p} = ${projected} वोल्ट एसी होगा। अभी ${base} वोल्ट एसी है। मॉडल बदला नहीं है।`:`Holding the other values fixed, the ideal output would be ${v} × ${s} / ${p} = ${projected} V AC, compared with ${base} V AC now. The model is unchanged.`};
}
