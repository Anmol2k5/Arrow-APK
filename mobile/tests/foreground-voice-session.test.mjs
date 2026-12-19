import { test } from 'node:test';
import assert from 'node:assert/strict';
import { newForegroundVoiceSession } from '../src/foregroundVoiceSession.ts';

test('a voice session never plays history, forged tickets, replay or completions from previous sessions', () => {
  const s = newForegroundVoiceSession(1_000);
  assert.equal(s.take({ticket: {id: 1}, text: 'History or partial'}, 1_001), null);
  const ticket = s.arm(1, 1_002);
  assert.equal(s.take({ticket: {id: 1}, text: 'Not issued by the session'}, 1_003), null);
  assert.equal(newForegroundVoiceSession(1_000).take({ticket, text: 'Old ticket'}, 1_004), null);
  assert.equal(s.take({ticket, text: 'Completed reply'}, 1_005), 'Completed reply');
  assert.equal(s.take({ticket, text: 'Replay'}, 1_006), null);
  assert.equal(s.arm(1, 1_007), null);
});

test('on stop or expiration all late completions and arm requests fail closed', () => {
  const s = newForegroundVoiceSession(5);
  const one = s.arm(2, 5);
  const two = s.arm(3, 6);
  assert.equal(s.take({ticket: one, text: 'Superseded'}, 7), null);
  assert.equal(s.take({ticket: two, text: 'Expired'}, s.deadline), null);
  assert.equal(s.arm(4, s.deadline), null);
  assert.equal(s.arm(4, 4), null);
  s.close();
  assert.equal(s.arm(4, 9), null);
  assert.equal(s.take({ticket: two, text: 'Canceled'}, 9), null);
});

test('a blank completed reply is consumed without starting voice', () => {
  const s = newForegroundVoiceSession(0);
  const ticket = s.arm(1, 1);
  assert.equal(s.take({ticket, text: ' '}, 2), null);
  assert.equal(s.take({ticket, text: 'Do not retry'}, 3), null);
});
