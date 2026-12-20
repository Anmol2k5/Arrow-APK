import type {AssistantMessage} from './assistantTransport.ts';

export type ListenMode='wake'|'question'|'follow';
export type VoiceStage=ListenMode|'waiting'|'speaking';
export const SESSION_MS=180000;
const wake=/^(?:hey[ ,]+(?:arrow|aero)|हे[ ,]+(?:एरो|ऐरो)|हे[ ,]+arrow)(?=$|[\s,.!?।])/iu;
const stop=/^(?:stop|stop listening|end conversation|बस|रुको|बंद करो)[.!?।]*$/iu;

export function heard(raw:string,mode:ListenMode,token:string) {
  const text=raw.trim().normalize('NFC');
  const matched=wake.test(text);
  const body=text.replace(wake,'').replace(/^[\s,.!?।]+/u,'');
  if(stop.test(body))return {kind:'stop'} as const;
  if(mode==='wake'&&!matched)return {kind:'ignore'} as const;
  if(!body)return {kind:matched?'ready':'ignore'} as const;
  if(body.length>700||body.includes(token)||/[\p{Cc}\p{Cf}]|\b(?:otp|passcode|password|cvv|bearer|pin|api key)\b|पासवर्ड|ओटीपी|\p{N}{4,}|sk-/iu.test(body))
    return {kind:'private'} as const;
  return {kind:'ask',body} as const;
}

type Session={
  token:string;signal:AbortSignal;
  listen:()=>Promise<string>;
  say:(s:string)=>Promise<void>;
  ask:(messages:AssistantMessage[])=>Promise<string>;
  stage:(name:VoiceStage)=>void;
  display:(question:string,answer:string)=>void;
  pause:()=>Promise<void>;
};
export async function converse(s:Session){
  const history:AssistantMessage[]=[];
  let mode:ListenMode='wake',misses=0,turns=0;
  while(!s.signal.aborted && turns<6){
    s.stage(mode);
    let text:string;
    try{text=await s.listen();}
    catch(e){
      if(!['VOICE_NO_MATCH','VOICE_TIMEOUT'].includes((e as {code?:string})?.code??''))throw e;
      text='';
    }
    if(s.signal.aborted)return;
    const input=heard(text,mode,s.token);
    if(input.kind==='stop')return 'Voice session stopped.';
    if(input.kind==='private')return 'Possible private information or long message. Session stopped before sending.';
    if(input.kind==='ignore'){
      mode='wake';
      if(++misses>=6)return 'No wake phrase heard. Session ended.';
    }else if(input.kind==='ready'){
      mode='question';misses=0;
    }else if(input.kind==='ask'){
      misses=0;
      s.stage('waiting');
      s.display(input.body,'');
      history.push({role:'user',content:input.body});
      const reply=await s.ask(history.slice(-7));
      if(s.signal.aborted)return;
      s.display(input.body,reply);
      const spoken=Array.from(reply).slice(0,740).join('');
      history.push({role:'assistant',content:spoken});
      s.stage('speaking');
      await s.say(spoken);
      mode='follow';turns++;
    }
    if(!s.signal.aborted)await s.pause();
  }
  return 'Voice session ended.';
}
