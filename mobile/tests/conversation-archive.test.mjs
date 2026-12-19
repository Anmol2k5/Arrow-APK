import assert from 'node:assert/strict';
import test from 'node:test';
import { createArchiveStore, decodeArchive, MAX_ARCHIVE, prepareArchiveMessages, searchArchive } from '../src/conversationArchiveCore.ts';

const fixture = [{role:'user',content:'Explain photosynthesis 🌱'}, {role:'assistant',content:'Plants use light.'}];
const create = (title, now = 1, messages = fixture) => ({ kind:'save', title, now, messages });
function memory(initial = null) {
  let raw = initial;
  let writes = 0;
  const store = createArchiveStore({
    async get() { return raw; },
    async put(next) { writes++; raw = next; },
    async remove() { raw = null; },
  });
  return { store, bytes: () => raw, writes: () => writes };
}

test('private by default and only completed text becomes an explicitly saved snapshot', async () => {
  const database = memory();
  assert.deepEqual((await database.store.load()).conversations, []);
  const messages = prepareArchiveMessages([
    ...fixture.map((m) => ({ ...m, state: 'complete', relayUrl: 'ignored', draft: 'ignored' })),
    { role: 'assistant', state: 'stopped', content: 'private partial' },
  ]);
  assert.deepEqual(messages, fixture);
  assert.equal(database.writes(), 0);
  await database.store.change(create('Study chat', 42, messages));
  assert.equal(database.writes(), 1);
  assert.deepEqual((await database.store.load()).conversations[0].messages, fixture);
  assert.doesNotMatch(database.bytes(), /relayUrl|draft|private partial/);
});

test('rename, pin, search by text and delete mutate local history only', async () => {
  const {store} = memory();
  await store.change(create('Earlier'));
  await store.change(create('Later', 100));
  await store.change({kind:'rename',id:1,title:' Earlier snapshots '});
  const pinned = await store.change({kind:'pin',id:1,pinned:true});
  assert.deepEqual(searchArchive(pinned, 'PHOTOSYNTHESIS').map((x) => x.title), ['Earlier snapshots', 'Later']);
  assert.deepEqual(searchArchive(pinned, 'later').map((x) => x.id), [2]);
  await store.change({kind:'delete',id:1});
  await assert.rejects(store.change({kind:'pin',id:1,pinned:false}), /changed/);
  assert.deepEqual((await store.load()).conversations.map((x) => x.id), [2]);
  await store.erase();
  assert.equal((await store.load()).conversations.length, 0);
});

test('credential defenses, byte budget and identifier quota do not silently save partial data', async () => {
  const database = memory();
  const {store} = database;
  const exactRelay = 'A'.repeat(32);
  assert.throws(() => prepareArchiveMessages([{role:'user', content:exactRelay, state:'complete'}], exactRelay), /credential/);
  for (const content of ['API key: example', 'OTP = 012346', 'x'.repeat(8_001)])
    await assert.rejects(store.change(create('Title', 1, [{role:'user', content}])) , /credential|long/);
  await assert.rejects(store.change(create('Large', 1, Array.from({length: 24}, () => ({role:'user',content:'न'.repeat(900)})))), /large/);
  assert.equal(database.writes(), 0);
  for (let i=0; i < MAX_ARCHIVE; i++) await store.change(create('Title'));
  await assert.rejects(store.change(create('Over cap')), /full/);
  assert.equal(database.writes(), MAX_ARCHIVE);
});

test('corrupt or unsupported saved shape fails closed but can be deleted without parsing it', async () => {
  const row = { id: 1, title:'Test', savedAt:10, pinned:false, messages:fixture };
  for (const conversations of [[row,row], [{...row, token:'not allowed'}], [{...row, messages:[{...fixture[0], attachment:'x'}]}]]) {
    const raw = JSON.stringify({version:1,nextId:2,conversations});
    const db = memory(raw);
    await assert.rejects(db.store.load(), /couldn’t be read/);
    assert.equal(db.writes(), 0);
    await db.store.erase();
    assert.equal(db.bytes(), null);
  }
  assert.throws(() => decodeArchive('{"version":5}'), /couldn’t be read/);
});

test('concurrent edits are sequenced with erase and content quota does not mutate earlier saves', async () => {
  const {store} = memory();
  await Promise.all([store.change(create('1')), store.change(create('2')), store.erase(), store.change(create('3'))]);
  assert.deepEqual((await store.load()).conversations.map((x) => x.title), ['3']);
  const messages = Array.from({length:3}, () => ({role:'user', content:'x'.repeat(8_000)}));
  for (let i=0; i < 3; i++) await store.change(create('Large', 2, messages));
  await assert.rejects(store.change(create('Too much aggregate', 2, messages)), /full/);
  assert.equal((await store.load()).conversations.length, 4);
});
