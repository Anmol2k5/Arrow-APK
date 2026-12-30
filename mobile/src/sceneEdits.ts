import {drawingDurationMs,parseDrawingScene,withoutDrawingMarks,type DrawingColor,type DrawingScene,type DrawingElement} from './drawingScene.ts';

export type Edit = 'left'|'right'|'up'|'down'|'remove'|'larger'|'smaller'|'sync'|{color:DrawingColor}|{text:string};

function transform(e:DrawingElement,edit:Edit):DrawingElement{
  if(typeof edit==='object')return 'color' in edit?{...e,color:edit.color}:e.kind==='label'?{...e,text:edit.text}:e;
  const dx=edit==='left'?-.02:edit==='right'?.02:0;
  const dy=edit==='up'?-.02:edit==='down'?.02:0;
  const scale=edit==='larger'?1.1:edit==='smaller'?1/1.1:1;
  if(e.kind==='stroke'){
    const [ox,oy]=e.points[0];
    return {...e,points:e.points.map(([x,y])=>[ox+(x-ox)*scale+dx,oy+(y-oy)*scale+dy])};
  }
  if('x1' in e){const {between,...independent}=e;return {...independent,x1:e.x1+dx,y1:e.y1+dy,x2:e.x1+(e.x2-e.x1)*scale+dx,y2:e.y1+(e.y2-e.y1)*scale+dy};}
  const box={x:e.x+dx,y:e.y+dy,w:e.w*scale};
  if(e.kind==='label')return {...e,...box,...(scale===1?{}:{size:(e.size??20)*scale})};
  return {...e,...box,h:e.h*scale};
}

// Keep the duration fixed so narration word ranges map to the same timeline after editing.
export function editScene(scene:DrawingScene,id:string,edit:Edit,caption:string):DrawingScene|null {
  if(!scene.elements.some(e=>e.id===id))return null;
  let elements=scene.elements;
  if(edit==='sync'){
    const beats=[...caption.matchAll(/[^,;.!?।\n\s][^,;.!?।\n]*/gu)].map(m=>m.index!);
    if(!beats.length)return null;
    const duration=Math.max(drawingDurationMs(scene),elements.length*100);
    const ordered=[...elements].sort((a,b)=>a.startMs-b.startMs);
    // Split each spoken clause among its objects. Leave draw order unchanged.
    const groups=Math.min(beats.length,ordered.length);
    const times=ordered.map((_,i)=>{
      const group=Math.floor(i*groups/ordered.length);
      const first=Math.ceil(group*ordered.length/groups),last=Math.ceil((group+1)*ordered.length/groups);
      const start=beats[Math.floor(group*beats.length/groups)];
      const end=beats[Math.floor((group+1)*beats.length/groups)]??caption.length;
      return Math.floor(duration*(start+(end-start)*(i-first)/(last-first))/caption.length);
    });
    elements=elements.map(e=>{
      const i=ordered.indexOf(e);
      return {...e,startMs:times[i],durationMs:(times[i+1]??duration)-times[i]};
    });
  }else if(edit==='remove')elements=withoutDrawingMarks(elements,new Set([id]));
  else elements=elements.map(e=>e.id===id?transform(e,edit):e);
  return parseDrawingScene({...scene,elements});
}
