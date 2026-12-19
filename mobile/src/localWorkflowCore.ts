/** Local workflow language: no arbitrary code, URLs, package IDs, remote calls, or action tokens. */
export const WORKFLOW_KEY = 'arrow.local.workflows.v1';
export const MAX_WORKFLOWS = 8, MAX_STEPS = 5, MAX_INPUT = 2_000, MAX_OUTPUT = 3_400;
export const operations = ['tidy','unique_lines','bullets','count','calculate','study','summarize','translate_hi','translate_en','draft_message','briefing'] as const;
export type Operation = typeof operations[number];
export const opLabel: Record<Operation,string> = {
  tidy:'Tidy spacing',unique_lines:'Remove repeated lines',bullets:'Make a bullet list',count:'Count words and lines',
  calculate:'Calculate an expression',study:'Prepare study questions',summarize:'Prepare a summary request',
  translate_hi:'Prepare Hindi translation',translate_en:'Prepare English translation',
  draft_message:'Prepare message wording',briefing:'Prepare a briefing',
};
const isDraft=(op:Operation)=>['study','summarize','translate_hi','translate_en','draft_message','briefing'].includes(op);
export type Recipe={title:string; scope:'arrow_only'; steps:Operation[]};
export type Entry=Recipe & {id:number; favorite:boolean; revision:number};
export type Shelf={version:1; nextId:number; entries:Entry[]};
export type Run={recipe:Recipe; step:number; output:string; result:'local'|'draft'};
export const builtInRecipes:Recipe[]=[
  {title:'Clean checklist',scope:'arrow_only',steps:['tidy','unique_lines','bullets']},
  {title:'Study notes',scope:'arrow_only',steps:['tidy','study']},
  {title:'Article summary',scope:'arrow_only',steps:['tidy','summarize']},
  {title:'English to Hindi',scope:'arrow_only',steps:['tidy','translate_hi']},
  {title:'Calculate locally',scope:'arrow_only',steps:['calculate']},
  {title:'Message draft',scope:'arrow_only',steps:['tidy','draft_message']},
  {title:'Morning briefing',scope:'arrow_only',steps:['tidy','unique_lines','briefing']},
];
export class WorkflowError extends Error {}
const controls=/[\u0000-\u0008\u000b\u000c\u000e-\u001f\u007f-\u009f\u202a-\u202e\u2066-\u2069\ud800-\udfff]/u;
const credentials=/-----BEGIN .{0,40}PRIVATE KEY|\bBearer\s+\S{12,}|\b(?:sk-[A-Za-z0-9_-]{16,}|AIza[A-Za-z0-9_-]{28,}|gh[pousr]_[A-Za-z0-9_]{16,}|github_pat_[A-Za-z0-9_]{16,})|(?:password|passcode|\botp|\bpin|api[_ -]?key|access[_ -]?token)\s*[:=]\s*\S+/iu;
function exact(v:unknown,keys:string[]):v is Record<string,unknown> {
  return !!v&&typeof v==='object'&&!Array.isArray(v)&&Object.keys(v).length===keys.length&&keys.every(k=>Object.hasOwn(v,k));
}
const validId=(n:unknown):n is number=>Number.isSafeInteger(n)&&Number(n)>0&&Number(n)<=1_000_000;
const bad=()=>new WorkflowError('Use a title, Arrow-only scope and one to five supported steps. Chat preparation must be the last step.');
const corrupt=()=>new WorkflowError('Saved workflows could not be read. Retry or erase saved workflows.');
export function validRecipe(v:unknown):Recipe {
  if(!exact(v,['title','scope','steps'])||v.scope!=='arrow_only'||typeof v.title!=='string'||!v.title.trim()
    ||v.title.trim().length>60||controls.test(v.title)||/[\r\n\t]/.test(v.title)||credentials.test(v.title)
    ||!Array.isArray(v.steps)||!v.steps.length||v.steps.length>MAX_STEPS) throw bad();
  const steps=v.steps.map(op=>{
    if(!operations.includes(op)) throw bad();
    return op as Operation;
  });
  if(steps.slice(0,-1).some(isDraft)) throw bad();
  return {title:v.title.trim(),scope:'arrow_only',steps};
}
const blank=():Shelf=>({version:1,nextId:1,entries:[]});
export function decodeWorkflowShelf(raw:string|null):Shelf {
  if(raw===null) return blank();
  try {
    if(typeof raw!=='string'||raw.length>8_000) throw corrupt();
    const v=JSON.parse(raw);if(!exact(v,['version','nextId','entries'])||v.version!==1||!validId(v.nextId)||
      !Array.isArray(v.entries)||v.entries.length>MAX_WORKFLOWS) throw corrupt();
    const ids=new Set<number>(),nextId=v.nextId;
    const entries=v.entries.map(e=>{
      if(!exact(e,['id','favorite','revision','title','scope','steps'])||!validId(e.id)||e.id>=nextId||
        ids.has(e.id)||!validId(e.revision)||typeof e.favorite!=='boolean') throw corrupt();
      const recipe=validRecipe({title:e.title,scope:e.scope,steps:e.steps});
      if(recipe.title!==e.title) throw corrupt();
      ids.add(e.id);return {...recipe,id:e.id,favorite:e.favorite,revision:e.revision};
    });
    return {version:1,nextId,entries};
  } catch {throw corrupt();}
}
type Mutation={kind:'create';recipe:Recipe}|{kind:'edit';id:number;revision:number;recipe:Recipe}|
  {kind:'delete';id:number;revision:number}|{kind:'favorite';id:number;revision:number;on:boolean};
