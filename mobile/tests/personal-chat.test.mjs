import test from 'node:test';
import assert from 'node:assert/strict';
import { personalChat } from '../src/personalChat.ts';

const key = 'sk-' + 'x'.repeat(22);
const messages = [{ role: 'user', content: 'Hello' }];
const signal = new AbortController().signal;

test('direct chat uses only the fixed OpenAI endpoint and keeps the key out of the body', async t => {
  t.mock.method(globalThis, 'fetch', async (url, request) => {
    assert.equal(url, 'https://api.openai.com/v1/chat/completions');
    assert.equal(request.headers.Authorization, 'Bearer ' + key);
    assert.equal(request.signal, signal);
    assert.equal(request.redirect, 'error');
    assert.equal(request.body.includes(key), false);
    assert.deepEqual(JSON.parse(request.body).messages, messages);
    return Response.json({ choices: [{ message: { content: 'Hi' } }] });
  });
  assert.equal(await personalChat(key, messages, signal), 'Hi');
});

test('rejects pasted keys before sending and never shows a reflected key', async t => {
  const send = t.mock.method(globalThis, 'fetch', async () =>
    Response.json({ choices: [{ message: { content: key } }] }));
  await assert.rejects(personalChat(key, [{ role: 'user', content: key }], signal));
  assert.equal(send.mock.callCount(), 0);
  await assert.rejects(personalChat(key, messages, signal), /Invalid reply/);
});
