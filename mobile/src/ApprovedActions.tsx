import { requireOptionalNativeModule } from 'expo';
import { useEffect, useRef, useState } from 'react';
import { AppState, Platform, Pressable, StyleSheet, Text, View } from 'react-native';
import { getSettingsAction, initialAssistantPlan, reduceAssistantPlan, SETTINGS_ACTIONS, suggestSettingsAction } from './assistantPlan';
import type { AssistantPlanEvent, SettingsActionId } from './assistantPlan';

type AndroidSettings = { openApprovedSetting?(id: SettingsActionId): Promise<void> };
const native = Platform.OS === 'android'
  ? requireOptionalNativeModule<AndroidSettings>('ArrowPhoneGuide')
  : null;

function Choice({ label, onPress, primary = false }: {
  label: string; onPress: () => void; primary?: boolean;
}) {
  return (
    <Pressable accessibilityRole="button" onPress={onPress}
      style={({ pressed }) => [styles.choice, primary && styles.primary, pressed && styles.pressed]}>
      <Text style={[styles.choiceText, primary && styles.primaryText]}>{label}</Text>
    </Pressable>
  );
}

export function ApprovedActions({ active, draft = '' }: { active: boolean; draft?: string }) {
  const [view, setView] = useState(initialAssistantPlan);
  const current = useRef(initialAssistantPlan);
  const mounted = useRef(false);

  function advance(event: AssistantPlanEvent) {
    const next = reduceAssistantPlan(current.current, event);
    current.current = next;
    if (mounted.current) setView(next);
    return next;
  }

  useEffect(() => {
    mounted.current = true;
    const subscription = AppState.addEventListener('change', state => {
      if (state !== 'active' && current.current.phase === 'preview') advance({ type: 'cancel' });
    });
    return () => {
      mounted.current = false;
      current.current = reduceAssistantPlan(current.current, { type: 'cancel' });
      subscription.remove();
    };
  }, []);

  useEffect(() => {
    if (!active) advance({ type: 'cancel' });
  }, [active]);

  if (!active || !native?.openApprovedSetting) return null;
  const action = view.phase !== 'idle' ? getSettingsAction(view.actionId) : null;
  const suggested = view.phase === 'idle' ? suggestSettingsAction(draft) : null;

  async function openSetting(revision: number) {
    if (!active || (AppState.currentState && AppState.currentState !== 'active')
      || current.current.phase !== 'preview' || !native?.openApprovedSetting) return;
    const next = advance({ type: 'confirm', revision });
    if (next.phase !== 'opening') return;
    try {
      await native.openApprovedSetting(next.actionId);
      advance({ type: 'opened', revision, ok: true });
    } catch {
      advance({ type: 'opened', revision, ok: false });
    }
  }

  return (
    <View style={styles.card}>
      <Text accessibilityRole="header" style={styles.title}>Android settings guide</Text>
      {view.phase === 'idle' && <>
        <Text style={styles.body}>Choose a setting. Arrow can open the page, but only you make changes.</Text>
        {suggested && <Choice primary label={`Preview ${suggested.label} guide`}
          onPress={() => advance({ type: 'choose', actionId: suggested.id })} />}
        <View style={styles.choices}>
          {SETTINGS_ACTIONS.map(item => <Choice key={item.id} label={item.label}
            onPress={() => advance({ type: 'choose', actionId: item.id })} />)}
        </View>
      </>}
      {action && view.phase === 'preview' && <>
        <Text style={styles.body}>{action.guide}</Text>
        <View style={styles.choices}>
          <Choice primary label={`Open ${action.label} settings`} onPress={() => void openSetting(view.revision)} />
          <Choice label="Cancel" onPress={() => advance({ type: 'cancel' })} />
        </View>
      </>}
      {view.phase === 'opening' && <Text accessibilityLiveRegion="polite" style={styles.body}>Opening Android settings…</Text>}
      {view.phase === 'verify' && <>
        <Text accessibilityLiveRegion="polite" style={styles.body}>Handed off to Android. Were you able to finish?</Text>
        <View style={styles.choices}>
          <Choice label="Yes, I finished" primary onPress={() => advance({ type: 'verify', revision: view.revision, outcome: 'done' })} />
          <Choice label="Not yet" onPress={() => advance({ type: 'verify', revision: view.revision, outcome: 'not-done' })} />
        </View>
      </>}
      {view.phase === 'unavailable' && <>
        <Text accessibilityLiveRegion="polite" style={styles.body}>Arrow couldn’t open that page. You can look for {action?.label} in Android Settings.</Text>
        <Choice label="Back" onPress={() => advance({ type: 'cancel' })} />
      </>}
      {view.phase === 'completed' && <>
        <Text accessibilityLiveRegion="polite" style={styles.body}>{view.outcome === 'done' ? 'Marked done by you.' : 'Not marked complete.'}</Text>
        <Choice label="Choose another setting" onPress={() => advance({ type: 'cancel' })} />
      </>}
    </View>
  );
}

const styles = StyleSheet.create({
  card: { backgroundColor: '#fff', borderColor: '#dddbea', borderWidth: 1, borderRadius: 16, padding: 14, gap: 8 },
  title: { fontSize: 16, fontWeight: '700', color: '#262143' },
  body: { fontSize: 14, lineHeight: 20, color: '#514c65' },
  choices: { flexDirection: 'row', gap: 8, flexWrap: 'wrap' },
  choice: { alignSelf: 'flex-start', justifyContent: 'center', minHeight: 48, paddingHorizontal: 12, backgroundColor: '#edebf8', borderRadius: 12 },
  choiceText: { color: '#32265b', fontSize: 14, fontWeight: '600' },
  primary: { backgroundColor: '#5141c9' },
  primaryText: { color: '#fff' },
  pressed: { opacity: 0.72 },
});
