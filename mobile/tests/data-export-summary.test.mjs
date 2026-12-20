import assert from 'node:assert/strict';
import test from 'node:test';
import { createArchiveStore, decodeArchive, searchArchive, MAX_ARCHIVE_SUMMARY } from '../src/conversationArchiveCore.ts';
import { defaultAssistantLocalState, formatRedactedActivity } from '../src/assistantLocalDataCore.ts';

test('legacy archive migrates without resetting snapshots, pinning, identifiers, or titles', async () => {
  const row = { id: 7, title: 'Legacy', pinned: true, savedAt: 8,
    messages: [{ role: 'user', content: 'Question' }, { role: 'assistant', content: 'Answer' }] };
  const original = JSON.stringify({ version: 1, nextId: 9, conversations: [row] });
  let bytes = original, writes = 0;
  const store = createArchiveStore({
    async get() { return bytes; }, async put(raw) { writes++; bytes = raw; }, async remove() { bytes = null; },
  });
  assert.deepEqual(await store.load(), { version: 2, nextId: 9, conversations: [row] });
  assert.equal(writes, 0);
  assert.equal(bytes, original);
  const next = await store.change({ kind: 'summary', id: 7, text: '  Local notes\r\nKeep private  ' });
  assert.deepEqual(next.conversations, [{ ...row, summary: 'Local notes\nKeep private' }]);
  assert.deepEqual(decodeArchive(bytes), next);
  assert.equal(searchArchive(next, 'keep private').length, 1);
  const renamed = await store.change({ kind: 'rename', id: 7, title: 'Renamed' });
  assert.deepEqual(renamed.conversations[0].messages, row.messages);
  assert.equal(renamed.conversations[0].summary, next.conversations[0].summary);
  await assert.rejects(store.change({ kind: 'summary', id: 7, text: 'OTP: secret' }), /credential/);
  await assert.rejects(store.change({ kind: 'summary', id: 7, text: 'x'.repeat(MAX_ARCHIVE_SUMMARY + 1) }), /650/);
  await assert.rejects(store.change({ kind: 'summary', id: 90, text: 'wrong conversation' }), /changed/);
  const cleared = await store.change({ kind: 'summary', id: 7, text: ' \n' });
  assert.equal(cleared.conversations[0].summary, undefined);
  assert.equal(searchArchive(cleared, 'keep private').length, 0);
  assert.throws(() => decodeArchive(JSON.stringify({ version: 1, nextId: 9, conversations: [{ ...row, summary: 'unexpected in v1' }] })), /couldn’t be read/);
});

test('redacted export excludes exact times, data from other settings, and unrecognized categories', () => {
  const state = defaultAssistantLocalState();
  const minute = Math.floor(new Date('2026-12-19T06:54:00Z').valueOf() / 60_000);
  const rows = [{ kind: 'workflow', status: 'completed', minute, name: 'secret name', token: 'secret token' },
    { kind: 'raw attacker text', status: 'opened', minute }, { kind: 'chat', status: 'made-up status', minute }];
  assert.equal(formatRedactedActivity({ ...state, activity: rows }), null);
  const shown = formatRedactedActivity({ ...state, privacyMode: false, activityEnabled: true, activity: rows });
  assert.match(shown, /2026-12-19 UTC \| workflow \| completed/);
  assert.doesNotMatch(shown, /06:54|secret|attacker|made-up/);
  assert.equal(shown.split('\n').length, 3);
});
