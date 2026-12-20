/** Fixed, read-only Android Settings handoffs. Never parse an action from model text. */
export type SettingsActionId = 'bluetooth' | 'display' | 'battery-saver' | 'wifi';

export type SettingsAction = Readonly<{
  id: SettingsActionId;
  label: string;
  destination: string;
  guide: string;
}>;

export const SETTINGS_ACTIONS: readonly SettingsAction[] = Object.freeze([
  Object.freeze({
    id: 'bluetooth',
    label: 'Bluetooth',
    destination: 'Android Bluetooth settings',
    guide: 'Open Bluetooth settings and check the Bluetooth switch. You decide whether to change it.',
  }),
  Object.freeze({
    id: 'display',
    label: 'Display',
    destination: 'Android Display settings',
    guide: 'Open Display settings and find the screen option you want. Arrow won’t change it.',
  }),
  Object.freeze({
    id: 'battery-saver',
    label: 'Battery Saver',
    destination: 'Android Battery Saver settings',
    guide: 'Open Battery Saver settings and check its current state. You decide whether to change it.',
  }),
  Object.freeze({
    id: 'wifi',
    label: 'Wi-Fi',
    destination: 'Android Wi-Fi settings',
    guide: 'Open Wi-Fi settings and check your network or switch. Arrow won’t connect to or change anything.',
  }),
] satisfies SettingsAction[]);

export function getSettingsAction(value: unknown): SettingsAction | null {
  if (typeof value !== 'string') return null;
  return SETTINGS_ACTIONS.find((entry) => entry.id === value) ?? null;
}

const settingsPhrases: ReadonlyArray<readonly [SettingsActionId, readonly string[]]> = [
  ['bluetooth', ['bluetooth', 'ब्लूटूथ']],
  ['display', ['display', 'screen brightness', 'डिस्प्ले']],
  ['battery-saver', ['battery saver', 'बैटरी सेवर']],
  ['wifi', ['wifi', 'wi-fi', 'वाई-फाई']],
];

/** Can suggest a local preview for an exact user-authored draft, never a model response. */
export function suggestSettingsAction(draft: unknown): SettingsAction | null {
  if (typeof draft !== 'string' || draft.length > 110 || /[\r\n]/u.test(draft)) return null;
  const cleaned = draft.trim().toLowerCase().replace(/[.!?।]$/u, '').replace(/\s+/gu, ' ');
  if (cleaned === 'mujhe bluetooth headphones connect karne hain'
      || cleaned === 'mujhe bluetooth headphones connect karne hai') return getSettingsAction('bluetooth');
  for (const [action, aliases] of settingsPhrases) {
    for (const label of aliases) {
      if ([`open ${label} settings`, `show me ${label} settings`, `${label} settings kholo`,
        `${label} settings khol do`, `${label} ki settings kholo`,
        `${label} सेटिंग्स खोलो`].includes(cleaned)) return getSettingsAction(action);
    }
  }
  return null;
}

type ChosenPlan = Readonly<{ actionId: SettingsActionId; revision: number }>;

export type AssistantPlanState =
  | Readonly<{ phase: 'idle'; revision: number }>
  | Readonly<ChosenPlan & { phase: 'preview' | 'opening' | 'verify' | 'unavailable' }>
  | Readonly<ChosenPlan & { phase: 'completed'; outcome: 'done' | 'not-done' }>;

export type AssistantPlanEvent =
  | Readonly<{ type: 'choose'; actionId: unknown }>
  | Readonly<{ type: 'cancel' }>
  | Readonly<{ type: 'confirm'; revision: number }>
  | Readonly<{ type: 'opened'; revision: number; ok: boolean }>
  | Readonly<{ type: 'verify'; revision: number; outcome: 'done' | 'not-done' }>;

export const initialAssistantPlan: AssistantPlanState = Object.freeze({ phase: 'idle', revision: 0 });

/**
 * Advance only after a local button event. Before invoking the native handoff, synchronously
 * update the current plan (e.g. a ref) with the returned 'opening' state; invoke exactly once
 * only on the preview-to-opening transition. Do not launch from an effect or render.
 */
export function reduceAssistantPlan(
  state: AssistantPlanState,
  event: AssistantPlanEvent,
): AssistantPlanState {
  switch (event.type) {
    case 'choose': {
      if (state.phase === 'opening') return state;
      const selected = getSettingsAction(event.actionId);
      return selected
        ? { phase: 'preview', actionId: selected.id, revision: state.revision + 1 }
        : state;
    }
    case 'cancel':
      return state.phase === 'idle' ? state : { phase: 'idle', revision: state.revision + 1 };
    case 'confirm':
      return state.phase === 'preview' && state.revision === event.revision
        ? { phase: 'opening', actionId: state.actionId, revision: state.revision }
        : state;
    case 'opened':
      return state.phase === 'opening' && state.revision === event.revision && typeof event.ok === 'boolean'
        ? { phase: event.ok ? 'verify' : 'unavailable', actionId: state.actionId, revision: state.revision }
        : state;
    case 'verify':
      return state.phase === 'verify' && state.revision === event.revision
        && (event.outcome === 'done' || event.outcome === 'not-done')
        ? { phase: 'completed', actionId: state.actionId, revision: state.revision, outcome: event.outcome }
        : state;
    default:
      return state;
  }
}
