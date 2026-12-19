import type {DrawingColor,DrawingElement, DrawingScene} from './drawingScene';
const name:Record<DrawingColor,string>={ink:'Dark',blue:'Blue',teal:'Teal',amber:'Amber',rose:'Rose',violet:'Violet'};
function zone(x:number,y:number){
  const col=x<1/3?'left':x>2/3?'right':'center',row=y<1/3?'top':y>2/3?'bottom':'middle';
  return col==='center'&&row==='middle'?'center':row+' '+col;
}
function direction(x:number,y:number):string {
  // Use the design page aspect ratio: the same vector on the screen, not on a square.
  const dirs=['right','down and right','down','down and left','left','up and left','up','up and right'];
  return dirs[(Math.round(Math.atan2(y*360,x*640)/(Math.PI/4))+8)%8];
}
function describe(e:DrawingElement,done:boolean):string{
  const ink=name[e.color], status=done?'':' (appearing)';
  if(e.kind==='label')return done?'Label at '+zone(e.x+e.w/2,e.y)+': '+e.text:'Label appearing at '+zone(e.x+e.w/2,e.y)+'.';
  if(e.kind==='line'||e.kind==='arrow'){
    const noun=e.kind==='arrow'?' arrow pointing ':' line going ';
    return ink+noun+direction(e.x2-e.x1,e.y2-e.y1)+' from '+zone(e.x1,e.y1)+' to '+zone(e.x2,e.y2)+status+'.';
  }
  if(e.kind==='rect'||e.kind==='ellipse'){
    return ink+(e.kind==='rect'?' rectangle':' oval')+' at '+zone(e.x+e.w/2,e.y+e.h/2)+status+'.';
  }
  if(e.kind==='stroke'){
    const from=e.points[0],to=e.points[e.points.length-1];
    return ink+' freehand stroke from '+zone(...from)+' to '+zone(...to)+status+'.';
  }
  return '';
}
/** Describes only ink already revealed; no spoilers from hidden future labels. */
export function drawingDescription(scene:DrawingScene,timeMs:number){
  const t=Number.isFinite(timeMs)?timeMs:0;
  const rows=scene.elements.filter(e=>t>e.startMs).map(e=>({
    id:e.id,done:t>=e.startMs+e.durationMs,text:describe(e,t>=e.startMs+e.durationMs),
  }));
  const complete=rows.filter(r=>r.done).length;
  return {rows,summary:scene.title+'. '+complete+' of '+scene.elements.length+' marks complete.'+
    (rows.length?' '+rows[rows.length-1].text:' No marks visible yet.')};
}
