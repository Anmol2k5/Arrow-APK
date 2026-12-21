export type IslandActivity<Phase extends string> = {
  phase: Phase;
  level?: number;
  stop?: () => void;
  finish?: () => void;
};

export function createIslandActivityStore<Phase extends string>() {
  type Item = IslandActivity<Phase>;
  const owners = new Map<object, Item>();
  const listeners = new Set<() => void>();
  let current: Item | null = null;

  function refresh() {
    const entries = [...owners.values()];
    const next = entries.filter(value => value.stop).at(-1) ?? entries.at(-1) ?? null;
    if (current === next) return;
    current = next;
    listeners.forEach(listener => listener());
  }

  return {
    subscribe(listener: () => void) {
      listeners.add(listener);
      return () => { listeners.delete(listener); };
    },
    snapshot: () => current,
    ownsStop: (owner: object, stop: Item['stop']) => !!stop && owners.get(owner)?.stop === stop,
    isCurrent: (owner: object) => owners.has(owner) && owners.get(owner) === current,
    set(owner: object, item: Item) {
      owners.set(owner, item);
      refresh();
    },
    setLevel(owner: object, level?: number) {
      const item = owners.get(owner);
      if (!item) return;
      const normalized = level !== undefined && Number.isFinite(level) ? Math.max(0, Math.min(1, level)) : undefined;
      if (normalized !== item.level) {
        owners.set(owner, { ...item, level: normalized });
        refresh();
      }
    },
    remove(owner: object) {
      owners.delete(owner);
      refresh();
    },
    dismiss(item: Item) {
      if (item !== current || item.stop) return;
      for (const [owner, value] of owners) {
        if (value === item) {
          owners.delete(owner);
          refresh();
          break;
        }
      }
    },
    stopAll() {
      for (const value of [...owners.values()]) {
        try { value.stop?.(); } catch { /* Stop other owners even if this one throws. */ }
      }
    },
  };
}
