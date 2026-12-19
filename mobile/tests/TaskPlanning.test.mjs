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
