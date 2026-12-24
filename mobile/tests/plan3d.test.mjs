import {test} from 'node:test';
import assert from 'node:assert/strict';
import {PROBE_3D,planNotice,readModelAnswer,sceneRequest} from '../src/plan3d.ts';
import {editParts,localParts,parseParts} from '../src/parts3d.ts';

test('connection test accepts a matching response and never executes fragments',()=>{
 const red='[["sphere","red",0,0,0,60,60,60,0,0,0]]';
 assert.ok(PROBE_3D.endsWith(red));
 assert.ok(readModelAnswer(red,true));
 assert.ok(readModelAnswer('```json\n'+red+'\n```',true));
 assert.equal(readModelAnswer(red.replace('red','blue'),true),null);
 for(const bad of [null,'',red+'\nnext',red.slice(0,-1),'[["url","file:///"]]',red.repeat(130)])
   assert.equal(readModelAnswer(bad,false),null);
});
test('model edits include only visible original geometry and keep normal builds independent',()=>{
 const rocket=localParts('show rocket');
 const visible=editParts(editParts(rocket,'hide part two'),'separate parts');
 const edit=sceneRequest('model','add a fin',visible);
 assert.equal(edit.shared.parts.length,7);
 assert.deepEqual(edit.shared.parts[0],rocket.parts[0]);
 assert.ok(!edit.prompt.split('Existing parts: ')[1].includes('"cone","red"'));
 assert.ok(!sceneRequest('model','add a fin').prompt.includes('Existing parts'));
 const max=parseParts(JSON.stringify(Array(18).fill(['cylinder','purple',-100,-100,-100,200,200,200,-360,-360,-360])));
 assert.ok(sceneRequest('model','a'.repeat(320),max).prompt.length<=4000);
 assert.throws(()=>sceneRequest('model','sk-123456789012',max));
});
test('diagnostics exclude provider bodies, credentials and account IDs',()=>{
 for(const code of ['PLAN_NETWORK','PLAN_LOGIN','PLAN_DENIED','PLAN_LIMIT','PLAN_TIMEOUT','secret']){
   assert.ok(!planNotice({code,message:'secret'},false).includes('secret'));
 }
 assert.match(planNotice({code:'PLAN_LIMIT'},false),/limit/);
});
