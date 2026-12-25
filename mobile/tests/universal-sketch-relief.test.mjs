import test from 'node:test';
import assert from 'node:assert/strict';
import {drawingExamples} from '../src/drawingScene.ts';
import {sketchToRelief} from '../src/sketchRelief.ts';
import {localizedLessonCaption} from '../src/universalLessons.ts';
import {applySceneCommand,createSceneHistory} from '../src/universalEdits.ts';
import {validateScene} from '../src/universalScene.ts';
const mark=(kind,id,geom)=>({kind,id,color:'teal',durationMs:100,startMs:0,...geom});
const page=(...elements)=>({version:1,title:'Private guest title',elements});
const rect=mark('rect','secretRect',{x:.1,y:.2,w:.2,h:.4});
const oval=mark('ellipse','oval1',{x:.1,y:.2,w:.2,h:.4});
const label=mark('label','label1',{x:.1,y:.2,w:.2,text:'My private annotation'});
const stroke=points=>mark('stroke','ink1',{points});
test('whole sketch conversion preserves 16:9 position, colour, drawing order and edits only the 3D copy',()=>{
 const s=page(rect,oval,label),old=JSON.stringify(s),res=sketchToRelief(s,96);
 const [a,b]=res.scene.nodes;assert.deepEqual([a.shape,b.shape],['box','cylinder']);assert.deepEqual(b.rotation,[90,0,0]);assert.equal(a.scale[0],2);assert.equal(a.scale[1],2.25);assert.equal(a.scale[2],b.scale[1]);assert.equal(a.scale[1],b.scale[2]);assert(a.position[2]<b.position[2]);assert.equal(a.color,'#0F766E');assert.equal(a.position[0],-3);assert.equal(res.converted,2);assert.equal(res.omittedLabels,1);
 assert(!/secretRect|private guest|annotation/i.test(JSON.stringify(res)));assert.deepEqual(validateScene(res.scene,96),res.scene);
 const h=createSceneHistory(res.scene,96),red=applySceneCommand(h,'paint whole model red');assert.equal(red.kind,'edited');assert.deepEqual(applySceneCommand(red.history,'undo').history.scene,h.scene);assert.equal(JSON.stringify(s),old);
});
test('strictly closed convex contours produce the real vertex profile in either winding; concave, crossed and open strokes stay lines',()=>{
 const tri=[[.1,.2],[.6,.2],[.24,.7],[.1,.2]];
 for(const pts of [tri,tri.toReversed()]){
  const {scene}=sketchToRelief(page(stroke(pts)),96);assert.equal(scene.nodes.length,1);const n=scene.nodes[0];assert.equal(n.shape,'extrusion');assert.equal(n.profile.length,3);
  const normalized=n.profile.map(([x,y])=>[+(n.position[0]+x*n.scale[0]).toFixed(4),+(n.position[1]+y*n.scale[1]).toFixed(4)]).sort();
  assert.deepEqual(normalized,[[-4,1.6875],[1,1.6875],[-2.6,-1.125]].sort());
 }
 for(const pts of [[[.1,.1],[.9,.1],[.9,.9],[.5,.4],[.1,.9],[.1,.1]],[[.1,.1],[.9,.9],[.9,.1],[.1,.9],[.1,.1]],tri.slice(0,-1)]){
  const r=sketchToRelief(page(stroke(pts)),96);assert.equal(r.solids,0);assert.equal(r.lineMarks,1);assert(r.scene.nodes.every(n=>n.shape==='cylinder'));assert.equal(r.scene.groups[0].members.length,r.scene.nodes.length);
 }
});
test('authored arrow direction/pen lifts survive; same paths on different label text produce identical outputs',()=>{
 const arrow=mark('arrow','point',{x1:.1,y1:.5,x2:.6,y2:.5,width:6}),r=sketchToRelief(page(arrow,label),96);
 assert.equal(r.scene.nodes.length,3);assert.deepEqual(r.scene.nodes[0].rotation,[0,0,-90]);assert.deepEqual(r.scene.nodes[0].scale,[.09375,5,.09375]);
 assert.deepEqual(sketchToRelief(page(arrow,{...label,text:'other'}),96).scene,r.scene);
 assert.match(localizedLessonCaption(r.scene,0,'hi'),/गहराई/);const edited=structuredClone(r.scene);edited.steps[0].caption='My own words';assert.equal(localizedLessonCaption(edited,0,'hi'),'My own words');
});
test('ordinary pen paths simplify collinear points but preserve distinct corners, fail closed on excessive detail, support selected-only relief',()=>{
 const straight=stroke(Array.from({length:100},(_,i)=>[i/100,.5]));assert.equal(sketchToRelief(page(straight),96).scene.nodes.length,1);
 const complex=stroke(Array.from({length:128},(_,i)=>[i/128,i%2?.3:.7]));assert.throws(()=>sketchToRelief(page(complex,rect),96),/part limit/);
 assert.equal(sketchToRelief(page(complex,rect),96,'secretRect').scene.nodes.length,1);assert.throws(()=>sketchToRelief(page(label),96),/labels stay/);assert.throws(()=>sketchToRelief(page(complex),0),/budget/);assert.throws(()=>sketchToRelief(page(rect),96,'absent'),/no longer/);
 for(const s of drawingExamples){const r=sketchToRelief(s,96);assert.equal(r.converted+r.omittedLabels,s.elements.length);assert(r.scene.nodes.length>r.converted);}
});
