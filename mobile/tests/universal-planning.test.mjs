import test from 'node:test';
import assert from 'node:assert/strict';
import {createSceneHistory,applySceneCommand,resolveSceneTargets,replaceSceneInHistory} from '../src/universalEdits.ts';
import {decodeScenePlan,planSceneRequest,proceduralSceneForPrompt,SceneGeneration} from '../src/universalPlanner.ts';
import {migrateAssembly,parseScene,sceneBudgets,validateScene} from '../src/universalScene.ts';
import {localParts} from '../src/parts3d.ts';
const node=(id,over={})=>({id,name:id,shape:'box',color:'#CCEEF0',position:[0,0,0],scale:[1,1,1],rotation:[0,0,0],visible:true,opacity:1,...over});
const make=(nodes,extra={})=>({version:1,id:'jet',title:'Model',nodes,...extra});
const sample=()=>make([node('body'),node('leftWing',{name:'left wing',parentId:'body'}),node('rightWing',{name:'right wing',parentId:'body',position:[0,0,2]})],{steps:[{caption:'The wings are attached to the fuselage.',targets:['leftWing','rightWing']}]});
const part={id:'base',name:'Base',shape:'cylinder',color:'#778899',p:[1,0,0],s:[1,2,1]};
const req=()=>planSceneRequest({idea:'A wind driven pump'});
const recipe=(parts=[part])=>JSON.stringify({title:'Rotor',parts});
const decode=(p)=>decodeScenePlan(recipe(p),req()).scene;
test('migration produces stable part IDs and positions, independent of input mutation',()=>{
 const old=localParts('show telescope');old.hidden=[0];const s=migrateAssembly(old,'legacy','Telescope');
 assert.equal(s.nodes[0].visible,false);assert.equal(s.nodes[0].name,'cylinder 1');assert.equal(s.nodes[1].shape,'tube');
 const result=parseScene(JSON.stringify(s));old.parts[1][2]=100;assert.deepEqual(s,result);
});
test('scene validator prevents duplicate/dangling/cyclic/deep parents, unapproved fields, bounds and oversized profiles',()=>{
 const valid=sample();assert.deepEqual(validateScene(valid),valid);assert.throws(()=>validateScene(valid,2));
 for(const nodes of [[node('a'),node('a')],[node('a',{parentId:'missing'})],[node('a',{parentId:'b'}),node('b',{parentId:'a'})],
  [node('constructor')],[node('a',{url:'https://example.com'})],[node('a',{color:'#12345678'})],[node('a',{scale:[1,0,1]})],
  [node('a',{rotation:[Infinity,0,0]})],[node('a',{position:[1001,0,0]})],[node('a',{spin:[0,721,0]})],
  [node('a',{shape:'script'})],[node('a',{name:'javascript:fetch(1)'})],[node('a',{name:'<img src=evil>'})],
  Array.from({length:18},(_,i)=>node('n'+i,i?{parentId:'n'+(i-1)}:{}))])assert.throws(()=>validateScene(make(nodes)));
 assert.throws(()=>validateScene(make([node('a')],{steps:[{caption:'Broken',targets:['missing']}]})));
 assert.throws(()=>parseScene('x'.repeat(512*1024+1)));
 const large=make(Array.from({length:257},(_,i)=>node('n'+i)));
 assert.throws(()=>validateScene(large,sceneBudgets.medium));assert.equal(validateScene(large,sceneBudgets.high).nodes.length,257);
});
test('incremental commands preserve unaffected geometry, clarify ambiguity, preserve camera ownership, undo/redo',()=>{
 const first=createSceneHistory(sample());
 const select=applySceneCommand(first,'focus on the left wing');
 assert.equal(select.kind,'focus');assert.equal(select.targetId,'leftWing');
 const paint=applySceneCommand(select.history,'इसको लाल करो');assert.equal(paint.kind,'edited');assert.equal(paint.history.scene.nodes[1].color,'#ED5860');
 assert.equal(paint.history.scene.nodes[2].color,'#CCEEF0');assert.equal(first.scene.nodes[1].color,'#CCEEF0');
 const u=applySceneCommand(paint.history,'undo that');assert.deepEqual(u.history.scene,first.scene);
 assert.deepEqual(applySceneCommand(u.history,'redo').history.scene,paint.history.scene);
 assert.equal(applySceneCommand(first,'hide wing').kind,'clarify');
 assert.equal(applySceneCommand(first,'make that one blue').kind,'clarify');
 assert.deepEqual(resolveSceneTargets(first.scene,'both wings').ids,['leftWing','rightWing']);
 const both=applySceneCommand(first,'make both wings transparent');assert.equal(both.history.scene.nodes[1].opacity,.25);assert.equal(both.history.scene.nodes[2].opacity,.25);
 assert.equal(applySceneCommand(first,'show me inside the right wing').targetId,'rightWing');
 const cut=applySceneCommand(first,'remove the left wing').history;
 assert.deepEqual(cut.scene.steps[0].targets,['rightWing']);assert.equal(applySceneCommand(cut,'delete everything').kind,'clarify');
 const d=applySceneCommand(first,'duplicate body').history;assert.equal(d.scene.nodes.length,6);assert.equal(d.scene.nodes[4].parentId,'body-copy2');
 assert.equal(replaceSceneInHistory(first,cut.scene).past.length,1);
 const spread=applySceneCommand(first,'explode');assert.notEqual(spread.history.scene.nodes[2].position[2],2);
 assert.deepEqual(applySceneCommand(spread.history,'reassemble').history.scene,first.scene);
});
test('local parametric source/load planner composes unfamiliar assemblies offline with data-only geometry',()=>{
 const wind=proceduralSceneForPrompt('Hey Arrow, make a 3D wind-powered water pump.');
 assert.equal(wind.id,'assembly-wind-pump');assert.ok(wind.nodes.length>12);
 assert.ok(wind.nodes.some(n=>n.name==='Discharge pipe'));assert.ok(wind.nodes.some(n=>n.id==='inputBlade3'&&n.parentId==='inputHub'));
 const fan=proceduralSceneForPrompt('a fan powered by an electric motor');assert.equal(fan.id,'assembly-motor-fan');
 assert.ok(fan.nodes.some(n=>n.shape==='spring'));assert.ok(fan.nodes.some(n=>n.id==='outputBlade6'));
 assert.equal(proceduralSceneForPrompt('fan driven by full external URL https://example.com'),null);
 assert.equal(proceduralSceneForPrompt('a humpback whale'),null);assert.equal(proceduralSceneForPrompt('a wolf-powered water pump'),null);
});
test('declarative planner bounds linear and radial arrays and enforces IDs after expansion',()=>{
 const radial=decode([{...part,repeat:{count:4,axis:'y',radius:3,degrees:360}}]);
 assert.deepEqual(radial.nodes.map(n=>n.id),['base','base-2','base-3','base-4']);
 assert.deepEqual(radial.nodes[0].position,[1,0,3]);assert.equal(radial.nodes[1].rotation[1],90);
 const line=decode([{...part,repeat:{count:2,delta:[0,1,2]}}]);assert.deepEqual(line.nodes[1].position,[1,1,2]);
 for(const rep of [{count:1,delta:[0,1,0]},{count:400,delta:[0,1,0]},{count:4,axis:'bad',radius:1,degrees:360},
 {count:4,axis:'y',radius:1,degrees:360,delta:[0,1,0]},{count:4,delta:[1000,0,0]}])assert.throws(()=>decode([{...part,repeat:rep}]));
 assert.throws(()=>decode([{...part,parent:'absent'}]));assert.throws(()=>decode([part,{...part,id:'base',code:'process.exit()'}]));
 assert.deepEqual(decodeScenePlan('{"clarify":"Do you mean an electrical transformer?"}',req()),{kind:'clarify',message:'Do you mean an electrical transformer?'});
});
test('remote scene edits reveal only opaque visible shape/color refs, validate transactions atomically',()=>{
 const source=make([node('prescription',{name:'Private patient',visible:false}),node('sub',{parentId:'prescription',shape:'airfoil'}),node('visible',{name:'Another private label'})]);
 const r=planSceneRequest({idea:'Turn the box red',source});assert.deepEqual(r.visible,['visible']);
 assert.doesNotMatch(r.prompt,/prescription|patient|private label|airfoil/);assert.ok(r.prompt.length<4000);
 for(const input of ['send sk-1234567890123456789','https://example.org/model','my password is xx','build a@b.co a model','a'.repeat(321)])assert.throws(()=>planSceneRequest({idea:input}));
 const d=decodeScenePlan('{"edits":[{"ref":0,"color":"#ff0000","spin":[0,5,0]}]}',r).scene;
 assert.deepEqual(d.nodes[0],source.nodes[0]);assert.equal(d.nodes[2].color,'#FF0000');assert.equal(source.nodes[2].color,'#CCEEF0');
 for(const raw of ['{"edits":[{"ref":1,"visible":false}]}','{"edits":[{"ref":0,"url":"data:x"}]}','{"edits":[{"ref":0,"spin":[900,0,0]}]}','{"edits":[{"ref":0,"color":"#F00000"},{"ref":0,"visible":false}]}'])assert.throws(()=>decodeScenePlan(raw,r));
});
test('one schema repair only, no leaked invalid text, no retries on transport or Stop',async()=>{
 const run=new SceneGeneration(),prompts=[];
 const p={ask:async q=>{prompts.push(q);return prompts.length===1?'arbitrary invalid SECRET RESULT':recipe();},stop:()=>{}};
 assert.equal((await run.run(p,{idea:'A compressor'},()=>true)).kind,'scene');assert.equal(prompts.length,2);assert.doesNotMatch(prompts[1],/SECRET RESULT/);
 let calls=0;await assert.rejects(()=>run.run({ask:async()=>{calls++;throw Error('Network');},stop(){}},{idea:'Machine'},()=>true));assert.equal(calls,1);
 let release,stops=0;const job=run.run({ask:()=>new Promise(resolve=>release=resolve),stop(){stops++;}},{idea:'Model'},()=>true);
 await assert.rejects(()=>run.run(p,{idea:'Other'},()=>true),/already/);
 run.stop();release(recipe());await assert.rejects(job,/stopped/);assert.equal(stops,1);
 calls=0;await assert.rejects(()=>run.run({ask:async()=>{calls++;return 'invalid';},stop(){}},{idea:'Machine'},()=>true),/previous scene was kept/);assert.equal(calls,2);
});
test('new local component operations attach, replace, move and rotate incrementally under budget',()=>{
 let h=createSceneHistory(sample());
 function run(text){const r=applySceneCommand(h,text);assert.equal(r.kind,'edited',text+': '+r.message);h=r.history;return h.scene.nodes.at(-1);}
 let n=run('attach a blue sphere to left wing');assert.equal(n.parentId,'leftWing');assert.equal(n.shape,'sphere');
 n=run('replace it with a gear');assert.equal(n.shape,'gear');
 n=run('rotate it by -30 degrees about the z axis');assert.equal(n.rotation[2],-30);
 const before=n.position[0];n=run('move it left by 2 units');assert.equal(n.position[0],before-2);
 const size=n.scale[0];n=run('scale it to 1.5x');assert.equal(n.scale[0],size*1.5);
 assert.equal(applySceneCommand(h,'scale it to 100x').kind,'clarify');
 assert.equal(applySceneCommand(createSceneHistory(sample(),3),'add a sphere').kind,'clarify');
});
