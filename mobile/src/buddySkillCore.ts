import {DIAGRAM_FORMS,generateDiagram, type DiagramKind} from './diagramGeneration.ts';
import {parseSpokenPolynomial} from './videoEquation.ts';
import {addCarSketch} from './sketchObjects.ts';
import {blankSketch} from './sketchEditor.ts';
import type {DrawingScene} from './drawingScene.ts';
import type {TeachingLesson} from './teachingLesson.ts';

export type SkillDraft=Readonly<{skill:'skill.match'|'scene.review'|'drawing.review'|'teaching.review'|'teaching.excerpt'|'organizer.find-note';topic:string}>;
/** Rechecked after native handoff and on every edit, even in the local chooser. */
export function safeSkillGoal(v:unknown):v is string{
  return typeof v==='string'&&v===v.trim()&&v.length>=3&&v.length<=110&&/\p{L}/u.test(v)&&
    /^[\p{L}\p{M}\p{N} .,'’?!+*^=()²³−-]+$/u.test(v)&&
    !/(?:[a-z0-9]\.[a-z]{2,}|\b(?:pass(?:word|code)|otp|pin|credentials?|secret|token|cvv|bearer|bank|account|private|login|unlock|permission|record|message|email|dial|then|phir|send|share|upload|purchase|buy|call|pay|approve|delete|cancel|stop)\b|पासवर्ड|ओटीपी|पिन|भुगतान|पासकोड|फिर|रोक|भेज|कॉल|अनुमति|खाता|बैंक|संदेश|(?:[\d०-९][ -]?){5}|sk-|github_pat_|AIza|ghp_|[a-z0-9_-]{32})/iu.test(v.normalize('NFKC'));
}
export function validateSkillDraft(raw:unknown):SkillDraft|null {
  if(!raw||typeof raw!=='object'||Array.isArray(raw)||Object.keys(raw).sort().join(',')!=='skill,topic')return null;
  const v=raw as Partial<SkillDraft>;
  if(v.skill==='skill.match')return safeSkillGoal(v.topic)?{skill:v.skill,topic:v.topic}:null;
  if(v.skill==='organizer.find-note')return typeof v.topic==='string'&&v.topic.trim()===v.topic&&
    /^[\p{L}\p{M}\p{N} .,'’-]{1,88}$/u.test(v.topic)&&
    !/(?:\b(?:password|passcode|otp|pin|credential|cvv|bearer|secret|token|then|send|share|upload|purchase|buy|call|pay|approve|delete|cancel|stop|all|everything)\b|sk-|github_pat_|AIza|ghp_|पासवर्ड|ओटीपी|पिन|भुगतान|फिर|भेज|[\d०-९](?:[ -]?[\d०-९]){4}|[a-z0-9_-]{32})/iu.test(v.topic)&&
    !/^(?:this|that|it|previous|last|sab|सभी|सब|पिछला|वही)$/iu.test(v.topic)?{skill:v.skill,topic:v.topic}:null;
  if(v.skill==='teaching.excerpt')return typeof v.topic==='string'&&/^(previous|current)-(en|hi)$/.test(v.topic)?{skill:v.skill,topic:v.topic}:null;
  if((v.skill!=='scene.review'&&v.skill!=='drawing.review'&&v.skill!=='teaching.review')||typeof v.topic!=='string'||!v.topic||v.topic.length>110||
    v.topic!==v.topic.trim()||!/^[\p{L}\p{M}\p{N} .,+*^=()²³−-]+$/u.test(v.topic)||
    /\b(?:password|otp|cvv|bearer|secret|token|sk-[a-z0-9]|github_pat_)|पासवर्ड|ओटीपी|(?:[\d०-९][ -]?){5}/iu.test(v.topic))return null;
  return {skill:v.skill,topic:v.topic};
}
const bind=(v:readonly DiagramKind[])=>Object.fromEntries(v.map(k=>[DIAGRAM_FORMS[k].title.toLowerCase(),k])) as Record<string,DiagramKind>;
const topics={...bind(['quadratic','linear','cubic','forces','exponential','cosine','sine','projectile','charging','circuit','parallel','series','solar','secant','tangent']),
  'sine wave':'sine','cosine wave':'cosine','series circuit':'series','parallel circuit':'parallel','rc charging':'charging',
  'प्रक्षेप्य गति':'projectile','सौर मंडल':'solar','श्रेणी परिपथ':'series','समानांतर परिपथ':'parallel'} as Readonly<Record<string,DiagramKind>>;
export type LocalSkillProduct={label:string;scene:DrawingScene;lesson?:TeachingLesson};
/** Compile only from the user's reviewed topic. Never attach a made-up timestamp,
 * claim a default example's parameters were dictated, or evaluate model code. */
export function localSkillProduct(raw:SkillDraft):LocalSkillProduct|null {
  const v=validateSkillDraft(raw);if(!v||v.skill==='scene.review'||v.skill==='skill.match'||v.skill==='teaching.excerpt'||v.skill==='organizer.find-note')return null;
  const k=v.topic.toLowerCase().replace(/\s+/gu,' ');
  let result:ReturnType<typeof generateDiagram>;
  if(v.skill==='drawing.review'&&['car','कार','गाड़ी'].includes(k)){
    const car=addCarSketch(blankSketch(),'draw a car');return car?{label:'Editable side-view car',scene:{...car.result,title:'Car'}}:null;
  }
  const equation=parseSpokenPolynomial(v.topic);
  if(equation){result=generateDiagram(equation.kind,equation.coefficients.map(String));return {label:equation.formula,...result};}
  if(!Object.hasOwn(topics,k))return null;
  const kind=topics[k],form=DIAGRAM_FORMS[kind];
  result=generateDiagram(kind,form.fields.map(f=>f.initial));
  return {label:form.title+' · example: '+form.fields.map(f=>f.label.split(' (')[0]+' '+f.initial).join(', '),...result};
}
