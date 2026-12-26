// Host-only visual evidence from the production sketch compiler's paths. These
// are not Android screenshots or native PNG/SVG export receipts.
import fs from 'node:fs';import path from 'node:path';import assert from 'node:assert/strict';
import {prepareSketchEdit} from '../../mobile/src/SketchCore.ts';
import {compileDrawingScene} from '../../mobile/src/drawingScene.ts';
import {editor,editSketch,undoSketch,redoSketch} from '../../mobile/src/sketchEditor.ts';
const dest=process.argv[2];if(!dest)throw Error('pass evidence directory');fs.mkdirSync(dest,{recursive:true});
function svg(name,scene){
 const marks=compileDrawingScene(scene),body=marks.map(m=>{
   if(!('paths' in m))throw Error('unexpected label');
   return m.paths.map(p=>`<polyline points="${p.map(x=>x.map(v=>v.toFixed(3)).join(',')).join(' ')}" fill="none" stroke="${m.color}" stroke-width="${m.width}" stroke-linecap="round" stroke-linejoin="round"/>`).join('');
 }).join('');
 fs.writeFileSync(path.join(dest,name+'.svg'),`<svg xmlns="http://www.w3.org/2000/svg" width="640" height="360" viewBox="0 0 640 360"><rect width="640" height="360" fill="#fff"/>${body}</svg>\n`);
 fs.writeFileSync(path.join(dest,name+'.scene.json'),JSON.stringify(scene,null,2)+'\n');
}
let state=editor(),selected=null;
for(const [name,cmd] of [['01-draw','draw a car'],['02-red','make it red'],['03-move','move it left'],['04-wheel','add another wheel']]){
 const review=prepareSketchEdit(state.scene,selected,cmd);state=editSketch(state,review.result);selected=review.nextId;svg(name,state.scene);
}
const after=state.scene;state=undoSketch(state);svg('05-undo',state.scene);state=redoSketch(state);svg('06-redo',state.scene);assert.deepEqual(state.scene,after);
assert.equal(state.scene.elements.length,12);assert.ok(state.scene.elements.some(e=>e.id==='car1-wheel-3'));
console.log('Host production path evidence: 640×360 vector car, body color, whole-object movement, 3rd wheel, undo and redo.');
