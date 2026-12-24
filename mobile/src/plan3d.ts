import {buildPrompt,parseParts, type Assembly} from './parts3d.ts';

// Fixed public probe. Never concatenate drafts, account details or board contents.
export const PROBE_3D='Return only this JSON array exactly, without markdown: [["sphere","red",0,0,0,60,60,60,0,0,0]]';
export function readModelAnswer(raw:string,probe:boolean):Assembly|null {
  if(typeof raw!=='string'||raw.length>6050)return null;
  const fenced=/^```(?:json)?\s*\n([\s\S]*?)\n```$/i.exec(raw.trim());
  try{
    const a=parseParts(fenced?fenced[1].trim():raw.trim());
    if(probe&&JSON.stringify(a.parts)!==PROBE_3D.slice(PROBE_3D.indexOf('[')))return null;
    return a;
  }catch{return null;}
}
export function planNotice(error:unknown,login:boolean){
  const code=error&&typeof error==='object'&&'code' in error?error.code:null;
  switch(code){
    case 'PLAN_LOGIN':return 'Session expired or rejected. Reconnect ChatGPT.';
    case 'PLAN_DENIED':return 'Access denied. Check account or workspace eligibility.';
    case 'PLAN_LIMIT':return 'Request limit reached. Try again later.';
    case 'PLAN_SERVICE':return 'ChatGPT is temporarily unavailable. Try again later.';
    case 'PLAN_NETWORK':return 'Connection interrupted. Check your network and retry.';
    case 'PLAN_TIMEOUT':return 'Request timed out. Please try again.';
    case 'PLAN_REJECTED':return 'Request rejected. Choose a different model or retry.';
    case 'PLAN_UNAVAILABLE':return 'Return to Arrow and finish any active request.';
    case 'PLAN_STOP':return 'Stopped.';
    default:return login?'No eligible ChatGPT model. Check sign-in and try again.':'No complete reply. Retry or choose another model.';
  }
}

// Editing uses original dimensions. Exploded spacing and hidden parts are local UI state.
export function sceneRequest(model:string,idea:string,source?:Assembly){
  const shared=source?parseParts(JSON.stringify(source.parts.filter((_,i)=>!source.hidden.includes(i)))):null;
  const prompt=buildPrompt(idea)+(shared?
    '\nRevise the following existing model according to the subject above. Keep unaffected parts, coordinates and colors. Return the complete updated array.\nExisting parts: '+JSON.stringify(shared.parts):'');
  if(prompt.length>4000)throw Error('Description too long.');
  return {model,idea:idea.trim(),prompt,shared};
}
