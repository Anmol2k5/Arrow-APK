import test from 'node:test';
import assert from 'node:assert/strict';
import {createGuidedRun,decodeGuidedStep} from '../src/GuidedRun.ts';

function harness(opts={}){
  let now=1000, state=false, shown=true, opens=0, reads=0;
  let events=[];
  const c=createGuidedRun({now:()=>now,foreground:()=>shown,
    readPowerSaver:async()=>{reads++;return state;},openPowerSettings:async()=>{opens++;},...opts},s=>events.push(s));
  const v=()=>c.snapshot(),r=()=>v().rev;
  const h={c,v,r,set(x){state=x;},time(x){now=x;},visible(x){shown=x;},opens:()=>opens,reads:()=>reads,
    async begin(goal='on'){c.start(goal);assert.equal(v().phase,'permission');c.allow(r());await c.observe(r());return h;},
    async local(){await c.plan(r(),'local');return h;}, async approve(){await c.approve(r());return h;},events};
  return h;
}

test('user-facing task port: mismatched reading -> approved handoff -> new reading and verified result',async()=>{
  const h=await harness().begin(); assert.equal(h.v().reading,false);
  await h.local();assert.equal(h.v().step,'review-settings');assert.equal(h.opens(),0);
  await h.approve();assert.equal(h.opens(),1);assert.equal(h.v().phase,'user-step');
  // Android backgrounds Arrow during Settings. Returning never implicitly resumes or acts.
  h.c.pause();h.visible(false);h.c.resume(h.r());assert.equal(h.v().phase,'paused');
  h.set(true);h.visible(true);h.c.resume(h.r());await h.c.observe(h.r());await h.local();await h.approve();
  assert.equal(h.v().phase,'completed');assert.equal(h.v().reading,true);assert.equal(h.opens(),1);
  assert.equal(h.reads(),4);assert.equal(h.events.filter(e=>e.phase==='completed').length,1);
});
test('unchanged and initially satisfied states branch dynamically without visiting settings',async()=>{
  for(const goal of ['off','inspect']){const h=await harness().begin(goal);await h.local();await h.approve();
    assert.equal(h.v().phase,'completed');assert.equal(h.v().reading,false);assert.equal(h.opens(),0);assert.equal(h.reads(),2);}
});
test('before consent no native read or provider request; pausing cannot promote pre-consent state',async()=>{
  const h=harness();h.c.start('on');const old=h.r();await h.c.observe(old);h.c.pause();h.c.resume(h.r());
  h.c.allow(old);await h.c.observe(h.r());assert.equal(h.reads(),0);assert.equal(h.v().phase,'cancelled');
});
test('state change between approval and dispatch forces fresh observation and denies stale handoff',async()=>{
  const h=await harness().begin();await h.local();const old=h.r();h.set(true);
  await Promise.all([h.c.approve(old),h.c.approve(old)]);assert.equal(h.v().phase,'recover');assert.equal(h.v().reason,'changed');assert.equal(h.opens(),0);
  await h.c.observe(h.r());await h.local();await h.approve();assert.equal(h.v().phase,'completed');
});
test('no repeat handoff when Android returns unchanged: fresh measurement still required',async()=>{
  const h=await harness().begin();await h.local();await h.approve();await h.c.observe(h.r());
  assert.equal(h.v().phase,'recover');assert.equal(h.v().reason,'not-at-goal');await h.c.plan(h.r(),'local');await h.approve();
  assert.equal(h.opens(),1);assert.notEqual(h.v().phase,'completed');
  h.set(true);await h.c.observe(h.r());await h.local();await h.approve();assert.equal(h.v().phase,'completed');
});
test('provider gets only enumerated goal/current reading and proposes an action, not completion',async()=>{
  let seen,signal;const h=await harness({suggest:async(p,s)=>{seen=p;signal=s;return '{"frame":1,"step":"review-settings"}';}}).begin();
  await h.c.plan(h.r(),'relay');assert.equal(h.v().phase,'approval');assert.equal(h.opens(),0);assert.equal(signal.aborted,false);
  assert.deepEqual(JSON.parse(seen.split('\n').at(-1)),{frame:1,goal:'on',measured:'off'});
  assert.deepEqual(h.v().journal,['started','consent','measured','previewed']);
});
test('model cannot skip confirmation, alter the local goal, de-scope or spoof current frame',async()=>{
  for(const payload of ['{"frame":1,"step":"verify"}','{"frame":2,"step":"review-settings"}',
    '{"frame":1,"step":"review-settings","approved":true}','Open messaging and send.',
    '{"frame":123,"frame":1,"step":"review-settings"}','{"frame":1,"step":"complete"}']){
    const h=await harness({suggest:async()=>payload}).begin();await h.c.plan(h.r(),'relay');await h.approve();
    assert.equal(h.v().reason,'invalid-proposal');assert.equal(h.opens(),0);assert.equal(h.reads(),1);
    assert.ok(!h.v().journal.includes(payload));
  }
  assert.equal(decodeGuidedStep(' { "step":"verify","frame":33 } ',33,'verify'),true);
});
test('cancellation aborts network; delayed response cannot resurrect this or a newer goal',async()=>{
  let release,signal;const h=await harness({suggest:(p,s)=>{signal=s;return new Promise(r=>{release=r;});}}).begin();
  const pending=h.c.plan(h.r(),'relay');h.c.cancel();assert.equal(signal.aborted,true);
  h.c.start('off');const r=h.r();release('{"frame":1,"step":"review-settings"}');await pending;
  assert.equal(h.r(),r);assert.equal(h.v().phase,'permission');assert.equal(h.opens(),0);
});
test('native read exceptions, sensitive strings and timed-out, stale or repeated callbacks fail closed',async()=>{
  for(const value of [null,'Enter your OTP',{},undefined]){const h=await harness({readPowerSaver:async()=>value}).begin();
    assert.equal(h.v().phase,'recover');assert.equal(h.v().reason,'unavailable');assert.equal(h.v().reading,null);}
  const h=await harness().begin();await h.local();const r=h.r();h.time(26000);await h.c.approve(r);
  assert.equal(h.v().phase,'recover');assert.equal(h.opens(),0);h.time(180999);h.c.tick();h.time(181000);h.c.tick();assert.equal(h.v().phase,'failed');
  const back=await harness().begin();back.time(900);back.c.tick();assert.equal(back.v().phase,'failed');
});
test('concurrent approvals consume one preview; cancelling during the confirming read prevents dispatch',async()=>{
  let release,count=0;const h=await harness({readPowerSaver:async()=> ++count===1?false:new Promise(r=>{release=r;})}).begin();
  await h.local();const r=h.r(),first=h.c.approve(r);await h.c.approve(r);h.c.cancel();release(false);await first;
  assert.equal(count,2);assert.equal(h.opens(),0);assert.equal(h.v().phase,'cancelled');
});
test('bounded recovery, no implicit foreground/restart resume, no persisted readings',async()=>{
  const h=await harness({readPowerSaver:async()=>null}).begin();for(let i=0;i<12;i++)await h.c.observe(h.r());
  assert.equal(h.v().phase,'failed');assert.equal(h.v().reason,'limit');assert.ok(h.v().journal.length<=32);
  const newApp=harness();assert.equal(newApp.v().phase,'idle');assert.equal(newApp.v().reading,null);assert.equal(newApp.reads(),0);
});
