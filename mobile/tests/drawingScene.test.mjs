import test from 'node:test';
import assert from 'node:assert/strict';
import {BOARD_W,BOARD_H,parseDrawingScene,drawingExamples,elementProgress,drawingPaths,visibleDrawingPaths,compileDrawingScene,drawingDurationMs} from '../src/drawingScene.ts';

const base={id:'mark',startMs:0,durationMs:1000,color:'blue'};
const line={...base,kind:'line',x1:.1,y1:.2,x2:.9,y2:.8};
const make=e=>({version:1,title:'Test board',elements:[e]});
test('built-in boards are valid, nonempty, animated and deterministic',()=>{
 for(const s of drawingExamples){
  const parsed=parseDrawingScene(s);
  assert.ok(parsed);
  assert.equal(parsed.elements.length,s.elements.length);
  assert.ok(drawingDurationMs(s)>1000);
  assert.deepEqual(compileDrawingScene(s),compileDrawingScene(parsed));
  assert.ok(compileDrawingScene(s).every(e=>e.paths?.length||e.text));
 }
});
test('element progression can rewind, seek, overlap, and clamps to exact boundaries',()=>{
 const e={...line,startMs:150};
 assert.deepEqual([1150,149,150,650,1150,2500,350,NaN].map(t=>elementProgress(e,t)),[1,0,0,.5,1,1,.2,0]);
 assert.equal(drawingDurationMs({version:1,title:'unsorted',elements:[{...line,startMs:1000},line]}),2000);
});
test('reject invalid shapes, executable fields, overflow times, and non-finite coordinates',()=>{
 for(const bad of [{...line,kind:'deviceTap'}, {...line,onFinish:'open intent'}, {...line,width:0},
   {...line,color:'url(...)'},{...line,color:'toString'},{...line,kind:'__proto__'},{...line,id:'bad key'},
   {...line,x1:Infinity},{...line,y2:'0.1'},{...line,x2:1.001},{...line,y2:-.01},{...line,durationMs:0},
   {...line,startMs:179999,durationMs:2},{...line,durationMs:10.5},{...line,id:'x'.repeat(41)},
   {...line,x1:line.x2,y1:line.y2}, {...base,kind:'rect',x:.9,y:0,w:.2,h:.2},
   {...base,kind:'label',x:.2,y:.2,w:.3,text:'bad\u202Etext'}]){
    assert.equal(parseDrawingScene(make(bad)),null);
 }
 for(const s of [{...make(line),url:'https://invalid'},{...make(line),version:2},{...make(line),elements:[]},
   {...make(line),elements:[line,line]},null,'{"version":1}'])assert.equal(parseDrawingScene(s),null);
});
test('bounds memory by geometry, label size and element count',()=>{
 const stroke={...base,kind:'stroke',points:Array.from({length:128},(_,i)=>[i/128,.5])};
 assert.equal(parseDrawingScene(make({...stroke,points:[...stroke.points,[1,1]]})),null);
 assert.equal(parseDrawingScene({...make(stroke),elements:Array.from({length:9},(_,i)=>({...stroke,id:'s'+i}))}),null);
 assert.equal(parseDrawingScene({...make(line),elements:Array.from({length:65},(_,i)=>({...line,id:'s'+i}))}),null);
 assert.equal(parseDrawingScene(make({...base,kind:'label',x:0,y:0,w:.9,text:'x'.repeat(161)})),null);
 const duplicates={...stroke,points:[[0,.5],[0,.5],[.25,.5],[.25,.5]]};
 const s=parseDrawingScene(make(duplicates));
 assert.deepEqual(s.elements[0].points,[[0,.5],[.25,.5]]);
 duplicates.points[0][0]=1;
 assert.equal(s.elements[0].points[0][0],0);
});
test('one immutable design space; shaft, ellipse and box geometry stay inside expected bounds',()=>{
 assert.deepEqual(drawingPaths(line),[[[.1*BOARD_W,.2*BOARD_H],[.9*BOARD_W,.8*BOARD_H]]]);
 const rect=drawingPaths({...base,kind:'rect',x:.25,y:.25,w:.5,h:.5})[0];
 assert.deepEqual(rect,[[160,90],[480,90],[480,270],[160,270],[160,90]]);
 const ring=drawingPaths({...base,kind:'ellipse',x:.25,y:.25,w:.5,h:.5})[0];
 assert.ok(ring.length>32);
 for(const [x,y] of ring)assert.ok(Math.abs(((x-320)/160)**2+((y-180)/90)**2-1)<1e-8);
 const arrow=drawingPaths({...line,kind:'arrow'});
 assert.equal(arrow.length,3);
 assert.deepEqual(arrow[0][1],arrow[1][0]);
 assert.deepEqual(arrow[0][1],arrow[2][0]);
});
test('stroke trimming is length-based, includes pen lifts, and supports backward seek',()=>{
 const paths=[[[0,0],[1,0],[10,0]], [[20,20],[20,30]]];
 assert.deepEqual(visibleDrawingPaths(paths,.25),[[[0,0],[1,0],[5,0]]]);
 assert.deepEqual(visibleDrawingPaths(paths,.75),[[[0,0],[1,0],[10,0]],[[20,20],[20,25]]]);
 assert.deepEqual(visibleDrawingPaths(paths,0),[]);
 assert.deepEqual(visibleDrawingPaths(paths,2),paths);
 assert.deepEqual(visibleDrawingPaths(paths,-10),[]);
 assert.deepEqual(visibleDrawingPaths(paths,NaN),[]);
});
test('label remains Unicode data; no remote media, native permissions or commands in render payload',()=>{
 const s=parseDrawingScene(make({...base,kind:'label',x:.1,y:.1,w:.8,text:'बल तथा गति\nForce → motion',size:22}));
 const [p]=compileDrawingScene(s);
 assert.equal(p.text,'बल तथा गति\nForce → motion');
 assert.deepEqual(Object.keys(p).sort(),['color','duration','id','size','start','text','w','width','x','y'].sort());
});
test('maximum validated scene fits fixed Android canvas budgets',()=>{
 const s=parseDrawingScene({...make(line),elements:Array.from({length:64},(_,i)=>({...base,id:'s'+i,kind:'ellipse',x:.123,y:.034,w:.84,h:.92}))});
 const packet=compileDrawingScene(s);
 assert.ok(JSON.stringify(packet).length<262144);
 assert.ok(packet.reduce((n,row)=>n+row.paths.flat().length,0)<=5260);
});

import {drawingDescription} from '../src/drawingDescription.ts';
test('reader exposes exact completed Unicode labels, geometric positions, and no hidden future text',()=>{
 const scene={version:1,title:'Read board',elements:[
  {...base,kind:'arrow',x1:0,y1:1,x2:1,y2:0},
  {...base,id:'label',kind:'label',startMs:1000,x:.1,y:.1,w:.5,text:'बल → गति'},
 ]};
 assert.deepEqual(drawingDescription(scene,0).rows,[]);
 assert.match(drawingDescription(scene,400).summary,/arrow pointing up and right from bottom left to top right/);
 assert.doesNotMatch(drawingDescription(scene,1499).summary,/बल/);
 assert.match(drawingDescription(scene,2000).rows[1].text,/बल → गति/);
 assert.ok(drawingDescription(scene,2000).summary.includes('2 of 2 marks complete'));
 assert.equal(drawingDescription(scene,500).rows.length,1);
});
