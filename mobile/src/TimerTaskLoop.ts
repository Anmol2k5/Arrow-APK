// Only a local, in-memory countdown. No model input, external launch, or OS action.
export const TIMER_CHOICES = Object.freeze([10, 30, 60] as const);
export const TIMER_TASK_MS = 120_000;
export const TIMER_EVIDENCE_MS = 8_000;
const MAX_HISTORY = 8;

type Duration = typeof TIMER_CHOICES[number];
export type TimerStep = 'preview-start' | 'started' | 'paused' | 'fresh-read' | 'resumed'
  | 'ready-to-verify' | 'elapsed-verified' | 'stopped' | 'expired' | 'evidence-expired';
type Base = Readonly<{ revision: number; now: number; history: readonly TimerStep[] }>;
type Plan = Base & Readonly<{ seconds: Duration; deadline: number }>;
export type TimerState =
  | (Base & { phase: 'idle' | 'expired' | 'stopped' })
  | (Plan & { phase: 'preview' })
  | (Plan & { phase: 'counting' | 'ready-to-verify'; finishAt: number })
  | (Plan & { phase: 'paused'; remaining: number })
  | (Plan & { phase: 'resume-preview'; remaining: number; freshUntil: number })
  | (Plan & { phase: 'verified' });
export type TimerEvent =
  | { type: 'choose'; now: number; seconds: unknown }
  | { type: 'tick' | 'blur' | 'stop'; now: number }
  | { type: 'start' | 'pause' | 'inspect' | 'resume' | 'verify'; now: number; revision: number };

export const INITIAL_TIMER_TASK: TimerState = Object.freeze({
  phase: 'idle', revision: 0, now: 0, history: Object.freeze([]),
});
function append(history: readonly TimerStep[], step: TimerStep) {
  return Object.freeze([...history, step].slice(-MAX_HISTORY));
}

function end(state: TimerState, now: number, phase: 'stopped' | 'expired'): TimerState {
  return Object.freeze({ phase, revision: state.revision + 1, now, history: append(state.history, phase) });
}
function active(state: TimerState): state is Extract<TimerState, { deadline: number }> {
  return 'deadline' in state && state.phase !== 'verified';
}

export function timerMilliseconds(state: TimerState): number {
  if (state.phase === 'counting') return Math.max(0, state.finishAt - state.now);
  if (state.phase === 'paused' || state.phase === 'resume-preview') return state.remaining;
  if (state.phase === 'preview') return state.seconds * 1000;
  return 0;
}

export function reduceTimerTask(state: TimerState, event: TimerEvent): TimerState {
  const { now } = event;
  const revision = state.revision + 1;
  if (event.type === 'stop') return end(state, Number.isFinite(now) && now >= state.now ? now : state.now, 'stopped');
  if (!Number.isFinite(now) || now < state.now || now > Number.MAX_SAFE_INTEGER - TIMER_TASK_MS) {
    return active(state) ? end(state, state.now, 'expired') : state;
  }
  if (active(state) && now >= state.deadline) return end(state, now, 'expired');
  if (event.type === 'choose') {
    if (active(state) || (event.seconds !== 10 && event.seconds !== 30 && event.seconds !== 60)) return state;
    return Object.freeze({ phase: 'preview', revision, now, history: append([], 'preview-start'),
      seconds: event.seconds, deadline: now + TIMER_TASK_MS });
  }
  if (event.type === 'blur' && state.phase === 'preview') return end(state, now, 'stopped');
  if (state.phase === 'resume-preview' && (event.type === 'blur' || now >= state.freshUntil)) {
    const { freshUntil: _discard, ...rest } = state;
    return Object.freeze({ ...rest, phase: 'paused', revision, now, history: append(state.history, 'evidence-expired') });
  }
  if ('revision' in event && event.revision !== state.revision) return state;
  if (state.phase === 'preview' && event.type === 'start' && now + state.seconds * 1000 < state.deadline) {
    return Object.freeze({ ...state, phase: 'counting', revision, now, finishAt: now + state.seconds * 1000,
      history: append(state.history, 'started') });
  }
  if (state.phase === 'counting') {
    const remaining = Math.max(0, state.finishAt - now);
    if (!remaining) return Object.freeze({ ...state, phase: 'ready-to-verify', revision, now,
      history: append(state.history, 'ready-to-verify') });
    if (event.type === 'pause' || event.type === 'blur') {
      const { finishAt: _discard, ...rest } = state;
      return Object.freeze({ ...rest, phase: 'paused', revision, now, remaining,
        history: append(state.history, 'paused') });
    }
    if (event.type === 'tick') return Object.freeze({ ...state, now });
  }
  if (state.phase === 'paused' && event.type === 'inspect' && now + state.remaining < state.deadline) {
    return Object.freeze({ ...state, phase: 'resume-preview', revision, now, freshUntil: now + TIMER_EVIDENCE_MS,
      history: append(state.history, 'fresh-read') });
  }
  if (state.phase === 'resume-preview' && event.type === 'resume' && now + state.remaining < state.deadline) {
    const { freshUntil: _expired, remaining, ...rest } = state;
    return Object.freeze({ ...rest, phase: 'counting', revision, now, finishAt: now + remaining,
      history: append(state.history, 'resumed') });
  }
  if (state.phase === 'ready-to-verify' && event.type === 'verify' && now >= state.finishAt) {
    const { finishAt: _discard, ...rest } = state;
    return Object.freeze({ ...rest, phase: 'verified', revision, now, history: append(state.history, 'elapsed-verified') });
  }
  return state;
}
