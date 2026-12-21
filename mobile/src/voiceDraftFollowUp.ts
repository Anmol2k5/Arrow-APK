import {AGENT_STEPS,agentStep,type AgentStep} from './phoneAgentPlan.ts';
import {phoneIntent} from './voiceIntent.ts';
import {heard} from './handsFreeCore.ts';

export const VOICE_DRAFT_MS=30_000;
type Reply={kind:'steps';steps:readonly AgentStep[]}|{kind:'stop'|'unsupported'|'expired'};
export function appendVoiceDraft(current:unknown, raw:unknown, created:number, now:number):Reply{
  const age=now-created;
  if(!Number.isFinite(age)||age<0||age>=VOICE_DRAFT_MS)return {kind:'expired'};
  if(!Array.isArray(current)||current.length>=AGENT_STEPS||typeof raw!=='string'||raw.length>110)return {kind:'unsupported'};
  const text=raw.trim().normalize('NFC');
  const phrase=heard(text,'follow','');
  if(phrase.kind==='stop')return {kind:'stop'};
  if(phrase.kind!=='ask')return {kind:'unsupported'};
  if(/^(?:then|and then|aur|phir|और|फिर)\s/iu.test(text)===false)return {kind:'unsupported'};
  const next=phoneIntent(text.replace(/^(?:then|and then|aur|phir|और|फिर)\s+/iu,''));
  if(next?.kind!=='agent'||next.steps.length!==1)return {kind:'unsupported'};
  // The only context is a list of unsubmitted rows, never package, results,
  // screen content, user credentials, or a previously authorized action.
  const rows=[...current,...next.steps].map(agentStep);
  if(rows.some(row=>!row))return {kind:'unsupported'};
  return {kind:'steps',steps:Object.freeze(rows as AgentStep[])};
}
