import test from 'node:test';
import assert from 'node:assert/strict';
import {createAssistantCancellation} from '../src/assistantCancellation.ts';

test('global Stop is independent of presentation; exceptions cannot leave other producers running',()=>{
 const scope=createAssistantCancellation(),calls=[];
 const invisible={},voice={},planning={};
 scope.attach(invisible,()=>calls.push('pending review'));
 scope.attach(voice,()=>{calls.push('speech');throw Error('native unavailable');});
 scope.attach(planning,()=>calls.push('infer'));
 const before=scope.epoch();scope.stopAll();
 assert.equal(scope.epoch(),before+1);
 assert.deepEqual(calls,['pending review','speech','infer']);
});
test('teardown/replacement and recursive Stop cannot revive or stop a later producer',()=>{
 const scope=createAssistantCancellation(),calls=[],first={},second={};
 const old=scope.attach(second,()=>calls.push('old'));
 scope.attach(second,()=>calls.push('replacement'));
 old();
 const detach=scope.attach(first,()=>{calls.push('first');scope.stopAll();});
 scope.stopAll();assert.deepEqual(calls,['replacement','first']);assert.equal(scope.epoch(),1);
 detach();scope.attach(second,()=>calls.push('new'));
 scope.stopAll();assert.deepEqual(calls,['replacement','first','new']);
});
test('in-flight continuation invalidated synchronously before native completion',async()=>{
 const scope=createAssistantCancellation(),owner={};let resolve,dispatches=0;
 const controller=new AbortController();
 scope.attach(owner,()=>controller.abort());
 const pending=new Promise(r=>resolve=r).then(()=>{if(!controller.signal.aborted)dispatches++;});
 scope.stopAll();resolve();await pending;assert.equal(dispatches,0);
});

test('English/Hindi/Hinglish exact Stop reaches both voice routers but not unrelated speech',async()=>{
 const {assistantStopWords}=await import('../src/assistantStopWords.ts');
 const {heard}=await import('../src/handsFreeCore.ts');
 const {sceneStop}=await import('../src/sceneVoiceLoop.ts');
 for(const phrase of ['Arrow ruk ja','Arrow bas karo','ऐरो रोक दो','Hey Arrow cancel karo','yeh kaam rok do','एरो रद्द करो','please stop everything.','हे ऐरो बंद कर दो']){
  assert.equal(assistantStopWords(phrase),true,phrase);assert.equal(heard(phrase,'follow','').kind,'stop',phrase);assert.equal(sceneStop(phrase),true,phrase);
 }
 for(const phrase of ['search stop signs','pause video','explain how to stop a process','Arrow stop playing this song','search cancel culture','stop\u202e']){
  assert.equal(assistantStopWords(phrase),false,phrase);assert.notEqual(heard(phrase,'follow','').kind,'stop',phrase);assert.equal(sceneStop(phrase),false,phrase);
 }
 assert.equal(assistantStopWords('cancel',true),false);
 assert.equal(assistantStopWords('Hey Arrow cancel',true),true);
});

test('native own-app handoff result cannot open a new workspace after Stop, navigation or replacement',async()=>{
 const {createAssistantHandoffGate}=await import('../src/assistantHandoffGate.ts');
 const gate=createAssistantHandoffGate(),scope=createAssistantCancellation();
 scope.attach({},gate.invalidate);
 const opened=[],defer=[];
 const read=(topic,fresh=true)=>{
  const ticket=fresh?gate.invalidate():gate.capture();
  return new Promise(r=>defer.push(r)).then(()=>{if(gate.owns(ticket,true))opened.push(topic);});
 };
 const old=read('prior topic');scope.stopAll();defer.shift()();await old;assert.deepEqual(opened,[]);
 const before=read('prior native callback');const after=read('latest reviewed topic');
 defer.shift()();await before;defer.shift()();await after;assert.deepEqual(opened,['latest reviewed topic']);
 const shortcut=gate.capture();assert.equal(gate.owns(shortcut,false),false);
 gate.invalidate();assert.equal(gate.owns(shortcut,true),false);
});

test('manual Back, scope, compact and pairing navigation synchronously revoke queued native handoffs',async()=>{
 const {createAssistantHandoffGate}=await import('../src/assistantHandoffGate.ts');
 const {nextNavigation,initialNavigation}=await import('../src/arrowNavigation.ts');
 const cases=[
   [{...initialNavigation,tab:'skills'},{type:'back'}],
   [initialNavigation,{type:'scope',scope:'pc'}],
   [initialNavigation,{type:'toggle-quick'}],
   [{...initialNavigation,quick:true},{type:'close-quick'}],
   [initialNavigation,{type:'pairing-link'}],
 ];
 for(const [from,event] of cases){
   const gate=createAssistantHandoffGate(),ticket=gate.capture();let release;
   let opened=false,nav=from;
   const incoming=new Promise(r=>release=r).then(()=>{if(gate.owns(ticket,true))opened=true;});
   gate.manualNavigation(()=>{assert.equal(gate.owns(ticket,true),false);nav=nextNavigation(nav,event);});
   release();await incoming;assert.equal(opened,false,event.type);assert.notDeepEqual(nav,from);
   const fresh=gate.capture();assert.equal(gate.owns(fresh,true),true);
 }
});
