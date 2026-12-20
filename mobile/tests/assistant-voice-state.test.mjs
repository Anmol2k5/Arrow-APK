import { test } from 'node:test';
import assert from 'node:assert/strict';
import { SPEECH_RATES, heldRelease, voiceChoices, voiceProgress } from '../src/assistantVoiceState.ts';

test('offline voice preferences expose only supported rates and bounded, distinct installed voice names', () => {
  assert.deepEqual(SPEECH_RATES, [0.85, 1, 1.2]);
  assert.deepEqual(voiceChoices(['one', 'one', '', 20, 'bad\u0000name', 'x'.repeat(161), 'two']), ['one', 'two']);
  assert.equal(voiceChoices(Array.from({length: 25}, (_, i) => 'voice-' + i)).length, 12);
  assert.deepEqual(voiceChoices({ voices: ['one'] }), []);
});

test('native voice progress never crosses a canceled, stale, or unrelated operation', () => {
  const dictate = { kind: 'dictate', id: 3 };
  const event = { id: 3, phase: 'listening', preview: '  Sample text  ' };
  assert.deepEqual(voiceProgress(dictate, 'starting', event), { phase: 'listening', preview: 'Sample text' });
  assert.equal(voiceProgress(null, 'starting', event), null);
  assert.equal(voiceProgress(dictate, 'idle', event), null);
  assert.equal(voiceProgress({ kind: 'dictate', id: 4 }, 'starting', event), null);
  assert.equal(voiceProgress({ kind: 'list', id: 3 }, 'starting', event), null);
  assert.equal(voiceProgress({ kind: 'speak', id: 3 }, 'starting', event), null);
});

test('finishing dictation cannot resume listening via an old queued partial', () => {
  const req = { kind: 'dictate', id: 2 };
  assert.deepEqual(voiceProgress(req, 'listening', { id: 2, phase: 'processing' }), { phase: 'processing' });
  assert.equal(voiceProgress(req, 'processing', { id: 2, phase: 'listening', preview: 'late' }), null);
  const long = 'a'.repeat(499) + '🙂';
  assert.deepEqual(voiceProgress(req, 'listening', { id: 2, phase: 'listening', preview: long }),
    { phase: 'listening', preview: 'a'.repeat(499) });
  assert.deepEqual(voiceProgress({ kind: 'speak', id: 2 }, 'starting', { id: 2, phase: 'speaking', preview: 'unused' }),
    { phase: 'speaking' });
});

test('the local sound meter accepts only finite listener levels in range', () => {
  const req = { kind: 'dictate', id: 7 };
  const event = { id: 7, phase: 'listening' };
  assert.deepEqual(voiceProgress(req, 'listening', { ...event, level: 0.5 }), { phase: 'listening', level: 0.5 });
  for (const level of [Infinity, NaN, -0.1, 1.1, '0.5']) {
    assert.deepEqual(voiceProgress(req, 'listening', { ...event, level }), { phase: 'listening' });
  }
  assert.equal(voiceProgress(req, 'processing', { ...event, level: 0.8 }), null);
});


test('hold release cancels before readiness, finishes active listening and ignores stale UI callbacks', () => {
  const req = { kind: 'dictate', id: 26 };
  assert.equal(heldRelease(req, req, 'starting'), 'cancel');
  assert.equal(heldRelease(req, req, 'listening'), 'finish');
  assert.equal(heldRelease(req, req, 'processing'), 'ignore');
  assert.equal(heldRelease(req, { ...req }, 'listening'), 'ignore');
  assert.equal(heldRelease(req, null, 'starting'), 'ignore');
});
