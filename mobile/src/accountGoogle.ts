import * as Crypto from 'expo-crypto';
import * as WebBrowser from 'expo-web-browser';
import { GOOGLE_ACCOUNT_REDIRECT, googleAuthorizationCode, googleAuthorizationUrl } from './accountGoogleCore';

export async function authorizeArrowGoogle(
  origin: string,
  isCurrent: () => boolean,
  exchange: (code: string, verifier: string) => Promise<string>,
): Promise<string | null> {
  // Use the Expo CSPRNG and SHA-256 for standard OAuth PKCE; the verifier is
  // scoped to this browser session and is never included in a redirect URL.
  const verifier = Array.from(await Crypto.getRandomBytesAsync(32), byte => byte.toString(16).padStart(2, '0')).join('');
  const digest = await Crypto.digestStringAsync(Crypto.CryptoDigestAlgorithm.SHA256, verifier, {
    encoding: Crypto.CryptoEncoding.BASE64,
  });
  const challenge = digest.replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
  if (!isCurrent()) return null;
  const result = await WebBrowser.openAuthSessionAsync(googleAuthorizationUrl(origin, challenge), GOOGLE_ACCOUNT_REDIRECT);
  if (result.type !== 'success' || !isCurrent()) return null;
  const code = googleAuthorizationCode(result.url);
  if (!code) throw Error('Google did not return a valid sign-in code. Try again.');
  return exchange(code, verifier);
}
