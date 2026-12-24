import { pickedApp, type PickedApp } from './phoneCommandCore.ts';

export const AGENT_STEPS = 6;
export const AGENT_INPUT_LIMIT = 80;
export const AGENT_REVIEW_MS = 30_000;
export type AgentStep = Readonly<{
  verb: 'tap' | 'type' | 'forward' | 'backward';
  label: string;
  text: string;
}>;
export type AgentMode = 'guide' | 'assist' | 'automatic';
export type AgentReview = Readonly<{
  app: PickedApp;
  mode: AgentMode;
  steps: readonly AgentStep[];
  started: number;
}>;

const unsafe = /[\p{Cc}\p{Cf}\p{Cs}\p{Zl}\p{Zp}]/u;
const secret = /(?:\b(?:otp|password|passcode|pin|cvv|token|secret|bearer)\b|sk-|gh[pousr]_|github_pat_|\p{N}{4}|[\w-]{24,})/iu;
const plain = (v:unknown, max:number): v is string =>
  typeof v === 'string' && !!v && v.length <= max && v.trim() === v && !unsafe.test(v) && !secret.test(v);

// Construct a fresh inert value. An empty plan enters manual discovery only.
export function agentStep(value:unknown): AgentStep|null {
  if (!value || typeof value !== 'object' || Array.isArray(value) || Reflect.ownKeys(value).length !== 3) return null;
  const {verb,label,text} = Object.getOwnPropertyDescriptors(value);
  const v:unknown = verb?.value, l:unknown = label?.value, t:unknown = text?.value;
  if (v === 'tap' && plain(l,AGENT_INPUT_LIMIT) && t === '') return Object.freeze({verb:v,label:l,text:t});
  if (v === 'type' && l === 'Search' && plain(t,AGENT_INPUT_LIMIT) && /^[\p{L}\p{M}\p{N} .,+'&()-]+$/u.test(t) && !/\.[a-z]{2,}\b/i.test(t))
    return Object.freeze({verb:v,label:l,text:t});
  if ((v === 'forward' || v === 'backward') && l === '' && t === '')
    return Object.freeze({verb:v,label:l,text:t});
  return null;
}

export function describeStep(step:AgentStep): string {
  switch (step.verb) {
    case 'tap': return 'Tap “'+step.label+'”';
    case 'type': return 'Enter “'+step.text+'” in Search';
    case 'forward': return 'Scroll forward';
    case 'backward': return 'Scroll backward';
  }
}

export function reviewAgentPlan(rawApp:unknown, rows:unknown, now:number, mode:unknown='assist'): AgentReview|null {
  const app = pickedApp(rawApp);
  if ((mode!=='assist' && mode!=='guide' && mode!=='automatic') || !app || unsafe.test(app.label) || !Array.isArray(rows) || (mode==="automatic" && !rows.length) || rows.length > AGENT_STEPS || !Number.isFinite(now) || now < 0) return null;
  const steps:AgentStep[] = [];
  for (const row of rows) {
    const step = agentStep(row);
    if (!step) return null;
    steps.push(step);
  }
  const review = Object.freeze({app:Object.freeze(app),mode,steps:Object.freeze(steps),started:now});
  issuedReview.add(review);
  return review;
}

const issuedReview = new WeakSet<AgentReview>();
const consumedReview = new WeakSet<AgentReview>();

export function agentLaunch(review:AgentReview, current:AgentReview|null, now:number) {
  const elapsed = now - review.started;
  if (review !== current || !issuedReview.has(review) || consumedReview.has(review) || !Number.isFinite(elapsed) || elapsed < 0 || elapsed >= AGENT_REVIEW_MS) return null;
  consumedReview.add(review);
  return {id:review.app.id,mode:review.mode,stepsJson:JSON.stringify(review.steps)};
}
