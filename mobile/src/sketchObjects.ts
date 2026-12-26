// A small offline composition for a recognizable side-view car. Marks remain
// ordinary editable vector geometry, not a raster, remote request or hidden group.
import {translateMark} from './sketchEditor.ts';
import {BOARD_H,BOARD_W,drawingDurationMs,drawingPaths,parseDrawingScene,type DrawingColor,type DrawingElement,type DrawingScene,type Point} from './drawingScene.ts';

type Result={result:DrawingScene;nextId:string;summary:string};
const carId=/^(car[1-9][0-9]*)-(?:body|window-front|window-rear|door|light-front|light-rear|wheel-[1-3]|hub-[1-3])$/;
const isEllipse=(e:DrawingElement|undefined):e is Extract<DrawingElement,{kind:'rect'|'ellipse'}>=>e?.kind==='ellipse';
const startFor=(source:DrawingScene)=>drawingDurationMs(source);
function finish(source:DrawingScene,marks:DrawingElement[],nextId:string,summary:string):Result{
  const result=parseDrawingScene({...source,elements:[...source.elements,...marks]});
  if(!result)throw Error('This sketch is too full, or the new shape does not fit.');
  return {result,nextId,summary};
}
function prefixFor(source:DrawingScene,id:string|null):string{
  const ids=source.elements.filter(e=>e.kind==='stroke'&&/^car[1-9][0-9]*-body$/.test(e.id)).map(e=>e.id.slice(0,-5));
  const selected=id&&carId.exec(id)?.[1];
  if(selected&&ids.includes(selected))return selected;
  if(ids.length!==1)throw Error(ids.length?'Select the car you want to edit.':'Draw a car first.');
  if(id&&!selected)throw Error('Select the car rather than another object.');
  return ids[0];
}
export function addCarSketch(source:DrawingScene,phrase:string,color:DrawingColor='blue'):Result|null{
  const match=/^(?:draw|add) (?:an? )?car(?: (?:at|on|in)(?: the)? (left|center|right))?$/.exec(phrase);
  if(!match&&!['car banao','gaadi banao','गाड़ी बनाओ','कार बनाओ'].includes(phrase))return null;
  if(source.elements.length&&!match?.[1])throw Error('Choose a location: draw a car on the left, center, or right.');
  const x=match?.[1]==='left'?.22:match?.[1]==='right'?.78:.5, y=.54;
  // Width 220px and each tire a true 30px-diameter circle in design coordinates.
  const p=(dx:number,dy:number):Point=>[x+dx/BOARD_W,y+dy/BOARD_H];
  let n=1;while(source.elements.some(e=>e.id.startsWith('car'+n+'-')))n++;
  const prefix='car'+n;const marks:DrawingElement[]=[];let time=startFor(source);
  const base=(suffix:string,c:DrawingColor,width=3,durationMs=420)=>{
    const mark={id:prefix+'-'+suffix,color:c,width,startMs:time,durationMs};time+=durationMs;return mark;
  };
  const stroke=(suffix:string,points:Point[],c:DrawingColor,width=3)=>marks.push({...base(suffix,c,width),kind:'stroke',points});
  const line=(suffix:string,a:Point,b:Point,c:DrawingColor)=>marks.push({...base(suffix,c,2),kind:'line',x1:a[0],y1:a[1],x2:b[0],y2:b[1]});
  stroke('body',[p(-110,12),p(-106,-13),p(-74,-23),p(-48,-56),p(24,-56),p(60,-23),p(102,-13),p(110,12),p(100,25),p(-100,25),p(-110,12)],color,5);
  stroke('window-rear',[p(-66,-22),p(-43,-48),p(-19,-48),p(-19,-22),p(-66,-22)],'ink',2);
  stroke('window-front',[p(-12,-48),p(21,-48),p(48,-22),p(-12,-22),p(-12,-48)],'ink',2);
  line('door',p(-15,-17),p(-15,20),'ink');line('light-rear',p(-106,-2),p(-92,-2),'rose');line('light-front',p(89,-4),p(105,-4),'amber');
  for(const [index,dx] of [[1,-66],[2,66]] as const){
    for(const [suffix,r] of [['wheel',15],['hub',6]] as const){const [left,top]=p(dx-r,25-r);marks.push({...base(suffix+'-'+index,'ink',suffix==='wheel'?4:2),kind:'ellipse',x:left,y:top,w:2*r/BOARD_W,h:2*r/BOARD_H});}
  }
  return finish(source,marks,prefix+'-body','Draw an editable car at the '+(match?.[1]??'center')+'?');
}
export function addCarWheel(source:DrawingScene,selected:string|null,phrase:string):Result|null {
  if(!['add another wheel','add a third wheel','add one more wheel','ek aur wheel lagao','एक और पहिया लगाओ'].includes(phrase))return null;
  const prefix=prefixFor(source,selected);
  const a=source.elements.find(e=>e.id===prefix+'-wheel-1'),b=source.elements.find(e=>e.id===prefix+'-wheel-2');
  if(!isEllipse(a)||!isEllipse(b)||source.elements.some(e=>e.id===prefix+'-wheel-3'||e.id===prefix+'-hub-3'))throw Error('The car needs two original wheels and no existing third wheel.');
  // Do not guess after independently transformed wheels or coincident targets.
  if(Math.abs(a.y-b.y)>1e-6||Math.abs(a.w-b.w)>1e-6||Math.abs(a.h-b.h)>1e-6||Math.abs(a.x-b.x)<3*a.w)throw Error('Align the original wheels before adding a third.');
  const x=(a.x+b.x)/2, y=a.y, time=startFor(source), id=prefix+'-wheel-3';
  const wheel:DrawingElement={...a,id,x,startMs:time,durationMs:450};
  const hub:DrawingElement={...a,id:prefix+'-hub-3',x:x+.3*a.w,y:y+.3*a.h,w:.4*a.w,h:.4*a.h,width:2,startMs:time+450,durationMs:320};
  return finish(source,[wheel,hub],id,'Add a third wheel between the two existing wheels?');
}

