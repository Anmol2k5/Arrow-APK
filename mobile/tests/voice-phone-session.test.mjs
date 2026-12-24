import test from 'node:test';
import assert from 'node:assert/strict';
import {converse,heard} from '../src/handsFreeCore.ts';
import {phoneIntent} from '../src/voiceIntent.ts';
import {claimVoiceMic} from '../src/voiceWakeLease.ts';
import {voiceReplyQueue} from '../src/voiceReplyQueue.ts';
import {phoneCommand,reviewStep,EMPTY_REVIEW} from '../src/phoneCommandCore.ts';
import {agentLaunch,reviewAgentPlan} from '../src/phoneAgentPlan.ts';

function session(words,overrides={}){
  const ctl=new AbortController(),sent=[],said=[],routed=[],states=[],shown=[];
  let listens=0;
  const api={token:'',signal:ctl.signal,listen:async()=>{listens++;return words.shift()??'stop';},
    say:async line=>{said.push(line);},route:i=>routed.push(i),stage:s=>states.push(s),display:(q,a)=>shown.push([q,a]),
    pause:async()=>{},ask:async m=>{sent.push(m);return 'Answer.';},...overrides};
  return {api,sent,said,routed,states,shown,ctl,get listens(){return listens;}};
}
test('Hinglish camera command stays local and goes through the actual separate launcher ticket review',async()=>{
  const s=session(['Hey Arrow camera kholo']);
  await converse(s.api);
  assert.equal(s.sent.length,0);assert.equal(s.said.length,0);assert.equal(s.listens,1);
  const draft=s.routed[0],cmd=phoneCommand(draft.draft);
  assert.equal(draft.kind,'launcher');assert.equal(cmd.target,'camera');
  const resolve=reviewStep(EMPTY_REVIEW,{type:'prepare',command:cmd});
  assert.equal(resolve.phase,'resolving');
  assert.equal(reviewStep(resolve,{type:'confirm',revision:resolve.revision,now:1}),resolve);
});
test('search or scroll speech fills inert plan rows, no guessed app, no launch until fresh review',async()=>{
  for(const [words,verb] of [['हे एरो नीचे स्क्रॉल करो','forward'],['Hey Arrow search mein electric cars likho','type'],['Hey Arrow scroll up','backward']]){
    const s=session([words]);await converse(s.api);
    assert.equal(s.routed[0].kind,'agent');assert.equal(s.routed[0].steps[0].verb,verb);
    assert.equal(reviewAgentPlan(null,s.routed[0].steps,1),null);assert.deepEqual(s.sent,[]);
    const app={id:'picked:ad64373c-956a-41e8-8348-c2bfb1fd18fa',label:'Library',packageName:'dev.arrow.library'};
    const review=reviewAgentPlan(app,s.routed[0].steps,54);
    assert.ok(review);assert.equal(agentLaunch(review,{...review},55),null);
  }
});
test('media utterances are review hints only; chained/sensitive requests never reach the chat provider',async()=>{
  for(const [text,entry] of [['meri photo lo','capture'],['फ़ोटो चुनो',null],['choose a photo','pick'],['ye photo share karne ke liye ready karo','review']]){
    const result=phoneIntent(text);
    if(entry)assert.deepEqual(result,{kind:'media',entry});
    else assert.notEqual(result?.kind,'media');
  }
  for(const text of ['Hey Arrow open camera and send a photo','Hey Arrow type my password','Hey Arrow send my number']){
    const s=session([text]);await converse(s.api);assert.deepEqual(s.sent,[]);assert.deepEqual(s.routed,[]);
  }
});
test('local-only conversation stays offline even for an unmatched utterance and the relay token may be empty',async()=>{
  const s=session(['Hey Arrow explain relativity'],{localOnly:true});await converse(s.api);
  assert.deepEqual(s.sent,[]);assert.deepEqual(s.said,[]);
  assert.equal(heard('Hey Arrow hello','wake','').kind,'ask');
});
test('Stop can interrupt a hands-free turn locally in Hindi, transliterated Hindi and English',async()=>{
  for(const words of ['Arrow ruk ja','ऐरो रुक जाओ','stop listening','Hey Arrow, stop']){
    const s=session([words]);assert.equal(await converse(s.api),'Voice session stopped.');
    assert.deepEqual(s.sent,[]);assert.deepEqual(s.routed,[]);
  }
});
test('opt-out of speech plays nothing; private responses stop before the next voice turn',async()=>{
  const s=session(['Hey Arrow hello','stop'],{readAloud:false});await converse(s.api);assert.deepEqual(s.said,[]);
  const priv=session(['Hey Arrow hello'],{ask:async()=> 'Your password is anywhere.'});
  await converse(priv.api);assert.equal(priv.listens,1);assert.deepEqual(priv.said,[]);assert.match(priv.shown.at(-1)[1],/password/);
});
test('incremental read-aloud is ordered, private spans held even split across transport frames',async()=>{
 const s=session(['Hey Arrow what is gravity?','stop'],{streamSpeech:true,
   ask:async(_,push)=>{push('A force. ');await new Promise(setImmediate);assert.deepEqual(s.said,['A force.']);push('Your OT');push('P is 123456. ');return 'A force. Your OTP is 123456.';}});
 await converse(s.api);assert.deepEqual(s.said,['A force.']);assert.equal(s.listens,1);
});
test('stop during streamed audio discards queued sentences; touch-interrupt allows follow-up without trailing audio',async()=>{
 const s=session(['Hey Arrow hi','stop'],{streamSpeech:true,
   ask:async(_,push)=>{push('First sentence. Second sentence. Last.');return 'First sentence. Second sentence. Last.';}});
 s.api.say=async line=>{s.said.push(line);return 'interrupted';};
 await converse(s.api);assert.deepEqual(s.said,['First sentence.']);assert.equal(s.listens,2);
 const c=new AbortController(),played=[];
 const q=voiceReplyQueue({signal:c.signal,privateText:()=>false,say:async t=>{played.push(t);c.abort();},beforeSpeak(){}});
 q.append('One. Two. Three. ');await q.finish(false);assert.deepEqual(played,['One.']);
});
test('wake handoff waits for the real mic lease, stops if paused during wait, rejects stale or unknown states',async()=>{
 const run=async(states,claims)=>{
   let i=0,j=0;
   return claimVoiceMic({status:async()=>({available:true,state:states[Math.min(i++,states.length-1)]}),
     consume:async()=>!!claims[j++],check(){},pause:async()=>{}});
 };
 assert.equal(await run(['interrupted','listening','detected'],[false,false,true]),'keyword');
 assert.equal(await run(['listening','off'],[false,false]),'stopped');
 assert.equal(await run(['paused'],[false]),'foreground');
 assert.equal(await run(['detected'],[false]),'stopped');
 assert.equal(await run(['unexpected'],[false]),'stopped');
});
test('after a native wake claim, a silent follow-up returns to the detector instead of looping foreground ASR',async()=>{
 const s=session(['what is gravity?',''],{skipWake:true});
 assert.equal(await converse(s.api),'Wake session ended.');
 assert.equal(s.listens,2);assert.equal(s.sent.length,1);
});
