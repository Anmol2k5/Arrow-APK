import assert from 'node:assert/strict';
import test from 'node:test';

import { parsePairingLink, readAskRecord, readAskStream, readDevice, safeOrigin } from '../src/protocol.ts';

const code = 'abcdefghijklmnopqrstuvwx';
const token = 'abcdefghijklmnopqrstuvwxyz12345678900001234';
const origin = 'https://arrow-pc.example';
const link = (address) => `arrow://pair?url=${encodeURIComponent(address)}&code=${code}`;

function stream(text, chunkSize = 1) {
  const bytes = new TextEncoder().encode(text);
  let offset = 0;
  return new ReadableStream({
    pull(controller) {
      if (offset === bytes.length) return controller.close();
      const end = Math.min(offset + chunkSize, bytes.length);
      controller.enqueue(bytes.subarray(offset, end));
      offset = end;
    },
  });
}

test('accepts an HTTPS pairing origin and loopback in development', () => {
  assert.deepEqual(parsePairingLink(link(origin)), { origin, code });
  const loopback = 'http://127.0.0.1:18766';
  assert.deepEqual(parsePairingLink(link(loopback), true), { origin: loopback, code });
  assert.throws(() => parsePairingLink(link(loopback)), /HTTPS/);
});

test('rejects unsafe and ambiguous destinations', () => {
  for (const address of ['http://192.168.1.20', 'http://localhost.example', 'https://pc.example/private', 'https://user:password@pc.example', 'https://pc.example/?b=2']) {
    assert.throws(() => safeOrigin(address, true));
  }
  assert.throws(() => parsePairingLink(link(origin) + '&code=' + code));
  assert.throws(() => parsePairingLink(link(origin).replace('arrow://pair', 'https://pair')));
});

test('rejects a credential saved with an insecure origin', () => {
  const device = { origin, token, name: 'Development PC' };
  assert.deepEqual(readDevice(device), device);
  assert.throws(() => readDevice({ ...device, origin: 'http://10.0.0.2' }, true));
});

test('reassembles UTF-8, a normalized marker and the terminal reply', async () => {
  const events = [
    { type: 'delta', text: 'Tap → ' },
    { type: 'screen', jpeg: '/9j/AA==', point: { x: 0.4, y: 0.7, label: 'Export' } },
    { type: 'delta', text: 'Export' },
    { type: 'done' },
  ];
  const received = [];
  await readAskStream(stream(events.map((event) => JSON.stringify(event)).join('\n')), (event) => received.push(event));
  assert.deepEqual(received, events);
});

test('requires a completion or failure record and strips out-of-bounds marks', async () => {
  await assert.rejects(readAskStream(stream('{"type":"delta","text":"unfinished"}\n', 512), () => {}), /before Arrow finished/);
  const received = [];
  await readAskStream(stream('{"type":"screen","jpeg":"/9j/AA==","point":{"x":2,"y":0}}\n{"type":"error","message":"Screen changed"}\n', 20), (event) => received.push(event));
  assert.equal(received[0].point, undefined);
  assert.deepEqual(received[1], { type: 'error', message: 'Screen changed' });
});

test('accepts an opaque click target only on a valid, labeled screen marker', () => {
  const target = 'iD3_TousQ6OqiQ4N3d';
  const screen = { type: 'screen', jpeg: '/9j/AA==', point: { x: 0.1, y: 0.9, label: 'Export' }, target };
  assert.deepEqual(readAskRecord(JSON.stringify(screen)), screen);
  for (const extra of [
    { target: 'http://example.com' },
    { target: { x: 0.1, y: 0.9 } },
    { point: { x: 0.1, y: 0.9 } },
    { point: { x: 1.1, y: 0.9, label: 'Export' } },
    { point: undefined },
  ]) {
    assert.equal(readAskRecord(JSON.stringify({ ...screen, ...extra })).target, undefined);
  }
});
