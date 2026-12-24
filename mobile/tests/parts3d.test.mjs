import test from 'node:test';
import assert from 'node:assert/strict';
import {buildPrompt,parseParts,encodeParts,editParts,localParts,shapes,rocket} from '../src/parts3d.ts';
import {modelFrame,initial3D} from '../src/scene3d.ts';

test('each local primitive compiles to a bounded native packet with no executable text',()=>{
 for(const [code,name] of shapes.entries()){
  const a=localParts('draw a gold '+name);
  assert.equal(a.parts[0][0],name);
  const fields=modelFrame(initial3D('custom'),encodeParts(a)).split(',');
  assert.equal(fields.length,5);
  assert.ok(fields[0].startsWith('parts;'+code+':3:'));
  assert.equal(fields[0].split(':').length,11);
 }
 assert.equal(localParts('show rocket and open settings'),null);
 assert.equal(localParts('show telescope').parts.length,9);
 assert.equal(localParts('रॉकेट दिखाओ').parts.length,8);
});
test('model replies are all or nothing and accept only the fixed part format',()=>{
 const valid=rocket[0];
 const invalid=[[],[...Array(19).fill(valid)],[valid,{}],[valid,[...valid,'code']],
   ...[[0,'__proto__'],[1,'url'],[2,101],[3,null],[4,-101],[5,0],[6,-1],[7,201],[8,361],[9,'0'],[10,0.1]].map(([i,v])=>[valid,valid.with(i,v)])];
 for(const reply of invalid)assert.throws(()=>parseParts(JSON.stringify(reply)));
 for(const raw of ['not json','{}','[]'.repeat(4000),'[[1e309]]'])assert.throws(()=>parseParts(raw));
 assert.ok(encodeParts(parseParts(JSON.stringify(Array(18).fill(valid)))).length<1600);
 assert.throws(()=>buildPrompt('sk-1234567890123456'));
 assert.throws(()=>buildPrompt('a'.repeat(321)));
 assert.ok(buildPrompt('a tree').includes('"a tree"'));
});
test('part edits preserve identity, reject ambiguity and allow restoration',()=>{
 const a=localParts('show rocket'),original=encodeParts(a);
 assert.equal(editParts(a,'hide pyramid'),null);
 const b=editParts(a,'hide part two');
 assert.equal(b.hidden[0],1);
 assert.equal(encodeParts(editParts(b,'show all')),original);
 const c=editParts(b,'make part three green');
 assert.equal(c.parts[2][1],'green');
 assert.equal(encodeParts(a),original);
 const spread=editParts(a,'separate parts');
 assert.notEqual(encodeParts(spread),original);
 assert.equal(encodeParts(editParts(spread,'assemble')),original);
 assert.equal(editParts(localParts('show cone'),'hide cone'),null);
});

import {lessonFor,highlight} from '../src/voiceScenes.ts';
test('voice lesson highlights stay within the Android mesh format and never modify the preset',()=>{
 for(const id of ['airplane','power','attention']){
  const lesson=lessonFor(id);
  const original=JSON.stringify(lesson.parts);
  const frames=new Set([encodeParts(parseParts(original))]);
  for(const index of lesson.steps.keys()){
   const frame=encodeParts(parseParts(JSON.stringify(highlight(lesson,index))));
   assert(!frames.has(frame));
   frames.add(frame);
  }
  assert.equal(JSON.stringify(lesson.parts),original);
 }
 assert.equal(lessonFor('transformers'),null);
});
