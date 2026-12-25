// Cancellation authority is process-local; it never starts work or restores an old grant.
// Participants are independent of visible activity pills, which can lag queued requests
// or hide while the Android account/browser picker is open.
export function createAssistantCancellation() {
  const active = new Map<object, () => void>();
  let stopping = false;
  let epoch = 0;
  return {
    attach(owner: object, stop: () => void) {
      if (stopping) return () => {};
      active.set(owner, stop);
      return () => { if (active.get(owner) === stop) active.delete(owner); };
    },
    epoch: () => epoch,
    stopAll() {
      if (stopping) return;
      stopping = true;
      epoch++;
      try {
        for (const [owner, stop] of [...active]) {
          if (active.get(owner) !== stop) continue;
          try { stop(); } catch { /* an unavailable participant cannot block the others */ }
        }
      } finally { stopping = false; }
    },
  };
}
