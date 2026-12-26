import {test} from 'node:test';
import assert from 'node:assert/strict';
import {applySceneCommand,createSceneHistory,applySceneEdit} from '../src/universalEdits.ts';
import {getUniversalLesson} from '../src/universalLessons.ts';
const source=()=>getUniversalLesson('airplane');
test('local realism edit produces distinct hollow tires and alloy hubs in the actual airliner, undo exactly restores it',()=>{
 const h=createSceneHistory(source(),96),e=applySceneCommand(h,'Make it more realistic.');
 assert.equal(e.kind,'edited');const next=e.history.scene,newWheels=next.nodes.filter(n=>n.shape==='tire');
 assert.equal(newWheels.length,5);assert(next.nodes.length<=96);
 for(const n of newWheels){const hub=next.nodes.find(p=>p.parentId===n.id&&p.name.endsWith(' alloy hub'));assert(hub);assert.equal(hub.finish,'alloy');}
 assert.deepEqual(next.steps,h.scene.steps);assert.equal(applySceneCommand(e.history,'refine model detail').history,e.history);
 assert.deepEqual(applySceneCommand(e.history,'undo').history.scene,h.scene);
});
test('refinement honors selection, protected nodes and exact node budget',()=>{
 const h=createSceneHistory(source(),96);
 let sel=applySceneEdit(h,{type:'select',id:'noseWheel'}).history;
 const r=applySceneCommand(sel,'make it more realistic').history;
 assert.equal(r.scene.nodes.filter(n=>n.shape==='tire').length,1);
 assert.equal(r.scene.nodes.find(n=>n.id==='noseWheel').shape,'tire');
 const locked=applySceneEdit(sel,{type:'lock',ids:['noseWheel']}).history;
 assert.equal(applySceneCommand(locked,'make it more realistic').history,locked);
 const tight=createSceneHistory(h.scene,h.scene.nodes.length);
 const limited=applySceneCommand(tight,'make the model more realistic').history.scene;
 assert.equal(limited.nodes.length,tight.scene.nodes.length);
 assert.equal(limited.nodes.find(n=>n.id==='noseWheel').shape,'cylinder','do not leave a hollow wheel without room for its hub');
});
test('overnight example phrase separates its parts and reassembles exact positions',()=>{
 const h=createSceneHistory(source(),96),exploded=applySceneCommand(h,'separate its parts');
 assert.equal(exploded.kind,'edited');assert.notDeepEqual(exploded.history.scene,h.scene);
 assert.deepEqual(applySceneCommand(exploded.history,'put everything back').history.scene,h.scene);
});
import {answerSceneChoice} from '../src/universalEdits.ts';
test('ambiguous aircraft engine offers explicit named choices; follow-up requires exact current selection/history',()=>{
 const h=createSceneHistory(source(),96),q=applySceneCommand(h,'show the engine');
 assert.equal(q.kind,'clarify');assert(q.choice.candidates.some(x=>x.id==='leftEngine'));
 assert.equal(answerSceneChoice(h,q.choice,'left one'),null,'left engine and shaft both match');
 const got=answerSceneChoice(h,q.choice,'the left engine');assert.equal(got.kind,'focus');assert.equal(got.targetId,'leftEngine');
 assert.equal(got.history.scene,h.scene);assert.equal(answerSceneChoice(got.history,q.choice,'right engine'),null);
 assert.equal(answerSceneChoice(h,q.choice,'unknown',undefined,true),null);
 const deleteAttempt=applySceneCommand(h,'delete engine');assert.equal(deleteAttempt.kind,'clarify');assert.equal(deleteAttempt.choice,undefined);
 const paint=applySceneCommand(h,'paint engine red'),p=answerSceneChoice(h,paint.choice,'rightEngine',undefined,true);
 assert.equal(p.kind,'edited');assert.equal(p.history.scene.nodes.find(n=>n.id==='rightEngine').color,'#ED5860');
 assert.deepEqual(p.history.scene.nodes.find(n=>n.id==='leftEngine'),h.scene.nodes.find(n=>n.id==='leftEngine'));
});
import {captionTokenRange} from '../src/universalNarrationCore.ts';
test('real TTS UTF-16 offsets expand to intact Hindi words and emoji; invalid ranges produce no highlight',()=>{
 const t='अब चुंबकीय 🧲 क्षेत्र देखें';
 const mark=t.indexOf('ं');assert.equal(t.slice(...captionTokenRange(t,mark,mark+1)),'चुंबकीय');
 const emoji=t.indexOf('🧲');assert.equal(t.slice(...captionTokenRange(t,emoji+1,emoji+2)),'🧲');
 for(const args of [[-1,2],[1,999],[3,3],[2,3],[1.4,2]])assert.equal(captionTokenRange(t,...args),null);
});
test('bilingual laptop lesson has an actual hinge hierarchy, removable keyboard and separate working RAM/storage',()=>{
 const laptop=getUniversalLesson('लैपटॉप'),h=createSceneHistory(laptop,96);
 assert(laptop.nodes.length<=96);assert(laptop.nodes.length>55);
 const closed=applySceneCommand(h,'close the lid').history;
 const n=(state,id)=>state.scene.nodes.find(x=>x.id===id);
 assert.equal(n(closed,'lidHinge').rotation[0],88);assert.equal(n(closed,'display').parentId,'bezel');
 assert.equal(n(closed,'bezel').parentId,'lidHinge');
 assert.deepEqual(applySceneCommand(closed,'open the lid').history.scene,h.scene);
 const exposed=applySceneCommand(h,'show laptop internals').history;
 assert.equal(n(exposed,'keyboardDeck').visible,false);assert.equal(n(exposed,'key0c0').parentId,'keyboardDeck');
 assert.equal(n(exposed,'cpu').parentId,'board');assert.equal(n(exposed,'ram').visible,true);
 assert.deepEqual(applySceneCommand(exposed,'hide laptop internals').history.scene,h.scene);
 assert(getUniversalLesson('laptop',{language:'hi'}).steps.every(s=>/[ऀ-ॿ]/u.test(s.caption)));
});
import {captureEditRecovery,restoreEditRecovery,parseEditRecovery} from '../src/universalEditRecovery.ts';
import {emptyUniversalShelf,saveUniversalProject,parseUniversalShelf,encodeUniversalShelf} from '../src/universalShelf.ts';
test('named project and recovery draft retain editable exploded/isolation inverses after a real JSON roundtrip',()=>{
 let h=createSceneHistory(source(),96);const original=h.scene;
 h=applySceneCommand(h,'separate its parts').history;
 h=applySceneCommand(h,'isolate left engine').history;
 const recovery=captureEditRecovery(h);
 const ed={selectedId:h.selection??null,speed:1,projection:'perspective',playing:false,step:0,recovery};
 const shelf=saveUniversalProject(emptyUniversalShelf(),h.scene,'Engine inspection',100,'project-one',{editor:ed});
 const bytes=encodeUniversalShelf({...shelf,draft:h.scene,draftEditor:ed});assert.equal(JSON.parse(bytes).version,3);
 const file=parseUniversalShelf(bytes);
 for(const [scene,e] of [[file.projects[0].scene,file.projects[0].editor],[file.draft,file.draftEditor]]){
  const bare=createSceneHistory(scene,96);let live=restoreEditRecovery(applySceneEdit(bare,{type:'select',id:e.selectedId}).history,e.recovery);
  live=applySceneCommand(live,'exit isolation').history;live=applySceneCommand(live,'put everything back').history;assert.deepEqual(live.scene,original);
 }
});
test('edit recovery rejects foreign/duplicate ids, out-of-range data and unknown operations; ordinary saves remain v2',()=>{
 const scene=source();assert.equal(JSON.parse(encodeUniversalShelf(emptyUniversalShelf())).version,2);
 for(const bad of [{exploded:[]},{exploded:[{id:'missing',origin:[0,0,0],offset:[0,0,0]}]},
  {exploded:[{id:'fuselage',origin:[0,0,Infinity],offset:[0,0,0]}]},
  {isolated:[{id:'fuselage',wasVisible:true,opacity:2}]},{groupSelection:['fuselage','fuselage']},
  {execute:'arbitrary'},{isolated:[{id:'fuselage',wasVisible:false,opacity:1,command:'file'}]}])assert.throws(()=>parseEditRecovery(bad,scene,null));
 assert.throws(()=>parseEditRecovery({groupSelection:['fuselage','nose']},scene,'nose'));
});
import {sceneCameraCommand} from '../src/universalCameraCommands.ts';
test('view-only voice actions distinguish exact selected component edits from framing a whole model',()=>{
 for(const [q,v] of [['orbit view left','left'],['rotate model right','right'],['zoom in','in'],['ऊपर से दिखाओ','above'],['baayen ghumao','left']])assert.equal(sceneCameraCommand(q,true),v);
 assert.equal(sceneCameraCommand('rotate it',false),'right');assert.equal(sceneCameraCommand('rotate it',true),null);
 for(const q of ['rotate it 47 degrees','orbit camera 500','open URL','constructor','zoom in and delete'])assert.equal(sceneCameraCommand(q,false),null);
});
import {answerTeachingQuestion} from '../src/universalTeachingQuestions.ts';
test('teaching followups use actual present lesson parameters and do not mutate a hypothetical change',()=>{
 const p=getUniversalLesson('power',{primaryTurns:12,secondaryTurns:4,inputVoltage:24}),before=JSON.stringify(p);
 assert.match(answerTeachingQuestion(p,'What if I double the secondary turns?',0).caption,/24 × 8 \/ 12 = 16 V AC, compared with 8 V AC/);
 assert.match(answerTeachingQuestion(p,'आउटपुट वोल्टेज कितना है?',0,'hi').caption,/8 वोल्ट/);
 assert.equal(answerTeachingQuestion(p,'what happens if I double primary turns',1).step,2);
 assert.equal(before,JSON.stringify(p));assert.equal(answerTeachingQuestion(source(),'what is the output voltage',0),null);
 assert.match(answerTeachingQuestion(getUniversalLesson('power',{inputVoltage:150}),'what if I double input voltage',1).caption,/exceeds/);
 const forged=structuredClone(p);forged.nodes.find(n=>n.id==='secondaryCoil').turns=2;
 assert.equal(answerTeachingQuestion(forged,'what is the secondary voltage',1),null);
});
test('teaching identifies only actual targets with visible ancestors in this edited scene',()=>{
 const s=source(),t=s.steps[0].targets;s.nodes.find(n=>n.id===t[0]).visible=false;
 const a=answerTeachingQuestion(s,'Which parts are highlighted?',0);assert(a);assert(!a.caption.includes(s.nodes.find(n=>n.id===t[0]).name+','));
 for(const n of s.nodes)n.visible=false;
 assert.match(answerTeachingQuestion(s,'what parts are highlighted',0).caption,/No target components/);
});
test('local transformer coach identifies a reversed ratio and checks the answer against the actual edited values',()=>{
 const p=getUniversalLesson('power',{primaryTurns:12,secondaryTurns:4,inputVoltage:24});
 assert.match(answerTeachingQuestion(p,'quiz me',0).caption,/12 primary turns and 4 secondary turns/);
 assert.match(answerTeachingQuestion(p,'my answer is 72 volts',1).caption,/inverted/);
 assert.match(answerTeachingQuestion(p,'मेरा उत्तर ८ वोल्ट है',1,'hi').caption,/सही।/);
 assert.match(answerTeachingQuestion(p,'why is the output voltage higher?',0).caption,/fewer turns/);
 assert.match(answerTeachingQuestion(p,'my answer is 0 volts',1).caption,/Not quite/);
 assert.equal(answerTeachingQuestion(p,'my answer is bad',1),null);
});
test('current laptop material learns RAM vs SSD; missing real component cancels that quiz',()=>{
 const laptop=getUniversalLesson('laptop'),q=answerTeachingQuestion(laptop,'quiz me',0);assert.equal(q.step,1);assert.match(q.caption,/keeps your saved files/);
 assert.match(answerTeachingQuestion(laptop,'my answer is RAM',q.step).caption,/not persistent file storage/);
 assert.match(answerTeachingQuestion(laptop,'मेरा उत्तर एसएसडी है',q.step,'hi').caption,/सही/);
 assert.equal(answerTeachingQuestion({...laptop,nodes:laptop.nodes.filter(n=>n.id!=='ssd')},'why not ram?',q.step),null);
});
import {proceduralSceneForPrompt} from '../src/universalPlanner.ts';
import {localizedLessonCaption} from '../src/universalLessons.ts';
test('free composition preserves each ordered size/paint/shape, edge contacts and a bilingual explanation',()=>{
 const inventory='a large red block, two small blue spheres and a silver cone';
 const stack=proceduralSceneForPrompt('Make a 3D stack of '+inventory,96),row=proceduralSceneForPrompt('arrange '+inventory+' in a row',96),ring=proceduralSceneForPrompt('a circle of '+inventory,96);
 for(const s of [stack,row,ring]){assert(s);assert.equal(s.nodes.length,4);assert.deepEqual(s.nodes.map(n=>n.shape),['box','sphere','sphere','cone']);assert.equal(s.nodes[3].finish,'alloy');assert(new Set(s.nodes.map(n=>n.id)).size===4);assert.match(localizedLessonCaption(s,1,'hi'),/[\u0900-\u097f]/u);}
 const nodes=stack.nodes;for(let i=1;i<nodes.length;i++)assert(Math.abs(nodes[i].position[1]-nodes[i-1].position[1]-(nodes[i].scale[1]+nodes[i-1].scale[1])/2)<1e-5);
 for(let i=1;i<row.nodes.length;i++)assert(Math.abs(row.nodes[i].position[0]-row.nodes[i-1].position[0]-(row.nodes[i].scale[0]+row.nodes[i-1].scale[0])/2-.35)<1e-6);
 const radii=ring.nodes.map(n=>Math.hypot(n.position[0],n.position[2]));for(const r of radii)assert(Math.abs(r-radii[0])<1e-6);
 assert.equal(proceduralSceneForPrompt('stack of '+inventory,3),null);assert.equal(proceduralSceneForPrompt('stack of a blue box and a missing gizmo',96),null);
 const custom=structuredClone(stack);custom.steps[1].caption='My caption.';assert.equal(localizedLessonCaption(custom,1,'hi'),'My caption.');
 const h=createSceneHistory(stack,96),changed=applySceneCommand(h,'paint solid3 green').history;assert.notEqual(changed.scene.nodes[2].color,h.scene.nodes[2].color);assert.deepEqual(applySceneCommand(changed,'undo').history.scene,h.scene);
});
