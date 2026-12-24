import test from 'node:test';
import assert from 'node:assert/strict';
import {createSceneVoiceLoop,sceneStop,usableSceneTranscript} from '../src/sceneVoiceLoop.ts';
function fixture(){
  let now=0,i=0,allowed=true,busy=false,stops=0;
  const timers=new Map(),audio=[],commands=[],cancelled=[],states=[];
  function advance(ms){
    now+=ms;
    for(const [i,t] of [...timers])if(t.due<=now){timers.delete(i);t.fn();}
  }
  const loop=createSceneVoiceLoop({now:()=>now,later:(fn,ms)=>{timers.set(++i,{fn,due:now+ms});return i;},clear:id=>timers.delete(id),
    allowed:()=>allowed,busy:()=>busy,listen:id=>new Promise((resolve,reject)=>audio.push({id,resolve,reject})),
    stopRequest:async id=>{cancelled.push(id);},command:t=>commands.push(t),stopScene:()=>stops++,state:s=>states.push(s)});
  return {loop,audio,states,commands,cancelled,advance,permit:v=>allowed=v,busy:v=>busy=v,stops:()=>stops};
}
test('explicit session performs local contextual turns without repeating wake, stops entire scene once',async()=>{
 const f=fixture();assert.equal(f.audio.length,0);assert.ok(f.loop.start());assert.equal(f.loop.start(),false);
 f.loop.progress(f.audio[0].id);assert.equal(f.states.at(-1).phase,'listening');
 f.audio[0].resolve('Make it red');await Promise.resolve();assert.deepEqual(f.commands,['Make it red']);
 f.advance(550);f.audio[1].resolve('undo');await Promise.resolve();f.advance(550);
 f.audio[2].resolve('Arrow stop');await Promise.resolve();f.advance(60_000);
 assert.deepEqual(f.commands,['Make it red','undo']);assert.equal(f.stops(),1);assert.equal(f.audio.length,3);assert.ok(!f.loop.active());
});
test('old result after stop or a new owner is never applied or restarted',async()=>{
 const f=fixture();f.loop.start();const old=f.audio[0];f.loop.stop();f.loop.start();
 old.resolve('remove wing');await Promise.resolve();assert.deepEqual(f.commands,[]);assert.equal(f.cancelled[0],old.id);
 f.loop.progress(old.id);assert.equal(f.states.at(-1).phase,'starting');
 f.audio[1].resolve('make it blue');await Promise.resolve();assert.deepEqual(f.commands,['make it blue']);
});
test('expiry cancels pending native request even without a speech callback; late callback ignored',async()=>{
 const f=fixture();f.loop.start();f.advance(45_000);assert.equal(f.cancelled.length,1);
 f.audio[0].resolve('make it red');await Promise.resolve();assert.equal(f.audio.length,1);assert.deepEqual(f.commands,[]);
});
test('six final turns per user start; no hidden restart or buffering during narration',async()=>{
 const f=fixture();f.loop.start();for(let i=0;i<6;i++){f.audio[i].resolve('zoom in');await Promise.resolve();f.advance(550);}
 assert.equal(f.commands.length,6);assert.equal(f.audio.length,6);assert.ok(!f.loop.active());
 f.loop.start();f.busy(true);f.audio[6].resolve('go next');await Promise.resolve();assert.equal(f.commands.length,6);assert.ok(!f.loop.active());
});
test('requires current active foreground; failure, unsafe content and interruption are terminal',async()=>{
 const f=fixture();f.permit(false);assert.equal(f.loop.start(),false);f.permit(true);f.loop.start();f.permit(false);
 f.audio[0].resolve('change color');await Promise.resolve();assert.deepEqual(f.commands,[]);f.permit(true);f.loop.start();
 f.audio[1].reject({code:'VOICE_BUSY'});await Promise.resolve();assert.match(f.states.at(-1).notice,/busy/i);f.loop.start();
 f.audio[2].resolve('password is hunter');await Promise.resolve();assert.ok(!f.loop.active());assert.deepEqual(f.commands,[]);
 for(const s of ['एरो बंद करो','Hey Arrow stop.','ruk jao','रुको'])assert.ok(sceneStop(s),s);
 for(const s of ['my password','५६७८९','https://example.com','abc@xyz.com','test\u202econtrol'])assert.equal(usableSceneTranscript(s),null);
});
