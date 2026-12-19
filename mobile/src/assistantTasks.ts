/**
 * In-app guide coordinator. It never opens apps, dispatches input, calls a provider,
 * or treats screen/model text as consent. Call confirm/verifyFinished only from
 * the matching, explicit local user buttons. Nothing in this module is persisted.
 */
export const ASSISTANT_TASK_LIMITS = Object.freeze({
  taskMs: 120_000,
  observationMs: 20_000,
  maxSteps: 8,
  maxObservations: 24,
  maxEvents: 32,
});

const SCOPE_REGION_IDS = Object.freeze({
  'bluetooth-settings': Object.freeze(['pair_new_device', 'bluetooth', 'connected_devices'] as const),
  'phone-guide': Object.freeze(['selected_region'] as const),
  'device-lab': Object.freeze(['fixture_target'] as const),
});

export type AssistantTaskScope = keyof typeof SCOPE_REGION_IDS;
export type AssistantTaskRegionId = (typeof SCOPE_REGION_IDS)[AssistantTaskScope][number];
export type AssistantTaskBounds = Readonly<{ left: number; top: number; right: number; bottom: number }>;
export type AssistantTaskRegion = Readonly<{ id: AssistantTaskRegionId; box: AssistantTaskBounds }>;
export type AssistantTaskPhase = 'idle' | 'waiting-observation' | 'ready' | 'awaiting-human' | 'finished' | 'stopped' | 'expired';
export type AssistantTaskOutcome = 'done' | 'not-done';
export type AssistantTaskStep = Readonly<
  { kind: 'highlight'; regionId: AssistantTaskRegionId } | { kind: 'ask-user' } | { kind: 'finish' }
>;
export type AssistantTaskObservationTicket = Readonly<{
  epoch: number;
  scope: AssistantTaskScope;
  sequence: number;
}>;
export type AssistantTaskPreview = Readonly<{
  epoch: number;
  scope: AssistantTaskScope;
  observationId: string;
  sequence: number;
  step: AssistantTaskStep;
}>;
export type AssistantTaskGuidance = Readonly<
  { kind: 'highlight'; observationId: string; region: AssistantTaskRegion }
  | { kind: 'ask-user'; observationId: string; question: string }
>;
export type AssistantTaskFinish = Readonly<{ kind: 'finished'; outcome: AssistantTaskOutcome }>;
type Observation = Readonly<{ id: string; scope: AssistantTaskScope; regions: readonly AssistantTaskRegion[] }>;
type TaskEventKind = 'started' | 'observation-requested' | 'observation-ready' | 'observation-expired' | 'previewed'
  | 'highlight-confirmed' | 'question-confirmed' | 'finished-done' | 'finished-not-done' | 'stopped' | 'expired' | 'step-repeated';
type PermissionlessGuideEvent = Readonly<{ kind: TaskEventKind; summary: string }>;
export type AssistantTaskState = Readonly<{
  epoch: number;
  mode: 'guide';
  scope: AssistantTaskScope | null;
  phase: AssistantTaskPhase;
  observation: Observation | null;
  preview: AssistantTaskPreview | null;
  guidance: AssistantTaskGuidance | null;
  outcome: AssistantTaskOutcome | null;
  steps: number;
  remainingSteps: number;
  events: readonly PermissionlessGuideEvent[];
}>;

const summaries: Readonly<Record<TaskEventKind, string>> = Object.freeze({
  started: 'Started local guide.',
  'observation-requested': 'Waiting for a new observation.',
  'observation-ready': 'Accepted a fresh local observation.',
  'observation-expired': 'Observation expired; cleared its guidance.',
  previewed: 'Waiting for your confirmation.',
  'highlight-confirmed': 'Highlighted the approved region in Arrow only.',
  'question-confirmed': 'Asked for human verification.',
  'finished-done': 'You marked this guide complete.',
  'finished-not-done': 'You marked this guide not completed.',
  stopped: 'Stopped; old observations and approvals no longer apply.',
  expired: 'Guide expired; cleared its observations and approvals.',
  'step-repeated': 'Skipped a repeated guidance step.',
});

