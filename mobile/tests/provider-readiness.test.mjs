import assert from 'node:assert/strict';
import test from 'node:test';
import { integratedCapabilities, providerReadiness } from '../src/providerReadiness.ts';

test('local and direct model features are never advertised as streaming or realtime', () => {
  assert.deepEqual(integratedCapabilities('nano'), ['text', 'local']);
  assert.deepEqual(integratedCapabilities('direct'), ['text']);
  assert.deepEqual(integratedCapabilities('relay'), ['text', 'streaming']);
});

test('configuration and model listings are not inference verification', () => {
  assert.equal(providerReadiness('direct', {route:'direct',kind:'catalog-listed'}), 'not-verified');
  assert.equal(providerReadiness('relay', {route:'relay',kind:'configuration-saved'}), 'not-verified');
  assert.equal(providerReadiness('relay', {route:'direct',kind:'completed-reply'}), 'not-verified');
  assert.equal(providerReadiness('relay', {route:'relay',kind:'completed-reply'}), 'reply-verified');
  assert.equal(providerReadiness('chatgpt-plan', {route:'chatgpt-plan',kind:'completed-reply'}), 'reply-verified');
  assert.deepEqual(integratedCapabilities('__proto__'), []);
});
