// Local-only edits to a not-yet-started phone draft. Never reads an app, calls a model,
// chooses a package, creates an execution ticket, or changes a running native task.
import { agentStep, AGENT_STEPS, AGENT_REVIEW_MS, type AgentStep } from './phoneAgentPlan.ts';
import { localAgentGoal, goalClarification } from './phoneAgentLocalGoal.ts';
type Change=Readonly<{steps:readonly AgentStep[];index:number;removed:number;added:number}>;
type Proposal=Readonly<{kind:'preview';change:Change}>|Readonly<{kind:'clarify';message:string}>;
type Binding={app:string;source:readonly AgentStep[];snapshot:string;at:number};
const issued=new WeakMap<Change,Binding>();
const clarify=(message:string):Proposal=>({kind:'clarify',message});
const ambiguous='Which step? Try “replace step 2 with scroll up”.';
const words=[
 ['1','१','one','first','pehla','पहला'],['2','२','two','second','doosra','दूसरा'],
 ['3','३','three','third','teesra','तीसरा'],['4','४','four','fourth','chautha','चौथा'],
 ['5','५','five','fifth','paanchva','पाँचवाँ'],['6','६','six','sixth','chhatha','छठा'],
];
function stepIndex(word:string,n:number){return ['last','aakhri','आखिरी','अंतिम'].includes(word)?n-1:words.findIndex(x=>x.includes(word));}
function family(s:AgentStep){return s.verb==='forward'||s.verb==='backward'?'scroll':s.verb;}
function validSource(rows:readonly AgentStep[]){
  return Array.isArray(rows)&&rows.length>0&&rows.length<=AGENT_STEPS&&rows.every(s=>agentStep(s)!==null);
}
export function proposePhoneCorrection(app:string,source:readonly AgentStep[],phrase:string,now:number):Proposal{
  if(!app||app.length>160||!validSource(source)||!Number.isFinite(now)||now<0||typeof phrase!=='string'||
     phrase.length>400||/[\p{Cc}\p{Cf}\p{Cs}\p{Zl}\p{Zp}]/u.test(phrase))return clarify('Open an editable draft and describe a short change.');
  const s=phrase.trim().replace(/[.।!]$/u,'').trim();
  let index=-1,remove=0,body:string|undefined;
  let m;
  // Parse the edit operation separately from the goal grammar. Payload retains the person's
  // original casing/words; the existing local goal planner validates every resulting step.
  if((m=/^(?:replace|change) step (\S+) (?:with|to) (.+)$/iu.exec(s))
    ||(m=/^(?:replace|change) (?:the )?(\S+) step (?:with|to) (.+)$/iu.exec(s))
    ||(m=/^(?:step|कदम) (\S+) (?:ko|को) (?:badalkar|बदलकर) (.+)$/iu.exec(s))){
    index=stepIndex(m[1].toLowerCase(),source.length);remove=1;body=m[2];
  }else if((m=/^(before|after) step (\S+)[,:]? (?:add )?(.+)$/iu.exec(s))){
    const pivot=stepIndex(m[2].replace(/[,:]$/u,'').toLowerCase(),source.length);
    if(pivot<0||pivot>=source.length)return clarify(ambiguous);
    index=pivot+(m[1].toLowerCase()==='after'?1:0);body=m[3];
  }else if((m=/^(?:remove|skip) step (\S+)$/iu.exec(s))
    ||(m=/^(?:step|कदम) (\S+) (?:hatao|हटाओ)$/iu.exec(s))
    ||(m=/^(?:remove|skip) (?:the )?(\S+) step$/iu.exec(s))){
    index=stepIndex(m[1].toLowerCase(),source.length);remove=1;
  }else{
    // A correction without a number is allowed only for a unique relevant earlier step.
    m=/^(?:actually|instead|nahi|nahin|नहीं)[,،]? (.+)$/iu.exec(s)??/^(.+) instead$/iu.exec(s);
    if(!m)return clarify(ambiguous);
    const payload=m[1].replace(/ instead$/iu,'');
    const next=localAgentGoal(payload);
    if(next.kind!=='draft')return clarify(goalClarification(next.issue));
    if(next.steps.length!==1)return clarify(ambiguous);
    const candidates=source.map((step,i)=>family(step)===family(next.steps[0]!)?i:-1).filter(i=>i>=0);
    if(candidates.length!==1)return clarify(ambiguous);
    index=candidates[0]!;remove=1;body=payload;
  }
  if(index<0||index>source.length-remove)return clarify(ambiguous);
  let extra:readonly AgentStep[]=[];
  if(body!==undefined){
    const next=localAgentGoal(body);if(next.kind==='clarify')return clarify(goalClarification(next.issue));
    extra=next.steps;
  }
  const result=[...source.slice(0,index),...extra,...source.slice(index+remove)].map(s=>agentStep(s)!);
  if(!result.length)return clarify('That removes every step. Close and clear this plan instead.');
  if(result.length>AGENT_STEPS)return clarify('The revised plan would have more than six steps.');
  const keys=result.map(x=>JSON.stringify(x));
  if(new Set(keys).size!==keys.length)return clarify('That would repeat the same action. Clarify or edit it manually.');
  const before=JSON.stringify(source);
  if(before===JSON.stringify(result))return clarify('That step already matches your correction.');
  const change:Change=Object.freeze({steps:Object.freeze(result),index,removed:remove,added:extra.length});
  issued.set(change,{app,source,snapshot:before,at:now});
  return {kind:'preview',change};
}
export type PhoneCorrection=Change;
export function revokePhoneCorrection(change:Change|null){if(change)issued.delete(change);}
export function applyPhoneCorrection(change:Change,app:string,source:readonly AgentStep[],now:number):readonly AgentStep[]|null{
  const entry=issued.get(change);
  issued.delete(change);
  const age=entry?now-entry.at:-1;
  if(!entry||app!==entry.app||source!==entry.source||!Number.isFinite(age)||age<0||age>=AGENT_REVIEW_MS||
     !validSource(source)||JSON.stringify(source)!==entry.snapshot)return null;
  return change.steps;
}
