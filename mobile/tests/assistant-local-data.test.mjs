import assert from 'node:assert/strict';
import test from 'node:test';
import {
  AssistantLocalDataError, MAX_LOCAL_ACTIVITY, LOCAL_ACTIVITY_RETENTION_MINUTES, createAssistantLocalData,
} from '../src/assistantLocalDataCore.ts';

function storage() {
  let value = null;
  let writeCount = 0;
  return {
    read: async () => value,
    write: async (next) => { value = next; writeCount++; },
    erase: async () => { value = null; },
    snapshot: () => value,
    writes: () => writeCount,
    replace: (next) => { value = next; },
  };
}
const fakeNow = () => 60_000 * 30_000;
const openSettings = (repository) => repository.mutate({ kind: 'privacy', enabled: false });

test('starts private; reading or attempted events never writes or enables a category', async () => {
  const store = storage();
  const data = createAssistantLocalData(store, fakeNow);
  assert.equal((await data.load()).privacyMode, true);
  assert.equal(await data.record('settings_handoff', 'opened'), false);
  await assert.rejects(data.mutate({ kind: 'activity', enabled: true }), AssistantLocalDataError);
  assert.equal(store.snapshot(), null);
  assert.equal(store.writes(), 0);

  await openSettings(data);
  const optIns = await data.load();
  assert.equal(optIns.memoryEnabled, false);
  assert.equal(optIns.activityEnabled, false);
  const count = store.writes();
  assert.equal(await data.record('chat', 'completed'), false);
  assert.equal(store.writes(), count);
});

test('only fixed preferences can be saved, edited, individually removed, or cleared by disabling memory', async () => {
  const store = storage();
  const data = createAssistantLocalData(store, fakeNow);
  await openSettings(data);
  await data.mutate({ kind: 'memory', enabled: true });
  await data.mutate({ kind: 'preferences', patch: { language: 'hinglish', responseStyle: 'brief' } });
  assert.deepEqual((await createAssistantLocalData(store, fakeNow).load()).preferences,
    { language: 'hinglish', responseStyle: 'brief' });
  const before = store.snapshot();
  await assert.rejects(data.mutate({ kind: 'preferences', patch: { language: 'paste my token' } }), /supported language/);
  await assert.rejects(data.mutate({ kind: 'preferences', patch: { notes: 'sensitive message text' } }), /supported preference/);
  assert.equal(store.snapshot(), before);
  await data.mutate({ kind: 'preferences', patch: { language: 'hindi' } });
  const partial = await data.mutate({ kind: 'preferences', patch: { responseStyle: null } });
  assert.deepEqual(partial.preferences, { language: 'hindi', responseStyle: null });
  const off = await data.mutate({ kind: 'memory', enabled: false });
  assert.deepEqual(off.preferences, { language: null, responseStyle: null });
});

test('activity accepts only redacted action/state/time, limits count and ages out before display', async () => {
  const store = storage();
  let minute = 30_000;
  const data = createAssistantLocalData(store, () => minute * 60_000);
  await openSettings(data);
  await data.mutate({ kind: 'activity', enabled: true });
  assert.equal(await data.record('screen X: bank PIN 1234', 'opened'), false);
  assert.equal(await data.record('phone_guide', 'token hidden here'), false);
  for (let i = 0; i < 20; i++) {
    minute++;
    assert.equal(await data.record('phone_guide', 'opened'), true);
  }
  const got = (await data.load()).activity;
  assert.equal(got.length, MAX_LOCAL_ACTIVITY);
  assert.deepEqual(got.at(-1), { kind: 'phone_guide', status: 'opened', minute });
  assert(!store.snapshot().includes('PIN'));
  assert(!store.snapshot().includes('token'));
  minute += LOCAL_ACTIVITY_RETENTION_MINUTES;
  assert.deepEqual((await data.load()).activity, []);
});

test('queued opt-out and privacy erase cannot be overwritten by concurrent logging', async () => {
  const store = storage();
  const data = createAssistantLocalData(store, fakeNow);
  await openSettings(data);
  await data.mutate({ kind: 'activity', enabled: true });
  await data.mutate({ kind: 'memory', enabled: true });
  await data.mutate({ kind: 'preferences', patch: { language: 'english' } });
  const logged = data.record('chat', 'opened');
  const wipe = data.mutate({ kind: 'privacy', enabled: true });
  const later = data.record('chat', 'completed');
  assert.equal(await logged, true);
  assert.deepEqual(await wipe, {
    privacyMode: true, memoryEnabled: false, activityEnabled: false,
    preferences: { language: null, responseStyle: null }, activity: [],
  });
  assert.equal(await later, false);
  assert(!store.snapshot().includes('"chat"'));
  assert(!store.snapshot().includes('"english"'));
  await openSettings(data);
  assert.equal(await data.record('chat', 'completed'), false);
});

