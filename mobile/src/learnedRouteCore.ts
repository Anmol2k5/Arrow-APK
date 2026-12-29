import { agentStep, type AgentStep } from './phoneAgentPlan.ts';
import { playbookFor, previewShortcut } from './phonePlaybooks.ts';

// Match the private native VerifiedRoute vocabulary. Never decode a package's own screen labels.
const PUBLIC_TABS:Readonly<Record<string,string>>=Object.freeze({V:'Videos',L:'Library',P:'Photos',A:'Albums',
  M:'Music',E:'Explore',T:'Trending',D:'Downloads'});
const PREFIX=['Morning','Evening','Daily','Quick','Weekend','Project','My'] as const;
const PURPOSE=['Study','Music','Browse','Research','Search','Review','Routine','Practice'] as const;
const HI_PREFIX=['सुबह','शाम','दैनिक','त्वरित','सप्ताहांत','प्रोजेक्ट','मेरा'] as readonly string[];
const HI_PURPOSE=['पढ़ाई','संगीत','ब्राउज़','शोध','खोज','समीक्षा','दिनचर्या','अभ्यास'] as readonly string[];
export function shortcutName(input:string):string|null{
  if(typeof input!=='string'||input.length>34||/[\p{C}\p{Zl}\p{Zp}]/u.test(input))return null;
  const words=input.trim().toLowerCase().split(' ');if(words.length!==2)return null;
  const a=PREFIX.find(s=>s.toLowerCase()===words[0]), b=PURPOSE.find(s=>s.toLowerCase()===words[1]);
  if(a&&b)return a+' '+b;
  return HI_PREFIX.includes(words[0])&&HI_PURPOSE.includes(words[1])?words.join(' '):null;
}
export function workflowNameKey(input:string):string|null{
  const clean=shortcutName(input);if(!clean)return null;
  const [p,n]=clean.split(' ');const pi=HI_PREFIX.indexOf(p),ni=HI_PURPOSE.indexOf(n);
  return pi>=0&&ni>=0?PREFIX[pi]+' '+PURPOSE[ni]:clean;
}
type RouteEvidence={verified:number;missed:number;paused:boolean};
export type LearningState={enabled:boolean;publicTabs:boolean;revision?:string;routes:string[];names:Record<string,string>;evidence?:Record<string,RouteEvidence>};

export function learnedState(value:unknown):LearningState|null{
  if(!value||typeof value!=='object')return null;
  const {enabled,routes,publicTabs=false,names={},revision,evidence}=value as Record<string,unknown>;
  if(revision!==undefined&&(typeof revision!=='string'||! /^[a-f0-9]{64}$/.test(revision)))return null;
  if(typeof enabled!=='boolean'||typeof publicTabs!=='boolean'||!Array.isArray(routes)||routes.length>4||
    (!enabled&&(routes.length||publicTabs)))return null;
  if(!routes.every(shape=>typeof shape==='string'&&shape.length>=2&&shape.length<=6&&
    [...shape].every(c=>'FBQ'.includes(c) || publicTabs&&Object.hasOwn(PUBLIC_TABS,c))&&
    shape.indexOf('Q')===shape.lastIndexOf('Q')))return null;
  if(!names || typeof names!=='object'||Array.isArray(names)||
    !Object.entries(names).every(([shape,n])=>routes.includes(shape)&&typeof n==='string'&&n===shortcutName(n))||
    new Set(Object.values(names).map(n=>workflowNameKey(String(n)))).size!==Object.values(names).length)return null;
  if(evidence!==undefined && (!evidence||typeof evidence!=='object'||Array.isArray(evidence)||
    !Object.entries(evidence).every(([shape,v])=>routes.includes(shape)&&v&&typeof v==='object'&&
      Number.isInteger(v.verified)&&v.verified>=1&&v.verified<=32&&Number.isInteger(v.missed)&&v.missed>=0&&
      v.missed+v.verified<=32&&typeof v.paused==='boolean'&&(!v.paused||v.missed>=2))))return null;
  return new Set(routes).size===routes.length?{enabled,publicTabs,...(typeof revision==='string'?{revision}:{}),routes:routes.slice(),names:{...names} as Record<string,string>,...(evidence?{evidence:evidence as Record<string,RouteEvidence>}:{})}:null;
}

/** Only an already verified second, unnamed public-tab route can become the new
 * implementation of an existing nickname. A draft never grants replay authority. */
export function repairAlternatives(state:LearningState,shape:string):string[]{
  const valid=(v:string)=>v.length>=2&&[...v].every((c,i)=>Object.hasOwn(PUBLIC_TABS,c)&&v[i-1]!==c);
  if(!state.enabled||!state.publicTabs||!state.routes.includes(shape)||!state.names[shape]||!valid(shape))return [];
  return state.routes.filter(v=>v!==shape&&!state.names[v]&&!state.evidence?.[v]?.paused&&valid(v));
}
export function routeTitle(shape:string){
  return [...shape].map(code=>code==='F'?'Scroll forward':code==='B'?'Scroll back':code==='Q'?'Search':
    Object.hasOwn(PUBLIC_TABS,code)?'Open '+PUBLIC_TABS[code]:'Unknown').join(' → ');
}

// A template never contains the words and never carries Android action authority.
export function draftRoute(pkg:string,state:unknown,shape:string,query:string):readonly AgentStep[]|null{
  const parsed=learnedState(state);
  if(!playbookFor(pkg)||!parsed?.routes.includes(shape)||parsed.evidence?.[shape]?.paused)return null;
  const steps:AgentStep[]=[];
  for(const code of shape){
    const step=code==='Q'?previewShortcut(pkg,'search',query)?.[0]
      :Object.hasOwn(PUBLIC_TABS,code)?agentStep({verb:'tap',label:PUBLIC_TABS[code],text:''})
      :agentStep({verb:code==='F'?'forward':'backward',label:'',text:''});
    if(!step)return null;
    steps.push(step);
  }
  return Object.freeze(steps);
}

/** Targeted alias and deletion operations require the exact opaque native snapshot. */
export function reviewedRouteMutation(state:LearningState,operation:string):string|null{
  if(!state.enabled||!state.revision||! /^[a-f0-9]{64}$/.test(state.revision))return null;
  const match=/^(delete):([A-Z]{2,6})$|^(name):([A-Z]{2,6}):(.*)$/u.exec(operation);
  if(!match||!state.routes.includes(match[2]||match[4])||match[3]&&match[5]!==''&&shortcutName(match[5])!==match[5])return null;
  return 'review:'+state.revision+':'+operation;
}
