import assert from 'node:assert/strict';
import test from 'node:test';
import { demoTeachingLesson, editTeachingCaption, parseTeachingLesson, requestTeachingLesson, teachingRequestText } from '../src/teachingLesson.ts';
import { lessonSpeechSession } from '../src/teachingNarrationCore.ts';
import { streamAssistantChat } from '../src/assistantTransport.ts';

const base = {topic:'Illustrate vector addition',locale:'en-IN',context:'Why start at the tail?',provider:'gemini',
  endpoint:'https://relay.example.test/v1/guide',token:'t'.repeat(48),approved:true,signal:new AbortController().signal};
test('authored offline lesson has incremental vector drawings, spoken captions and a checkable question',()=>{
 const demo=demoTeachingLesson();assert.equal(demo.steps.length,3);assert.equal(demo.steps[2].quiz.answerIndex,0);
 assert.deepEqual(demo.steps.map(s=>s.scene.elements.length),[2,3,4]); assert.equal(parseTeachingLesson(structuredClone(demo)).title,demo.title);
});
test('lesson prompt approval matches exact selected relay/provider wire request, with no history or tools',async()=>{
 const demo=demoTeachingLesson();let seen=0;
 const result=await requestTeachingLesson({...base,history:'secret-history',screenshot:'secret-screen'},opts=>streamAssistantChat({...opts,fetchImpl:async(url,init)=>{
  seen++;assert.equal(url,'https://relay.example.test/v1/chat');assert.equal(init.headers.Authorization,'Bearer '+base.token);
  assert.deepEqual(JSON.parse(init.body),{provider:'gemini',messages:[{role:'user',content:teachingRequestText(base.topic,base.locale,base.context)}]});
  const body=JSON.stringify({type:'delta',text:JSON.stringify(demo)})+'\n'+JSON.stringify({type:'done'})+'\n';
  return new Response(body,{headers:{'Content-Type':'application/x-ndjson'}});
 }}));assert.equal(seen,1);assert.deepEqual(result,demo);
});
test('rejects unapproved, unsupported, aborted, accidental credentials, oversized or credentialed-destination requests before network',async()=>{
 const aborted=new AbortController();aborted.abort();for(const update of [{approved:false},{provider:'random'},{signal:aborted.signal},
   {topic:'t'.repeat(48)},{topic:'Bearer '+ 'a'.repeat(40)},{token:'sk-'+ 'a'.repeat(40)},{topic:'a'.repeat(281)},
   {context:'x'.repeat(321)},{context:'\u202eunsafe'},{locale:'other'},{endpoint:'https://username:password@relay.example'}]){
   let calls=0;await assert.rejects(requestTeachingLesson({...base,...update},async()=>{calls++;return ''}));assert.equal(calls,0);
 }
});
test('no provider fallback, partial or late playback; valid wrapped answers accepted, extra text rejected',async()=>{
 const doc=JSON.stringify(demoTeachingLesson());let calls=0;
 await assert.rejects(requestTeachingLesson(base,async()=>{calls++;throw Error('offline')}),/offline/);assert.equal(calls,1);
 const stopped=new AbortController();await assert.rejects(requestTeachingLesson({...base,signal:stopped.signal},async()=>{stopped.abort();return doc}),/stopped/);
 const wrapped=await requestTeachingLesson(base,async()=>'\x60\x60\x60json\n'+doc+'\n\x60\x60\x60');assert.equal(wrapped.steps.length,3);
 for(const bad of [doc+' more',doc.slice(0,-2),'x'.repeat(16001),base.token])await assert.rejects(requestTeachingLesson(base,async()=>bad),/usable/);
});
test('invalid model geometry, actions, metadata, quizzes and excessive timelines fail closed as a whole',()=>{
 for(const alter of [x=>{x.action='launch'},x=>{x.steps[0].tool_calls=[]},x=>{x.steps[0].scene.elements[0].url='https://example.test/'},
 x=>{x.steps[2].quiz.answerIndex=8},x=>{x.steps[2].quiz.choices=['a',' A']},x=>{delete x.steps[2].quiz},
 x=>{x.steps[0].caption='\u2066bad'},x=>{x.steps[0].scene.elements[0].durationMs=30001},x=>{x.steps=Array(7).fill(x.steps[2])}]){
  const demo=demoTeachingLesson();alter(demo);assert.throws(()=>parseTeachingLesson(demo),/usable/);
 }
});
function harness(){
 let active=true,callback;const pending=new Map(),stops=[];
 const native={addListener(_,fn){callback=fn;return{remove(){callback=undefined;}}},speak(caption,locale,rate,voice,id){
  assert.equal(rate,1);assert.equal(voice,null);return new Promise((ok,no)=>pending.set(id,{ok,no,caption,locale}));
 },async stopLessonSpeech(id){stops.push(id);}};
 const session=lessonSpeechSession(native,()=>active);
 return {session,stops,pending,focus(value){active=value;},emit(e){callback?.(e);},latest(){return [...pending.keys()].at(-1);}};
}
test('TTS cues start on actual matching voice callback, publish bounded native word timing, and finish only at done',async()=>{
 const h=harness();let starts=0;const words=[];
 const result=h.session.speak('Move east','en-IN',()=>starts++,(a,b)=>words.push([a,b]));const id=h.latest();
 assert.ok(id<0);h.emit({id:id-1,phase:'speaking'});assert.equal(starts,0);
 h.emit({id,phase:'speaking'});h.emit({id,phase:'speaking',wordStart:0,wordEnd:4});
 h.emit({id,phase:'speaking',wordStart:0,wordEnd:4});h.emit({id,phase:'speaking',wordStart:5,wordEnd:60});
 h.emit({id,phase:'speaking',wordStart:5,wordEnd:9});assert.equal(starts,1);assert.deepEqual(words,[[0,4],[5,9]]);
 h.pending.get(id).ok(true);assert.equal(await result,'done');assert.deepEqual(h.stops,[]);h.session.dispose();
});
test('stop, seek/replay and background invalidate stale speech; no autostart after returning',async()=>{
 const h=harness();let starts=0;
 const one=h.session.speak('First','en-IN',()=>starts++),first=h.latest();const two=h.session.speak('दूसरा','hi-IN',()=>starts++),second=h.latest();
 assert.equal(await one,'stopped');assert.deepEqual(h.stops,[first]);h.emit({id:first,phase:'speaking'});assert.equal(starts,0);
 h.focus(false);h.session.stop();h.emit({id:second,phase:'speaking'});h.pending.get(second).ok(true);assert.equal(await two,'stopped');h.focus(true);
 assert.equal(starts,0);assert.deepEqual(h.stops,[first,second]);h.session.dispose();assert.equal(await h.session.speak('Next','en-IN',()=>starts++),'stopped');
});
test('absent offline voice or missing start cue reported honestly, without simulated narration',async()=>{
 const silent=lessonSpeechSession(null,()=>true);assert.equal(silent.available,false);assert.equal(await silent.speak('Words','en-IN',()=>assert.fail()),'unavailable');
 const h=harness();let p=h.session.speak('Words','en-IN',()=>assert.fail());h.pending.get(h.latest()).ok(true);assert.equal(await p,'unavailable');
 p=h.session.speak('Words','hi-IN',()=>assert.fail());h.pending.get(h.latest()).no({code:'VOICE_NO_LANGUAGE'});assert.equal(await p,'unavailable');
});
test('leaving mid-stream cancels the running relay request, never parses a partial sketch or retries',async()=>{
 const owner=new AbortController();let count=0,seenAbort=false,readerCancelled=false;
 let markReading;const reading=new Promise(r=>{markReading=r});
 const job=requestTeachingLesson({...base,signal:owner.signal},opts=>streamAssistantChat({...opts,fetchImpl:async(_url,init)=>{
  count++;init.signal.addEventListener('abort',()=>{seenAbort=true;});
  return new Response(new ReadableStream({
    start(c){c.enqueue(new TextEncoder().encode(JSON.stringify({type:'delta',text:'{"version":1,'})+'\n'));},
    pull(){markReading()},cancel(){readerCancelled=true;}
  }),{headers:{'Content-Type':'application/x-ndjson'}});
 }}));await reading;owner.abort();await assert.rejects(job,/stopped/);assert.equal(count,1);assert.equal(seenAbort,true);assert.equal(readerCancelled,true);
});
test('native lifecycle errors during playback do not leave a phantom speaking owner',async()=>{
 const h=harness();let starts=0;const p=h.session.speak('Still here','en-IN',()=>starts++),id=h.latest();
 h.emit({id,phase:'speaking'});assert.equal(starts,1);h.pending.get(id).no({code:'VOICE_CANCELED'});
 assert.equal(await p,'stopped');h.emit({id,phase:'speaking'});assert.equal(starts,1);h.session.stop();assert.deepEqual(h.stops,[]);
});

