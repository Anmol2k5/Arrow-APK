import test from 'node:test';
import assert from 'node:assert/strict';
import { createPcForegroundLease } from '../src/pcForegroundLease.ts';

test('an old PC response or approval never becomes current after a foreground round trip', () => {
  const lease = createPcForegroundLease(true);
  const first = lease.acquire();
  assert.equal(lease.owns(first), true);
  lease.transition(false);
  assert.equal(lease.acquire(), undefined);
  assert.equal(lease.owns(first), false);
  lease.transition(true);
  const next = lease.acquire();
  assert.notEqual(next, first);
  assert.equal(lease.owns(next), true);
  assert.equal(lease.owns(first), false);
});

test('unknown/background startup cannot authorize callbacks; identical events do not retire a live lease', () => {
  const lease = createPcForegroundLease(false);
  assert.equal(lease.acquire(), undefined);
  lease.transition(true);
  const current = lease.acquire();
  lease.transition(true);
  assert.equal(lease.owns(current), true);
});