test('clearing only activity preserves opt-in and memory; full delete restores privacy and null storage', async () => {
  const store = storage();
  const data = createAssistantLocalData(store, fakeNow);
  await openSettings(data);
  await data.mutate({ kind: 'memory', enabled: true });
  await data.mutate({ kind: 'preferences', patch: { language: 'hindi' } });
  await data.mutate({ kind: 'activity', enabled: true });
  await data.record('workflow', 'completed');
  const cleared = await data.mutate({ kind: 'clear_activity' });
  assert(cleared.activityEnabled);
  assert.equal(cleared.preferences.language, 'hindi');
  assert.deepEqual(cleared.activity, []);
  await data.record('workflow', 'failed');
  assert.deepEqual((await data.mutate({ kind: 'activity', enabled: false })).activity, []);
  await data.erase();
  assert.equal(store.snapshot(), null);
  assert.equal((await data.load()).privacyMode, true);
});

test('bad data is quarantined; storage errors never expose raw messages, enable logging, or block features', async () => {
  const store = storage();
  const data = createAssistantLocalData(store, fakeNow);
  store.replace('{"token":"private error data"}');
  await assert.rejects(data.load(), (failure) => failure instanceof AssistantLocalDataError && !failure.message.includes('private error data'));
  assert.equal(await data.record('chat', 'completed'), false);
  assert.equal(store.writes(), 0);
  await data.erase();
  const broken = createAssistantLocalData({
    read: async () => { throw new Error('internal device string'); },
    write: async () => { throw new Error('internal device string'); },
    erase: async () => { throw new Error('internal device string'); },
  }, fakeNow);
  await assert.rejects(broken.erase(), (failure) => failure instanceof AssistantLocalDataError && !failure.message.includes('internal device string'));
  assert.equal(await broken.record('device_lab', 'completed'), false);
});

test('local organizer is separately enabled, validates dates and stale edits, persists daily state, and clears with memory',async()=>{
 const store=storage();let now=new Date(2026,11,25,12).getTime();const data=createAssistantLocalData(store,()=>now);
 await assert.rejects(data.mutate({kind:'organizer',operation:'enable'}),AssistantLocalDataError);
 await openSettings(data);await data.mutate({kind:'memory',enabled:true});
 await assert.rejects(data.mutate({kind:'organizer_add',entry:{kind:'note',title:'Read docs',due:null}}),/enable/i);
 await data.mutate({kind:'organizer',operation:'enable'});
 await assert.rejects(data.mutate({kind:'organizer_add',entry:{kind:'reminder',title:'Bad date',due:'2026-02-30'}}),/valid reminder date/i);
 await assert.rejects(data.mutate({kind:'organizer_add',entry:{kind:'note',title:'password: sample',due:null}}),/credentials/i);
 await data.mutate({kind:'organizer_add',entry:{kind:'note',title:'Read docs',due:null}});
 await data.mutate({kind:'organizer_add',entry:{kind:'reminder',title:'Submit project',due:'2026-12-25'}});
 const s=await data.mutate({kind:'organizer_add',entry:{kind:'routine',title:'Review checklist',due:null}});
 const routine=s.organizer.items[2];
 await data.mutate({kind:'organizer_done',expected:routine,done:true,day:'2026-12-25'});
 const saved=await createAssistantLocalData(store,()=>now).load();assert.equal(saved.organizer.items[2].doneOn,'2026-12-25');
 await assert.rejects(data.mutate({kind:'organizer_remove',expected:routine}),/changed/i);
 now=new Date(2026,11,26,12).getTime();
 await assert.rejects(data.mutate({kind:'organizer_done',expected:saved.organizer.items[2],done:true,day:'2026-12-25'}),/day changed/i);
 const {organizerBrief}=await import('../src/organizerCore.ts');const brief=organizerBrief(saved.organizer,'2026-12-26');assert.equal(brief.remaining,1);assert.equal(brief.due[0].title,'Submit project');
 assert.equal(JSON.parse(store.snapshot()).version,3);
 const cleared=await data.mutate({kind:'memory',enabled:false});assert.equal(cleared.organizer,undefined);assert.equal(JSON.parse(store.snapshot()).version,2);
});

test('music app is an optional reviewed enum; privacy, delete, corrupt and legacy preferences fail closed', async()=>{
 const store=storage(), data=createAssistantLocalData(store,fakeNow);
 const set=v=>data.mutate({kind:'preferences',patch:{musicApp:v}});
 await assert.rejects(set('spotify'));await openSettings(data);await data.mutate({kind:'memory',enabled:true});
 await set('spotify');await data.mutate({kind:'preferences',patch:{language:'hindi'}});
 assert.equal((await createAssistantLocalData(store,fakeNow).load()).preferences.musicApp,'spotify');
 await assert.rejects(set('not-a-package'));assert.equal((await data.load()).preferences.musicApp,'spotify');
 await set('youtube');await set(null);assert.equal((await data.load()).preferences.musicApp,undefined);
 await set('spotify');await data.mutate({kind:'memory',enabled:false});assert.equal((await data.load()).preferences.musicApp,undefined);
 await data.mutate({kind:'memory',enabled:true});await set('youtube');await data.mutate({kind:'privacy',enabled:true});
 assert.equal((await data.load()).preferences.musicApp,undefined);await assert.rejects(set('youtube'));
});
