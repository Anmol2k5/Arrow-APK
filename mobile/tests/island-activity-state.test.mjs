import test from 'node:test';
import assert from 'node:assert/strict';
import { createIslandActivityStore } from '../src/islandActivityState.ts';

test('meter updates cannot reorder Island owners or eclipse the current Stop', () => {
  const store = createIslandActivityStore();
  const microphone = {};
  const newer = {};
  const stop = () => {};
  store.set(microphone, { phase: 'listening', stop });
  store.set(newer, { phase: 'waiting', stop });
  store.setLevel(microphone, 2);
  assert.equal(store.snapshot().phase, 'waiting');
  store.remove(newer);
  assert.equal(store.snapshot().level, 1);
});

test('invalid meter values are discarded and equivalent samples do not notify', () => {
  const store = createIslandActivityStore();
  const owner = {};
  store.set(owner, { phase: 'listening' });
  let changes = 0;
  store.subscribe(() => changes++);
  store.setLevel(owner, -1);
  store.setLevel(owner, 0);
  store.setLevel(owner, Infinity);
  store.setLevel(owner, NaN);
  assert.equal(changes, 2);
  assert.equal(store.snapshot().level, undefined);
});

test('emergency Stop reaches every active owner and a stale Dismiss cannot hide a new owner', () => {
  const store = createIslandActivityStore();
  const calls = [];
  const done = { phase: 'done' };
  store.set({}, done);
  store.set({}, { phase: 'waiting', stop: () => { calls.push(1); throw Error('fixture'); } });
  store.set({}, { phase: 'listening', stop: () => calls.push(2) });
  store.dismiss(done);
  assert.equal(store.snapshot().phase, 'listening');
  store.stopAll();
  assert.deepEqual(calls, [1, 2]);
});
