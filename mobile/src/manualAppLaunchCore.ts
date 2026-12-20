export const MANUAL_APPS = Object.freeze({
  youtube: Object.freeze({ label: 'YouTube', packages: Object.freeze(['com.google.android.youtube']) }),
  calculator: Object.freeze({ label: 'Calculator', packages: Object.freeze(['com.google.android.calculator', 'com.android.calculator2']) }),
});

type Target = keyof typeof MANUAL_APPS;
type Preview = Readonly<{ token: string; packageName: string }>;
type Bound = Readonly<{ revision: number; target: Target }>;
export type ManualLaunchState =
  | Readonly<{ phase: 'idle'; revision: number }>
  | Readonly<Bound & { phase: 'resolving' | 'opening' | 'accepted' | 'unavailable' }>
  | Readonly<Bound & { phase: 'preview'; preview: Preview; expires: number }>;

export type ManualLaunchEvent =
  | Readonly<{ type: 'choose'; target: unknown }>
  | Readonly<{ type: 'stop' | 'lose-focus' | 'expire' }>
  | Readonly<{ type: 'resolved'; revision: number; raw: unknown; now: number }>
  | Readonly<{ type: 'confirm'; revision: number; now: number }>
  | Readonly<{ type: 'result'; revision: number; accepted: boolean }>;

export const INITIAL_MANUAL_LAUNCH: ManualLaunchState = Object.freeze({ phase: 'idle', revision: 0 });
export const LAUNCH_PREVIEW_MS = 12_000; // Native uses its own 15-second monotonic deadline.
const tokenPattern = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/u;

export function shortcutPreview(raw: unknown, target: Target): Preview | null {
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return null;
  try {
    if (Object.getPrototypeOf(raw) !== Object.prototype || Reflect.ownKeys(raw).length !== 2) return null;
    const tokenField = Object.getOwnPropertyDescriptor(raw, 'token');
    const packageField = Object.getOwnPropertyDescriptor(raw, 'packageName');
    if (!tokenField || !('value' in tokenField) || !packageField || !('value' in packageField)) return null;
    const { value: token } = tokenField;
    const { value: packageName } = packageField;
    if (typeof token !== 'string' || !tokenPattern.test(token)
      || typeof packageName !== 'string' || !MANUAL_APPS[target].packages.includes(packageName)) return null;
    return Object.freeze({ token, packageName });
  } catch { return null; }
}

export function reduceManualLaunch(state: ManualLaunchState, event: ManualLaunchEvent): ManualLaunchState {
  const next = state.revision + 1;
  const idle = (): ManualLaunchState => Object.freeze({ phase: 'idle', revision: next });
  if (event.type === 'stop') return idle();
  if (event.type === 'lose-focus' || event.type === 'expire') {
    // Intent-induced focus loss is normal after an already consumed confirmation.
    return (state.phase === 'resolving' || state.phase === 'preview') ? idle() : state;
  }
  if (event.type === 'choose') {
    if (!['idle', 'accepted', 'unavailable'].includes(state.phase)
      || typeof event.target !== 'string' || !Object.hasOwn(MANUAL_APPS, event.target)) return state;
    return Object.freeze({ phase: 'resolving', revision: next, target: event.target as Target });
  }
  if (!('revision' in event) || event.revision !== state.revision) return state;
  if (event.type === 'resolved' && state.phase === 'resolving') {
    const preview = shortcutPreview(event.raw, state.target);
    return (preview && Number.isFinite(event.now) && event.now >= 0)
      ? Object.freeze({ ...state, phase: 'preview', preview, expires: event.now + LAUNCH_PREVIEW_MS })
      : Object.freeze({ ...state, phase: 'unavailable' });
  }
  if (event.type === 'confirm' && state.phase === 'preview') {
    if (!Number.isFinite(event.now) || event.now >= state.expires || event.now < state.expires - LAUNCH_PREVIEW_MS) return idle();
    return Object.freeze({ phase: 'opening', revision: next, target: state.target });
  }
  if (event.type === 'result' && state.phase === 'opening') {
    return Object.freeze({ ...state, phase: event.accepted === true ? 'accepted' : 'unavailable' });
  }
  return state;
}
