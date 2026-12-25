// Local geometry conversion; no network, screenshot or inference of hidden surfaces.
// Closed boxes/ovals and strictly convex closed pen loops become extrusions. Other
// lines stay lines (including concave outlines; never "fill" them by inventing a hull).
import {BOARD_W,BOARD_H,DRAWING_COLORS,drawingPaths,parseDrawingScene,type Point} from './drawingScene.ts';
import {sceneProfile,validateScene,type UniversalNode,type UniversalScene,type Vec3} from './universalScene.ts';

const UNIT=1/64, EPS=.00001;
export type ReliefBuild={scene:UniversalScene;converted:number;omittedLabels:number;solids:number;lineMarks:number};
const fail=(message:string):never=>{throw new Error(message);};
function distance(p:Point,a:Point,b:Point){
 const dx=b[0]-a[0],dy=b[1]-a[1],l=dx*dx+dy*dy;
 const t=l===0?0:Math.max(0,Math.min(1,((p[0]-a[0])*dx+(p[1]-a[1])*dy)/l));
 return Math.hypot(p[0]-a[0]-t*dx,p[1]-a[1]-t*dy);
}
/** Bounded Douglas–Peucker in isotropic design pixels, preserving the authored endpoints. */
function simplify(points:Point[],tolerance=.7):Point[]{
 if(points.length<3)return points;
 let split=0,far=tolerance;
 for(let i=1;i<points.length-1;i++){const d=distance(points[i],points[0],points.at(-1)!);if(d>far){far=d;split=i;}}
 if(!split)return [points[0],points.at(-1)!];
 return [...simplify(points.slice(0,split+1),tolerance).slice(0,-1),...simplify(points.slice(split),tolerance)];
}
const caption=[
 ['Observe the front. Closed shapes have depth, while open pen lines remain raised strokes. This is a relief, not a reconstruction of unseen surfaces.','सामने से देखें। बंद आकृतियों में गहराई है और खुली रेखाएँ उभरी हुई हैं। यह उभार है, छिपी सतहों का अनुमान नहीं।'],
 ['Orbit to see the depth. Select one component to change its colour, rotate it, or move it without changing the original sketch.','गहराई देखने के लिए मॉडल घुमाएँ। किसी हिस्से को चुनकर उसका रंग, स्थान या दिशा बदलें। मूल स्केच नहीं बदलेगा।'],
];
export function reliefTranslation(scene:UniversalScene,step:number,hi:boolean){
 const pair=scene.id.startsWith('sketchRelief-')?caption[step]:scene.id.startsWith('sketchTurn-')?turnLesson[step]:undefined;
 return pair?.includes(scene.steps?.[step]?.caption??'')?pair[hi?1:0]:undefined;
}
export function sketchToRelief(source:unknown,budget:number,selected?:string):ReliefBuild{
 const src=parseDrawingScene(source);if(!src)return fail('Draw a shape or a line first.');
 if(![96,256,512].includes(budget))return fail('The device geometry budget is unavailable.');
 const marks=selected!==undefined?src.elements.filter(e=>e.id===selected):src.elements;
 if(!marks.length)return fail('The selected mark is no longer on this drawing.');
 const nodes:UniversalNode[]=[],groups:NonNullable<UniversalScene['groups']>=[];
 let solids=0,lineMarks=0,converted=0,omittedLabels=0;
 for(const [ordinal,mark] of marks.entries()){
  if(mark.kind==='label'){omittedLabels++;continue;}
  // Preserve 2D stacking order when filled outlines overlap. Each surface is at
  // a distinct depth; the order survives GLB export without GPU z-fighting.
  const stepZ=.019,thickness=.20,front=.20+ordinal*stepZ,ids:string[]=[];
  const centre=(x:number,y:number,z:number):Vec3=>[(x-BOARD_W/2)*UNIT,(BOARD_H/2-y)*UNIT,z];
  const emit=(shape:UniversalNode['shape'],pos:Vec3,scale:Vec3,rotation:Vec3=[0,0,0],profile?:Point[])=>{
   if(nodes.length>=budget)return fail('This relief exceeds the device part limit. Select one mark or simplify the sketch.');
   const id='mark'+(ordinal+1)+'p'+(ids.length+1);
   nodes.push({id,name:mark.kind+' '+(ordinal+1)+(ids.length?' segment '+(ids.length+1):''),shape,position:pos,scale,rotation,
    color:DRAWING_COLORS[mark.color],finish:'matte',visible:true,opacity:1,...(profile?{profile}:{})});ids.push(id);
  };
  if(mark.kind==='rect'||mark.kind==='ellipse'){
   const w=mark.w*BOARD_W*UNIT,h=mark.h*BOARD_H*UNIT;
   const pos=centre((mark.x+mark.w/2)*BOARD_W,(mark.y+mark.h/2)*BOARD_H,front-thickness/2);
   if(mark.kind==='rect')emit('box',pos,[w,h,thickness]);else emit('cylinder',pos,[w,thickness,h],[90,0,0]); solids++;
  }else{
   const paths=drawingPaths(mark);
   let filled=false;
   if(mark.kind==='stroke'){
    const raw=paths[0],first=raw[0],last=raw.at(-1)!;
    // Only deliberately closed loops; a drawing ending near its beginning is
    // not permission to bridge an open shape with invented geometry.
    if(Math.hypot(first[0]-last[0],first[1]-last[1])<=EPS){
     const points=simplify(raw).slice(0,-1);
     const xs=points.map(p=>p[0]),ys=points.map(p=>p[1]),l=Math.min(...xs),t=Math.min(...ys),w=Math.max(...xs)-l,h=Math.max(...ys)-t;
     if(points.length>=3&&points.length<=16&&w>=1&&h>=1){
      const profile:Point[]=points.map(([x,y])=>[(x-l)/w-.5,.5-(y-t)/h]);
      let area=0;for(let i=0;i<profile.length;i++){const [a,b]=profile[i],[c,d]=profile[(i+1)%profile.length];area+=a*d-c*b;}
      if(area<0)profile.reverse();
      let validated:Point[]|undefined;
      try{validated=sceneProfile('extrusion',profile);}catch{/* A concave/self-crossing loop stays a polyline. */}
      if(validated){emit('extrusion',centre(l+w/2,t+h/2,front-thickness/2),[w*UNIT,h*UNIT,thickness],[0,0,0],validated);filled=true;solids++;}
     }
    }
   }
   if(!filled){
    const d=(mark.width??3)*UNIT,top=front-d/2;
    for(const path of paths){const pts=simplify(path);
     for(let j=1;j<pts.length;j++){
      const [ax,ay]=pts[j-1],[bx,by]=pts[j],dx=(bx-ax)*UNIT,dy=(ay-by)*UNIT,length=Math.hypot(dx,dy);
      if(length<.001)continue;
      emit('cylinder',centre((ax+bx)/2,(ay+by)/2,top),[d,length,d],[0,0,Math.atan2(-dx,dy)*180/Math.PI]);
     }
    }
    if(!ids.length)return fail('A line is too short to become a 3D part. Enlarge it or select another mark.');
    if(ids.length>=2)groups.push({id:'stroke'+(ordinal+1),name:'Drawing mark '+(ordinal+1),members:ids});
    lineMarks++;
   }
  }
  converted++;
 }
 if(!nodes.length)return fail('Text labels stay on the 2D board. Select a shape or stroke to make a relief.');
 // Derived solely from public geometry; do not copy the drawing title, text
 // labels or raw user-chosen IDs into external model context or exported names.
 let hash=2166136261;for(const c of JSON.stringify(nodes))hash=Math.imul(hash^c.charCodeAt(0),16777619);
 const scene=validateScene({version:1,id:'sketchRelief-'+(hash>>>0).toString(36),title:'Editable sketch relief',nodes,
  ...(groups.length?{groups}:{}),steps:[{caption:caption[0][0],targets:nodes.slice(0,8).map(n=>n.id)},{caption:caption[1][0],targets:[nodes.at(-1)!.id]}]},budget);
 return {scene,converted,omittedLabels,solids,lineMarks};
}

