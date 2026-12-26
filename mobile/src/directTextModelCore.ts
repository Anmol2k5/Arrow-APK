import {parseProviderJSON} from './providerJSON.ts';
/** Explicit one-turn text only; no access to relay configuration, clipboard, app state, or device actions. */
export class DirectModelError extends Error {}
export type DirectReview=Readonly<{url:string;model:string;text:string}>;
export type DirectResult={text:string;usage:{input:number;output:number}|null};
export const DIRECT_MAX_TEXT=2_000;
const scheme=/^https:\/\/([^/]+)(?:\/(?:v1(?:\/chat\/completions)?\/?)?)?$/i;
const invalid=()=>new DirectModelError('Enter only your trusted HTTPS server origin, /v1, or /v1/chat/completions.');
const invalidResponse=()=>new DirectModelError('The server did not return a complete, supported text answer.');
const noControls=/[\u0000-\u0008\u000b\u000c\u000e-\u001f\u007f-\u009f\u202a-\u202e\u2066-\u2069\ud800-\udfff]/u;
const apiSecret=/-----BEGIN .{0,32}PRIVATE KEY|\bBearer\s+[^\s]{12,}|\b(?:sk-[a-z0-9_-]{16,}|AIza[a-z0-9_-]{28,}|gh[pousr]_[a-z0-9_]{16,}|github_pat_[a-z0-9_]{16,})/iu;
export function directChatURL(s:string):string{
  if(typeof s!=='string'||s.length>512||!s||s!==s.trim()||/[^\x21-\x7e]|[\\?#@%]/u.test(s))throw invalid();
  const m=scheme.exec(s);if(!m)throw invalid();
  try{
    const url=new URL(s);if(url.protocol!=='https:'||!url.hostname||url.username||url.password||
      /\.$/.test(url.hostname)||m[1].toLowerCase().replace(/:443$/,'')!==url.host.toLowerCase()||
      !['','/','/v1','/v1/','/v1/chat/completions','/v1/chat/completions/'].includes(url.pathname))throw invalid();
    return url.origin+'/v1/chat/completions';
  }catch{throw invalid();}
}
function supportedModelId(model:unknown):model is string {
  return typeof model==='string' && !!model && model.length<=110 && !model.includes('..') && !apiSecret.test(model)
    && /^[A-Za-z0-9][A-Za-z0-9_.:/-]*$/.test(model) && !model.includes('//') && !model.endsWith('/');
}
export type CatalogReview=Readonly<{url:string;catalog:true}>;
export function prepareDirectCatalog(base:string):CatalogReview {
  return Object.freeze({url:new URL(directChatURL(base)).origin+'/v1/models',catalog:true});
}
export function prepareDirectText(url:string,model:string,text:string):DirectReview{
  const dest=directChatURL(url);
  if(!supportedModelId(model))
    throw new DirectModelError('Enter a model ID configured on this server.');
  if(typeof text!=='string'||!text.trim()||text.length>DIRECT_MAX_TEXT||noControls.test(text)||apiSecret.test(text))
    throw new DirectModelError('Use 1–2,000 characters without credentials or unsupported characters.');
  return Object.freeze({url:dest,model,text});
}
type FetchFn=(url:string,init:RequestInit)=>Promise<{
  ok:boolean;redirected?:boolean;status:number;headers:{get(k:string):string|null};body:{getReader():{
    read():Promise<{done:boolean;value?:Uint8Array}>;cancel():Promise<unknown>;releaseLock():void;
  }}|null;
}>;
function parseReply(v:unknown, token:string):DirectResult{
  if(!v||typeof v!=='object'||!('choices' in v)||!Array.isArray(v.choices)||v.choices.length!==1)throw invalidResponse();
  const choice=v.choices[0],msg=choice?.message;
  if(choice.finish_reason!=='stop'||msg?.role!=='assistant'||msg.tool_calls!=null||msg.function_call!=null||msg.refusal!=null||
    typeof msg.content!=='string'||!msg.content.trim()||msg.content.length>8_000||noControls.test(msg.content)||
    (token&&msg.content.includes(token))||apiSecret.test(msg.content))throw invalidResponse();
  const u='usage' in v?v.usage:null;
  const count=(x:unknown):x is number=>typeof x==='number'&&Number.isSafeInteger(x)&&x>=0&&x<=100_000_000;
  const usage=u&&typeof u==='object'&&'prompt_tokens' in u&&count(u.prompt_tokens)&&'completion_tokens' in u&&count(u.completion_tokens)
    ?{input:u.prompt_tokens,output:u.completion_tokens}:null;
  return {text:msg.content,usage};
}
export async function sendDirectText(r:DirectReview,token:string,signal:AbortSignal,fetchImpl?:FetchFn,timeoutMs=60_000):Promise<DirectResult>{
  const reviewed=prepareDirectText(r.url,r.model,r.text);
  if(reviewed.url!==r.url)throw new DirectModelError('Review this destination again.');
  if(token && (r.text.includes(token)||r.model.includes(token)))throw new DirectModelError('Use only an access token for this server, separate from your prompt.');
  return directJSON(reviewed.url,token,signal,fetchImpl,timeoutMs,
    JSON.stringify({model:reviewed.model,messages:[{role:'user',content:reviewed.text}],stream:false,max_tokens:900}),
    v=>parseReply(v,token));
}
export async function listDirectModels(review:CatalogReview,token:string,signal:AbortSignal,fetchImpl?:FetchFn,timeoutMs=15_000):Promise<string[]>{
  // Accept only an exact reviewed fixed catalog endpoint. No caller-supplied query, next page or URL from model output.
  if(typeof review?.url!=='string'||!review.url.endsWith('/v1/models')||review.catalog!==true||
    prepareDirectCatalog(review.url.slice(0,-'/v1/models'.length)).url!==review.url)throw invalid();
  return directJSON(review.url,token,signal,fetchImpl,timeoutMs,undefined,v=>{
    if(!v||typeof v!=='object'||!('data' in v)||!Array.isArray(v.data)||v.data.length>200)
      throw new DirectModelError('Server did not return a supported model list. Enter a model ID manually.');
    const ids=new Set<string>();
    for(const item of v.data){
      if(item && typeof item==='object' && supportedModelId(item.id) && !(token&&item.id.includes(token))) ids.add(item.id);
      if(ids.size===24)break;
    }
    return [...ids];
  });
}
async function directJSON<T>(url:string,token:string,signal:AbortSignal,fetchImpl:FetchFn|undefined,timeoutMs:number,body:string|undefined,parse:(v:unknown)=>T):Promise<T>{
  if(typeof token!=='string'||(token&&!/^[\x21-\x7e]{8,256}$/.test(token))||apiSecret.test(token))
    throw new DirectModelError('Use only an access token for this server.');
  if(signal.aborted)throw new DirectModelError('Stopped.');
  if(!Number.isFinite(timeoutMs)||timeoutMs<1||timeoutMs>120_000)throw new DirectModelError('Invalid timeout.');
  let rejectAbort!:(e:DirectModelError)=>void;
  const interrupted=new Promise<never>((_,reject)=>{rejectAbort=reject;});
  const ctrl=new AbortController();
  function stop(msg:string){rejectAbort(new DirectModelError(msg));ctrl.abort();}
  const cancel=()=>stop('Stopped.');signal.addEventListener('abort',cancel,{once:true});
  const timer=setTimeout(()=>stop('The server timed out.'),timeoutMs);
  const request=async()=>{
    const send=fetchImpl??(await import('expo/fetch')).fetch;
    if(ctrl.signal.aborted)throw new DirectModelError('Stopped.');
    const response=await send(url,{method:body===undefined?'GET':'POST',credentials:'omit',redirect:'error',signal:ctrl.signal,
      headers:{...(body===undefined?{}:{'Content-Type':'application/json'}),Accept:'application/json',...(token?{Authorization:'Bearer '+token}:{})},
      ...(body===undefined?{}:{body})});
    if(response.redirected||(response.status>=300&&response.status<400))throw new DirectModelError('This server redirected. Nothing will be retried.');
    if(!response.ok)throw new DirectModelError(response.status===401||response.status===403?'Server access denied.':'The model server rejected the request.');
    const contentType=response.headers.get('content-type')?.split(';')[0].trim().toLowerCase();
    if(contentType!=='application/json'||!response.body)throw invalidResponse();
    const limit=65_536,reader=response.body.getReader(),data=new Uint8Array(limit);let n=0;
    const cancelReader=()=>{void reader.cancel().catch(()=>{});};
    ctrl.signal.addEventListener('abort',cancelReader,{once:true});
    try{
      while(!ctrl.signal.aborted){
        const next=await reader.read();if(ctrl.signal.aborted)throw new DirectModelError('Stopped.');
        if(next.done)break;
        if(!(next.value instanceof Uint8Array)||!next.value.byteLength||next.value.byteLength>limit-n)throw invalidResponse();
        data.set(next.value,n);n+=next.value.byteLength;
      }
      if(ctrl.signal.aborted)throw new DirectModelError('Stopped.');
      try{return parse(parseProviderJSON(new TextDecoder('utf-8',{fatal:true}).decode(data.subarray(0,n)),{chars:limit,depth:32,fields:8192}));}catch(e){if(e instanceof DirectModelError)throw e;throw invalidResponse();}
    }finally{ctrl.signal.removeEventListener('abort',cancelReader);cancelReader();reader.releaseLock();}
  };
  try{return await Promise.race([interrupted,request()]);}
  catch(e){if(e instanceof DirectModelError)throw e;throw new DirectModelError('Could not reach the HTTPS model server. No fallback was used.');}
  finally{clearTimeout(timer);signal.removeEventListener('abort',cancel);ctrl.abort();}
}

/** Synchronous one-use gate. Never serializes credentials or embeds them in a preview. */
export function directReviewGate(){
  let armed:DirectReview|CatalogReview|null=null;
  return {
    clear(){armed=null;},
    arm(review:DirectReview|CatalogReview){armed=review;},
    consume(review:DirectReview|CatalogReview){if(armed!==review)return false;armed=null;return true;},
  };
}
