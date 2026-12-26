import test from 'node:test';
import assert from 'node:assert/strict';
import {assistantPermissions,assistantTaskStatus} from '../src/assistantControlStatus.ts';
import {appendVoiceDraft,VOICE_DRAFT_MS} from '../src/voiceDraftFollowUp.ts';
import {phoneIntent} from '../src/voiceIntent.ts';
import {agentLaunch,reviewAgentPlan} from '../src/phoneAgentPlan.ts';

test('a Hindi/English follow-up extends only an unsubmitted editable draft',()=>{
  const prior=phoneIntent('नीचे स्क्रॉल करो').steps;
  const result=appendVoiceDraft(prior,'phir search mein electric cars likho',50,51);
  assert.equal(prior.length,1);assert.equal(result.kind,'steps');assert.equal(result.steps.length,2);
  assert.equal(result.steps[1].text,'electric cars');assert.ok(Object.isFrozen(result.steps));
  assert.equal(reviewAgentPlan(null,result.steps,51),null);
  const app={id:'picked:ad64373c-956a-41e8-8348-c2bfb1fd18fa',label:'Search app',packageName:'dev.arrow.catalog'};
  const review=reviewAgentPlan(app,result.steps,51,'assist');
  assert.equal(agentLaunch(review,null,51),null);
});
test('placeholder references, unclear words, chained sensitive acts and stale sessions never become actions',()=>{
  const row={verb:'forward',label:'',text:''};
  for(const utterance of ['phir pehla result kholo','then send photo','then search mein my password likho','first result','phir Chrome kholo']) {
    assert.deepEqual(appendVoiceDraft([row],utterance,50,51),{kind:'unsupported'});
  }
  assert.deepEqual(appendVoiceDraft([row],'then scroll up',50,50+VOICE_DRAFT_MS),{kind:'expired'});
  assert.deepEqual(appendVoiceDraft([row],'then scroll up',50,1),{kind:'expired'});
  for(const phrase of ['Arrow ruk ja','bas karo','हे Arrow बंद कर दो','एरो स्टॉप'])
    assert.deepEqual(appendVoiceDraft([row],phrase,50,51),{kind:'stop'});
  assert.deepEqual(appendVoiceDraft([row],'phir search mein 1 2 3 4 likho',50,51),{kind:'unsupported'});
  assert.deepEqual(appendVoiceDraft(Array(6).fill(row),'then scroll up',50,51),{kind:'unsupported'});
});
test('front camera voice route is a reviewed media entry, never a capture instruction',()=>{
  for(const words of ['Open the front camera','selfie camera kholo','फ्रंट कैमरा खोलो'])
    assert.deepEqual(phoneIntent(words),{kind:'media',entry:'front-camera'});
});
test('permission UI differentiates absent capabilities from revoked Android grants',()=>{
  assert.deepEqual(assistantPermissions({microphone:{granted:false},overlay:{available:false,allowed:true},agent:{available:true,connected:false}})
    .map(r=>r.state),['Off','Unavailable in this build','Off']);
});
test('status UI accepts fixed phases and bounded step counts only',()=>{
  assert.deepEqual(assistantTaskStatus({phase:'verifying',currentStep:2,totalSteps:4}),
    {phase:'Checking what changed',progress:'Step 2 of 4'});
  assert.equal(assistantTaskStatus({phase:'client password text',currentStep:5,totalSteps:2}),null);
  assert.equal(assistantTaskStatus({phase:'constructor',totalSteps:100}),null);
  assert.deepEqual(assistantTaskStatus({phase:'confirming',label:'client password text',currentStep:1,totalSteps:2}),
    {phase:'Waiting for review',progress:'Step 1 of 2'});
});

test('phone status shows only bounded real review counts, never dispatch as success or raw labels',()=>{
  const progress=(proposed,approved,dispatched,verified)=>assistantTaskStatus({phase:'verifying',
    navigationReviews:{proposed,approved,dispatched,verified,untrusted:'private data'}})?.progress;
  assert.equal(progress(2,1,1,0),'2 proposed · 1 approved · 1 dispatched · 0 verified');
  assert.equal(progress(2,2,1,1),'2 proposed · 2 approved · 1 dispatched · 1 verified');
  for(const v of [[1,1,0,1],[4,0,0,0],[1,2,0,0],[1,1,Infinity,0],[1,1,1,-1],['2',1,1,0]])
    assert.equal(progress(...v),'');
});
