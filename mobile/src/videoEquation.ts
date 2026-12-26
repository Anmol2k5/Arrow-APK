import {validateVideoExcerpt,type VideoExcerpt} from './approvedVideoExcerpt.ts';
import {generateDiagram} from './diagramGeneration.ts';
import {parseTeachingLesson,type TeachingLesson} from './teachingLesson.ts';
import type {TeachingLanguage} from './teachingPlayback.ts';

type Polynomial = Readonly<{formula:string; kind:'linear'|'quadratic'|'cubic'; coefficients:readonly number[]}>;
/** A complete explicit equation only; no free-text-to-code conversion or evaluation. */
export function videoEquation(cue:VideoExcerpt):Polynomial|null {
  let text:string;try{text=validateVideoExcerpt(cue).text;}catch{return null;}
  return parseSpokenPolynomial(text);
}
/** Local bounded grammar shared by a reviewed spoken subject and an excerpt; provenance stays separate. */
export function parseSpokenPolynomial(text:string):Polynomial|null {
  if(typeof text!=='string'||text.length>320)return null;
  const clean=text.replace(/^[ \t]*(?:(?:equation|graph|समीकरण|ग्राफ)\s*:\s*)?/iu,'')
    .replace(/\s*[।.]$/u,'').trim().replace(/[०-९]/gu,c=>String(c.charCodeAt(0)-0x966))
    .replace(/[−–]/g,'-').replace(/²/g,'^2').replace(/³/g,'^3').replace(/×/g,'*');
  if(!/^y\s*=\s*[+\-\dx.]/i.test(clean)||/\d\s+\d|\d\s+\.|\.\s+\d/.test(clean))return null;
  const expression=clean.replace(/^y\s*=\s*/i,'').replace(/\s/g,'').toLowerCase();
  if(expression.length>80)return null;
  const term=/([+-]?)(?:(\d{1,2}(?:\.\d{1,4})?|\.\d{1,4})(\*?x)?|(x))(?:\^([123]))?/gy;
  let i=0;const values=new Map<number,number>();
  while(i<expression.length){
    term.lastIndex=i;const m=term.exec(expression);
    if(!m||(i>0&&!m[1])||m[5]&&!m[3]&&!m[4])return null;
    const degree=m[3]||m[4]?Number(m[5]||1):0;
    const amount=(m[1]==='-'?-1:1)*Number(m[2]||1);
    if(!Number.isFinite(amount)||Math.abs(amount)>20||values.has(degree))return null;
    values.set(degree,amount);i=term.lastIndex;
  }
  const degree=Math.max(...Array.from(values,([d,v])=>v===0?0:d));
  if(degree<1||degree>3)return null;
  const coefficients=Array.from({length:degree+1},(_,j)=>values.get(degree-j)||0);
  const formula='y = '+coefficients.map((value,j)=>{
    if(!value)return '';
    const power=degree-j;const mag=Math.abs(value);
    return (j===0?(value<0?'−':''):(value<0?' − ':' + '))+(power&&mag===1?'':String(mag))+
      (power===3?'x³':power===2?'x²':power===1?'x':'');
  }).join('');
  return Object.freeze({formula,kind:degree===1?'linear':degree===2?'quadratic':'cubic',coefficients:Object.freeze(coefficients)});
}
export function plotVideoEquation(cue:VideoExcerpt,locale:TeachingLanguage):TeachingLesson|null{
  const eq=videoEquation(cue);if(!eq)return null;
  const result=generateDiagram(eq.kind,eq.coefficients.map(String)).lesson;
  if(locale!=='hi-IN')return result;
  const intercept=eq.coefficients[eq.coefficients.length-1];
  return parseTeachingLesson({...result,title:'वीडियो के समीकरण का ग्राफ',steps:result.steps.map(s=>({...s,
    caption:'यह '+eq.formula+' का ग्राफ है। क्षैतिज अक्ष पर x ऋण पाँच से पाँच तक है। x शून्य होने पर y का मान '+intercept+' है।',
    quiz:{question:'जब x शून्य है तो y का मान क्या है?',choices:[String(intercept),String(intercept+1),String(intercept-1)],
      answerIndex:0,explanation:'x की जगह शून्य रखने पर केवल स्थिर पद बचता है।'}}))});
}