// A selected body represents the composed illustration for movement; explicitly
// selecting a wheel still edits just that single mark. Use one globally clipped
// translation, so no independent edge clamp can distort the assembly.
export function moveCarSketch(source:DrawingScene,selected:string|null,move:{direction:'left'|'right'|'up'|'down';distance:number},explicit=false):Result|null{
  if(!explicit&&!selected?.match(/^car[1-9][0-9]*-body$/))return null;
  const prefix=prefixFor(source,selected),members=source.elements.filter(e=>carId.exec(e.id)?.[1]===prefix);
  const points=members.flatMap(e=>drawingPaths(e).flat());
  if(!points.length)throw Error('This car has no movable marks.');
  const left=Math.min(...points.map(p=>p[0]/BOARD_W)),right=Math.max(...points.map(p=>p[0]/BOARD_W));
  const top=Math.min(...points.map(p=>p[1]/BOARD_H)),bottom=Math.max(...points.map(p=>p[1]/BOARD_H));
  const rawX=move.direction==='left'?-move.distance:move.direction==='right'?move.distance:0;
  const rawY=move.direction==='up'?-move.distance:move.direction==='down'?move.distance:0;
  const dx=Math.max(-left,Math.min(1-right,rawX)),dy=Math.max(-top,Math.min(1-bottom,rawY));
  if(Math.abs(dx)+Math.abs(dy)<1e-8)throw Error('The car is already at the edge of the board.');
  const result=parseDrawingScene({...source,elements:source.elements.map(e=>members.includes(e)?translateMark(e,dx,dy):e)});
  if(!result)throw Error('The car does not fit after moving.');
  return {result,nextId:prefix+'-body',summary:'Move the entire car '+move.direction+'?'};
}
