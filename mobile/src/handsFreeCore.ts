import {voiceReplyQueue} from './voiceReplyQueue.ts';
import {phoneIntent,type VoiceIntent} from './voiceIntent.ts';
import type {AssistantMessage} from './assistantTransport.ts';

export type ListenMode='wake'|'question'|'follow';
export type VoiceStage=ListenMode|'waiting'|'speaking';
export const SESSION_MS=180000;
export const VOICE_WINDOWS=[
  {ms:SESSION_MS,turns:6},
  {ms:600000,turns:20},
  {ms:60000,turns:6},
] as const;
const wake=/^(?:hey|हे|हाय)[ ,]+(?:arrow|aero|एरो|ऐरो)(?=$|[\s,.!?।])/iu;
const stop=/^(?:(?:arrow|aero|एरो|ऐरो)[ ,]+)?(?:please )?(?:stop|stop everything|stop listening|end conversation|cancel|ruk(?: jao?|o)|bas|suno mat|band (?:karo|kar do)|bas karo|बस(?: करो)?|रुको|रुक जा(?:ओ)?|बंद (?:करो|कर दो)|स्टॉप|स्टॉप लिसनिंग)[.!?।]*$/iu;
const privateContent=/[\p{Cc}\p{Cf}]|\b(?:o[ .-]*t[ .-]*p|passcode|password|cvv|bearer|pin|api key|one[- ]time (?:password|code))\b|पासवर्ड|ओ[ .-]*टी[ .-]*पी|\p{N}(?:[ -]*\p{N}){3}|sk-|gh[pousr]_|github_pat_|[^\s@]+@[^\s@]+\.[^\s@]+/iu;
export function privateVoiceText(value:string,token:string){return (!!token&&value.includes(token)) || privateContent.test(value);}

export function heard(raw:string,mode:ListenMode,token:string) {
  const text=raw.trim().normalize('NFC');
  const matched=wake.test(text);
  const body=text.replace(wake,'').replace(/^[\s,.!?।]+/u,'');
  if(stop.test(body))return {kind:'stop'} as const;
  if(mode==='wake'&&!matched)return {kind:'ignore'} as const;
  if(!body)return {kind:matched?'ready':'ignore'} as const;
  if(body.length>700||privateVoiceText(body,token))
    return {kind:'private'} as const;
  return {kind:'ask',body} as const;
}

type Session={
  token:string;signal:AbortSignal;
  listen:()=>Promise<string>;
  route?:(intent:VoiceIntent)=>void;
  localOnly?:boolean;
  skipWake?:boolean;
  readAloud?:boolean;
  streamSpeech?:boolean;
  turns?:6|20;
  bindReply?:(turn:AbortController|null)=>void;
  say:(s:string,signal:AbortSignal)=>Promise<void|'interrupted'>;
  ask:(messages:AssistantMessage[],onDelta:(part:string)=>void,signal:AbortSignal)=>Promise<string>;
  stage:(name:VoiceStage)=>void;
  display:(question:string,answer:string)=>void;
  pause:()=>Promise<void>;
};
export async function converse(s:Session){
  const history:AssistantMessage[]=[];
  let mode:ListenMode=s.skipWake?'question':'wake',misses=0,turns=0;
  while(!s.signal.aborted && turns<(s.turns===20?20:6)){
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
      if(s.skipWake && mode!=='wake')return 'Wake session ended.';
      mode='wake';
      if(++misses>=6)return 'No wake phrase heard. Session ended.';
    }else if(input.kind==='ready'){
      mode='question';misses=0;
    }else if(input.kind==='ask'){
      misses=0;
      const intent=phoneIntent(input.body);
      if(intent){
        if(intent.kind==='unsupported'||!s.route)return 'This phone request was not sent or executed. Use the phone controls to review supported actions.';
        s.route(intent);
        return 'Microphone stopped. Review the local phone request before doing anything.';
      }
      if(s.localOnly)return 'No supported phone command matched. Nothing was sent or executed.';
      const question:AssistantMessage={role:'user',content:input.body};
      const result=await replyTurn(s,[...history,question],input.body);
      if(s.signal.aborted)return;
      if(result.kind==='private')return 'Possible private content. Speech and follow-ups stopped. Check the reply on screen.';
      if(result.kind==='complete'){
        history.push(question,{role:'assistant',content:result.spoken});
        if(history.length>6)history.splice(0,2);
      }
      mode='follow';turns++;
    }
    if(!s.signal.aborted)await s.pause();
  }
  return 'Voice session ended.';
}

// A user can skip a turn while the relay is still sending text. The session
// keeps only complete exchanges, and a late chunk has no access to the next turn.
async function replyTurn(s:Session,messages:AssistantMessage[],question:string){
  const turn=new AbortController(),signal=turn.signal;
  const cancel=()=>turn.abort();
  s.signal.addEventListener('abort',cancel,{once:true});
  const say=(text:string)=>s.say(text,signal);
  const queue=s.streamSpeech&&s.readAloud!==false?voiceReplyQueue({
    signal,privateText:t=>privateVoiceText(t,s.token),say,
    beforeSpeak:()=>s.stage('speaking'),
  }):null;
  let preview='',streamed=false,closed=false,privateReply=false;
  try{
    s.bindReply?.(turn);
    s.stage('waiting');
    s.display(question,'');
    const reply=await s.ask(messages,part=>{
      if(closed||signal.aborted||typeof part!=='string'||!part)return;
      if(preview.length<1800){
        preview=(preview+part).slice(0,1800);
        s.display(question,preview);
      }
      streamed=true;
      queue?.append(part);
    },signal);
    closed=true;
    if(signal.aborted)return {kind:'skipped'} as const;
    privateReply=privateVoiceText(reply.replace(/[\r\n\t]/g,' '),s.token);
    s.display(question,reply);
    if(queue&&streamed)await queue.finish(privateReply);
    if(privateReply)return {kind:'private'} as const;
    const spoken=Array.from(reply).slice(0,740).join('');
    if(!signal.aborted&&s.readAloud!==false&&spoken&&!(queue&&streamed)){
      s.stage('speaking');
      await say(spoken);
    }
    if(!signal.aborted)return {kind:'complete',spoken} as const;
  }catch(err){
    if(!signal.aborted)throw err;
  }finally{
    closed=true;
    queue?.discard();
    s.signal.removeEventListener('abort',cancel);
    s.bindReply?.(null);
  }
  return privateReply?{kind:'private'} as const:{kind:'skipped'} as const;
}
