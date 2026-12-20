import { useEffect, useRef, useState } from 'react';
import { Alert, AppState, Pressable, StyleSheet, Text, View } from 'react-native';
import { ASSISTANT_PROVIDER_LABELS, AssistantProviderUnavailableError, checkAssistantRelay, type AssistantProvider } from './assistantTransport';

type Relay = Readonly<{ endpoint: string; token: string; provider: AssistantProvider }>;
export function RelayConnectionTest({ active, relay }: { active: boolean; relay: Relay }) {
  const [status, setStatus] = useState('');
  const [running, setRunning] = useState(false);
  const pending = useRef<AbortController | null>(null);
  const state = useRef({ active, relay });
  state.current = { active, relay };

  function cancel(message?: string) {
    pending.current?.abort();
    pending.current = null;
    setRunning(false);
    setStatus(message ?? '');
  }
  useEffect(() => {
    cancel();
    const listener = AppState.addEventListener('change', (s) => { if (s !== 'active') cancel(); });
    return () => {
      listener.remove();
      pending.current?.abort();
      pending.current = null;
    };
  }, [active, relay.endpoint, relay.provider, relay.token]);

  function confirm() {
    const scope = relay;
    if (!state.current.active || pending.current || AppState.currentState !== 'active') return;
    Alert.alert('Test this relay connection?',
      `Send one fixed “Arrow connection check” prompt to ${ASSISTANT_PROVIDER_LABELS[scope.provider]} via ${scope.endpoint}. No chat, screenshots or PC data are sent. Your provider may charge for the request.`,
      [{ text: 'Cancel', style: 'cancel' }, { text: 'Send test', onPress: () => void run(scope) }]);
  }
  async function run(scope: Relay) {
    if (!state.current.active || state.current.relay !== scope || pending.current || AppState.currentState !== 'active') return;
    const controller = new AbortController();
    pending.current = controller;
    setRunning(true);
    setStatus('Checking the selected connection…');
    try {
      await checkAssistantRelay({ ...scope, signal: controller.signal });
      if (pending.current === controller) setStatus('Relay connected and selected provider returned a complete response.');
    } catch (failure) {
      if (pending.current !== controller) return;
      setStatus(failure instanceof AssistantProviderUnavailableError
        ? 'This provider isn’t configured on the relay. No fallback was tried.'
        : 'Couldn’t verify a complete response. Check the relay, access token and provider configuration.');
    } finally {
      if (pending.current === controller) {
        pending.current = null;
        setRunning(false);
      }
    }
  }
  if (!active) return null;
  return <View style={styles.wrap}>
    <Pressable accessibilityRole="button" onPress={() => running ? cancel('Connection test stopped.') : confirm()} style={styles.button}>
      <Text style={styles.text}>{running ? 'Stop connection test' : 'Test selected provider'}</Text>
    </Pressable>
    {relay.provider === 'deepseek' && <Text style={styles.text}>DeepSeek supports text chat through this relay. Its API key and model are set on the relay, not this phone. Screenshot Guide remains separate.</Text>}
    {relay.provider === 'compatible' && <Text style={styles.text}>Your relay chooses the runtime and model. Ollama or LM Studio can run locally on the relay computer, not on this phone; Arrow still needs a trusted HTTPS connection to that relay.</Text>}
    {status !== '' && <Text accessibilityLiveRegion="polite" style={styles.text}>{status}</Text>}
  </View>;
}
const styles = StyleSheet.create({
  wrap: { gap: 6 },
  button: { alignSelf: 'flex-start', minHeight: 48, justifyContent: 'center', borderRadius: 10,
    paddingHorizontal: 12, backgroundColor: '#ece8fd' },
  text: { color: '#242342', fontSize: 15, lineHeight: 22 },
});
