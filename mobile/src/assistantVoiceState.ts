export const SPEECH_RATES = [0.85, 1, 1.2] as const;
export type SpeechRate = (typeof SPEECH_RATES)[number];
export type VoicePhase = 'idle' | 'starting' | 'listening' | 'processing' | 'speaking';
export type VoiceRequest = { kind: 'dictate' | 'speak' | 'list'; id: number };
export type VoiceProgress = { phase: VoicePhase; preview?: string; level?: number };

export function voiceProgress(request: VoiceRequest | null, current: VoicePhase, value: unknown): VoiceProgress | null {
  if (!request || current === 'idle' || !value || typeof value !== 'object' || !('id' in value)
    || value.id !== request.id || !('phase' in value)) return null;
  const phase = value.phase;
  if (request.kind === 'speak') return phase === 'speaking' ? { phase } : null;
  if (request.kind !== 'dictate') return null;
  if (phase === 'processing') return { phase };
  if (phase !== 'listening' || current === 'processing') return null;
  const level = 'level' in value && typeof value.level === 'number' && Number.isFinite(value.level)
    && value.level >= 0 && value.level <= 1 ? value.level : undefined;
  const progress: VoiceProgress = level === undefined ? { phase } : { phase, level };
  if (!('preview' in value) || typeof value.preview !== 'string') return progress;
  const preview = value.preview.trim().slice(0, 500).replace(/[\uD800-\uDBFF]$/u, '');
  return preview ? { ...progress, preview } : progress;
}

export function voiceChoices(value: unknown): string[] {
  if (!Array.isArray(value)) return [];
  return [...new Set(value.slice(0, 12).filter((item): item is string =>
    typeof item === 'string' && item.length > 0 && item.length <= 160 && !/[\u0000-\u001f\u007f-\u009f]/u.test(item)))];
}

export function heldRelease(held: VoiceRequest | null, active: VoiceRequest | null, phase: VoicePhase):
  'cancel' | 'finish' | 'ignore' {
  if (!held || held !== active || held.kind !== 'dictate') return 'ignore';
  if (phase === 'starting') return 'cancel';
  return phase === 'listening' ? 'finish' : 'ignore';
}