export function changeWorkflow(s:Shelf,m:Mutation):Shelf {
  if(m.kind==='create'){
    if(s.entries.length>=MAX_WORKFLOWS||s.nextId>=1_000_000)throw new WorkflowError('Your workflow shelf is full.');
    return {...s,nextId:s.nextId+1,entries:[...s.entries,{...validRecipe(m.recipe),id:s.nextId,revision:1,favorite:false}]};
  }
  const current=s.entries.find(e=>e.id===m.id);
  if(!current||current.revision!==m.revision||current.revision>=1_000_000)throw new WorkflowError('This workflow changed. Reload before editing.');
  if(m.kind==='delete')return {...s,entries:s.entries.filter(e=>e.id!==m.id)};
  if(m.kind!=='edit'&&(m.kind!=='favorite'||typeof m.on!=='boolean'))throw bad();
  const patch=m.kind==='edit'?validRecipe(m.recipe):{favorite:m.on};
  return {...s,entries:s.entries.map(e=>e.id!==m.id?e:{...e,...patch,revision:e.revision+1})};
}
export function createWorkflowStore(io:{read():Promise<string|null>;write(s:string):Promise<void>;erase():Promise<void>}) {
  let pending:Promise<unknown>=Promise.resolve();
  function serial<T>(fn:()=>Promise<T>):Promise<T>{const result=pending.then(fn);pending=result.catch(()=>{});return result;}
  async function read(){try{return decodeWorkflowShelf(await io.read());}catch{throw corrupt();}}
  return {
    load:()=>serial(read),
    change:(m:Mutation)=>serial(async()=>{const n=changeWorkflow(await read(),m);
      try{await io.write(JSON.stringify(n));}catch{throw new WorkflowError('The change could not be saved.');}return n;}),
    erase:()=>serial(async()=>{try{await io.erase();}catch{throw new WorkflowError('The shelf could not be erased.');}return blank();})
  };
}
export function startWorkflow(recipe:Recipe,input:string):Run {
  const r=validRecipe(recipe);
  if(typeof input!=='string'||input.length>MAX_INPUT||!input.trim()||controls.test(input))
    throw new WorkflowError('Enter a nonempty input of up to 2,000 characters with no control characters.');
  return {recipe:r,step:0,output:input.replace(/\r\n?/g,'\n'),result:'local'};
}
type Calculator=(input:string)=>{ok:true;value:string;rounded:boolean}|{ok:false;error:'invalid'|'divide-by-zero'};
/** One user interaction per step. Returned strings are inert. No API or action callback is accepted. */
export function advanceWorkflow(r:Run,calculate:Calculator):Run {
  const op=r.recipe.steps[r.step];
  if(!op||!operations.includes(op))throw new WorkflowError('No step is waiting for approval.');
  let output=r.output;
  const lines=()=>output.split('\n').map(l=>l.trim()).filter(Boolean);
  switch(op){
    case 'tidy': output=lines().map(l=>l.replace(/[ \t]+/g,' ')).join('\n');break;
    case 'unique_lines': output=[...new Set(lines())].join('\n');break;
    case 'bullets': output=lines().map(l=>'• '+l.replace(/^[•*]\s+/, '')).join('\n');break;
    case 'count':{const n=lines().length,w=output.trim().split(/\s+/u).length;output=w+' words · '+n+' nonempty lines';break;}
    case 'calculate':{const result=calculate(output);
      if(!result.ok)throw new WorkflowError(result.error==='divide-by-zero'?'Division by zero is undefined.':'Enter one expression, for example 125 × 8.');
      output=(result.rounded?'Approximately ':'')+result.value;break;}
    default:{
      if(credentials.test(output))throw new WorkflowError('Remove recognizable credentials before preparing a chat draft.');
      const prefix:Partial<Record<Operation,string>>={
        study:'Turn these notes into a short study guide and three practice questions.',
        summarize:'Summarize the following passage. Separate its claims from uncertain points.',
        translate_hi:'Translate the following text into Hindi, preserving its meaning.',
        translate_en:'Translate the following text into English, preserving its meaning.',
        draft_message:'Suggest wording for this message. Return a draft only; do not send anything.',
        briefing:'Use only the supplied items to prepare a morning briefing. Do not fetch or invent updates.',
      };
      output=prefix[op]+'\n\nSource material:\n'+output;break;
    }
  }
  if(!output.trim()||output.length>MAX_OUTPUT)throw new WorkflowError('The result is empty or too large. Try a shorter input.');
  return {...r,step:r.step+1,output,result:isDraft(op)?'draft':'local'};
}
