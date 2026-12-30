import {test} from 'node:test';
import assert from 'node:assert/strict';
import {createTeachingPlayback,teachingDrawingTime} from '../src/teachingPlayback.ts';
import {appendInk,inkPoint,keepInk,MAX_INK_LINES} from '../src/teachingInk.ts';
const beats=[{caption:'one',durationMs:1200},{caption:'two',durationMs:1500}];
function setup(){
 let now=1000, calls=[],frames=[];
 const speech={available:true,stop(){},speak(text,lang,start,range){return new Promise(r=>calls.push({text,lang,start,range,done:r}));}};
 const p=createTeachingPlayback(beats,speech,f=>frames.push(f),()=>now);
 return {p,calls,frames,speech,advance(ms){now+=ms;p.tick();}};
}
test('narrated drawings start at actual speech, cannot outrun voice, and captions advance with the scene',async()=>{
 const {p,calls,advance}=setup();p.play(true,'hi-IN');advance(100);assert.equal(p.get().timeMs,0);
 calls[0].start();advance(1200);assert.equal(p.get().status,'waitingVoice');assert.equal(p.get().index,0);
 calls[0].done('done');await Promise.resolve();assert.equal(p.get().index,1);assert.equal(calls[1].lang,'hi-IN');
 calls[1].start();calls[1].done('done');await Promise.resolve();advance(1400);assert.equal(p.get().status,'playing');
 advance(100);assert.deepEqual(p.get(),{index:1,status:'finished',timeMs:1500});
});
test('pause and seek invalidate callbacks; silent seek resumes at the selected offset; narration restarts the sentence',async()=>{
 const {p,calls,advance}=setup();p.play(true);calls[0].start();advance(400);p.pause();
 p.select(1,900);calls[0].done('done');await Promise.resolve();assert.equal(p.get().timeMs,900);
 p.play(false);advance(100);assert.equal(p.get().timeMs,1000);p.pause();p.play(true);
 assert.equal(p.get().timeMs,0);assert.equal(calls[1].text,'two');p.dispose();calls[1].start();calls[1].done('done');
 await Promise.resolve();assert.equal(p.get().status,'startingVoice');
});
test('missing offline voice, no-start, and stalled completion report errors; no silent pretend narration',async()=>{
 const {p,calls,advance,speech}=setup();speech.available=false;p.play(true);assert.equal(p.get().status,'voiceError');
 speech.available=true;p.play(true);advance(12001);assert.equal(p.get().status,'voiceError');calls[0].start();
 p.play(true);calls[1].start();advance(181000);assert.equal(p.get().status,'voiceError');
});
test('selection clamps time, rejects invalid indices; replay starts clean and every drawing gets a visible interval',()=>{
 const {p,advance}=setup();p.select(2);assert.equal(p.get().index,0);p.select(1,99999);assert.equal(p.get().timeMs,1500);
 p.play(false);advance(1500);assert.equal(p.get().status,'finished');p.play(false);assert.deepEqual(p.get(),{index:0,timeMs:0,status:'playing'});
});
test('learner ink is normalized, bounded and rejects invalid board coordinates',()=>{
 assert.deepEqual(inkPoint(20,4,100,10),[.2,.4]);for(const x of [-1,200,NaN])assert.equal(inkPoint(x,1,100,10),null);
 const first=appendInk([],[0,0]);assert.equal(appendInk(first,[.001,.001]),first);
 const full=Array.from({length:MAX_INK_LINES},()=>first);assert.equal(keepInk(full,first),full);
 assert.deepEqual(keepInk([],[]),[]);assert.equal(keepInk([],[[1,1]])[0].length,1);
});

test('utterance range bounds visible ink to spoken words and ignores old or malformed offsets',async()=>{
 const {p,calls,advance}=setup();p.play(true);calls[0].start();calls[0].range(0,1);advance(900);
 assert.equal(p.get().timeMs,400);assert.deepEqual(p.get().word,[0,1]);calls[0].range(1,2);advance(1200);
 assert.equal(p.get().timeMs,800);calls[0].range(0,1);calls[0].range(2,4);assert.deepEqual(p.get().word,[1,2]);
 p.select(1);calls[0].range(2,3);assert.equal(p.get().word,undefined);
});

test('a short authored drawing spreads across the spoken beat, not only its first second',()=>{
 assert.equal(teachingDrawingTime(2500,5000,1000),500);
 assert.equal(teachingDrawingTime(9000,5000,1000),1000);
 assert.equal(teachingDrawingTime(-1,5000,1000),0);
});

test('step-only replay stops on the requested drawing, scaled time stays aligned after seeking',()=>{
 const {p,advance}=setup();
 p.play(false,'en-IN',1.2,true);advance(500);assert.equal(p.get().timeMs,600);
 advance(500);assert.deepEqual(p.get(),{index:0,timeMs:1200,status:'paused'});
 p.select(0,425);p.play(false,'en-IN',.85);advance(500);assert.equal(p.get().timeMs,850);
 p.pause();p.play(false,'en-IN',1);advance(350);assert.equal(p.get().index,1);
});
test('narration rate follows the drawing and single-step replay waits for speech completion',async()=>{
 const {p,speech,advance}=setup();
 let finish;
 speech.speak=(text,lang,start,range,speed)=>{
   assert.equal(speed,1.2);start();range(1,3);return new Promise(resolve=>{finish=resolve;});
 };
 p.play(true,'en-IN',1.2,true);advance(1000);assert.equal(p.get().status,'waitingVoice');
 finish('done');await Promise.resolve();
 assert.deepEqual(p.get(),{index:0,timeMs:1200,status:'paused'});
});

test('a TTS engine that stops sending ranges leaves at most 250 ms of ink after completion',async()=>{
 const {p,calls,advance}=setup();
 p.play(true);calls[0].start();calls[0].range(0,1);advance(2500);
 assert.equal(p.get().timeMs,400);
 calls[0].done('done');await Promise.resolve();advance(255);
 assert.equal(p.get().index,1);
});

test('narration resumes with the selected Hindi/English word; native suffix ranges highlight the original caption',async()=>{
 let t=0,stops=0,calls=[];
 const cap='बल और गति • two moving wheels', durationMs=2900;
 const player=createTeachingPlayback([{caption:cap,durationMs}],{available:true,stop(){stops++;},speak(text,_lang,start,range){
   return new Promise(resolve=>calls.push({text,start,range,resolve}));
 }},()=>{},()=>t);
 const ms=(n)=>durationMs*n/cap.length;
 player.select(0,ms(cap.indexOf('गति')+1));player.play(true,'hi-IN');
 assert.equal(calls[0].text,'गति • two moving wheels');
 assert.equal(player.get().timeMs,ms(cap.indexOf('गति')));
 calls[0].start();calls[0].range(0,3);assert.deepEqual(player.get().word,[cap.indexOf('गति'),cap.indexOf('गति')+3]);
 player.pause();player.select(0,ms(cap.indexOf('moving')+2));player.play(true);
 assert.equal(calls[1].text,'moving wheels');const before=player.get();
 calls[0].range(2,4);calls[0].resolve('done');await Promise.resolve();assert.deepEqual(player.get(),before);
 calls[1].start();calls[1].range(7,13);assert.deepEqual(player.get().word,[cap.indexOf('wheels'),cap.length]);
 calls[1].range(-1,3);calls[1].range(0,14);assert.deepEqual(player.get().word,[cap.indexOf('wheels'),cap.length]);
 calls[1].resolve('done');await Promise.resolve();t+=500;player.tick();assert.equal(player.get().status,'finished');
 assert.ok(stops>0);player.dispose();
});
