import type {TeachingSpeed} from './teachingPlayback.ts';
// Native owns synthesis. Matching native events, not estimated durations, drive the
// cue and completion. The caller may run silent animation when it explicitly chooses.
type Language = 'en-IN' | 'hi-IN';
export type LessonSpeech = 'done'|'stopped'|'unavailable';
export interface NativeLessonSpeech {
  speak(text:string,locale:Language,rate:TeachingSpeed,voice:null,id:number):Promise<boolean>;
  stopLessonSpeech(id:number):Promise<void>;
  addListener(event:'onVoiceProgress',callback:(event:unknown)=>void):{remove():void};
}
type Cue = {
  id:number; caption:string; started:boolean; last:number;
  start:()=>void; range?: (start:number,end:number)=>void; settle:(v:LessonSpeech)=>void;
};
let lastId=0;
function newId(){ if(lastId<=-2_000_000_000)lastId=0; return --lastId; }
export function lessonSpeechSession(native:NativeLessonSpeech|null,foreground:()=>boolean) {
  let pending:Cue|null=null,disposed=false,released:Promise<void>=Promise.resolve();
  const subscription=native?.addListener('onVoiceProgress',event=>{
    if(!foreground()||!pending||!event||typeof event!=='object')return;
    const cue=pending, ev=event as Record<string,unknown>;
    if(ev.id!==cue.id||ev.phase!=='speaking')return;
    if(!cue.started){cue.started=true;cue.start();}
    if(pending!==cue)return;
    const {wordStart:a,wordEnd:b}=ev;
    if(typeof a==='number'&&typeof b==='number'&&Number.isInteger(a)&&Number.isInteger(b)&&a>=0&&a>cue.last&&a<b&&b<=cue.caption.length){
      cue.last=a;cue.range?.(a,b);
    }
  });
  const finish=(cue:Cue,result:LessonSpeech)=>{ if(cue===pending){pending=null;cue.settle(result);} };
  const stop=()=>{
    const prior=pending;
    if(!prior)return;
    finish(prior,'stopped'); // invalidate ownership before native cleanup
    try { released=native?.stopLessonSpeech(prior.id).catch(()=>{})??Promise.resolve(); } catch { released=Promise.resolve(); }
  };
  return {
    available:!!native,
    speak(caption:string,locale:Language,onStart:()=>void,onRange?:(start:number,end:number)=>void,rate:TeachingSpeed=1):Promise<LessonSpeech>{
      stop();
      if(disposed||!foreground()) return Promise.resolve('stopped');
      if(!native||!caption.trim()||caption!==caption.trim()||caption.length>320||!['en-IN','hi-IN'].includes(locale)) return Promise.resolve('unavailable');
      return new Promise(resolve=>{
        const cue:Cue={id:newId(),caption,started:false,start:onStart,range:onRange,last:-1,settle:resolve};
        pending=cue;
        // Native enforces exact offline/non-network voice, foreground activity, timeout
        // and activity destruction cleanup. No microphone, HTTP or recording request.
        try {
          void native.speak(caption,locale,rate,null,cue.id).then(ok=>finish(cue,
            !foreground()?'stopped':(ok&&cue.started?'done':'unavailable')),e=>finish(cue,
              !foreground()||e?.code==='VOICE_CANCELED'?'stopped':'unavailable'));
        } catch { finish(cue,'unavailable'); }
      });
    },
    stop,
    stopAndWait(){stop();return released;},
    dispose(){disposed=true;stop();subscription?.remove();}
  };
}
