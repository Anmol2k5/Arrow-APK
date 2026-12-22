import { test } from 'node:test';
import assert from 'node:assert/strict';
import { respond } from './response.js';

const release = { body: JSON.stringify({ runtimeVersion: 'abc', id: 'current' }), signature: 'YWJj' };
function check(headers = {}) {
  return respond(new Request('https://example.org/manifest', { headers: {
    'expo-platform': 'android', 'expo-runtime-version': 'abc',
    'expo-channel-name': 'vansh-dev', ...headers,
  } }), release);
}

test('returns exact signed bytes with no manifest caching', async () => {
  const res = check();
  assert.equal(res.status, 200);
  assert.equal(res.headers.get('cache-control'), 'no-store');
  assert.match(res.headers.get('expo-signature'), /sig="YWJj"/);
  assert.equal(await res.text(), release.body);
});

test('no update for another runtime, channel, OS or already installed release', () => {
  for (const headers of [
    { 'expo-runtime-version': 'other' }, { 'expo-channel-name': 'main' },
    { 'expo-platform': 'ios' }, { 'expo-current-update-id': 'current' },
  ]) assert.equal(check(headers).status, 204);
});
