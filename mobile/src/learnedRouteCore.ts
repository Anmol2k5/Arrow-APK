import { agentStep, type AgentStep } from './phoneAgentPlan.ts';
import { playbookFor, previewShortcut } from './phonePlaybooks.ts';

export type LearningState={enabled:boolean;routes:string[]};

export function learnedState(value:unknown):LearningState|null{
  if(!value||typeof value!=='object')return null;
  const {enabled,routes}=value as Record<string,unknown>;
  if(typeof enabled!=='boolean'||!Array.isArray(routes)||routes.length>4||(!enabled&&routes.length))return null;
  if(!routes.every(shape=>typeof shape==='string'&&/^[FBQ]{2,6}$/.test(shape)&&shape.indexOf('Q')===shape.lastIndexOf('Q')))return null;
  return new Set(routes).size===routes.length?{enabled,routes:routes.slice()}:null;
}

export function routeTitle(shape:string){
  return [...shape].map(code=>code==='F'?'Scroll forward':code==='B'?'Scroll back':'Search').join(' → ');
}

// A template never contains the words and never carries Android action authority.
export function draftRoute(pkg:string,state:unknown,shape:string,query:string):readonly AgentStep[]|null{
  if(!playbookFor(pkg)||!learnedState(state)?.routes.includes(shape))return null;
  const steps:AgentStep[]=[];
  for(const code of shape){
    const step=code==='Q'?previewShortcut(pkg,'search',query)?.[0]
      :agentStep({verb:code==='F'?'forward':'backward',label:'',text:''});
    if(!step)return null;
    steps.push(step);
  }
  return Object.freeze(steps);
}
