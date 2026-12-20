import test from 'node:test';
import assert from 'node:assert/strict';
import {heard,converse} from '../src/handsFreeCore.ts';

function session(...words){
  const sent=[],spoken=[],stages=[],controller=new AbortController();
  const api={signal:controller.signal,token:'secret-value',stage:s=>stages.push(s),
    listen:async()=>words.shift()??'',display:()=>{},pause:async()=>{},
    ask:async messages=>{sent.push(messages);return 'answer';},
    say:async text=>{spoken.push(text);}};
  return {api,sent,spoken,stages,controller};
}
test('wake is anchored and supports Hindi and English',()=>{
  for(const s of ['hey arrows','say hey arrow','hello'])assert.equal(heard(s,'wake','key').kind,'ignore');
  assert.equal(heard('हे एरो','wake','key').kind,'ready');
  assert.equal(heard('Hey, Arrow! how are you?','wake','key').body,'how are you?');
  assert.equal(heard('हे ऐरो रुको','follow','key').kind,'stop');
});
test('hands-free waits for speech, follows up in context, silence re-arms wake',async()=>{
  const s=session('noise','हे एरो','पहला','more','','noise','stop');
  await converse(s.api);
  assert.deepEqual(s.stages,['wake','wake','question','waiting','speaking','follow','waiting','speaking','follow','wake','wake']);
  assert.deepEqual(s.sent[1].map(m=>m.content),['पहला','answer','more']);
  assert.deepEqual(s.spoken,['answer','answer']);
});
test('possible secrets stop before sending',async()=>{
  for(const value of ['secret-value','OTP code','123456','पासवर्ड']){
    const s=session('Hey Arrow '+value);
    await converse(s.api);
    assert.equal(s.sent.length,0);
  }
});
test('abort suppresses a late reply and follow-up listening',async()=>{
  const s=session('Hey Arrow hello');
  s.api.ask=async()=>{s.controller.abort();return 'late';};
  await converse(s.api);
  assert.deepEqual(s.spoken,[]);
  assert.deepEqual(s.stages,['wake','waiting']);
});
test('session has bounded retries, questions and history',async()=>{
  const s=session('hey arrow hello',...Array(9).fill('more'));
  await converse(s.api);
  assert.equal(s.sent.length,6);
  assert.equal(s.sent.at(-1).length,7);
  const silent=session();
  silent.api.listen=async()=>{throw {code:'VOICE_NO_MATCH'};};
  await converse(silent.api);
  assert.equal(silent.stages.length,6);
});
