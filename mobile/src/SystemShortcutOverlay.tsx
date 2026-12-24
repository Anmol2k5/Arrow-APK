import { requireOptionalNativeModule } from 'expo';
import { useEffect, useRef, useState } from 'react';
import { AppState, Platform, Pressable, StyleSheet, Text, View } from 'react-native';
import { useArrowTheme } from './arrowTheme';

type Status = Readonly<{ available: boolean; allowed: boolean; running: boolean }>;
type Native = {
  takeBuddyScene?():Promise<string|null>;
  takeShortcutDestination?():Promise<string|null>;
  systemShortcutStatus(): Promise<Status>;
  openSystemShortcutPermission(): Promise<boolean>;
  startArrowIsland(): Promise<boolean>;
  startSystemShortcut(): Promise<boolean>;
  stopSystemShortcut(): Promise<boolean>;
};
const native = Platform.OS === 'android' ? requireOptionalNativeModule<Native>('ArrowPhoneGuide') : null;
const EMPTY: Status = { available: false, allowed: false, running: false };

export async function takeBuddyScene(){
  try{return await native?.takeBuddyScene?.();}catch{return null;}
}
export async function takeShortcutDestination() {
  try { return await native?.takeShortcutDestination?.(); } catch { return null; }
}

export function SystemShortcutOverlay({ active }: { active: boolean }) {
  const { colors } = useArrowTheme();
  const [status, setStatus] = useState(EMPTY);
  const [note, setNote] = useState('');
  const [busy, setBusy] = useState(false);
  const live = useRef(false);
  const pending = useRef(false);
  async function refresh() {
    let value = EMPTY;
    try { value = await native?.systemShortcutStatus?.() ?? EMPTY; } catch { /* optional build only */ }
    if (live.current) setStatus(value);
  }
  useEffect(() => {
    if (!active || !native?.systemShortcutStatus) return;
    live.current = true;
    void refresh();
    const state = AppState.addEventListener('change', s => { if (s === 'active') void refresh(); });
    const ticker = setInterval(() => { if (AppState.currentState === 'active') void refresh(); }, 1_000);
    return () => { live.current = false; state.remove(); clearInterval(ticker); };
  }, [active]);
  async function act(kind: 'settings' | 'start' | 'island' | 'stop') {
    if (!native || !live.current || pending.current || AppState.currentState !== 'active') return;
    pending.current = true; setBusy(true); setNote('');
    let accepted = false;
    try {
      if (kind === 'settings') accepted = await native.openSystemShortcutPermission();
      if (kind === 'island') accepted = await native.startArrowIsland();
      if (kind === 'start') accepted = await native.startSystemShortcut();
      if (kind === 'stop') accepted = await native.stopSystemShortcut();
    } catch { /* generic failure only */ }
    pending.current = false;
    if (!live.current) return;
    setBusy(false);
    if (!accepted) setNote('Android did not start that request. Check the current permission and try again.');
    else if (kind === 'settings') setNote('Permission alone does not start the shortcut. Return here to start it.');
    else if (kind === 'island') setNote('Island requested. Leave Arrow to see the top pill.');
    else if (kind === 'start') setNote('Start requested. If active, the shortcut appears when you leave Arrow.');
    else setNote('Stop requested.');
    void refresh();
  }
  if (!active || !status.available) return null;
  const button = (label: string, id: string, kind: 'settings' | 'start' | 'island' | 'stop', disabled: boolean) =>
    <Pressable accessibilityRole="button" testID={id} disabled={disabled || busy}
      accessibilityState={{ disabled: disabled || busy }}
      style={[styles.button, { backgroundColor: colors.soft, opacity: disabled || busy ? .55 : 1 }]}
      onPress={() => void act(kind)}>
      <Text style={{ color: colors.text, fontWeight: '700' }}>{label}</Text>
    </Pressable>;
  return <View testID="arrow-system-shortcut" style={[styles.panel, { borderColor: colors.border, backgroundColor: colors.paper }]}>
    <Text accessibilityRole="header" style={[styles.heading, { color: colors.text }]}>Floating shortcut</Text>
    <Text style={{ color: colors.muted }}>Choose the top island with a countdown or the draggable floating shortcut. Both run for up to 10 minutes outside Arrow. Tap for Ask, Control, Draw or Explain. Each opens its tool inside Arrow. The Island shows a generic status for connected assistant sessions, not screen contents or transcripts. Move switches it between top and bottom. The shortcut cannot read your screen, listen or touch another app. Android can hide it on protected screens.</Text>
    <Text accessibilityLiveRegion="polite" style={{ color: colors.text }}>
      {status.running ? 'Shortcut on. Long press it or use its notification to stop connected assistant sessions. Stop floating shortcut below only removes the shortcut.' :
        status.allowed ? 'Android permission is on. Shortcut is off.' : 'Shortcut off. Android permission is needed before starting.'}
    </Text>
    <View style={styles.row}>
      {button('Open Android overlay settings', 'arrow-overlay-permission', 'settings', false)}
      {!status.running && button('Start Arrow Island', 'arrow-island-start', 'island', !status.allowed)}
      {button(status.running ? 'Stop floating shortcut' : 'Start floating shortcut',
        status.running ? 'arrow-overlay-stop' : 'arrow-overlay-start',
        status.running ? 'stop' : 'start', !status.running && !status.allowed)}
    </View>
    {!!note && <Text accessibilityLiveRegion="polite" style={{ color: colors.text }}>{note}</Text>}
  </View>;
}

const styles = StyleSheet.create({ panel: { borderWidth: 1, borderRadius: 18, padding: 14, gap: 8 },
  heading: { fontSize: 18, fontWeight: '700' }, row: { flexDirection: 'row', flexWrap: 'wrap', gap: 8 },
  button: { minHeight: 48, paddingHorizontal: 12, borderRadius: 12, justifyContent: 'center' } });
