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
  for(const value of ['secret-value','OTP code','123456','पासवर्ड','ओ टी पी','O.T.P.','1 2 3 4','७८ ४२']){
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
test('mixed-script wake and cancellation never get sent to the provider',async()=>{
  for(const phrase of ['हे Arrow','hey एरो','हे, aero','Hey ऐरो']){
    assert.equal(heard(phrase,'wake','').kind,'ready');
  }
  for(const phrase of ['हे Arrow please stop','Hey एरो बंद कर दो','Arrow ruko','bas karo','cancel','ऐरो स्टॉप']){
    const s=session('Hey Arrow',phrase);
    assert.equal(await converse(s.api),'Voice session stopped.');
    assert.deepEqual(s.sent,[]);
  }
});
test('extended session bounds retained history, question count and active requests',async()=>{
  const s=session('Hey Arrow hello',...Array(23).fill('again'));
  await converse({...s.api,turns:20});
  assert.equal(s.sent.length,20);
  assert.ok(s.sent.every(messages=>messages.length<=7&&messages[0].role==='user'));
  assert.deepEqual(s.sent[19].map(m=>m.role),['user','assistant','user','assistant','user','assistant','user']);
});
test('interrupt aborts live relay and drops late speech, queued fragments and incomplete history',async()=>{
  const s=session('Hey Arrow initial','interrupted','next question','stop');
  let active,late;
  await converse({...s.api,streamSpeech:true,bindReply:c=>{active=c;},
    ask:async (messages,push,signal)=>{
      assert.equal(signal,active.signal);
      s.sent.push(messages);
      if(s.sent.length===1)return 'initial reply';
      if(s.sent.length===2){
        late=push;
        push('First sentence. Next sentence. ');
        await new Promise(setImmediate);
        assert.equal(signal.aborted,true);
        throw Error('Chat stopped.');
      }
      late('Too late. ');
      return 'next reply';
    },
    say:async (text,signal)=>{
      s.spoken.push(text);
      if(text==='First sentence.'){
        active.abort();
        assert.equal(signal.aborted,true);
        return 'interrupted';
      }
    }
  });
  assert.deepEqual(s.spoken,['initial reply','First sentence.','next reply']);
  assert.deepEqual(s.sent[2].map(m=>m.content),['initial','initial reply','next question']);
  assert.equal(active,null);
});
test('interrupt before first chunk does not end the session or consume a stale response',async()=>{
  const s=session('Hey Arrow slow','next','stop');
  let active,old;
  await converse({...s.api,bindReply:c=>{active=c;},ask:async(messages,_,signal)=>{
    if(!old){
      old=active;
      active.abort();
      return 'discard this response';
    }
    old.abort();
    assert.equal(signal.aborted,false);
    assert.deepEqual(messages,[{role:'user',content:'next'}]);
    return 'new answer';
  }});
  assert.deepEqual(s.spoken,['new answer']);
});

test('exact stop everything ends the session but ordinary questions still pass', async()=>{
  assert.equal(heard('Stop everything!', 'follow', 'key').kind, 'stop');
  assert.equal(heard('Hey Arrow, stop everything.', 'wake', 'key').kind, 'stop');
  assert.equal(heard('Explain how to stop everything', 'follow', 'key').kind, 'ask');
  const s=session('Hey Arrow','Stop everything!');
  assert.equal(await converse(s.api),'Voice session stopped.');
  assert.deepEqual(s.sent,[]);
});
