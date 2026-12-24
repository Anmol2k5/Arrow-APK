// Adapted from Larry Wang's Freedive InkStream.kt, InkDrawing.kt and InkLine.kt
// at 5eb6c7730e2d2f37c747ce27b9c1dc9cf32da945. See THIRD_PARTY_NOTICES.md.
// Copyright (c) 2026 Larry Wang. MIT license included in Android assets.
import { BOARD_H, BOARD_W, parseDrawingScene, type DrawingScene, type DrawingElement, type Point } from './drawingScene.ts';

const colors = ['ink','rose','amber','teal','blue','violet'] as const;
const MAX_CHARS=8000, MAX_ROWS=32, MAX_POINTS=192, MAX_ROW_POINTS=24;
const invalid=()=>new Error('Invalid live ink drawing.');
export const INK_PROMPT = [
  'Illustrate the idea as a flowing hand-drawn sketch. Return ONLY {"draw":[[color,width,x,y,x,y,...],...]} with integer rows in pen order.',
  'Example {"draw":[[4,3,15,70,35,42,50,58,65,30,85,70],[2,4,18,25,24,19,30,25]]}.',
  'Square grid 0 to 100, y downward. Leave a 5 unit margin. Color 0 dark, 1 rose, 2 amber, 3 teal, 4 blue, 5 violet. Width 1 to 8.',
  'Use 6 to 20 strokes. Draw silhouette first, then details and accents. Curves smooth automatically. Repeat the first point at the end to close a loop. Use a separate two-point stroke for straight edges.',
  'Each row has 2 to 24 distinct consecutive points. At most 192 points total. No text, extra keys or markdown.',
].join('\n');

// Freedive's distance-weighted cubic tangents keep the pen smooth at uneven
// knot spacing. Sample once so preview, editing, PNG and SVG share one path.
function trace(points:Point[]):Point[] {
  const last=points.length-1, first=points[0];
  const loop=last>=3 && first[0]===points[last][0] && first[1]===points[last][1];
  const dist=(a:Point,b:Point)=>Math.hypot(b[0]-a[0],b[1]-a[1]);
  const clamp=(n:number)=>Math.max(0,Math.min(100,n));
  const fit=([x,y]:Point):Point=>[.5+(x-50)*BOARD_H/(100*BOARD_W),y/100];
  const path=[fit(first)];
  for(let i=0;i<last;i++){
    const a=points[i],b=points[i+1],len=dist(a,b);
    if(!len)throw invalid();
    const before=points[i-1]??(loop?points[last-1]:a);
    const after=points[i+2]??(loop?points[1]:b);
    const incoming=len/Math.max(1,dist(before,a)), outgoing=len/Math.max(1,dist(b,after));
    const samples=last===1?1:5;
    for(let j=1;j<=samples;j++){
      const t=j/samples,u=1-t;
      function axis(k:0|1){
        const delta=b[k]-a[k];
        const c=clamp(a[k]+(delta+(a[k]-before[k])*incoming)/6);
        const d=clamp(b[k]-(delta+(after[k]-b[k])*outgoing)/6);
        return clamp(u*u*u*a[k]+3*u*u*t*c+3*u*t*t*d+t*t*t*b[k]);
      }
      path.push(fit([axis(0),axis(1)]));
    }
  }
  return path;
}

class Page {
  private marks:DrawingElement[]=[];
  private total=0;
  private clock=0;
  add(row:number[]){
    const [color,width]=row, count=(row.length-2)/2;
    if(this.marks.length>=MAX_ROWS||count<2||count>MAX_ROW_POINTS||!Number.isInteger(count)||
      this.total+count>MAX_POINTS||color>=colors.length||width<1||width>8||
      row.some(n=>!Number.isInteger(n)||n<0||n>100))throw invalid();
    const knots:Point[]=[];
    for(let i=2;i<row.length;i+=2)knots.push([row[i],row[i+1]]);
    const points=trace(knots);
    let length=0;
    for(let i=1;i<points.length;i++){
      const a=points[i-1],b=points[i];
      length+=Math.hypot((a[0]-b[0])*BOARD_W,(a[1]-b[1])*BOARD_H);
    }
    const durationMs=Math.min(1680,Math.round(108+length*100/BOARD_H*5.2+count*8));
    this.marks.push({kind:'stroke',id:'pen'+(this.marks.length+1),color:colors[color],width,
      points,startMs:this.clock,durationMs});
    this.total+=count;
    this.clock+=durationMs;
  }
  scene(){
    const checked=parseDrawingScene({version:1,title:'Live ink sketch',elements:this.marks});
    if(!checked)throw invalid();
    return checked;
  }
}

const first=/^[ \t\r\n]*\{\s*"draw"\s*:\s*\[\s*\[/;
const next=/^\s*,\s*\[/;
const integer=/^(?:0|[1-9][0-9]{0,2})$/;

// A delta can split anywhere, including inside a coordinate. Publish at most
// one snapshot per delta. Only finish() accepts a complete single-key response.
export class InkStream {
  private page=new Page();
  private pending='';
  private prefix=first;
  private remaining=MAX_CHARS;
  private closed=false;
  private failed=false;
  feed(delta:string):DrawingScene|null {
    if(this.failed||delta.length>this.remaining||/[^\x20-\x7e\t\r\n]/.test(delta)){
      this.failed=true;
      throw invalid();
    }
    this.remaining-=delta.length;
    let changed=false;
    this.failed=true;
    for(const c of delta){
      if(c!==']'){this.pending+=c;continue;}
      if(this.closed)throw invalid();
      if(this.prefix===next && !this.pending.trim()){
        this.closed=true;
        this.pending='';
        continue;
      }
      const prefix=this.prefix.exec(this.pending);
      if(!prefix)throw invalid();
      const values=this.pending.slice(prefix[0].length).split(',');
      this.page.add(values.map(value=>{
        const token=value.trim();
        if(!integer.test(token))throw invalid();
        return Number(token);
      }));
      this.prefix=next;
      this.pending='';
      changed=true;
    }
    this.failed=false;
    return changed?this.page.scene():null;
  }
  finish():DrawingScene {
    if(this.failed||!this.closed||this.pending.trim()!=='}')throw invalid();
    return this.page.scene();
  }
}

export function parseInk(raw:string):DrawingScene {
  if(typeof raw!=='string')throw invalid();
  const parser=new InkStream();
  parser.feed(raw);
  return parser.finish();
}

// Original sample. A small sailboat passing in front of the setting sun.
export const sunsetInk = JSON.stringify({draw:[
  [2,4,57,45,54,37,56,29,62,24,70,24,77,29,79,37,76,45],
  [2,2,66,14,66,8],[2,2,82,20,87,15],[2,2,86,34,93,33],
  [3,2,7,46,21,45,31,46],[3,2,55,46,68,45,79,46,94,45],
  [0,3,39,18,39,66],[4,3,35,27,26,40,18,56,33,55,35,27],
  [1,3,44,24,54,38,66,56,44,55,44,24],
  [0,4,12,64,24,73,57,73,71,63],[0,3,12,64,71,63],
  [3,3,7,80,18,78,31,81,46,78,59,80,73,77,92,80],
  [4,2,28,88,41,86,52,88],[2,2,75,54,88,54],[2,2,80,61,86,61],
]});
