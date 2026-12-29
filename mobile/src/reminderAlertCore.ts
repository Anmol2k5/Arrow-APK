import type {OrganizerEntry} from './organizerCore.ts';
export const repeats=['once','daily','weekly'] as const;
export type ReminderRepeat=typeof repeats[number];
export type ReminderAlert={id:string;token:string;at:number;anchorAt?:number;zone:string;repeat:ReminderRepeat;handlePresent:boolean};
export type ReminderAlertDraft={at:number;zone:string;repeat:ReminderRepeat};
const minute=60_000;
type Wall={day:string;time:string;offset:number};
function formatter(zone:string){
 if(!zone||zone.length>80)throw Error('Reminder timezone unavailable.');
 return new Intl.DateTimeFormat('en-GB-u-ca-gregory-nu-latn',{timeZone:zone,year:'numeric',month:'2-digit',day:'2-digit',hour:'2-digit',minute:'2-digit',hourCycle:'h23'});
}
function wall(f:Intl.DateTimeFormat,at:number):Wall{
 const p=Object.fromEntries(f.formatToParts(new Date(at)).map(part=>[part.type,part.value]));
 const h=p.hour==='24'?'00':p.hour;
 if(!/^\d{4}$/.test(p.year)||![p.month,p.day,h,p.minute].every(v=>/^\d{2}$/.test(v)))throw Error('Could not resolve the reminder timezone.');
 return {day:p.year+'-'+p.month+'-'+p.day,time:h+':'+p.minute,offset:
   Math.round((Date.UTC(+p.year,+p.month-1,+p.day,+h,+p.minute)-Math.floor(at/minute)*minute)/minute)};
}
export function reminderEditFields(alert:ReminderAlert){
 const f=formatter(alert.zone);
 return {day:wall(f,alert.at).day,time:wall(f,alert.anchorAt??alert.at).time,zone:alert.zone,repeat:alert.repeat};
}
/** Civil time is interpreted in the timezone being reviewed, not the traveler's
 * current OS zone. Round-trip each plausible offset; a gap has zero answers and
 * a fold has two. Require an explicit selection rather than silently guessing. */
export function reminderTimeChoices(day:string,time:string,repeat:ReminderRepeat,zone:string,now=Date.now()):ReminderAlertDraft[]{
 if(!/^20\d\d-\d{2}-\d{2}$/.test(day)||!/^([01]\d|2[0-3]):[0-5]\d$/.test(time)||!repeats.includes(repeat)||!Number.isFinite(now))throw Error('Enter a valid date and 24-hour time.');
 const [y,m,d]=day.split('-').map(Number),[h,min]=time.split(':').map(Number),nominal=Date.UTC(y,m-1,d,h,min);
 if(new Date(nominal).toISOString().slice(0,10)!==day)throw Error('That calendar date does not exist.');
 const f=formatter(zone);
 // Modern IANA zones relevant to this one-year scheduler have at most one
 // offset transition within 24 h. Include both sides, including half-hour folds.
 const offsets=new Set([-48,-24,0,24,48].map(hours=>wall(f,nominal+hours*3600000).offset));
 const candidates=[...offsets].map(offset=>nominal-offset*minute).filter(at=>{const w=wall(f,at);return w.day===day&&w.time===time;}).sort((a,b)=>a-b);
 if(!candidates.length)throw Error('That local time does not exist in '+zone+' (clock change).');
 const options=candidates.filter(at=>at>now&&at-now<=366*24*60*60*1000);
 if(!options.length)throw Error('Choose a future date and time within one year.');
 return options.map(at=>({at,zone,repeat}));
}
export function resolveReminderTime(day:string,time:string,repeat:ReminderRepeat,now=Date.now()):ReminderAlertDraft{
 const options=reminderTimeChoices(day,time,repeat,Intl.DateTimeFormat().resolvedOptions().timeZone,now);
 if(options.length!==1)throw Error('That local time occurs twice. Choose the intended UTC offset.');
 return options[0];
}
export function formatReminderAlert(alert:ReminderAlertDraft){
 const offset=wall(formatter(alert.zone),alert.at).offset,mag=Math.abs(offset);
 const label='UTC'+(offset<0?'−':'+')+String(Math.floor(mag/60)).padStart(2,'0')+':'+String(mag%60).padStart(2,'0');
 return new Intl.DateTimeFormat(undefined,{timeZone:alert.zone,dateStyle:'medium',timeStyle:'short'}).format(new Date(alert.at))+' · '+alert.zone+' ('+label+') · '+alert.repeat;
}
export function validReminderAlert(v:unknown,id:number):v is ReminderAlert{
 if(!v||typeof v!=='object')return false;const x=v as ReminderAlert;
 try{formatter(x.zone);}catch{return false;}
 return x.id===String(id)&&typeof x.token==='string'&&/^[0-9a-f-]{36}$/.test(x.token)&&Number.isSafeInteger(x.at)&&x.at>0&&(x.anchorAt===undefined||Number.isSafeInteger(x.anchorAt)&&x.anchorAt>0&&x.anchorAt<=x.at)&&typeof x.zone==='string'&&x.zone.length>0&&x.zone.length<=80&&repeats.includes(x.repeat)&&typeof x.handlePresent==='boolean';
}
export function matchesAlertRow(current:OrganizerEntry|undefined,expected:OrganizerEntry):boolean{
 return !!current&&current.id===expected.id&&current.kind==='reminder'&&current.due===expected.due&&current.title===expected.title&&current.doneOn===null&&expected.doneOn===null;
}
export function alertCancellation(mutation: {kind:string;enabled?:boolean;operation?:string;expected?:OrganizerEntry;done?:boolean}|'erase'):'all'|number|null{
 if(mutation==='erase'||(mutation.kind==='privacy'&&mutation.enabled===true)||(mutation.kind==='memory'&&mutation.enabled===false)||(mutation.kind==='organizer'&&mutation.operation==='disable'))return 'all';
 if((mutation.kind==='organizer_remove'||mutation.kind==='organizer_update'||(mutation.kind==='organizer_done'&&mutation.done===true))&&mutation.expected?.kind==='reminder')return mutation.expected.id;
 return null;
}
export type OrganizerTimerReceipt={id:'timer';token:string;remainingMs:number;handlePresent:boolean};
export function validTimerReceipt(v:unknown):v is OrganizerTimerReceipt{
 if(!v||typeof v!=='object')return false;const x=v as OrganizerTimerReceipt;return x.id==='timer'&&typeof x.token==='string'&&/^[0-9a-f-]{36}$/.test(x.token)&&Number.isSafeInteger(x.remainingMs)&&x.remainingMs>=0&&x.remainingMs<=7_200_000&&typeof x.handlePresent==='boolean';
}
export function parseTimerSeconds(amount:string,unit:'seconds'|'minutes'):number{
 if(!/^[1-9]\d{0,3}$/.test(amount)||!['seconds','minutes'].includes(unit))throw Error('Enter a whole positive timer duration.');const seconds=Number(amount)*(unit==='minutes'?60:1);if(seconds>7200)throw Error('Choose at most two hours.');return seconds;
}