const turnLesson=[
 ['The vertical guide is the axis. Each point’s distance from it becomes the radius of a horizontal ring; turning the whole outline makes this solid.',
  'खड़ी रेखा घूर्णन अक्ष है। हर बिंदु की अक्ष से दूरी एक क्षैतिज घेरे की त्रिज्या है। पूरी रूपरेखा घुमाने से यह ठोस बनता है।'],
 ['Orbit the solid to inspect the silhouette. A larger distance from the axis makes that ring wider. The ends are capped; no hollow interior has been inferred.',
  'आकृति को घुमाकर उसकी रूपरेखा देखें। अक्ष से दूरी बढ़ने पर उस स्थान का घेरा चौड़ा होगा। सिरे बंद हैं; भीतर का खोखलापन नहीं माना गया है।'],
];
/** Revolve exactly one user-selected height-monotone radius profile around the visible
 * vertical centre of the 2D board. Never revolve text, disconnected arrows or crossings. */
export function revolveSketchProfile(source:unknown,budget:number,id:string):UniversalScene{
 const src=parseDrawingScene(source),mark=src?.elements.find(e=>e.id===id);
 if(!mark||!['line','stroke'].includes(mark.kind))return fail('Select one open pen stroke or line for the side profile.');
 if(![96,256,512].includes(budget))return fail('The device geometry budget is unavailable.');
 const paths=drawingPaths(mark),raw=paths[0];
 if(paths.length!==1||!raw||raw.length<2)return fail('Choose one connected outline.');
 const mid=BOARD_W/2,first=raw[0],last=raw.at(-1)!;
 if(raw.some(([x])=>x<mid-EPS)&&raw.some(([x])=>x>mid+EPS))return fail('Draw on one side of the centreline. A crossing has no unique radius.');
 const forward=last[1]<first[1]?raw:raw.toReversed();
 for(let i=1;i<forward.length;i++)if(forward[i][1]>forward[i-1][1]+.7)return fail('Use one open outline from bottom to top, without doubling back.');
 const pts=simplify(forward),bottom=pts[0][1],top=pts.at(-1)![1],height=bottom-top;
 const radii=pts.map(([x])=>Math.abs(x-mid)),r=Math.max(...radii);
 if(pts.length<2||pts.length>16||height<2||r<1)return fail('Use a taller, simpler profile with 2–16 corners away from the axis.');
 const profile:Point[]=pts.map((p,i)=>[radii[i]/(2*r),(bottom-p[1])/height-.5]);
 try{sceneProfile('lathe',profile);}catch{return fail('The profile needs steadily increasing height and no interior crossings or flat steps.');}
 const node:UniversalNode={id:'turnedBody',name:'Turned solid',shape:'lathe',profile,
  color:DRAWING_COLORS[mark.color],finish:'matte',visible:true,opacity:1,
  position:[0,(BOARD_H/2-(bottom+top)/2)*UNIT,0],rotation:[0,0,0],scale:[2*r*UNIT,height*UNIT,2*r*UNIT]};
 let hash=2166136261;for(const c of JSON.stringify(node))hash=Math.imul(hash^c.charCodeAt(0),16777619);
 return validateScene({version:1,id:'sketchTurn-'+(hash>>>0).toString(36),title:'Turned sketch profile',nodes:[node],
  steps:turnLesson.map(pair=>({caption:pair[0],targets:[node.id]}))},budget);
}
