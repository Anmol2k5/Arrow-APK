// Speak only bounded, complete sentences. The last fragment stays private until
// the transport confirms completion; never use model text as a device action.
export function voiceReplyQueue(options:{
  signal:AbortSignal; privateText:(text:string)=>boolean; say:(text:string)=>Promise<void|'interrupted'>;
  beforeSpeak:()=>void;
}){
  let tail='',remaining=740,chain=Promise.resolve(),held=false,error:unknown;
  const enqueue=(line:string)=>{
    if(held||options.signal.aborted||!remaining||!line.trim())return;
    if(options.privateText(line.replace(/[\t\r\n]/g,' '))){held=true;tail='';return;}
    const chars=Array.from(line.trim()).slice(0,remaining);remaining-=chars.length;
    chain=chain.then(async()=>{
      if(held||options.signal.aborted)return;
      try{options.beforeSpeak();if(await options.say(chars.join(''))==='interrupted')held=true;}
      catch(e){held=true;error=e;}
    });
  };
  return {
    append(delta:string){
      if(held||!remaining||options.signal.aborted||typeof delta!=='string')return;
      // Excessively long unpunctuated streams stay display-only until resolved.
      tail+=delta;if(tail.length>4000){held=true;tail='';return;}
      let boundary:RegExpExecArray|null;
      while(!held && remaining && (boundary=/[.!?।](?=\s)/u.exec(tail))){
        const idx=boundary.index+1;enqueue(tail.slice(0,idx));tail=tail.slice(idx);
      }
    },
    async finish(privateReply:boolean){
      if(privateReply)held=true;
      if(!held)enqueue(tail);tail='';
      await chain;if(error)throw error;
    },
    discard(){held=true;tail='';},
  };
}