test('a drawing follow-up includes only opted-in geometry, visible labels and bounded stroke samples',()=>{
 const demo=demoTeachingLesson().steps[0].scene;
 const scene={...demo,title:'private document name',elements:[...demo.elements,
   {kind:'stroke',id:'privateId',startMs:0,durationMs:200,color:'blue',points:Array.from({length:100},(_,i)=>[i/100,.75])}]};
 const plain=teachingRequestText('Why?', 'en-IN');
 assert.doesNotMatch(plain,/"drawing":/);
 const prompt=teachingRequestText('Why?', 'hi-IN', undefined, scene);
 const data=JSON.parse(prompt.split('\n').at(-1));
 assert.equal(data.drawing[0].kind,'arrow');assert.equal(data.drawing[1].text,'1. East');
 assert.equal(data.drawing.at(-1).sample.length,12);
 assert.deepEqual(data.drawing.at(-1).sample.at(-1),[.99,.75]);
 assert.doesNotMatch(prompt,/privateId|private document name/);
 assert.throws(()=>teachingRequestText('Why?', 'en-IN',undefined,{...scene,elements:[]}));
});
test('offline caption edit changes only the chosen step and round-trips through saved lesson validation',()=>{
  const original=demoTeachingLesson(), edited=editTeachingCaption(original,1,'  नई व्याख्या  ');
  assert.equal(edited.steps[1].caption,'नई व्याख्या');
  assert.deepEqual(edited.steps[1].scene,original.steps[1].scene);
  assert.deepEqual(edited.steps[2],original.steps[2]);
  assert.notEqual(original.steps[1].caption,edited.steps[1].caption);
  assert.deepEqual(parseTeachingLesson(JSON.parse(JSON.stringify(edited))),edited);
  for(const [index,text] of [[-1,'good'],[3,'good'],[1.5,'good'],[0,' '],[0,'line\nbreak'],[0,'x'.repeat(321)]])
    assert.throws(()=>editTeachingCaption(original,index,text),/nonempty caption/);
});

