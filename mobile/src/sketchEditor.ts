import { BOARD_H, BOARD_W, DRAWING_COLORS, drawingDurationMs, drawingPaths, parseDrawingScene, withoutDrawingMarks, type DrawingColor, type DrawingElement, type DrawingScene, type Point } from './drawingScene.ts';
export type SketchTool='pen'|'line'|'arrow'|'rect'|'ellipse'|'label'|'erase';
export type SketchState={scene:DrawingScene;past:DrawingScene[];future:DrawingScene[]};
const bounded = (v:number)=>Math.max(0,Math.min(1,v));
export function blankSketch():DrawingScene{return {version:1,title:'Untitled sketch',elements:[]};}
export function sketchScene(v:unknown):DrawingScene|null{
  if(v&&typeof v==='object'&&!Array.isArray(v)&&Object.keys(v).length===3&&'version' in v&&v.version===1&&'title' in v&&
    typeof v.title==='string'&&nameSketch(v.title)===v.title&&'elements' in v&&Array.isArray(v.elements)&&!v.elements.length)
    return {version:1,title:v.title,elements:[]};
  return parseDrawingScene(v);
}
export function nameSketch(v:string):string|null{
  const name=v.trim();
  return name&&name.length<=72&&!/[\u0000-\u001f\u007f-\u009f\u202a-\u202e\u2066-\u2069\ud800-\udfff]/u.test(name)?name:null;
}
export function editor(scene=blankSketch()):SketchState{return {scene,past:[],future:[]};}
export function editSketch(h:SketchState,scene:DrawingScene):SketchState{
  const checked=sketchScene(scene);
  return !checked||JSON.stringify(checked)===JSON.stringify(h.scene)?h:{scene:checked,past:[...h.past,h.scene].slice(-20),future:[]};
}
export function undoSketch(h:SketchState):SketchState{
  const before=h.past.at(-1);
  return before?{scene:before,past:h.past.slice(0,-1),future:[h.scene,...h.future].slice(0,20)}:h;
}
export function redoSketch(h:SketchState):SketchState{
  const after=h.future[0];
  return after?{scene:after,past:[...h.past,h.scene].slice(-20),future:h.future.slice(1)}:h;
}
export function boardPoint(x:number,y:number,w:number,h:number):Point|null {
  if(![x,y,w,h].every(Number.isFinite)||w<1||h<1)return null;
  return [bounded(x/w),bounded(y/h)];
}
const pxDist=(a:Point,b:Point)=>Math.hypot((a[0]-b[0])*BOARD_W,(a[1]-b[1])*BOARD_H);
export function appendPoint(points:Point[],point:Point):Point[]{
  if(!points.length)return [point];
  if(pxDist(point,points.at(-1)!)<3)return points;
  // Downsample as you go while retaining the initial endpoint and latest tip.
  if(points.length>=128)return [...points.filter((_,i)=>i%2===0),point];
  return [...points,point];
}
export function makeMark(scene:DrawingScene,tool:Exclude<SketchTool,'erase'>,points:Point[],color:DrawingColor,width:number,label=''):DrawingElement|null{
  if(!points.length||scene.elements.length>=64)return null;
  const used=new Set(scene.elements.map(e=>e.id));
  let n=1;while(used.has('ink'+n))n++;
  const start=Math.min(179_000,drawingDurationMs(scene)),durationMs=Math.max(250,Math.min(1000,points.length*24));
  const base={id:'ink'+n,startMs:start,durationMs,color,width};
  const [x1,y1]=points[0],[x2,y2]=points.at(-1)!;
  let mark:DrawingElement;
  if(tool==='pen'){
    let path=points;
    if(path.length<2) path=[path[0],[x1<.999?x1+.001:x1-.001,y1]];
    mark={...base,kind:'stroke',points:path};
  }else if(tool==='label'){
    const words=label.trim();if(!words)return null;
    const x=Math.min(x1,.82),y=Math.min(y1,.91);
    mark={...base,kind:tool,x,y,w:Math.min(.38,1-x),text:words,size:24};
  }else if(pxDist(points[0],points.at(-1)!)<4)return null;
  else if(tool==='arrow'||tool==='line')mark={...base,kind:tool,x1,y1,x2,y2};
  else {
    if(x1===x2||y1===y2)return null;
    mark={...base,kind:tool,x:Math.min(x1,x2),y:Math.min(y1,y2),w:Math.abs(x2-x1),h:Math.abs(y2-y1)};
  }
  const merged=parseDrawingScene({...scene,elements:[...scene.elements,mark]});
  return merged?.elements.at(-1)??null;
}
function pointSegment(x:number,y:number,a:Point,b:Point){
  const dx=b[0]-a[0],dy=b[1]-a[1],n=dx*dx+dy*dy;
  const t=n?bounded(((x-a[0])*dx+(y-a[1])*dy)/n):0;
  return Math.hypot(a[0]+t*dx-x,a[1]+t*dy-y);
}
export function eraseSketch(scene:DrawingScene,path:Point[]):DrawingScene{
  const erased=new Set<string>();
  for(const [px,py] of path){
    const x=px*BOARD_W,y=py*BOARD_H;
    const mark=scene.elements.findLast(e=>{
      if(erased.has(e.id))return false;
      if(e.kind==='label'){const size=e.size??24;return x>=e.x*BOARD_W-8&&x<=(e.x+e.w)*BOARD_W+8&&y>=e.y*BOARD_H-10&&y<=e.y*BOARD_H+size*3;}
      return drawingPaths(e).some(row=>row.some((p,j)=>j>0&&pointSegment(x,y,row[j-1],p)<Math.max(12,(e.width??3)*2)));
    });
    if(mark)erased.add(mark.id);
  }
  return erased.size?{...scene,elements:withoutDrawingMarks(scene.elements,erased)}:scene;
}
export const brushColors=Object.keys(DRAWING_COLORS) as DrawingColor[];

