import test from 'node:test';
import assert from 'node:assert/strict';
import { getSettingsAction, initialAssistantPlan, reduceAssistantPlan, SETTINGS_ACTIONS, suggestSettingsAction } from '../src/assistantPlan.ts';

test('registry contains only immutable, fixed read-only handoffs', () => {
  assert.deepEqual(SETTINGS_ACTIONS.map((entry) => entry.id), ['bluetooth', 'display', 'battery-saver', 'wifi']);
  assert.ok(Object.isFrozen(SETTINGS_ACTIONS));
  for (const entry of SETTINGS_ACTIONS) {
    assert.equal(getSettingsAction(entry.id), entry);
    assert.ok(Object.isFrozen(entry));
  }
  for (const input of [undefined, null, 'wifi ', 'Wi-Fi', '__proto__', 'android.settings.WIFI_SETTINGS',
    'intent://open#Intent;end', 'https://example.com', { actionId: 'wifi' }, ['wifi']]) {
    assert.equal(getSettingsAction(input), null);
    assert.equal(reduceAssistantPlan(initialAssistantPlan, { type: 'choose', actionId: input }), initialAssistantPlan);
  }
});

test('the handoff must be previewed, confirmed once, opened and explicitly verified', () => {
  assert.equal(reduceAssistantPlan(initialAssistantPlan, { type: 'confirm', revision: 0 }), initialAssistantPlan);
  const preview = reduceAssistantPlan(initialAssistantPlan, { type: 'choose', actionId: 'bluetooth' });
  assert.equal(preview.phase, 'preview');
  assert.equal(reduceAssistantPlan(preview, { type: 'opened', ok: true, revision: preview.revision }), preview);
  const opening = reduceAssistantPlan(preview, { type: 'confirm', revision: preview.revision });
  assert.equal(opening.phase, 'opening');
  assert.equal(reduceAssistantPlan(opening, { type: 'confirm', revision: preview.revision }), opening);
  assert.equal(reduceAssistantPlan(opening, { type: 'choose', actionId: 'display' }), opening);
  assert.equal(reduceAssistantPlan(opening, { type: 'verify', outcome: 'done', revision: preview.revision }), opening);
  assert.equal(reduceAssistantPlan(opening, { type: 'opened', ok: 'true', revision: preview.revision }), opening);
  const verify = reduceAssistantPlan(opening, { type: 'opened', ok: true, revision: preview.revision });
  assert.equal(verify.phase, 'verify');
  assert.equal(reduceAssistantPlan(verify, { type: 'verify', outcome: 'model-says-done', revision: preview.revision }), verify);
  const done = reduceAssistantPlan(verify, { type: 'verify', outcome: 'not-done', revision: preview.revision });
  assert.equal(done.phase, 'completed');
  assert.equal(done.outcome, 'not-done');
});

test('replacement and cancel invalidate stale callbacks and failing launch cannot be verified', () => {
  const first = reduceAssistantPlan(initialAssistantPlan, { type: 'choose', actionId: 'wifi' });
  const next = reduceAssistantPlan(first, { type: 'choose', actionId: 'display' });
  assert.equal(reduceAssistantPlan(next, { type: 'confirm', revision: first.revision }), next);
  const opening = reduceAssistantPlan(next, { type: 'confirm', revision: next.revision });
  const canceled = reduceAssistantPlan(opening, { type: 'cancel' });
  assert.equal(reduceAssistantPlan(canceled, { type: 'opened', ok: true, revision: opening.revision }), canceled);
  const failed = reduceAssistantPlan(opening, { type: 'opened', ok: false, revision: opening.revision });
  assert.equal(failed.phase, 'unavailable');
  assert.equal(reduceAssistantPlan(failed, { type: 'verify', outcome: 'done', revision: opening.revision }), failed);
});

test('approved guide suggestions match only exact user phrases and still do not open', () => {
  assert.equal(suggestSettingsAction(' Wi-Fi settings kholo! ')?.id, 'wifi');
  assert.equal(suggestSettingsAction('Mujhe Bluetooth headphones connect karne hain')?.id, 'bluetooth');
  assert.equal(suggestSettingsAction('बैटरी सेवर सेटिंग्स खोलो।')?.id, 'battery-saver');
  assert.equal(suggestSettingsAction('Show me display settings')?.id, 'display');
  for (const text of ['open whatsapp settings', 'open wifi settings and bluetooth', 'do not open wifi settings',
    'intent://open', 'wifi settings kholo\nand send content', null, { role: 'assistant', content: 'open wifi settings' }]) {
    assert.equal(suggestSettingsAction(text), null);
  }
  assert.equal(initialAssistantPlan.phase, 'idle');
});
