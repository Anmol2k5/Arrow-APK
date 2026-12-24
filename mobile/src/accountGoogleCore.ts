export const GOOGLE_ACCOUNT_REDIRECT = 'arrow://account/callback';
const OAUTH_CODE = /^[A-Za-z0-9._~-]{16,512}$/;

export function googleAuthorizationUrl(origin: string, challenge: string): string {
  if (!/^https:\/\/[a-z0-9]+\.supabase\.co$/.test(origin) || !/^[A-Za-z0-9_-]{43}$/.test(challenge)) {
    throw Error('Google sign-in is not configured.');
  }
  const params = new URLSearchParams();
  params.set('provider', 'google');
  params.set('redirect_to', GOOGLE_ACCOUNT_REDIRECT);
  params.set('code_challenge', challenge);
  params.set('code_challenge_method', 'S256');
  return origin + '/auth/v1/authorize?' + params.toString();
}

export function googleAuthorizationCode(callback: string): string | null {
  if (!callback.startsWith(GOOGLE_ACCOUNT_REDIRECT + '?') || callback.length > 2048 || callback.includes('#')) return null;
  try {
    const params = new URLSearchParams(callback.slice(GOOGLE_ACCOUNT_REDIRECT.length + 1));
    const codes = params.getAll('code');
    if ([...params.keys()].some(name => name !== 'code')) return null;
    return codes.length === 1 && OAUTH_CODE.test(codes[0]) ? codes[0] : null;
  } catch { return null; }
}