import {motionLesson} from '../src/motionLesson.ts';
test('integrated velocity lesson uses the actual parabola and a zero-slope maximum',()=>{
 for(const lang of ['en-IN','hi-IN']){
  const lesson=motionLesson(lang);
  const curve=lesson.steps[2].scene.elements.find(e=>e.id==='height');
  assert.equal(curve.points[0][1],curve.points.at(-1)[1]);
  assert.equal(curve.points[20][1],Math.min(...curve.points.map(p=>p[1])));
  assert.equal(lesson.steps[2].quiz.choices[lesson.steps[2].quiz.answerIndex],'−10 m/s');
 }
});
test('reviewed AI flowchart lays out bounded editable steps and rejects malformed content',async()=>{
 const payload={title:'Water cycle',steps:['Evaporation','Condensation','Rain','Collection'].map(label=>({label,caption:label})),quiz:demoTeachingLesson().steps[2].quiz};
 const ask=()=>requestTeachingLesson({...base,flow:true},async opts=>{
  assert.equal(opts.messages[0].content,teachingRequestText(base.topic,base.locale,base.context,undefined,true));
  return JSON.stringify(payload);
 });
 const lesson=await ask();
 assert.deepEqual(lesson.steps.map(s=>s.scene.elements.length),[2,5,8,11]);
 payload.steps[2].label='Rain\nInjected';
 await assert.rejects(ask());
 payload.steps[2].label='Collection';
 await assert.rejects(ask());
});