const scopeQuestion: Readonly<Record<AssistantTaskScope, string>> = Object.freeze({
  'bluetooth-settings': 'Did you find the Bluetooth pairing control yourself?',
  'phone-guide': 'Did you find the control in the screenshot yourself?',
  'device-lab': 'Did you locate the highlighted demo control yourself?',
});
const EPSILON = 1e-6;
const safeOpaqueId = /^[A-Za-z0-9][A-Za-z0-9:_-]{0,95}$/;

function scopeOf(value: unknown): AssistantTaskScope | null {
  return value === 'bluetooth-settings' || value === 'phone-guide' || value === 'device-lab' ? value : null;
}

function opaqueId(value: unknown): string | null {
  return typeof value === 'string' && safeOpaqueId.test(value) ? value : null;
}

function exactRecord(value: unknown, keys: readonly string[]): Record<string, unknown> | null {
  if (value === null || typeof value !== 'object' || Array.isArray(value)) return null;
  try {
    const proto: unknown = Object.getPrototypeOf(value);
    if (proto !== null && proto !== Object.prototype) return null;
    const own = Reflect.ownKeys(value);
    if (own.length !== keys.length) return null;
    const copy: Record<string, unknown> = Object.create(null) as Record<string, unknown>;
    for (const key of keys) {
      const field = Object.getOwnPropertyDescriptor(value, key);
      if (!field || !field.enumerable || !Object.prototype.hasOwnProperty.call(field, 'value')) return null;
      copy[key] = field.value;
    }
    return copy;
  } catch {
    return null;
  }
}

function regionId(scope: AssistantTaskScope, value: unknown): AssistantTaskRegionId | null {
  const regionIds: readonly string[] = SCOPE_REGION_IDS[scope];
  return typeof value === 'string' && regionIds.includes(value) ? value as AssistantTaskRegionId : null;
}

function decodeBounds(value: unknown): AssistantTaskBounds | null {
  const r = exactRecord(value, ['left', 'top', 'right', 'bottom']);
  if (!r) return null;
  const { left, top, right, bottom } = r;
  if (typeof left !== 'number' || typeof top !== 'number' || typeof right !== 'number' || typeof bottom !== 'number'
    || ![left, top, right, bottom].every(Number.isFinite)
    || left < 0 || top < 0 || right > 1 || bottom > 1 || right - left < EPSILON || bottom - top < EPSILON) return null;
  return Object.freeze({ left, top, right, bottom });
}

function decodeObservation(value: unknown, scope: AssistantTaskScope): Observation | null {
  const r = exactRecord(value, ['id', 'scope', 'regions']);
  const id = opaqueId(r?.id);
  if (!r || !id || r.scope !== scope || !Array.isArray(r.regions) || r.regions.length > SCOPE_REGION_IDS[scope].length) return null;
  const regions: AssistantTaskRegion[] = [];
  for (const raw of r.regions) {
    const region = exactRecord(raw, ['id', 'box']);
    const known = regionId(scope, region?.id);
    const box = decodeBounds(region?.box);
    // Reject ambiguity, unknown or malformed regions rather than silently choosing a subset.
    if (!known || !box || regions.some((seen) => seen.id === known)) return null;
    regions.push(Object.freeze({ id: known, box }));
  }
  return Object.freeze({ id, scope, regions: Object.freeze(regions) });
}

function decodeStep(value: unknown, scope: AssistantTaskScope): AssistantTaskStep | null {
  const intent = exactRecord(value, ['kind']);
  if (intent?.kind === 'ask-user' || intent?.kind === 'finish') return Object.freeze({ kind: intent.kind });
  const highlight = exactRecord(value, ['kind', 'regionId']);
  const id = regionId(scope, highlight?.regionId);
  return highlight?.kind === 'highlight' && id ? Object.freeze({ kind: 'highlight', regionId: id }) : null;
}

function repeatKey(step: AssistantTaskStep, region?: AssistantTaskRegion): string | null {
  if (step.kind === 'ask-user') return 'asking-once';
  if (step.kind !== 'highlight' || !region) return null;
  const { left, right, top, bottom } = region.box;
  return [region.id, ...[left, top, right, bottom].map((value) => Math.round(value * 100))].join(':');
}

