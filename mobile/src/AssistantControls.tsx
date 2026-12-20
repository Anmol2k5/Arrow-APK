import { requireOptionalNativeModule } from 'expo';
import { useEffect, useRef, useState } from 'react';
import { AppState, Platform, Pressable, StyleSheet, Text, View } from 'react-native';
import { stopCurrentIslandActivity } from './ActivityIsland';
import { useArrowTheme } from './arrowTheme';

type WakeStatus = Readonly<{ available: boolean; state: string }>;
type AssistantNative = {
  assistantWakeStatus?: () => Promise<WakeStatus>;
  openAssistantWakeSettings?: () => Promise<boolean>;
  stopAssistantParticipants?: () => Promise<boolean>;
  addListener?: (event: 'onAssistantEmergencyStop', listener: (value: { epoch: number }) => void)
    => { remove: () => void };
};

const native = Platform.OS === 'android'
  ? requireOptionalNativeModule<AssistantNative>('ArrowPhoneGuide') : null;
const labels: Readonly<Record<string, string>> = {
  off: 'Wake word is off.',
  listening: 'Listening locally for Hey Arrow.',
  starting: 'Starting the local microphone.',
  interrupted: 'Android interrupted the microphone. Wake detection is temporarily unavailable.',
  paused: 'Wake listening is paused.',
  detected: 'Wake phrase detected. Open Chat to continue.',
  error: 'Wake listening stopped. Check permissions and microphone availability.',
};

export function subscribeToAssistantStop() {
  try {
    const subscription = native?.addListener?.('onAssistantEmergencyStop', stopCurrentIslandActivity);
    return () => subscription?.remove();
  } catch { return undefined; }
}

export function AssistantControls({ active }: { active: boolean }) {
  const { colors } = useArrowTheme();
  const [wake, setWake] = useState<WakeStatus>();
  const [note, setNote] = useState('');
  const epoch = useRef(0);
  const pending = useRef(false);
  useEffect(() => {
    if (!active) return;
    const id = ++epoch.current;
    const refresh = () => {
      if (AppState.currentState !== 'active') return;
      void native?.assistantWakeStatus?.().then(
        result => { if (epoch.current === id) setWake(result); },
        () => { if (epoch.current === id) setWake(undefined); },
      );
    };
    refresh();
    const state = AppState.addEventListener('change', next => { if (next === 'active') refresh(); });
    const timer = setInterval(refresh, 2_000);
    return () => { ++epoch.current; state.remove(); clearInterval(timer); };
  }, [active]);

  async function act(kind: 'stop' | 'setup') {
    if (!active || AppState.currentState !== 'active' || (kind === 'setup' && pending.current)) return;
    if (kind === 'setup') pending.current = true;
    const id = epoch.current;
    let text = '';
    try {
      if (kind === 'stop') {
        stopCurrentIslandActivity();
        text = native?.stopAssistantParticipants
          ? (await native.stopAssistantParticipants() ? 'Assistant stop requested.' : 'Could not stop the Android assistant here.')
          : 'In-app assistant stop requested.';
      } else if (!await native?.openAssistantWakeSettings?.()) {
        text = 'Wake word setup is unavailable.';
      }
    } catch {
      text = kind === 'stop' ? 'Check the assistant notification if it is still active.' : 'Could not open wake word setup.';
    } finally {
      if (kind === 'setup') pending.current = false;
      if (epoch.current === id) setNote(text);
    }
  }

  if (!active) return null;
  const btn = (text: string, kind: 'stop' | 'setup') =>
    <Pressable accessibilityRole="button" testID={kind === 'stop' ? 'arrow-assistant-stop' : 'arrow-wake-setup'}
      style={[styles.button, { backgroundColor: colors.soft }]} onPress={() => { void act(kind); }}>
      <Text style={{ color: colors.text, fontWeight: '700' }}>{text}</Text>
    </Pressable>;

  return <View style={[styles.panel, { borderColor: colors.border, backgroundColor: colors.paper }]}>
    <Text accessibilityRole="header" style={[styles.heading, { color: colors.text }]}>Assistant controls</Text>
    <Text style={{ color: colors.muted }}>Stop active voice, wake listening, and Phone Agent sessions.</Text>
    {wake?.available && <>
      <Text style={{ color: colors.muted }}>Optional Hey Arrow listening uses a local enrolled voice sample. Android shows a notification while the microphone is active.</Text>
      <Text accessibilityLiveRegion="polite" style={{ color: colors.text }}>
        {Object.prototype.hasOwnProperty.call(labels, wake.state) ? labels[wake.state] : 'Wake word status is unavailable.'}
      </Text>
    </>}
    <View style={styles.row}>
      {wake?.available && btn('Set up Hey Arrow', 'setup')}
      {btn('Emergency Stop', 'stop')}
    </View>
    {!!note && <Text accessibilityLiveRegion="polite" style={{ color: colors.text }}>{note}</Text>}
  </View>;
}

const styles = StyleSheet.create({
  panel: { borderWidth: 1, borderRadius: 18, padding: 14, gap: 8 },
  heading: { fontSize: 18, fontWeight: '700' },
  row: { flexDirection: 'row', flexWrap: 'wrap', gap: 8 },
  button: { minHeight: 48, paddingHorizontal: 12, borderRadius: 12, justifyContent: 'center' },
});
