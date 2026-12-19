import test from 'node:test';
import assert from 'node:assert/strict';

import {
  AssistantProviderUnavailableError, assistantChatEndpoint, streamAssistantChat,
} from '../src/assistantTransport.ts';

const token = 'fake-relay-testing-only_token_0123';
const endpoint = 'https://relay.example.com/v1/guide';
const messages = [{ role: 'user', content: 'Hello' }];
const utf8 = new TextEncoder();
const ndjson = (...events) => events.map(event => JSON.stringify(event) + '\n').join('');
const good = ndjson({ type: 'delta', text: 'नमस्ते 👋' }, { type: 'done' });

function response(body = good, init = {}) {
  const bytes = typeof body === 'string' ? utf8.encode(body) : body;
  const stream = new ReadableStream({ start(c) {
    // Split deliberately across Unicode code points, JSON strings, and record boundaries.
    for (const byte of bytes) c.enqueue(Uint8Array.of(byte));
    c.close();
  } });
  return new Response(stream, { headers: { 'content-type': 'application/x-ndjson; charset=utf-8' }, ...init });
}

function call(fetchImpl, options = {}) {
  return streamAssistantChat({ endpoint, token, messages, fetchImpl, ...options });
}

test('derives same-origin strict HTTPS route and rejects ambiguous URLs', () => {
  assert.equal(assistantChatEndpoint(endpoint), 'https://relay.example.com/v1/chat');
  assert.equal(assistantChatEndpoint('https://relay.example.com:6443/'), 'https://relay.example.com:6443/v1/chat');
  for (const bad of ['http://relay.example.com', 'https://user:pass@relay.example.com',
    'https://@relay.example.com/', 'https://relay.example.com/v1/guide?key=token',
    'https://relay.example.com/#hash', 'https://relay.example.com/other',
    'https://relay.example.com\\other']) {
    assert.throws(() => assistantChatEndpoint(bad), /HTTPS/);
  }
});

test('splits bytes and UTF-8 safely, sends only the exact chat contract with redirects off', async () => {
  const deltas = [];
  const answer = await call(async (url, init) => {
    assert.equal(url, 'https://relay.example.com/v1/chat');
    assert.equal(init.method, 'POST');
    assert.equal(init.credentials, 'omit');
    assert.equal(init.redirect, 'error');
    assert.equal(init.headers.Authorization, 'Bearer ' + token);
    assert.equal(init.headers.Accept, 'application/x-ndjson');
    assert.deepEqual(JSON.parse(init.body), { messages });
    return response();
  }, { onDelta: text => deltas.push(text) });
  assert.equal(answer, 'नमस्ते 👋');
  assert.deepEqual(deltas, [answer]);
});

test('rejects invalid auth and request before attempting fetch', async () => {
  let calls = 0;
  const unexpected = async () => { calls++; return response(); };
  await assert.rejects(call(unexpected, { token: 'bad\nsecret' }), /32 to 128/);
  await assert.rejects(call(unexpected, { messages: [{ role: 'assistant', content: 'No' }] }), /Write a message/);
  await assert.rejects(call(unexpected, { messages: [{ role: 'user', content: 'a'.repeat(4001) }] }), /too long/);
  const many = Array.from({ length: 7 }, () => ({ role: 'user', content: 'A'.repeat(4000) }));
  await assert.rejects(call(unexpected, { messages: many }), /conversation is too long/);
  assert.equal(calls, 0);
});

test('sends provider only for an explicit non-default selection', async () => {
  for (const provider of [undefined, 'openai', 'anthropic', 'gemini']) {
    const expect = provider === 'anthropic' || provider === 'gemini' ? { messages, provider } : { messages };
    assert.equal(await call(async (url, init) => {
      assert.equal(url, 'https://relay.example.com/v1/chat');
      assert.equal(init.body, JSON.stringify(expect));
      return response();
    }, { provider }), 'नमस्ते 👋');
  }
  for (const provider of [null, 'OpenAI', 'unknown', 'gemini\n', { name: 'gemini' }]) {
    await assert.rejects(call(async () => { assert.fail('invalid provider must not be sent'); }, { provider }),
      /supported chat provider/);
  }
});

