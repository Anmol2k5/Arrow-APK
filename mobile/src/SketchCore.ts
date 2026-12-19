// A sketch provider proposes inert marks only. Edit commands are local, bounded,
// and operate on the selected mark; spoken text is never provider input.
import { ASSISTANT_PROVIDERS, assistantChatEndpoint, streamAssistantChat, type AssistantProvider } from './assistantTransport.ts';
import { drawingDurationMs, parseDrawingScene, type DrawingColor, type DrawingElement, type DrawingScene, type Point } from './drawingScene.ts';

export type SketchForm = {prompt:string; relay:string; token:string; provider:AssistantProvider};
export type SketchReview = Readonly<{endpoint:string;token:string;provider:AssistantProvider;message:string}>;
const TOKEN = /^[A-Za-z0-9_-]{32,128}$/;
const PROVIDER_KEY = /^(?:sk-|AIza|gh[pousr]_|github_pat_)/;
const SECRET = /(?:sk-[A-Za-z0-9_-]{18,}|(?:github_pat_|gh[pousr]_)[A-Za-z0-9_]{18,}|AIza[A-Za-z0-9_-]{35}|Bearer [A-Za-z0-9_.-]{16,})/i;
const INVALID_TEXT = /[\u0000-\u0008\u000b\u000c\u000e-\u001f\u007f-\u009f\u202a-\u202e\u2066-\u2069\uD800-\uDFFF]/u;
const PROMPT = [
  'Draw one purposeful illustrated sketch from the idea below. Return ONLY one compact JSON object, not code, markdown, a lesson, or a quiz.',
  'Example {"version":1,"title":"Simple rising arrow","elements":[{"kind":"arrow","id":"rise","color":"teal","startMs":0,"durationMs":1000,"x1":0.1,"y1":0.8,"x2":0.8,"y2":0.2}]}',
  'Use 3–22 meaningful elements sequenced in millisecond order like a hand drawing. 16:9 canvas. All positions are normalized between 0 and 1. Use margins so nothing clips. Unique id per mark: letters, digits, dash or underscore, starts with a letter. Colors ink, blue, teal, amber, rose, violet.',
  'Each mark has kind, id, color, startMs and durationMs (integer, at least 1; all marks end within 16000 ms), optional width (1 to 12). Geometry for line or arrow: x1,y1,x2,y2; rect or ellipse: x,y,w,h; label: x,y,w,text (max 80, optional size 12 to 40); stroke: points:[[x,y],...] using 2–32 points. Limit 96 freehand points across all strokes. No links, commands, markup or extra fields.',
].join('\n');
export function prepareSketchRequest(form:SketchForm):SketchReview {
  const endpoint=assistantChatEndpoint(form.relay),token=form.token.trim(),idea=form.prompt.trim();
  if(!TOKEN.test(token)||PROVIDER_KEY.test(token)) throw Error('Enter a relay access token, not a provider key.');
  if(!ASSISTANT_PROVIDERS.includes(form.provider)) throw Error('Choose a supported provider.');
  if(!idea||idea.length>400||INVALID_TEXT.test(idea)) throw Error('Describe a sketch using up to 400 characters.');
  if(idea.includes(token)||SECRET.test(idea)) throw Error('Remove credentials from the sketch idea before sending.');
  return Object.freeze({endpoint,token,provider:form.provider,message:PROMPT+'\nIdea: '+JSON.stringify(idea)});
}
export function parseGeneratedSketch(raw:unknown):DrawingScene {
  try {
    if(typeof raw!=='string'||raw.length>8000||SECRET.test(raw))throw Error();
    const source:unknown=JSON.parse(raw);
    const scene=parseDrawingScene(source);
    if(!scene||INVALID_TEXT.test(scene.title)||scene.elements.length>22||drawingDurationMs(scene)>16000)throw Error();
    let points=0;
    for(const e of scene.elements){
      if(e.kind==='stroke' && (e.points.length>32||(points+=e.points.length)>96))throw Error();
      if(e.kind==='label' && (e.text.length>80||INVALID_TEXT.test(e.text)))throw Error();
    }
    return scene;
  }catch{throw Error('The provider did not return a usable drawing.');}
}
export async function requestGeneratedSketch(review:SketchReview, signal:AbortSignal, transport=streamAssistantChat):Promise<DrawingScene>{
  if(signal.aborted) throw Error('Sketch request stopped.');
  const raw=await transport({endpoint:review.endpoint,token:review.token,provider:review.provider,signal,messages:[{role:'user',content:review.message}]});
  if(signal.aborted) throw Error('Sketch request stopped.');
  return parseGeneratedSketch(raw);
}

export type SketchOperation =
  | {kind:'recolor';color:DrawingColor}
  | {kind:'move';direction:'left'|'right'|'up'|'down';distance:.06|.14}
  | {kind:'delete'};
