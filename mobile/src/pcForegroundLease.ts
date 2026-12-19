/** A local foreground lease gates asynchronous app callbacks, not remote execution. */
export function createPcForegroundLease(initiallyActive: boolean) {
  let active = initiallyActive;
  let epoch = 0;
  return {
    transition(next: boolean) {
      if (next === active) return;
      active = next;
      epoch += 1;
    },
    acquire(): number | undefined {
      return active ? epoch : undefined;
    },
    owns(token: number): boolean {
      return active && token === epoch;
    },
  };
}
