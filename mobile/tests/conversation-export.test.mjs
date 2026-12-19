import assert from 'node:assert/strict';
import test from 'node:test';
import { ArchiveError, prepareConversationExport } from '../src/conversationArchiveCore.ts';
const row = {
  id: 7, pinned: true, savedAt: 123, title: 'Résumé',
  summary: 'Do not include the optional summary',
  messages: [{ role: 'user', content: 'हिन्दी\nsecond line' }, { role: 'assistant', content: 'A local response.' }],
};

test('export contains exactly the selected title and messages, excluding local metadata', () => {
  assert.equal(prepareConversationExport(row),
    'Résumé\n\nYou:\nहिन्दी\nsecond line\n\nArrow:\nA local response.');
});

test('export revalidates recognized secrets and the current relay credential', () => {
  assert.throws(() => prepareConversationExport(row, (text) => text.includes('second line')), ArchiveError);
  const invalid = { ...row, messages: [{ role: 'user', content: 'api_key: mock-do-not-share' }] };
  assert.throws(() => prepareConversationExport(invalid), ArchiveError);
});
