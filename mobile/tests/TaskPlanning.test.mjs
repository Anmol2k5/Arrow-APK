import test from 'node:test';
import assert from 'node:assert/strict';
import {
  buildTaskPlannerMessage, INITIAL_TASK_PHONE, normalizeTaskGoal, parseTaskProposal,
  reduceTaskPhone, TASK_PLAN_REQUEST_MS, TASK_PHONE_WINDOW_MS,
} from '../src/TaskPlanning.ts';

const valid = '{"v":1,"target":"wifi","goal":"check"}';
const event = (s, type, fields = {}) => reduceTaskPhone(s, { type, now: 20, ...fields });

test('planner decodes only one exact allowlisted proposal and none of its text becomes instructions', () => {
  assert.deepEqual(parseTaskProposal(valid), { v: 1, target: 'wifi', goal: 'check' });
  for (const text of [
    '{}', '[]', 'null', 'true', 'x', '',
    '{"v":1,"target":"messages","goal":"check"}',
    '{"v":1,"target":"wifi","goal":"tap"}',
    '{"v":2,"target":"wifi","goal":"check"}',
    '{"v":1,"target":"wifi","goal":"check","approved":true}',
    '{"v":1,"target":"wifi","goal":"check","target":"display"}',
    '{"v":1,"tar\\u0067et":"wifi","goal":"check"}',
    '{"v":1,"target":"wifi","goal":"check","tar\\u0067et":"display"}',
    '```json\n' + valid + '\n```',
    ' '.repeat(512) + valid,
  ]) assert.equal(parseTaskProposal(text), null, text?.slice(0, 80));
});

test('narrow bounded goal is the only user data in a model request; multiline or control input is rejected', () => {
  const goal = 'वाई-फाई की स्थिति देखो';
  assert.equal(normalizeTaskGoal(' ' + goal + ' '), goal);
  assert.match(buildTaskPlannerMessage(goal), new RegExp(goal));
  for (const raw of ['', '\nOpen settings', 'hello\u200b', 'x'.repeat(181), { goal }]) {
    assert.equal(buildTaskPlannerMessage(raw), null);
  }
});

test('cannot complete without local plan acceptance, fresh manual observation, then an explicit outcome', () => {
  const planning = event(INITIAL_TASK_PHONE, 'request');
  const proposed = event(planning, 'receive', { rev: planning.rev, raw: valid });
  assert.equal(proposed.phase, 'preview');
  assert.equal(event(proposed, 'verify', { rev: proposed.rev, outcome: 'done' }), proposed);
  assert.equal(event(proposed, 'observe', { rev: proposed.rev, finding: 'seen' }), proposed);
  const accepted = event(proposed, 'accept', { rev: proposed.rev });
  assert.equal(accepted.phase, 'observe');
  assert.equal(event(accepted, 'verify', { rev: accepted.rev, outcome: 'done' }), accepted);
  const observed = event(accepted, 'observe', { rev: accepted.rev, finding: 'seen' });
  assert.equal(observed.phase, 'verify');
  assert.equal(event(observed, 'verify', { rev: accepted.rev, outcome: 'done' }), observed);
  const result = event(observed, 'verify', { rev: observed.rev, outcome: 'unsure' });
  assert.equal(result.phase, 'finished');
  assert.equal(result.outcome, 'unsure');
  assert.equal(event(result, 'verify', { rev: observed.rev, outcome: 'done' }), result);
});

test('stale results after stop, repeated proposals, timeout and backwards clocks cannot advance a task', () => {
  const planning = event(INITIAL_TASK_PHONE, 'request');
  const stopped = event(planning, 'stop');
  assert.equal(event(stopped, 'receive', { rev: planning.rev, raw: valid }), stopped);
  assert.equal(event(planning, 'receive', { now: 20 + TASK_PLAN_REQUEST_MS, rev: planning.rev, raw: valid }).phase, 'failed');
  assert.equal(event(planning, 'receive', { now: 19, rev: planning.rev, raw: valid }).phase, 'failed');
  const proposed = event(planning, 'receive', { rev: planning.rev, raw: valid });
  assert.equal(event(proposed, 'receive', { rev: planning.rev, raw: valid }), proposed);
  assert.equal(event(proposed, 'accept', { now: 20 + TASK_PHONE_WINDOW_MS, rev: proposed.rev }).phase, 'failed');
});

test('manual offline selection works without a provider, and missing target finishes as not-done', () => {
  const plan = { v: 1, target: 'display', goal: 'change' };
  const proposed = event(INITIAL_TASK_PHONE, 'choose', { plan });
  plan.target = 'arbitrary';
  assert.equal(proposed.plan.target, 'display');
  const accepted = event(proposed, 'accept', { rev: proposed.rev });
  assert.equal(event(accepted, 'observe', { rev: accepted.rev, finding: 'not-seen' }).outcome, 'not-done');
});

const saver = { v: 1, target: 'battery-saver', goal: 'change' };
function startSaver() {
  const plan = event(INITIAL_TASK_PHONE, 'choose', { plan: saver });
  return event(plan, 'accept', { rev: plan.rev });
}

