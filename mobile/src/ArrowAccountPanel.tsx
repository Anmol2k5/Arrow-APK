import React, {useEffect, useMemo, useRef, useState} from 'react';
import {Button, Text, TextInput, View} from 'react-native';
import * as SecureStore from 'expo-secure-store';
import {fetch as expoFetch} from 'expo/fetch';
import {arrowAccountConfig, createArrowAccount} from './arrowAccount';
import {AccountProfileControls} from './AccountProfileControls';
import {authorizeArrowGoogle} from './accountGoogle';

const config = arrowAccountConfig(process.env.EXPO_PUBLIC_ARROW_ACCOUNT_URL,
  process.env.EXPO_PUBLIC_ARROW_ACCOUNT_PUBLISHABLE_KEY);

export function ArrowAccountPanel({color = '#9da7b7'}: {color?: string}) {
  const account = useMemo(() => config ? createArrowAccount(config, SecureStore, expoFetch) : null, []);
  const [email, setEmail] = useState('');
  const [code, setCode] = useState('');
  const [sent, setSent] = useState(false);
  const [profile, setProfile] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState('');
  const google = useRef<AbortController | null>(null);
  const inflight = useRef(false);
  useEffect(() => () => google.current?.abort(), []);
  useEffect(() => {
    if (!account) return;
    let mounted = true;
    setBusy(true);
    account.restore().then(value => { if (mounted) setProfile(value); }, () => {
      if (mounted) setMessage('Could not restore the account. Guest features remain available.');
    }).finally(() => { if (mounted) setBusy(false); });
    return () => { mounted = false; };
  }, [account]);
  const run = async (job: () => Promise<void>) => {
    if (busy || inflight.current) return;
    inflight.current = true;
    setBusy(true);
    setMessage('');
    try { await job(); } catch (error) { setMessage(error instanceof Error ? error.message : 'Account request failed.'); }
    finally { inflight.current = false; setBusy(false); }
  };
  if (!account) return <Text style={{color}}>Arrow account service is not configured. You can continue as a guest.</Text>;
  return <View>
    <Text style={{color}}>Arrow account is optional. Signing in does not sync local data or connect an AI provider.</Text>
    {profile ? <>
      <Text style={{color}}>Signed in as {profile}</Text>
      <AccountProfileControls key={profile} account={account} email={profile} color={color} disabled={busy} onDeleted={cleared=>{
        setProfile(null);setEmail('');setSent(false);setCode('');
        setMessage(cleared?'Arrow cloud account deleted. Local content was kept.':'Arrow cloud account deleted. Clear app storage to remove the stale local sign-in token.');
      }}/>
      <Button title="Sign out" disabled={busy} onPress={() => void run(async () => {
        const revoked = await account.signOut();
        setProfile(null);
        setEmail('');
        setCode('');
        setSent(false);
        if (!revoked) setMessage('Signed out locally. Server sign-out could not be verified.');
      })} />
    </> : <>
      {process.env.EXPO_PUBLIC_ARROW_GOOGLE_SIGN_IN === '1' && config && <Button
        title="Continue with Google" disabled={busy} onPress={() => void run(async () => {
          const pending = new AbortController();
          google.current = pending;
          try {
            const email = await authorizeArrowGoogle(config.origin, () => !pending.signal.aborted,
              (authCode, verifier) => account.exchangeOAuthCode(authCode, verifier, pending.signal));
            if (email && !pending.signal.aborted) { setProfile(email); setCode(''); setSent(false); }
          } finally {
            if (google.current === pending) google.current = null;
          }
        })} />}
      <TextInput value={email} onChangeText={value => {setEmail(value); setSent(false); setCode('');}}
        editable={!busy} accessibilityLabel="Account email" style={{color}} autoCapitalize="none" keyboardType="email-address" maxLength={254} />
      <Button title={sent ? 'Resend email code' : 'Email me a sign-in code'} disabled={busy} onPress={() => void run(async () => {
        setSent(false);
        setCode('');
        await account.sendCode(email);
        setSent(true);
        setMessage('Check your email for an Arrow sign-in code.');
      })} />
      {sent && <>
        <TextInput accessibilityLabel="Email sign-in code" style={{color}} value={code} onChangeText={setCode}
          editable={!busy} keyboardType="number-pad" secureTextEntry maxLength={10} />
        <Button title="Verify email code" disabled={busy} onPress={() => void run(async () => {
          try { setProfile(await account.verifyCode(code)); }
          finally { setCode(''); }
        })} />
      </>}
    </>}
    {!!message && <Text style={{color}} accessibilityLiveRegion="polite">{message}</Text>}
  </View>;
}
