export const ASSISTANT_LOCAL_DATA_KEY = 'arrow.assistant.local-data.v1';
export const MAX_LOCAL_ACTIVITY = 12;
export const LOCAL_ACTIVITY_RETENTION_MINUTES = 7 * 24 * 60;

export const assistantLanguages = ['english', 'hindi', 'hinglish'] as const;
export const assistantResponseStyles = ['brief', 'step_by_step', 'plain_language'] as const;
export const assistantLocalActivityKinds = [
  'settings_handoff', 'phone_inspection', 'device_lab', 'phone_guide', 'pc_pairing', 'workflow', 'voice', 'chat',
] as const;
export const assistantLocalActivityStatuses = ['opened', 'completed', 'cancelled', 'failed'] as const;

type Language = typeof assistantLanguages[number];
type ResponseStyle = typeof assistantResponseStyles[number];
export type LocalActivityKind = typeof assistantLocalActivityKinds[number];
export type LocalActivityStatus = typeof assistantLocalActivityStatuses[number];
export type LocalPreferencePatch = { language?: Language | null; responseStyle?: ResponseStyle | null };
export type LocalActivityEntry = { kind: LocalActivityKind; status: LocalActivityStatus; minute: number };
export type AssistantLocalState = {
  privacyMode: boolean;
  memoryEnabled: boolean;
  activityEnabled: boolean;
  preferences: { language: Language | null; responseStyle: ResponseStyle | null };
  activity: LocalActivityEntry[];
};

/** Exact text to review before using the OS share sheet; all values are allowlisted. */
export function formatRedactedActivity(state: AssistantLocalState): string | null {
  if (state.privacyMode || !state.activityEnabled || !state.activity.length) return null;
  const rows = state.activity.slice(-MAX_LOCAL_ACTIVITY).flatMap((entry) => {
    if (!belongs(assistantLocalActivityKinds, entry.kind) || !belongs(assistantLocalActivityStatuses, entry.status) ||
      !Number.isSafeInteger(entry.minute) || entry.minute < 0 || entry.minute * 60_000 > 8_640_000_000_000_000) return [];
    const date = new Date(entry.minute * 60_000).toISOString().split('T')[0];
    return [date + ' UTC | ' + entry.kind.replaceAll('_', ' ') + ' | ' + entry.status];
  });
  if (!rows.length) return null;
  return ['Arrow · Redacted activity', 'Each row: UTC date | activity category | result', ...rows].join('\n');
}

export type AssistantLocalMutation =
  | { kind: 'privacy'; enabled: boolean }
  | { kind: 'memory'; enabled: boolean }
  | { kind: 'activity'; enabled: boolean }
  | { kind: 'preferences'; patch: LocalPreferencePatch }
  | { kind: 'clear_activity' }
  | { kind: 'delete_activity'; index: number; expected: LocalActivityEntry };

export type AssistantLocalStore = {
  read(): Promise<string | null>;
  write(value: string): Promise<void>;
  erase(): Promise<void>;
};

const VERSION = 1;
// Even the largest valid compact record is below this cap; no raw strings are persisted.
const MAX_STORAGE_CHARS = 1536;
const emptyPreferences = () => ({ language: null, responseStyle: null });
export function defaultAssistantLocalState(): AssistantLocalState {
  return { privacyMode: true, memoryEnabled: false, activityEnabled: false, preferences: emptyPreferences(), activity: [] };
}

export class AssistantLocalDataError extends Error {}
const invalidStore = () => new AssistantLocalDataError('Saved privacy data could not be read. Retry, or erase it to reset this panel.');
const lockedMode = () => new AssistantLocalDataError('Turn Privacy mode off before enabling local storage.');
function belongs<T extends readonly string[]>(set: T, value: unknown): value is T[number] {
  return typeof value === 'string' && (set as readonly string[]).includes(value);
}
function hasShape(value: unknown, keys: string[]) {
  return value !== null && typeof value === 'object' && !Array.isArray(value)
    && Object.keys(value).length === keys.length && keys.every((key) => Object.hasOwn(value, key));
}
function recent(entries: LocalActivityEntry[], minute: number) {
  if (!Number.isSafeInteger(minute) || minute < 0) return [];
  return entries.filter((entry) => entry.minute <= minute && entry.minute > minute - LOCAL_ACTIVITY_RETENTION_MINUTES);
}

