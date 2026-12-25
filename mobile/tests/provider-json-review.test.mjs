import test from 'node:test';
import assert from 'node:assert/strict';
import {parseProviderJSON,ProviderJSONError} from '../src/providerJSON.ts';
import {streamAssistantChat,assistantProviderFailure,reviewedProviderNotice} from '../src/assistantTransport.ts';
import {parseSequence} from '../src/appSequence.ts';
import {prepareWorkflowRequest,requestPhoneWorkflow} from '../src/phoneWorkflow.ts';
import {prepareAgentGoal,requestAgentGoalOutcome} from '../src/phoneAgentGoal.ts';
import {requestTeachingLesson,demoTeachingLesson} from '../src/teachingLesson.ts';
import {parseGeneratedSketch} from '../src/SketchCore.ts';

const bounds={chars:1000,depth:5,fields:12};
test('one bounded decoder rejects duplicate decoded keys in every container, not legitimate repeated sibling keys',()=>{
 const legitimate=String.raw`{"a":[{"kind":"first","note":"} \" {"},{"kind":"second","note":"a:b"}],"\u0062":2}`;
 assert.deepEqual(parseProviderJSON(legitimate,bounds),JSON.parse(legitimate));
 for(const raw of [
  '{"a":1,"a":2}',String.raw`{"a":1,"\u0061":2}`,'{"list":[{"x":1,"x":2}]}',
  '{"conflict":1,"conflict":1}', '{"a":1} {}', '{"a":[1}', '{"a":"x\n"}','[1,]',
  ' '.repeat(1001), '['.repeat(6)+'0'+']'.repeat(6),
  JSON.stringify(Object.fromEntries(Array.from({length:13},(_,i)=>['k'+i,i]))),
  // A token that looks like a JSON key only in a *string* must not trick the scan.
  '{"a": {"b":0, "b":1},"comment":"hello"}'
 ]) assert.throws(()=>parseProviderJSON(raw,bounds),ProviderJSONError);
 assert.throws(()=>parseProviderJSON('{"a":1}',{chars:NaN,depth:5,fields:12}),ProviderJSONError);
});
const token='r'+'ab'.repeat(16),endpoint='https://fixture.example/v1/chat';
const options={endpoint,token,provider:'gemini',messages:[{role:'user',content:'Public fixture question'}]};
const wire=body=>new Response(body,{headers:{'content-type':'application/x-ndjson'}});
test('actual shared relay stream rejects conflicting type/text fields before onDelta, even escaped duplicates',async()=>{
 let calls=0,deltas=[];
 for(const body of [
  '{"type":"delta","type":"done","text":"unsafe"}\n',
  '{"type":"delta","text":"first","text":"second"}\n{"type":"done"}\n',
  String.raw`{"type":"delta","text":"first","t\u0065xt":"second"}`+'\n{"type":"done"}\n',
  '{"type":"delta","text":{"nested":1}}\n{"type":"done"}\n'
 ]){
  await assert.rejects(streamAssistantChat({...options,onDelta:x=>deltas.push(x),fetchImpl:async()=>{calls++;return wire(body);}}),
    e=>assistantProviderFailure(e)==='invalid_reply');
 }
 assert.equal(calls,4);assert.deepEqual(deltas,[]);
});
test('reviewed provider error codes distinguish access, limit, availability, transport, timeout, cancel; never echo upstream body or fallback',async()=>{
 let calls=0;const text='private upstream diagnostic fixture';
 for(const [status,code] of [[401,'denied'],[403,'denied'],[429,'rate_limit'],[503,'unavailable'],[413,'too_large'],[307,'redirect'],[502,'remote']]){
   await assert.rejects(streamAssistantChat({...options,fetchImpl:async()=>{calls++;return new Response(text,{status});}}),e=>{
      assert.equal(assistantProviderFailure(e),code);assert.ok(!reviewedProviderNotice(e,'fallback').includes(text));return true;
   });
 }
 await assert.rejects(streamAssistantChat({...options,fetchImpl:async()=>{calls++;throw Error(text);}}),e=>assistantProviderFailure(e)==='network');
 let timeoutSignal;
 await assert.rejects(streamAssistantChat({...options,timeoutMs:5,fetchImpl:async(_,init)=>{calls++;timeoutSignal=init.signal;return new Promise(()=>{});}}),
  e=>assistantProviderFailure(e)==='timeout');
 assert.equal(timeoutSignal.aborted,true);
 const stop=new AbortController();let late;let lateDeltas=0;
 const req=streamAssistantChat({...options,signal:stop.signal,onDelta(){lateDeltas++;},fetchImpl:async()=>{calls++;return new Promise(resolve=>late=resolve);}});
 stop.abort();await assert.rejects(req,e=>assistantProviderFailure(e)==='stopped');
 late(wire('{"type":"delta","text":"late"}\n{"type":"done"}\n'));
 await new Promise(resolve=>setTimeout(resolve,0));
 assert.equal(lateDeltas,0);assert.equal(calls,10);
 assert.equal(reviewedProviderNotice(Error(text),'Safe fixture fallback'),'Safe fixture fallback');
});
test('real structured goal, workflow, multi-app, teaching, sketch boundaries reject conflicting proposals without executing a fallback',async()=>{
 const abort=new AbortController();
 const goal=prepareAgentGoal({goal:'scroll down',endpoint,token,provider:'gemini'});
 await assert.rejects(requestAgentGoalOutcome(goal,abort.signal,async opts=>{
  assert.equal(opts.timeoutMs,18_000);return '{"version":1,"steps":[{"verb":"tap","verb":"forward","label":"","text":""}]}';
 }));
 const workflow=prepareWorkflowRequest({goal:'Open Camera',endpoint,token,provider:'gemini'});
 await assert.rejects(requestPhoneWorkflow(workflow,abort.signal,async()=> '{"version":1,"title":"Open Camera","steps":[{"kind":"open_chosen_app","kind":"open_app","target":"camera"}]}'));
 assert.equal(parseSequence('Open YouTube, then Maps','[{"app":"CHROME","app":"YOUTUBE","query":""},{"app":"MAPS","query":""}]'),null);
 const lesson=demoTeachingLesson(),raw=JSON.stringify(lesson).replace('"caption":','"caption":"Conflicting teaching content","caption":');
 await assert.rejects(requestTeachingLesson({topic:'Vectors',locale:'en-IN',endpoint,token,provider:'gemini',approved:true,signal:abort.signal},async()=>raw));
 const sketch=JSON.stringify(lesson.steps[0].scene).replace('"color":','"color":"rose","color":');
 assert.throws(()=>parseGeneratedSketch(sketch));
 assert.ok(parseGeneratedSketch(JSON.stringify(lesson.steps[0].scene)).elements.length);
});
