import {editOrganizer,organizerDay,validateOrganizer,type Organizer,type OrganizerMutation} from './organizerCore.ts';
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
/** Selected and typed by the user. Never derived from chats, models or screen content. */
export const memorySlots = ['name', 'preferred_app', 'summary', 'favorite_skill', 'fact_1', 'fact_2', 'fact_3', 'fact_4', 'preferred_language', 'preferred_voice', 'learning_level', 'approved_routine', 'saved_shortcut'] as const;
export type MemorySlot = typeof memorySlots[number];
export type MemoryCards = Partial<Record<MemorySlot, string>>;
export const MAX_MEMORY_TEXT = 160;
export const memorySlotLabels: Record<MemorySlot, string> = {
  name: 'What to call me', preferred_app: 'Preferred application', summary: 'Conversation note',
  favorite_skill: 'Favorite skill', fact_1: 'Personal note 1', fact_2: 'Personal note 2',
  fact_3: 'Personal note 3', fact_4: 'Personal note 4',
  preferred_language: 'Preferred language', preferred_voice: 'Preferred voice',
  learning_level: 'Learning level', approved_routine: 'Routine note', saved_shortcut: 'Shortcut note',
};
export type MusicApp = 'youtube' | 'spotify';
export type LocalPreferencePatch = { language?: Language | null; responseStyle?: ResponseStyle | null; musicApp?: MusicApp | null };
export type LocalActivityEntry = { kind: LocalActivityKind; status: LocalActivityStatus; minute: number };
export type AssistantLocalState = {
  privacyMode: boolean;
  memoryEnabled: boolean;
  activityEnabled: boolean;
  preferences: { language: Language | null; responseStyle: ResponseStyle | null; musicApp?:MusicApp };
  activity: LocalActivityEntry[];
  memoryCards?: MemoryCards;
  organizer?: Organizer;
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
  | { kind: 'memory_card'; slot: MemorySlot; expected: string | null; value: string | null }
  | { kind:'restore_empty_cards'; cards:MemoryCards }
  | { kind: 'clear_activity' }
  | { kind: 'delete_activity'; index: number; expected: LocalActivityEntry }
  | OrganizerMutation;

export type AssistantLocalStore = {
  read(): Promise<string | null>;
  write(value: string): Promise<void>;
  erase(): Promise<void>;
};

const VERSION = 2;
// V2 adds eight bounded, opt-in cards to the same serialized privacy transaction.
const MAX_STORAGE_CHARS = 5_500;
const unsafeCard = /[\u0000-\u001f\u007f-\u009f\u202a-\u202e\u2066-\u2069\ud800-\udfff]|-----BEGIN .{0,32}PRIVATE KEY|\b(?:Bearer\s+\S{10,}|sk-(?:proj-|ant-)?[A-Za-z0-9_-]{12,}|AIza[A-Za-z0-9_-]{26,}|gh[pousr]_[A-Za-z0-9_]{14,}|github_pat_[A-Za-z0-9_]{12,})|(?:password|passcode|\bpin|\botp|api[_ -]?key|access[_ -]?token)\s*[:=]\s*\S+/iu;
export function cleanMemoryText(input: unknown): string {
  if (typeof input !== 'string' || input.length > MAX_MEMORY_TEXT || !input.trim() || unsafeCard.test(input))
    throw new AssistantLocalDataError('Use one short line without credentials or control characters.');
  return input.trim();
}
/** Local-only relevance lookup; no prompt construction, network access or action dispatch. */
export function searchMemory(state: AssistantLocalState, query: string): {slot: MemorySlot; value: string}[] {
  if (state.privacyMode || !state.memoryEnabled) return [];
  const terms = query.trim().slice(0, 100).toLowerCase().split(/\s+/u).filter(Boolean);
  return memorySlots.flatMap(slot => {
    const value = state.memoryCards?.[slot];
    const text = (memorySlotLabels[slot] + ' ' + (value ?? '')).toLowerCase();
    return value && terms.every(term => text.includes(term)) ? [{slot, value}] : [];
  });
}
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
    const fields = ['version', 'privacyMode', 'memoryEnabled', 'activityEnabled', 'preferences', 'activity'];
    const legacy = input?.version === 1 && hasShape(input, fields);
    const current = input?.version === VERSION && (hasShape(input, fields) || hasShape(input, [...fields, 'memoryCards']));
    const withOrganizer=input?.version===3&&(hasShape(input,[...fields,'organizer'])||hasShape(input,[...fields,'memoryCards','organizer']));
    if (!(legacy || current || withOrganizer) || typeof input.privacyMode !== 'boolean'
      || typeof input.memoryEnabled !== 'boolean' || typeof input.activityEnabled !== 'boolean'
      || !(hasShape(input.preferences, ['language', 'responseStyle']) || (input.version !== 1 && hasShape(input.preferences,['language','responseStyle','musicApp'])))
      || !Array.isArray(input.activity) || input.activity.length > MAX_LOCAL_ACTIVITY) throw invalidStore();
    const { language, responseStyle, musicApp } = input.preferences;
    if ('musicApp' in input.preferences && (!input.memoryEnabled || (musicApp!=='spotify' && musicApp!=='youtube'))) throw invalidStore();
    if (language !== null && !belongs(assistantLanguages, language)) throw invalidStore();
    if (responseStyle !== null && !belongs(assistantResponseStyles, responseStyle)) throw invalidStore();
    if (input.privacyMode && (input.memoryEnabled || input.activityEnabled)) throw invalidStore();
    if (!input.memoryEnabled && (language !== null || responseStyle !== null)) throw invalidStore();
    if (!input.activityEnabled && input.activity.length) throw invalidStore();
    const cards: MemoryCards = {};
    if ('memoryCards' in input) {
      if (input.privacyMode || !input.memoryEnabled || !input.memoryCards || typeof input.memoryCards !== 'object'
        || Array.isArray(input.memoryCards)) throw invalidStore();
      for (const [key, value] of Object.entries(input.memoryCards)) {
        if (!belongs(memorySlots, key) || cleanMemoryText(value) !== value) throw invalidStore();
        cards[key] = value as string;
      }
    }
    const organizer=withOrganizer?validateOrganizer(input.organizer,cleanMemoryText):undefined;
    if(organizer&&(input.privacyMode||!input.memoryEnabled))throw invalidStore();
    const entries = input.activity.map((entry: LocalActivityEntry): LocalActivityEntry => {
      if (!hasShape(entry, ['kind', 'status', 'minute']) || !belongs(assistantLocalActivityKinds, entry.kind)
        || !belongs(assistantLocalActivityStatuses, entry.status) || !Number.isSafeInteger(entry.minute) || entry.minute < 0) {
        throw invalidStore();
      }
      return { kind: entry.kind, status: entry.status, minute: entry.minute };
    });
    return {
      privacyMode: input.privacyMode, memoryEnabled: input.memoryEnabled, activityEnabled: input.activityEnabled,
      preferences: { language, responseStyle, ...(musicApp?{musicApp}:{}) }, activity: recent(entries, minute),
      ...(Object.keys(cards).length ? { memoryCards: cards } : {}),
      ...(organizer?{organizer}:{}),
    };
  } catch {
    // Never surface device errors, parsed text, or arbitrary backend strings.
    throw invalidStore();
  }
}

