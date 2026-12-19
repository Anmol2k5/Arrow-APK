import assert from 'node:assert/strict';
import test from 'node:test';
import { checkAssistantRelay } from '../src/assistantTransport.ts';

const base = { endpoint: 'https://example.test', token: 'local-relay-token-only-fixture-12345', provider: 'compatible' };
const ndjson = (events) => new Response(events, { headers: { 'content-type': 'application/x-ndjson' } });

test('connection check sends one fixed prompt and returns no contents', async () => {
  const answer = await checkAssistantRelay({
    ...base, messages: [{ role: 'user', content: 'Must not be sent' }],
    fetchImpl: async (url, req) => {
      assert.equal(url, 'https://example.test/v1/chat');
      assert.deepEqual(JSON.parse(req.body), { provider: 'compatible',
        messages: [{ role: 'user', content: 'Arrow connection check. Reply with OK.' }] });
      return ndjson('{"type":"delta","text":"OK"}\n{"type":"done"}\n');
    },
  });
  assert.equal(answer, undefined);
});
test('connection check requires a verified complete stream', async () => {
  await assert.rejects(checkAssistantRelay({ ...base,
    fetchImpl: async () => ndjson('{"type":"delta","text":"OK"}\n') }), /finish|complete|stream/i);
});
