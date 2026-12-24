import test from 'node:test';
import assert from 'node:assert/strict';
import { localAgentGoal } from '../src/phoneAgentLocalGoal.ts';
test('spoken result ordinals become bounded, reviewable native selectors',()=>{
  for(const [input,target] of [
    ['Open the second result','second result'],['Ab pehla video chalao','first video'],
    ['अब दूसरा परिणाम खोलो','second result'],['पहली वीडियो चलाओ','first video']
  ]) assert.deepEqual(localAgentGoal(input),{kind:'draft',steps:[{verb:'tap',label:target,text:''}]});
  for(const input of ['Open the seventh video','Open the second result and buy it','Do not open the first video',
    'First result then send my OTP','Open the first video in another app','open second recipient'])
    assert.equal(localAgentGoal(input).kind,'clarify');
});
test('compound input retains exactly the requested search and ordinal steps',()=>{
  assert.deepEqual(localAgentGoal('Search for Coldplay then open the first video').steps,[
    {verb:'type',label:'Search',text:'Coldplay'},{verb:'tap',label:'first video',text:''}
  ]);
});
