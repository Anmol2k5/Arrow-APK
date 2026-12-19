/** Layout preferences only. Do not store input, screen coordinates, panel state or permissions. */
type Edge = Readonly<{ side: 'left' | 'right'; height: number }>;
type Card = Readonly<{ x: number; y: number }>;
type Store = { get(key: string): Promise<string | null>; put(key: string, value: string): Promise<void> };
const fraction = (n: unknown): n is number => typeof n === 'number' && Number.isFinite(n) && n >= 0 && n <= 1;
const row = (raw: string | null) => {
  if (!raw || raw.length > 120) return null;
  try {
    const v: unknown = JSON.parse(raw);
    return v && typeof v === 'object' && !Array.isArray(v) && Object.keys(v).length === 2 ? v as Record<string, unknown> : null;
  } catch { return null; }
};
export const decodeDock = (raw: string | null): Edge | null => {
  const o = row(raw);
  return o && (o.side === 'left' || o.side === 'right') && fraction(o.height) ? { side: o.side, height: o.height } : null;
};
export const decodeCard = (raw: string | null): Card | null => {
  const o = row(raw);
  return o && fraction(o.x) && fraction(o.y) ? { x: o.x, y: o.y } : null;
};

/** One writer per mounted control. Ignore obsolete reads; keep the user's newest drop even after an I/O failure. */
export function placementPreference<T>(store: Store, key: string, decode: (s: string | null) => T | null) {
  let sequence = 0;
  let queue = Promise.resolve();
  return {
    async restore(apply: (v: T) => void) {
      const ticket = sequence;
      try {
        await queue;
        if (ticket !== sequence) return;
        const value = decode(await store.get(key));
        if (ticket === sequence && value !== null) apply(value);
      } catch { /* A display preference may safely fall back to the default. */ }
    },
    save(value: T) {
      sequence++;
      const raw = JSON.stringify(value);
      const validated = decode(raw);
      if (validated === null) return Promise.resolve(false);
      const write = queue.then(() => store.put(key, JSON.stringify(validated)));
      queue = write.catch(() => {});
      return write.then(() => true, () => false);
    },
  };
}