function updatePreferences(state: AssistantLocalState, patch: LocalPreferencePatch): AssistantLocalState {
  if (state.privacyMode || !state.memoryEnabled) throw lockedMode();
  if (!patch || typeof patch !== 'object' || Array.isArray(patch)
    || Object.keys(patch).some((key) => key !== 'language' && key !== 'responseStyle' && key !== 'musicApp')) {
    throw new AssistantLocalDataError('Choose a supported preference.');
  }
  const { language, responseStyle } = patch;
  if (Object.hasOwn(patch,'musicApp') && patch.musicApp!==null && patch.musicApp!=='spotify' && patch.musicApp!=='youtube')
    throw new AssistantLocalDataError('Choose a supported music application.');
  const musicApp = Object.hasOwn(patch,'musicApp') ? patch.musicApp : state.preferences.musicApp;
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
      ...(musicApp?{musicApp}:{}),
    },
  };
}

function updateState(state: AssistantLocalState, operation: AssistantLocalMutation, day:string): AssistantLocalState {
  if ('enabled' in operation && typeof operation.enabled !== 'boolean') {
    throw new AssistantLocalDataError('Choose a supported privacy setting.');
  }
  switch (operation.kind) {
    case 'privacy':
      return operation.enabled ? defaultAssistantLocalState() : { ...state, privacyMode: false };
    case 'memory': {
      if (operation.enabled && state.privacyMode) throw lockedMode();
      if (operation.enabled) return {...state, memoryEnabled: true};
      const { memoryCards: _discard, organizer: _organizer, ...remainder } = state;
      return { ...remainder, memoryEnabled: false, preferences: emptyPreferences() };
    }
    case 'organizer': case 'organizer_add': case 'organizer_update': case 'organizer_done': case 'organizer_remove': {
      if(state.privacyMode||!state.memoryEnabled)throw lockedMode();
      try{const organizer=editOrganizer(state.organizer,operation,cleanMemoryText,day);
        if(organizer)return {...state,organizer};
        const {organizer:_discard,...rest}=state;return rest;
      }catch(e){throw new AssistantLocalDataError(e instanceof Error?e.message:'Organizer update unavailable.');}
    }
    case 'memory_card': {
      if (state.privacyMode || !state.memoryEnabled) throw lockedMode();
      if (!belongs(memorySlots, operation.slot)) throw new AssistantLocalDataError('Choose a supported card.');
      if ((state.memoryCards?.[operation.slot] ?? null) !== operation.expected)
        throw new AssistantLocalDataError('This card changed. Reopen it before making changes.');
      const cards = {...state.memoryCards};
      if (operation.value === null) delete cards[operation.slot];
      else cards[operation.slot] = cleanMemoryText(operation.value);
      if (Object.keys(cards).length) return {...state, memoryCards: cards};
      const { memoryCards: _discard, ...without } = state;
      return without;
    }
    case 'restore_empty_cards': {
      if(state.privacyMode||!state.memoryEnabled||Object.keys(state.memoryCards??{}).length)throw lockedMode();
      const cards:MemoryCards={};
      for(const [k,v] of Object.entries(operation.cards)){
        if(!belongs(memorySlots,k)||cleanMemoryText(v)!==v)throw invalidStore();
        cards[k]=v;
      }
      if(!Object.keys(cards).length)throw invalidStore();
      return {...state,memoryCards:cards};
    }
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
    const encoded = JSON.stringify({ version: state.organizer?3:VERSION, ...state });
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
      return persist(updateState(await stored(minute()), operation, operation.kind==='organizer_done'?organizerDay(new Date(now())):'' ));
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
