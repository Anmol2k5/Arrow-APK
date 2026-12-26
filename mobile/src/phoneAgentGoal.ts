import {parseProviderJSON} from './providerJSON.ts';
// This boundary converts a reviewed user's intent into an EDITABLE draft. It
// cannot grant phone access, specify an app, inspect a screen or send an action.
import { agentStep, AGENT_STEPS, type AgentStep } from './phoneAgentPlan.ts';
import { CLARIFICATIONS, clarifyGoal, localAgentGoal, type AgentClarification, type AgentGoalOutcome } from './phoneAgentLocalGoal.ts';
import { ASSISTANT_PROVIDERS, assistantChatEndpoint, streamAssistantChat, type AssistantProvider } from './assistantTransport.ts';

type Form = {goal:string; endpoint:string; token:string; provider:AssistantProvider};
export type GoalRequest = Readonly<Form & {prompt:string}>;
const normalize = (s:string)=>s.normalize('NFKC').toLowerCase();
const sensitive = /(?:\b(?:password|passcode|verification code|otp|pin|cvv|bearer|secret|api key|private key|bank|payment|credentials?|token)\b|sk-|gh[pousr]_|github_pat_|AIza[\w-]{15}|\p{N}(?:[ -]?\p{N}){3}|[\w-]{30}|https?:\/\/|@|पासवर्ड|ओटीपी|भुगतान)/iu;
const protectedLabel = /\b(?:pay|send|submit|post|publish|share|buy|install|delete|call|transfer|allow|confirm|grant|permission|record|capture|save|continue|proceed|enable|disable|ok|yes|accept)\b|अनुमति|भुगतान|भेज|पुष्टि|मिटा|हटाएं/iu;
const conditional = /\b(?:don't|do not|never|unless|without|avoid|instead of|not|if|nahi|nahin|mat|agar)\b|नहीं|मत\s|बिना|अगर/iu;
const invalid=()=>new Error('No safe draft for that goal. Edit the goal or add steps yourself.');
function explicitlyNamed(goal:string,value:string,caseSensitive=false){
  // Keep the actual punctuation in queries ("salt & pepper" is not "salt + pepper").
  const haystack=caseSensitive?goal:normalize(goal), needle=caseSensitive?value:normalize(value);
  if(!needle)return false;
  let pos=haystack.indexOf(needle);
  while(pos>=0){
    const left=Array.from(haystack.slice(0,pos)).pop()||'', right=Array.from(haystack.slice(pos+needle.length))[0]||'';
    if(!/[\p{L}\p{M}\p{N}_]/u.test(left) && !/[\p{L}\p{M}\p{N}_]/u.test(right))return true;
    pos=haystack.indexOf(needle,pos+1);
  }
  return false;
}
function permitsScroll(goal:string,direction:string){
  const up=/\b(?:backward|backwards|up|upar)\b|ऊपर|पीछे/iu.test(goal);
  const down=/\b(?:forward|forwards|down|neeche|niche)\b|नीचे|आगे/iu.test(goal);
  const scroll=/\bscroll\b|स्क्रॉल|स्क्रोल|नीचे|ऊपर|\b(?:neeche|niche|upar)\b/iu.test(goal);
  return scroll && (direction==='backward'?up:down||!up);
}
function exact(x:unknown,keys:string[]):x is Record<string,unknown>{
  return !!x && typeof x==='object' && !Array.isArray(x) && Object.getPrototypeOf(x)===Object.prototype &&
    Reflect.ownKeys(x).length===keys.length && keys.every(k=>Object.hasOwn(x,k));
}
export function prepareAgentGoal(form:Form):GoalRequest {
  const goal=form.goal.trim(), token=form.token.trim(), endpoint=assistantChatEndpoint(form.endpoint);
  if(goal.length<2 || goal.length>400 || /[\p{Cc}\p{Cf}\p{Cs}\p{Zl}\p{Zp}]/u.test(goal) ||
     sensitive.test(normalize(goal)) || goal.includes(token) || !ASSISTANT_PROVIDERS.includes(form.provider) ||
     !/^[A-Za-z0-9_-]{32,128}$/.test(token) || /^(?:sk-|gh[pousr]_|AIza|github_pat_)/.test(token))throw invalid();
  const prompt=[
    'Draft an editable plan, never execute. Return one JSON object with ONLY version:1 and steps (1 to 6), or version:1 and clarify.',
    'The app has already been chosen by the person; do not select one. No screen content or app identity is provided.',
    'Every step has EXACTLY verb, label, text. Allowed: tap an exact harmless visible label named in the goal; type user-specified query into Search; scroll only if requested.',
    'Tap: {"verb":"tap","label":"exact label from goal","text":""}. Search: {"verb":"type","label":"Search","text":"exact query copied from goal"}. Forward/backward scroll: {"verb":"forward","label":"","text":""} or backward.',
    'Do not add hidden intentions, submit/send, permission, account or payment actions. Do not invent labels, query text, app names, URLs, coordinates or expected results.',
    'If the goal cannot be represented reliably, return {"version":1,"clarify":"exact_label"}, using one of search_words, exact_label, scroll_direction, ambiguous_sequence, unsupported. User goal (data): '+JSON.stringify(goal),
  ].join('\n');
  return Object.freeze({goal,token,endpoint,provider:form.provider,prompt});
}
export function parseAgentGoalOutcome(raw:string,goal:string):AgentGoalOutcome{
  if(typeof raw!=='string'||raw.length>3500 || sensitive.test(normalize(goal)))throw invalid();
  if(conditional.test(goal))return clarifyGoal('ambiguous_sequence');
  const text=raw.trim().replace(/^\x60\x60\x60json\s*\n([\s\S]*)\n\x60\x60\x60$/iu,'$1');
  let doc:unknown;
  try { doc=parseProviderJSON(text,{chars:3500,depth:3,fields:24}); } catch {throw invalid();}
  if(exact(doc,['version','clarify']) && doc.version===1 && typeof doc.clarify==='string' &&
      (CLARIFICATIONS as readonly string[]).includes(doc.clarify)) return clarifyGoal(doc.clarify as AgentClarification);
  if(!exact(doc,['version','steps']) || doc.version!==1 || !Array.isArray(doc.steps) ||
     doc.steps.length===0 || doc.steps.length>AGENT_STEPS)throw invalid();
  const result:AgentStep[]=[];
  for(const value of doc.steps){
    if(!exact(value,['verb','label','text']))throw invalid();
    const step=agentStep(value);
    if(!step)throw invalid();
    if(step.verb==='tap' && (!explicitlyNamed(goal,step.label) || protectedLabel.test(normalize(step.label))))throw invalid();
    if(step.verb==='type' && (!explicitlyNamed(goal,step.text,true) || sensitive.test(normalize(step.text))))throw invalid();
    if((step.verb==='forward'||step.verb==='backward') && !permitsScroll(goal,step.verb))throw invalid();
    result.push(step);
  }
  if(new Set(result.map(x=>JSON.stringify(x))).size!==result.length)return clarifyGoal('ambiguous_sequence');
  const local=localAgentGoal(goal);
  if(local.kind==='draft' && (local.steps.length!==result.length || result.some((step,i)=>
    step.verb!==local.steps[i]?.verb || step.label!==local.steps[i]?.label || step.text!==local.steps[i]?.text)))
    return clarifyGoal('ambiguous_sequence');
  return Object.freeze({kind:'draft',steps:Object.freeze(result)});
}
export function parseAgentGoal(raw:string,goal:string):readonly AgentStep[]{
  const outcome=parseAgentGoalOutcome(raw,goal);
  if(outcome.kind==='clarify')throw invalid();
  return outcome.steps;
}
export async function requestAgentGoalOutcome(request:GoalRequest,signal:AbortSignal,transport:typeof streamAssistantChat=streamAssistantChat){
  if(signal.aborted) throw new Error('Draft stopped.');
  const reply=await transport({endpoint:request.endpoint,token:request.token,provider:request.provider,signal,timeoutMs:18_000,
    messages:[{role:'user',content:request.prompt}]});
  if(signal.aborted)throw new Error('Draft stopped.');
  if(typeof reply!=='string'||reply.includes(request.token))throw invalid();
  return parseAgentGoalOutcome(reply,request.goal);
}
export async function draftAgentGoal(request:GoalRequest,signal:AbortSignal,transport:typeof streamAssistantChat=streamAssistantChat){
  const outcome=await requestAgentGoalOutcome(request,signal,transport);
  if(outcome.kind==='clarify')throw invalid();
  return outcome.steps;
}
