import test from 'node:test';
import assert from 'node:assert/strict';
import {safeSkillGoal,localSkillProduct} from '../src/buddySkillCore.ts';
import {matchOffers,localSkillHandoff,parseMatchProposal,prepareSkillMatch,requestSkillMatch} from '../src/skillMatch.ts';
const base={url:'https://fixture.invalid/',token:'r'.repeat(32),provider:'gemini',scope:{allowCue:false,language:'hi'},goal:'Can I see a graph of y = -2x + 3 please?'};
const r=prepareSkillMatch(base),json=JSON.stringify;
test('Offer only available scope; notes are never model-selectable',()=>{
 assert.deepEqual(matchOffers(base.scope,true),['drawing.review','teaching.review']);
 assert.equal(matchOffers({...base.scope,allowCue:true},true).includes('teaching.excerpt'),true);
 assert.ok(!r.prompt.includes('organizer.find-note'));assert.ok(!r.prompt.includes(base.token));
 assert.ok(r.prompt.includes(json(base.goal)));assert.ok(r.prompt.length<1200);
 assert.deepEqual(localSkillHandoff('organizer.find-note','isotope',base.scope),{skill:'organizer.find-note',topic:'isotope'});
 assert.equal(localSkillHandoff('teaching.excerpt','',base.scope),null);
});
test('3D is unavailable without a native renderer, and accepts no arbitrary scene, path, or invented subject',()=>{
 const goal='Can I examine an airplane from all sides?', packet={v:1,tool:'scene.review',subject:'airplane'};
 assert.throws(()=>parseMatchProposal(json(packet),prepareSkillMatch({...base,goal})));
 const ok=prepareSkillMatch({...base,goal,scope:{...base.scope,scene:true}});
 assert.deepEqual(parseMatchProposal(json(packet),ok),{skill:'scene.review',topic:'airplane'});
 assert.equal(localSkillProduct(parseMatchProposal(json(packet),ok)),null);
 for(const bad of [{...packet,subject:'hidden plane'},{...packet,projectId:'a'},{...packet,scene:{}}])assert.throws(()=>parseMatchProposal(json(bad),ok));
});
test('Nominating an exact user-authored subject reaches real offline product, not a script or screenshot',()=>{
 const proposal=parseMatchProposal(json({v:1,tool:'teaching.review',subject:'y = -2x + 3'}),r);
 const p=localSkillProduct(proposal);assert.ok(p.lesson.steps.length);assert.equal(p.label,'y = −2x + 3');
 const hi=prepareSkillMatch({...base,goal:'मुझे सौर मंडल का चित्र चाहिए'});
 assert.deepEqual(parseMatchProposal(json({tool:'drawing.review',subject:'सौर मंडल',v:1}),hi),{skill:'drawing.review',topic:'सौर मंडल'});
});
test('Unknown tool, stale capability, private lookup, injected arguments, fabricated and partial subject rejected',()=>{
 for(const x of [{v:1,tool:'shell',subject:'graph'},{v:1,tool:'teaching.excerpt',seek:'current'},
   {v:1,tool:'organizer.find-note',subject:'graph'},{v:1,tool:'teaching.review',subject:'graph',execute:true},
   {v:1,tool:'drawing.review',subject:'hidden'},{v:1,tool:'drawing.review',subject:'raph'},
   {v:1,tool:'drawing.review',subject:'graph of '},{v:1,clarify:false}])
    assert.throws(()=>parseMatchProposal(json(x),r));
 assert.equal(parseMatchProposal('{"v":1,"clarify":true}',r),null);
 assert.throws(()=>parseMatchProposal('{"v":1,"tool":"teaching.review","tool":"drawing.review","subject":"graph"}',r));
 const dup=prepareSkillMatch({...base,goal:'Comet or Comet?'});
 assert.throws(()=>parseMatchProposal(json({v:1,tool:'drawing.review',subject:'Comet'}),dup));
});
test('Transcript scope allows a picker only, never transcript access or a model-chosen locale',()=>{
 const t=prepareSkillMatch({...base,scope:{allowCue:true,language:'hi'}});
 assert.deepEqual(parseMatchProposal(json({v:1,tool:'teaching.excerpt',seek:'previous'}),t),{skill:'teaching.excerpt',topic:'previous-hi'});
 assert.throws(()=>parseMatchProposal(json({v:1,tool:'teaching.excerpt',seek:'current-en'}),t));
});
test('Sensitive input and invalid endpoint blocked before transport; late responses rejected without retry',async()=>{
 for(const x of ['my bank info','ssh user@host','show OTP 81729','abc.test','  example','a\u202eb','pay for it'])
   assert.equal(safeSkillGoal(x),false,x);
 for(const f of [{url:'http://fixture.invalid'}, {goal:'Where are my notes on algebra?'},{provider:'not-real'}]) assert.throws(()=>prepareSkillMatch({...base,...f}));
 let count=0;const a=new AbortController();await assert.rejects(()=>requestSkillMatch(r,a.signal,async opts=>{
  count++;assert.equal(opts.provider,'gemini');assert.equal(opts.messages.length,1);assert.equal(opts.timeoutMs,18000);a.abort();return '{"v":1,"clarify":true}';
 }));assert.equal(count,1);
});
