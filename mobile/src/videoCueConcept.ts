import {validateVideoExcerpt,type VideoExcerpt} from './approvedVideoExcerpt.ts';
import {DIAGRAM_FORMS,type DiagramKind} from './diagramGeneration.ts';
import {buildSpokenDiagram,hindiDiagram} from './teachingDiagramLocale.ts';
import {parseTeachingLesson,type TeachingLesson,type LessonLocale} from './teachingLesson.ts';

type Subject=Readonly<{kind:DiagramKind;terms:readonly string[]}>;
const subjects:readonly Subject[]=[
  {kind:'forces',terms:['free body diagram','free-body diagram','net force','resultant force','परिणामी बल','मुक्त पिंड आरेख']},
  {kind:'charging',terms:['rc charging','rc circuit','charging capacitor','आरसी परिपथ','संधारित्र आवेशन']},
  {kind:'solar',terms:['solar system','सौर मंडल','सौरमंडल']},
  {kind:'secant',terms:['secant slope','secant line','छेदक रेखा']},
  {kind:'stack',terms:['stack data structure','last in first out','last-in first-out','स्टैक डेटा संरचना']},
  {kind:'projectile',terms:['projectile motion','प्रक्षेप्य गति']},
  {kind:'series',terms:['series circuit','resistors in series','श्रेणी परिपथ']},
  {kind:'parallel',terms:['parallel circuit','resistors in parallel','समानांतर परिपथ']},
];
const tokenize=(v:string)=>v.normalize('NFC').toLowerCase().replace(/[^\p{L}\p{M}\p{N}]+/gu,' ').trim();
export type CueConcept=Readonly<{kind:DiagramKind;name:string;exampleParameters:string}>;
/** Return examples of *mentioned* concepts, not a claim about what happened in a video.
 * Every field used for the calculation comes from the visible local lesson defaults.
 * Cue text is never executable and never becomes a generated label or saved caption. */
export function cueConcepts(cue:VideoExcerpt,locale:LessonLocale):readonly CueConcept[]{
  let words:string;try{words=' '+tokenize(validateVideoExcerpt(cue).text)+' ';}catch{return [];}
  if(locale!=='en-IN'&&locale!=='hi-IN')return [];
  return subjects.filter(s=>(locale!=='hi-IN'||hindiDiagram(s.kind))&&s.terms.some(t=>words.includes(' '+tokenize(t)+' ')))
    .map(s=>({kind:s.kind,name:DIAGRAM_FORMS[s.kind].title,exampleParameters:DIAGRAM_FORMS[s.kind].fields.map(f=>f.label+': '+f.initial).join(' · ')}));
}
export function buildCueConcept(cue:VideoExcerpt,selected:DiagramKind,locale:LessonLocale):TeachingLesson|null{
  const match=cueConcepts(cue,locale).find(s=>s.kind===selected);if(!match)return null;
  const {lesson}=buildSpokenDiagram(selected,DIAGRAM_FORMS[selected].fields.map(f=>f.initial),locale);
  return parseTeachingLesson({...lesson,title:(locale==='hi-IN'?'अलग उदाहरण: ':'Separate example: ')+lesson.title});
}
