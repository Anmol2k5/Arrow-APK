export type TaskPhase = 'observing'|'planning'|'confirming'|'executing'|'verifying'|'recovering'|'paused'|'complete'|'failed';
const phaseLabels:Readonly<Record<TaskPhase,string>> = Object.freeze({
  observing:'Reading the selected screen', planning:'Preparing a next step', confirming:'Waiting for review',
  executing:'Running the approved step', verifying:'Checking what changed', recovering:'Needs another route',
  paused:'Task paused', complete:'Plan steps finished', failed:'Task stopped before completion',
});
function object(v:unknown):Record<string,unknown>|null{
  if(v===null||typeof v!=='object'||Array.isArray(v))return null;
  return v as Record<string,unknown>;
}
export function assistantTaskStatus(raw:unknown):{phase:string;progress:string}|null{
  const v=object(raw);if(!v)return null;
  const label=typeof v.phase==='string'&&Object.prototype.hasOwnProperty.call(phaseLabels,v.phase)?phaseLabels[v.phase as TaskPhase]:'';
  const {currentStep,totalSteps}=v;
  let progress=typeof currentStep==='number'&&typeof totalSteps==='number'&&Number.isInteger(currentStep)&&
    Number.isInteger(totalSteps)&&currentStep>0&&currentStep<=totalSteps&&totalSteps<=20
    ?'Step '+currentStep+' of '+totalSteps:'';
  const reviews=object(v.navigationReviews);
  if(reviews){
    const {proposed:p,approved:a,dispatched:d,verified:f}=reviews;
    if(typeof p==='number'&&typeof a==='number'&&typeof d==='number'&&typeof f==='number'&&
       [p,a,d,f].every(Number.isInteger)&&p<=3&&a<=p&&d<=a&&f<=d&&f>=0)
       progress=p+' proposed · '+a+' approved · '+d+' dispatched · '+f+' verified';
  }
  return label||progress?{phase:label,progress}:null;
}
export function assistantPermissions(input:{microphone:unknown;overlay:unknown;agent:unknown}){
  const mic=object(input.microphone),floating=object(input.overlay),agent=object(input.agent);
  const status=(raw:unknown)=>raw===true?'Allowed':raw===false?'Off':'Unavailable';
  // Lack of a capability is distinct from the user turning it off.
  return [
    {label:'Microphone',state:status(mic?.granted)},
    {label:'Display over other apps',state:floating?.available===true?status(floating.allowed):'Unavailable in this build'},
    {label:'Phone Agent accessibility',state:agent?.available===true?status(agent.connected):'Unavailable in this build'},
  ] as const;
}
