import type {OrganizerEntry} from './organizerCore.ts';
export const repeats=['once','daily','weekly'] as const;
export type ReminderRepeat=typeof repeats[number];
export type ReminderAlert={id:string;token:string;at:number;zone:string;repeat:ReminderRepeat;handlePresent:boolean};
export type ReminderAlertDraft={at:number;zone:string;repeat:ReminderRepeat};
/** Resolve the displayed local date/time, rejecting normalization and past/date-range errors. */
export function resolveReminderTime(day:string,time:string,repeat:ReminderRepeat,now=Date.now()):ReminderAlertDraft{
 if(!/^20\d\d-\d{2}-\d{2}$/.test(day)||!/^([01]\d|2[0-3]):[0-5]\d$/.test(time)||!repeats.includes(repeat))throw Error('Enter a valid date and 24-hour time.');
 const [y,m,d]=day.split('-').map(Number),[h,min]=time.split(':').map(Number),date=new Date(y,m-1,d,h,min,0,0);
 const at=date.getTime();if(!Number.isFinite(at)||date.getFullYear()!==y||date.getMonth()!==m-1||date.getDate()!==d||date.getHours()!==h||date.getMinutes()!==min)throw Error('That local time does not exist (date or daylight saving change).');
 if(at<=now||at-now>366*24*60*60*1000)throw Error('Choose a future time within one year.');
 const zone=Intl.DateTimeFormat().resolvedOptions().timeZone;
 if(!zone||zone.length>80)throw Error('Phone timezone unavailable.');
 return {at,zone,repeat};
}
export function formatReminderAlert(alert:ReminderAlertDraft){
 return new Intl.DateTimeFormat(undefined,{timeZone:alert.zone,dateStyle:'medium',timeStyle:'short'}).format(new Date(alert.at))+' · '+alert.zone+' · '+alert.repeat;
}
export function validReminderAlert(v:unknown,id:number):v is ReminderAlert{
 if(!v||typeof v!=='object')return false;const x=v as ReminderAlert;
 return x.id===String(id)&&typeof x.token==='string'&&/^[0-9a-f-]{36}$/.test(x.token)&&Number.isSafeInteger(x.at)&&x.at>0&&typeof x.zone==='string'&&x.zone.length>0&&x.zone.length<=80&&repeats.includes(x.repeat)&&typeof x.handlePresent==='boolean';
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
