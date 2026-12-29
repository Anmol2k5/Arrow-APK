import test from 'node:test';import assert from 'node:assert/strict';import {resolveReminderTime,validReminderAlert,matchesAlertRow,alertCancellation} from '../src/reminderAlertCore.ts';
const row={id:1,kind:'reminder',title:'Test',due:'2027-01-01',doneOn:null};
test('resolve exact local future time, reject malformed or impossible dates and past timestamps',()=>{const draft=resolveReminderTime('2027-01-01','08:30','weekly',new Date(2026,11,31).getTime());assert.equal(new Date(draft.at).getHours(),8);assert.equal(new Date(draft.at).getMinutes(),30);assert.equal(draft.repeat,'weekly');assert.ok(draft.zone);for(const date of ['2026-02-30','2026-13-01','2026-12-00'])assert.throws(()=>resolveReminderTime(date,'08:30','once',0));assert.throws(()=>resolveReminderTime('2027-01-01','24:00','once',0));assert.throws(()=>resolveReminderTime('2027-01-01','08:30','once',draft.at));});
test('alert review is bound to current unfinished persisted reminder',()=>{assert.ok(matchesAlertRow(row,{...row}));for(const patch of [{title:'Changed'},{due:'2027-01-02'},{doneOn:'2027-01-01'},{id:2},{kind:'note'}])assert.ok(!matchesAlertRow({...row,...patch},row));assert.ok(!matchesAlertRow(undefined,row));});
test('privacy, delete, editing and completion cancel exact reminder; routine mutations do not',()=>{for(const x of ['erase',{kind:'privacy',enabled:true},{kind:'memory',enabled:false},{kind:'organizer',operation:'disable'}])assert.equal(alertCancellation(x),'all');for(const kind of ['organizer_update','organizer_remove','organizer_done'])assert.equal(alertCancellation({kind,expected:row,done:true}),1);assert.equal(alertCancellation({kind:'organizer_done',expected:row,done:false}),null);assert.equal(alertCancellation({kind:'organizer_update',expected:{...row,kind:'note'}}),null);});
test('native receipt must bind exact row and validated fields',()=>{const receipt={id:'1',token:'12345678-1234-1234-1234-123456789abc',at:1800000000000,zone:'Asia/Kolkata',repeat:'once',handlePresent:true};assert.ok(validReminderAlert(receipt,1));assert.ok(!validReminderAlert(receipt,2));for(const p of [{at:Infinity},{token:'bad'},{repeat:'hourly'},{zone:''}])assert.ok(!validReminderAlert({...receipt,...p},1));});
test('ephemeral local note search matches only saved notes and all words',async()=>{const {searchOrganizerNotes}=await import('../src/organizerCore.ts');const a={...row,id:1,kind:'note',title:'Review Hindi project',due:null},b={...a,id:2,title:'Hindi class'},c={...row,id:3,title:'Review Hindi project'};const organizer={nextId:4,items:[a,b,c]};assert.deepEqual(searchOrganizerNotes(organizer,'hindi PROJECT'),[a]);assert.deepEqual(searchOrganizerNotes(organizer,'Hindi'),[a,b]);assert.deepEqual(searchOrganizerNotes(organizer,'missing'),[]);assert.deepEqual(searchOrganizerNotes(organizer,''),[a,b]);});

test('local timer uses bounded durations and typed native receipt',async()=>{const {parseTimerSeconds,validTimerReceipt}=await import('../src/reminderAlertCore.ts');assert.equal(parseTimerSeconds('5','minutes'),300);assert.equal(parseTimerSeconds('1','seconds'),1);assert.throws(()=>parseTimerSeconds('121','minutes'));assert.throws(()=>parseTimerSeconds('0','seconds'));assert.throws(()=>parseTimerSeconds('abc','minutes'));assert.ok(validTimerReceipt({id:'timer',token:'12345678-1234-1234-1234-123456789abc',remainingMs:1000,handlePresent:true}));assert.ok(!validTimerReceipt({id:'timer',remainingMs:-1}));});
import {reminderEditFields,reminderTimeChoices,formatReminderAlert} from '../src/reminderAlertCore.ts';
test('editing recurring alerts uses their next verified date, original clock time and saved zone after travel',()=>{
 const current={id:'1',token:'12345678-1234-1234-1234-123456789abc',zone:'America/New_York',repeat:'daily',
   anchorAt:Date.parse('2027-03-12T07:30:00Z'),at:Date.parse('2027-03-14T07:30:00Z'),handlePresent:true};
 assert(validReminderAlert(current,1));assert.deepEqual(reminderEditFields(current),{day:'2027-03-14',time:'02:30',zone:'America/New_York',repeat:'daily'});
 const now=Date.parse('2027-03-13T19:00:00Z');
 assert.throws(()=>reminderTimeChoices('2027-03-14','02:30','daily',current.zone,now),/does not exist/);
 const options=reminderTimeChoices('2027-03-14','09:15','daily',current.zone,now);
 assert.equal(options.length,1);assert.equal(options[0].at,Date.parse('2027-03-14T13:15:00Z'));assert.equal(options[0].repeat,'daily');
 assert(!validReminderAlert({...current,anchorAt:current.at+1},1));assert(!validReminderAlert({...current,zone:'Not/AZone'},1));
});
test('both valid instants are reviewable in a DST fold, including a half-hour transition',()=>{
 const opts=reminderTimeChoices('2027-11-07','01:30','weekly','America/New_York',Date.parse('2027-11-01T00:00:00Z'));
 assert.deepEqual(opts.map(o=>new Date(o.at).toISOString()),['2027-11-07T05:30:00.000Z','2027-11-07T06:30:00.000Z']);assert.notEqual(formatReminderAlert(opts[0]),formatReminderAlert(opts[1]));
 assert.equal(reminderTimeChoices('2027-11-07','01:30','weekly','America/New_York',opts[0].at)[0].at,opts[1].at);
 const lord=reminderTimeChoices('2027-04-04','01:45','once','Australia/Lord_Howe',Date.parse('2027-04-02T00:00:00Z'));assert.equal(lord.length,2);assert.equal(lord[1].at-lord[0].at,30*60000);
 const ktm=reminderTimeChoices('2027-03-14','05:45','once','Asia/Kathmandu',Date.parse('2027-03-12T00:00:00Z'));assert.equal(new Date(ktm[0].at).toISOString(),'2027-03-14T00:00:00.000Z');
 assert.throws(()=>reminderTimeChoices('2027-02-30','06:00','weekly','Asia/Kolkata',0));assert.throws(()=>reminderTimeChoices('2027-04-04','01:45','once','Invalid/Zone',0));
});
