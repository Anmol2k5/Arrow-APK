import {test} from 'node:test';
import assert from 'node:assert/strict';
import {appendPoint,blankSketch,boardPoint,editSketch,editor,eraseSketch,makeMark,redoSketch,sketchScene,undoSketch} from '../src/sketchEditor.ts';
import {emptyShelf,readSketchShelf,removeNamedSketch,saveNamedSketch} from '../src/sketchStorageCore.ts';
const blank=blankSketch();
const stroke=makeMark(blank,'pen',[[.05,.15],[.95,.15]],'rose',7);
const arrow=makeMark({...blank,elements:[stroke]},'arrow',[[.25,.5],[.7,.65]],'blue',3);
const scene={...blank,elements:[stroke,arrow]};
test('tools create bounded editable vector marks and one-tap dots',()=>{
 assert.deepEqual(boardPoint(-20,400,320,180),[0,1]);
 assert.equal(boardPoint(0,1,0,1),null);
 assert.equal(makeMark(blank,'pen',[[1,1]],'blue',1).points.length,2);
 assert.equal(makeMark(blank,'ellipse',[[.1,.1],[.1,.2]],'blue',1),null);
 assert.equal(makeMark(blank,'label',[[.98,.99]],'blue',1,'π < 5').text,'π < 5');
 let pts=[];for(let i=0;i<4000;i++)pts=appendPoint(pts,[i%2,.5]);
 assert.ok(pts.length>=2&&pts.length<=128);
});
test('one eraser stroke erases bounded hit marks without touching unrelated ink',()=>{
 assert.deepEqual(eraseSketch(scene,[[.5,.16]]).elements,[arrow]);
 assert.equal(eraseSketch(scene,[[.5,.98]]),scene);
});
test('undo and redo include replacement and erases; editing invalidates redo',()=>{
 let h=editSketch(editor(),scene);
 h=editSketch(h,eraseSketch(h.scene,[[.5,.16]]));assert.equal(h.scene.elements.length,1);
 h=undoSketch(h);assert.equal(h.scene.elements.length,2);
 h=redoSketch(h);assert.equal(h.scene.elements.length,1);
 h=undoSketch(h);h=editSketch(h,{...h.scene,title:'changed'});assert.equal(h.future.length,0);
 assert.equal(editSketch(h,{...scene,elements:[{kind:'script'}]}),h);assert.equal(sketchScene(blank).elements.length,0);
});
test('named sketches roundtrip and update existing IDs; deleting never recycles IDs',()=>{
 const {saved,next,json}=saveNamedSketch(emptyShelf(),scene,'Vectors');
 assert.deepEqual(readSketchShelf(json),next);
 const renamed=saveNamedSketch(next,scene,'Refined',saved.id);assert.equal(renamed.next.items.length,1);assert.equal(renamed.saved.id,saved.id);
 const deleted=removeNamedSketch(renamed.next,saved.id);assert.equal(deleted.items.length,0);
 assert.notEqual(saveNamedSketch(deleted,scene,'Recap').saved.id,saved.id);
 assert.throws(()=>saveNamedSketch(next,blank,'Empty'));
 assert.throws(()=>readSketchShelf('{"version":1,"nextId":2,"items":[{"id":1,"name":"wrong","scene":{"version":1,"title":"Untitled sketch","elements":[]}}]}'));
});
