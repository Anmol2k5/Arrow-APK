import {voiceReplyQueue} from './voiceReplyQueue.ts';
import {phoneIntent,type VoiceIntent} from './voiceIntent.ts';
import type {AssistantMessage} from './assistantTransport.ts';

export type ListenMode='wake'|'question'|'follow';
export type VoiceStage=ListenMode|'waiting'|'speaking';
export const SESSION_MS=180000;
const wake=/^(?:hey[ ,]+(?:arrow|aero)|हे[ ,]+(?:एरो|ऐरो)|हे[ ,]+arrow)(?=$|[\s,.!?।])/iu;
const stop=/^(?:(?:arrow|एरो|ऐरो)[ ,]+)?(?:stop|stop listening|end conversation|ruk ja|ruk jao|bas|suno mat|बस|रुको|रुक जा|रुक जाओ|बंद करो)[.!?।]*$/iu;
const privateContent=/[\p{Cc}\p{Cf}]|\b(?:otp|passcode|password|cvv|bearer|pin|api key|one[- ]time (?:password|code))\b|पासवर्ड|ओटीपी|\p{N}{4,}|sk-|gh[pousr]_|github_pat_|[^\s@]+@[^\s@]+\.[^\s@]+/iu;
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
  say:(s:string)=>Promise<void|'interrupted'>;
  ask:(messages:AssistantMessage[],onDelta?:(part:string)=>void)=>Promise<string>;
  stage:(name:VoiceStage)=>void;
  display:(question:string,answer:string)=>void;
  pause:()=>Promise<void>;
};
export async function converse(s:Session){
  const history:AssistantMessage[]=[];
  let mode:ListenMode=s.skipWake?'question':'wake',misses=0,turns=0;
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
      s.stage('waiting');
      s.display(input.body,'');
      history.push({role:'user',content:input.body});
      let preview='',streamed=false;
      const queue=s.streamSpeech&&s.readAloud!==false?voiceReplyQueue({
        signal:s.signal,privateText:t=>privateVoiceText(t,s.token),say:s.say,
        beforeSpeak:()=>s.stage('speaking'),
      }):null;
      let reply:string;
      try{
        reply=await s.ask(history.slice(-7),part=>{
          if(!s.signal.aborted&&typeof part==='string'){
            if(preview.length<1800){preview=(preview+part).slice(0,1800);s.display(input.body,preview);}
            if(part){streamed=true;queue?.append(part);}
          }
        });
      }catch(err){queue?.discard();throw err;}
      if(s.signal.aborted){queue?.discard();return;}
      s.display(input.body,reply);
      const privateReply=privateVoiceText(reply.replace(/[\r\n\t]/g,' '),s.token);
      if(queue&&streamed)await queue.finish(privateReply);
      if(s.signal.aborted)return;
      if(privateReply)return 'Possible private content. Speech and follow-ups stopped; check the reply on screen.';
      const spoken=Array.from(reply).slice(0,740).join('');
      history.push({role:'assistant',content:spoken});
      if(s.readAloud!==false && spoken && !(queue&&streamed)){s.stage('speaking');await s.say(spoken);}
      mode='follow';turns++;
    }
    if(!s.signal.aborted)await s.pause();
  }
  return 'Voice session ended.';
}
