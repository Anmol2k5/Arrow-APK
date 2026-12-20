const MAX_SESSION_MS = 10 * 60_000;

export type VoiceReplyTicket = Readonly<{ id: number }>;
export type VoiceReplyCompletion = { ticket: VoiceReplyTicket; text: string };

export function newForegroundVoiceSession(now: number) {
  const deadline = now + MAX_SESSION_MS;
  let open = true;
  let pending: VoiceReplyTicket | null = null;
  let lastReply = 0;
  function allows(time: number) {
    return open && Number.isFinite(time) && time >= now && time < deadline;
  }
  return {
    deadline,
    allows,
    arm(id: number, time: number): VoiceReplyTicket | null {
      if (!allows(time) || !Number.isSafeInteger(id) || id <= lastReply) return null;
      lastReply = id;
      pending = Object.freeze({ id });
      return pending;
    },
    take(completion: VoiceReplyCompletion, time: number): string | null {
      if (!allows(time) || completion.ticket !== pending) return null;
      pending = null; // No automatic retries, even if playback is unavailable.
      if (typeof completion.text !== 'string' || !completion.text.trim()) return null;
      return completion.text;
    },
    close() { open = false; pending = null; },
  };
}