function readState(raw: string | null, minute: number): AssistantLocalState {
  if (raw === null) return defaultAssistantLocalState();
  if (typeof raw !== 'string' || raw.length > MAX_STORAGE_CHARS) throw invalidStore();
  try {
    const input = JSON.parse(raw);
    if (!hasShape(input, ['version', 'privacyMode', 'memoryEnabled', 'activityEnabled', 'preferences', 'activity'])
      || input.version !== VERSION || typeof input.privacyMode !== 'boolean'
      || typeof input.memoryEnabled !== 'boolean' || typeof input.activityEnabled !== 'boolean'
      || !hasShape(input.preferences, ['language', 'responseStyle'])
      || !Array.isArray(input.activity) || input.activity.length > MAX_LOCAL_ACTIVITY) throw invalidStore();
    const { language, responseStyle } = input.preferences;
    if (language !== null && !belongs(assistantLanguages, language)) throw invalidStore();
    if (responseStyle !== null && !belongs(assistantResponseStyles, responseStyle)) throw invalidStore();
    if (input.privacyMode && (input.memoryEnabled || input.activityEnabled)) throw invalidStore();
    if (!input.memoryEnabled && (language !== null || responseStyle !== null)) throw invalidStore();
    if (!input.activityEnabled && input.activity.length) throw invalidStore();
    const entries = input.activity.map((entry: LocalActivityEntry): LocalActivityEntry => {
      if (!hasShape(entry, ['kind', 'status', 'minute']) || !belongs(assistantLocalActivityKinds, entry.kind)
        || !belongs(assistantLocalActivityStatuses, entry.status) || !Number.isSafeInteger(entry.minute) || entry.minute < 0) {
        throw invalidStore();
      }
      return { kind: entry.kind, status: entry.status, minute: entry.minute };
    });
    return {
      privacyMode: input.privacyMode, memoryEnabled: input.memoryEnabled, activityEnabled: input.activityEnabled,
      preferences: { language, responseStyle }, activity: recent(entries, minute),
    };
  } catch {
    // Never surface device errors, parsed text, or arbitrary backend strings.
    throw invalidStore();
  }
}

function updatePreferences(state: AssistantLocalState, patch: LocalPreferencePatch): AssistantLocalState {
  if (state.privacyMode || !state.memoryEnabled) throw lockedMode();
  if (!patch || typeof patch !== 'object' || Array.isArray(patch)
    || Object.keys(patch).some((key) => key !== 'language' && key !== 'responseStyle')) {
    throw new AssistantLocalDataError('Choose a supported preference.');
  }
  const { language, responseStyle } = patch;
  if (Object.hasOwn(patch, 'language') && language !== null && !belongs(assistantLanguages, language)) {
    throw new AssistantLocalDataError('Choose a supported language.');
  }
  if (Object.hasOwn(patch, 'responseStyle') && responseStyle !== null && !belongs(assistantResponseStyles, responseStyle)) {
    throw new AssistantLocalDataError('Choose a supported response style.');
  }
  return {
    ...state, preferences: {
      language: language === undefined ? state.preferences.language : language,
      responseStyle: responseStyle === undefined ? state.preferences.responseStyle : responseStyle,
    },
  };
}

