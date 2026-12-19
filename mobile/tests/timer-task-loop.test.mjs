import test from 'node:test';
import assert from 'node:assert/strict';
import { INITIAL_TIMER_TASK, reduceTimerTask, TIMER_TASK_MS, TIMER_EVIDENCE_MS, timerMilliseconds } from '../src/TimerTaskLoop.ts';

const revise = (state, type, now) => reduceTimerTask(state, { type, now, revision: state.revision });
const preview = (now = 0) => reduceTimerTask(INITIAL_TIMER_TASK, { type: 'choose', seconds: 10, now });
const started = (now = 0) => revise(preview(now), 'start', now + 1);

test('explicit preview and start precede clock observation and user-requested verification', () => {
  const initial = preview();
  assert.equal(initial.phase, 'preview');
  assert.equal(revise(initial, 'verify', 0), initial);
  const counting = revise(initial, 'start', 100);
  assert.equal(revise(counting, 'verify', 10_099), counting);
  const due = revise(counting, 'tick', 10_100);
  assert.equal(due.phase, 'ready-to-verify');
  assert.equal(due.history.includes('elapsed-verified'), false);
  const complete = revise(due, 'verify', 10_101);
  assert.equal(complete.phase, 'verified');
  assert.equal(complete.seconds, 10);
  assert.equal(complete.history.at(-1), 'elapsed-verified');
});

test('a paused task can only resume from fresh one-use local evidence', () => {
  let active = started();
  const paused = revise(active, 'pause', 2501);
  assert.equal(paused.phase, 'paused');
  assert.equal(timerMilliseconds(paused), 7500);
  assert.equal(revise(paused, 'resume', 3000), paused);
  const sampled = revise(paused, 'inspect', 3001);
  assert.equal(sampled.phase, 'resume-preview');
  const stale = revise(sampled, 'resume', 3001 + TIMER_EVIDENCE_MS);
  assert.equal(stale.phase, 'paused');
  const fresh = revise(stale, 'inspect', 12000);
  assert.equal(reduceTimerTask(fresh, { type: 'resume', revision: sampled.revision, now: 12001 }), fresh);
  active = revise(fresh, 'resume', 12002);
  assert.equal(active.phase, 'counting');
  assert.equal(active.finishAt, 19502);
  assert.equal(revise(active, 'verify', 19501), active);
});

test('foreground loss pauses running tasks and invalidates resume previews; Stop and supersession reject stale clicks', () => {
  const counting = started();
  const paused = revise(counting, 'blur', 50);
  assert.equal(paused.phase, 'paused');
  const sampled = revise(paused, 'inspect', 60);
  const lost = revise(sampled, 'blur', 61);
  assert.equal(lost.phase, 'paused');
  assert.equal(lost.history.at(-1), 'evidence-expired');
  const stopped = revise(lost, 'stop', 65);
  const next = reduceTimerTask(stopped, { type: 'choose', seconds: 30, now: 100 });
  assert.equal(reduceTimerTask(next, { type: 'start', revision: sampled.revision, now: 101 }), next);
});

test('deadline is not extended by retries and history stays bounded', () => {
  let state = started();
  for (let i = 1; i <= 10; i++) {
    state = revise(state, 'pause', i * 10);
    state = revise(state, 'inspect', i * 10 + 1);
    state = revise(state, 'resume', i * 10 + 2);
  }
  assert.equal(state.history.length, 8);
  assert.ok(Object.isFrozen(state.history));
  assert.equal(revise(state, 'tick', TIMER_TASK_MS).phase, 'expired');
  assert.equal(revise(state, 'verify', 1).phase, 'expired');
});

test('only predefined durations can preview and backgrounded preview cannot start', () => {
  for (const seconds of [null, '10', 3, 10000, { seconds: 10 }]) {
    assert.equal(reduceTimerTask(INITIAL_TIMER_TASK, { type: 'choose', now: 1, seconds }), INITIAL_TIMER_TASK);
  }
  const lease = preview();
  const stopped = revise(lease, 'blur', 1);
  assert.equal(stopped.phase, 'stopped');
  assert.equal(reduceTimerTask(stopped, { type: 'start', revision: lease.revision, now: 2 }), stopped);
});