test('an unavailable provider uses a safe fixed 503 message without a fallback request', async () => {
  let calls = 0;
  await assert.rejects(call(async (_url, init) => {
    calls++;
    assert.equal(JSON.parse(init.body).provider, 'anthropic');
    return response('untrusted relay data', { status: 503 });
  }, { provider: 'anthropic' }), error => (
    error instanceof AssistantProviderUnavailableError
      && /No other provider was tried/.test(error.message)
      && !error.message.includes('untrusted relay data')
  ));
  assert.equal(calls, 1);
});

test('rejects missing terminal record, terminal records without newline, malformed UTF-8, and trailing events', async () => {
  await assert.rejects(call(async () => response(ndjson({ type: 'delta', text: 'partial' }))), /stopped before/);
  await assert.rejects(call(async () => response(good.slice(0, -1))), /stopped before/);
  await assert.rejects(call(async () => response(Uint8Array.of(0xc0, 0x80, 10))), /invalid chat stream/);
  await assert.rejects(call(async () => response(good + ndjson({ type: 'delta', text: 'x' }))), /invalid chat stream/);
  await assert.rejects(call(async () => response(ndjson({ type: 'delta', text: 'x', action: 'tap' }, { type: 'done' }))), /invalid chat stream/);
});

test('handles HTTP and streamed errors without leaking server or transport details', async () => {
  await assert.rejects(call(async () => response('provider-secret', { status: 307 })), /redirected/);
  await assert.rejects(call(async () => response('provider-secret', { status: 401 })), /access denied/);
  await assert.rejects(call(async () => response(ndjson({ type: 'error', message: 'provider-secret' }))),
    error => !error.message.includes('provider-secret') && /could not finish/.test(error.message));
  await assert.rejects(call(async () => { throw new Error('leak:' + token); }),
    error => !error.message.includes(token) && /Could not contact/.test(error.message));
});

test('bounds decoded answer and event length', async () => {
  const asChunk = body => new Response(body, { headers: { 'content-type': 'application/x-ndjson' } });
  await assert.rejects(call(async () => asChunk(ndjson({ type: 'delta', text: 'a'.repeat(8001) }, { type: 'done' }))), /invalid chat stream/);
  await assert.rejects(call(async () => asChunk(' '.repeat(100001) + '\n')), /invalid chat stream/);
  const full = '👋'.repeat(8000);
  const escaped = ndjson({ type: 'delta', text: full }, { type: 'done' }).replaceAll('👋', '\\ud83d\\udc4b');
  assert.equal(await call(async () => asChunk(escaped)), full);
});

test('honors timeout before response and abort while a reply is streaming', async () => {
  let signal;
  await assert.rejects(call(async (_url, init) => {
    signal = init.signal;
    return new Promise(() => {});
  }, { timeoutMs: 5 }), /timed out/);
  assert.equal(signal.aborted, true);

  const controller = new AbortController();
  let cancelled = false;
  const stream = new ReadableStream({
    start(c) { c.enqueue(utf8.encode(ndjson({ type: 'delta', text: 'partial' }))); },
    cancel() { cancelled = true; },
  });
  await assert.rejects(call(async () => new Response(stream, {
    headers: { 'content-type': 'application/x-ndjson' },
  }), {
    signal: controller.signal,
    onDelta() { controller.abort(); },
  }), /Chat stopped/);
  assert.equal(cancelled, true);
});

test('emits a delta before the full response arrives', async () => {
  let release;
  const firstDelta = new Promise(resolve => { release = resolve; });
  let output;
  const stream = new ReadableStream({ start(c) { output = c; } });
  const task = call(async () => new Response(stream, {
    headers: { 'content-type': 'application/x-ndjson' },
  }), { onDelta: release });
  output.enqueue(utf8.encode(ndjson({ type: 'delta', text: 'ready' })));
  assert.equal(await firstDelta, 'ready');
  output.enqueue(utf8.encode(ndjson({ type: 'done' })));
  output.close();
  assert.equal(await task, 'ready');
});