function updateState(state: AssistantLocalState, operation: AssistantLocalMutation): AssistantLocalState {
  if ('enabled' in operation && typeof operation.enabled !== 'boolean') {
    throw new AssistantLocalDataError('Choose a supported privacy setting.');
  }
  switch (operation.kind) {
    case 'privacy':
      return operation.enabled ? defaultAssistantLocalState() : { ...state, privacyMode: false };
    case 'memory':
      if (operation.enabled && state.privacyMode) throw lockedMode();
      return { ...state, memoryEnabled: operation.enabled, preferences: operation.enabled ? state.preferences : emptyPreferences() };
    case 'activity':
      if (operation.enabled && state.privacyMode) throw lockedMode();
      return { ...state, activityEnabled: operation.enabled, activity: operation.enabled ? state.activity : [] };
    case 'preferences':
      return updatePreferences(state, operation.patch);
    case 'clear_activity':
      return { ...state, activity: [] };
    case 'delete_activity': {
      const current = Number.isInteger(operation.index) ? state.activity[operation.index] : undefined;
      const expected = operation.expected;
      if (state.privacyMode || !state.activityEnabled || !current || !expected ||
        current.kind !== expected.kind || current.status !== expected.status || current.minute !== expected.minute) {
        throw new AssistantLocalDataError('This activity entry changed or expired. Refresh and try again.');
      }
      return { ...state, activity: state.activity.filter((_, index) => index !== operation.index) };
    }
    default:
      throw new AssistantLocalDataError('Choose a supported privacy setting.');
  }
}

/**
 * One repository per app process. Queue the opt-in read and any write together,
 * so an in-flight journal event cannot overwrite a completed clear/opt-out.
 */
export function createAssistantLocalData(store: AssistantLocalStore, now: () => number = () => Date.now()) {
  let pending: Promise<unknown> = Promise.resolve();
  const listenerSet = new Set<() => void>();
  const enqueue = <T>(operation: () => Promise<T>): Promise<T> => {
    const next = pending.then(operation);
    pending = next.catch(() => {});
    return next;
  };
  function notify() {
    for (const listener of listenerSet) {
      try { listener(); } catch { /* UI failure must not turn a successful write into a failure. */ }
    }
  }

  const minute = () => Math.floor(now() / 60_000);
  async function stored(at: number) {
    try { return readState(await store.read(), at); } catch { throw invalidStore(); }
  }
  async function persist(state: AssistantLocalState) {
    const encoded = JSON.stringify({ version: VERSION, ...state });
    try {
      if (encoded.length > MAX_STORAGE_CHARS) throw new Error();
      await store.write(encoded);
    } catch {
      throw new AssistantLocalDataError('Could not update local privacy data. Try again.');
    }
    notify();
    return state;
  }
  return {
    load: () => enqueue(() => stored(minute())),
    mutate: (operation: AssistantLocalMutation) => enqueue(async () => {
      // Turning Privacy mode on is also a fail-closed recovery path.
      if (operation.kind === 'privacy' && operation.enabled === true) return persist(defaultAssistantLocalState());
      return persist(updateState(await stored(minute()), operation));
    }),
    erase: () => enqueue(async () => {
      try { await store.erase(); } catch { throw new AssistantLocalDataError('Could not erase local privacy data. Try again.'); }
      notify();
      return defaultAssistantLocalState();
    }),
    record: (kind: LocalActivityKind, status: LocalActivityStatus): Promise<boolean> => enqueue(async () => {
      if (!belongs(assistantLocalActivityKinds, kind) || !belongs(assistantLocalActivityStatuses, status)) return false;
      const at = minute();
      if (!Number.isSafeInteger(at) || at < 0) return false;
      try {
        const state = await stored(at);
        if (state.privacyMode || !state.activityEnabled) return false;
        const next = [...state.activity, { kind, status, minute: at }].slice(-MAX_LOCAL_ACTIVITY);
        await persist({ ...state, activity: next });
        return true;
      } catch {
        return false;
      }
    }),
    subscribe: (listener: () => void) => {
      listenerSet.add(listener);
      return () => { listenerSet.delete(listener); };
    },
  };
}
