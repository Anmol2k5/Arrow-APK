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

test('touch selection and stacking affect exported paint order, not replay times',async()=>{
 const {selectSketchMark,stackMark,smoothPen}=await import('../src/sketchEditor.ts');
 const {compileDrawingScene}=await import('../src/drawingScene.ts');
 const base=blankSketch();
 const box=makeMark(base,'rect',[[.1,.1],[.8,.8]],'blue',4);
 const oval=makeMark({...base,elements:[box]},'ellipse',[[.25,.25],[.6,.6]],'teal',4);
 const layered={...base,elements:[box,oval]};
 assert.equal(selectSketchMark(layered,[.4,.4]),oval.id);assert.equal(selectSketchMark(layered,[.12,.12]),box.id);
 const reordered=stackMark(layered,oval.id,false);
 assert.equal(selectSketchMark(reordered,[.4,.4]),box.id);assert.equal(selectSketchMark(reordered,[NaN,.4]),null);
 assert.deepEqual(compileDrawingScene(reordered).map(e=>[e.id,e.start]),[[oval.id,oval.startMs],[box.id,box.startMs]]);
 assert.deepEqual(undoSketch(editSketch(editor(layered),reordered)).scene,layered);
 const points=Array.from({length:125},(_,i)=>[i/124,(i%3)/3]);const result=smoothPen(points);
 assert.deepEqual(result[0],points[0]);assert.deepEqual(result.at(-1),points.at(-1));assert.ok(result.length<=128);
 assert.ok(makeMark(base,'pen',result,'teal',3));assert.notDeepEqual(result,points);
});

test('optional draft repository: serialized save, clear and reopen, rejects corrupt snapshots without rewriting them',async()=>{
 const {draftRepository}=await import('../src/sketchDraft.ts');
 let raw=null,release,rejectNext=false;
 const io={loadSketchDraft:async()=>raw,storeSketchDraft:async s=>{if(!release)await new Promise(r=>release=r);if(rejectNext){rejectNext=false;throw Error('full');}raw=s;},deleteSketchDraft:async()=>{raw=null;}};
 const repository=draftRepository(io);assert.equal(await repository.load(),null);
 const a=repository.save(scene),b=repository.clear(),c=repository.save({...scene,title:'Second'});await Promise.resolve();release();await Promise.all([a,b,c]);
 assert.equal((await draftRepository(io).load()).title,'Second');
 rejectNext=true;await assert.rejects(repository.save(scene));assert.equal((await repository.load()).title,'Second');
 await repository.clear();assert.equal(await repository.load(),null);raw='{"foo":"bar"}';
 await assert.rejects(repository.load(),/read/);assert.equal(raw,'{"foo":"bar"}');
});

test('2× and 4× pan/zoom map touches to normalized canvas coordinates and clamp at all edges',async()=>{
 const {fullBoard,panBoard,zoomBoard,viewToBoard}=await import('../src/sketchEditor.ts');
 let v=zoomBoard(fullBoard,2);assert.deepEqual(viewToBoard(v,[.5,.5]),[.5,.5]);
 assert.deepEqual(viewToBoard(v,[0,0]),[.25,.25]);
 v=panBoard(v,99,-99);assert.deepEqual(viewToBoard(v,[1,0]),[1,0]);
 v=zoomBoard(v,4);assert.deepEqual(viewToBoard(v,[.5,.5]),[.75,.25]);
 assert.deepEqual(zoomBoard(v,1),fullBoard);assert.equal(panBoard(v,Infinity,0),v);
});

test('drag preserves geometry, remains on the board and commits as one undoable change',async()=>{
 const {dragSketch}=await import('../src/sketchEditor.ts');
 assert.equal(dragSketch(scene,stroke.id,[[.3,.15],[.301,.15]],1),scene);
 assert.equal(dragSketch(scene,null,[[0,0],[1,1]],1),scene);
 const moved=dragSketch(scene,stroke.id,[[.3,.15],[1,.8]],1);
 const [a,b]=moved.elements[0].points;
 assert.equal(b[0],1);assert.ok(Math.abs(a[0]-.1)<1e-8);
 assert.equal(a[1],.8);assert.equal(b[1],.8);
 assert.equal(moved.elements[1],arrow);
 const history=editSketch(editor(scene),moved);
 assert.deepEqual(undoSketch(history).scene,scene);
 assert.deepEqual(redoSketch(undoSketch(history)).scene,moved);
});
