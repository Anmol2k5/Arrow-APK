import assert from 'node:assert/strict';
import test from 'node:test';
import { nanoDelta, nanoPrompt, parseNanoStatus } from '../src/nanoLocalTextCore.ts';

test('only explicit availability can enable on-device generation', () => {
  assert.equal(parseNanoStatus('available'), 'available');
  for (const v of [true, 1, null, {}, 'available ', 'https://relay.test']) assert.equal(parseNanoStatus(v), 'unavailable');
  assert.equal(parseNanoStatus('downloadable'), 'downloadable');
  assert.equal(parseNanoStatus('not_bundled'), 'not_bundled');
});
test('bounded standalone input stays text-only and accepts Hindi intact', () => {
  assert.equal(nanoPrompt('  नमस्ते 🏹\nक्या हाल है?  '), 'नमस्ते 🏹\nक्या हाल है?');
  for (const v of [' ', 'a\u0000z', '\uD800', 'a'.repeat(901)]) assert.equal(nanoPrompt(v), null);
});
test('stopped, replaced, malformed and oversized local events are rejected', () => {
  assert.equal(nanoDelta('nano-2', 'Hi', { id: 'nano-2', text: ' again' }), 'Hi again');
  assert.equal(nanoDelta(null, '', { id: 'nano-2', text: 'old' }), null);
  assert.equal(nanoDelta('nano-2', '', { id: 'nano-1', text: 'old' }), null);
  assert.equal(nanoDelta('nano-2', '', { id: 'nano-2', text: 3 }), null);
  assert.equal(nanoDelta('nano-2', 'x'.repeat(4_000), { id: 'nano-2', text: 'y' }), null);
});
