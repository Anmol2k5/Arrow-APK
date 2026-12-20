// A goal-scoped capability. The relay never supplies an intent, text to type,
// application identity, success signal, or local approval. Nothing persists.
export type BatteryGoal = 'inspect' | 'on' | 'off';
export type Step = 'verify' | 'review-settings';
export type Phase = 'idle' | 'permission' | 'observe' | 'reading' | 'select'
  | 'planning' | 'approval' | 'validating' | 'user-step' | 'paused' | 'recover'
  | 'completed' | 'failed' | 'cancelled';
type Entry = 'started' | 'consent' | 'measured' | 'previewed' | 'approved' | 'handoff' |
  'verified' | 'paused' | 'resumed' | 'cancelled' | 'expired' | 'not-verified' | 'unavailable' | 'rejected';
type Reason = 'expired' | 'unavailable' | 'changed' | 'not-at-goal' | 'invalid-proposal' | 'limit';
export type GuidedSnapshot = Readonly<{
  phase: Phase; rev: number; goal: BatteryGoal | null; reading: boolean | null;
  observation: number; step: Step | null; reason: Reason | null; journal: readonly Entry[];
}>;
export interface GuidedPorts {
  now(): number;
  foreground(): boolean;
  readPowerSaver(): Promise<unknown>;
  openPowerSettings(): Promise<void>;
  suggest?(prompt: string, signal: AbortSignal): Promise<string>;
}
const lifetime = 180000, frameTTL = 25000, maxReads = 10;
const first: GuidedSnapshot = Object.freeze({phase:'idle', rev:0, goal:null, reading:null, observation:0,
  step:null, reason:null, journal:Object.freeze([])});
const terminal = (p:Phase) => ['idle','cancelled','completed','failed'].includes(p);
function wanted(goal:BatteryGoal, value:boolean): Step {
  return goal === 'inspect' || (goal === 'on') === value ? 'verify' : 'review-settings';
}

// The model may express exactly one enumerated proposal for one local frame.
// Validate lexical form before parsing to reject duplicated or escaped keys.
export function decodeGuidedStep(raw:unknown, frame:number, expected:Step): boolean {
  if(typeof raw !== 'string' || raw.length>180 || !Number.isSafeInteger(frame) || frame<1) return false;
  const s=raw.trim();
  if(!/^\{\s*(?:"frame"\s*:\s*[1-9][0-9]{0,9}\s*,\s*"step"\s*:\s*"(?:review-settings|verify)"|"step"\s*:\s*"(?:review-settings|verify)"\s*,\s*"frame"\s*:\s*[1-9][0-9]{0,9})\s*\}$/u.test(s)) return false;
  try {const p=JSON.parse(s); return p.frame===frame && p.step===expected;} catch {return false;}
}