/** Hit the frontmost rendered object. Also allow a tap inside a closed editable shape. */
export function selectSketchMark(scene:DrawingScene, at:Point):string|null {
  if(!at.every(v=>Number.isFinite(v)&&v>=0&&v<=1))return null;
  const [x,y]=at;
  for(const e of [...scene.elements].reverse()){
    if(e.kind==='rect'&&x>=e.x&&x<=e.x+e.w&&y>=e.y&&y<=e.y+e.h)return e.id;
    if(e.kind==='ellipse'&&((x-e.x-e.w/2)/(e.w/2))**2+((y-e.y-e.h/2)/(e.h/2))**2<=1)return e.id;
    if(eraseSketch({...scene,elements:[e]},[at]).elements.length===0)return e.id;
  }
  return null;
}
/** Stacking order is independent of replay time and survives save/export. */
export function stackMark(scene:DrawingScene,id:string,front:boolean):DrawingScene {
  const index=scene.elements.findIndex(e=>e.id===id);
  if(index<0||index===(front?scene.elements.length-1:0))return scene;
  const rest=scene.elements.filter(e=>e.id!==id),mark=scene.elements[index];
  return {...scene,elements:front?[...rest,mark]:[mark,...rest]};
}
/** One corner-cutting pass in normalized coordinates. Preserve endpoints + point budget. */
export function smoothPen(input:Point[]):Point[]{
  if(input.length<3)return input;
  const pts=input.length<=64?input: Array.from({length:64},(_,i)=>input[Math.round(i*(input.length-1)/63)]);
  const out:Point[]=[pts[0]];
  for(let i=1;i<pts.length;i++){
    const [x,y]=pts[i-1],[u,v]=pts[i];
    out.push([.75*x+.25*u,.75*y+.25*v],[.25*x+.75*u,.25*y+.75*v]);
  }
  return [...out,pts[pts.length-1]];
}

/** A viewport never changes artwork coordinates or what is exported. */
export type SketchViewport={zoom:1|2|4;left:number;top:number};
export const fullBoard:SketchViewport={zoom:1,left:0,top:0};
export function panBoard(v:SketchViewport,dx:number,dy:number):SketchViewport {
  const limit=1-1/v.zoom;
  if(!Number.isFinite(dx)||!Number.isFinite(dy))return v;
  return {...v,left:Math.min(limit,Math.max(0,v.left+dx)),top:Math.min(limit,Math.max(0,v.top+dy))};
}
export function zoomBoard(v:SketchViewport,zoom:SketchViewport['zoom']):SketchViewport{
  const shift=.5/v.zoom-.5/zoom;
  return panBoard({zoom,left:v.left,top:v.top},shift,shift);
}
export function viewToBoard(v:SketchViewport,p:Point):Point {
  return [bounded(v.left+p[0]/v.zoom),bounded(v.top+p[1]/v.zoom)];
}

const offsetClamp=(delta:number,low:number,high:number)=>Math.min(high,Math.max(low,delta));
export function translateMark(e:DrawingElement, deltaX:number, deltaY:number):DrawingElement {
  if(!Number.isFinite(deltaX)||!Number.isFinite(deltaY))return e;
  let left=0, right=1, top=0, bottom=1;
  if(e.kind==='stroke'){
    left=Math.min(...e.points.map(p=>p[0]));right=Math.max(...e.points.map(p=>p[0]));
    top=Math.min(...e.points.map(p=>p[1]));bottom=Math.max(...e.points.map(p=>p[1]));
  }else if(e.kind==='line'||e.kind==='arrow'){
    left=Math.min(e.x1,e.x2);right=Math.max(e.x1,e.x2);top=Math.min(e.y1,e.y2);bottom=Math.max(e.y1,e.y2);
  }else if(e.kind==='rect'||e.kind==='ellipse'||e.kind==='label'){
    left=e.x;right=e.x+e.w;top=e.y;bottom=e.y+('h' in e?e.h:.08);
  }
  const dx=offsetClamp(deltaX,-left,Math.max(0,1-right));
  const dy=offsetClamp(deltaY,-top,Math.max(0,1-bottom));
  if(dx===0&&dy===0)return e;
  if(e.kind==='stroke')return {...e,points:e.points.map(p=>[bounded(p[0]+dx),bounded(p[1]+dy)] as Point)};
  if(e.kind==='line'||e.kind==='arrow'){
    const {between,...independent}=e;return {...independent,x1:bounded(e.x1+dx),x2:bounded(e.x2+dx),y1:bounded(e.y1+dy),y2:bounded(e.y2+dy)};
  }
  if(e.kind==='rect'||e.kind==='ellipse'||e.kind==='label')return {...e,x:bounded(e.x+dx),y:bounded(e.y+dy)};
  return e;
}

/** Always derive the preview from the grant scene, so reversing at an edge never drifts. */
export function dragSketch(scene:DrawingScene,id:string|null,points:Point[],zoom:number):DrawingScene {
  const from=points[0],to=points.at(-1);
  if(!id||!from||!to||pxDist(from,to)*zoom<6)return scene;
  const mark=scene.elements.find(e=>e.id===id);
  if(!mark)return scene;
  const moved=translateMark(mark,to[0]-from[0],to[1]-from[1]);
  if(moved===mark)return scene;
  const next={...scene,elements:scene.elements.map(e=>e===mark?moved:e)};
  return scene.elements.some(e=>e.kind==='arrow'&&e.between)?parseDrawingScene(next)??scene:next;
}
