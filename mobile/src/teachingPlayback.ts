// Single owner for play, drawing time, caption and audio completion. All callbacks
// carry the current epoch: Stop / Seek / replacement always wins over late speech.
export type TeachingLanguage = 'en-IN'|'hi-IN';
export type TeachingSpeed = 0.85 | 1 | 1.2;
type Speech = { available:boolean; speak(text:string, lang:TeachingLanguage, onStart:()=>void, onRange?:(start:number,end:number)=>void,rate?:TeachingSpeed):Promise<'done'|'stopped'|'unavailable'>; stop():void };
export type TeachingFrame = {word?:readonly [number,number];index:number; timeMs:number; status:'ready'|'startingVoice'|'playing'|'waitingVoice'|'paused'|'finished'|'voiceError'};
export type TeachingBeat = {caption:string; durationMs:number};
const READY:TeachingFrame={index:0,timeMs:0,status:'ready'};
export function teachingDrawingTime(timeMs:number,beatDuration:number,drawingDuration:number):number {
  if (![timeMs,beatDuration,drawingDuration].every(Number.isFinite)||beatDuration<=0||drawingDuration<=0)return 0;
  return Math.max(0,Math.min(1,timeMs/beatDuration))*drawingDuration;
}
export function createTeachingPlayback(beats:readonly TeachingBeat[], speech:Speech, emit:(f:TeachingFrame)=>void,
  time:()=>number=()=>performance.now()) {
  if (!beats.length || beats.length>64 || beats.some(s=>!Number.isFinite(s.durationMs)||s.durationMs<0||s.durationMs>180_000||!s.caption.trim()))
    throw Error('No playable lesson.');
  let frame={...READY},epoch=0,origin=0,startedAt=0,utteranceDone=false,voiceMode=false,lang:TeachingLanguage='en-IN',closed=false;
  let speed:TeachingSpeed=1,stepOnly=false;
  let wordCeiling:number|null=null;
  const duration=()=>Math.max(600,beats[frame.index].durationMs);
  function update(f:Partial<TeachingFrame>) {if(!closed){frame={...frame,...f};emit({...frame});}}
  function invalidate(){++epoch;if(voiceMode)speech.stop();voiceMode=false;utteranceDone=false;wordCeiling=null;
    if(frame.word){const {word,...withoutWord}=frame;frame=withoutWord;}
  }
  function select(index:number,offset=0) {
    if(closed||!Number.isInteger(index)||index<0||index>=beats.length||!Number.isFinite(offset))return;
    invalidate();
    update({index,timeMs:Math.max(0,Math.min(Math.max(600,beats[index].durationMs),offset)),status:'paused'});
  }
  function pause(){
    if(closed)return;
    const active=frame.status==='playing'||frame.status==='waitingVoice'||frame.status==='startingVoice';
    if(!active)return;
    const pos=frame.status==='playing'?Math.min(duration(),wordCeiling??duration(),Math.max(frame.timeMs,(time()-origin)*speed)):frame.timeMs;
    invalidate();update({timeMs:pos,status:'paused'});
  }
  function begin(index:number, mode:boolean, offset:number) {
    invalidate();
    const g=epoch;voiceMode=mode;startedAt=time();origin=startedAt-offset/speed;utteranceDone=!mode;
    update({index,timeMs:offset,status:mode?'startingVoice':'playing'});
    if(!mode)return;
    const reject=()=>{if(!closed&&epoch===g){invalidate();update({status:'voiceError'});}};
    if(!speech.available){reject();return;}
    // Calling native speech inside this gesture (or preceding explicit play sequence)
    // never requests microphone permission. Lack of a local voice is explicit.
    try {void speech.speak(beats[index].caption,lang,()=>{
      if(closed||epoch!==g||frame.status!=='startingVoice')return;
      origin=time();update({timeMs:0,status:'playing'});
    },(start,end)=>{
      if(closed||epoch!==g||!['playing','waitingVoice'].includes(frame.status)||utteranceDone)return;
      const length=beats[index].caption.length;
      if(!Number.isInteger(start)||!Number.isInteger(end)||start<0||end<=start||end>length||
         (frame.word && start<frame.word[0]))return;
      // Track the word the OS actually speaks. Between word events, ink may
      // advance to that word's end, but never run ahead into the next phrase.
      wordCeiling=Math.max(frame.timeMs,duration()*end/length);
      const cursor=Math.max(frame.timeMs,duration()*start/length);
      origin=time()-cursor/speed;update({timeMs:cursor,word:[start,end]});
    },speed).then(result=>{
      if(closed||epoch!==g)return;
      if(result!=='done'||frame.status==='startingVoice'){reject();return;}
      // Some engines emit only the first few ranges. Bound the remaining
      // animation after native completion instead of replaying seconds of silence.
      if(wordCeiling!==null){
        wordCeiling=null;
        const tail=Math.max(frame.timeMs,duration()-250*speed);
        origin=time()-tail/speed;
        delete frame.word;
        update({timeMs:tail});
      }
      utteranceDone=true;if(frame.status==='waitingVoice')tick();
    },reject);}catch{reject();}
  }
  function play(mode:boolean,language:TeachingLanguage='en-IN',rate:TeachingSpeed=1,onlyCurrent=false){
    if(closed||['startingVoice','waitingVoice','playing'].includes(frame.status))return;
    lang=language;stepOnly=onlyCurrent;speed=[0.85,1,1.2].includes(rate)?rate:1;
    const index=frame.status==='finished'?0:frame.index;
    // Android TTS has no portable seek-to-word; restart this sentence and its ink
    // together when resuming narration rather than drawing the wrong explanation.
    begin(index,mode,mode||frame.status==='finished'||frame.timeMs>=duration()?0:frame.timeMs);
  }
  function tick() {
    if(closed)return;
    const now=time();
    if(frame.status==='startingVoice'||(voiceMode&&!utteranceDone&&frame.status!=='paused')){
      if(now-startedAt>(frame.status==='startingVoice'?12_000:180_000)){
        invalidate();update({status:'voiceError'});return;
      }
    }
    if(frame.status!=='playing'&&frame.status!=='waitingVoice')return;
    const next=Math.max(frame.timeMs,Math.min(wordCeiling??duration(),duration(),Math.max(0,(now-origin)*speed)));
    if(next<duration()){if(next!==frame.timeMs)update({timeMs:next});return;}
    if(!utteranceDone){if(frame.status!=='waitingVoice')update({timeMs:duration(),status:'waitingVoice'});return;}
    if(stepOnly){invalidate();update({status:'paused',timeMs:duration()});return;}
    if(frame.index===beats.length-1){invalidate();update({status:'finished',timeMs:duration()});return;}
    begin(frame.index+1,voiceMode,0);
  }
  return {get:()=>({...frame}),play,pause,select,tick,dispose(){if(!closed){closed=true;invalidate();}}};
}
