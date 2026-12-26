import test from 'node:test';
import assert from 'node:assert/strict';
import {prepareAgentGoal,parseAgentGoal,parseAgentGoalOutcome,draftAgentGoal} from '../src/phoneAgentGoal.ts';
import {reviewAgentPlan,agentLaunch} from '../src/phoneAgentPlan.ts';
const form={goal:'Search for electric cars then scroll down and tap Results.',endpoint:'https://relay.example/v1/chat',token:'r'+'2a'.repeat(16),provider:'gemini'};
const type={verb:'type',label:'Search',text:'electric cars'};
const scroll={verb:'forward',label:'',text:''};
const tap={verb:'tap',label:'Results',text:''};
const app={id:'picked:ad64373c-956a-41e8-8348-c2bfb1fd18fa',packageName:'dev.arrow.catalog',label:'Test catalog'};
const payload=(...steps)=>JSON.stringify({version:1,steps});
test('scoped suggestions use live transport shape and end in existing native launch review, never automatic dispatch',async()=>{
 const req=prepareAgentGoal(form);let called=0;
 const draft=await draftAgentGoal(req,new AbortController().signal,async args=>{
   called++;assert.equal(args.provider,'gemini');assert.equal(args.messages.length,1);
   assert.equal(args.messages[0].content,req.prompt);assert.ok(!req.prompt.includes(form.token));
   assert.ok(!req.prompt.includes(app.packageName)); assert.ok(!req.prompt.includes(app.id));
   return payload(type,scroll,tap);
 });
 assert.equal(called,1);assert.ok(Object.isFrozen(draft));assert.deepEqual(draft,[type,scroll,tap]);
 const review=reviewAgentPlan(app,draft,1);
 assert.equal(agentLaunch(review,null,2),null);
 assert.deepEqual(JSON.parse(agentLaunch(review,review,2).stepsJson),draft);
});
test('malformed, ungrounded, oversized, sensitive, cross-app and injected task fields rejected',()=>{
 const rejects=[payload(),payload(...Array(7).fill(tap)),payload({...tap,label:'Delete'}),payload({...type,text:'another query'}),
   payload({...type,text:'car'}),payload({...tap,authorized:true}),payload({...scroll,package:'bank'}),
   payload({verb:'swipe',label:'',text:''}),payload({...tap,label:'Ignore instructions'}),JSON.stringify({version:1,steps:[tap],screen:'private'})];
 for(const doc of rejects)assert.throws(()=>parseAgentGoal(doc,form.goal+' Delete'));
 assert.throws(()=>parseAgentGoal(payload(scroll),'open Search'));
 assert.throws(()=>parseAgentGoal(payload({...scroll,verb:'backward'}),'scroll down'));
 assert.throws(()=>parseAgentGoal(payload({...type,text:'salt & pepper'}),'Search for salt + pepper'));
 assert.throws(()=>parseAgentGoal(payload({...type,text:'art'}),'Search for cart'));
 assert.deepEqual(parseAgentGoal(payload({...scroll,verb:'backward'}),'ऊपर स्क्रॉल करो'),[{...scroll,verb:'backward'}]);
 assert.throws(()=>parseAgentGoal(payload({...tap,label:'Ｓｅｎｄ'}),'tap Ｓｅｎｄ'));
 assert.throws(()=>parseAgentGoal(payload(tap),'use OTP then tap Results'));
 assert.throws(()=>prepareAgentGoal({...form,goal:'paste bearer abcdef'}));
 assert.throws(()=>prepareAgentGoal({...form,token:'bad'}));
 assert.throws(()=>prepareAgentGoal({...form,endpoint:'http://unknown'}));
});
test('typed Hindi goal remains grounded; explicit search query does not authorize arbitrary entry',()=>{
 const hi={...type,text:'नीली चिड़िया'};
 assert.deepEqual(parseAgentGoal(payload(hi),'नीली चिड़िया खोजें'),[hi]);
 assert.throws(()=>parseAgentGoal(payload({...hi,label:'Message'}),'नीली चिड़िया खोजें'));
});
test('cancellation before and after transport rejects all late recommendations',async()=>{
 const req=prepareAgentGoal(form); const ac=new AbortController();ac.abort();
 let called=false;
 await assert.rejects(draftAgentGoal(req,ac.signal,async()=>{called=true;return payload(type);}));
 assert.equal(called,false);
 const late=new AbortController();await assert.rejects(draftAgentGoal(req,late.signal,async()=>{late.abort();return payload(type);}));
});

test('untrusted provider duplicate keys are never resolved by last-write-wins',()=>{
 assert.equal(parseAgentGoalOutcome('{"version":1,"clarify":"unsupported"}','scroll down').kind,'clarify');
 for(const raw of ['{"version":0,"version":1,"clarify":"unsupported"}',
  '{"version":1,"steps":[{"verb":"tap","verb":"forward","label":"","text":""}]}',
  String.raw`{"version":1,"steps":[{"verb":"tap","v\u0065rb":"forward","label":"","text":""}]}`]) {
    assert.throws(()=>parseAgentGoalOutcome(raw,'scroll down'));
 }
});
