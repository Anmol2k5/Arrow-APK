// Authored offline narration for parameterized lessons. No machine translation or network.
import {solarLesson} from './solarLesson.ts';
import {generateDiagram, type DiagramKind} from './diagramGeneration.ts';
import {parseTeachingLesson,type LessonLocale,type LessonQuiz} from './teachingLesson.ts';
export const hindiDiagram=(kind:DiagramKind)=>['forces','charging','secant','stack','solar'].includes(kind);
const number=(v:number)=>Number(v.toPrecision(4)).toString();
export function buildSpokenDiagram(kind:DiagramKind,fields:string[],locale:LessonLocale){
  if(kind==='solar'&&fields.length===1)return solarLesson(fields[0],locale);
  const original=generateDiagram(kind,fields); // validates all fields before use
  if(locale!=='hi-IN')return original;
  if(!hindiDiagram(kind))throw Error('This offline diagram currently has English narration only.');
  const [a,b,c]=fields.map(Number);
  let title:string,captions:string[],quiz:LessonQuiz;
  if(kind==='forces'){
    title='बल और त्वरण';
    captions=[`समतल सतह पर द्रव्यमान ${number(a)} किलोग्राम है। नीचे की ओर भार ${number(a*9.81)} न्यूटन है और ऊपर का अभिलंब बल इसे संतुलित करता है। क्षैतिज त्वरण ${number(b)} मीटर प्रति सेकंड वर्ग है। इसलिए परिणामी क्षैतिज बल ${number(a*b)} न्यूटन है।`];
    quiz={question:'ऊर्ध्व दिशा में परिणामी बल शून्य क्यों है?',choices:['अभिलंब बल और भार संतुलित हैं','गुरुत्वाकर्षण नहीं है','भार दाईं ओर है'],answerIndex:0,explanation:'ऊपर का अभिलंब बल और नीचे का भार बराबर और विपरीत दिशाओं में हैं।'};
  }else if(kind==='charging'){
    title='संधारित्र कैसे चार्ज होता है';
    captions=[`आदर्श परिपथ में शुरू में संधारित्र खाली है। प्रतिरोध को धारिता से गुणा करने पर समय नियतांक मिलता है। यहाँ यह ${number(b*c/1000)} मिलीसेकंड है।`,
      `शुरुआत में वोल्टेज तेज़ी से बढ़ता है और फिर धीमा हो जाता है। एक समय नियतांक पर यह अंतिम वोल्टेज का लगभग 63 प्रतिशत, यानी ${number(a*(1-Math.exp(-1)))} वोल्ट है।`];
    quiz={question:'धारिता समान हो और प्रतिरोध दोगुना हो जाए तो समय नियतांक क्या होगा?',choices:['आधा','समान','दोगुना'],answerIndex:2,explanation:'समय नियतांक प्रतिरोध और धारिता का गुणनफल है।'};
  }else if(kind==='secant'){
    title='अवकलज और स्पर्शरेखा';
    captions=[`यह वक्र वाई बराबर एक्स वर्ग है। हमें एक्स बराबर ${number(a)} पर इसकी ढलान चाहिए।`,
      `दो बिंदुओं को मिलाएँ। वाई के अंतर को एक्स के अंतर से भाग देने पर छेदक रेखा की ढलान ${number(2*a+b)} मिलती है।`,
      `जब दोनों बिंदु पास आते हैं और एच शून्य की ओर जाता है, तब छेदक की ढलान स्पर्शरेखा की ढलान की ओर जाती है। यहाँ अवकलज ${number(2*a)} है।`];
    quiz={question:'दोनों बिंदु पास आने पर छेदक की ढलान किसकी ओर जाती है?',choices:['वक्र की ऊँचाई','स्पर्शरेखा की ढलान','एक्स का मान'],answerIndex:1,explanation:'अंतर अनुपात की सीमा उस बिंदु पर अवकलज है।'};
  }else{
    title='स्टैक में पुश और पॉप';
    captions=[`खाली स्टैक में पहले ${fields[0]} रखें। यही अभी सबसे ऊपर है।`,`अब ${fields[1]} और फिर ${fields[2]} रखें। हर नई वस्तु पिछली वस्तु के ऊपर आती है।`,`पॉप करने पर सबसे बाद में रखी गई वस्तु ${fields[2]} निकली। अब ${fields[1]} सबसे ऊपर है।`];
    quiz={question:'पॉप किस ओर से वस्तु हटाता है?',choices:['ऊपर से','नीचे से','किसी भी ओर से'],answerIndex:0,explanation:'पुश और पॉप दोनों स्टैक के ऊपरी सिरे पर होते हैं।'};
  }
  if(captions.length!==original.lesson.steps.length)throw Error('Offline narration does not match this lesson.');
  const lesson=parseTeachingLesson({version:1,title,steps:original.lesson.steps.map((step,i)=>({...step,caption:captions[i],...(step.quiz?{quiz}:{})}))});
  return {lesson,scene:lesson.steps.at(-1)!.scene};
}