export function createGuidedRun(io:GuidedPorts, changed:(s:GuidedSnapshot)=>void=()=>{}) {
  let v=first, frame=0, frameAt=0, deadline=0, lastTime=0, reads=0, handedOff=false;
  let network: AbortController|null=null;
  function update(patch:Partial<GuidedSnapshot>, event?:Entry) {
    const journal=event ? Object.freeze([...v.journal,event].slice(-32)) : v.journal;
    v=Object.freeze({...v,...patch,rev:v.rev+1,journal}); changed(v); return v;
  }
  function abort() { const c=network; network=null; c?.abort(); }
  function wipe(phase:Phase,event:Entry,reason:Reason|null=null){
    abort(); return update({phase,reading:null,step:null,observation:0,reason},event);
  }
  function tick() {
    if(terminal(v.phase)) return v;
    const now=io.now();
    if(!Number.isFinite(now)||now<lastTime||now>=deadline) return wipe('failed','expired','expired');
    lastTime=now;
    if(v.observation>0 && now-frameAt>=frameTTL && ['approval','select','planning','validating'].includes(v.phase))
      return wipe('recover','not-verified','changed');
    return v;
  }
  function accepts(rev:number,phase:Phase) {
    tick();return v.rev===rev && v.phase===phase && io.foreground();
  }
  function start(goal:BatteryGoal) {
    if(!terminal(v.phase)||!['inspect','on','off'].includes(goal)||!io.foreground()) return;
    const now=io.now(); if(!Number.isFinite(now)||now<0) return;
    lastTime=now; deadline=now+lifetime; reads=0; handedOff=false; abort();
    v=Object.freeze({...first,rev:v.rev});
    update({phase:'permission',goal},'started');
  }
  function allow(rev:number){if(accepts(rev,'permission')) update({phase:'observe'},'consent');}
  function pause(){
    if(terminal(v.phase)||v.phase==='paused') return;
    // Pausing before the initial consent cannot implicitly grant read access.
    if(v.phase==='permission') {cancel();return;}
    wipe('paused','paused');
  }
  function resume(rev:number){if(accepts(rev,'paused')) update({phase:'observe'},'resumed');}
  function cancel(){ if(!terminal(v.phase)) wipe('cancelled','cancelled'); }
  function budget(){ if(++reads<=maxReads) return true;wipe('failed','not-verified','limit');return false; }
  async function observe(rev:number){
    if(!['observe','recover','user-step'].includes(v.phase)||!accepts(rev,v.phase)||!budget()) return;
    const tag=update({phase:'reading',step:null,reading:null,observation:0,reason:null}).rev;
    let value:unknown;try{value=await io.readPowerSaver();}catch{value=null;}
    if(!accepts(tag,'reading'))return;
    if(typeof value!=='boolean') {wipe('recover','unavailable','unavailable');return;}
    frameAt=io.now();
    if(handedOff && wanted(v.goal!,value)==='review-settings') {wipe('recover','not-verified','not-at-goal');return;}
    update({phase:'select',reading:value,observation:++frame},'measured');
  }
  async function plan(rev:number,source:'local'|'relay'){
    if(!accepts(rev,'select')||v.goal===null||v.reading===null) return;
    const expected=wanted(v.goal,v.reading), id=v.observation;
    if(source==='local'){ update({phase:'approval',step:expected},'previewed');return;}
    if(source!=='relay'||!io.suggest) return;
    const prompt=[
      'Choose one proposed step in a read-only Android Battery Saver guide; never claim completion.',
      'Return a JSON object with exactly frame (number) and step (verify or review-settings).',
      'Use verify if the requested state matches the measured state or the goal is inspect. Otherwise use review-settings.',
      JSON.stringify({frame:id,goal:v.goal,measured:v.reading?'on':'off'}),
    ].join('\n');
    const controller=new AbortController(); network=controller;
    const tag=update({phase:'planning'}).rev;
    let raw:unknown;try{raw=await io.suggest(prompt,controller.signal);}catch{raw=null;}
    if(network!==controller||controller.signal.aborted||!accepts(tag,'planning'))return;
    network=null;
    if(!decodeGuidedStep(raw,id,expected)){wipe('recover','rejected','invalid-proposal');return;}
    update({phase:'approval',step:expected},'previewed');
  }
  async function approve(rev:number){
    if(!accepts(rev,'approval')||!v.step||v.reading===null||!budget())return;
    // Consume this exact preview before any await. Recheck real device state
    // after local approval; never dispatch or complete from stale evidence.
    const step=v.step,before=v.reading;
    const tag=update({phase:'validating',step:null},'approved').rev;
    let value:unknown;try{value=await io.readPowerSaver();}catch{value=null;}
    if(!accepts(tag,'validating'))return;
    if(typeof value!=='boolean'){wipe('recover','unavailable','unavailable');return;}
    if(value!==before||wanted(v.goal!,value)!==step){wipe('recover','not-verified','changed');return;}
    if(step==='verify'){
      update({phase:'completed',reading:value,observation:++frame},'verified');return;
    }
    if(handedOff){wipe('failed','not-verified','limit');return;}
    handedOff=true;
    const handoff=update({phase:'user-step',reading:null,observation:0},'handoff').rev;
    try{await io.openPowerSettings();}catch{
      if(accepts(handoff,'user-step'))wipe('recover','unavailable','unavailable');
    }
  }
  return Object.freeze({snapshot:()=>v,start,allow,pause,resume,cancel,tick,observe,plan,approve});
}
