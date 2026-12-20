import { requireOptionalNativeModule } from 'expo';
import { useCallback, useEffect, useRef, useState } from 'react';
import { AppState, Platform, Pressable, StyleSheet, Text, View } from 'react-native';
import type { AppStateStatus } from 'react-native';
import { BluetoothGuideTask } from './BluetoothGuideTask';

type InspectorModule = {
  bluetoothInspectorState(cancelPendingOnReturn: boolean): Promise<unknown>;
  openBluetoothInspectorPermissionSettings(): Promise<void>;
  startBluetoothInspection(): Promise<string>;
  startBluetoothHighlight(): Promise<string>;
  stopBluetoothInspection(): Promise<void>;
};
type Phase = 'idle' | 'pending' | 'success' | 'stopped' | 'timeout' | 'unsupported';
type Bounds = { left: number; top: number; right: number; bottom: number };
type Element = { label: string; bounds: Bounds; clickable: boolean; enabled: boolean };
type InspectorState = { outline?: 'allowed' | 'off'; enabled: boolean; connected: boolean; phase: Phase; elements: Element[]; targetLabel?: string; observationId?: string };
const empty: InspectorState = { enabled: false, connected: false, phase: 'idle', elements: [] };
const native = Platform.OS === 'android' && Number(Platform.Version) >= 33
  ? requireOptionalNativeModule<InspectorModule>('ArrowPhoneGuide') : null;

function record(value: unknown): Record<string, unknown> | null {
  return value !== null && typeof value === 'object' && !Array.isArray(value)
    ? value as Record<string, unknown> : null;
}
const canonicalLabels = new Set(['Bluetooth', 'Pair new device', 'Connected devices']);
function label(value: unknown): string | null {
  return typeof value === 'string' && canonicalLabels.has(value) ? value : null;
}
function bounds(value: unknown): Bounds | null {
  const r = record(value);
  if (!r) return null;
  const { left, top, right, bottom } = r;
  if (typeof left !== 'number' || typeof top !== 'number' || typeof right !== 'number' || typeof bottom !== 'number'
    || ![left, top, right, bottom].every(Number.isFinite)
    || left < 0 || top < 0 || right > 1 || bottom > 1 || left >= right || top >= bottom) return null;
  return { left, top, right, bottom };
}
function decode(value: unknown): InspectorState {
  const data = record(value);
  if (data?.enabled !== true) return empty;
  if (data.connected !== true) return { ...empty, enabled: true };
  const raw = record(data.inspection);
  const phase = raw?.status;
  if (phase === 'pending' || phase === 'stopped' || phase === 'timeout' || phase === 'unsupported') {
    return { ...empty, enabled: true, connected: true, phase };
  }
  if (phase !== 'success') return { ...empty, enabled: true, connected: true };
  if (typeof raw?.observationId !== 'string' || !raw.observationId || raw.observationId.length > 128
    || !Array.isArray(raw.elements) || raw.elements.length > 48) {
    return { ...empty, enabled: true, connected: true, phase: 'unsupported' };
  }
  const elements: Element[] = [];
  for (const value of raw.elements) {
    const item = record(value);
    const title = label(item?.label);
    const rect = bounds(item?.bounds);
    if (title && rect) elements.push({ label: title, bounds: rect, clickable: item?.clickable === true, enabled: item?.enabled === true });
  }
  if (!elements.length) return { ...empty, enabled: true, connected: true, phase: 'unsupported' };
  const target = label(raw.targetLabel);
  const matches = target ? elements.filter((item) => item.label === target && item.enabled) : [];
  return { enabled: true, connected: true, phase: 'success', elements, observationId: raw.observationId, targetLabel: matches.length === 1 ? matches[0].label : undefined };
}
function Action({ title, disabled, onPress }: { title: string; disabled?: boolean; onPress(): void }) {
  return <Pressable accessibilityRole="button" accessibilityState={{ disabled }} disabled={disabled}
    onPress={onPress} style={({ pressed }) => [styles.action, (disabled || pressed) && styles.dim]}>
    <Text style={styles.actionText}>{title}</Text>
  </Pressable>;
}

