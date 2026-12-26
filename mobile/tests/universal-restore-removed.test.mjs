import test from 'node:test';import assert from 'node:assert/strict';
import {applySceneCommand,applySceneEdit,createSceneHistory} from '../src/universalEdits.ts';
import {getUniversalLesson} from '../src/universalLessons.ts';
const start=()=>createSceneHistory(getUniversalLesson('airplane'),96),run=(h,c)=>{const r=applySceneCommand(h,c);assert.equal(r.kind,'edited',c+': '+r.message);return r.history;};
test('put it back restores exact removed geometry, order, hierarchy and lesson targets, supports Hindi, undo and redo',()=>{
 const h=start();const gone=run(h,'remove left wing');assert(!gone.scene.nodes.some(n=>n.id==='leftWing'));
 assert.equal(gone.past.at(-1).restore.kind,'delete');assert.deepEqual(run(gone,'इसे वापस लगाओ').scene,h.scene);
 const undone=run(gone,'undo'),redone=run(undone,'redo');assert.deepEqual(redone.scene,gone.scene);assert.deepEqual(run(redone,'put it back').scene,h.scene);
});
test('explicit restore preserves subsequent independent material edits; an ambiguous pronoun does not undo them',()=>{
 const h=start(),gone=run(h,'remove left wing'),red=run(gone,'paint right engine red');
 const undecided=applySceneCommand(red,'put it back');assert.equal(undecided.kind,'clarify');assert.equal(undecided.history,red);
 const restored=run(red,'restore the last removed part');assert.equal(restored.scene.nodes.find(n=>n.id==='rightEngine').color,red.scene.nodes.find(n=>n.id==='rightEngine').color);
 assert.deepEqual(restored.scene.nodes.map(n=>n.id),h.scene.nodes.map(n=>n.id));assert.deepEqual(restored.scene.steps,h.scene.steps);
 assert.equal(applySceneCommand(restored,'restore the last removed part').kind,'clarify');assert.deepEqual(run(restored,'undo').scene,red.scene);
});
test('visibility restore retains other edits and refuses stale identities or missing history',()=>{
 const h=start();assert.equal(applySceneCommand(h,'put it back').kind,'clarify');
 const invisible=run(h,'hide right engine'),red=run(invisible,'paint left engine red');
 const shown=run(red,'restore the last hidden part');assert(shown.scene.nodes.find(n=>n.id==='rightEngine').visible);
 assert.equal(shown.scene.nodes.find(n=>n.id==='leftEngine').color,red.scene.nodes.find(n=>n.id==='leftEngine').color);
 const onlyPaint=run(h,'paint right engine red');assert.equal(applySceneCommand(onlyPaint,'bring it back').kind,'clarify');
 const gone=run(h,'remove nose'),changed=applySceneEdit(gone,{type:'translate',ids:['fuselage'],value:[1,0,0]});
 assert.equal(changed.kind,'edited');assert.equal(applySceneCommand(changed.history,'restore the last removed part').kind,'clarify');
});
