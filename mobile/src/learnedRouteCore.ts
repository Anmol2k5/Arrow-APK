import { agentStep, type AgentStep } from './phoneAgentPlan.ts';
import { playbookFor, previewShortcut } from './phonePlaybooks.ts';

// Match the private native VerifiedRoute vocabulary. Never decode a package's own screen labels.
const PUBLIC_TABS:Readonly<Record<string,string>>=Object.freeze({V:'Videos',L:'Library',P:'Photos',A:'Albums',
  M:'Music',E:'Explore',T:'Trending',D:'Downloads'});
const PREFIX=['Morning','Evening','Daily','Quick','Weekend','Project','My'] as const;
const PURPOSE=['Study','Music','Browse','Research','Search','Review','Routine','Practice'] as const;
export function shortcutName(input:string):string|null{
  const words=input.trim().toLowerCase().split(' ');
  const a=PREFIX.find(s=>s.toLowerCase()===words[0]), b=PURPOSE.find(s=>s.toLowerCase()===words[1]);
  return words.length===2&&a&&b?a+' '+b:null;
}
export type LearningState={enabled:boolean;publicTabs:boolean;routes:string[];names:Record<string,string>};

export function learnedState(value:unknown):LearningState|null{
  if(!value||typeof value!=='object')return null;
  const {enabled,routes,publicTabs=false,names={}}=value as Record<string,unknown>;
  if(typeof enabled!=='boolean'||typeof publicTabs!=='boolean'||!Array.isArray(routes)||routes.length>4||
    (!enabled&&(routes.length||publicTabs)))return null;
  if(!routes.every(shape=>typeof shape==='string'&&shape.length>=2&&shape.length<=6&&
    [...shape].every(c=>'FBQ'.includes(c) || publicTabs&&Object.hasOwn(PUBLIC_TABS,c))&&
    shape.indexOf('Q')===shape.lastIndexOf('Q')))return null;
  if(!names || typeof names!=='object'||Array.isArray(names)||
    !Object.entries(names).every(([shape,n])=>routes.includes(shape)&&typeof n==='string'&&n===shortcutName(n))||
    new Set(Object.values(names)).size!==Object.values(names).length)return null;
  return new Set(routes).size===routes.length?{enabled,publicTabs,routes:routes.slice(),names:{...names} as Record<string,string>}:null;
}

export function routeTitle(shape:string){
  return [...shape].map(code=>code==='F'?'Scroll forward':code==='B'?'Scroll back':code==='Q'?'Search':
    Object.hasOwn(PUBLIC_TABS,code)?'Open '+PUBLIC_TABS[code]:'Unknown').join(' → ');
}

// A template never contains the words and never carries Android action authority.
export function draftRoute(pkg:string,state:unknown,shape:string,query:string):readonly AgentStep[]|null{
  if(!playbookFor(pkg)||!learnedState(state)?.routes.includes(shape))return null;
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