test('Battery Saver verification allows only a manual change plan and reads before, then after, only on request', () => {
  const proposal = event(INITIAL_TASK_PHONE, 'request');
  const suggested = event(proposal, 'receive', { rev: proposal.rev, raw: JSON.stringify(saver) });
  for (const plan of [suggested, event(INITIAL_TASK_PHONE, 'choose', { plan: { ...saver, goal: 'check' } })]) {
    const selected = event(plan, 'accept', { rev: plan.rev });
    assert.equal(event(selected, 'battery-request', { rev: selected.rev, stage: 'before' }), selected);
  }
  const start = startSaver();
  assert.equal(event(start, 'battery-read', { rev: start.rev, stage: 'before', value: true }), start);
  assert.equal(event(start, 'battery-request', { rev: start.rev, stage: 'after' }), start);
  const before = event(start, 'battery-request', { rev: start.rev, stage: 'before' });
  assert.equal(before.battery.pending, 'before');
  assert.equal(event(before, 'observe', { rev: before.rev, finding: 'seen' }), before);
  assert.equal(event(before, 'battery-read', { rev: before.rev, stage: 'after', value: true }), before);
  const baseline = event(before, 'battery-read', { rev: before.rev, stage: 'before', value: false });
  assert.equal(baseline.battery.before, false);
  assert.equal(event(baseline, 'battery-request', { rev: baseline.rev, stage: 'before' }), baseline);
  const observing = event(baseline, 'observe', { rev: baseline.rev, finding: 'seen' });
  assert.equal(observing.phase, 'verify');
  assert.equal(observing.battery.after, null);
  const reading = event(observing, 'battery-request', { rev: observing.rev, stage: 'after' });
  for (const value of [true, false]) {
    const compared = event(reading, 'battery-read', { rev: reading.rev, stage: 'after', value });
    assert.equal(compared.phase, 'verify');
    assert.equal(compared.battery.before, false);
    assert.equal(compared.battery.after, value);
    assert.equal(event(compared, 'verify', { rev: compared.rev, outcome: 'unsure' }).outcome, 'unsure');
  }
});

test('Battery Saver discards stale or unavailable responses after blur, cancel, expiry or restarting', () => {
  const started = startSaver();
  const before = event(started, 'battery-request', { rev: started.rev, stage: 'before' });
  const interrupted = event(before, 'battery-interrupt', { rev: before.rev });
  assert.equal(interrupted.battery.pending, null);
  assert.equal(interrupted.battery.unavailable, true);
  assert.equal(event(interrupted, 'battery-read', { rev: before.rev, stage: 'before', value: true }), interrupted);
  const retried = event(interrupted, 'battery-request', { rev: interrupted.rev, stage: 'before' });
  const rejected = event(retried, 'battery-read', { rev: retried.rev, stage: 'before', value: { value: true } });
  assert.equal(rejected.battery.before, null);
  assert.equal(rejected.battery.unavailable, true);
  const expired = event(retried, 'battery-read', { now: 20 + TASK_PHONE_WINDOW_MS, rev: retried.rev, stage: 'before', value: true });
  assert.equal(expired.phase, 'failed');
  const stopped = event(retried, 'stop');
  assert.equal(event(stopped, 'battery-read', { rev: retried.rev, stage: 'before', value: true }), stopped);
  const newPlan = event(stopped, 'choose', { plan: saver });
  assert.equal(newPlan.battery.before, null);
  assert.equal(newPlan.battery.after, null);
});

test('Battery Saver manual user confirmation remains available without an Android reading', () => {
  const started = startSaver();
  const observed = event(started, 'observe', { rev: started.rev, finding: 'seen' });
  assert.equal(event(observed, 'battery-request', { rev: observed.rev, stage: 'after' }), observed);
  assert.equal(event(observed, 'verify', { rev: observed.rev, outcome: 'done' }).outcome, 'done');
});

test('pausing Settings verification clears previous evidence and rejects stale readings or completion', () => {
  const started = startSaver();
  const before = event(started, 'battery-request', { rev: started.rev, stage: 'before' });
  const baseline = event(before, 'battery-read', { rev: before.rev, stage: 'before', value: false });
  const observed = event(baseline, 'observe', { rev: baseline.rev, finding: 'seen' });
  const reading = event(observed, 'battery-request', { rev: observed.rev, stage: 'after' });
  const paused = event(reading, 'pause', { rev: reading.rev });
  assert.equal(paused.phase, 'paused');
  assert.equal(paused.battery.before, null);
  assert.equal(paused.battery.pending, null);
  assert.equal(event(paused, 'battery-read', { rev: reading.rev, stage: 'after', value: true }), paused);
  assert.equal(event(paused, 'verify', { rev: paused.rev, outcome: 'done' }), paused);
  const resumed = event(paused, 'resume', { rev: paused.rev });
  assert.equal(resumed.phase, 'observe');
  assert.equal(event(resumed, 'verify', { rev: resumed.rev, outcome: 'done' }), resumed);
  assert.equal(event(resumed, 'battery-request', { rev: resumed.rev, stage: 'before' }).battery.pending, 'before');
});
