import test from 'node:test';
import assert from 'node:assert/strict';
import {prepareSketchEdit} from '../src/SketchCore.ts';
import {parseDrawingScene,compileDrawingScene} from '../src/drawingScene.ts';
import {blankSketch,dragSketch,editor,editSketch,undoSketch,redoSketch,eraseSketch} from '../src/sketchEditor.ts';
import {saveNamedSketch,readSketchShelf,emptyShelf} from '../src/sketchStorageCore.ts';
import {editScene} from '../src/sceneEdits.ts';

const fresh=()=>prepareSketchEdit(blankSketch(),null,'draw a blue circle on the left then draw a red box on the right then connect the circle to the box').result;
const coords=e=>[e.x1,e.y1,e.x2,e.y2];
test('named shape links reroute using approved touch geometry, replay, persistence and both export writers’ common scene packet',()=>{
 const scene=fresh(),[a,b,c]=scene.elements;
 assert.deepEqual(c.between,[a.id,b.id]);
 const moved=dragSketch(scene,b.id,[[.8,.5],[.75,.75]],1);
 const arrow=moved.elements[2];assert.deepEqual(arrow.between,c.between);
 assert.notDeepEqual(coords(arrow),coords(c));assert(arrow.y2>arrow.y1);assert.equal(arrow.id,c.id);
 assert.equal(arrow.startMs,c.startMs);assert.equal(arrow.durationMs,c.durationMs);
 const source=editor(scene),edit=editSketch(source,moved);assert.deepEqual(undoSketch(edit).scene,scene);
 assert.deepEqual(redoSketch(undoSketch(edit)).scene,moved);
 const stored=saveNamedSketch(emptyShelf(),moved,'Flow after drag');
 const restored=readSketchShelf(stored.json).items[0].scene,packet=compileDrawingScene(restored);
 assert.deepEqual(restored.elements,moved.elements);assert.deepEqual(packet,compileDrawingScene(moved));
 assert.deepEqual(packet[2].paths[0],[[arrow.x1*640,arrow.y1*360],[arrow.x2*640,arrow.y2*360]]);
 assert.notDeepEqual(coords(editScene(restored,a.id,'up','').elements[2]),coords(arrow));
});
test('deleting an endpoint and directly moving or duplicating the arrow detach, while recoloring and restacking do not',()=>{
 const scene=fresh(),[a,b,c]=scene.elements;
 const detached=prepareSketchEdit(scene,c.id,'move it up').result.elements[2];
 assert.equal(detached.between,undefined);assert.notDeepEqual(coords(detached),coords(c));
 const duplicate=prepareSketchEdit(scene,c.id,'duplicate it').result;
 assert.equal(duplicate.elements[3].between,undefined);assert.deepEqual(duplicate.elements[2],c);
 assert.deepEqual(prepareSketchEdit(scene,c.id,'make it blue').result.elements[2].between,c.between);
 const lost=prepareSketchEdit(scene,b.id,'delete').result.elements.at(-1);assert.equal(lost.between,undefined);assert.deepEqual(coords(lost),coords(c));
 const erased=eraseSketch(scene,[[a.x+a.w/2,a.y]]);assert.equal(erased.elements.length,2);
 assert.equal(erased.elements.at(-1).between,undefined);assert.deepEqual(coords(erased.elements.at(-1)),coords(c));
 const atop=parseDrawingScene({...scene,elements:[c,b,a]});assert.deepEqual(atop.elements[0],c);
});
test('malformed, stale, self and arrow-to-arrow bindings do not load; overlapping edit cannot misdirect a connector',()=>{
 const scene=fresh(),[a,b,c]=scene.elements;
 for(const between of [[],[a.id],[a.id,'missing'],[a.id,c.id],[a.id,a.id],[a.id,b.id,'x'],[{},b.id]]){
   assert.equal(parseDrawingScene({...scene,elements:[a,b,{...c,between}]}),null);
 }
 assert.equal(dragSketch(scene,b.id,[[b.x,b.y],[a.x,a.y]],1),scene);
 const legacy={...c};delete legacy.between;
 const legacyScene={...scene,elements:[a,b,legacy]};
 assert.deepEqual(dragSketch(legacyScene,b.id,[[.6,.5],[.65,.75]],1).elements[2],legacy);
});
