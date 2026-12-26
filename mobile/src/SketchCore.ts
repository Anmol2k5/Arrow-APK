import {parseProviderJSON} from './providerJSON.ts';
// A sketch provider proposes inert marks only. Edit commands are local, bounded,
// and operate on a uniquely identified mark; spoken text is never provider input.
import { ASSISTANT_PROVIDERS, assistantChatEndpoint, streamAssistantChat, type AssistantProvider } from './assistantTransport.ts';
import { BOARD_H, BOARD_W, drawingDurationMs, parseDrawingScene, type DrawingColor, type DrawingElement, type DrawingScene, type Point } from './drawingScene.ts';

import { makeMark, sketchScene, translateMark } from "./sketchEditor.ts";
import { addCarSketch, addCarWheel, moveCarSketch } from './sketchObjects.ts';
import { INK_PROMPT, InkStream, parseInk } from './liveInk.ts';

export type SketchForm = {liveInk?:boolean; prompt:string; relay:string; token:string; provider:AssistantProvider};
export type SketchReview = Readonly<{liveInk:boolean;endpoint:string;token:string;provider:AssistantProvider;message:string}>;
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
  const liveInk=form.liveInk===true;
  return Object.freeze({endpoint,token,liveInk,provider:form.provider,message:(liveInk?INK_PROMPT:PROMPT)+'\nIdea: '+JSON.stringify(idea)});
}
export function parseGeneratedSketch(raw:unknown):DrawingScene {
  try {
    if(typeof raw!=='string'||raw.length>8000||SECRET.test(raw))throw Error();
    const source:unknown=parseProviderJSON(raw,{chars:8000,depth:12,fields:512});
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
export async function requestGeneratedSketch(review:SketchReview, signal:AbortSignal, transport=streamAssistantChat,onPreview?:(scene:DrawingScene)=>void):Promise<DrawingScene>{
  if(signal.aborted) throw Error('Sketch request stopped.');
  const ink=review.liveInk && onPreview ? new InkStream() : null;
  const onDelta=ink ? (text:string)=>{
    if(signal.aborted)return;
    const snapshot=ink.feed(text);
    if(snapshot&&!signal.aborted)onPreview?.(snapshot);
  } : undefined;
  const raw=await transport({endpoint:review.endpoint,token:review.token,provider:review.provider,signal,...(onDelta?{onDelta}:{}),messages:[{role:'user',content:review.message}]});
  if(signal.aborted) throw Error('Sketch request stopped.');
  return review.liveInk?parseInk(raw):parseGeneratedSketch(raw);
}

export type SketchOperation =
  | {kind:'recolor';color:DrawingColor}
  | {kind:'move';direction:'left'|'right'|'up'|'down';distance:.06|.14}
  | {kind:'resize';factor:1.25|0.8}
  | {kind:'rotate';clockwise:boolean}
  | {kind:'duplicate'} | {kind:'delete'};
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
  if(['make it bigger','make it larger','enlarge','bada karo','इसे बड़ा करो','बड़ा करो'].includes(s))return {kind:'resize',factor:1.25};
  if(['make it smaller','shrink','chhota karo','इसे छोटा करो','छोटा करो'].includes(s))return {kind:'resize',factor:0.8};
  if(['rotate right','rotate it right','rotate clockwise','daaye ghumao','daayein ghumao','right ghumao','इसे दाएँ घुमाओ','दाएं घुमाओ','दाएँ घुमाओ'].includes(s))return {kind:'rotate',clockwise:true};
  if(['rotate left','rotate it left','rotate counterclockwise','baaye ghumao','baayein ghumao','left ghumao','इसे बाएँ घुमाओ','बाएं घुमाओ','बाएँ घुमाओ'].includes(s))return {kind:'rotate',clockwise:false};
  if(['duplicate','duplicate it','copy it','इसकी कॉपी बनाओ'].includes(s))return {kind:'duplicate'};
  if(['delete','remove','delete it','remove it','delete selected mark','remove selected mark','hatao','isko hatao','इसे हटाओ','हटा दो','इसे हटा दो','हटाओ'].includes(s))return {kind:'delete'};
  for(const [color,aliases] of names) for(const alias of aliases) {
    if([alias,'recolor '+alias,'color '+alias,'make it '+alias,'change color to '+alias,alias+' karo','isko '+alias+' karo',alias+' कर दो','इसे '+alias+' कर दो',alias+' करो','इसे '+alias+' करो'].includes(s))
      return {kind:'recolor',color};
  }
  for(const [direction,aliases] of directions) for(const alias of aliases) {
    if(['move '+alias,'move it '+alias,alias+' karo','isko '+alias+' karo',alias+' ले जाओ','इसे '+alias+' ले जाओ',alias+' करो'].includes(s))
      return {kind:'move',direction,distance:.06};
    if(['move far '+alias,'move '+alias+' more','thoda zyada '+alias+' karo','ज़्यादा '+alias+' ले जाओ','ज्यादा '+alias+' ले जाओ'].includes(s))
      return {kind:'move',direction,distance:.14};
  }
  return null;
}
export type SketchEditReview = Readonly<{scene:DrawingScene;result:DrawingScene;id:string|null;nextId:string|null;summary:string}>;
function move(e:DrawingElement, op:Extract<SketchOperation,{kind:'move'}>):DrawingElement {
  return translateMark(e,op.direction==='left'?-op.distance:op.direction==='right'?op.distance:0,
    op.direction==='up'?-op.distance:op.direction==='down'?op.distance:0);
}

function resolveMark(elements:DrawingElement[],ref:string){
  const order=/^(first|last|second|third) (.+)$/.exec(ref);
  if(order)ref=order[2];
  const color=names.find(([,aliases])=>aliases.some(a=>ref.startsWith(a+' ')));
  if(color)ref=ref.slice(color[1].find(a=>ref.startsWith(a+' '))!.length+1);
  const matches=elements.filter(e=>{
    if(color&&e.color!==color[0])return false;
    return ref===e.kind||ref==='mark'||ref==='#'+e.id.toLowerCase()||
      (e.kind==='rect'&&['box','rectangle','आयत'].includes(ref))||
      (e.kind==='ellipse'&&['circle','oval','गोल','गोला','गोले','वृत्त','gola'].includes(ref))||
      (e.kind==='rect'&&['square','वर्ग'].includes(ref)&&Math.abs(e.w*BOARD_W-e.h*BOARD_H)<1)||
      (e.kind==='label'&&ref==='label '+normalize(e.text));
  });
  if(!order&&matches.length>1)throw Error('Several marks match. Say first or last, specify a color, or select one and say “it”.');
  const index=order?['first','second','third'].indexOf(order[1]):0;
  return matches[index<0?matches.length-1:index];
}

type NodeShape=Extract<DrawingElement,{kind:'rect'|'ellipse'}>;
// Clip the center ray to each shape in board coordinates. Padding is measured
// in design pixels so vertical, horizontal and diagonal arrows have equal clearance.
function connectorPath(a:NodeShape,b:NodeShape):Point[]{
  const x=a.x+a.w/2,y=a.y+a.h/2,dx=b.x+b.w/2-x,dy=b.y+b.h/2-y;
  const length=Math.hypot(dx*BOARD_W,dy*BOARD_H);
  if(!length)throw Error('Move the shapes apart first.');
  function boundary(e:NodeShape){
    const u=Math.abs(2*dx/e.w),v=Math.abs(2*dy/e.h);
    return 1/(e.kind==='rect'?Math.max(u,v):Math.hypot(u,v))+(5+(e.width??3)/2)/length;
  }
  const start=boundary(a),end=1-boundary(b);
  if((end-start)*length<16)throw Error('Move the shapes apart first.');
  return [[x+dx*start,y+dy*start],[x+dx*end,y+dy*end]];
}

function newConnector(source:DrawingScene,command:string){
  if(!command||command.length>120||INVALID_TEXT.test(command))return null;
  const phrase=normalize(command);
  const pair=/^(?:connect|draw (?:an? )?arrow from|add (?:an? )?arrow from) (.+?) to (.+)$/.exec(phrase)
    ?? /^(.+?) से (.+?) (?:तक )?तीर बनाओ$/.exec(phrase)
    ?? /^(.+?) se (.+?) (?:tak )?teer banao$/.exec(phrase);
  if(!pair)return null;
  function node(ref:string):NodeShape {
    const e=resolveMark(source.elements,ref.replace(/^the /,''));
    if(!e||(e.kind!=='rect'&&e.kind!=='ellipse'))throw Error('Name two existing circles or boxes.');
    return e;
  }
  const a=node(pair[1]),b=node(pair[2]);
  if(a.id===b.id)throw Error('Choose two different shapes.');
  const arrow=makeMark(source,'arrow',connectorPath(a,b),'ink',3);
  if(!arrow)throw Error('No more room for an arrow.');
  const result=parseDrawingScene({...source,elements:[...source.elements,
    {...arrow,startMs:drawingDurationMs(source),durationMs:800}]});
  if(!result)throw Error('This sketch is too long for another arrow.');
  return {result,nextId:arrow.id,summary:'Draw an arrow from '+a.id+' to '+b.id+'?'};
}

// Match an entire instruction. Multiple matches never fall back to the selection.
function resolveEdit(elements:DrawingElement[],selected:string|null,input:string){
  if(!input || input.length>120 || INVALID_TEXT.test(input))return null;
  const direct=parseSketchEditCommand(input);
  if(direct)return {mark:elements.find(e=>e.id===selected),op:direct};
  const s=normalize(input);
  const match=/^(make|move|rotate|delete|duplicate|remove) (?:the )?(.+)$/.exec(s);
  if(!match)return null;
  const [,verb,rest]=match;
  const single=['delete','duplicate','remove'].includes(verb);
  const parts=rest.split(' ');
  for(let i=single?parts.length:1;i<=parts.length;i++){
    const arg=parts.slice(i).join(' ');
    if(!single && (!arg || arg.startsWith('it ')))continue;
    const op=parseSketchEditCommand(single?verb:verb==='make'?'make it '+arg:verb+' '+arg);
    if(!op)continue;
    return {mark:resolveMark(elements,parts.slice(0,i).join(' ')),op};
  }
  return null;
}

function transform(mark:DrawingElement,op:Extract<SketchOperation,{kind:'resize'|'rotate'}>):DrawingElement {
  if(mark.kind==='label'){
    if(op.kind==='rotate')throw Error('Labels stay upright. Rotate a shape or stroke instead.');
    return {...mark,size:Math.round((mark.size??20)*op.factor),w:mark.w*op.factor};
  }
  // Use physical board units so quarter turns preserve lengths on a 16:9 board.
  const points:Point[]=mark.kind==='stroke'?mark.points:'x1' in mark?
    [[mark.x1,mark.y1],[mark.x2,mark.y2]]:[[mark.x,mark.y],[mark.x+mark.w,mark.y+mark.h]];
  const center=(values:number[])=>(Math.min(...values)+Math.max(...values))/2;
  const cx=center(points.map(p=>p[0])),cy=center(points.map(p=>p[1]));
  const changed=points.map(([x,y]):Point=>{
    const dx=x-cx,dy=y-cy;
    if(op.kind==='resize')return [cx+op.factor*dx,cy+op.factor*dy];
    const sign=op.clockwise?1:-1;
    return [cx-sign*dy*BOARD_H/BOARD_W,cy+sign*dx*BOARD_W/BOARD_H];
  });
  if(mark.kind==='stroke')return {...mark,points:changed};
  const [[x1,y1],[x2,y2]]=changed;
  if('x1' in mark)return {...mark,x1,y1,x2,y2};
  return {...mark,x:Math.min(x1,x2),y:Math.min(y1,y2),w:Math.abs(x1-x2),h:Math.abs(y1-y2)};
}
/** Voice and typed commands share one preview. A location names a cell of
 * the board, never an Android screen coordinate. Only a single shape fits
 * this grammar, so ambiguous dictation cannot trigger multiple edits. */
function newShape(source:DrawingScene,command:string){
  if(!command||command.length>120||INVALID_TEXT.test(command))return null;
  const phrase=normalize(command);
  const match=/^(?:draw|add) (?:an? )?(.+)$/.exec(phrase)??/^(?:एक |ek )?(.+) (?:बनाओ|banao)$/.exec(phrase);
  if(!match)return null;
  const zones:Record<string,Point>={
    'top left':[.2,.2],top:[.5,.2],'top right':[.8,.2],left:[.2,.5],center:[.5,.5],right:[.8,.5],
    'bottom left':[.2,.8],bottom:[.5,.8],'bottom right':[.8,.8],
    'ऊपर':[.5,.2],'नीचे':[.5,.8],'बीच में':[.5,.5],'बाईं ओर':[.2,.5],'दाईं ओर':[.8,.5],
  };
  let words=match[1],zone='center';
  for(const name of Object.keys(zones).sort((a,b)=>b.length-a.length)){
    const suffix=[' at the ',' in the ',' on the ',' at ',' in ',' on ',' '].find(p=>words.endsWith(p+name));
    if(suffix){zone=name;words=words.slice(0,-(suffix+name).length);break;}
    if(words.startsWith(name+' ')){zone=name;words=words.slice(name.length+1);break;}
  }
  let color:DrawingColor='blue';
  const prefix=names.flatMap(([c,aliases])=>aliases.map(alias=>({c,alias})))
    .filter(a=>words.startsWith(a.alias+' ')).sort((a,b)=>b.alias.length-a.alias.length)[0];
  if(prefix){color=prefix.c;words=words.slice(prefix.alias.length+1);}
  const shapes=[
    ['circle','गोला','वृत्त','gola'],['square','वर्ग'],['rectangle','box','आयत'],
    ['arrow','तीर','teer'],['line','रेखा','लाइन'],['triangle','त्रिभुज'],
  ];
  const i=shapes.findIndex(aliases=>aliases.includes(words));
  if(i<0)throw Error('Try “draw a blue circle at the top left” or “लाल तीर बनाओ”.');
  const [x,y]=zones[zone],dx=i<2?45/BOARD_W:.115,dy=45/BOARD_H;
  const points:Point[]=i===5?[[x,y-dy],[x+dx,y+dy],[x-dx,y+dy],[x,y-dy]]:
    i===3||i===4?[[x-dx,y],[x+dx,y]]:[[x-dx,y-dy],[x+dx,y+dy]];
  const tool=(['ellipse','rect','rect','arrow','line','pen'] as const)[i];
  const mark=makeMark(source,tool,points,color,4);
  if(!mark)throw Error('No more room for shapes on this sketch.');
  const result=parseDrawingScene({...source,elements:[...source.elements,{...mark,startMs:drawingDurationMs(source),durationMs:850}]});
  if(!result)throw Error('This sketch is too long for another mark.');
  return {result,nextId:mark.id,summary:'Add a '+color+' '+shapes[i][0]+' ('+zone+')?'};
}
export const MAX_SKETCH_COMMAND=360;
export function prepareSketchEdit(scene:DrawingScene,id:string|null,command:string):SketchEditReview{
  const source=sketchScene(scene);
  if(!source)throw Error('Check the drawing first.');
  if(!command||command.length>MAX_SKETCH_COMMAND||INVALID_TEXT.test(command))
    throw Error('Use a shorter drawing command.');
  // A sequence only adds marks. Resolve each reference against the private draft,
  // and expose a single review only after all the steps validate.
  const steps=normalize(command).split(/(?:[,।.]? (?:and then|then|phir|फिर) )/u);
  if(steps.length>1){
    if(steps.length>6)throw Error('Draw up to six shapes or arrows at a time.');
    let result=source;
    for(const step of steps){
      const addition=newConnector(result,step)??newShape(result,step);
      if(!addition)throw Error('Use only drawing or connection commands in a sequence.');
      result=addition.result;
    }
    return Object.freeze({scene,id,result,nextId:result.elements.at(-1)!.id,
      summary:'Add '+steps.length+' marks together?'});
  }
  const phrase=normalize(command), explicitCar=/^move (?:the )?car (left|right|up|down)( more)?$/.exec(phrase);
  const movement=parseSketchEditCommand(explicitCar?'move '+explicitCar[1]+(explicitCar[2]??''):phrase);
  if(movement?.kind==='move'){
    const group=moveCarSketch(source,id,movement,!!explicitCar);
    if(group)return Object.freeze({scene,id,...group});
  }
  const added=addCarWheel(source,id,normalize(command))??addCarSketch(source,normalize(command))??newConnector(source,command)??newShape(source,command);
  if(added)return Object.freeze({scene,id,...added});
  const resolved=resolveEdit(source.elements,id,command);
  if(!resolved)throw Error('Try “make the first arrow red”, “move it left”, “duplicate”, or “इसे बड़ा करो”.');
  const {mark,op}=resolved;
  if(!mark)throw Error('Select a mark on the sketch or name a matching shape.');
  if(op.kind==='delete'&&source.elements.length===1)throw Error('A sketch needs at least one mark. Add another before deleting this one.');
  const target=mark.kind+' '+mark.id;
  let nextId:string|null=mark.id;
  let summary:string;
  let elements=source.elements;
  if(op.kind==='duplicate'){
    const copy=offsetCopy(mark);
    let number=1;
    while(elements.some(e=>e.id==='copy'+number))number++;
    nextId='copy'+number;
    elements=[...elements,{...copy,id:nextId,startMs:drawingDurationMs(source)}];
    summary='Duplicate '+target+'?';
  }else if(op.kind==='delete'){
    elements=elements.filter(e=>e.id!==mark.id);nextId=null;summary='Delete '+target+'?';
  }else{
    const change=op.kind==='recolor'?{...mark,color:op.color}:op.kind==='move'?move(mark,op):transform(mark,op);
    if(change===mark||(op.kind==='recolor'&&mark.color===op.color))throw Error('That mark is already there or already using that color.');
    elements=elements.map(e=>e.id===mark.id?change:e);
    summary=op.kind==='recolor'?'Change '+target+' to '+op.color+'?':op.kind==='move'?'Move '+target+' '+op.direction+'?':
      op.kind==='resize'?'Scale '+target+' to '+Math.round(op.factor*100)+'%?':'Rotate '+target+' 90° '+(op.clockwise?'clockwise':'counterclockwise')+'?';
  }
  const result=parseDrawingScene({...source,elements});
  if(!result)throw Error('The edit cannot fit on this board.');
  return Object.freeze({scene,result,id,nextId,summary});
}
function offsetCopy(mark:DrawingElement){
  for(const direction of ['right','left','down','up'] as const){
    const copy=move(mark,{kind:'move',direction,distance:.06});
    if(copy!==mark)return copy;
  }
  throw Error('No room for a separate copy.');
}
export function isCurrentSketchEdit(
  review:SketchEditReview|null,scene:DrawingScene,id:string|null,focused:boolean,
):review is SketchEditReview {
  return !!review&&focused&&review.scene===scene&&review.id===id;
}