export function createAssistantTaskCoordinator(now: () => number = () => performance.now()) {
  let epoch = 0;
  let sequence = 0;
  let steps = 0;
  let scope: AssistantTaskScope | null = null;
  let phase: AssistantTaskPhase = 'idle';
  let due = 0;
  let frameDue = 0;
  let lastTime = -Infinity;
  let observation: Observation | null = null;
  let preview: AssistantTaskPreview | null = null;
  let guidance: AssistantTaskGuidance | null = null;
  let outcome: AssistantTaskOutcome | null = null;
  let outstanding: { ticket: AssistantTaskObservationTicket; expectedId: string | null } | null = null;
  const acceptedIds = new Set<string>();
  const confirmedSteps = new Set<string>();
  const events: PermissionlessGuideEvent[] = [];

  function record(kind: TaskEventKind) {
    // Do not log observation IDs, bounds, packages, prompts, user identifiers, or text.
    if (events.at(-1)?.kind === kind && kind === 'step-repeated') return;
    if (events.length === ASSISTANT_TASK_LIMITS.maxEvents) events.shift();
    events.push(Object.freeze({ kind, summary: summaries[kind] }));
  }

  function clearFrame() {
    outstanding = null;
    observation = null;
    preview = null;
    guidance = null;
    frameDue = 0;
  }

  function active() {
    return phase === 'waiting-observation' || phase === 'ready' || phase === 'awaiting-human';
  }

  function terminate(next: 'stopped' | 'expired') {
    clearFrame();
    acceptedIds.clear();
    confirmedSteps.clear();
    phase = next;
    record(next);
  }

  function checkTime(): number | null {
    let at: number;
    try { at = now(); } catch { at = NaN; }
    if (!Number.isFinite(at) || at < 0 || at < lastTime) {
      if (active()) terminate('expired');
      return null;
    }
    lastTime = at;
    if (active() && at >= due) {
      terminate('expired');
      return null;
    }
    if (active() && observation && at >= frameDue) {
      clearFrame();
      phase = 'waiting-observation';
      record('observation-expired');
    }
    return at;
  }

  function state(): AssistantTaskState {
    return Object.freeze({
      epoch, mode: 'guide', scope, phase, observation, preview, guidance, outcome, steps,
      remainingSteps: ASSISTANT_TASK_LIMITS.maxSteps - steps,
      events: Object.freeze([...events]),
    });
  }

  function start(requestedScope: unknown): AssistantTaskState {
    const nextScope = scopeOf(requestedScope);
    let at = checkTime();
    if (!nextScope) return state();
    // An explicit new local start may follow a task deadline. Re-read its monotonic time.
    if (at === null && phase === 'expired') at = checkTime();
    if (at === null || !Number.isSafeInteger(epoch + 1) || !Number.isFinite(at + ASSISTANT_TASK_LIMITS.taskMs)) return state();
    epoch += 1;
    sequence = 0;
    steps = 0;
    scope = nextScope;
    phase = 'waiting-observation';
    due = at + ASSISTANT_TASK_LIMITS.taskMs;
    clearFrame();
    outcome = null;
    acceptedIds.clear();
    confirmedSteps.clear();
    events.length = 0;
    record('started');
    return state();
  }

  function requestObservation(taskEpoch: number, expectedObservationId?: string): AssistantTaskObservationTicket | null {
    if (checkTime() === null || !active() || taskEpoch !== epoch || !scope
      || acceptedIds.size >= ASSISTANT_TASK_LIMITS.maxObservations
      || !Number.isSafeInteger(sequence + 1)) return null;
    const expectedId = opaqueId(expectedObservationId);
    if (expectedObservationId !== undefined && (!expectedId || acceptedIds.has(expectedId))) return null;
    clearFrame();
    phase = 'waiting-observation';
    const ticket = Object.freeze({ epoch, scope, sequence: ++sequence });
    outstanding = { ticket, expectedId };
    record('observation-requested');
    return ticket;
  }

  function observe(ticket: AssistantTaskObservationTicket, input: unknown): boolean {
    const at = checkTime();
    if (at === null || !outstanding || outstanding.ticket !== ticket || !active() || !scope) return false;
    const expectedId = outstanding.expectedId;
    outstanding = null; // A malformed or stale callback must not be replayed with new content.
    const next = decodeObservation(input, scope);
    if (!next || acceptedIds.has(next.id) || (expectedId !== null && expectedId !== next.id)) return false;
    acceptedIds.add(next.id);
    observation = next;
    frameDue = Math.min(due, at + ASSISTANT_TASK_LIMITS.observationMs);
    phase = 'ready';
    record('observation-ready');
    return true;
  }

  function propose(taskEpoch: number, observationId: string, candidate: unknown): AssistantTaskPreview | null {
    if (checkTime() === null || phase !== 'ready' || taskEpoch !== epoch || !scope || !observation
      || observation.id !== observationId || !Number.isSafeInteger(sequence + 1)) return null;
    const step = decodeStep(candidate, scope);
    if (!step || (step.kind === 'finish' ? steps === 0 : steps >= ASSISTANT_TASK_LIMITS.maxSteps)) return null;
    const region = step.kind === 'highlight' ? observation.regions.find((item) => item.id === step.regionId) : undefined;
    if (step.kind === 'highlight' && !region) return null;
    const key = repeatKey(step, region);
    if (key !== null && confirmedSteps.has(key)) {
      record('step-repeated');
      return null;
    }
    guidance = null;
    preview = Object.freeze({ epoch, scope, observationId, sequence: ++sequence, step });
    phase = 'awaiting-human';
    record('previewed');
    return preview;
  }

  function ownsPreview(candidate: AssistantTaskPreview): boolean {
    return checkTime() !== null && phase === 'awaiting-human' && preview !== null && preview === candidate
      && observation?.id === candidate.observationId && scope === candidate.scope && candidate.epoch === epoch;
  }

  function dismiss(candidate: AssistantTaskPreview): boolean {
    if (!ownsPreview(candidate)) return false;
    preview = null;
    phase = 'ready';
    return true;
  }

  function confirm(candidate: AssistantTaskPreview): AssistantTaskGuidance | null {
    if (!ownsPreview(candidate) || !observation || !scope || candidate.step.kind === 'finish'
      || steps >= ASSISTANT_TASK_LIMITS.maxSteps) return null;
    const step = candidate.step;
    const region = step.kind === 'highlight' ? observation.regions.find((item) => item.id === step.regionId) : undefined;
    const key = repeatKey(step, region);
    if (key === null || confirmedSteps.has(key)) return null;
    preview = null; // Consume the actual local preview before displaying guidance.
    confirmedSteps.add(key);
    steps += 1;
    phase = 'ready';
    guidance = region ? Object.freeze({ kind: 'highlight', observationId: observation.id, region })
      : Object.freeze({ kind: 'ask-user', observationId: observation.id, question: scopeQuestion[scope] });
    record(region ? 'highlight-confirmed' : 'question-confirmed');
    return guidance;
  }

  function verifyFinished(candidate: AssistantTaskPreview, humanOutcome: unknown): AssistantTaskFinish | null {
    if (!ownsPreview(candidate) || candidate.step.kind !== 'finish'
      || (humanOutcome !== 'done' && humanOutcome !== 'not-done')) return null;
    clearFrame();
    acceptedIds.clear();
    confirmedSteps.clear();
    outcome = humanOutcome;
    phase = 'finished';
    record(humanOutcome === 'done' ? 'finished-done' : 'finished-not-done');
    return Object.freeze({ kind: 'finished', outcome: humanOutcome });
  }

  function stop(taskEpoch: number): boolean {
    checkTime();
    if (!active() || taskEpoch !== epoch) return false;
    terminate('stopped');
    return true;
  }

  function snapshot(): AssistantTaskState {
    checkTime();
    return state();
  }

  return Object.freeze({ start, requestObservation, observe, propose, confirm, verifyFinished, dismiss, stop, snapshot });
}
