import test from 'node:test';
import assert from 'node:assert/strict';
import {editScene} from '../src/sceneEdits.ts';
import {drawingDurationMs} from '../src/drawingScene.ts';
import {teachingDrawingTime} from '../src/teachingPlayback.ts';
const base={startMs:0,durationMs:500,color:'ink'};
const a={...base,kind:'stroke',id:'a',points:[[0,0],[.5,.5]]};
const b={...base,kind:'label',id:'b',text:'B',x:.1,y:.3,w:.4,startMs:500};
const scene={version:1,title:'Example',elements:[a,b]};
test('edits are isolated, reversible through snapshots, and respect drawing bounds',()=>{
 assert.equal(editScene(scene,'a','left','a'),null);
 assert.equal(editScene(scene,'a','larger','a').elements[0].points[1][0],.55);
 assert.equal(editScene(scene,'b',{text:'नमस्ते'},'a').elements[1].text,'नमस्ते');
 assert.equal(b.text,'B');
 assert.equal(editScene(scene,'a',{color:'invalid'},'a'),null);
 assert.equal(editScene(editScene(scene,'a','remove','a'),'b','remove','a'),null);
});
test('second clause starts drawing at its spoken word boundary',()=>{
 for(const caption of ['A, then B','पहले क। अब ख']){
   const edited=editScene(scene,'a','sync',caption);
   assert.equal(drawingDurationMs(edited),1000);
   const t=teachingDrawingTime(caption.search(/[,।]/)+2,caption.length,1000);
   assert.equal(edited.elements[1].startMs,Math.floor(t));
 }
});
