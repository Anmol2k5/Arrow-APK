import test from 'node:test';
import assert from 'node:assert/strict';
import { ASSISTANT_PROVIDER_LABELS, AssistantProviderUnavailableError, streamAssistantChat } from '../src/assistantTransport.ts';

const endpoint = 'https://example.test';
const token = 'test-relay-token-just-a-fixture-123';
const messages = [{ role: 'user', content: 'Hello' }];

test('DeepSeek sends only the explicit provider ID and history to the configured relay', async () => {
  assert.equal(ASSISTANT_PROVIDER_LABELS.deepseek, 'DeepSeek');
  const answer = await streamAssistantChat({
    endpoint, token, messages, provider: 'deepseek',
    fetchImpl: async (url, init) => {
      assert.equal(url, endpoint + '/v1/chat');
      assert.equal(init.redirect, 'error');
      assert.equal(init.headers.Authorization, 'Bearer ' + token);
      assert.deepEqual(JSON.parse(init.body), { messages, provider: 'deepseek' });
      return new Response('{"type":"delta","text":"Hi"}\n{"type":"done"}\n', {headers:{'content-type':'application/x-ndjson'}});
    },
  });
  assert.equal(answer, 'Hi');
});

test('explicit DeepSeek unavailability never calls another provider', async () => {
  let attempts = 0;
  await assert.rejects(streamAssistantChat({
    endpoint, token, messages, provider: 'deepseek',
    fetchImpl: async () => { attempts++; return new Response(null, {status:503}); },
  }), AssistantProviderUnavailableError);
  assert.equal(attempts, 1);
});
