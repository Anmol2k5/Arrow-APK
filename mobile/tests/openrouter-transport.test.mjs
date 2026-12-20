import test from 'node:test';
import assert from 'node:assert/strict';
import { streamAssistantChat } from '../src/assistantTransport.ts';

test('explicit OpenRouter selection stays on the configured relay and only adds a provider id', async () => {
  const messages = [{ role: 'user', content: 'Hello' }];
  const result = await streamAssistantChat({
    endpoint: 'https://example.test', token: 'test-relay-token-just-a-fixture-123',
    messages, provider: 'openrouter',
    fetchImpl: async (url, init) => {
      assert.equal(url, 'https://example.test/v1/chat');
      assert.equal(init.redirect, 'error');
      assert.deepEqual(JSON.parse(init.body), {messages, provider: 'openrouter'});
      return new Response('{"type":"delta","text":"Hi"}\n{"type":"done"}\n',
        {headers: {'content-type': 'application/x-ndjson; charset=utf-8'}});
    },
  });
  assert.equal(result, 'Hi');
});
