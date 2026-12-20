export type NanoStatus = 'available' | 'unavailable' | 'downloadable' | 'downloading' | 'not_bundled';
export function parseNanoStatus(value: unknown): NanoStatus {
  if (value === 'available' || value === 'downloadable' || value === 'downloading' || value === 'not_bundled') return value;
  return 'unavailable';
}

export function nanoPrompt(value: string): string | null {
  const text = value.trim();
  return text.length > 0 && text.length <= 900 && !/[\u0000-\u0008\u000b-\u001f\u007f\uD800-\uDFFF]/u.test(text)
    ? text : null;
}

export function nanoDelta(id: string | null, before: string, raw: unknown): string | null {
  if (!id || !raw || typeof raw !== 'object') return null;
  const input = raw as { id?: unknown; text?: unknown };
  if (input.id !== id || typeof input.text !== 'string' || !input.text || before.length + input.text.length > 4_000) return null;
  return before + input.text;
}
