const maxLineLength = 8 * 1024 * 1024;
const maxQuestionLength = 2_000;
const credential = /^[A-Za-z0-9._~-]{16,256}$/;
const jpegBase64 = /^[A-Za-z0-9+/]+={0,2}$/;

export type Pairing = { origin: string; code: string };
export type Device = { origin: string; token: string; name: string };
export type Point = { x: number; y: number; label?: string };
export type Screen = { jpeg: string; point?: Point; target?: string };
export type AskRecord =
  | { type: 'delta'; text: string }
  | ({ type: 'screen' } & Screen)
  | { type: 'error'; message: string }
  | { type: 'done' };

type Payload = Record<string, unknown>;

function object(value: unknown): value is Payload {
  return value !== null && typeof value === 'object' && !Array.isArray(value);
}

export function safeOrigin(value: string, development = false): string {
  const url = new URL(value);
  const loopback = ['localhost', '127.0.0.1', '[::1]'].includes(url.hostname);
  const permitted = url.protocol === 'https:' || (development && loopback && url.protocol === 'http:');
  if (!permitted || !url.hostname || url.username || url.password || url.pathname !== '/' || url.search || url.hash) {
    throw new Error('Pairing requires an HTTPS address for your PC.');
  }
  return url.origin;
}

export function parsePairingLink(input: string, development = false): Pairing {
  if (input.length > 2_048) throw new Error('This pairing link is too long.');
  try {
    const link = new URL(input.trim());
    const origins = link.searchParams.getAll('url');
    const codes = link.searchParams.getAll('code');
    const pairingLink = link.protocol === 'arrow:' && link.hostname === 'pair' && !link.port
      && !link.username && !link.password && (!link.pathname || link.pathname === '/') && !link.hash;
    if (pairingLink && origins.length === 1 && codes.length === 1 && credential.test(codes[0])) {
      return { origin: safeOrigin(origins[0], development), code: codes[0] };
    }
  } catch {
    // The native URL parser's errors can contain the original link and its pairing code.
  }
  throw new Error('Use the HTTPS pairing QR code or link shown by Arrow on your PC.');
}

export function readDevice(value: unknown, development = false): Device {
  if (!object(value) || typeof value.origin !== 'string' || typeof value.token !== 'string'
    || !credential.test(value.token) || typeof value.name !== 'string' || !value.name.trim()) {
    throw new Error('Arrow did not return a valid device credential.');
  }
  let origin: string;
  try {
    origin = safeOrigin(value.origin, development);
  } catch {
    throw new Error('The saved PC address is invalid.');
  }
  return { origin, token: value.token, name: value.name.trim().slice(0, 120) };
}

function readPoint(input: unknown): Point | undefined {
  if (!object(input) || typeof input.x !== 'number' || typeof input.y !== 'number'
    || !Number.isFinite(input.x) || !Number.isFinite(input.y)
    || input.x < 0 || input.x > 1 || input.y < 0 || input.y > 1) return;
  const point: Point = { x: input.x, y: input.y };
  if (typeof input.label === 'string' && input.label.trim()) point.label = input.label.trim().slice(0, 160);
  return point;
}

export function isClickTarget(value: unknown): value is string {
  return typeof value === 'string' && /^[A-Za-z0-9_-]{16,128}$/.test(value);
}

export function readAskRecord(line: string): AskRecord {
  let record: unknown;
  try {
    record = JSON.parse(line);
  } catch {
    throw new Error('Arrow returned an unreadable response.');
  }
  if (object(record)) {
    switch (record.type) {
      case 'delta':
        if (typeof record.text === 'string' && record.text.length <= 65_536) return { type: 'delta', text: record.text };
        break;
      case 'screen':
        if (typeof record.jpeg === 'string' && record.jpeg.startsWith('/9j/')
          && record.jpeg.length < maxLineLength && record.jpeg.length % 4 === 0 && jpegBase64.test(record.jpeg)) {
          const point = readPoint(record.point);
          const screen: AskRecord = { type: 'screen', jpeg: record.jpeg, point };
          if (point?.label && isClickTarget(record.target)) screen.target = record.target;
          return screen;
        }
        break;
      case 'error':
        if (typeof record.message === 'string') return { type: 'error', message: record.message.slice(0, 500) };
        break;
      case 'done':
        return { type: 'done' };
    }
  }
  throw new Error('Arrow returned a response in an unsupported format.');
}

export async function readAskStream(
  stream: Pick<ReadableStream<Uint8Array>, 'getReader'>,
  receive: (record: AskRecord) => void,
): Promise<void> {
  const reader = stream.getReader();
  const decoder = new TextDecoder();
  let pending = '';
  let doneEvent = false;
  let textLength = 0;
  let screens = 0;
  let lineCount = 0;
  function deliver(line: string) {
    if (!line.trim()) return;
    if (line.length > maxLineLength || ++lineCount > 4_096) throw new Error('The reply exceeded the size limit.');
    if (doneEvent) throw new Error('Arrow sent data after the reply finished.');
    const record = readAskRecord(line);
    if (record.type === 'delta') textLength += record.text.length;
    if (record.type === 'screen') screens += 1;
    if (textLength > 200_000 || screens > 8) throw new Error('The reply exceeded the size limit.');
    doneEvent = record.type === 'done' || record.type === 'error';
    receive(record);
  }
  try {
    while (true) {
      const chunk = await reader.read();
      pending += chunk.done ? decoder.decode() : decoder.decode(chunk.value, { stream: true });
      let lineEnd = pending.indexOf('\n');
      while (lineEnd !== -1) {
        deliver(pending.slice(0, lineEnd));
        pending = pending.slice(lineEnd + 1);
        lineEnd = pending.indexOf('\n');
      }
      if (pending.length > maxLineLength) throw new Error('The reply exceeded the size limit.');
      if (chunk.done) break;
    }
    if (pending.length) deliver(pending);
    if (!doneEvent) throw new Error('The connection ended before Arrow finished replying.');
  } catch (error) {
    void reader.cancel().catch(() => {});
    throw error;
  } finally {
    reader.releaseLock();
  }
}

export function cleanQuestion(question: string): string {
  const cleaned = question.trim();
  if (!cleaned || cleaned.length > maxQuestionLength) throw new Error('Enter a question of up to 2,000 characters.');
  return cleaned;
}
