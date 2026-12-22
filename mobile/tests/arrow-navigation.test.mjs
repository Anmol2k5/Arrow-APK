import assert from 'node:assert/strict';
import test from 'node:test';
import { initialNavigation, nextNavigation, phoneInteractionActive, phoneTabs } from '../src/arrowNavigation.ts';

test('four tabs and secondary screens have i/o ownership only while visible and the assistant is closed', () => {
  assert.deepEqual(phoneTabs, ['home', 'api', 'skills', 'settings']);
  const screens = [...phoneTabs, 'chat', 'activity'];
  for (const tab of screens) {
    const state = nextNavigation(initialNavigation, { type: 'tab', tab });
    for (const candidate of screens) assert.equal(phoneInteractionActive(state, candidate), candidate === tab);
    assert.equal(phoneInteractionActive(nextNavigation(state, { type: 'toggle-quick' }), tab), false);
  }
});

test('PC scope and pairing links close compact phone tools and pause phone activity', () => {
  const chat = { scope: 'phone', tab: 'chat', quick: true };
  for (const action of [{ type: 'pairing-link' }, { type: 'scope', scope: 'pc' }]) {
    const pc = nextNavigation(chat, action);
    assert.deepEqual(pc, { scope: 'pc', tab: 'chat', quick: false });
    assert.equal(phoneInteractionActive(pc, 'chat'), false);
    assert.strictEqual(nextNavigation(pc, { type: 'toggle-quick' }), pc);
    assert.deepEqual(nextNavigation(pc, { type: 'back' }), { scope: 'phone', tab: 'chat', quick: false });
  }
});

test('back dismisses compact tools before navigation and does not consume Android back at Home', () => {
  const skill = nextNavigation(initialNavigation, { type: 'tab', tab: 'skills' });
  const quick = nextNavigation(skill, { type: 'toggle-quick' });
  assert.deepEqual(nextNavigation(quick, { type: 'back' }), skill);
  assert.strictEqual(nextNavigation(skill, { type: 'back' }), initialNavigation);
  assert.strictEqual(nextNavigation(initialNavigation, { type: 'back' }), initialNavigation);
});
