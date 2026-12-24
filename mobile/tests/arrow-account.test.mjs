import {test} from 'node:test';
import assert from 'node:assert/strict';
import {arrowAccountConfig, createArrowAccount} from '../src/arrowAccount.ts';

const cfg = arrowAccountConfig('https://arrowdemo.supabase.co', 'sb_publishable_abcdefghijklmnopqrstuvwxyz');
const session = {access_token:'access-test', refresh_token:'refresh-test', user:{email:'test@example.com'}};
const sessionResponse = () => Response.json(session);
function fixture(transport) {
  const keys = new Map();
  const store = {getItemAsync:async k=>keys.get(k), setItemAsync:async (k,v)=>keys.set(k,v), deleteItemAsync:async k=>keys.delete(k)};
  const calls = [];
  const send = async (url,init) => {
    const path = new URL(url).pathname;
    assert.equal(new URL(url).origin, cfg.origin);
    assert.equal(init.redirect, 'error');
    assert.equal(init.credentials, 'omit');
    calls.push({path,body:JSON.parse(init.body),headers:init.headers});
    return transport(path,calls.at(-1));
  };
  return {keys,calls,create:()=>createArrowAccount(cfg,store,send)};
}
test('only a hosted HTTPS project origin and public publishable key configure auth', () => {
  assert.ok(cfg);
  assert.equal(arrowAccountConfig('https://arrowdemo.supabase.co.evil.test', cfg.publishableKey), null);
  assert.equal(arrowAccountConfig(cfg.origin, 'sb_secret_abcdefghijklmnopqrstuvwxyz'), null);
});
test('guest is offline; email challenge, restore and sign-out keep only refresh token', async () => {
  const f = fixture((path) => path.endsWith('/verify') || path.endsWith('/token') ? sessionResponse() : new Response(null,{status:204}));
  const client = f.create();
  assert.equal(await client.restore(),null);
  assert.deepEqual(f.calls,[]);
  await assert.rejects(client.verifyCode('123456'));
  await client.sendCode('test@example.com');
  assert.equal(await client.verifyCode('123456'),'test@example.com');
  assert.deepEqual([...f.keys.values()],['refresh-test']);
  const reopened = f.create();
  assert.equal(await reopened.restore(),'test@example.com');
  assert.equal(await reopened.signOut(),true);
  assert.deepEqual([...f.keys.values()],[]);
  assert.deepEqual(f.calls.map(c=>c.path),['/auth/v1/otp','/auth/v1/verify','/auth/v1/token','/auth/v1/logout']);
});
test('malformed verify response never creates a session', async () => {
  const f = fixture(path => path.endsWith('/verify') ? Response.json({refresh_token:'refresh-test'}) : new Response(null,{status:204}));
  const client=f.create();
  await client.sendCode('test@example.com');
  await assert.rejects(client.verifyCode('123456'));
  assert.equal(f.keys.size,0);
});
test('OAuth exchange uses project-bound PKCE and rejects a cancelled attempt', async () => {
  const f = fixture(() => sessionResponse());
  const client=f.create();
  const code='00000000-0000-0000-0000-000000000000', verifier='x'.repeat(43);
  await assert.rejects(client.exchangeOAuthCode(code,verifier,AbortSignal.abort()));
  assert.equal(f.calls.length,0);
  assert.equal(await client.exchangeOAuthCode(code,verifier),'test@example.com');
  assert.deepEqual(f.calls[0].body,{auth_code:code,code_verifier:verifier});
});