export function BluetoothInspector({ active }: { active: boolean }) {
  const [state, setState] = useState(empty);
  const [isForeground, setIsForeground] = useState(AppState.currentState === 'active');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const generation = useRef(0);
  const reading = useRef(false);
  const cancelPendingOnReturn = useRef(false);
  const locked = useRef(false);
  const foreground = useRef(AppState.currentState === 'active');
  const visible = useRef(active);
  visible.current = active;

  const refresh = useCallback(async () => {
    if (!native?.bluetoothInspectorState || !visible.current || !foreground.current || reading.current) return;
    const revision = generation.current;
    reading.current = true;
    const cancelPending = cancelPendingOnReturn.current;
    if (cancelPending) cancelPendingOnReturn.current = false;
    try {
      const response = record(await native.bluetoothInspectorState(cancelPending));
      const next = decode(response);
      if (response?.overlayBuild === true && next.connected) {
        next.outline = response.outlineAllowed === true ? 'allowed' : 'off';
      }
      if (revision === generation.current && visible.current && foreground.current) setState(next);
    } catch {
      if (cancelPending) cancelPendingOnReturn.current = true;
      if (revision === generation.current && visible.current && foreground.current) {
        setState((current) => ({ ...empty, enabled: current.enabled }));
      }
    } finally {
      reading.current = false;
    }
  }, []);

  useEffect(() => {
    const listener = AppState.addEventListener('change', (value: AppStateStatus) => {
      const wasForeground = foreground.current;
      foreground.current = value === 'active';
      setIsForeground(foreground.current);
      if (foreground.current) {
        if (!wasForeground) cancelPendingOnReturn.current = true;
        void refresh();
      }
      else {
        // The native one-shot may be running while system Settings is on screen.
        // Drop the JS preview until the returning Arrow window asks for state anew.
        generation.current++;
        setState((current) => ({ ...empty, enabled: current.enabled, connected: current.connected }));
      }
    });
    foreground.current = AppState.currentState === 'active';
    setIsForeground(foreground.current);
    if (foreground.current) void refresh();
    return () => {
      listener.remove();
      generation.current++;
      void native?.stopBluetoothInspection?.().catch(() => {});
    };
  }, [refresh]);

  useEffect(() => {
    if (active) { void refresh(); return; }
    generation.current++;
    setState((current) => ({ ...empty, enabled: current.enabled }));
    setError('');
    setBusy(false);
    void native?.stopBluetoothInspection?.().catch(() => {});
  }, [active, refresh]);

  useEffect(() => {
    if (!active || !isForeground || !state.enabled) return;
    // This requests local session status only, not AccessibilityNodeInfo or a capture.
    const timer = setInterval(() => { void refresh(); }, 900);
    return () => clearInterval(timer);
  }, [active, isForeground, state.enabled, refresh]);

  async function perform(action: 'permission' | 'inspect' | 'highlight' | 'stop') {
    if (!native || !visible.current || !foreground.current || locked.current) return;
    locked.current = true;
    generation.current++;
    setBusy(true);
    setError('');
    if (action !== 'permission') {
      setState((current) => ({ ...current, phase: action === 'stop' ? 'stopped' : 'pending', elements: [], targetLabel: undefined }));
    }
    try {
      if (action === 'permission') await native.openBluetoothInspectorPermissionSettings();
      if (action === 'inspect' || action === 'highlight') {
        cancelPendingOnReturn.current = false;
        if (action === 'highlight') await native.startBluetoothHighlight();
        else await native.startBluetoothInspection();
      }
      if (action === 'stop') await native.stopBluetoothInspection();
    } catch {
      if (visible.current && foreground.current) {
        setError(action === 'permission' ? 'System Accessibility settings could not open.'
          : action === 'highlight' ? 'Check overlay permission, stop the floating shortcut and try again.'
          : action === 'inspect' ? 'Arrow could not start the one-time Bluetooth inspection.'
          : 'Could not confirm that inspection stopped. Turn off the Arrow service in Android Accessibility settings.');
      }
    } finally {
      locked.current = false;
      if (visible.current) {
        setBusy(false);
        void refresh();
      }
    }
  }

  if (!state.enabled || !active) return null;
  const target = state.targetLabel ? state.elements.find((element) => element.label === state.targetLabel && element.clickable && element.enabled) : undefined;
  return <View style={styles.inspector}>
    <Text accessibilityRole="header" style={styles.heading}>Bluetooth Settings Inspector (test)</Text>
    <Text style={styles.body}>
      This optional Android Accessibility service can read on-screen content. Arrow uses it only after you start an inspection, to look once for supported Bluetooth controls in system Settings. It does not tap, change settings, take screenshots or send anything off the phone.
    </Text>
    <Text style={styles.body}>Android controls service access. Enable or turn it off manually in Accessibility settings. Chat and Phone Guide do not need this service.</Text>
    <Action title="Open Android Accessibility settings" disabled={busy || state.phase === 'pending'} onPress={() => { void perform('permission'); }} />
    {state.connected
      ? <>
          <Action title="Open Bluetooth settings and inspect once" disabled={busy || state.phase === 'pending'} onPress={() => { void perform('inspect'); }} />
          {state.outline === 'allowed' && <>
            <Text style={styles.body}>Arrow can outline one enabled “Pair new device” row for up to three seconds. You control every tap. Android may hide the outline.</Text>
            <Action title="Inspect and highlight once" disabled={busy || state.phase === 'pending'} onPress={() => { void perform('highlight'); }} />
          </>}
          {state.outline === 'off' && <Text style={styles.body}>For a brief highlight, allow Arrow to display over other apps in Android settings and leave the floating shortcut off.</Text>}
          {(state.phase === 'pending' || state.phase === 'success') &&
            <Action title="Stop and clear inspection" disabled={busy} onPress={() => { void perform('stop'); }} />}
        </>
      : <Text accessibilityLiveRegion="polite" style={styles.body}>Arrow’s Bluetooth inspection service is off.</Text>}
    {state.phase === 'pending' && <Text accessibilityLiveRegion="polite" style={styles.body}>Waiting for a supported Bluetooth screen. Return here for the result.</Text>}
    {state.phase === 'stopped' && <Text accessibilityLiveRegion="polite" style={styles.body}>Inspection stopped. Result cleared.</Text>}
    {state.phase === 'timeout' && <Text accessibilityLiveRegion="polite" style={styles.body}>Inspection expired. No fresh result is available.</Text>}
    {state.phase === 'unsupported' && <Text accessibilityLiveRegion="polite" style={styles.body}>Could not recognize a supported Bluetooth Settings layout. No action was taken.</Text>}
    {state.phase === 'success' && <View style={styles.result}>
      <Text accessibilityRole="header" style={styles.heading}>One-time Bluetooth observation</Text>
      <Text style={styles.body}>This diagram shows recorded relative positions. It is not a live overlay.</Text>
      {target && <Text accessibilityLiveRegion="polite" style={styles.heading}>Look for “{target.label}” in Android Bluetooth settings.</Text>}
      {target && state.observationId && <BluetoothGuideTask key={state.observationId} observationId={state.observationId} box={target.bounds} />}
      {!target && <Text style={styles.body}>No unique enabled pairing control was identified.</Text>}
      {state.elements.map((element, index) => <Text key={index} style={styles.body}>
        {element.label}{element.clickable ? ' · control' : ''}{!element.enabled ? ' · disabled' : ''}
      </Text>)}
    </View>}
    {!!error && <Text accessibilityLiveRegion="polite" style={styles.error}>{error}</Text>}
  </View>;
}

const styles = StyleSheet.create({
  inspector: { borderTopWidth: 1, borderTopColor: '#dcdbe5', paddingTop: 14, rowGap: 10 },
  heading: { color: '#242342', fontSize: 15, fontWeight: '700' },
  body: { color: '#56596b', fontSize: 14, lineHeight: 20 },
  action: { minHeight: 44, justifyContent: 'center', borderRadius: 10, paddingVertical: 10, paddingHorizontal: 12, backgroundColor: '#ece8fd' },
  actionText: { color: '#242342', fontSize: 14, fontWeight: '700' },
  dim: { opacity: 0.52 },
  result: { rowGap: 7, padding: 12, borderRadius: 10, backgroundColor: '#f3f1eb' },
  error: { color: '#9e382d', fontSize: 14 },
});
