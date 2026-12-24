// Foreground-only half-duplex conversation for a single model. No wall-clock or
// microphone can start it independently; the UI must call start after a tap.
export type SceneVoicePhase='idle'|'starting'|'listening'|'applying'|'ended';
export type SceneVoiceState={phase:SceneVoicePhase;turn:number;notice:string};
type Timer=ReturnType<typeof setTimeout>;
type Driver={
  now():number; later(fn:()=>void,ms:number):Timer; clear(id:Timer):void;
  allowed():boolean; busy():boolean;
  listen(id:number):Promise<string>; stopRequest(id:number):Promise<void>;
  command(text:string):void; stopScene():void; state(state:SceneVoiceState):void;
};
const limit=45_000, maxTurns=6;
let nextId=1_650_000_000;
export function sceneStop(raw:string){
  return /^(?:(?:hey )?arrow |एरो )?(?:stop|stop listening|stop scene|stop everything|cancel|bas|band karo|ruk jao|ruko|रुको|बस|बंद करो|रुक जाओ|स्टॉप)$/iu.test(raw.trim().replace(/[.!?।]+$/u,''));
}
export function usableSceneTranscript(raw:string):string|null {
  if(typeof raw!=='string'||raw.length>160||/[\u0000-\u001f\u007f\u202a-\u202e\u2066-\u2069]|https?:|www\.|@/iu.test(raw)||
     /(?:\b(?:password|passcode|otp|verification code|api key|token|secret|cvv)\b|पासवर्ड|ओटीपी|पिन कोड|(?:[0-9०-९][ -]?){5}|(?:sk-|ghp_|github_pat_|AIza)[\w-]{8,})/iu.test(raw))return null;
  return raw.trim()||null;
}
export function createSceneVoiceLoop(d:Driver){
  let epoch=0,active=false,turn=0,deadline=0,startAt=0,request:number|null=null;
  let deadlineTimer:Timer|null=null,between:Timer|null=null;
  function emit(phase:SceneVoicePhase,notice:string){d.state({phase,turn,notice});}
  function valid(e:number){return active&&epoch===e&&d.allowed()&&d.now()>=startAt&&d.now()<deadline;}
  function stop(notice='Scene listening stopped.'){
    ++epoch;active=false;
    if(deadlineTimer!==null)d.clear(deadlineTimer);deadlineTimer=null;
    if(between!==null)d.clear(between);between=null;
    const id=request;request=null;
    if(id!==null)void d.stopRequest(id).catch(()=>{});
    emit('ended',notice);
  }
  async function next(e:number){
    between=null;
    if(!valid(e)){if(active&&epoch===e)stop('Scene conversation ended.');return;}
    if(d.busy()){stop('Scene listening paused for narration or generation.');return;}
    if(request!==null||turn>=maxTurns){stop('Scene conversation finished.');return;}
    ++turn;const id=++nextId;
    if(nextId>=1_699_999_999)nextId=1_650_000_000;
    request=id;emit('starting','Preparing offline microphone…');
    try{
      const result=await d.listen(id);
      if(confirmed(id,e)===false)return;
      request=null;
      if(!valid(e)||d.busy()){stop('Scene listening stopped.');return;}
      if(sceneStop(result)){stop('Scene stopped.');d.stopScene();return;}
      const text=usableSceneTranscript(result);
      if(!text){stop('No usable scene command. Tap to try again.');return;}
      emit('applying','Applying scene command…');
      d.command(text); // single final ASR result only; never partials
      if(!valid(e)||turn>=maxTurns||d.busy()){if(active&&epoch===e)stop('Scene conversation finished.');return;}
      between=d.later(()=>{void next(e);},550);
    }catch(error){
      if(!confirmed(id,e))return;
      request=null;
      const code=String((error as {code?:string}|null)?.code??'');
      stop(code==='VOICE_BUSY'?'Microphone busy. Tap to retry.':code==='VOICE_NO_LANGUAGE'?'Offline language not installed.':code==='VOICE_NO_MATCH'?'No speech heard. Tap to try again.':'Offline recognition stopped. Use touch or try again.');
    }
  }
  function confirmed(id:number,e:number){return active&&epoch===e&&request===id;}
  function start(){
    if(active||!d.allowed()||d.busy())return false;
    active=true;turn=0;startAt=d.now();deadline=startAt+limit;
    const e=++epoch;
    deadlineTimer=d.later(()=>{if(active&&epoch===e)stop('Scene conversation expired.');},limit);
    void next(e);return true;
  }
  function progress(id:number){if(request===id&&valid(epoch))emit('listening','Listening on device…');}
  return {start,stop,progress,active:()=>active};
}
