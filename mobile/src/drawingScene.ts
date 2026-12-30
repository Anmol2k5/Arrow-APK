// The provider describes marks, never executable code, device coordinates, or URLs.
// The authored coordinate system is normalized. Length and pen speed use the
// 640×360 design space so a diagonal's speed does not change on rotation.
export const BOARD_W = 640, BOARD_H = 360;
export const DRAWING_COLORS = {
  ink: '#203047', blue: '#1D4ED8', teal: '#0F766E',
  amber: '#92400E', rose: '#B42352', violet: '#6D28D9',
} as const;
export type DrawingColor = keyof typeof DRAWING_COLORS;
export type Point = [number, number];
type Base = {id: string; startMs: number; durationMs: number; color: DrawingColor; width?: number};
export type DrawingElement = Base & (
  | {kind: 'stroke'; points: Point[]}
  | {kind: 'line' | 'arrow'; between?:[string,string]; x1: number; y1: number; x2: number; y2: number}
  | {kind: 'rect' | 'ellipse'; x: number; y: number; w: number; h: number}
  | {kind: 'label'; x: number; y: number; w: number; text: string; size?: number}
);
export type DrawingScene = {version: 1; title: string; elements: DrawingElement[]};
export type NodeShape=Extract<DrawingElement,{kind:'rect'|'ellipse'}>;
// Clip the center ray to each shape in board coordinates. Padding is measured
// in design pixels so vertical, horizontal and diagonal arrows have equal clearance.
export function connectorPath(a:NodeShape,b:NodeShape):[Point,Point]{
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

// Deleting an endpoint explicitly leaves the existing arrow at its last valid
// position. An unrelated shape must never take over a deleted endpoint.
export function withoutDrawingMarks(elements:DrawingElement[],removed:ReadonlySet<string>):DrawingElement[] {
  return elements.filter(e=>!removed.has(e.id)).map(e=>{
    if(e.kind!=='arrow'||!e.between?.some(id=>removed.has(id)))return e;
    const {between,...independent}=e;return independent;
  });
}
const kinds = {
  stroke: ['points'], arrow: ['x1','y1','x2','y2','between'], line: ['x1','y1','x2','y2'],
  rect: ['x','y','w','h'], ellipse: ['x','y','w','h'], label: ['x','y','w','text','size'],
} as const;
const common = ['kind','id','startMs','durationMs','color','width'];
const finite = (v:unknown, lo:number, hi:number): v is number => typeof v === 'number' && Number.isFinite(v) && v >= lo && v <= hi;
const coord = (v:unknown): v is number => finite(v,0,1);
function record(v:unknown): v is Record<string,unknown> {
  if (v === null || typeof v !== 'object' || Array.isArray(v)) return false;
  const proto = Object.getPrototypeOf(v);
  return proto === Object.prototype || proto === null;
}
function only(record:Record<string,unknown>, keys:readonly string[]):boolean {
  return Object.keys(record).every(k => keys.includes(k));
}
function textOk(v:unknown,max:number): v is string {
  return typeof v === 'string' && v.length <= max && !!v.trim() &&
    !/[\u0000-\u0008\u000b-\u001f\u007f-\u009f\u202a-\u202e\u2066-\u2069]/u.test(v);
}
/** Returns a new inert value, never a reference to the provider's mutable object. */
export function parseDrawingScene(input:unknown): DrawingScene | null {
  if (!record(input) || !only(input,['version','title','elements']) || input.version !== 1 ||
    !textOk(input.title,100) || !Array.isArray(input.elements) || !input.elements.length || input.elements.length > 64) return null;
  const elements:DrawingElement[] = [], ids = new Set<string>(); let totalPoints = 0;
  for (const item of input.elements) {
    if (!record(item) || typeof item.kind !== 'string' || !Object.hasOwn(kinds,item.kind)) return null;
    const kind = item.kind as keyof typeof kinds;
    if (!only(item,[...common,...kinds[kind]]) || typeof item.id !== 'string' || !/^[A-Za-z][A-Za-z0-9_-]{0,39}$/.test(item.id) ||
      ids.has(item.id) || !finite(item.startMs,0,180000) || !Number.isInteger(item.startMs) ||
      !finite(item.durationMs,1,180000) || !Number.isInteger(item.durationMs) || item.startMs+item.durationMs>180000 ||
      typeof item.color !== 'string' || !Object.hasOwn(DRAWING_COLORS,item.color) ||
      (item.width !== undefined && !finite(item.width,1,12))) return null;
    ids.add(item.id);
    const base:Base = {id:item.id,startMs:item.startMs,durationMs:item.durationMs,color:item.color as DrawingColor};
    if (item.width !== undefined) base.width = item.width as number;
    if (kind === 'stroke') {
      if (!Array.isArray(item.points) || item.points.length < 2 || item.points.length > 128 || (totalPoints+=item.points.length)>1024) return null;
      const points:Point[] = [];
      for (const p of item.points) {
        if (!Array.isArray(p) || p.length !== 2 || !coord(p[0]) || !coord(p[1])) return null;
        if (!points.length || p[0]!==points[points.length-1][0] || p[1]!==points[points.length-1][1]) points.push([p[0],p[1]]);
      }
      if (points.length<2) return null;
      elements.push({...base,kind,points});
    } else if (kind === 'arrow' || kind === 'line') {
      if (!coord(item.x1) || !coord(item.y1) || !coord(item.x2) || !coord(item.y2) || (item.x1===item.x2 && item.y1===item.y2)) return null;
      const between=item.between;
      if(between!==undefined&&(!Array.isArray(between)||between.length!==2||between[0]===between[1]||
          between.some(v=>typeof v!=='string'||!/^[A-Za-z][A-Za-z0-9_-]{0,39}$/.test(v))))return null;
      elements.push({...base,kind,x1:item.x1,y1:item.y1,x2:item.x2,y2:item.y2,...(Array.isArray(between)?{between:[between[0],between[1]] as [string,string]}:{})});
    } else {
      if (!coord(item.x) || !coord(item.y) || !finite(item.w,0.001,1) || item.x+item.w > 1.000001 || item.y>=1) return null;
      const xyw = {x:item.x,y:item.y,w:item.w};
      if (kind === 'label') {
        if (!textOk(item.text,160) || item.text.split('\n').length>4 || (item.size!==undefined && !finite(item.size,12,40))) return null;
        elements.push({...base,kind,...xyw,text:item.text,...(item.size!==undefined?{size:item.size as number}:{})});
      } else {
        if (!finite(item.h,0.001,1) || item.y+item.h>1.000001) return null;
        elements.push({...base,kind,...xyw,h:item.h});
      }
    }
  }
  // Two passes: order is the drawing's layer order, not the dependency order.
  // Old coordinate-only arrows stay independent. New links bind by stable ID,
  // never by proximity or name (so overlap cannot pick a different target).
  if(elements.some(e=>e.kind==='arrow'&&e.between)){
    const byId=new Map(elements.map(e=>[e.id,e]));
    for(const e of elements){
      if(e.kind!=='arrow'||!e.between)continue;
      const a=byId.get(e.between[0]),b=byId.get(e.between[1]);
      if(!a||!b||(a.kind!=='rect'&&a.kind!=='ellipse')||(b.kind!=='rect'&&b.kind!=='ellipse'))return null;
      try{[[e.x1,e.y1],[e.x2,e.y2]]=connectorPath(a,b);}catch{return null;}
    }
  }
  return {version:1,title:input.title,elements};
}
export function drawingDurationMs(scene:DrawingScene): number {
  return scene.elements.reduce((m,e)=>Math.max(m,e.startMs+e.durationMs),0);
}
export function elementProgress(e:DrawingElement, timeMs:number): number {
  return Number.isFinite(timeMs)?Math.max(0,Math.min(1,(timeMs-e.startMs)/e.durationMs)):0;
}
const pixel=(x:number,y:number):Point=>[x*BOARD_W,y*BOARD_H];
export function drawingPaths(e:DrawingElement):Point[][] {
  if(e.kind==='label')return [];
  if(e.kind==='stroke')return [e.points.map(([x,y])=>pixel(x,y))];
  if(e.kind==='arrow'||e.kind==='line'){
    const a=pixel(e.x1,e.y1), b=pixel(e.x2,e.y2), dx=b[0]-a[0], dy=b[1]-a[1], d=Math.hypot(dx,dy);
    if(e.kind==='line'||d===0)return [[a,b]];
    // Wings are separate pen lifts, never a false line between endpoints.
    const len=Math.min(d*.30,10+(e.width??3)*1.25), ux=dx/d, uy=dy/d;
    const wing=(sign:number):Point=>[b[0]-ux*len-sign*uy*len*.52,b[1]-uy*len+sign*ux*len*.52];
    return [[a,b],[b,wing(1)],[b,wing(-1)]];
  }
  if(e.kind==='rect'||e.kind==='ellipse'){
    const x=e.x,y=e.y,w=e.w,h=e.h;
    if (e.kind==='rect') return [[pixel(x,y),pixel(x+w,y),pixel(x+w,y+h),pixel(x,y+h),pixel(x,y)]];
    const cx=(x+w/2)*BOARD_W,cy=(y+h/2)*BOARD_H,rx=w*BOARD_W/2,ry=h*BOARD_H/2;
    return [Array.from({length:65},(_,i)=>{ const a=i*2*Math.PI/64-Math.PI/2; return [cx+rx*Math.cos(a),cy+ry*Math.sin(a)] as Point; })];
  }
  return [];
}
export type CompiledDrawingMark = {id:string;start:number;duration:number;color:string;width:number} & (
 { paths:Point[][] } | { text:string;x:number;y:number;w:number;size:number }
);
export function compileDrawingScene(scene:DrawingScene): CompiledDrawingMark[] {
  return scene.elements.map(e=>{
    const base={id:e.id,start:e.startMs,duration:e.durationMs,color:DRAWING_COLORS[e.color],width:e.width??3};
    return e.kind==='label'
      ? {...base,text:e.text,x:e.x*BOARD_W,y:e.y*BOARD_H,w:e.w*BOARD_W,size:e.size??24}
      : {...base,paths:drawingPaths(e)};
  });
}
// Use for non-Android renderers and timeline inspection. Interpolation is by
// cumulative geometric length, not the number of recorded points.
export function visibleDrawingPaths(paths:Point[][],progress:number):Point[][] {
  const distance=(a:Point,b:Point)=>Math.hypot(b[0]-a[0],b[1]-a[1]);
  const total=paths.reduce((sum,stroke)=>sum+stroke.reduce((s,p,i)=>s+(i===0?0:distance(stroke[i-1],p)),0),0);
  let left=Number.isFinite(progress)?Math.min(1,Math.max(0,progress))*total:0;
  const out:Point[][]=[];
  for (const stroke of paths){
    if (left<=0||!stroke.length) break;
    const partial:Point[]=[stroke[0]];
    for(let i=1;i<stroke.length;i++){
      const a=stroke[i-1],b=stroke[i],len=distance(a,b);
      if(!len)continue;
      if(left<len) {const f=left/len; if(f>0)partial.push([a[0]+(b[0]-a[0])*f,a[1]+(b[1]-a[1])*f]);left=0;break;}
      partial.push(b);left-=len;
    }
    if(partial.length>1)out.push(partial);
  }
  return out;
}
export const drawingExamples: readonly DrawingScene[] = [
 {version:1,title:'How a pulley redirects force',elements:[
  {id:'support',kind:'line',color:'ink',startMs:0,durationMs:540,x1:.30,y1:.13,x2:.70,y2:.13},
  {id:'bracket',kind:'line',color:'ink',startMs:350,durationMs:380,x1:.5,y1:.13,x2:.5,y2:.34},
  {id:'pulley',kind:'ellipse',color:'violet',width:5,startMs:730,durationMs:1000,x:.43,y:.23,w:.14,h:.249},
  {id:'rope',kind:'stroke',color:'teal',startMs:1750,durationMs:1600,points:[[.43,.70],[.43,.355],[.438,.296],[.45,.263],[.475,.237],[.5,.23],[.525,.237],[.55,.263],[.563,.296],[.57,.355],[.57,.77]]},
  {id:'load',kind:'rect',color:'blue',startMs:3350,durationMs:850,x:.37,y:.70,w:.12,h:.14},
  {id:'pull',kind:'arrow',color:'rose',width:4,startMs:4100,durationMs:850,x1:.64,y1:.52,x2:.64,y2:.76},
  {id:'up',kind:'arrow',color:'blue',width:4,startMs:4300,durationMs:850,x1:.32,y1:.74,x2:.32,y2:.50},
  {id:'pullLabel',kind:'label',color:'rose',startMs:5000,durationMs:750,x:.67,y:.56,w:.30,text:'Pull down',size:21},
  {id:'riseLabel',kind:'label',color:'blue',startMs:5300,durationMs:850,x:.06,y:.56,w:.24,text:'Load rises',size:21},
 ]},
 {version:1,title:'One network request',elements:[
  {id:'client',kind:'rect',color:'teal',startMs:0,durationMs:700,x:.05,y:.32,w:.28,h:.28},
  {id:'cname',kind:'label',color:'ink',startMs:540,durationMs:550,x:.09,y:.4,w:.23,text:'Client',size:26},
  {id:'server',kind:'rect',color:'violet',startMs:900,durationMs:700,x:.67,y:.32,w:.28,h:.28},
  {id:'sname',kind:'label',color:'ink',startMs:1350,durationMs:550,x:.70,y:.4,w:.23,text:'Server',size:26},
  {id:'request',kind:'arrow',color:'blue',startMs:1920,durationMs:900,x1:.35,y1:.40,x2:.65,y2:.40},
  {id:'reply',kind:'arrow',color:'amber',startMs:2930,durationMs:900,x1:.65,y1:.52,x2:.35,y2:.52},
 ]},
];