const names:ReadonlyArray<readonly [DrawingColor,readonly string[]]>= [
  ['ink',['ink','black','dark','kala','kaala','काला','काली']],
  ['blue',['blue','neela','nila','neeli','नीला','नीली']],
  ['teal',['teal','हरा नीला','हरा-नीला','hara','हरा','हरी','green']],
  ['amber',['amber','orange','yellow','narangi','peela','नारंगी','पीला','पीली']],
  ['rose',['rose','pink','red','gulabi','laal','lal','गुलाबी','लाल']],
  ['violet',['violet','purple','baingani','बैंगनी']],
];
const directions:ReadonlyArray<readonly [Extract<SketchOperation,{kind:'move'}>['direction'],readonly string[]]>=[
  ['left',['left','baayen','baen','baye','baaye','बाएं','बाएँ','बाईं ओर']],
  ['right',['right','daayen','daen','daye','daaye','दाएं','दाएँ','दाईं ओर']],
  ['up',['up','upar','oopar','ऊपर']],
  ['down',['down','neeche','niche','नीचे']],
];
function normalize(input:string){
  return input.normalize('NFKC').toLowerCase().trim().replace(/[.!?।]+$/u,'').replace(/\s+/gu,' ').trim();
}
/** Whole phrase matching; no partial execution or guessing what 'it' refers to. */
export function parseSketchEditCommand(input:string):SketchOperation|null {
  if(!input||input.length>120||INVALID_TEXT.test(input))return null;
  const s=normalize(input);
  if(['delete','remove','delete it','remove it','delete selected mark','remove selected mark','hatao','isko hatao','इसे हटाओ','हटा दो','इसे हटा दो','हटाओ'].includes(s))return {kind:'delete'};
  for(const [color,aliases] of names) for(const alias of aliases) {
    if([alias,'recolor '+alias,'color '+alias,'make it '+alias,'change color to '+alias,alias+' karo','isko '+alias+' karo',alias+' कर दो','इसे '+alias+' कर दो',alias+' करो','इसे '+alias+' करो'].includes(s))
      return {kind:'recolor',color};
  }
  for(const [direction,aliases] of directions) for(const alias of aliases) {
    if(['move '+alias,alias+' karo','isko '+alias+' karo',alias+' ले जाओ','इसे '+alias+' ले जाओ',alias+' करो'].includes(s))
      return {kind:'move',direction,distance:.06};
    if(['move far '+alias,'move '+alias+' more','thoda zyada '+alias+' karo','ज़्यादा '+alias+' ले जाओ','ज्यादा '+alias+' ले जाओ'].includes(s))
      return {kind:'move',direction,distance:.14};
  }
  return null;
}
export type SketchEditReview = Readonly<{scene:DrawingScene;result:DrawingScene;id:string;summary:string}>;
const offsetClamp=(delta:number,low:number,high:number)=>Math.min(high,Math.max(low,delta));
const coordClamp=(v:number)=>Math.max(0,Math.min(1,v));
function move(e:DrawingElement, op:Extract<SketchOperation,{kind:'move'}>):DrawingElement {
  let left=0, right=1, top=0, bottom=1;
  if(e.kind==='stroke'){
    left=Math.min(...e.points.map(p=>p[0]));right=Math.max(...e.points.map(p=>p[0]));
    top=Math.min(...e.points.map(p=>p[1]));bottom=Math.max(...e.points.map(p=>p[1]));
  }else if(e.kind==='line'||e.kind==='arrow'){
    left=Math.min(e.x1,e.x2);right=Math.max(e.x1,e.x2);top=Math.min(e.y1,e.y2);bottom=Math.max(e.y1,e.y2);
  }else if(e.kind==='rect'||e.kind==='ellipse'||e.kind==='label'){
    left=e.x;right=e.x+e.w;top=e.y;bottom=e.y+('h' in e?e.h:.08);
  }
  const dx=offsetClamp(op.direction==='left'?-op.distance:op.direction==='right'?op.distance:0,-left,Math.max(0,1-right));
  const dy=offsetClamp(op.direction==='up'?-op.distance:op.direction==='down'?op.distance:0,-top,Math.max(0,1-bottom));
  if(dx===0&&dy===0)return e;
  if(e.kind==='stroke')return {...e,points:e.points.map(p=>[coordClamp(p[0]+dx),coordClamp(p[1]+dy)] as Point)};
  if(e.kind==='line'||e.kind==='arrow')return {...e,x1:coordClamp(e.x1+dx),x2:coordClamp(e.x2+dx),y1:coordClamp(e.y1+dy),y2:coordClamp(e.y2+dy)};
  if(e.kind==='rect'||e.kind==='ellipse'||e.kind==='label')return {...e,x:coordClamp(e.x+dx),y:coordClamp(e.y+dy)};
  return e;
}
export function prepareSketchEdit(scene:DrawingScene,id:string|null,command:string):SketchEditReview{
  const source=parseDrawingScene(scene);
  const mark=source?.elements.find(e=>e.id===id);
  if(!source||!mark)throw Error('Select a mark on the sketch first.');
  const op=parseSketchEditCommand(command);
  if(!op)throw Error('Try “make it blue”, “move left”, “delete”, “इसे नीला कर दो”, or “इसे ऊपर ले जाओ”.');
  if(op.kind==='delete'&&source.elements.length===1)throw Error('A sketch needs at least one mark. Add another before deleting this one.');
  const summary=op.kind==='delete'?'Delete '+mark.kind+' '+mark.id+'?':
    op.kind==='recolor'?'Change '+mark.kind+' '+mark.id+' to '+op.color+'?':
    'Move '+mark.kind+' '+mark.id+' '+op.direction+'?';
  const changes=op.kind==='delete'?null:op.kind==='recolor'?{...mark,color:op.color}:move(mark,op);
  if(changes===mark||(op.kind==='recolor'&&mark.color===op.color))throw Error('That mark is already there or already using that color.');
  const result=parseDrawingScene({...source,elements:source.elements.flatMap(e=>e.id!==mark.id?[e]:changes?[changes]:[])});
  if(!result)throw Error('The edit cannot fit on this board.');
  return Object.freeze({scene,result,id:mark.id,summary});
}
export function isCurrentSketchEdit(
  review:SketchEditReview|null,scene:DrawingScene,id:string|null,focused:boolean,
):review is SketchEditReview {
  return !!review&&focused&&review.scene===scene&&review.id===id;
}
