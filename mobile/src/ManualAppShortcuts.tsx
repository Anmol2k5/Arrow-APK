import { requireOptionalNativeModule } from 'expo';
import { useEffect, useRef, useState } from 'react';
import { AppState, Platform, Pressable, StyleSheet, Text, View } from 'react-native';
import {
  INITIAL_MANUAL_LAUNCH, LAUNCH_PREVIEW_MS, MANUAL_APPS,
  reduceManualLaunch, shortcutPreview, type ManualLaunchEvent,
} from './manualAppLaunchCore';

type Target = keyof typeof MANUAL_APPS;
type Native = {
  previewApprovedApp?(target: Target): Promise<unknown>;
  cancelApprovedAppPreview?(token: string): Promise<void>;
  confirmApprovedApp?(token: string): Promise<boolean>;
};
const android = Platform.OS === 'android' ? requireOptionalNativeModule<Native>('ArrowPhoneGuide') : null;

function Button({ title, onPress }: { title: string; onPress: () => void }) {
  return <Pressable accessibilityRole="button" onPress={onPress}
    style={({ pressed }) => [styles.button, pressed && styles.pressed]}>
    <Text style={styles.buttonText}>{title}</Text>
  </Pressable>;
}

export function ManualAppShortcuts({ active }: { active: boolean }) {
  const [view, setView] = useState(INITIAL_MANUAL_LAUNCH);
  const current = useRef(INITIAL_MANUAL_LAUNCH);
  const mounted = useRef(false);
  const activeNow = useRef(active);
  activeNow.current = active;

  function apply(event: ManualLaunchEvent) {
    const prior = current.current;
    const next = reduceManualLaunch(prior, event);
    if (prior === next) return next;
    current.current = next;
    if (prior.phase === 'preview' && next.phase !== 'opening') {
      void android?.cancelApprovedAppPreview?.(prior.preview.token).catch(() => {});
    }
    if (mounted.current) setView(next);
    return next;
  }

  useEffect(() => {
    mounted.current = true;
    const blur = () => apply({ type: 'lose-focus' });
    const state = AppState.addEventListener('change', (status) => { if (status !== 'active') blur(); });
    const focus = AppState.addEventListener('blur', blur);
    return () => {
      mounted.current = false;
      apply({ type: 'stop' });
      state.remove();
      focus.remove();
    };
  }, []);
  useEffect(() => { if (!active) apply({ type: 'stop' }); }, [active]);
  useEffect(() => {
    if (view.phase !== 'preview') return;
    const timer = setTimeout(() => {
      if (current.current === view) apply({ type: 'expire' });
    }, LAUNCH_PREVIEW_MS);
    return () => clearTimeout(timer);
  }, [view]);

  async function choose(target: Target) {
    if (!activeNow.current || AppState.currentState !== 'active' || !android?.previewApprovedApp) return;
    const old = current.current;
    const next = apply({ type: 'choose', target });
    if (next === old || next.phase !== 'resolving') return;
    let raw: unknown = null;
    try { raw = await android.previewApprovedApp(target); } catch { /* fail closed with static text */ }
    if (!activeNow.current || AppState.currentState !== 'active' || current.current !== next) {
      const stale = shortcutPreview(raw, target);
      if (stale) void android.cancelApprovedAppPreview?.(stale.token).catch(() => {});
      return;
    }
    apply({ type: 'resolved', revision: next.revision, raw, now: performance.now() });
  }

  async function confirm() {
    // No draft/relay/effect is allowed to call startActivity. This handler is bound
    // only to the explicit confirm button associated with this exact preview.
    if (!activeNow.current || AppState.currentState !== 'active' || view.phase !== 'preview'
      || current.current !== view || !android?.confirmApprovedApp) return;
    const opening = apply({ type: 'confirm', revision: view.revision, now: performance.now() });
    if (opening.phase !== 'opening') return;
    let accepted = false;
    try { accepted = await android.confirmApprovedApp(view.preview.token) === true; }
    catch { /* no retry and no raw native details */ }
    apply({ type: 'result', revision: opening.revision, accepted });
  }

  if (!active || !android?.previewApprovedApp || !android.confirmApprovedApp || !android.cancelApprovedAppPreview) return null;
  return <View style={styles.panel}>
    <Text accessibilityRole="header" style={styles.title}>Manual app shortcuts</Text>
    <Text style={styles.body}>Choose and confirm an app. Arrow sends no links, text, or input into it.</Text>
    {(view.phase === 'idle' || view.phase === 'unavailable' || view.phase === 'accepted') && <>
      {view.phase === 'unavailable' && <Text accessibilityLiveRegion="polite" style={styles.body}>No unique supported launcher was available, or the preview expired. You can open the app yourself.</Text>}
      {view.phase === 'accepted' && <Text accessibilityLiveRegion="polite" style={styles.body}>Android accepted the request to open {MANUAL_APPS[view.target].label}. Arrow did not check what appeared.</Text>}
      <View style={styles.row}>
        <Button title="Preview YouTube" onPress={() => void choose('youtube')} />
        <Button title="Preview Calculator" onPress={() => void choose('calculator')} />
      </View>
    </>}
    {view.phase === 'resolving' && <>
      <Text style={styles.body} accessibilityLiveRegion="polite">Finding the installed launcher…</Text>
      <Button title="Cancel" onPress={() => apply({ type: 'stop' })} />
    </>}
    {view.phase === 'preview' && <>
      <Text style={styles.body}>Open {MANUAL_APPS[view.target].label} ({view.preview.packageName}) on this phone?</Text>
      <View style={styles.row}>
        <Button title={`Open ${MANUAL_APPS[view.target].label}`} onPress={() => void confirm()} />
        <Button title="Cancel" onPress={() => apply({ type: 'stop' })} />
      </View>
    </>}
    {view.phase === 'opening' && <Text accessibilityLiveRegion="polite" style={styles.body}>Asking Android to open the app…</Text>}
  </View>;
}

const styles = StyleSheet.create({
  panel: { backgroundColor: '#fff', borderColor: '#dddbea', borderWidth: 1, borderRadius: 16, padding: 14, gap: 8 },
  title: { fontSize: 16, fontWeight: '700', color: '#262143' },
  body: { fontSize: 14, lineHeight: 20, color: '#514c65' },
  row: { flexDirection: 'row', flexWrap: 'wrap', gap: 8 },
  button: { alignSelf: 'flex-start', justifyContent: 'center', minHeight: 48, paddingHorizontal: 12, backgroundColor: '#edebf8', borderRadius: 12 },
  buttonText: { color: '#32265b', fontSize: 14, fontWeight: '600' },
  pressed: { opacity: 0.62 },
});
