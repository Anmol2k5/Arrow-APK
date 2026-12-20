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
