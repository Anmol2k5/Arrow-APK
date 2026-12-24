import test from 'node:test';
import assert from 'node:assert/strict';
import { GOOGLE_ACCOUNT_REDIRECT as base, googleAuthorizationCode as code, googleAuthorizationUrl as url }
  from '../src/accountGoogleCore.ts';
const auth = '5c6cd592-40ff-44ae-828c-9d599387d905';
test('Google handoff uses only the configured HTTPS Supabase project with S256 and an exact return URI', () => {
  const result = new URL(url('https://sample.supabase.co', 'Y'.repeat(43)));
  assert.equal(result.origin, 'https://sample.supabase.co');
  assert.equal(result.pathname, '/auth/v1/authorize');
  assert.equal(result.searchParams.get('provider'), 'google');
  assert.equal(result.searchParams.get('code_challenge_method'), 'S256');
  assert.equal(result.searchParams.get('redirect_to'), base);
  assert.equal(result.searchParams.has('code_verifier'), false);
  for (const bad of ['http://sample.supabase.co','https://sample.supabase.co.evil.invalid','https://x@sample.supabase.co'])
    assert.throws(() => url(bad, 'Y'.repeat(43)));
});
test('the return accepts only one authorization code and rejects account tokens or lookalike paths', () => {
  assert.equal(code(base + '?code=' + auth), auth);
  for (const bad of [
    base + '/more?code=' + auth, base + '?code=' + auth + '&code=' + auth,
    base + '?code=' + auth + '#access_token=token', base + '?access_token=token',
    base + '?code=' + auth + '&error=denied', 'arrow://account.evil/callback?code=' + auth,
  ]) assert.equal(code(bad), null);
});
