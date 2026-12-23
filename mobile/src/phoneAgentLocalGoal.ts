import { agentStep, AGENT_STEPS, type AgentStep } from './phoneAgentPlan.ts';

export const CLARIFICATIONS=['search_words','exact_label','scroll_direction','ambiguous_sequence','unsupported'] as const;
export type AgentClarification=typeof CLARIFICATIONS[number];
export type AgentGoalOutcome=Readonly<{kind:'draft';steps:readonly AgentStep[]} | {kind:'clarify';issue:AgentClarification}>;
const issues:Record<AgentClarification,string>={
  search_words:'What exact words should Arrow put in Search? Try Search for “electric cars”.',
  exact_label:'Which exact button label? Quote the words on the button, such as Tap “Results”.',
  scroll_direction:'Which way: scroll down or scroll up?',
  ambiguous_sequence:'Use “then” between separate steps. Quote any search words or button label containing “then”.',
  unsupported:'This draft handles exact-label taps, search entry and scrolling within the chosen app. Add a step manually or review a different goal.',
};
export const clarifyGoal=(issue:AgentClarification):AgentGoalOutcome=>Object.freeze({kind:'clarify',issue});
export const goalClarification=(issue:AgentClarification)=>issues[issue];
const forms= /[\p{Cc}\p{Cf}\p{Cs}\p{Zl}\p{Zp}]/u;
const inputPriv= /\b(?:otp|pin|cvv|password|passcode|secret|credentials?|bank|payment|token|bearer)\b|@|:\/\/|\p{N}(?:[ -]?\p{N}){3}|पासवर्ड|ओटीपी|भुगतान/iu;
const negated=/\b(?:don't|do not|never|unless|without|avoid|instead of|not|nahi|nahin|mat)\b|मत\s|नहीं|बिना/iu;
const atypical=/\b(?:send|submit|post|publish|share|buy|purchase|install|delete|place order|login|sign in|pay|transfer|capture|approve|authorize|permission|password|save|confirm|continue|proceed|enable|disable|allow|deny|call|record)\b|खरीद|भेज|अनुमति|पुष्टि|मिटा|हटाएं/iu;
const lead= /^(?:please\s+|कृपया\s+)/iu;
const splitAt=/^(?:,?\s+(?:then|after that|and then|aur phir|phir|उसके बाद|और फिर|फिर)\s+|;\s*)/iu;
function split(goal:string):string[]|null{
  let close='',start=0;const parts:string[]=[];
  for(let i=0;i<goal.length;i++){
    const c=goal[i];
    if(close){if(c===close)close='';continue;}
    if(c==='"'||c==='“'){close=c==='“'?'”':'"';continue;}
    if(c==='”')return null;
    const delimiter=splitAt.exec(goal.slice(i));
    if(delimiter){
      parts.push(goal.slice(start,i).trim());
      i+=delimiter[0].length-1;start=i+1;
    }
  }
  if(close)return null;
  parts.push(goal.slice(start).trim());
  return parts.every(Boolean)&&parts.length<=AGENT_STEPS?parts:null;
}
function cleanSegment(segment:string){
  return segment.trim().replace(lead,'').replace(/[.।!]$/u,'').trim();
}
function readPayload(raw:string,quotedOnly:boolean){
  const quoted=/^(?:"([^"]+)"|“([^“”]+)”)$/u.exec(raw);
  if(quoted)return quoted[1]??quoted[2];
  if(quotedOnly || /[,;“”"]|\b(?:and|then|aur|phir|tap|open|click|find|scroll)\b| और | फिर | खोल| दबा/iu.test(raw))return null;
  return raw;
}
function step(verb:AgentStep['verb'],label='',text=''){
  return agentStep({verb,label,text});
}
function parseLocal(segment:string):AgentStep|AgentClarification{
  const s=cleanSegment(segment);
  if(negated.test(s)||atypical.test(s))return 'unsupported';
  if(/^(?:scroll (?:down|forward|forwards|a little down)|(?:thoda )?(?:neeche|niche) scroll karo|scroll (?:neeche|niche) karo|(?:थोड़ा )?नीचे (?:स्क्रॉल|स्क्रोल) (?:करो|करें)|(?:स्क्रॉल|स्क्रोल) नीचे (?:करो|करें))$/iu.test(s))return step('forward')!;
  if(/^(?:scroll (?:up|backward|backwards|a little up)|(?:thoda )?(?:upar|oopar) scroll karo|scroll (?:upar|oopar) karo|(?:थोड़ा )?ऊपर (?:स्क्रॉल|स्क्रोल) (?:करो|करें)|(?:स्क्रॉल|स्क्रोल) ऊपर (?:करो|करें))$/iu.test(s))return step('backward')!;
  if(/\bscroll\b|स्क्रॉल|स्क्रोल/iu.test(s) && !/\bsearch\b|खोज/iu.test(s))return 'scroll_direction';
  // Ordinals are *selectors*, not stored result names or screen coordinates.
  // The native planner must later find a unique collection whose accessible
  // row indexes start at zero. Selection is never a playback receipt.
  const ordinal= /^(?:now |ab |अब )?(?:open|select|play) (?:the )?(first|second) (result|video)$/iu.exec(s) ??
    /^(?:ab )?(pehla|pahla|pehli|doosra|dusra|dusri|second|first) (result|video) (?:kholo|chalao|open karo)$/iu.exec(s) ??
    /^(?:अब )?(पहला|पहली|दूसरा|दूसरी) (नतीजा|परिणाम|वीडियो) (?:खोलो|खोलें|चलाओ|चलाएँ)$/u.exec(s);
  if(ordinal){
    const rank=/^(?:first|pehla|pahla|pehli|पहला|पहली)$/iu.test(ordinal[1])?'first':'second';
    return step('tap',rank+' '+(/^(?:video|वीडियो)$/iu.test(ordinal[2])?'video':'result'))!;
  }
  const tap=/^(?:tap|click|press|select) (.+)$/iu.exec(s)?.[1] ??
    /^(.+?)\s+(?:par|pe)\s+(?:tap|click|press)\s+karo$/iu.exec(s)?.[1] ??
    /^(.+?)\s+(?:पर दबाओ|पर दबाएं|पर टैप करो|पर टैप करें)$/u.exec(s)?.[1];
  if(tap!==undefined){
    const label=readPayload(tap,true);
    return label&&step('tap',label)||'exact_label';
  }
  if(/^(?:tap|click|press|select)$/iu.test(s))return 'exact_label';
  const query=/^(?:search mein|search me|सर्च में|खोज में)\s+(.+?)\s+(?:likho|लिखो|लिखें)$/iu.exec(s)?.[1] ??
    /^(.+?)\s+(?:search karo|khojo|dhoondho|खोजें|खोजो|ढूंढो|ढूँढो)$/iu.exec(s)?.[1] ??
    /^search(?: for)? (.+)$/iu.exec(s)?.[1];
  if(query!==undefined){
    const text=readPayload(query,false);
    return text&&step('type','Search',text)||'search_words';
  }
  if(/^(?:search(?: for)?|खोजो|खोजें|सर्च करो)$/iu.test(s))return 'search_words';
  return 'unsupported';
}

/** Inert draft only; it never chooses an app, reads a window, or performs any action. */
export function localAgentGoal(goal:string):AgentGoalOutcome{
  if(typeof goal!=='string'||goal.length>400||forms.test(goal)||inputPriv.test(goal.normalize('NFKC')))return clarifyGoal('unsupported');
  const parts=split(goal.trim());
  if(!parts)return clarifyGoal('ambiguous_sequence');
  const steps:AgentStep[]=[]; const seen=new Set<string>();
  for(const part of parts){
    const parsed=parseLocal(part);
    if(typeof parsed==='string')return clarifyGoal(parsed);
    const key=JSON.stringify(parsed);
    if(seen.has(key))return clarifyGoal('ambiguous_sequence');
    seen.add(key);steps.push(parsed);
  }
  return Object.freeze({kind:'draft',steps:Object.freeze(steps)});
}
