// Android Int range. Chat owns 1..2_000_000_000; Teach owns negative IDs.
// A delayed cleanup must never stop a newer session in another Arrow surface.
const FLOOR = 2_000_000_000, RANGE = 10_000_000;
let sequence = 0;
export function nextPhoneSpeechId(): number {
  sequence = sequence % RANGE + 1;
  return FLOOR + sequence;
}
export async function stopPhoneSpeech(module: {stopRequest(id:number):Promise<void>} | null, id: number): Promise<void> {
  if (!module || !Number.isSafeInteger(id) || id <= FLOOR || id > FLOOR + RANGE) return;
  try { await module.stopRequest(id); } catch { /* Activity or speech session already released */ }
}
